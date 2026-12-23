package main

import (
    "crypto/ecdsa"
    "crypto/elliptic"
    "crypto/rand"
    "crypto/sha256"
    "encoding/base64"
    "encoding/json"
    "strings"
    "testing"
)

const pairingChallengePath="/android/pairing/challenge"
const pairingVerifyPath="/android/pairing/verify"
const pairingTestOrigin="https://bliss.example.test:8090"

type pairingTestChallenge struct {
    ID string `json:"id"`
    DeviceID string `json:"deviceId"`
    E2EEID string `json:"e2eeId"`
    Origin string `json:"origin"`
    Challenge string `json:"challenge"`
    AndroidHash string `json:"androidHash"`
    E2EEHash string `json:"e2eeHash"`
}

func pairingTestKey(t *testing.T)(*ecdsa.PrivateKey,string){
    t.Helper()
    key,err:=ecdsa.GenerateKey(elliptic.P256(),rand.Reader)
    if err!=nil{t.Fatal(err)}
    return key,base64.RawURLEncoding.EncodeToString(elliptic.Marshal(elliptic.P256(),key.X,key.Y))
}

func seedPairingE2EE(t *testing.T,s *server,id,owner string,backup int)*ecdsa.PrivateKey{
    t.Helper()
    _,enc:=pairingTestKey(t)
    key,sig:=pairingTestKey(t)
    if _,err:=s.db.Exec("INSERT INTO user_devices(id,user_id,enc,sig,created,last_seen,backup) VALUES(?,?,?,?,unixepoch(),unixepoch(),?)",id,owner,enc,sig,backup);err!=nil{t.Fatal(err)}
    return key
}

func pairingRequestBody(t *testing.T,device,e2ee,origin string)string{
    return sessionProofJSON(t,map[string]string{"deviceId":device,"e2eeId":e2ee,"origin":origin})
}

func issuePairing(t *testing.T,s *server,device,e2ee string)pairingTestChallenge{
    t.Helper()
    w:=request(t,s,"POST",pairingChallengePath,"a",pairingRequestBody(t,device,e2ee,pairingTestOrigin),201)
    var ch pairingTestChallenge
    if err:=json.Unmarshal(w.Body.Bytes(),&ch);err!=nil || ch.DeviceID!=device || ch.E2EEID!=e2ee || ch.Origin!=pairingTestOrigin ||
        !androidPairingID.MatchString(ch.ID) || !androidSha256Re.MatchString(ch.AndroidHash) ||
        !androidSha256Re.MatchString(ch.E2EEHash) || !androidSha256Re.MatchString(ch.Challenge){t.Fatalf("bad challenge %+v %v",ch,err)}
    return ch
}

func signPairingTest(t *testing.T,ch pairingTestChallenge,native,signing *ecdsa.PrivateKey)string{
    t.Helper()
    // Independent transcript matching the Android and WebCrypto clients.
    hash:=sha256.Sum256([]byte(strings.Join([]string{"bliss.android.e2ee-pair.v1",ch.Origin,ch.DeviceID,ch.E2EEID,ch.ID,ch.Challenge,ch.AndroidHash,ch.E2EEHash},"|")))
    a,err:=ecdsa.SignASN1(rand.Reader,native,hash[:])
    if err!=nil{t.Fatal(err)}
    r,s,err:=ecdsa.Sign(rand.Reader,signing,hash[:])
    if err!=nil{t.Fatal(err)}
    raw:=make([]byte,64);r.FillBytes(raw[:32]);s.FillBytes(raw[32:])
    return sessionProofJSON(t,map[string]string{"challengeId":ch.ID,"deviceId":ch.DeviceID,"e2eeId":ch.E2EEID,
        "androidSignature":base64.StdEncoding.EncodeToString(a),"e2eeSignature":base64.RawURLEncoding.EncodeToString(raw)})
}

func TestAndroidPairingDualProof(t *testing.T){
    s:=fixture(t)
    device:="ad_"+strings.Repeat("1",20)
    e2ee:=strings.Repeat("2",24)
    native:=seedSessionProofDevice(t,s,device,"a")
    signing:=seedPairingE2EE(t,s,e2ee,"a",0)
    body:=pairingRequestBody(t,device,e2ee,pairingTestOrigin)
    t.Setenv("BLISS_ANDROID_E2EE_PAIRING","")
    request(t,s,"POST",pairingChallengePath,"a",body,404)
    t.Setenv("BLISS_ANDROID_E2EE_PAIRING","1")
    t.Setenv("BLISS_ANDROID_PAIRING_ORIGIN","http://bliss.example.test")
    request(t,s,"POST",pairingChallengePath,"a",body,404)
    t.Setenv("BLISS_ANDROID_PAIRING_ORIGIN",pairingTestOrigin)
    request(t,s,"POST",pairingChallengePath,"a",pairingRequestBody(t,device,e2ee,"https://other.example.test"),400)
    request(t,s,"POST",pairingChallengePath,"b",body,404)
    request(t,s,"POST",pairingChallengePath,"",body,401)
    if _,err:=s.db.Exec("INSERT INTO sessions(hash,user_id,expires) VALUES(?,?,unixepoch()+3600)",digest("a-second"),"a");err!=nil{t.Fatal(err)}
    ch:=issuePairing(t,s,device,e2ee)
    proof:=signPairingTest(t,ch,native,signing)
    request(t,s,"POST",pairingVerifyPath,"a-second",proof,409)
    request(t,s,"POST",pairingVerifyPath,"b",proof,409)
    w:=request(t,s,"POST",pairingVerifyPath,"a",proof,200)
    if !strings.Contains(w.Body.String(),`"pairingProofVerified":true`) || !strings.Contains(w.Body.String(),`"attested":false`) || !strings.Contains(w.Body.String(),`"viewOnceGate":false`){t.Fatal(w.Body.String())}
    request(t,s,"POST",pairingVerifyPath,"a",proof,409)
    wrong:=issuePairing(t,s,device,e2ee)
    request(t,s,"POST",pairingVerifyPath,"a",signPairingTest(t,wrong,native,native),400)
    request(t,s,"POST",pairingVerifyPath,"a",signPairingTest(t,wrong,native,signing),409)
    wrongNative:=issuePairing(t,s,device,e2ee)
    request(t,s,"POST",pairingVerifyPath,"a",signPairingTest(t,wrongNative,signing,signing),400)
    changed:=issuePairing(t,s,device,e2ee)
    changed.Origin="https://other.example.test"
    request(t,s,"POST",pairingVerifyPath,"a",signPairingTest(t,changed,native,signing),400)
    var attested int
    if err:=s.db.QueryRow("SELECT attested FROM android_devices WHERE id=?",device).Scan(&attested);err!=nil || attested!=0 || androidViewOnceEnabled(){t.Fatal("pairing elevated trust",err)}
}

func TestAndroidPairingLifecycle(t *testing.T){
    s:=fixture(t)
    t.Setenv("BLISS_ANDROID_E2EE_PAIRING","1")
    t.Setenv("BLISS_ANDROID_PAIRING_ORIGIN",pairingTestOrigin)
    device:="ad_"+strings.Repeat("3",20)
    e2ee:=strings.Repeat("4",24)
    native:=seedSessionProofDevice(t,s,device,"a")
    signing:=seedPairingE2EE(t,s,e2ee,"a",0)
    other:=strings.Repeat("5",24)
    seedPairingE2EE(t,s,other,"b",0)
    request(t,s,"POST",pairingChallengePath,"a",pairingRequestBody(t,device,other,pairingTestOrigin),404)
    backup:=strings.Repeat("6",24)
    seedPairingE2EE(t,s,backup,"a",1)
    request(t,s,"POST",pairingChallengePath,"a",pairingRequestBody(t,device,backup,pairingTestOrigin),404)
    ch:=issuePairing(t,s,device,e2ee)
    _,newEnc:=pairingTestKey(t)
    if _,err:=s.db.Exec("UPDATE user_devices SET enc=? WHERE id=?",newEnc,e2ee);err!=nil{t.Fatal(err)}
    // Lifecycle invalidation now removes the outstanding challenge atomically.
    request(t,s,"POST",pairingVerifyPath,"a",signPairingTest(t,ch,native,signing),409)
    ch=issuePairing(t,s,device,e2ee)
    if _,err:=s.db.Exec("UPDATE android_pairing_challenges SET expires=0 WHERE id=?",ch.ID);err!=nil{t.Fatal(err)}
    request(t,s,"POST",pairingVerifyPath,"a",signPairingTest(t,ch,native,signing),409)
    ch=issuePairing(t,s,device,e2ee)
    if _,err:=s.db.Exec("UPDATE user_devices SET revoked=1 WHERE id=?",e2ee);err!=nil{t.Fatal(err)}
    request(t,s,"POST",pairingVerifyPath,"a",signPairingTest(t,ch,native,signing),409)
    request(t,s,"POST",pairingChallengePath,"a",pairingRequestBody(t,device,e2ee,pairingTestOrigin),404)
    e2ee=strings.Repeat("7",24)
    signing=seedPairingE2EE(t,s,e2ee,"a",0)
    ch=issuePairing(t,s,device,e2ee)
    request(t,s,"DELETE","/android/devices/"+device,"a","",200)
    request(t,s,"POST",pairingVerifyPath,"a",signPairingTest(t,ch,native,signing),409)
    request(t,s,"POST","/auth/logout","a","",200)
    var count int
    if err:=s.db.QueryRow("SELECT count(*) FROM android_pairing_challenges WHERE user_id='a'").Scan(&count);err!=nil || count!=0{t.Fatal("logout did not cascade",err)}
}
