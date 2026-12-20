package main

// A2 trust material, independent of enrolling devices. No production caller
// is registered yet. The cache is in memory only and never grants trust.

import (
    "bytes"
    "context"
    "crypto/sha256"
    "crypto/tls"
    "crypto/x509"
    "encoding/hex"
    "encoding/json"
    "encoding/pem"
    "errors"
    "io"
    "net/http"
    "strconv"
    "strings"
    "sync"
    "time"
)

const (
    androidRootsURL = "https://android.googleapis.com/attestation/root"
    androidStatusURL = "https://android.googleapis.com/attestation/status"
    androidRootsMaxBytes = 256 * 1024
    androidFeedTimeout = 15 * time.Second
)

// Exact certificate SHA-256 pins are independent operator configuration.
// The official feed can remove old roots or publish new ones; newly
// published certificates do not become trusted until explicitly pinned.
func parseAndroidPublishedRoots(raw []byte, pins map[[32]byte]struct{}) ([]*x509.Certificate, error) {
    var published []string
    if len(raw)==0 || len(raw)>androidRootsMaxBytes || len(pins)==0 || len(pins)>androidMaxAttestationCerts ||
        json.Unmarshal(raw,&published)!=nil || len(published)==0 || len(published)>androidMaxAttestationCerts {
        return nil, errors.New("invalid Android root feed or pin set")
    }
    seen:=make(map[[32]byte]struct{},len(published))
    roots:=make([]*x509.Certificate,0,len(pins))
    for _, encoded:=range published {
        rawPEM:=bytes.TrimSpace([]byte(encoded))
        if !bytes.HasPrefix(rawPEM,[]byte("-----BEGIN CERTIFICATE-----")) {
            return nil,errors.New("invalid Android root PEM")
        }
        block,rest:=pem.Decode(rawPEM)
        if block==nil || block.Type!="CERTIFICATE" || len(block.Headers)!=0 || len(bytes.TrimSpace(rest))!=0 ||
            len(block.Bytes)==0 || len(block.Bytes)>androidMaxAttestationCertBytes {
            return nil, errors.New("invalid Android root PEM")
        }
        hash:=sha256.Sum256(block.Bytes)
        if _,duplicate:=seen[hash];duplicate { return nil,errors.New("duplicate Android root certificate") }
        seen[hash]=struct{}{}
        if _,pinned:=pins[hash];!pinned { continue }
        cert,err:=x509.ParseCertificate(block.Bytes)
        if err!=nil || !cert.IsCA || !cert.BasicConstraintsValid || cert.CheckSignatureFrom(cert)!=nil ||
            !bytes.Equal(cert.RawIssuer,cert.RawSubject) {
            return nil,errors.New("unsupported or invalid pinned Android root")
        }
        roots=append(roots,cert)
    }
    if len(roots)==0 { return nil,errors.New("no pinned Android roots published") }
    return roots,nil
}

func parseAndroidRootPins(values []string) (map[[32]byte]struct{},error) {
    if len(values)==0 || len(values)>androidMaxAttestationCerts {return nil,errors.New("invalid Android root pin count")}
    pins:=make(map[[32]byte]struct{},len(values))
    for _,value:=range values {
        if len(value)!=64 {return nil,errors.New("invalid Android root pin")}
        raw,err:=hex.DecodeString(value)
        if err!=nil {return nil,errors.New("invalid Android root pin")}
        var hash [32]byte
        copy(hash[:],raw)
        if _,exists:=pins[hash];exists {return nil,errors.New("duplicate Android root pin")}
        pins[hash]=struct{}{}
    }
    return pins,nil
}

// Require explicit upstream cache lifetime for the revocation feed and cap it.
// Date and Age account for responses already cached upstream. No cache lifetime
// is invented; a bad/missing header or expired response fails closed.
func androidFeedExpiry(h http.Header, now time.Time) (time.Time,error) {
    var maxAge int64=-1
    for _,line:=range h.Values("Cache-Control") {
        for _,directive:=range strings.Split(line,",") {
            k,v,hasValue:=strings.Cut(strings.TrimSpace(directive),"=")
            switch strings.ToLower(strings.TrimSpace(k)) {
            case "no-cache","no-store":
                return time.Time{},errors.New("Android feed not cacheable")
            case "max-age":
                if !hasValue || maxAge>=0 {return time.Time{},errors.New("ambiguous Android feed cache lifetime")}
                n,err:=strconv.ParseInt(strings.Trim(strings.TrimSpace(v),"\""),10,64)
                if err!=nil || n<=0 {return time.Time{},errors.New("invalid Android feed cache lifetime")}
                maxAge=n
            }
        }
    }
    if maxAge<0 {return time.Time{},errors.New("missing Android feed cache lifetime")}
    dates:=h.Values("Date")
    if len(dates)!=1 {return time.Time{},errors.New("invalid Android feed date")}
    date,err:=http.ParseTime(dates[0])
    if err!=nil || date.After(now) {return time.Time{},errors.New("invalid Android feed date")}
    ages:=h.Values("Age")
    var ageSeconds int64
    if len(ages)>1 {return time.Time{},errors.New("ambiguous Android feed age")}
    if len(ages)==1 {
        ageSeconds,err=strconv.ParseInt(ages[0],10,64)
        if err!=nil || ageSeconds<0 {return time.Time{},errors.New("invalid Android feed age")}
    }
    // Compare in seconds before multiplying to guard against overflow.
    capSeconds:=int64(androidMaxRevocationAge/time.Second)
    if maxAge>capSeconds {maxAge=capSeconds}
    if ageSeconds>=maxAge {return time.Time{},errors.New("stale Android feed")}
    expiryByAge:=now.Add(time.Duration(maxAge-ageSeconds)*time.Second)
    expiryByDate:=date.Add(time.Duration(maxAge)*time.Second)
    if expiryByDate.Before(expiryByAge) {expiryByAge=expiryByDate}
    if !now.Before(expiryByAge) {return time.Time{},errors.New("stale Android feed")}
    return expiryByAge,nil
}

type androidTrustFeed struct {
    body []byte
    expiry time.Time
}

type androidTrustFetcher func(context.Context,string,int64) (androidTrustFeed,error)

// Fixed destinations, no redirects, cookie jar, request-controlled URL,
// or authentication data. The standard TLS verifier remains enabled.
func newAndroidTrustFetcher() androidTrustFetcher {
    transport:=&http.Transport{
        TLSClientConfig:&tls.Config{MinVersion:tls.VersionTLS12},
        TLSHandshakeTimeout:5*time.Second,
        ResponseHeaderTimeout:5*time.Second,
        IdleConnTimeout:30*time.Second,
        MaxResponseHeaderBytes:32*1024,
        DisableCompression:true,
    }
    client:=&http.Client{
        Transport:transport,Timeout:androidFeedTimeout,
        CheckRedirect:func(*http.Request,[]*http.Request) error{return http.ErrUseLastResponse},
    }
    return func(ctx context.Context,endpoint string,bound int64)(androidTrustFeed,error){
        if endpoint!=androidRootsURL && endpoint!=androidStatusURL {return androidTrustFeed{},errors.New("invalid Android feed endpoint")}
        if bound<=0 || bound>androidMaxRevocationBytes {return androidTrustFeed{},errors.New("invalid Android feed size bound")}
        req,err:=http.NewRequestWithContext(ctx,http.MethodGet,endpoint,nil)
        if err!=nil {return androidTrustFeed{},err}
        req.Header.Set("Accept","application/json")
        req.Header.Set("Accept-Encoding","identity")
        response,err:=client.Do(req)
        if err!=nil {return androidTrustFeed{},err}
        defer response.Body.Close()
        if response.StatusCode!=http.StatusOK ||
            (response.Header.Get("Content-Encoding")!="" && !strings.EqualFold(response.Header.Get("Content-Encoding"),"identity")) {
            return androidTrustFeed{},errors.New("Android feed unavailable or unsupported encoding")
        }
        // Account for time spent reading the bounded body when using max-age.
        receivedAt:=time.Now()
        expiry,err:=androidFeedExpiry(response.Header,receivedAt)
        if err!=nil {return androidTrustFeed{},err}
        raw,err:=io.ReadAll(io.LimitReader(response.Body,bound+1))
        if err!=nil || int64(len(raw))>bound || len(raw)==0 || !time.Now().Before(expiry) {
            return androidTrustFeed{},errors.New("invalid or stale Android feed body")
        }
        return androidTrustFeed{body:raw,expiry:expiry},nil
    }
}

type androidTrustMaterialCache struct {
    mu sync.Mutex
    pins map[[32]byte]struct{}
    fetch androidTrustFetcher
    now func() time.Time
    roots []*x509.Certificate
    revocation androidRevocationSnapshot
    expiry time.Time
    retryAfter time.Time
}

func newAndroidTrustMaterialCache(pinValues []string)(*androidTrustMaterialCache,error) {
    pins,err:=parseAndroidRootPins(pinValues)
    if err!=nil {return nil,err}
    return &androidTrustMaterialCache{pins:pins,fetch:newAndroidTrustFetcher(),now:time.Now},nil
}

// Refresh is serialized, and both feeds must be fresh and valid before replacing
// the cache. Failed refresh never extends expiry or reuses stale data.
// Keep the roots/status internal rather than exposing mutable objects.
func (c *androidTrustMaterialCache) preflight(ctx context.Context,chain [][]byte,spki,challenge []byte)(androidAttestationPreflight,error){
    if len(chain)==0 || len(chain)>androidMaxAttestationCerts || len(spki)==0 || len(spki)>512 || len(challenge)!=32 {
        return androidAttestationPreflight{},errors.New("invalid Android attestation input")
    }
    for _,raw:=range chain {
        if len(raw)==0 || len(raw)>androidMaxAttestationCertBytes {return androidAttestationPreflight{},errors.New("invalid Android certificate size")}
    }
    c.mu.Lock()
    defer c.mu.Unlock()
    if err:=ctx.Err();err!=nil {return androidAttestationPreflight{},err}
    now:=c.now()
    if !now.Before(c.expiry) {
        c.roots=nil
        c.revocation=androidRevocationSnapshot{}
        c.expiry=time.Time{}
        if now.Before(c.retryAfter) {return androidAttestationPreflight{},errors.New("Android trust refresh temporarily unavailable")}
        // Back off on a failed refresh; repeated requests cannot trigger a feed flood.
        c.retryAfter=now.Add(30*time.Second)
        // One timeout for both feeds; the client also has its own request bound.
        refreshCtx,cancel:=context.WithTimeout(ctx,androidFeedTimeout)
        defer cancel()
        rootFeed,err:=c.fetch(refreshCtx,androidRootsURL,androidRootsMaxBytes)
        if err!=nil {return androidAttestationPreflight{},err}
        roots,err:=parseAndroidPublishedRoots(rootFeed.body,c.pins)
        if err!=nil {return androidAttestationPreflight{},err}
        statusFeed,err:=c.fetch(refreshCtx,androidStatusURL,androidMaxRevocationBytes)
        if err!=nil {return androidAttestationPreflight{},err}
        now=c.now()
        if !now.Before(rootFeed.expiry) || !now.Before(statusFeed.expiry) {return androidAttestationPreflight{},errors.New("stale Android trust material")}
        revocation,err:=parseAndroidRevocationSnapshot(statusFeed.body,now)
        if err!=nil {return androidAttestationPreflight{},err}
        expiry:=rootFeed.expiry
        if statusFeed.expiry.Before(expiry) {expiry=statusFeed.expiry}
        c.roots,c.revocation,c.expiry=roots,revocation,expiry
        c.retryAfter=time.Time{}
    }
    return preflightAndroidAttestation(chain,c.roots,c.revocation,spki,challenge,now)
}
