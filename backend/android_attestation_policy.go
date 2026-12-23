package main

// A2 restricted authorization-list policy for the existing Bliss P-256
// enrollment key. This consumes only the output of certificate preflight;
// passing these checks still does not grant device/media/session trust.

import (
    "bytes"
    "encoding/asn1"
    "errors"
    "time"
)

const androidProductionPackage = "app.bliss.messenger"

type androidAttestationPolicy struct {
    // Independently reviewed release signing certificate hashes, not client
    // assertions or the public website's TLS certificate fingerprints.
    signerDigests [][32]byte
    minAppVersion int64
    minOSVersion int64
    minOSPatch int64 // YYYYMM
    minVendorPatch int64 // YYYYMMDD
    minBootPatch int64 // YYYYMMDD
    requireStrongBox bool
}

func androidOneDER(raw []byte) (asn1.RawValue,error) {
    var value asn1.RawValue
    rest,err:=asn1.Unmarshal(raw,&value)
    if err!=nil || len(rest)!=0 || len(value.FullBytes)==0 {
        return asn1.RawValue{},errors.New("invalid Android DER value")
    }
    return value,nil
}

func androidDERChildren(value asn1.RawValue, tag, max int)([]asn1.RawValue,error) {
    if value.Class!=asn1.ClassUniversal || value.Tag!=tag || !value.IsCompound {
        return nil,errors.New("unexpected Android DER container")
    }
    children:=make([]asn1.RawValue,0)
    remaining:=value.Bytes
    for len(remaining)>0 {
        if len(children)>=max {return nil,errors.New("too many Android DER children")}
        var child asn1.RawValue
        rest,err:=asn1.Unmarshal(remaining,&child)
        if err!=nil || len(rest)>=len(remaining) {return nil,errors.New("invalid Android DER child")}
        children=append(children,child)
        remaining=rest
    }
    return children,nil
}

func androidDERInteger(value asn1.RawValue)(int64,error) {
    if value.Class!=asn1.ClassUniversal || value.Tag!=asn1.TagInteger || value.IsCompound {
        return 0,errors.New("invalid Android integer")
    }
    var number int64
    rest,err:=asn1.Unmarshal(value.FullBytes,&number)
    if err!=nil || len(rest)!=0 || number<0 {return 0,errors.New("invalid Android integer")}
    return number,nil
}

func androidDEROctets(value asn1.RawValue)([]byte,error) {
    if value.Class!=asn1.ClassUniversal || value.Tag!=asn1.TagOctetString || value.IsCompound {
        return nil,errors.New("invalid Android octet string")
    }
    return value.Bytes,nil
}

func androidDERNull(value asn1.RawValue)bool {
    return value.Class==asn1.ClassUniversal && value.Tag==asn1.TagNull && !value.IsCompound && len(value.Bytes)==0
}

func androidAuthorizationTags(list asn1.RawValue)(map[int]asn1.RawValue,error) {
    children,err:=androidDERChildren(list,asn1.TagSequence,40)
    if err!=nil {return nil,err}
    tags:=make(map[int]asn1.RawValue,len(children))
    last:=-1
    for _,item:=range children {
        if item.Class!=asn1.ClassContextSpecific || !item.IsCompound || item.Tag<=last {
            return nil,errors.New("invalid, duplicate or unordered Android authorization tag")
        }
        inner,err:=androidOneDER(item.Bytes)
        if err!=nil {return nil,err}
        tags[item.Tag]=inner
        last=item.Tag
    }
    return tags,nil
}

func androidRequiredInteger(tags map[int]asn1.RawValue,tag int,expected int64)bool {
    actual,err:=androidDERInteger(tags[tag])
    return err==nil && actual==expected
}

func androidRequiredIntegerSet(tags map[int]asn1.RawValue,tag int,expected int64)bool {
    children,err:=androidDERChildren(tags[tag],asn1.TagSet,1)
    if err!=nil || len(children)!=1 {return false}
    actual,err:=androidDERInteger(children[0])
    return err==nil && actual==expected
}

func androidNonzeroDigest(value []byte)bool {
    if len(value)!=32 {return false}
    for _,b:=range value {if b!=0{return true}}
    return false
}

func androidVerifyApplicationIdentity(value asn1.RawValue,policy androidAttestationPolicy)error {
    encoded,err:=androidDEROctets(value)
    if err!=nil || len(encoded)>4096 {return errors.New("invalid Android application identity")}
    outer,err:=androidOneDER(encoded)
    if err!=nil{return err}
    fields,err:=androidDERChildren(outer,asn1.TagSequence,2)
    if err!=nil || len(fields)!=2 {return errors.New("invalid Android application identity fields")}
    packages,err:=androidDERChildren(fields[0],asn1.TagSet,1)
    if err!=nil || len(packages)!=1 {return errors.New("Android shared UID or missing package")}
    info,err:=androidDERChildren(packages[0],asn1.TagSequence,2)
    if err!=nil || len(info)!=2 {return errors.New("invalid Android package identity")}
    pkg,err:=androidDEROctets(info[0])
    if err!=nil || string(pkg)!=androidProductionPackage {return errors.New("unexpected Android package")}
    version,err:=androidDERInteger(info[1])
    if err!=nil || version<policy.minAppVersion {return errors.New("Android release version below policy")}
    signers,err:=androidDERChildren(fields[1],asn1.TagSet,1)
    if err!=nil || len(signers)!=1 {return errors.New("unsupported Android signer set")}
    digest,err:=androidDEROctets(signers[0])
    if err!=nil || !androidNonzeroDigest(digest) {return errors.New("invalid Android signer digest")}
    for _,allowed:=range policy.signerDigests {
        if bytes.Equal(digest,allowed[:]) {return nil}
    }
    return errors.New("Android signer not approved")
}

func androidVerifyRootOfTrust(value asn1.RawValue)error {
    fields,err:=androidDERChildren(value,asn1.TagSequence,4)
    if err!=nil || len(fields)!=4 {return errors.New("invalid Android verified boot data")}
    bootKey,err:=androidDEROctets(fields[0])
    if err!=nil || !androidNonzeroDigest(bootKey) {return errors.New("invalid Android boot key digest")}
    // DER TRUE is exactly FF. Both explicit lock and verified state required.
    locked:=fields[1]
    if locked.Class!=asn1.ClassUniversal || locked.Tag!=asn1.TagBoolean || locked.IsCompound ||
        !bytes.Equal(locked.Bytes,[]byte{0xff}) {return errors.New("Android bootloader not locked")}
    state:=fields[2]
    if state.Class!=asn1.ClassUniversal || state.Tag!=asn1.TagEnum || state.IsCompound ||
        !bytes.Equal(state.Bytes,[]byte{0}) {return errors.New("Android boot state not verified")}
    bootHash,err:=androidDEROctets(fields[3])
    if err!=nil || !androidNonzeroDigest(bootHash) {return errors.New("invalid Android verified boot hash")}
    return nil
}

// Check real calendar dates, not just integer ranges or numeric order.
func androidPatchDate(value int64, withDay bool)(time.Time,bool) {
    var year,month,day int64
    if withDay {
        year,month,day=value/10000,(value/100)%100,value%100
    } else {
        year,month,day=value/100,value%100,1
    }
    if year<2000 || year>9999 || month<1 || month>12 || day<1 || day>31 {return time.Time{},false}
    date:=time.Date(int(year),time.Month(month),int(day),0,0,0,0,time.UTC)
    if date.Year()!=int(year) || date.Month()!=time.Month(month) || date.Day()!=int(day) {return time.Time{},false}
    return date,true
}

func androidOSVersionValid(version int64)bool {
    return version>=10000 && version<=999999
}

func androidCheckPatch(tags map[int]asn1.RawValue,tag int,minimum int64,withDay bool,now time.Time)bool {
    actual,err:=androidDERInteger(tags[tag])
    date,valid:=androidPatchDate(actual,withDay)
    return err==nil && valid && actual>=minimum && !date.After(now)
}

func validateAndroidAttestationPolicy(policy androidAttestationPolicy,now time.Time)error {
    if now.IsZero() || len(policy.signerDigests)==0 || len(policy.signerDigests)>8 || policy.minAppVersion<=0 ||
        !androidOSVersionValid(policy.minOSVersion) {
        return errors.New("Android attestation policy unconfigured")
    }
    seen:=map[[32]byte]bool{}
    for _,digest:=range policy.signerDigests {
        if !androidNonzeroDigest(digest[:]) || seen[digest] {return errors.New("invalid Android signer policy")}
        seen[digest]=true
    }
    for _,patch:=range []struct{value int64;day bool}{{policy.minOSPatch,false},{policy.minVendorPatch,true},{policy.minBootPatch,true}} {
        date,ok:=androidPatchDate(patch.value,patch.day)
        if !ok || date.After(now) {return errors.New("invalid Android patch policy")}
    }
    return nil
}

// Conservative P-256 sign-only profile. Unknown/unsupported tags and old
// schemas fail closed; this is not a generic Android attestation library.
func checkAndroidAttestationPolicy(preflight androidAttestationPreflight,policy androidAttestationPolicy,now time.Time)error {
    if err:=validateAndroidAttestationPolicy(policy,now);err!=nil {return err}
    d:=preflight.description
    expectedKeymaster:=d.AttestationVersion
    switch d.AttestationVersion {
    case 3:expectedKeymaster=4
    case 4:expectedKeymaster=41
    case 100,200,300,400,500:
    default:return errors.New("unsupported Android attestation version")
    }
    if d.KeymasterVersion!=expectedKeymaster {return errors.New("unsupported Android keymaster version")}
    if len(d.Challenge)!=32 || len(d.UniqueID)!=0 ||
        (d.AttestationSecurityLevel!=1 && d.AttestationSecurityLevel!=2) ||
        (d.KeymasterSecurityLevel!=1 && d.KeymasterSecurityLevel!=2) ||
        (policy.requireStrongBox && (d.AttestationSecurityLevel!=2 || d.KeymasterSecurityLevel!=2)) {
        return errors.New("Android hardware or privacy policy mismatch")
    }
    software,err:=androidAuthorizationTags(d.SoftwareEnforced)
    if err!=nil{return err}
    hardware,err:=androidAuthorizationTags(d.HardwareEnforced)
    if err!=nil{return err}
    // No contradictory or duplicated authorization across security levels.
    for tag,value:=range software {
        if _,exists:=hardware[tag];exists {return errors.New("duplicate Android authorization across levels")}
        switch tag {
        case 701: // creationDateTime
            if _,err:=androidDERInteger(value);err!=nil{return err}
        case 709: // identity is reported by Android OS, checked together with verified boot
        default:return errors.New("unexpected software Android authorization")
        }
    }
    for tag,value:=range hardware {
        switch tag {
        case 1,2,3,5,10,702,704,705,706,718,719: // mandatory checks below
        case 303,503: // optional rollback resistance and no-auth-required flags
            if !androidDERNull(value) {return errors.New("invalid Android flag")}
        case 701:
            if _,err:=androidDERInteger(value);err!=nil{return err}
        case 724: // KeyMint module hash; validate shape, not used for policy
            hash,err:=androidDEROctets(value)
            if err!=nil || !androidNonzeroDigest(hash) {return errors.New("invalid Android module digest")}
        default:return errors.New("unexpected hardware Android authorization")
        }
    }
    if !androidRequiredIntegerSet(hardware,1,2) || // SIGN only
        !androidRequiredInteger(hardware,2,3) || // EC
        !androidRequiredInteger(hardware,3,256) ||
        !androidRequiredIntegerSet(hardware,5,4) || // SHA-256
        !androidRequiredInteger(hardware,10,1) || // P-256
        !androidRequiredInteger(hardware,702,0) { // GENERATED, not imported
        return errors.New("Android hardware signing-key policy mismatch")
    }
    if err:=androidVerifyApplicationIdentity(software[709],policy);err!=nil{return err}
    if err:=androidVerifyRootOfTrust(hardware[704]);err!=nil{return err}
    version,err:=androidDERInteger(hardware[705])
    if err!=nil || !androidOSVersionValid(version) || version<policy.minOSVersion ||
        !androidCheckPatch(hardware,706,policy.minOSPatch,false,now) ||
        !androidCheckPatch(hardware,718,policy.minVendorPatch,true,now) ||
        !androidCheckPatch(hardware,719,policy.minBootPatch,true,now) {
        return errors.New("Android OS or patch policy mismatch")
    }
    return nil
}
