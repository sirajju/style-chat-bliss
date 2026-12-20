package main

import (
    "bytes"
    "crypto/sha256"
    "crypto/x509"
    "encoding/asn1"
    "encoding/base64"
    "encoding/hex"
    "errors"
    "os"
)

// Fits under the existing 64 KiB JSON request cap including base64 overhead.
// The chain is request-local and must not be persisted, logged or treated as
// verified hardware identity. This transport preflight uses NO trust anchors.
const androidEvidenceMaxDERBytes = 40 * 1024

func androidEvidencePreflightAvailable() bool {
    return os.Getenv("BLISS_ANDROID_EVIDENCE_PREFLIGHT")=="1"
}

// Check input bounds, the leaf-to-root ordering of the presented signatures,
// and key/challenge binding. A fabricated private CA can pass these checks:
// only the reviewed full off-device verifier may later establish trust.
func decodeAndroidEvidenceChain(encoded []string) ([][]byte, error) {
    if len(encoded)<2 || len(encoded)>androidMaxAttestationCerts {
        return nil, errors.New("invalid Android enrollment evidence")
    }
    chain:=make([][]byte,0,len(encoded))
    seen:=map[[32]byte]bool{}
    total:=0
    for _,value:=range encoded {
        if len(value)==0 || len(value)>base64.StdEncoding.EncodedLen(androidMaxAttestationCertBytes) {
            return nil, errors.New("invalid Android evidence certificate size")
        }
        der,err:=base64.StdEncoding.Strict().DecodeString(value)
        if err!=nil || len(der)==0 || len(der)>androidMaxAttestationCertBytes ||
            base64.StdEncoding.EncodeToString(der)!=value {
            return nil, errors.New("invalid Android evidence encoding")
        }
        total+=len(der)
        if total>androidEvidenceMaxDERBytes {return nil, errors.New("Android evidence exceeds bound")}
        digest:=sha256.Sum256(der)
        if seen[digest] {return nil, errors.New("duplicate Android evidence certificate")}
        seen[digest]=true
        chain=append(chain,der)
    }
    return chain,nil
}

func validateAndroidEnrollmentEvidence(encoded []string, expectedSPKI []byte, challengeHex string) error {
    expectedChallenge,err:=hex.DecodeString(challengeHex)
    if err!=nil || len(expectedChallenge)!=32 {return errors.New("invalid Android enrollment challenge")}
    chain,err:=decodeAndroidEvidenceChain(encoded)
    if err!=nil{return err}
    certs:=make([]*x509.Certificate,0,len(chain))
    for _,der:=range chain {
        cert,err:=x509.ParseCertificate(der)
        if err!=nil{return errors.New("invalid Android evidence certificate")}
        certs=append(certs,cert)
    }
    leaf:=certs[0]
    if leaf.IsCA || !bytes.Equal(leaf.RawSubjectPublicKeyInfo,expectedSPKI) {
        return errors.New("Android evidence key mismatch")
    }
    for i:=0;i<len(certs)-1;i++ {
        if !bytes.Equal(certs[i].RawIssuer,certs[i+1].RawSubject) || certs[i].CheckSignatureFrom(certs[i+1])!=nil {
            return errors.New("Android evidence certificate order or signature mismatch")
        }
    }
    // For this enrollment protocol the description must be on the leaf.
    // An extension on an upper certificate is not evidence about this key.
    var descriptionDER []byte
    for i,cert:=range certs {
        for _,ext:=range cert.Extensions {
            if ext.Id.Equal(androidKeyDescriptionOID) {
                if i!=0 || descriptionDER!=nil {return errors.New("ambiguous Android evidence description")}
                descriptionDER=ext.Value
            }
        }
    }
    outer,err:=androidOneDER(descriptionDER)
    if err!=nil{return err}
    fields,err:=androidDERChildren(outer,asn1.TagSequence,8)
    if err!=nil || len(fields)!=8 {return errors.New("invalid Android evidence description")}
    var description androidKeyDescription
    rest,err:=asn1.Unmarshal(descriptionDER,&description)
    if err!=nil || len(rest)!=0 || !bytes.Equal(description.Challenge,expectedChallenge) || len(description.UniqueID)!=0 {
        return errors.New("Android evidence challenge or privacy mismatch")
    }
    // Refuse attestation IDs and device-unique attestation flags. The current
    // app does not request them. Nothing here interprets hardware policy.
    for _,list:=range []asn1.RawValue{description.SoftwareEnforced,description.HardwareEnforced} {
        tags,err:=androidAuthorizationTags(list)
        if err!=nil{return err}
        for tag:=range tags {
            if (tag>=710 && tag<=717) || tag==720 || tag==723 {
                return errors.New("Android evidence contains device identifiers")
            }
        }
    }
    return nil
}
