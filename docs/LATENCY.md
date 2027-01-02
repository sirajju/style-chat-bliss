# Making messages faster

How long a message takes, why, what has been done about it, and the plan for a nearer route. Written January 2, 2027.

**In short:** the server is fast. Time goes into how many trips a message needs, and into the road a phone takes to Cloudflare. Android 1.0.48 cuts the trips. A small forwarder shortens the road: on mobile data it answered in less than half the time.

| | State |
|---|---|
| Fewer trips per message (Android and server) | Released in 1.0.48 |
| [Forwarder and speed test](../forwarder/README.md) | Online on `workers.dev` for testing; `pages.dev` comes next |
| Android and server using the forwarder | Written, not released. Off until `BLISS_NEAR_URL` is set |
| Relay server in Mumbai | Fallback, if neither address proves steady |

## What was measured

| What | Time |
|---|---|
| Bliss answering on the server itself | 0.2 ms |
| Server to Cloudflare and back through the tunnel | 18 ms (median) |
| A PC routed through Singapore, one request on an open connection | 160 to 180 ms (median), sometimes 1.4 s |
| The same PC, first request on a new connection | about 450 ms |
| The same PC over Tailscale | 40 ms (one ping) |

DNS took about 5 ms, so changing it gains nothing. The 1.4 s pauses did not appear when measured from the server; their cause is not known.

### Which Cloudflare location answers

The `colo=` line of `https://<address>/cdn-cgi/trace` names it.

| From | To | Location |
|---|---|---|
| The server | `chat.sirajudheen.dev` | Kannur (CNN) |
| The tunnel | Cloudflare | Mumbai (BOM) |
| A phone on the home Wi-Fi | `chat.sirajudheen.dev` | Kannur (CNN) |
| A phone, connection not noted (probably mobile data) | `chat.sirajudheen.dev` | **Amsterdam (AMS)** |
| A phone, connection not noted (probably mobile data) | `cloudflare-docs.pages.dev` | **Mumbai (BOM)** |
| A phone, connection not noted | the forwarder on `workers.dev` | **Newark, US (EWR)**, at least once |
| A PC on another connection | `chat.sirajudheen.dev` | Singapore (SIN) |
| The same PC | `cloudflare-docs.pages.dev` | Chennai (MAA) |

So the tunnel is already near, and the detour is on the visitor's side. It depends on the internet provider and on which Cloudflare address is used. Others in India [report the same](https://punits.dev/blog/cloudflare-latency-india), with Free and Pro sites answered from abroad; Cloudflare has not confirmed a rule. Neither the tunnel nor private DNS can choose the location.

A nearer location is not proof of a faster one. From that PC, Chennai and Singapore both took about 60 ms to connect.

## Done in 1.0.48: fewer trips

**Before.** Sending took two trips: the chat's device list, then the message. Receiving took three more: the server already pushed the whole encrypted message, but the app waited 300 ms and then asked for the chat list, the device list and the last 100 messages.

**Now**
- **Sending takes one trip.** The app keeps the device list and sends with `allDevices: true`. If a device was added or removed since, the server stores nothing and answers `409 DEVICES_CHANGED`. The app fetches the new list and sends again, so a newly linked phone is never left out. The server says it can do this with `checksDevices` in the device list; with an older server the app works as before.
- **A pushed message shows at once** in the open chat. The refresh follows behind it.
- **A text whose answer got lost is sent again by itself.** `clientId` makes the server recognise it, so it never becomes two messages.
- **The live connection**, which the server ends every ten minutes, starts again after 0.2 s instead of 4 s.

**Not faster yet:** sending from the web app, chats that aren't open, ticks and reactions (they wait for the refresh), and notifications while Bliss is closed (they go through Google).

**Estimate**, from the Singapore numbers: 1.2 to 1.3 s from tap to the other screen before, 0.2 to 0.3 s now.

## A forwarder on Cloudflare Workers

```
Now:    phone -> Amsterdam -> Mumbai -> home server
After:  phone -> Mumbai (forwarder) -> home server
```

A very small program on a `workers.dev` address passes requests to `chat.sirajudheen.dev` and nowhere else. It has to keep that address: with our own domain on it, the old route would probably come back. Messages stay end-to-end encrypted, and Cloudflare sees no more than it does today.

### What the speed test showed

From a phone, January 2, 2027, through `workers.dev`:

| | Normal | Forwarder |
|---|---|---|
| Mobile data, usual request | 511 ms | **236 ms** |
| Mobile data, 9 of 10 are under | **692 ms** | 853 ms |
| Mobile data, first request | 1159 ms | 1183 ms |
| Wi-Fi, usual request | about 60 ms | about 60 ms |

Usually twice as fast, but with slower slow moments. The phone was also seen connecting to `workers.dev` in Newark, US, which may explain those. It reached a `pages.dev` address in Mumbai, so that is the next one to try.

### How it is used

- **The server names it.** With `BLISS_NEAR_URL` set, `GET /platform` carries the address. Nothing is built into the app, so other servers are not affected.
- **The app measures.** When it opens, when the network changes and every 15 minutes it times both ways seven times. It changes over only for a clear gain: 40 ms, a quarter, and two thirds of the rounds.
- **It falls back at once.** What the forwarder refuses or can't deliver goes the normal way. A request that may already have reached Bliss is not sent twice.
- **Nobody signs in again.** The session stays tied to the server's own address.
- **Only what has to be quick:** chats, live events, ticks and calls. Files, sign-in and account pages stay on the normal address, and so does the web app.

### The visitor's real address

Sign-in limits count per visitor, using `CF-Connecting-IP` (`backend/clientip.go`). When a forwarder on another Cloudflare zone makes the request, Cloudflare [replaces that header](https://developers.cloudflare.com/fundamentals/reference/http-headers/) with one fixed address. Every visitor would then share one limit, and one person's wrong passwords could lock out everybody. The forwarder therefore refuses every page with such a limit, which also means it is no second door for guessing passwords.

### Limits of the free plan

[Cloudflare's limits page](https://developers.cloudflare.com/workers/platform/limits/) gives, per account: 100,000 requests a day (reset at midnight UTC), 10 ms of processor time per request, and request bodies up to 100 MB. It sets no limit on how long a connection may stay open. To check before relying on it: how many requests Bliss makes in a day.

### Risks

- Cloudflare or a provider can change the routing at any time. The app measures instead of assuming.
- It is one more thing to keep working, which is why the normal address stays as the fallback.
- It needs the owner's own Cloudflare account. The owner signs in; no password or token is shared.

## If the forwarder doesn't help

**A relay server in Mumbai or Bangalore.** A small rented machine passes encrypted traffic to the home server, which connects out to it over WireGuard. No port is opened at home, the home address stays hidden, and the relay can't read anything. It can also relay calls. It costs a few dollars a month, needs updates, lacks Cloudflare's attack protection, and the home server needs its own certificate for the domain.

**A direct connection to the home.** Free and probably the fastest, but it shows the home address, needs an open port, and only works if the provider gives a public address.

| Looked at and left out | Why |
|---|---|
| Argo Smart Routing | Appears to speed up Cloudflare to server, which is already fast |
| Cloudflare Pro | Reports say Pro sites are routed like Free ones |
| Quick tunnel (`trycloudflare.com`) | [No live events, no uptime guarantee](https://developers.cloudflare.com/tunnel/get-started/quick-tunnels/) |
| WARP, or another SIM | Only helps one's own phone |
| WebSockets or HTTP/3 | Little to gain; trips and distance are what count |

## Checking it

1. On each connection, open `/cdn-cgi/trace` on both addresses and note `colo=`, `loc=` and `warp=`. A `loc=` other than `IN` points to a VPN.
2. With two phones on 1.0.48 and the same chat open, send short texts on Wi-Fi and on mobile data.
3. Send a text, turn on airplane mode straight away, then turn it off. It must arrive once.
