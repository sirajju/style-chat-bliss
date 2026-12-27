package main
import ("testing";"time")
func TestTypingExpiryAndLimit(t *testing.T) {
 var h typingHub
 now:=time.Unix(100,0)
 k:=typingKey{"chat","alice"}
 if !h.set(k,true,now)||!h.active(k,now) { t.Fatal("missing active state") }
 if h.active(typingKey{"other","alice"},now)||h.active(typingKey{"chat","bob"},now) { t.Fatal("state leaked") }
 if h.active(k,now.Add(typingTTL)) { t.Fatal("expired state visible") }
 for i:=0;i<typingLimit;i++ { if !h.set(typingKey{"chat",time.Unix(int64(i),0).String()},true,now.Add(typingTTL)) { t.Fatal("premature limit") } }
 if h.set(k,true,now.Add(typingTTL)) { t.Fatal("limit exceeded") }
 if !h.set(k,true,now.Add(2*typingTTL)) { t.Fatal("expired entries not reclaimed") }
 h.set(k,false,now.Add(2*typingTTL))
 if h.active(k,now.Add(2*typingTTL)) { t.Fatal("stop ignored") }
}

func TestTypingActivityKinds(t *testing.T) {
 var h typingHub
 now:=time.Unix(100,0)
 k:=typingKey{"chat","alice"}
 if h.activity(k,now)!="" { t.Fatal("idle should be empty") }
 h.set(k,true,now)
 if h.activity(k,now)!="typing" { t.Fatal("default kind is typing") }
 h.setKind(k,true,"recording",now)
 if h.activity(k,now)!="recording"||!h.active(k,now) { t.Fatal("recording not reported") }
 if h.activity(k,now.Add(typingTTL))!="" { t.Fatal("expired activity visible") }
 h.setKind(k,false,"recording",now)
 if h.active(k,now) { t.Fatal("stop ignored") }
}
