package main

// A2 attestation preflight. This is deliberately not an authorization
// verifier: a successful result does not establish device trust, app identity,
// verified boot, hardware key policy or a live session binding.

import (
    "bytes"
    "crypto/ecdsa"
    "crypto/elliptic"
    "crypto/x509"
    "encoding/asn1"
    "encoding/json"
    "errors"
    "io"
    "regexp"
    "time"
)

const (
    androidMaxAttestationCerts = 8
    androidMaxAttestationCertBytes = 16 * 1024
    androidMaxRevocationBytes = 4 * 1024 * 1024
    androidMaxRevocationAge = 24 * time.Hour
)

var (
    androidKeyDescriptionOID = asn1.ObjectIdentifier{1,3,6,1,4,1,11129,2,1,17}
    androidProvisioningOID = asn1.ObjectIdentifier{1,3,6,1,4,1,11129,2,1,30}
    androidSerialRE = regexp.MustCompile(`^[a-f1-9][a-f0-9]*$`)
)

type androidRevocationSnapshot struct {
    fetchedAt time.Time
    blocked map[string]struct{}
}

// Only call with bytes obtained independently from the official status source,
// never with data supplied by the enrolling device. Every listed serial is
// blocked (including suspended and expired entries); do not apply client dates.
func parseAndroidRevocationSnapshot(raw []byte, fetchedAt time.Time) (androidRevocationSnapshot, error) {
    var snapshot androidRevocationSnapshot
    if len(raw) == 0 || len(raw) > androidMaxRevocationBytes || fetchedAt.IsZero() {
        return snapshot, errors.New("invalid Android revocation snapshot")
    }
    doc,err:=androidUniqueJSONObject(raw)
    if err!=nil || len(doc)!=1 || doc["entries"]==nil {return snapshot,errors.New("invalid Android revocation entries")}
    entries,err:=androidUniqueJSONObject(doc["entries"])
    if err!=nil {return snapshot,errors.New("invalid Android revocation entries")}
    snapshot.fetchedAt = fetchedAt
    snapshot.blocked = make(map[string]struct{}, len(entries))
    for serial, rawEntry := range entries {
        entry,err:=androidUniqueJSONObject(rawEntry)
        var status string
        if err!=nil || !androidSerialRE.MatchString(serial) || json.Unmarshal(entry["status"],&status)!=nil ||
            (status!="REVOKED" && status!="SUSPENDED") {
            return androidRevocationSnapshot{},errors.New("invalid Android revocation entry")
        }
        for key:=range entry {
            if key!="status" && key!="expires" && key!="reason" && key!="comment" {
                return androidRevocationSnapshot{},errors.New("unknown Android revocation field")
            }
        }
        snapshot.blocked[serial] = struct{}{}
    }
    return snapshot, nil
}

// Unlike json.Unmarshal into a map or struct, this rejects repeated keys
// instead of silently replacing a previously listed revoked certificate.
func androidUniqueJSONObject(raw []byte)(map[string]json.RawMessage,error) {
    decoder:=json.NewDecoder(bytes.NewReader(raw))
    token,err:=decoder.Token()
    if err!=nil || token!=json.Delim('{') {return nil,errors.New("expected JSON object")}
    fields:=make(map[string]json.RawMessage)
    for decoder.More() {
        token,err:=decoder.Token()
        key,ok:=token.(string)
        if err!=nil || !ok {return nil,errors.New("invalid JSON key")}
        if _,exists:=fields[key];exists {return nil,errors.New("duplicate JSON key")}
        var value json.RawMessage
        if err:=decoder.Decode(&value);err!=nil {return nil,err}
        fields[key]=value
    }
    if token,err=decoder.Token();err!=nil || token!=json.Delim('}') {return nil,errors.New("invalid JSON object")}
    if _,err=decoder.Token();err!=io.EOF {return nil,errors.New("trailing JSON data")}
    return fields,nil
}

type androidKeyDescription struct {
    AttestationVersion int
    AttestationSecurityLevel asn1.Enumerated
    KeymasterVersion int
    KeymasterSecurityLevel asn1.Enumerated
    Challenge []byte
    UniqueID []byte
    SoftwareEnforced asn1.RawValue
    HardwareEnforced asn1.RawValue
}

// Return only the still-uninterpreted authorization lists, for a subsequent
// independently reviewed policy verifier. Never persist these as "attested".
type androidAttestationPreflight struct {
    description androidKeyDescription
}

// chainDER must be ordered leaf-to-root; the final trusted root may be omitted.
// roots must come from operator-controlled, independently authenticated Google
// trust material, not the request or OS trust store. This intentionally rejects
// expired/unsupported certificates, even where Google permits legacy exceptions.
func preflightAndroidAttestation(chainDER [][]byte, roots []*x509.Certificate, revocation androidRevocationSnapshot, expectedSPKI, expectedChallenge []byte, now time.Time) (androidAttestationPreflight, error) {
    var result androidAttestationPreflight
    if len(chainDER) == 0 || len(chainDER) > androidMaxAttestationCerts || len(roots) == 0 || len(roots) > androidMaxAttestationCerts ||
        len(expectedSPKI) == 0 || len(expectedSPKI) > 512 || len(expectedChallenge) != 32 || now.IsZero() {
        return result, errors.New("invalid Android attestation input")
    }
    if revocation.blocked == nil || revocation.fetchedAt.After(now) || now.Sub(revocation.fetchedAt) > androidMaxRevocationAge {
        return result, errors.New("Android revocation snapshot unavailable or stale")
    }
    rootPool, intermediates := x509.NewCertPool(), x509.NewCertPool()
    for _, root := range roots {
        if root == nil || !root.IsCA || !root.BasicConstraintsValid {
            return result, errors.New("invalid Android trust anchor")
        }
        rootPool.AddCert(root)
    }
    presented := make([]*x509.Certificate, 0, len(chainDER))
    for i, raw := range chainDER {
        if len(raw) == 0 || len(raw) > androidMaxAttestationCertBytes {
            return result, errors.New("Android certificate exceeds bound")
        }
        cert, err := x509.ParseCertificate(raw)
        if err != nil { return result, errors.New("invalid Android certificate") }
        presented = append(presented, cert)
        if i > 0 { intermediates.AddCert(cert) }
    }
    leaf := presented[0]
    key, ok := leaf.PublicKey.(*ecdsa.PublicKey)
    if !ok || key.Curve != elliptic.P256() || leaf.IsCA || !bytes.Equal(leaf.RawSubjectPublicKeyInfo, expectedSPKI) {
        return result, errors.New("Android attestation key mismatch")
    }
    paths, err := leaf.Verify(x509.VerifyOptions{
        Roots:rootPool, Intermediates:intermediates, CurrentTime:now,
        KeyUsages:[]x509.ExtKeyUsage{x509.ExtKeyUsageAny},
    })
    if err != nil || len(paths) != 1 { return result, errors.New("Android trust path unavailable or ambiguous") }
    path := paths[0]
    if len(path) < 2 || len(path) > androidMaxAttestationCerts || (len(path) != len(presented) && len(path) != len(presented)+1) {
        return result, errors.New("Android trust path length mismatch")
    }
    for i, cert := range presented {
        if !bytes.Equal(path[i].Raw, cert.Raw) { return result, errors.New("Android certificate path order mismatch") }
    }
    // Check every verified certificate, including an omitted trust anchor.
    for _, cert := range path {
        if cert.SerialNumber == nil || cert.SerialNumber.Sign() <= 0 {
            return result, errors.New("invalid Android certificate serial")
        }
        if _, denied := revocation.blocked[cert.SerialNumber.Text(16)]; denied {
            return result, errors.New("Android certificate revoked or suspended")
        }
    }

    // Only the first key-description extension from the trusted root side
    // is eligible. For our enrolled-key protocol it must describe the leaf;
    // never accept extensions appended below an already attested certificate.
    keyIndex, provisioningIndex := -1, -1
    var descriptionDER []byte
    for i := len(path)-1; i >= 0; i-- {
        for _, ext := range path[i].Extensions {
            if ext.Id.Equal(androidKeyDescriptionOID) {
                if keyIndex != -1 { return result, errors.New("multiple Android key descriptions") }
                keyIndex, descriptionDER = i, ext.Value
            }
            if ext.Id.Equal(androidProvisioningOID) && provisioningIndex == -1 {
                provisioningIndex = i
            }
        }
    }
    if keyIndex != 0 || (provisioningIndex != -1 && provisioningIndex != 1) {
        return result, errors.New("Android key description path mismatch")
    }
    // Go's struct unmarshaler permits trailing fields within a sequence.
    // Require the exact KeyDescription field count before interpreting it.
    outer,err:=androidOneDER(descriptionDER)
    if err!=nil {return result,err}
    fields,err:=androidDERChildren(outer,asn1.TagSequence,8)
    if err!=nil || len(fields)!=8 {return result,errors.New("invalid Android key description field count")}
    var description androidKeyDescription
    rest, err := asn1.Unmarshal(descriptionDER, &description)
    if err != nil || len(rest) != 0 || !bytes.Equal(description.Challenge, expectedChallenge) ||
        description.AttestationVersion <= 0 || description.KeymasterVersion < 0 ||
        (description.AttestationSecurityLevel != 1 && description.AttestationSecurityLevel != 2) ||
        (description.KeymasterSecurityLevel != 1 && description.KeymasterSecurityLevel != 2) ||
        description.SoftwareEnforced.Class != asn1.ClassUniversal || description.SoftwareEnforced.Tag != asn1.TagSequence || !description.SoftwareEnforced.IsCompound ||
        description.HardwareEnforced.Class != asn1.ClassUniversal || description.HardwareEnforced.Tag != asn1.TagSequence || !description.HardwareEnforced.IsCompound {
        return result, errors.New("Android key description preflight failed")
    }
    result.description = description
    return result, nil
}
