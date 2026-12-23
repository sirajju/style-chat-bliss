package main

import (
    "context"
    "crypto/sha256"
    "encoding/hex"
    "encoding/json"
    "encoding/pem"
    "errors"
    "net/http"
    "testing"
    "time"
)

func androidTestRootFeed(t *testing.T, der ...[]byte) []byte {
    t.Helper()
    encoded:=make([]string,0,len(der))
    for _,raw:=range der {
        encoded=append(encoded,string(pem.EncodeToMemory(&pem.Block{Type:"CERTIFICATE",Bytes:raw})))
    }
    b,err:=json.Marshal(encoded)
    if err!=nil {t.Fatal(err)}
    return b
}

func TestAndroidPublishedRootsPinning(t *testing.T) {
    old:=generateAndroidPreflightFixture(t,1,false)
    rotated:=generateAndroidPreflightFixture(t,1,false)
    oldHash,newHash:=sha256.Sum256(old.chain[2]),sha256.Sum256(rotated.chain[2])
    pins,err:=parseAndroidRootPins([]string{hex.EncodeToString(oldHash[:])})
    if err!=nil {t.Fatal(err)}
    feed:=androidTestRootFeed(t,old.chain[2],rotated.chain[2])
    roots,err:=parseAndroidPublishedRoots(feed,pins)
    if err!=nil || len(roots)!=1 || sha256.Sum256(roots[0].Raw)!=oldHash {t.Fatal("unpinned root accepted or pinned root missing",err)}
    both,err:=parseAndroidRootPins([]string{hex.EncodeToString(oldHash[:]),hex.EncodeToString(newHash[:])})
    if err!=nil {t.Fatal(err)}
    roots,err=parseAndroidPublishedRoots(feed,both)
    if err!=nil || len(roots)!=2 {t.Fatal("rotation overlap rejected",err)}
    roots,err=parseAndroidPublishedRoots(androidTestRootFeed(t,rotated.chain[2]),both)
    if err!=nil || len(roots)!=1 || sha256.Sum256(roots[0].Raw)!=newHash {t.Fatal("withdrawn root retained",err)}
    if _,err:=parseAndroidPublishedRoots(androidTestRootFeed(t,rotated.chain[2]),pins);err==nil{t.Fatal("unpinned replacement trusted")}
    if _,err:=parseAndroidPublishedRoots(androidTestRootFeed(t,old.chain[2],old.chain[2]),pins);err==nil{t.Fatal("duplicate published root accepted")}
    if _,err:=parseAndroidPublishedRoots([]byte(`["invalid"]`),pins);err==nil{t.Fatal("malformed root accepted")}
    if _,err:=parseAndroidRootPins([]string{hex.EncodeToString(oldHash[:]),hex.EncodeToString(oldHash[:])});err==nil{t.Fatal("duplicate pin accepted")}
    leafHash:=sha256.Sum256(old.chain[0])
    badPins:=map[[32]byte]struct{}{leafHash:{}}
    if _,err:=parseAndroidPublishedRoots(androidTestRootFeed(t,old.chain[0]),badPins);err==nil{t.Fatal("non-CA accepted")}
}

func TestAndroidFeedExpiry(t *testing.T) {
    now:=time.Date(2026,12,20,10,0,0,0,time.UTC)
    h:=http.Header{"Date":{now.Add(-time.Minute).Format(http.TimeFormat)},"Cache-Control":{"public, max-age=600"},"Age":{"120"}}
    expiry,err:=androidFeedExpiry(h,now)
    if err!=nil || !expiry.Equal(now.Add(8*time.Minute)) {t.Fatal(expiry,err)}
    h.Del("Age")
    expiry,err=androidFeedExpiry(h,now)
    if err!=nil || !expiry.Equal(now.Add(9*time.Minute)) {t.Fatal(expiry,err)}
    h.Set("Cache-Control","max-age=999999")
    expiry,err=androidFeedExpiry(h,now)
    if err!=nil || !expiry.Equal(now.Add(24*time.Hour-time.Minute)) {t.Fatal("TTL not capped",expiry,err)}
    for _,cc:=range []string{"","no-store, max-age=600","no-cache, max-age=600","max-age=0","max-age=600, max-age=120","max-age=garbage","max-age=30"} {
        h.Set("Cache-Control",cc)
        if _,err:=androidFeedExpiry(h,now);err==nil {t.Fatalf("accepted invalid feed directive %q",cc)}
    }
    h.Set("Cache-Control","max-age=600")
    h.Set("Age","600")
    if _,err:=androidFeedExpiry(h,now);err==nil {t.Fatal("expired upstream cached body accepted")}
    h.Del("Age");h.Set("Date",now.Add(time.Minute).Format(http.TimeFormat))
    if _,err:=androidFeedExpiry(h,now);err==nil {t.Fatal("future feed date accepted")}
}

func TestAndroidTrustMaterialCache(t *testing.T) {
    f:=generateAndroidPreflightFixture(t,1,false)
    now:=f.now
    hash:=sha256.Sum256(f.chain[2])
    rootFeed:=androidTestRootFeed(t,f.chain[2])
    status:=[]byte(`{"entries":{}}`)
    requests:=0
    offline:=false
    c:=&androidTrustMaterialCache{
        pins:map[[32]byte]struct{}{hash:{}},
        now:func()time.Time{return now},
        fetch:func(ctx context.Context,url string,bound int64)(androidTrustFeed,error){
            requests++
            if offline {return androidTrustFeed{},errors.New("offline")}
            switch url {
            case androidRootsURL:
                if bound!=androidRootsMaxBytes {t.Fatal("root size bound")}
                return androidTrustFeed{rootFeed,now.Add(10*time.Minute)},nil
            case androidStatusURL:
                if bound!=androidMaxRevocationBytes {t.Fatal("status size bound")}
                return androidTrustFeed{status,now.Add(time.Minute)},nil
            default:t.Fatal("unexpected destination");return androidTrustFeed{},errors.New("unexpected destination")
            }
        },
    }
    verify:=func()error{_,err:=c.preflight(context.Background(),f.chain,f.spki,f.challenge);return err}
    if err:=verify();err!=nil || requests!=2 {t.Fatal("initial refresh",requests,err)}
    now=now.Add(30*time.Second)
    if err:=verify();err!=nil || requests!=2 {t.Fatal("unnecessary refresh",requests,err)}
    now=now.Add(31*time.Second)
    offline=true
    if err:=verify();err==nil || requests!=3 {t.Fatal("stale data accepted when offline",requests,err)}
    if err:=verify();err==nil || requests!=3 {t.Fatal("missing refresh backoff",requests,err)}
    offline=false;now=now.Add(31*time.Second)
    status=[]byte(`{"entries":{"c":{"status":"REVOKED"}}}`)
    if err:=verify();err==nil || requests!=5 {t.Fatal("revoked chain accepted after refresh",requests,err)}
    if err:=verify();err==nil || requests!=5 {t.Fatal("revoked chain accepted from cache",requests,err)}
    now=now.Add(time.Minute+time.Second)
    status=[]byte(`{"entries":{}}`)
    if err:=verify();err!=nil || requests!=7 {t.Fatal("fresh snapshot not applied",requests,err)}
}

func TestAndroidTrustFetcherRefusesUnknownURL(t *testing.T) {
    fetch:=newAndroidTrustFetcher()
    if _,err:=fetch(context.Background(),"https://example.invalid",100);err==nil {t.Fatal("unexpected URL accepted")}
    if _,err:=fetch(context.Background(),androidRootsURL,0);err==nil {t.Fatal("invalid size bound accepted")}
}
