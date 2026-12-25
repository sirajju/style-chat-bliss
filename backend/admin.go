package main

import (
	"net"
	"context"
	"database/sql"
	"errors"
	"log"
	"net/http"
	"os"
	"strings"
	"sync"
	"time"

	"golang.org/x/crypto/bcrypt"
)

// The admin service: a second, internal listener that runs beside the chat
// server in the same process and on the same database. It is not part of the
// public API and is bound to this machine by default (BLISS_ADMIN_ADDR,
// default 127.0.0.1:8091; "off" disables it). Reach it through an SSH tunnel
// or a private network. Only the platform owner can sign in.

type adminSessions struct {
	mu     sync.Mutex
	tokens map[string]int64 // digest -> expiry
}

func (a *adminSessions) issue() string {
	raw := token()
	a.mu.Lock()
	defer a.mu.Unlock()
	if a.tokens == nil {
		a.tokens = map[string]int64{}
	}
	now := time.Now().Unix()
	for k, exp := range a.tokens {
		if exp <= now {
			delete(a.tokens, k)
		}
	}
	a.tokens[digest(raw)] = now + 12*3600
	return raw
}

func (a *adminSessions) valid(raw string) bool {
	a.mu.Lock()
	defer a.mu.Unlock()
	return a.tokens[digest(raw)] > time.Now().Unix()
}

func (a *adminSessions) drop(raw string) {
	a.mu.Lock()
	defer a.mu.Unlock()
	delete(a.tokens, digest(raw))
}

func (s *server) adminServe() {
	addr := os.Getenv("BLISS_ADMIN_ADDR")
	if addr == "off" {
		return
	}
	if addr == "" {
		addr = "127.0.0.1:8091"
	}
	h := &http.Server{Addr: addr, Handler: s.adminRoutes(), ReadHeaderTimeout: 5 * time.Second, ReadTimeout: 15 * time.Second, WriteTimeout: 15 * time.Second, IdleTimeout: 60 * time.Second, MaxHeaderBytes: 16 << 10}
	log.Printf("bliss admin listening on %s", addr)
	if err := h.ListenAndServe(); err != nil {
		log.Printf("bliss admin stopped: %v", err)
	}
}

func (s *server) adminOnly(h http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		c, err := r.Cookie("bliss_admin")
		if err != nil || !s.admin.valid(c.Value) {
			fail(w, 401, "UNAUTHORIZED")
			return
		}
		h(w, r)
	}
}

func (s *server) adminRoutes() http.Handler {
	m := http.NewServeMux()
	m.HandleFunc("GET /{$}", func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		w.Header().Set("Cache-Control", "no-store")
		w.Header().Set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'")
		_, _ = w.Write([]byte(adminPage))
	})
	m.HandleFunc("POST /admin/login", s.adminLogin)
	m.HandleFunc("POST /admin/logout", s.adminOnly(func(w http.ResponseWriter, r *http.Request) {
		if c, err := r.Cookie("bliss_admin"); err == nil {
			s.admin.drop(c.Value)
		}
		http.SetCookie(w, &http.Cookie{Name: "bliss_admin", Path: "/", MaxAge: -1, HttpOnly: true, SameSite: http.SameSiteStrictMode})
		send(w, 200, map[string]bool{"ok": true})
	}))
	m.HandleFunc("GET /admin/state", s.adminOnly(s.adminState))
	m.HandleFunc("POST /admin/requests/{user}", s.adminOnly(s.adminDecide))
	m.HandleFunc("POST /admin/accounts/{user}/ban", s.adminOnly(s.adminBan))
	m.HandleFunc("POST /admin/maintenance", s.adminOnly(s.adminMaintenance))
	return m
}

// adminLogin accepts only the owner's email and password.
func (s *server) adminLogin(w http.ResponseWriter, r *http.Request) {
	var x struct{ Email, Password string }
	if !decode(w, r, &x) {
		return
	}
	ip := r.RemoteAddr
	if host, _, err := net.SplitHostPort(ip); err == nil {
		ip = host
	}
	if s.limited(w, r, "admin"+ip, 10, 900) {
		return
	}
	ctx := r.Context()
	owner, _ := s.platformState(ctx)
	var id string
	var hash []byte
	err := s.db.QueryRowContext(ctx, "SELECT id,password FROM users WHERE email=?", strings.ToLower(strings.TrimSpace(x.Email))).Scan(&id, &hash)
	if err != nil {
		hash = []byte("$2a$12$LQv3c1yqBWVHxkd0LHAkCOYz6TtxavcZlXIfmCqB7C/5o6ZP3Xj8K")
	}
	valid := len(x.Password) <= 72 && bcrypt.CompareHashAndPassword(hash, []byte(x.Password)) == nil
	if err != nil || !valid || owner == "" || id != owner {
		fail(w, 401, "OWNER_SIGN_IN_REQUIRED")
		return
	}
	http.SetCookie(w, &http.Cookie{Name: "bliss_admin", Value: s.admin.issue(), Path: "/", HttpOnly: true, SameSite: http.SameSiteStrictMode, MaxAge: 12 * 3600})
	send(w, 200, map[string]bool{"ok": true})
}

func (s *server) adminState(w http.ResponseWriter, r *http.Request) {
	ctx := r.Context()
	list, err := s.accounts(ctx, false)
	if err != nil {
		fail(w, 500, "PLATFORM_FAILED")
		return
	}
	_, m := s.platformState(ctx)
	mail := mailSettings()
	send(w, 200, map[string]any{"accounts": list, "maintenance": m, "mail": mail.Host != "" && mail.Host != "invalid"})
}

func (s *server) adminDecide(w http.ResponseWriter, r *http.Request) {
	var x struct{ Approve *bool }
	if !decode(w, r, &x) {
		return
	}
	if x.Approve == nil {
		fail(w, 400, "APPROVE_REQUIRED")
		return
	}
	adminResult(w, s.decideRequest(r.Context(), r.PathValue("user"), *x.Approve))
}

func (s *server) adminBan(w http.ResponseWriter, r *http.Request) {
	var x struct {
		Banned *bool
		Reason string
	}
	if !decode(w, r, &x) {
		return
	}
	if x.Banned == nil {
		fail(w, 400, "BANNED_REQUIRED")
		return
	}
	adminResult(w, s.setBan(r.Context(), r.PathValue("user"), strings.TrimSpace(x.Reason), *x.Banned))
}

func (s *server) adminMaintenance(w http.ResponseWriter, r *http.Request) {
	var x struct {
		On      *bool
		Message string
		Until   int64
	}
	if !decode(w, r, &x) {
		return
	}
	if x.On == nil || x.Until < 0 {
		fail(w, 400, "INVALID_MAINTENANCE")
		return
	}
	adminResult(w, s.setMaintenance(context.WithoutCancel(r.Context()), *x.On, x.Message, x.Until))
}

func adminResult(w http.ResponseWriter, err error) {
	switch {
	case err == nil:
		send(w, 200, map[string]bool{"ok": true})
	case errors.Is(err, errNotPending), errors.Is(err, sql.ErrNoRows):
		fail(w, 404, "ACCOUNT_NOT_FOUND")
	case errors.Is(err, errProtectedAccount):
		fail(w, 409, "PROTECTED_ACCOUNT")
	default:
		fail(w, 500, "PLATFORM_FAILED")
	}
}

const adminPage = `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Bliss admin</title><style>
:root{color-scheme:dark;--bg:#0b141a;--card:#111b21;--line:#233138;--ink:#e9edef;--dim:#8696a0;--teal:#00a884;--red:#ef5350;--amber:#ffb300}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--ink);font:15px/1.45 system-ui,sans-serif}
main{max-width:860px;margin:0 auto;padding:24px 16px 64px}h1{font-size:22px;margin:0 0 4px;color:var(--teal)}h2{font-size:16px;margin:0 0 12px}
.card{background:var(--card);border:1px solid var(--line);border-radius:14px;padding:16px;margin-top:16px}.dim{color:var(--dim);font-size:13px}
input,textarea{width:100%;background:#0b141a;border:1px solid var(--line);border-radius:10px;color:var(--ink);padding:10px 12px;font:inherit;margin:6px 0}
button{background:var(--teal);border:0;border-radius:18px;color:#04130f;font:600 14px system-ui;padding:8px 16px;cursor:pointer}
button.ghost{background:transparent;color:var(--ink);border:1px solid var(--line)}button.danger{background:var(--red);color:#fff}button:disabled{opacity:.5}
.row{display:flex;gap:12px;align-items:center;padding:10px 0;border-top:1px solid var(--line)}.row:first-of-type{border-top:0}.grow{flex:1;min-width:0}
.name{font-weight:600;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.tag{font-size:12px;border-radius:10px;padding:2px 8px;border:1px solid var(--line);color:var(--dim)}
.tag.pending{color:var(--amber);border-color:var(--amber)}.tag.banned{color:var(--red);border-color:var(--red)}.tag.owner{color:var(--teal);border-color:var(--teal)}
#note{min-height:20px;margin-top:10px;color:var(--amber)}.hide{display:none}</style></head><body><main>
<h1>Bliss admin</h1><div class="dim">Internal page. Only the platform owner can sign in.</div><div id="note" role="status"></div>
<section id="signin" class="card hide"><h2>Owner sign-in</h2><form id="form"><input id="email" type="email" placeholder="Owner email" autocomplete="username" required>
<input id="password" type="password" placeholder="Password" autocomplete="current-password" required><button>Sign in</button></form></section>
<div id="board" class="hide">
<section class="card"><h2>Waiting for approval <span id="count" class="dim"></span></h2><div id="pending"></div></section>
<section class="card"><h2>Maintenance mode</h2><div class="dim" id="mstate"></div>
<textarea id="mmsg" rows="2" maxlength="500" placeholder="Message people see, for example: Upgrading the server, back in 20 minutes."></textarea>
<input id="mmins" type="number" min="0" placeholder="Ends automatically after this many minutes (blank: until you turn it off)">
<button id="mon">Turn on</button> <button id="moff" class="ghost">Turn off</button></section>
<section class="card"><h2>Accounts</h2><div class="dim" id="mail"></div><div id="accounts"></div></section>
<p><button id="out" class="ghost">Sign out</button></p></div></main><script>
const $=id=>document.getElementById(id),note=t=>{$("note").textContent=t||""};
async function call(path,body){const r=await fetch(path,body===undefined?{}:{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify(body)});
 let d=null;try{d=await r.json()}catch(e){};return{status:r.status,data:d}}
function row(a,buttons){const d=document.createElement("div");d.className="row";const g=document.createElement("div");g.className="grow";
 const n=document.createElement("div");n.className="name";n.textContent=a.name;const e=document.createElement("div");e.className="dim";
 e.textContent=a.email+(a.reason?" · "+a.reason:"");g.append(n,e);d.append(g);
 const t=document.createElement("span");t.className="tag "+(a.owner?"owner":a.status);t.textContent=a.owner?"owner":a.status;d.append(t);
 for(const[label,cls,act]of buttons){const b=document.createElement("button");b.textContent=label;if(cls)b.className=cls;
  b.onclick=async()=>{b.disabled=true;const r=await act();note(r.status===200?"":"Could not do that ("+(r.data&&r.data.code||r.status)+").");load()};d.append(b)}return d}
async function load(){const r=await call("/admin/state");if(r.status===401){$("signin").classList.remove("hide");$("board").classList.add("hide");return}
 if(r.status!==200){note("The admin service did not answer. Try again.");return}
 $("signin").classList.add("hide");$("board").classList.remove("hide");const s=r.data,p=$("pending"),a=$("accounts");p.replaceChildren();a.replaceChildren();
 const waiting=s.accounts.filter(x=>x.status==="pending");$("count").textContent=waiting.length?"("+waiting.length+")":"";
 if(!waiting.length){const d=document.createElement("div");d.className="dim";d.textContent="No one is waiting.";p.append(d)}
 for(const x of waiting)p.append(row(x,[["Approve","",()=>call("/admin/requests/"+x.id,{approve:true})],["Decline","danger",()=>call("/admin/requests/"+x.id,{approve:false})]]));
 for(const x of s.accounts.filter(x=>x.status!=="pending"))a.append(row(x,x.owner?[]:x.status==="banned"?[["Restore","ghost",()=>call("/admin/accounts/"+x.id+"/ban",{banned:false})]]:
  [["Ban","danger",()=>{const why=prompt("Reason shown to "+x.name+" (optional):","");return why===null?Promise.resolve({status:200}):call("/admin/accounts/"+x.id+"/ban",{banned:true,reason:why})}]]));
 $("mail").textContent=s.mail?"Email is set up: requests and decisions are also sent by email.":"Email is not set up (bliss-mail.json): requests appear only here and in the owner's Bliss chat.";
 const m=s.maintenance;$("mstate").textContent=m?"ON"+(m.until?" until "+new Date(m.until*1000).toLocaleString():"")+(m.message?" · "+m.message:""):"Off. Everyone can use Bliss."}
$("form").onsubmit=async e=>{e.preventDefault();const r=await call("/admin/login",{email:$("email").value,password:$("password").value});
 $("password").value="";note(r.status===200?"":r.status===429?"Too many attempts. Wait and try again.":"Sign in with the owner's email and password.");load()};
$("mon").onclick=async()=>{const mins=parseInt($("mmins").value,10);const r=await call("/admin/maintenance",{on:true,message:$("mmsg").value,until:mins>0?Math.floor(Date.now()/1000)+mins*60:0});
 note(r.status===200?"":"Could not turn maintenance on.");load()};
$("moff").onclick=async()=>{const r=await call("/admin/maintenance",{on:false});note(r.status===200?"":"Could not turn maintenance off.");load()};
$("out").onclick=async()=>{await call("/admin/logout",{});load()};load();
</script></body></html>`
