package main

import (
    "crypto/ecdsa"
    "crypto/elliptic"
    "crypto/sha256"
    "crypto/x509"
    "database/sql"
    "encoding/base64"
    "net/http"
    "os"
    "regexp"
    "time"
)

const androidSessionProofTTL = 120
const androidSessionProofLimit = 12
var androidSessionProofID = regexp.MustCompile(`^ap_[0-9a-f]{20}$`)
var androidEnrollmentDeviceID = regexp.MustCompile(`^ad_[0-9a-f]{20}$`)

func androidSessionProofAvailable() bool {
    return os.Getenv("BLISS_ANDROID_SESSION_PROOF") == "1"
}

// This is a diagnostic proof of possession, not a login, attestation,
// trusted-device credential or an authorization decision.
func androidSessionProofDigest(deviceID, challengeID, challenge string) [32]byte {
    return sha256.Sum256([]byte("bliss.android.session-proof.v1:" + deviceID + ":" + challengeID + ":" + challenge))
}

func (s *server) androidSessionProofChallenge(w http.ResponseWriter, r *http.Request, u user) {
    if !androidSessionProofAvailable() { fail(w,404,"ANDROID_SESSION_PROOF_UNAVAILABLE"); return }
    var in struct { DeviceID string `json:"deviceId"` }
    if !decode(w,r,&in) { return }
    if !androidEnrollmentDeviceID.MatchString(in.DeviceID) { fail(w,400,"INVALID_ANDROID_SESSION_PROOF"); return }
    cookie,err:=r.Cookie("bliss_session")
    if err!=nil { fail(w,401,"UNAUTHORIZED"); return }
    ctx:=r.Context()
    sessionHash:=digest(cookie.Value)
    tx,err:=s.db.BeginTx(ctx,nil)
    if err!=nil { fail(w,500,"ANDROID_SESSION_PROOF_FAILED"); return }
    defer tx.Rollback()
    now:=time.Now().Unix()
    var validUntil int64
    err=tx.QueryRowContext(ctx,`SELECT min(d.expires,s.expires)
        FROM android_devices d JOIN android_device_keys k ON k.device_id=d.id
        JOIN sessions s ON s.user_id=d.user_id
        WHERE d.id=? AND d.user_id=? AND s.hash=? AND s.expires>? AND d.revoked=0 AND d.expires>?`,
        in.DeviceID,u.ID,sessionHash,now,now).Scan(&validUntil)
    if err==sql.ErrNoRows { fail(w,404,"ANDROID_DEVICE_NOT_FOUND"); return }
    if err!=nil { fail(w,500,"ANDROID_SESSION_PROOF_FAILED"); return }
    if _,err=tx.ExecContext(ctx,"DELETE FROM android_session_proof_challenges WHERE expires<=?",now);err!=nil {
        fail(w,500,"ANDROID_SESSION_PROOF_FAILED");return
    }
    var count int
    if err=tx.QueryRowContext(ctx,"SELECT count(*) FROM android_session_proof_challenges WHERE user_id=?",u.ID).Scan(&count);err!=nil {
        fail(w,500,"ANDROID_SESSION_PROOF_FAILED");return
    }
    // Used/failed challenges count too, to bound signing attempts per account.
    if count>=androidSessionProofLimit { fail(w,429,"ANDROID_SESSION_PROOF_LIMIT");return }
    id:="ap_"+token()[:20]
    challenge:=token()
    expires:=now+androidSessionProofTTL
    if validUntil<expires {expires=validUntil}
    if _,err=tx.ExecContext(ctx,`INSERT INTO android_session_proof_challenges(id,user_id,device_id,session_hash,challenge,expires)
        VALUES(?,?,?,?,?,?)`,id,u.ID,in.DeviceID,sessionHash,challenge,expires);err!=nil {
        fail(w,500,"ANDROID_SESSION_PROOF_FAILED");return
    }
    if err=tx.Commit();err!=nil {fail(w,500,"ANDROID_SESSION_PROOF_FAILED");return}
    send(w,201,map[string]any{"id":id,"deviceId":in.DeviceID,"challenge":challenge,"expires":expires})
}

func (s *server) androidSessionProofVerify(w http.ResponseWriter, r *http.Request, u user) {
    if !androidSessionProofAvailable() { fail(w,404,"ANDROID_SESSION_PROOF_UNAVAILABLE"); return }
    var in struct {
        DeviceID string `json:"deviceId"`
        ChallengeID string `json:"challengeId"`
        Signature string `json:"signature"`
    }
    if !decode(w,r,&in) {return}
    if !androidEnrollmentDeviceID.MatchString(in.DeviceID) || !androidSessionProofID.MatchString(in.ChallengeID) ||
        len(in.Signature)==0 || len(in.Signature)>256 {
        fail(w,400,"INVALID_ANDROID_SESSION_PROOF");return
    }
    sig,err:=base64.StdEncoding.Strict().DecodeString(in.Signature)
    if err!=nil || len(sig)==0 || base64.StdEncoding.EncodeToString(sig)!=in.Signature {
        fail(w,400,"INVALID_ANDROID_SESSION_PROOF");return
    }
    cookie,err:=r.Cookie("bliss_session")
    if err!=nil {fail(w,401,"UNAUTHORIZED");return}
    ctx:=r.Context()
    tx,err:=s.db.BeginTx(ctx,nil)
    if err!=nil {fail(w,500,"ANDROID_SESSION_PROOF_FAILED");return}
    defer tx.Rollback()
    now:=time.Now().Unix()
    var challenge string
    var der []byte
    err=tx.QueryRowContext(ctx,`SELECT c.challenge,k.public_key FROM android_session_proof_challenges c
        JOIN sessions s ON s.hash=c.session_hash AND s.user_id=c.user_id
        JOIN android_devices d ON d.id=c.device_id AND d.user_id=c.user_id
        JOIN android_device_keys k ON k.device_id=d.id
        WHERE c.id=? AND c.device_id=? AND c.user_id=? AND c.session_hash=?
        AND c.used=0 AND c.expires>? AND s.expires>? AND d.revoked=0 AND d.expires>?`,
        in.ChallengeID,in.DeviceID,u.ID,digest(cookie.Value),now,now,now).Scan(&challenge,&der)
    if err==sql.ErrNoRows {fail(w,409,"ANDROID_SESSION_PROOF_EXPIRED");return}
    if err!=nil {fail(w,500,"ANDROID_SESSION_PROOF_FAILED");return}
    // Consume an in-scope attempt even if its signature is incorrect; a
    // different account or session cannot burn another session's challenge.
    res,err:=tx.ExecContext(ctx,"UPDATE android_session_proof_challenges SET used=1 WHERE id=? AND used=0 AND expires>?",in.ChallengeID,now)
    if err!=nil {fail(w,500,"ANDROID_SESSION_PROOF_FAILED");return}
    if n,err:=res.RowsAffected();err!=nil || n!=1 {fail(w,409,"ANDROID_SESSION_PROOF_EXPIRED");return}
    valid:=false
    if len(der)>0 && len(der)<=512 {
        if parsed,err:=x509.ParsePKIXPublicKey(der);err==nil {
            if key,ok:=parsed.(*ecdsa.PublicKey);ok && key.Curve==elliptic.P256() {
                hash:=androidSessionProofDigest(in.DeviceID,in.ChallengeID,challenge)
                valid=ecdsa.VerifyASN1(key,hash[:],sig)
            }
        }
    }
    if err=tx.Commit();err!=nil {fail(w,500,"ANDROID_SESSION_PROOF_FAILED");return}
    if !valid {fail(w,400,"INVALID_ANDROID_SESSION_PROOF");return}
    // Deliberately no persisted trusted/session-grant state or signature.
    send(w,200,map[string]any{"deviceId":in.DeviceID,"sessionKeyProofVerified":true,"attested":false,"viewOnceGate":false})
}
