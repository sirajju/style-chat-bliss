# Forwarder

A very small Cloudflare Worker that passes the Android app's requests to one Bliss server, for phones whose provider takes a long way round to the normal address. Why, and what was measured: [docs/LATENCY.md](../docs/LATENCY.md).

It can reach one address only (`SERVER` in `worker.js`), keeps nothing and logs nothing. Messages stay end-to-end encrypted.

It passes on only what has to be quick: chats, live events, ticks and calls. Sign-in and account pages are refused, because Bliss counts attempts there per visitor, and behind a forwarder all visitors look like one. The app uses the normal address for those, and for files.

## Put it online

It runs in your own Cloudflare account, in one of two ways. Both give an address of Cloudflare's own. Don't put your own domain on it: that would probably bring the long way back.

**On `pages.dev`**, built from GitHub. Create a Pages project for this repository with root directory `forwarder`, build command `sh pages.sh`, output directory `site` and production branch `main`. Turn preview deployments off.

**On `workers.dev`**, from this folder with Cloudflare's `cf` tool:

```sh
npm install
npx cf auth login
npx cf deploy --dry-run
npx cf deploy
```

To take that one away again: `npx cf workers delete bliss-near`.

Open the address and run the speed test on mobile data and on Wi-Fi, two or three times each. The city matters too: a phone that is sometimes sent to another continent has slow moments. Each test uses 31 of the free plan's 100,000 requests a day; the page itself counts for none.

## Let the app use it

Set `BLISS_NEAR_URL` to the address in the server's environment and restart Bliss. `GET /api/platform` then names it, and the app times both ways when it opens, when the network changes and every 15 minutes. It uses the forwarder only while that is clearly faster, remembers for a week on which networks it was (also for notifications while the app is closed), and goes back to the normal address at the first failure. To stop using it, remove the setting.

Only name a forwarder that you run yourself: the app sends its session there.

## Tests

`node --test tests/forwarder.test.mjs` from the repository's main folder.
