package main

import (
    "crypto/ecdsa"
    "crypto/elliptic"
    "crypto/rand"
    "crypto/sha256"
    "crypto/x509"
    "encoding/base64"
    "encoding/json"
    "strings"
    "testing"
    "time"
)

const proofChallengePath = "/android/session-proof/challenge"
const proofVerifyPath = "/android/session-proof/verify"

type sessionProofFixtureChallenge struct {
    ID string `json:"id"`
    DeviceID string `json:"deviceId"`
    Challenge string `json:"challenge"`
    Expires int64 `json:"expires"`
}

func seedSessionProofDevice(t *testing.T,s *server,id,owner string)*ecdsa.PrivateKey {
    t.Helper()
    key,err:=ecdsa.GenerateKey(elliptic.P256(),rand.Reader)
    if err!=nil{t.Fatal(err)}
    der,err:=x509.MarshalPKIXPublicKey(&key.PublicKey)
    if err!=nil{t.Fatal(err)}
    if _,err:=s.db.Exec("INSERT INTO android_devices(id,user_id,label,capability_version,created,expires) VALUES(?,?,?,1,unixepoch(),unixepoch()+3600)",id,owner,"test device");err!=nil{t.Fatal(err)}
    if _,err:=s.db.Exec("INSERT INTO android_device_keys(device_id,public_key) VALUES(?,?)",id,der);err!=nil{t.Fatal(err)}
    return key
}

func sessionProofJSON(t *testing.T,v any)string{
    t.Helper()
    body,err:=json.Marshal(v);if err!=nil{t.Fatal(err)}
    return string(body)
}

func issueSessionProof(t *testing.T,s *server,session,id string)sessionProofFixtureChallenge{
    t.Helper()
    body:=sessionProofJSON(t,map[string]string{"deviceId":id})
    w:=request(t,s,"POST",proofChallengePath,session,body,201)
    var ch sessionProofFixtureChallenge
    if err:=json.Unmarshal(w.Body.Bytes(),&ch);err!=nil || ch.DeviceID!=id || !androidSessionProofID.MatchString(ch.ID) ||
        !androidSha256Re.MatchString(ch.Challenge) || ch.Expires<=time.Now().Unix() || ch.Expires>time.Now().Unix()+androidSessionProofTTL {
        t.Fatalf("unexpected challenge %+v %v",ch,err)
    }
    return ch
}

func signSessionProofFixture(t *testing.T,key *ecdsa.PrivateKey,ch sessionProofFixtureChallenge)string{
    t.Helper()
    // Independent wire transcript, matching the native SHA256withECDSA call.
    digest:=sha256.Sum256([]byte("bliss.android.session-proof.v1:"+ch.DeviceID+":"+ch.ID+":"+ch.Challenge))
    sig,err:=ecdsa.SignASN1(rand.Reader,key,digest[:])
    if err!=nil{t.Fatal(err)}
    return sessionProofJSON(t,map[string]string{"deviceId":ch.DeviceID,"challengeId":ch.ID,"signature":base64.StdEncoding.EncodeToString(sig)})
}

func TestAndroidSessionProofIsolationAndReplay(t *testing.T){
    s:=fixture(t)
    id:="ad_"+strings.Repeat("1",20)
    key:=seedSessionProofDevice(t,s,id,"a")
    otherID:="ad_"+strings.Repeat("2",20)
    otherKey:=seedSessionProofDevice(t,s,otherID,"a")
    challengeBody:=sessionProofJSON(t,map[string]string{"deviceId":id})
    t.Setenv("BLISS_ANDROID_SESSION_PROOF","")
    request(t,s,"POST",proofChallengePath,"a",challengeBody,404)
    if body:=request(t,s,"GET","/android/devices","a","",200).Body.String();!strings.Contains(body,`"sessionProofAvailable":false`){t.Fatal(body)}
    t.Setenv("BLISS_ANDROID_SESSION_PROOF","1")
    if body:=request(t,s,"GET","/android/devices","a","",200).Body.String();!strings.Contains(body,`"sessionProofAvailable":true`){t.Fatal(body)}
    if _,err:=s.db.Exec("INSERT INTO sessions(hash,user_id,expires) VALUES(?,?,unixepoch()+3600)",digest("a-second"),"a");err!=nil{t.Fatal(err)}
    request(t,s,"POST",proofChallengePath,"",challengeBody,401)
    request(t,s,"POST",proofChallengePath,"b",challengeBody,404)
    ch:=issueSessionProof(t,s,"a",id)
    body:=signSessionProofFixture(t,key,ch)
    request(t,s,"POST",proofVerifyPath,"",body,401)
    request(t,s,"POST",proofVerifyPath,"b",body,409)
    request(t,s,"POST",proofVerifyPath,"a-second",body,409)
    request(t,s,"POST",proofVerifyPath,"a",strings.Replace(body,id,otherID,1),409)
    w:=request(t,s,"POST",proofVerifyPath,"a",body,200)
    var result struct {
        DeviceID string `json:"deviceId"`
        Verified bool `json:"sessionKeyProofVerified"`
        Attested bool `json:"attested"`
        ViewOnce bool `json:"viewOnceGate"`
    }
    if err:=json.Unmarshal(w.Body.Bytes(),&result);err!=nil || result.DeviceID!=id || !result.Verified || result.Attested || result.ViewOnce{t.Fatalf("unexpected result %+v %v",result,err)}
    request(t,s,"POST",proofVerifyPath,"a",body,409)
    wrong:=issueSessionProof(t,s,"a",id)
    request(t,s,"POST",proofVerifyPath,"a",signSessionProofFixture(t,otherKey,wrong),400)
    request(t,s,"POST",proofVerifyPath,"a",signSessionProofFixture(t,key,wrong),409)
    // Domain separation: an enrollment-format signature is not a session proof.
    separated:=issueSessionProof(t,s,"a",id)
    oldDigest:=sha256.Sum256([]byte("bliss.android.enroll.v1:"+separated.ID+":"+separated.Challenge))
    oldSig,err:=ecdsa.SignASN1(rand.Reader,key,oldDigest[:]);if err!=nil{t.Fatal(err)}
    request(t,s,"POST",proofVerifyPath,"a",sessionProofJSON(t,map[string]string{
        "deviceId":id,"challengeId":separated.ID,"signature":base64.StdEncoding.EncodeToString(oldSig),
    }),400)
    var attested,sessions int
    if err:=s.db.QueryRow("SELECT attested FROM android_devices WHERE id=?",id).Scan(&attested);err!=nil || attested!=0 {t.Fatal("unexpected hardware trust",err)}
    if err:=s.db.QueryRow("SELECT count(*) FROM sessions").Scan(&sessions);err!=nil || sessions!=4 {t.Fatal("session state changed",err)}
    if androidViewOnceEnabled(){t.Fatal("view-once gate opened")}
}

func TestAndroidSessionProofExpiryRevocationAndLogout(t *testing.T){
    s:=fixture(t)
    t.Setenv("BLISS_ANDROID_SESSION_PROOF","1")
    id:="ad_"+strings.Repeat("3",20)
    key:=seedSessionProofDevice(t,s,id,"a")
    expired:=issueSessionProof(t,s,"a",id)
    if _,err:=s.db.Exec("UPDATE android_session_proof_challenges SET expires=0 WHERE id=?",expired.ID);err!=nil{t.Fatal(err)}
    request(t,s,"POST",proofVerifyPath,"a",signSessionProofFixture(t,key,expired),409)
    revoke:=issueSessionProof(t,s,"a",id)
    request(t,s,"DELETE","/android/devices/"+id,"a","",200)
    request(t,s,"POST",proofVerifyPath,"a",signSessionProofFixture(t,key,revoke),409)
    request(t,s,"POST",proofChallengePath,"a",sessionProofJSON(t,map[string]string{"deviceId":id}),404)
    id="ad_"+strings.Repeat("4",20)
    key=seedSessionProofDevice(t,s,id,"a")
    expiryDevice:=issueSessionProof(t,s,"a",id)
    if _,err:=s.db.Exec("UPDATE android_devices SET expires=0 WHERE id=?",id);err!=nil{t.Fatal(err)}
    request(t,s,"POST",proofVerifyPath,"a",signSessionProofFixture(t,key,expiryDevice),409)
    id="ad_"+strings.Repeat("5",20)
    key=seedSessionProofDevice(t,s,id,"a")
    logout:=issueSessionProof(t,s,"a",id)
    request(t,s,"POST","/auth/logout","a","",200)
    request(t,s,"POST",proofVerifyPath,"a",signSessionProofFixture(t,key,logout),401)
    var count int
    if err:=s.db.QueryRow("SELECT count(*) FROM android_session_proof_challenges WHERE user_id='a'").Scan(&count);err!=nil || count!=0{t.Fatal("logout did not cascade",err)}
}

func TestAndroidSessionProofLimit(t *testing.T){
    s:=fixture(t)
    t.Setenv("BLISS_ANDROID_SESSION_PROOF","1")
    id:="ad_"+strings.Repeat("6",20)
    key:=seedSessionProofDevice(t,s,id,"a")
    for i:=0;i<androidSessionProofLimit;i++{
        ch:=issueSessionProof(t,s,"a",id)
        request(t,s,"POST",proofVerifyPath,"a",signSessionProofFixture(t,key,ch),200)
    }
    request(t,s,"POST",proofChallengePath,"a",sessionProofJSON(t,map[string]string{"deviceId":id}),429)
    if _,err:=s.db.Exec("UPDATE android_session_proof_challenges SET expires=0");err!=nil{t.Fatal(err)}
    issueSessionProof(t,s,"a",id)
    var count int
    if err:=s.db.QueryRow("SELECT count(*) FROM android_session_proof_challenges").Scan(&count);err!=nil || count!=1{t.Fatal("expired challenges not cleaned",err)}
}
