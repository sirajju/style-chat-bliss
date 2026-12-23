package main

import (
    "context"
    "errors"
    "strings"
    "crypto/ecdsa"
    "crypto/elliptic"
    "crypto/rand"
    "crypto/sha256"
    "crypto/x509"
    "crypto/x509/pkix"
    "encoding/asn1"
    "encoding/base64"
    "encoding/hex"
    "encoding/json"
    "math/big"
    "testing"
    "time"
)

type androidEvidenceFixture struct {
    chain []string
    spki []byte
    key *ecdsa.PrivateKey
}

func generateAndroidEvidence(t *testing.T,challenge string,includeIdentifier bool)androidEvidenceFixture{
    t.Helper()
    key,err:=ecdsa.GenerateKey(elliptic.P256(),rand.Reader)
    if err!=nil{t.Fatal(err)}
    rootKey,err:=ecdsa.GenerateKey(elliptic.P256(),rand.Reader)
    if err!=nil{t.Fatal(err)}
    now:=time.Now()
    root:=&x509.Certificate{SerialNumber:big.NewInt(100),Subject:pkix.Name{CommonName:"Untrusted synthetic test CA"},
        NotBefore:now.Add(-time.Hour),NotAfter:now.Add(time.Hour),BasicConstraintsValid:true,IsCA:true,KeyUsage:x509.KeyUsageCertSign}
    rootDER,err:=x509.CreateCertificate(rand.Reader,root,root,&rootKey.PublicKey,rootKey)
    if err!=nil{t.Fatal(err)}
    ca,err:=x509.ParseCertificate(rootDER)
    if err!=nil{t.Fatal(err)}
    rawChallenge,err:=hex.DecodeString(challenge)
    if err!=nil{t.Fatal(err)}
    software:=map[int]asn1.RawValue{}
    if includeIdentifier{software[713]=policyDER(t,[]byte("synthetic identifier"))}
    description:=androidKeyDescription{
        AttestationVersion:400,KeymasterVersion:400,AttestationSecurityLevel:0,KeymasterSecurityLevel:0,
        Challenge:rawChallenge,SoftwareEnforced:policyList(t,software),
        HardwareEnforced:policyList(t,map[int]asn1.RawValue{}),
    }
    ext,err:=asn1.Marshal(description)
    if err!=nil{t.Fatal(err)}
    leaf:=&x509.Certificate{SerialNumber:big.NewInt(101),Subject:pkix.Name{CommonName:"Synthetic untrusted key"},
        NotBefore:now.Add(-time.Hour),NotAfter:now.Add(time.Hour),KeyUsage:x509.KeyUsageDigitalSignature,
        ExtraExtensions:[]pkix.Extension{{Id:androidKeyDescriptionOID,Value:ext}}}
    leafDER,err:=x509.CreateCertificate(rand.Reader,leaf,ca,&key.PublicKey,rootKey)
    if err!=nil{t.Fatal(err)}
    spki,err:=x509.MarshalPKIXPublicKey(&key.PublicKey)
    if err!=nil{t.Fatal(err)}
    return androidEvidenceFixture{chain:[]string{base64.StdEncoding.EncodeToString(leafDER),base64.StdEncoding.EncodeToString(rootDER)},spki:spki,key:key}
}

func TestAndroidEnrollmentEvidenceBounds(t *testing.T){
    challenge:="0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    fixture:=generateAndroidEvidence(t,challenge,false)
    if err:=validateAndroidEnrollmentEvidence(fixture.chain,fixture.spki,challenge);err!=nil{t.Fatal("untrusted structural evidence rejected",err)}
    other:=generateAndroidEvidence(t,challenge,false)
    identifier:=generateAndroidEvidence(t,challenge,true)
    for _,test:=range []struct{name string;chain []string;key []byte;challenge string}{
        {"wrong key",fixture.chain,other.spki,challenge},
        {"wrong challenge",fixture.chain,fixture.spki,"1123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"},
        {"duplicate",[]string{fixture.chain[0],fixture.chain[0]},fixture.spki,challenge},
        {"wrong parent",[]string{fixture.chain[0],other.chain[1]},fixture.spki,challenge},
        {"reordered",[]string{fixture.chain[1],fixture.chain[0]},fixture.spki,challenge},
        {"missing chain",fixture.chain[:1],fixture.spki,challenge},
        {"noncanonical",[]string{fixture.chain[0]+"\n",fixture.chain[1]},fixture.spki,challenge},
        {"device identifier",identifier.chain,identifier.spki,challenge},
        {"oversized",[]string{base64.StdEncoding.EncodeToString(make([]byte,androidMaxAttestationCertBytes+1)),fixture.chain[1]},fixture.spki,challenge},
    }{
        t.Run(test.name,func(t *testing.T){if validateAndroidEnrollmentEvidence(test.chain,test.key,test.challenge)==nil{t.Fatal("invalid evidence accepted")}})
    }
}

func TestAndroidEnrollmentEvidenceOptIn(t *testing.T){
    s:=fixture(t)
    t.Setenv("BLISS_ANDROID_EVIDENCE_PREFLIGHT","")
    cw:=request(t,s,"POST","/android/challenge","a","",201)
    var ch struct{ID string `json:"id"`; Challenge string `json:"challenge"`; Available bool `json:"certificateEvidenceAvailable"`}
    if err:=json.Unmarshal(cw.Body.Bytes(),&ch);err!=nil || ch.Available {t.Fatal("evidence unexpectedly available",err)}
    f:=generateAndroidEvidence(t,ch.Challenge,false)
    digest:=sha256.Sum256([]byte("bliss.android.enroll.v1:"+ch.ID+":"+ch.Challenge))
    sig,err:=ecdsa.SignASN1(rand.Reader,f.key,digest[:])
    if err!=nil{t.Fatal(err)}
    payload:=map[string]any{"challengeId":ch.ID,"publicKey":base64.StdEncoding.EncodeToString(f.spki),"signature":base64.StdEncoding.EncodeToString(sig),"certificateChain":f.chain}
    form:=func()string{b,err:=json.Marshal(payload);if err!=nil{t.Fatal(err)};return string(b)}
    request(t,s,"POST","/android/enroll","a",form(),400)
    t.Setenv("BLISS_ANDROID_EVIDENCE_PREFLIGHT","1")
    cw=request(t,s,"POST","/android/challenge","a","",201)
    var discovery struct{Available bool `json:"certificateEvidenceAvailable"`}
    if err:=json.Unmarshal(cw.Body.Bytes(),&discovery);err!=nil || !discovery.Available{t.Fatal("opt-in not advertised",err)}
    // The original session-bound challenge is still unused after rejection.
    payload["certificateChain"]=[]string{"invalid","invalid"}
    request(t,s,"POST","/android/enroll","a",form(),400)
    payload["certificateChain"]=f.chain
    // A different authenticated account cannot consume another's challenge.
    request(t,s,"POST","/android/enroll","b",form(),409)
    w:=request(t,s,"POST","/android/enroll","a",form(),201)
    var row androidDeviceRow
    if err:=json.Unmarshal(w.Body.Bytes(),&row);err!=nil || row.Attested || !row.KeyProofVerified || row.EvidenceStatus!="received_unverified"{
        t.Fatalf("invalid untrusted response %+v %v",row,err)
    }
    var attested int
    if err:=s.db.QueryRow("SELECT attested FROM android_devices WHERE id=?",row.ID).Scan(&attested);err!=nil || attested!=0 {
        t.Fatal("evidence improperly conferred trust",err)
    }
    if androidViewOnceEnabled(){t.Fatal("protected media gate opened")}
    request(t,s,"POST","/android/enroll","a",form(),409)
    // Legacy key-only enrollment remains available even with the opt-in off.
    t.Setenv("BLISS_ANDROID_EVIDENCE_PREFLIGHT","")
    cw=request(t,s,"POST","/android/challenge","a","",201)
    if err:=json.Unmarshal(cw.Body.Bytes(),&ch);err!=nil{t.Fatal(err)}
    legacy:=generateAndroidEvidence(t,ch.Challenge,false)
    legacyDigest:=sha256.Sum256([]byte("bliss.android.enroll.v1:"+ch.ID+":"+ch.Challenge))
    legacySig,err:=ecdsa.SignASN1(rand.Reader,legacy.key,legacyDigest[:])
    if err!=nil{t.Fatal(err)}
    payload=map[string]any{"challengeId":ch.ID,"publicKey":base64.StdEncoding.EncodeToString(legacy.spki),"signature":base64.StdEncoding.EncodeToString(legacySig)}
    w=request(t,s,"POST","/android/enroll","a",form(),201)
    row=androidDeviceRow{}
    if err:=json.Unmarshal(w.Body.Bytes(),&row);err!=nil || row.Attested || !row.KeyProofVerified || row.EvidenceStatus!=""{t.Fatalf("legacy enrollment changed: %+v %v",row,err)}
}

type androidEvidenceVerifyFunc func(context.Context,[]string,[]byte,string)error
func(f androidEvidenceVerifyFunc)verify(ctx context.Context,chain []string,spki []byte,challenge string)error{
    return f(ctx,chain,spki,challenge)
}

func TestAndroidDiagnosticEnrollment(t *testing.T){
    s:=fixture(t)
    t.Setenv("BLISS_ANDROID_EVIDENCE_PREFLIGHT","1")
    calls:=0
    reject:=true
    invalidate:=false
    var currentID string
    s.androidEvidenceVerifier=androidEvidenceVerifyFunc(func(ctx context.Context,_ []string,_ []byte,_ string)error{
        calls++
        if reject{return errors.New("synthetic diagnostic rejection")}
        if invalidate {
            // A concurrent challenge invalidation must be possible during the
            // diagnostic (the SQLite connection cannot be held by enrollment).
            check,cancel:=context.WithTimeout(ctx,time.Second)
            defer cancel()
            if _,err:=s.db.ExecContext(check,"UPDATE android_challenges SET used=1 WHERE id=?",currentID);err!=nil{t.Fatal(err)}
        }
        return nil
    })
    payload:=func(withEvidence bool)string{
        cw:=request(t,s,"POST","/android/challenge","a","",201)
        var ch struct{ID string; Challenge string; Diagnostic bool `json:"certificateEvidenceDiagnostic"`}
        if err:=json.Unmarshal(cw.Body.Bytes(),&ch);err!=nil || !ch.Diagnostic{t.Fatal("diagnostic not advertised",err)}
        currentID=ch.ID
        f:=generateAndroidEvidence(t,ch.Challenge,false)
        hash:=sha256.Sum256([]byte("bliss.android.enroll.v1:"+ch.ID+":"+ch.Challenge))
        sig,err:=ecdsa.SignASN1(rand.Reader,f.key,hash[:])
        if err!=nil{t.Fatal(err)}
        body:=map[string]any{"challengeId":ch.ID,"publicKey":base64.StdEncoding.EncodeToString(f.spki),"signature":base64.StdEncoding.EncodeToString(sig)}
        if withEvidence{body["certificateChain"]=f.chain}
        data,err:=json.Marshal(body);if err!=nil{t.Fatal(err)}
        return string(data)
    }
    body:=payload(true)
    w:=request(t,s,"POST","/android/enroll","a",body,422)
    if !strings.Contains(w.Body.String(),"ANDROID_ATTESTATION_PREFLIGHT_FAILED"){t.Fatal(w.Body.String())}
    reject=false
    w=request(t,s,"POST","/android/enroll","a",body,201)
    var row androidDeviceRow
    if err:=json.Unmarshal(w.Body.Bytes(),&row);err!=nil || row.Attested || !row.KeyProofVerified || row.EvidenceStatus!="policy_preflight_passed_unverified"{t.Fatalf("unexpected diagnostic enrollment %+v %v",row,err)}
    var attested int
    if err:=s.db.QueryRow("SELECT attested FROM android_devices WHERE id=?",row.ID).Scan(&attested);err!=nil || attested!=0{t.Fatal("diagnostic conferred trust",err)}
    invalidate=true
    request(t,s,"POST","/android/enroll","a",payload(true),409)
    if calls!=3{t.Fatal("unexpected diagnostic calls",calls)}
    request(t,s,"POST","/android/enroll","a",payload(false),201)
    if calls!=3 || androidViewOnceEnabled(){t.Fatal("key-only path or protected gate changed")}
}

func TestAndroidDiagnosticConfiguration(t *testing.T){
    t.Setenv("BLISS_ANDROID_ATTESTATION_DIAGNOSTIC","")
    if v,err:=newAndroidDiagnosticFromEnv();v!=nil || err!=nil{t.Fatal("default diagnostic enabled",err)}
    t.Setenv("BLISS_ANDROID_ATTESTATION_DIAGNOSTIC","1")
    t.Setenv("BLISS_ANDROID_EVIDENCE_PREFLIGHT","")
    if _,err:=newAndroidDiagnosticFromEnv();err==nil{t.Fatal("missing evidence gate accepted")}
    t.Setenv("BLISS_ANDROID_EVIDENCE_PREFLIGHT","1")
    t.Setenv("BLISS_ANDROID_ATTESTATION_ROOT_SHA256","")
    if _,err:=newAndroidDiagnosticFromEnv();err==nil{t.Fatal("missing root accepted")}
    for key,value:=range map[string]string{
        "ROOT_SHA256":strings.Repeat("a",64),"SIGNER_SHA256":strings.Repeat("b",64),
        "MIN_APP_VERSION":"1","MIN_OS_VERSION":"100000","MIN_OS_PATCH":"202001",
        "MIN_VENDOR_PATCH":"20200101","MIN_BOOT_PATCH":"20200101","REQUIRE_STRONGBOX":"0",
    }{t.Setenv("BLISS_ANDROID_ATTESTATION_"+key,value)}
    if v,err:=newAndroidDiagnosticFromEnv();err!=nil || v==nil{t.Fatal("valid opt-in rejected",err)}
    t.Setenv("BLISS_ANDROID_ATTESTATION_MIN_BOOT_PATCH","20200231")
    if _,err:=newAndroidDiagnosticFromEnv();err==nil{t.Fatal("invalid patch accepted")}
}
