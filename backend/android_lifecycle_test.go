package main

import (
    "encoding/json"
    "fmt"
    "net/url"
    "strings"
    "testing"
)

func lifecycleProofCounts(t *testing.T,s *server,device string,wantSession,wantPairing int){
    t.Helper()
    for _,test:=range []struct{query string;want int}{
        {"SELECT count(*) FROM android_session_proof_challenges WHERE device_id=?",wantSession},
        {"SELECT count(*) FROM android_pairing_challenges WHERE device_id=?",wantPairing},
    }{
        var count int
        if err:=s.db.QueryRow(test.query,device).Scan(&count);err!=nil || count!=test.want{t.Fatalf("proof count for %s: %d want %d err=%v",device,count,test.want,err)}
    }
}

func TestAndroidLifecycleInvalidatesOnlyAffectedProofs(t *testing.T){
    s:=fixture(t)
    if err:=migrateAndroidSchema(s.db);err!=nil{t.Fatal("repeat migration",err)}
    t.Setenv("BLISS_ANDROID_SESSION_PROOF","1")
    t.Setenv("BLISS_ANDROID_E2EE_PAIRING","1")
    t.Setenv("BLISS_ANDROID_PAIRING_ORIGIN",pairingTestOrigin)
    a:="ad_"+strings.Repeat("a",20)
    b:="ad_"+strings.Repeat("b",20)
    ea,eb:=strings.Repeat("a",24),strings.Repeat("b",24)
    seedSessionProofDevice(t,s,a,"a")
    seedSessionProofDevice(t,s,b,"a")
    seedPairingE2EE(t,s,ea,"a",0)
    seedPairingE2EE(t,s,eb,"a",0)
    issueSessionProof(t,s,"a",a);issuePairing(t,s,a,ea)
    issueSessionProof(t,s,"a",b);issuePairing(t,s,b,eb)
    // Ordinary activity and idempotent writes are not lifecycle changes.
    if _,err:=s.db.Exec("UPDATE user_devices SET last_seen=unixepoch(),revoked=revoked WHERE id=?",ea);err!=nil{t.Fatal(err)}
    lifecycleProofCounts(t,s,a,1,1)
    // E2EE unlink invalidates pairing only; separate native key ownership
    // is deliberately not revoked or removed.
    request(t,s,"DELETE","/devices/"+ea,"a","",200)
    lifecycleProofCounts(t,s,a,1,0)
    lifecycleProofCounts(t,s,b,1,1)
    request(t,s,"DELETE","/android/devices/"+b,"b","",404)
    lifecycleProofCounts(t,s,b,1,1)
    request(t,s,"DELETE","/android/devices/"+b,"a","",200)
    lifecycleProofCounts(t,s,b,0,0)
    var revoked int
    if err:=s.db.QueryRow("SELECT revoked FROM user_devices WHERE id=?",eb).Scan(&revoked);err!=nil || revoked!=0{t.Fatal("native revocation unlinked E2EE",err)}
    if err:=s.db.QueryRow("SELECT revoked FROM android_devices WHERE id=?",a).Scan(&revoked);err!=nil || revoked!=0{t.Fatal("E2EE unlink revoked native key",err)}
    // Replacing or removing the native key invalidates both kinds of proof.
    issuePairing(t,s,a,eb)
    if _,err:=s.db.Exec("UPDATE android_device_keys SET public_key=public_key||X'01' WHERE device_id=?",a);err!=nil{t.Fatal(err)}
    lifecycleProofCounts(t,s,a,0,0)
}

func TestAndroidLifecycleRevocationRollback(t *testing.T){
    s:=fixture(t)
    t.Setenv("BLISS_ANDROID_SESSION_PROOF","1")
    t.Setenv("BLISS_ANDROID_E2EE_PAIRING","1")
    t.Setenv("BLISS_ANDROID_PAIRING_ORIGIN",pairingTestOrigin)
    id:="ad_"+strings.Repeat("c",20)
    enc:=strings.Repeat("c",24)
    seedSessionProofDevice(t,s,id,"a")
    seedPairingE2EE(t,s,enc,"a",0)
    issueSessionProof(t,s,"a",id)
    issuePairing(t,s,id,enc)
    if _,err:=s.db.Exec("CREATE TRIGGER reject_proof_delete BEFORE DELETE ON android_pairing_challenges BEGIN SELECT RAISE(ABORT,'test rollback'); END");err!=nil{t.Fatal(err)}
    request(t,s,"DELETE","/android/devices/"+id,"a","",500)
    lifecycleProofCounts(t,s,id,1,1)
    var revoked int
    if err:=s.db.QueryRow("SELECT revoked FROM android_devices WHERE id=?",id).Scan(&revoked);err!=nil || revoked!=0{t.Fatal("partial revocation",err)}
    if _,err:=s.db.Exec("DROP TRIGGER reject_proof_delete");err!=nil{t.Fatal(err)}
    request(t,s,"DELETE","/android/devices/"+id,"a","",200)
    lifecycleProofCounts(t,s,id,0,0)
}

func TestAndroidLifecycleSessionCleanup(t *testing.T){
    s:=fixture(t)
    t.Setenv("BLISS_ANDROID_SESSION_PROOF","1")
    t.Setenv("BLISS_ANDROID_E2EE_PAIRING","1")
    t.Setenv("BLISS_ANDROID_PAIRING_ORIGIN",pairingTestOrigin)
    id:="ad_"+strings.Repeat("d",20)
    enc:=strings.Repeat("d",24)
    seedSessionProofDevice(t,s,id,"a")
    seedPairingE2EE(t,s,enc,"a",0)
    if _,err:=s.db.Exec("INSERT INTO sessions(hash,user_id,expires) VALUES(?,?,unixepoch()+3600)",digest("a-other"),"a");err!=nil{t.Fatal(err)}
    request(t,s,"POST","/android/challenge","a","",201)
    request(t,s,"POST","/android/challenge","a-other","",201)
    issueSessionProof(t,s,"a",id)
    issueSessionProof(t,s,"a-other",id)
    issuePairing(t,s,id,enc)
    if _,err:=s.db.Exec("UPDATE sessions SET expires=expires-1 WHERE hash=?",digest("a"));err!=nil{t.Fatal(err)}
    lifecycleProofCounts(t,s,id,1,0)
    var count int
    if err:=s.db.QueryRow("SELECT count(*) FROM android_challenges WHERE user_id='a'").Scan(&count);err!=nil || count!=1{t.Fatal("session reduction failed to isolate enrollment challenges",err)}
    request(t,s,"POST","/auth/logout","a-other","",200)
    lifecycleProofCounts(t,s,id,0,0)
    if err:=s.db.QueryRow("SELECT count(*) FROM android_challenges WHERE user_id='a'").Scan(&count);err!=nil || count!=0{t.Fatal("logout orphaned enrollment nonce",err)}
}

func TestAndroidRetiredPaginationAndStatus(t *testing.T){
    s:=fixture(t)
    for i:=0;i<13;i++{
        id:=fmt.Sprintf("ad_%020x",i)
        // All have identical creation time to exercise the ID tie breaker.
        if _,err:=s.db.Exec("INSERT INTO android_devices(id,user_id,label,created,expires,revoked) VALUES(?,?,?,1,0,?)",id,"a","retired",i%2);err!=nil{t.Fatal(err)}
    }
    active:="ad_"+strings.Repeat("f",20)
    seedSessionProofDevice(t,s,active,"a")
    foreign:="ad_"+strings.Repeat("e",20)
    seedSessionProofDevice(t,s,foreign,"b")
    if _,err:=s.db.Exec("UPDATE android_devices SET revoked=1 WHERE id=?",foreign);err!=nil{t.Fatal(err)}
    type page struct {
        Devices []androidDeviceRow `json:"devices"`
        RetiredView bool `json:"retiredView"`
        Next *struct{Created int64 `json:"created"`; ID string `json:"id"`} `json:"retiredNext"`
    }
    var result page
    w:=request(t,s,"GET","/android/devices?state=retired","a","",200)
    if err:=json.Unmarshal(w.Body.Bytes(),&result);err!=nil || !result.RetiredView || len(result.Devices)!=10 || result.Next==nil{t.Fatalf("invalid first page %+v %v",result,err)}
    seen:=map[string]bool{}
    for _,d:=range result.Devices{if d.ID==active || d.ID==foreign || !d.Expired{t.Fatal("wrong retired row",d)};seen[d.ID]=true}
    query:=fmt.Sprintf("/android/devices?state=retired&beforeCreated=%d&beforeId=%s",result.Next.Created,url.QueryEscape(result.Next.ID))
    result=page{}
    w=request(t,s,"GET",query,"a","",200)
    if err:=json.Unmarshal(w.Body.Bytes(),&result);err!=nil || len(result.Devices)!=3 || result.Next!=nil{t.Fatalf("invalid second page %+v %v",result,err)}
    for _,d:=range result.Devices{if seen[d.ID] || d.ID==active || d.ID==foreign{t.Fatal("duplicate or unrelated row",d)}}
    request(t,s,"GET","/android/devices?state=retired&beforeCreated=1","a","",400)
    request(t,s,"GET","/android/devices?state=unknown","a","",400)
    request(t,s,"GET","/android/devices/"+foreign,"a","",404)
    request(t,s,"GET","/android/devices/"+active,"","",401)
    if body:=request(t,s,"GET","/android/devices/"+active,"a","",200).Body.String();!strings.Contains(body,`"retired":false`){t.Fatal(body)}
    if body:=request(t,s,"GET","/android/devices/ad_00000000000000000000","a","",200).Body.String();!strings.Contains(body,`"retired":true`){t.Fatal(body)}
}
