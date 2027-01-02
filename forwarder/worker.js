// Passes the app's requests on to one Bliss server, from a Cloudflare address that phones may reach nearby.
// It keeps nothing, logs nothing and can reach no other server. See README.md.

const SERVER = "https://chat.sirajudheen.dev";

// Only the forwarder may set these. A visitor's own copies never get through.
const VISITOR = "x-bliss-client-ip";
const PROOF = "x-bliss-forwarder";

// Bigger uploads take the normal road.
const LARGEST_UPLOAD = 1024 * 1024;

// All that works until a secret is set: what the speed test asks for.
const TEST_PATH = "/api/health";

const refuse = (status, code) => Response.json({ code, message: code }, { status, headers: { "Cache-Control": "no-store" } });

async function forward(request, env, { pathname, search }) {
  const reading = request.method === "GET" || request.method === "HEAD";
  const secret = env.FORWARDER_SECRET;
  const open = typeof secret === "string" && secret.length >= 32;
  let headers;
  if (open) {
    const visitor = request.headers.get("cf-connecting-ip");
    // Bliss limits sign-in attempts per visitor, so nobody goes on without an address.
    if (!visitor) return refuse(400, "NO_VISITOR_ADDRESS");
    if (Number(request.headers.get("content-length") || 0) > LARGEST_UPLOAD) return refuse(413, "USE_NORMAL_ADDRESS");
    headers = new Headers(request.headers);
    headers.delete("host");
    headers.set(VISITOR, visitor);
    headers.set(PROOF, secret);
  } else {
    if (!reading || pathname !== TEST_PATH) return refuse(403, "FORWARDER_TEST_ONLY");
    headers = new Headers({ Accept: "application/json" });
  }
  try {
    // A redirect is handed back, never followed with someone's session. The answer is passed on as it comes in, so live
    // events aren't held back.
    return await fetch(SERVER + pathname + search, {
      method: request.method, headers, redirect: "manual", cache: "no-store", signal: request.signal,
      ...(reading ? {} : { body: request.body, duplex: "half" }),
    });
  } catch {
    return refuse(502, "SERVER_UNREACHABLE");
  }
}

export default {
  fetch(request, env) {
    const url = new URL(request.url);
    return url.pathname.startsWith("/api/") ? forward(request, env, url) : env.ASSETS.fetch(request);
  },
};
