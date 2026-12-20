package main

import (
    "bytes"
    "context"
    "encoding/base64"
    "encoding/hex"
    "encoding/asn1"
    "sort"
    "testing"
    "time"
)

func policyDER(t *testing.T,v any)asn1.RawValue{
    t.Helper()
    raw,err:=asn1.Marshal(v)
    if err!=nil{t.Fatal(err)}
    result,err:=androidOneDER(raw)
    if err!=nil{t.Fatal(err)}
    return result
}

func policyContainer(t *testing.T,tag int,children ...asn1.RawValue)asn1.RawValue{
    t.Helper()
    var content []byte
    for _,child:=range children{content=append(content,child.FullBytes...)}
    return policyDER(t,asn1.RawValue{Class:asn1.ClassUniversal,Tag:tag,IsCompound:true,Bytes:content})
}

func policyList(t *testing.T,tags map[int]asn1.RawValue)asn1.RawValue{
    t.Helper()
    keys:=make([]int,0,len(tags))
    for k:=range tags{keys=append(keys,k)}
    sort.Ints(keys)
    var children []asn1.RawValue
    for _,tag:=range keys{
        children=append(children,policyDER(t,asn1.RawValue{Class:asn1.ClassContextSpecific,Tag:tag,IsCompound:true,Bytes:tags[tag].FullBytes}))
    }
    return policyContainer(t,asn1.TagSequence,children...)
}

func policyIdentity(t *testing.T,pkg string,version int64,signers [][]byte,shared bool)asn1.RawValue{
    t.Helper()
    packageInfo:=policyContainer(t,asn1.TagSequence,policyDER(t,[]byte(pkg)),policyDER(t,version))
    packages:=[]asn1.RawValue{packageInfo}
    if shared{packages=append(packages,policyContainer(t,asn1.TagSequence,policyDER(t,[]byte("other.app")),policyDER(t,int64(1))))}
    var digests []asn1.RawValue
    for _,signer:=range signers{digests=append(digests,policyDER(t,signer))}
    value:=policyContainer(t,asn1.TagSequence,policyContainer(t,asn1.TagSet,packages...),policyContainer(t,asn1.TagSet,digests...))
    return policyDER(t,value.FullBytes)
}

func policyBoot(t *testing.T,locked bool,state asn1.Enumerated,key,hash []byte)asn1.RawValue{
    return policyContainer(t,asn1.TagSequence,policyDER(t,key),policyDER(t,locked),policyDER(t,state),policyDER(t,hash))
}

func TestAndroidAttestationPolicy(t *testing.T){
    now:=time.Date(2026,12,20,0,0,0,0,time.UTC)
    var signer [32]byte
    copy(signer[:],bytes.Repeat([]byte{7},32))
    policy:=androidAttestationPolicy{signerDigests:[][32]byte{signer},minAppVersion:1,minOSVersion:100000,minOSPatch:202610,minVendorPatch:20261001,minBootPatch:20261001}
    digest:=bytes.Repeat([]byte{9},32)
    build:=func()(androidKeyDescription,map[int]asn1.RawValue,map[int]asn1.RawValue){
        d:=androidKeyDescription{AttestationVersion:400,KeymasterVersion:400,AttestationSecurityLevel:1,KeymasterSecurityLevel:1,Challenge:bytes.Repeat([]byte{0x37},32)}
        software:=map[int]asn1.RawValue{709:policyIdentity(t,androidProductionPackage,1,[][]byte{signer[:]},false)}
        hardware:=map[int]asn1.RawValue{
            1:policyContainer(t,asn1.TagSet,policyDER(t,int64(2))),
            2:policyDER(t,int64(3)),3:policyDER(t,int64(256)),
            5:policyContainer(t,asn1.TagSet,policyDER(t,int64(4))),
            10:policyDER(t,int64(1)),702:policyDER(t,int64(0)),
            704:policyBoot(t,true,0,digest,digest),
            705:policyDER(t,int64(150000)),706:policyDER(t,int64(202612)),
            718:policyDER(t,int64(20261205)),719:policyDER(t,int64(20261205)),
        }
        return d,software,hardware
    }
    run:=func(d androidKeyDescription,sw,hw map[int]asn1.RawValue,p androidAttestationPolicy)error{
        d.SoftwareEnforced=policyList(t,sw);d.HardwareEnforced=policyList(t,hw)
        return checkAndroidAttestationPolicy(androidAttestationPreflight{description:d},p,now)
    }
    d,sw,hw:=build()
    if err:=run(d,sw,hw,policy);err!=nil{t.Fatal("valid conservative TEE profile:",err)}
    // Exercise the policy through an independently signed synthetic
    // X.509 chain, not just a manually filled preflight result.
    d.SoftwareEnforced=policyList(t,sw);d.HardwareEnforced=policyList(t,hw)
    fixture:=generateAndroidPreflightFixture(t,1,false,d)
    snapshot,err:=parseAndroidRevocationSnapshot([]byte(`{"entries":{}}`),fixture.now)
    if err!=nil{t.Fatal(err)}
    verified,err:=preflightAndroidAttestation(fixture.chain,fixture.roots,snapshot,fixture.spki,fixture.challenge,fixture.now)
    if err!=nil{t.Fatal("synthetic certificate preflight:",err)}
    if err:=checkAndroidAttestationPolicy(verified,policy,fixture.now);err!=nil{t.Fatal("integrated policy:",err)}
    diagnostic:=&androidDiagnosticVerifier{cache:&androidTrustMaterialCache{
        now:func()time.Time{return fixture.now},roots:fixture.roots,revocation:snapshot,expiry:fixture.now.Add(time.Hour),
    },policy:policy,slot:make(chan struct{},1)}
    var encoded []string
    for _,der:=range fixture.chain{encoded=append(encoded,base64.StdEncoding.EncodeToString(der))}
    challengeHex:=hex.EncodeToString(fixture.challenge)
    if err:=diagnostic.verify(context.Background(),encoded,fixture.spki,challengeHex);err!=nil{t.Fatal("diagnostic integration:",err)}
    diagnostic.policy.minAppVersion=2
    if err:=diagnostic.verify(context.Background(),encoded,fixture.spki,challengeHex);err==nil{t.Fatal("diagnostic accepted old app")}
    diagnostic.policy=policy
    diagnostic.slot<-struct{}{}
    if err:=diagnostic.verify(context.Background(),encoded,fixture.spki,challengeHex);err==nil{t.Fatal("diagnostic queued behind busy verifier")}
    <-diagnostic.slot
    strong:=policy;strong.requireStrongBox=true
    if err:=run(d,sw,hw,strong);err==nil{t.Fatal("TEE passed mandatory StrongBox")}
    d.AttestationSecurityLevel=2;d.KeymasterSecurityLevel=2
    if err:=run(d,sw,hw,strong);err!=nil{t.Fatal("StrongBox profile:",err)}
    newer:=policy;newer.signerDigests=append(append([][32]byte{},policy.signerDigests...),[32]byte{8})
    sw[709]=policyIdentity(t,androidProductionPackage,1,[][]byte{newer.signerDigests[1][:]},false)
    if err:=run(d,sw,hw,newer);err!=nil{t.Fatal("reviewed signer rotation:",err)}
    type mutate func(*androidKeyDescription,map[int]asn1.RawValue,map[int]asn1.RawValue,*androidAttestationPolicy)
    cases:=[]struct{name string;change mutate}{
        {"benchmark package",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){s[709]=policyIdentity(t,"app.bliss.messenger.benchmark",1,[][]byte{signer[:]},false)}},
        {"wrong signer",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){s[709]=policyIdentity(t,androidProductionPackage,1,[][]byte{digest},false)}},
        {"old app",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){s[709]=policyIdentity(t,androidProductionPackage,0,[][]byte{signer[:]},false)}},
        {"shared UID",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){s[709]=policyIdentity(t,androidProductionPackage,1,[][]byte{signer[:]},true)}},
        {"multiple signers",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){s[709]=policyIdentity(t,androidProductionPackage,1,[][]byte{signer[:],digest},false)}},
        {"unlocked",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){h[704]=policyBoot(t,false,0,digest,digest)}},
        {"self signed boot",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){h[704]=policyBoot(t,true,1,digest,digest)}},
        {"unverified boot",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){h[704]=policyBoot(t,true,2,digest,digest)}},
        {"failed boot",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){h[704]=policyBoot(t,true,3,digest,digest)}},
        {"zero boot hash",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){h[704]=policyBoot(t,true,0,digest,make([]byte,32))}},
        {"software key policy",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){s[702]=h[702];delete(h,702)}},
        {"wrong origin",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){h[702]=policyDER(t,int64(2))}},
        {"extra purpose",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){h[1]=policyContainer(t,asn1.TagSet,policyDER(t,int64(2)),policyDER(t,int64(3)))}},
        {"old OS",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){h[705]=policyDER(t,int64(90000))}},
        {"missing patch",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){delete(h,718)}},
        {"old patch",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){h[706]=policyDER(t,int64(202609))}},
        {"invalid date",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){h[719]=policyDER(t,int64(20261131))}},
        {"future patch",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){h[719]=policyDER(t,int64(20261221))}},
        {"duplicate levels",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){h[709]=s[709]}},
        {"unexpected identifier",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){h[713]=policyDER(t,[]byte("synthetic serial"))}},
        {"software security",func(d *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){d.KeymasterSecurityLevel=0}},
        {"unknown version",func(d *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){d.AttestationVersion=999}},
        {"unpaired version",func(d *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){d.KeymasterVersion=100}},
        {"unique device ID",func(d *androidKeyDescription,s,h map[int]asn1.RawValue,_ *androidAttestationPolicy){d.UniqueID=[]byte{1}}},
        {"no policy signer",func(_ *androidKeyDescription,s,h map[int]asn1.RawValue,p *androidAttestationPolicy){p.signerDigests=nil}},
    }
    for _,test:=range cases{
        t.Run(test.name,func(t *testing.T){d,sw,hw:=build();p:=policy;test.change(&d,sw,hw,&p);if err:=run(d,sw,hw,p);err==nil{t.Fatal("invalid profile passed")}})
    }
    // Duplicate high-number EXPLICIT tags or additional inner DER cannot be
    // accepted by map decoding even if the valid field is repeated unchanged.
    d,sw,hw=build()
    tag:=policyDER(t,asn1.RawValue{Class:asn1.ClassContextSpecific,Tag:709,IsCompound:true,Bytes:sw[709].FullBytes})
    d.SoftwareEnforced=policyContainer(t,asn1.TagSequence,tag,tag)
    d.HardwareEnforced=policyList(t,hw)
    if err:=checkAndroidAttestationPolicy(androidAttestationPreflight{d},policy,now);err==nil{t.Fatal("duplicate tag accepted")}
    tag=policyDER(t,asn1.RawValue{Class:asn1.ClassContextSpecific,Tag:709,IsCompound:true,Bytes:append(append([]byte{},sw[709].FullBytes...),sw[709].FullBytes...)})
    d.SoftwareEnforced=policyContainer(t,asn1.TagSequence,tag)
    if err:=checkAndroidAttestationPolicy(androidAttestationPreflight{d},policy,now);err==nil{t.Fatal("trailing explicit field accepted")}
}
