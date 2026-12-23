package main

import (
    "context"
    "encoding/hex"
    "errors"
    "os"
    "strconv"
    "strings"
    "time"
)

// Diagnostic only: even a successful verification never confers hardware trust.
type androidEnrollmentEvidenceVerifier interface {
    verify(context.Context, []string, []byte, string) error
}

type androidDiagnosticVerifier struct {
    cache *androidTrustMaterialCache
    policy androidAttestationPolicy
    slot chan struct{}
}

func newAndroidDiagnosticFromEnv() (androidEnrollmentEvidenceVerifier,error) {
    if os.Getenv("BLISS_ANDROID_ATTESTATION_DIAGNOSTIC")!="1" {return nil,nil}
    if !androidEvidencePreflightAvailable() {return nil,errors.New("diagnostic requires certificate evidence opt-in")}
    cache,err:=newAndroidTrustMaterialCache(strings.Split(os.Getenv("BLISS_ANDROID_ATTESTATION_ROOT_SHA256"),","))
    if err!=nil{return nil,err}
    signers,err:=parseAndroidRootPins(strings.Split(os.Getenv("BLISS_ANDROID_ATTESTATION_SIGNER_SHA256"),","))
    if err!=nil{return nil,errors.New("invalid Android signer configuration")}
    policy:=androidAttestationPolicy{}
    for signer:=range signers {policy.signerDigests=append(policy.signerDigests,signer)}
    for _,field:=range []struct{name string;target *int64}{
        {"MIN_APP_VERSION",&policy.minAppVersion},
        {"MIN_OS_VERSION",&policy.minOSVersion},
        {"MIN_OS_PATCH",&policy.minOSPatch},
        {"MIN_VENDOR_PATCH",&policy.minVendorPatch},
        {"MIN_BOOT_PATCH",&policy.minBootPatch},
    }{
        value,err:=strconv.ParseInt(os.Getenv("BLISS_ANDROID_ATTESTATION_"+field.name),10,64)
        if err!=nil{return nil,errors.New("invalid Android diagnostic "+field.name)}
        *field.target=value
    }
    switch os.Getenv("BLISS_ANDROID_ATTESTATION_REQUIRE_STRONGBOX") {
    case "", "0":
    case "1":policy.requireStrongBox=true
    default:return nil,errors.New("invalid Android StrongBox configuration")
    }
    if err:=validateAndroidAttestationPolicy(policy,time.Now());err!=nil{return nil,err}
    return &androidDiagnosticVerifier{cache:cache,policy:policy,slot:make(chan struct{},1)},nil
}

func (v *androidDiagnosticVerifier) verify(ctx context.Context,encoded []string,spki []byte,challengeHex string)error{
    // Do not queue unbounded certificate requests behind a slow feed refresh.
    select {
    case v.slot<-struct{}{}:defer func(){<-v.slot}()
    default:return errors.New("Android diagnostic busy")
    }
    ctx,cancel:=context.WithTimeout(ctx,8*time.Second)
    defer cancel()
    chain,err:=decodeAndroidEvidenceChain(encoded)
    if err!=nil{return err}
    challenge,err:=hex.DecodeString(challengeHex)
    if err!=nil || len(challenge)!=32{return errors.New("invalid Android diagnostic challenge")}
    result,err:=v.cache.preflight(ctx,chain,spki,challenge)
    if err!=nil{return err}
    if err:=ctx.Err();err!=nil{return err}
    return checkAndroidAttestationPolicy(result,v.policy,v.cache.now())
}
