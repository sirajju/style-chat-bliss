// Passes the app's requests on to one Bliss server, from a Cloudflare address that phones may reach nearby.
// It keeps nothing, logs nothing and can reach no other server. See README.md.

const SERVER = "https://chat.sirajudheen.dev";

// Only what has to be quick: chats, live events, ticks and calls. Above all never sign-in and account pages: Bliss counts
// attempts there per visitor, and behind a forwarder all visitors look like one. Plain names only, so that no odd
// spelling can lead anywhere else.
const PASSES = /^\/api\/(health|chats|events|receipts|calls)(\/[A-Za-z0-9_-]+)*$/;

// Bigger uploads take the normal road.
const LARGEST_UPLOAD = 1024 * 1024;

// On every answer that came from Bliss. Without it the app knows the request never got there.
const MARK = "X-Bliss-Near";

const refuse = (status, code) => Response.json({ code, message: code }, { status, headers: { "Cache-Control": "no-store" } });

async function forward(request, { pathname, search }) {
  if (!PASSES.test(pathname)) return refuse(403, "USE_NORMAL_ADDRESS");
  if (Number(request.headers.get("content-length") || 0) > LARGEST_UPLOAD) return refuse(413, "USE_NORMAL_ADDRESS");
  const reading = request.method === "GET" || request.method === "HEAD";
  const headers = new Headers(request.headers);
  headers.delete("host");
  let answer;
  try {
    // A redirect is handed back, never followed with someone's session.
    answer = await fetch(SERVER + pathname + search, {
      method: request.method, headers, redirect: "manual", cache: "no-store", signal: request.signal,
      ...(reading ? {} : { body: request.body, duplex: "half" }),
    });
  } catch {
    return refuse(502, "SERVER_UNREACHABLE");
  }
  // The body is passed on as it comes in, so live events aren't held back.
  const back = new Response(answer.body, answer);
  back.headers.set(MARK, "1");
  return back;
}

export default {
  fetch(request, env) {
    const url = new URL(request.url);
    return url.pathname.startsWith("/api/") ? forward(request, url) : env.ASSETS.fetch(request);
  },
};
