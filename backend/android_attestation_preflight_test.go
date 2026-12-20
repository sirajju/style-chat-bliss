package main

import (
    "bytes"
    "crypto/ecdsa"
    "crypto/elliptic"
    "crypto/rand"
    "crypto/x509"
    "crypto/x509/pkix"
    "encoding/asn1"
    "math/big"
    "testing"
    "time"
)

type androidPreflightFixture struct {
    chain [][]byte
    roots []*x509.Certificate
    spki, challenge []byte
    now time.Time
}

func generateAndroidPreflightFixture(t *testing.T, security asn1.Enumerated, upperDescription bool, optionalDescription ...androidKeyDescription) androidPreflightFixture {
    t.Helper()
    f := androidPreflightFixture{now:time.Date(2026,12,20,0,0,0,0,time.UTC),challenge:bytes.Repeat([]byte{0x37},32)}
    newKey := func() *ecdsa.PrivateKey {
        key,err:=ecdsa.GenerateKey(elliptic.P256(),rand.Reader)
        if err!=nil { t.Fatal(err) }
        return key
    }
    issue := func(serial int64, ca bool, key *ecdsa.PrivateKey, parent *x509.Certificate, signer *ecdsa.PrivateKey, ext []pkix.Extension) *x509.Certificate {
        tmpl:= &x509.Certificate{SerialNumber:big.NewInt(serial),Subject:pkix.Name{CommonName:big.NewInt(serial).String()},
            NotBefore:f.now.Add(-time.Hour),NotAfter:f.now.Add(time.Hour),BasicConstraintsValid:true,IsCA:ca,
            KeyUsage:x509.KeyUsageDigitalSignature,ExtraExtensions:ext}
        if ca { tmpl.KeyUsage |= x509.KeyUsageCertSign }
        if parent==nil { parent=tmpl; signer=key }
        raw,err:=x509.CreateCertificate(rand.Reader,tmpl,parent,&key.PublicKey,signer)
        if err!=nil { t.Fatal(err) }
        cert,err:=x509.ParseCertificate(raw); if err!=nil {t.Fatal(err)}
        return cert
    }
    descriptionFields:=androidKeyDescription{AttestationVersion:4,AttestationSecurityLevel:security,KeymasterVersion:41,KeymasterSecurityLevel:security,Challenge:f.challenge,
        SoftwareEnforced:asn1.RawValue{FullBytes:[]byte{0x30,0}},HardwareEnforced:asn1.RawValue{FullBytes:[]byte{0x30,0}}}
    if len(optionalDescription)>0 {descriptionFields=optionalDescription[0]}
    desc,err:=asn1.Marshal(descriptionFields)
    if err!=nil { t.Fatal(err) }
    description:=pkix.Extension{Id:androidKeyDescriptionOID,Value:desc}
    rootKey,caKey,leafKey:=newKey(),newKey(),newKey()
    root:=issue(10,true,rootKey,nil,nil,nil)
    ext:=[]pkix.Extension{{Id:androidProvisioningOID,Value:[]byte{0xa0}}}
    if upperDescription { ext=append(ext,description) }
    ca:=issue(11,true,caKey,root,rootKey,ext)
    leaf:=issue(12,false,leafKey,ca,caKey,[]pkix.Extension{description})
    f.chain=[][]byte{leaf.Raw,ca.Raw,root.Raw}
    f.roots=[]*x509.Certificate{root}
    f.spki=leaf.RawSubjectPublicKeyInfo
    return f
}

func TestAndroidAttestationPreflight(t *testing.T) {
    f:=generateAndroidPreflightFixture(t,1,false)
    status,err:=parseAndroidRevocationSnapshot([]byte(`{"entries":{}}`),f.now)
    if err!=nil {t.Fatal(err)}
    check:=func(chain [][]byte,roots []*x509.Certificate,snapshot androidRevocationSnapshot,key,challenge []byte,now time.Time) error {
        _,err:=preflightAndroidAttestation(chain,roots,snapshot,key,challenge,now)
        return err
    }
    if err:=check(f.chain,f.roots,status,f.spki,f.challenge,f.now);err!=nil {t.Fatal(err)}
    if err:=check(f.chain[:2],f.roots,status,f.spki,f.challenge,f.now);err!=nil {t.Fatal("omitted root:",err)}
    other:=generateAndroidPreflightFixture(t,1,false)
    tests:=[]struct{name string; chain [][]byte; roots []*x509.Certificate; snapshot androidRevocationSnapshot; key,challenge []byte; now time.Time}{
        {"untrusted root",f.chain,other.roots,status,f.spki,f.challenge,f.now},
        {"wrong key",f.chain,f.roots,status,other.spki,f.challenge,f.now},
        {"wrong challenge",f.chain,f.roots,status,f.spki,bytes.Repeat([]byte{0x38},32),f.now},
        {"reordered chain",[][]byte{f.chain[0],f.chain[2],f.chain[1]},f.roots,status,f.spki,f.challenge,f.now},
        {"extra certificate",append(append([][]byte{},f.chain...),other.chain[0]),f.roots,status,f.spki,f.challenge,f.now},
        {"missing revocation data",f.chain,f.roots,androidRevocationSnapshot{},f.spki,f.challenge,f.now},
        {"future revocation snapshot",f.chain,f.roots,androidRevocationSnapshot{f.now.Add(time.Second),status.blocked},f.spki,f.challenge,f.now},
        {"stale revocation snapshot",f.chain,f.roots,androidRevocationSnapshot{f.now.Add(-25*time.Hour),status.blocked},f.spki,f.challenge,f.now},
        {"expired certificate",f.chain,f.roots,status,f.spki,f.challenge,f.now.Add(2*time.Hour)},
    }
    for _,tt:=range tests {
        t.Run(tt.name,func(t *testing.T){if err:=check(tt.chain,tt.roots,tt.snapshot,tt.key,tt.challenge,tt.now);err==nil{t.Fatal("unexpected preflight success")}})
    }
    for _,serial:=range []string{"a","b","c"} {
        // X.509 serial integer in lowercase hexadecimal, not decimal or subject serial.
        t.Run("blocked "+serial,func(t *testing.T){
            blocked,err:=parseAndroidRevocationSnapshot([]byte(`{"entries":{"`+serial+`":{"status":"SUSPENDED"}}}`),f.now)
            if err!=nil{t.Fatal(err)}
            // Omit root to ensure the verifier still checks it.
            if err:=check(f.chain[:2],f.roots,blocked,f.spki,f.challenge,f.now);err==nil{t.Fatal("blocked certificate accepted")}
        })
    }
    for _,cfg:=range []struct{name string; level asn1.Enumerated; upper bool}{{"software",0,false},{"duplicate extension",1,true}} {
        t.Run(cfg.name,func(t *testing.T){
            bad:=generateAndroidPreflightFixture(t,cfg.level,cfg.upper)
            if err:=check(bad.chain,bad.roots,status,bad.spki,bad.challenge,bad.now);err==nil{t.Fatal("unacceptable description accepted")}
        })
    }
}

func TestAndroidRevocationSnapshotInvalid(t *testing.T) {
    for _,raw:=range []string{`{}`,`{"entries":null}`,`{"entries":{"0a":{"status":"REVOKED"}}}`,`{"entries":{"a":{"status":"UNKNOWN"}}}`,`{"entries":{"a":{}}}`,`{"entries":{}}{}`,`{"entries":{"a":{"status":"REVOKED"}},"entries":{}}`, `{"entries":{"a":{"status":"REVOKED"},"a":{"status":"SUSPENDED"}}}`,`{"entries":{"a":{"status":"REVOKED","status":"SUSPENDED"}}}`,`{"Entries":{}}`} {
        if _,err:=parseAndroidRevocationSnapshot([]byte(raw),time.Now());err==nil{t.Fatalf("accepted invalid snapshot %s",raw)}
    }
}
