# Making messages faster

How long a message takes, why, what has been done about it, and the plan for a nearer route. Written January 2, 2027.

**In short:** the server is fast. Time goes into how many trips a message needs, and into the road a phone takes to Cloudflare. Android 1.0.48 cuts the trips. A small forwarder on Cloudflare Workers could shorten the road for phones that are sent abroad. It is written, with a speed test to show whether it helps, and the test is online. The app doesn't use it.

| | State |
|---|---|
| Fewer trips per message (Android and server) | Released in 1.0.48. Not yet measured on real phones |
| Forwarder and speed test | Online for testing only, from [`forwarder/`](../forwarder/README.md) |
| Server and app using the forwarder | Planned, only if the speed test shows it helps |
| Relay server in Mumbai | Fallback, if the forwarder doesn't help |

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

### Steps

1. **Forwarder** (written). One fixed destination, no storage, no logging of contents. Live events must pass through without being held back.
2. **Speed test** (written). A page that times both routes side by side. **Stop here unless the forwarder is clearly faster on mobile data.** Steps 1 and 2 touch neither the live server nor the app.
3. **Server: the visitor's real address.** See below. This must be live before the app uses the forwarder.
4. **Android.** Try both routes, use the faster one, and fall back to the normal address when the forwarder fails or its daily limit is reached. Sessions stay tied to `chat.sirajudheen.dev`, so nobody signs in again. Large photos and videos stay on the normal route at first.
5. **Web.** Stays on the normal address for now.

### The visitor's real address

Sign-in limits count per visitor, using `CF-Connecting-IP` (`backend/clientip.go`). When a forwarder on another Cloudflare zone makes the request, Cloudflare [replaces that header](https://developers.cloudflare.com/fundamentals/reference/http-headers/) with one fixed address. Every visitor would then share one limit, and one person's wrong passwords could lock out everybody.

The forwarder therefore sends the real address in a header of its own, together with a shared secret. Bliss believes that header only when the secret is right and the request came through the tunnel. The secret lives in the server's environment and in Cloudflare's encrypted settings, never in this repository.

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
