package main

import (
    "crypto/ecdsa"
    "crypto/elliptic"
    "crypto/sha256"
    "crypto/x509"
    "database/sql"
    "encoding/base64"
    "encoding/hex"
    "math/big"
    "net/http"
    "net/url"
    "os"
    "regexp"
    "strings"
    "time"
)

var androidPairingID=regexp.MustCompile(`^ab_[0-9a-f]{20}$`)
var androidPairingE2EEID=regexp.MustCompile(`^[0-9a-f]{24}$`)
var androidPairingOriginPattern=regexp.MustCompile(`^https://[a-z0-9.\[\]:-]{1,255}$`)

// An explicitly configured HTTPS origin, never inferred from untrusted
// forwarded headers. Clients must independently compare their API origin.
// This is a transcript binding, not proof of the phone's network origin.
func androidPairingOrigin()string{
    if os.Getenv("BLISS_ANDROID_E2EE_PAIRING")!="1"{return ""}
    origin:=os.Getenv("BLISS_ANDROID_PAIRING_ORIGIN")
    if !androidPairingOriginPattern.MatchString(origin){return ""}
    u,err:=url.Parse(origin)
    if err!=nil || u.Hostname()=="" || u.Port()=="443" || strings.HasSuffix(u.Host,":") || u.String()!=origin{return ""}
    return origin
}

func pairingRawKey(value string)*ecdsa.PublicKey{
    if len(value)!=87{return nil}
    raw,err:=base64.RawURLEncoding.Strict().DecodeString(value)
    if err!=nil || len(raw)!=65 || base64.RawURLEncoding.EncodeToString(raw)!=value{return nil}
    x,y:=elliptic.Unmarshal(elliptic.P256(),raw)
    if x==nil || y==nil{return nil}
    return &ecdsa.PublicKey{Curve:elliptic.P256(),X:x,Y:y}
}

func pairingKeys(der []byte,enc,sig string)(*ecdsa.PublicKey,*ecdsa.PublicKey,bool){
    if len(der)==0 || len(der)>512 || enc==sig{return nil,nil,false}
    parsed,err:=x509.ParsePKIXPublicKey(der)
    if err!=nil{return nil,nil,false}
    native,ok:=parsed.(*ecdsa.PublicKey)
    signing:=pairingRawKey(sig)
    encrypt:=pairingRawKey(enc)
    if !ok || native.Curve!=elliptic.P256() || signing==nil || encrypt==nil ||
        native.Equal(signing) || native.Equal(encrypt){return nil,nil,false}
    return native,signing,true
}

func pairingHashes(der []byte,enc,sig string)(string,string){
    a:=sha256.Sum256(der)
    return hex.EncodeToString(a[:]),digest(enc+"."+sig)
}

func androidPairingTranscript(origin,deviceID,e2eeID,id,nonce,androidHash,e2eeHash string)string{
    return strings.Join([]string{"bliss.android.e2ee-pair.v1",origin,deviceID,e2eeID,id,nonce,androidHash,e2eeHash},"|")
}

func(s *server)androidPairingChallenge(w http.ResponseWriter,r *http.Request,u user){
    origin:=androidPairingOrigin()
    if origin==""{fail(w,404,"ANDROID_PAIRING_UNAVAILABLE");return}
    var in struct{DeviceID string `json:"deviceId"`;E2EEID string `json:"e2eeId"`;Origin string `json:"origin"`}
    if !decode(w,r,&in){return}
    if !androidEnrollmentDeviceID.MatchString(in.DeviceID) || !androidPairingE2EEID.MatchString(in.E2EEID) || origin!=in.Origin{
        fail(w,400,"INVALID_ANDROID_PAIRING");return
    }
    cookie,err:=r.Cookie("bliss_session")
    if err!=nil{fail(w,401,"UNAUTHORIZED");return}
    ctx:=r.Context();sessionHash:=digest(cookie.Value)
    tx,err:=s.db.BeginTx(ctx,nil)
    if err!=nil{fail(w,500,"ANDROID_PAIRING_FAILED");return}
    defer tx.Rollback()
    now:=time.Now().Unix()
    var der []byte
    var enc,sig string
    var validUntil int64
    err=tx.QueryRowContext(ctx,`SELECT k.public_key,e.enc,e.sig,min(d.expires,s.expires)
      FROM android_devices d JOIN android_device_keys k ON k.device_id=d.id
      JOIN user_devices e ON e.user_id=d.user_id JOIN sessions s ON s.user_id=d.user_id
      WHERE d.id=? AND e.id=? AND d.user_id=? AND s.hash=? AND s.expires>?
      AND d.revoked=0 AND d.expires>? AND e.revoked=0 AND e.backup=0`,
      in.DeviceID,in.E2EEID,u.ID,sessionHash,now,now).Scan(&der,&enc,&sig,&validUntil)
    if err==sql.ErrNoRows{fail(w,404,"ANDROID_PAIRING_DEVICE_NOT_FOUND");return}
    if err!=nil{fail(w,500,"ANDROID_PAIRING_FAILED");return}
    if _,_,ok:=pairingKeys(der,enc,sig);!ok{fail(w,400,"INVALID_ANDROID_PAIRING_KEYS");return}
    if _,err=tx.ExecContext(ctx,"DELETE FROM android_pairing_challenges WHERE expires<=?",now);err!=nil{fail(w,500,"ANDROID_PAIRING_FAILED");return}
    var count int
    if err=tx.QueryRowContext(ctx,"SELECT count(*) FROM android_pairing_challenges WHERE user_id=?",u.ID).Scan(&count);err!=nil{fail(w,500,"ANDROID_PAIRING_FAILED");return}
    if count>=androidSessionProofLimit{fail(w,429,"ANDROID_PAIRING_LIMIT");return}
    id,nonce:="ab_"+token()[:20],token()
    androidHash,e2eeHash:=pairingHashes(der,enc,sig)
    expires:=now+androidSessionProofTTL
    if validUntil<expires{expires=validUntil}
    if _,err=tx.ExecContext(ctx,`INSERT INTO android_pairing_challenges(id,user_id,device_id,e2ee_id,session_hash,origin,challenge,android_hash,e2ee_hash,expires)
      VALUES(?,?,?,?,?,?,?,?,?,?)`,id,u.ID,in.DeviceID,in.E2EEID,sessionHash,origin,nonce,androidHash,e2eeHash,expires);err!=nil{fail(w,500,"ANDROID_PAIRING_FAILED");return}
    if err=tx.Commit();err!=nil{fail(w,500,"ANDROID_PAIRING_FAILED");return}
    send(w,201,map[string]any{"id":id,"deviceId":in.DeviceID,"e2eeId":in.E2EEID,"origin":origin,"challenge":nonce,"androidHash":androidHash,"e2eeHash":e2eeHash,"expires":expires})
}

func(s *server)androidPairingVerify(w http.ResponseWriter,r *http.Request,u user){
    origin:=androidPairingOrigin()
    if origin==""{fail(w,404,"ANDROID_PAIRING_UNAVAILABLE");return}
    var in struct{ChallengeID string `json:"challengeId"`;DeviceID string `json:"deviceId"`;E2EEID string `json:"e2eeId"`;AndroidSignature string `json:"androidSignature"`;E2EESignature string `json:"e2eeSignature"`}
    if !decode(w,r,&in){return}
    if !androidPairingID.MatchString(in.ChallengeID) || !androidEnrollmentDeviceID.MatchString(in.DeviceID) ||
        !androidPairingE2EEID.MatchString(in.E2EEID) || len(in.AndroidSignature)>256 || len(in.E2EESignature)!=86{fail(w,400,"INVALID_ANDROID_PAIRING");return}
    androidSig,err:=base64.StdEncoding.Strict().DecodeString(in.AndroidSignature)
    if err!=nil || len(androidSig)==0 || base64.StdEncoding.EncodeToString(androidSig)!=in.AndroidSignature{fail(w,400,"INVALID_ANDROID_PAIRING");return}
    e2eeSig,err:=base64.RawURLEncoding.Strict().DecodeString(in.E2EESignature)
    if err!=nil || len(e2eeSig)!=64 || base64.RawURLEncoding.EncodeToString(e2eeSig)!=in.E2EESignature{fail(w,400,"INVALID_ANDROID_PAIRING");return}
    cookie,err:=r.Cookie("bliss_session")
    if err!=nil{fail(w,401,"UNAUTHORIZED");return}
    ctx:=r.Context()
    tx,err:=s.db.BeginTx(ctx,nil)
    if err!=nil{fail(w,500,"ANDROID_PAIRING_FAILED");return}
    defer tx.Rollback()
    now:=time.Now().Unix()
    var nonce,androidHash,e2eeHash,enc,sig string
    var der []byte
    err=tx.QueryRowContext(ctx,`SELECT c.challenge,c.android_hash,c.e2ee_hash,k.public_key,e.enc,e.sig
      FROM android_pairing_challenges c JOIN sessions s ON s.hash=c.session_hash AND s.user_id=c.user_id
      JOIN android_devices d ON d.id=c.device_id AND d.user_id=c.user_id
      JOIN android_device_keys k ON k.device_id=d.id JOIN user_devices e ON e.id=c.e2ee_id AND e.user_id=c.user_id
      WHERE c.id=? AND c.device_id=? AND c.e2ee_id=? AND c.user_id=? AND c.session_hash=? AND c.origin=?
      AND c.used=0 AND c.expires>? AND s.expires>? AND d.revoked=0 AND d.expires>? AND e.revoked=0 AND e.backup=0`,
      in.ChallengeID,in.DeviceID,in.E2EEID,u.ID,digest(cookie.Value),origin,now,now,now).Scan(&nonce,&androidHash,&e2eeHash,&der,&enc,&sig)
    if err==sql.ErrNoRows{fail(w,409,"ANDROID_PAIRING_EXPIRED");return}
    if err!=nil{fail(w,500,"ANDROID_PAIRING_FAILED");return}
    res,err:=tx.ExecContext(ctx,"UPDATE android_pairing_challenges SET used=1 WHERE id=? AND used=0 AND expires>?",in.ChallengeID,now)
    if err!=nil{fail(w,500,"ANDROID_PAIRING_FAILED");return}
    if n,err:=res.RowsAffected();err!=nil || n!=1{fail(w,409,"ANDROID_PAIRING_EXPIRED");return}
    native,signing,ok:=pairingKeys(der,enc,sig)
    currentAndroid,currentE2EE:=pairingHashes(der,enc,sig)
    valid:=false
    if ok && currentAndroid==androidHash && currentE2EE==e2eeHash{
        hash:=sha256.Sum256([]byte(androidPairingTranscript(origin,in.DeviceID,in.E2EEID,in.ChallengeID,nonce,androidHash,e2eeHash)))
        valid=ecdsa.VerifyASN1(native,hash[:],androidSig) &&
            ecdsa.Verify(signing,hash[:],new(big.Int).SetBytes(e2eeSig[:32]),new(big.Int).SetBytes(e2eeSig[32:]))
    }
    if err=tx.Commit();err!=nil{fail(w,500,"ANDROID_PAIRING_FAILED");return}
    if !valid{fail(w,400,"INVALID_ANDROID_PAIRING");return}
    // No persisted mapping, trust or permissions. This only demonstrates
    // simultaneous control of the enrollment and E2EE signing keys.
    send(w,200,map[string]any{"deviceId":in.DeviceID,"e2eeId":in.E2EEID,"pairingProofVerified":true,"attested":false,"viewOnceGate":false})
}
