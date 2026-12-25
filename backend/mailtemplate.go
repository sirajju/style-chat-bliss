package main

import (
	"bytes"
	"crypto/rand"
	"encoding/base64"
	"encoding/hex"
	"html/template"
	"mime"
	"os"
	"strings"
	"time"
)

// mailContent is one email in Bliss's shared layout. Every field is plain text: the
// template escapes it, so names and addresses typed by people can't inject markup.
type mailContent struct {
	Subject   string
	Preheader string   // the grey preview line inboxes show after the subject
	Heading   string
	Greeting  string   // "Hi Sam," (optional)
	Body      []string // paragraphs
	Code      string   // a one-time code, shown large (optional)
	CodeNote  string
	Details   [][2]string // label/value rows, e.g. name and email of a request (optional)
	Action    string      // button label (optional; needs a public address)
	ActionURL string
	Note      string // the small print under the card: why you got this, what to do if it wasn't you
}

// mailOrigin is the public address used for links and the logo in emails: BLISS_PUBLIC_URL,
// else the passkey domain, else BLISS_ORIGIN when it is HTTPS. Empty means no links.
func mailOrigin() string {
	for _, v := range []string{os.Getenv("BLISS_PUBLIC_URL"), rpURL(os.Getenv("BLISS_PASSKEY_RP_ID")), os.Getenv("BLISS_ORIGIN")} {
		v = strings.TrimRight(strings.TrimSpace(v), "/")
		if strings.HasPrefix(v, "https://") && !strings.ContainsAny(v, " \"'<>") {
			return v
		}
	}
	return ""
}

func rpURL(id string) string {
	if id = strings.TrimSpace(id); id == "" {
		return ""
	}
	return "https://" + id
}

// codeMail is the email for a one-time code: sign-up, email verification or password reset.
func codeMail(purpose, code string) mailContent {
	m := mailContent{Code: code, CodeNote: "This code expires in 10 minutes and can be used once."}
	switch purpose {
	case "register":
		m.Subject, m.Heading = "Your Bliss sign-up code: "+code, "Confirm your email"
		m.Body = []string{"Welcome to Bliss. Enter this code in the app to finish creating your account."}
		m.Note = "You're receiving this because someone started creating a Bliss account with this address. If it wasn't you, ignore this email: no account is made without the code."
	case "reset":
		m.Subject, m.Heading = "Your Bliss password reset code: "+code, "Reset your password"
		m.Body = []string{"Enter this code in Bliss to choose a new password."}
		m.Note = "If you didn't ask to reset your password, ignore this email. Your password stays the same, and nobody can change it without this code."
	case "verify":
		m.Subject, m.Heading = "Your Bliss verification code: "+code, "Verify your email"
		m.Body = []string{"Enter this code in Bliss to confirm this is your email address. A verified address lets you reset your password if you forget it."}
		m.Note = "If you didn't ask for this, someone may have typed your address by mistake. You can ignore this email."
	default:
		m.Subject, m.Heading = "Your Bliss code: "+code, "Your code"
		m.Body = []string{"Enter this code in Bliss to continue."}
		m.Note = "If you didn't ask for this code, ignore this email."
	}
	m.Preheader = m.Heading + ". Your code is " + code + ". Never share it with anyone, including people who say they're from Bliss."
	m.Body = append(m.Body, "Never share this code. Bliss will never ask you for it by phone, chat or email.")
	return m
}

func requestMail(name, email string) mailContent {
	return mailContent{
		Subject:   "New request to join Bliss: " + name,
		Preheader: name + " asked to join your Bliss server.",
		Heading:   "Someone wants to join",
		Body:      []string{"A new account is waiting for your approval. Until you decide, they can't sign in or message anyone."},
		Details:   [][2]string{{"Name", name}, {"Email", email}},
		Action:    "Review in Bliss", ActionURL: mailOrigin(),
		Note: "Approve or decline from the Bliss chat in the app. You're receiving this because you own this Bliss server.",
	}
}

func approvedMail(name string) mailContent {
	return mailContent{
		Subject:   "You're in: your Bliss account is approved",
		Preheader: "Your account was approved. You can sign in now.",
		Heading:   "Your account is ready",
		Greeting:  "Hi " + name + ",",
		Body: []string{"Good news: your Bliss account was approved. Sign in with the email and password you chose.",
			"Once you're in, save a recovery code and a recovery key from Settings so you never lose access."},
		Action: "Open Bliss", ActionURL: mailOrigin(),
		Note: "You're receiving this because you asked to join this Bliss server.",
	}
}

func declinedMail(name string) mailContent {
	return mailContent{
		Subject:   "Update on your Bliss account request",
		Preheader: "Your request to join this Bliss server wasn't approved.",
		Heading:   "Request not approved",
		Greeting:  "Hi " + name + ",",
		Body:      []string{"Your request to join this Bliss server was declined by its owner. If you think this is a mistake, contact the person who invited you."},
		Note:      "You're receiving this because you asked to join this Bliss server. We won't email you about it again.",
	}
}

var mailPage = template.Must(template.New("mail").Parse(`<!DOCTYPE html>
<html lang="en" xmlns="http://www.w3.org/1999/xhtml">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="color-scheme" content="light dark">
<meta name="supported-color-schemes" content="light dark">
<meta name="x-apple-disable-message-reformatting">
<title>{{.Subject}}</title>
<style>
body{margin:0;padding:0;background:#f0f4f3;-webkit-text-size-adjust:100%}
a{color:#0f766e}
@media (max-width:620px){.card{padding:28px 22px!important}.code{font-size:30px!important;letter-spacing:8px!important}}
@media (prefers-color-scheme:dark){
 body,.bg{background:#0b1412!important}
 .card{background:#13201d!important;border-color:#1f2f2b!important}
 .ink{color:#e6efec!important}.soft{color:#9fb3ad!important}
 .codebox{background:#0b1412!important;border-color:#2a3d38!important}
 .row td{border-color:#1f2f2b!important}
}
</style>
</head>
<body class="bg" style="margin:0;padding:0;background:#f0f4f3">
<div style="display:none;max-height:0;overflow:hidden;opacity:0;color:transparent">{{.Preheader}}&#847;&zwnj;&nbsp;&#847;&zwnj;&nbsp;&#847;&zwnj;&nbsp;&#847;&zwnj;&nbsp;&#847;&zwnj;&nbsp;</div>
<table role="presentation" class="bg" width="100%" cellpadding="0" cellspacing="0" border="0" style="background:#f0f4f3">
<tr><td align="center" style="padding:32px 12px">
 <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="max-width:560px">
 <tr><td align="center" style="padding:0 0 22px">
  <table role="presentation" cellpadding="0" cellspacing="0" border="0"><tr>
   {{if .Logo}}<td style="padding-right:10px;vertical-align:middle"><img src="{{.Logo}}" width="36" height="36" alt="" style="display:block;border:0;border-radius:10px"></td>{{end}}
   <td style="vertical-align:middle;font:700 22px/1 -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#0f766e;letter-spacing:-.3px">Bliss</td>
  </tr></table>
 </td></tr>
 <tr><td class="card" style="background:#ffffff;border:1px solid #dfe8e5;border-radius:18px;padding:40px 40px 34px">
  <div style="height:4px;width:44px;border-radius:4px;background:#10b981;margin:0 0 22px"></div>
  <h1 class="ink" style="margin:0 0 16px;font:700 24px/1.3 -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#0f1f1b">{{.Heading}}</h1>
  {{if .Greeting}}<p class="ink" style="margin:0 0 14px;font:400 16px/1.6 -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#24332f">{{.Greeting}}</p>{{end}}
  {{range $i, $p := .Lead}}<p class="ink" style="margin:0 0 14px;font:400 16px/1.6 -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#24332f">{{$p}}</p>{{end}}
  {{if .Code}}
  <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="margin:22px 0 10px">
   <tr><td class="codebox" align="center" style="background:#f3faf8;border:1px dashed #9fd9c8;border-radius:14px;padding:22px 12px">
    <div class="code ink" style="font:700 36px/1.1 'SF Mono',SFMono-Regular,Menlo,Consolas,'Liberation Mono',monospace;letter-spacing:12px;color:#0f1f1b;padding-left:12px">{{.Code}}</div>
   </td></tr>
  </table>
  <p class="soft" style="margin:0 0 20px;text-align:center;font:400 13px/1.5 -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#62756f">{{.CodeNote}}</p>
  {{end}}
  {{if .Details}}
  <table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" style="margin:8px 0 22px;border-collapse:collapse">
   {{range .Details}}<tr class="row"><td class="soft" style="padding:11px 0;border-bottom:1px solid #e8efed;width:90px;font:600 13px/1.4 -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#62756f;text-transform:uppercase;letter-spacing:.6px">{{index . 0}}</td><td class="ink" style="padding:11px 0;border-bottom:1px solid #e8efed;font:500 15px/1.4 -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#0f1f1b;word-break:break-all">{{index . 1}}</td></tr>{{end}}
  </table>
  {{end}}
  {{if .ActionURL}}
  <table role="presentation" cellpadding="0" cellspacing="0" border="0" style="margin:10px 0 18px"><tr><td align="center" bgcolor="#0f766e" style="border-radius:12px">
   <!--[if mso]><v:roundrect xmlns:v="urn:schemas-microsoft-com:vml" href="{{.ActionURL}}" style="height:46px;v-text-anchor:middle;width:220px" arcsize="26%" stroke="f" fillcolor="#0f766e"><center style="color:#ffffff;font:600 15px Arial,sans-serif">{{.Action}}</center></v:roundrect><![endif]-->
   <!--[if !mso]><!--><a href="{{.ActionURL}}" style="display:inline-block;padding:13px 26px;border-radius:12px;background:#0f766e;color:#ffffff;text-decoration:none;font:600 15px/20px -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif">{{.Action}}</a><!--<![endif]-->
  </td></tr></table>
  {{end}}
  {{range .Tail}}<p class="soft" style="margin:14px 0 0;font:400 14px/1.6 -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#4b5d58">{{.}}</p>{{end}}
 </td></tr>
 <tr><td style="padding:22px 18px 0">
  <p class="soft" style="margin:0 0 10px;font:400 12px/1.6 -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#7a8b86;text-align:center">{{.Note}}</p>
  <p class="soft" style="margin:0;font:400 12px/1.6 -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#7a8b86;text-align:center">Bliss · private, end-to-end encrypted messaging{{if .Site}} · <a href="{{.Site}}" style="color:#0f766e;text-decoration:none">{{.Host}}</a>{{end}}</p>
 </td></tr>
 </table>
</td></tr>
</table>
</body>
</html>`))

// renderMail returns the HTML and plain-text versions of one email.
func renderMail(m mailContent) (string, string) {
	site := mailOrigin()
	if !strings.HasPrefix(m.ActionURL, "https://") {
		m.ActionURL = ""
	}
	lead, tail := m.Body, []string(nil)
	if m.Code != "" && len(lead) > 1 { // the safety line goes under the code
		lead, tail = lead[:len(lead)-1], lead[len(lead)-1:]
	}
	data := struct {
		mailContent
		Lead, Tail       []string
		Logo, Site, Host string
	}{m, lead, tail, "", site, strings.TrimPrefix(site, "https://")}
	if site != "" {
		data.Logo = site + "/bliss-192.png"
	}
	var page bytes.Buffer
	if err := mailPage.Execute(&page, data); err != nil {
		page.Reset()
	}

	var text strings.Builder
	text.WriteString(m.Heading + "\n\n")
	if m.Greeting != "" {
		text.WriteString(m.Greeting + "\n\n")
	}
	for _, p := range lead {
		text.WriteString(p + "\n\n")
	}
	if m.Code != "" {
		text.WriteString("Your code: " + m.Code + "\n" + m.CodeNote + "\n\n")
	}
	for _, d := range m.Details {
		text.WriteString(d[0] + ": " + d[1] + "\n")
	}
	if len(m.Details) > 0 {
		text.WriteString("\n")
	}
	if m.ActionURL != "" {
		text.WriteString(m.Action + ": " + m.ActionURL + "\n\n")
	}
	for _, p := range tail {
		text.WriteString(p + "\n\n")
	}
	text.WriteString("-- \n" + m.Note + "\nBliss · private, end-to-end encrypted messaging\n")
	return page.String(), text.String()
}

// mailMessage builds the whole RFC 5322 message: multipart/alternative with a plain-text and an
// HTML part, each base64-encoded so no line passes SMTP's 998-character limit.
func mailMessage(from, to string, m mailContent, now time.Time) []byte {
	htmlBody, textBody := renderMail(m)
	random := make([]byte, 12)
	_, _ = rand.Read(random)
	boundary := "bliss-" + hex.EncodeToString(random)
	domain := "bliss.local"
	if _, d, ok := strings.Cut(strings.Trim(from, "<> "), "@"); ok && d != "" {
		domain = strings.Trim(d, "<> ")
	}
	var b bytes.Buffer
	header := func(k, v string) { b.WriteString(k + ": " + v + "\r\n") }
	header("From", from)
	header("To", to)
	header("Subject", mime.QEncoding.Encode("utf-8", m.Subject))
	header("Date", now.Format(time.RFC1123Z))
	header("Message-ID", "<"+hex.EncodeToString(random)+"@"+domain+">")
	header("MIME-Version", "1.0")
	header("Auto-Submitted", "auto-generated")
	header("Content-Type", `multipart/alternative; boundary="`+boundary+`"`)
	b.WriteString("\r\n")
	part := func(kind, body string) {
		b.WriteString("--" + boundary + "\r\n")
		header("Content-Type", kind+"; charset=utf-8")
		header("Content-Transfer-Encoding", "base64")
		b.WriteString("\r\n")
		enc := base64.StdEncoding.EncodeToString([]byte(body))
		for len(enc) > 76 {
			b.WriteString(enc[:76] + "\r\n")
			enc = enc[76:]
		}
		b.WriteString(enc + "\r\n")
	}
	part("text/plain", textBody)
	part("text/html", htmlBody)
	b.WriteString("--" + boundary + "--\r\n")
	return b.Bytes()
}
