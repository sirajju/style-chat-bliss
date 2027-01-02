# Forwarder

A very small Cloudflare Worker that passes the Android app's requests to one Bliss server, for phones whose provider takes a long way round to the normal address. Why, and what was measured: [docs/LATENCY.md](../docs/LATENCY.md).

It can reach one address only (`SERVER` in `worker.js`), keeps nothing and logs nothing. Messages stay end-to-end encrypted.

**The app doesn't use it yet.** Until `FORWARDER_SECRET` is set it answers only what the speed test asks for, so putting it online opens no second door to sign-in.

## Put the speed test online

It runs in your own Cloudflare account, with Cloudflare's `cf` tool. In this folder:

```sh
npm install
npx cf auth login
npx cf deploy --dry-run
npx cf deploy
```

`login` is needed once and opens Cloudflare in the browser. `deploy` prints the address. Use the `workers.dev` address; a domain of your own would probably bring the long way back.

Open it on mobile data, then on Wi-Fi, two or three times each. **Go on only if the forwarder is clearly faster on mobile data.** To take it away again: `npx cf workers delete bliss-near`.

Each test uses 31 of the free plan's 100,000 requests a day. The page itself counts for none (`runWorkerFirst` in `cloudflare.config.ts`).

## Before the app uses it

1. Bliss has to know the forwarder by a secret and read the visitor's real address from it. Without that everybody shares one sign-in limit, and one person's wrong passwords could lock out the rest.
2. Then the same secret, at least 32 random characters, goes into both the server's settings and `the Worker's secrets (`npx cf workers secrets`)`. Never into this repository.

Setting the secret opens the forwarder for everything, so the server has to come first.

## Tests

`node --test tests/forwarder.test.mjs` from the repository's main folder.
