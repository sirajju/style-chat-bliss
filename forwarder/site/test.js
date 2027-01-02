import { compare, median, slow, verdict } from "./measure.js";

const ROUNDS = 30, GIVE_UP_MS = 8000;
const HOSTS = { normal: "https://chat.sirajudheen.dev", near: location.origin };
const PLACES = {
  AMS: "Amsterdam", BLR: "Bangalore", BOM: "Mumbai", CCU: "Kolkata", CNN: "Kannur", COK: "Kochi", DEL: "Delhi", DXB: "Dubai", EWR: "Newark, US",
  FRA: "Frankfurt", HKG: "Hong Kong", HYD: "Hyderabad", LHR: "London", MAA: "Chennai", MRS: "Marseille", SIN: "Singapore",
};
const UNKNOWN = "Couldn't tell where it connects";
const $ = (id) => document.getElementById(id);
const ms = (n) => (n == null ? "–" : `${Math.round(n)} ms`);

async function time(route) {
  const start = performance.now();
  try {
    // Bliss lets no other page read its answers, so the browser only says that one came. That is enough to time it.
    const answer = await fetch(`${HOSTS[route]}/api/health`, {
      mode: route === "normal" ? "no-cors" : "same-origin", cache: "no-store", credentials: "omit", signal: AbortSignal.timeout(GIVE_UP_MS),
    });
    if (route === "near" && !answer.ok) return null;
    return performance.now() - start;
  } catch { return null; }
}

async function place(route) {
  try {
    const answer = await fetch(`${HOSTS[route]}/cdn-cgi/trace`, { cache: "no-store", credentials: "omit", signal: AbortSignal.timeout(GIVE_UP_MS) });
    const code = (await answer.text()).match(/^colo=([A-Z]{3})$/m)?.[1];
    return code ? (PLACES[code] ? `${PLACES[code]} (${code})` : code) : null;
  } catch { return null; }
}

// Networks can change their mind during the test, so every place it met is listed.
const met = { normal: new Set(), near: new Set() };
async function look() {
  await Promise.all(["normal", "near"].map(async (route) => {
    const found = await place(route);
    if (found) met[route].add(found);
    $(`${route}-place`).textContent = met[route].size ? `Connects in ${[...met[route]].join(", then ")}` : UNKNOWN;
  }));
}

function show(normal, near) {
  const a = normal.length ? median(normal) : null, b = near.length ? median(near) : null, most = Math.max(a ?? 0, b ?? 0, 1);
  for (const [route, value] of [["normal", a], ["near", b]]) {
    $(`${route}-time`).textContent = ms(value);
    $(`${route}-bar`).value = value === null ? 0 : value / most;
  }
}

const WORDS = {
  forwarder: (a, b) => [`The forwarder is faster by ${Math.round(a - b)} ms`, "On this connection it's worth using. Try your other connection too."],
  normal: (a, b) => [`The normal address is faster by ${Math.round(b - a)} ms`, "On this connection the forwarder would only slow Bliss down."],
  same: () => ["No clear difference", "On this connection the forwarder isn't worth having."],
  unsure: () => ["Too many requests failed", "Check your signal and start the test again. If only the forwarder has no time, it isn't reaching Bliss."],
};

$("start").addEventListener("click", async () => {
  const button = $("start");
  button.disabled = true;
  $("more").hidden = true;
  show([], []);
  $("title").textContent = "Testing both routes";
  $("note").textContent = "Keep this page open. It takes about 20 seconds.";
  for (const route of ["normal", "near"]) $(`${route}-place`).textContent = "Looking up where it connects";
  for (const route of ["normal", "near"]) met[route].clear();
  await look();
  const result = await compare(time, ROUNDS, (round, normal, near) => {
    show(normal, near);
    button.textContent = `${round} of ${ROUNDS}`;
  });
  await look();
  const { first, normal, near, tried } = result;
  const answer = verdict(result);
  const [title, note] = WORDS[answer](normal.length ? median(normal) : 0, near.length ? median(near) : 0);
  $("title").textContent = title;
  $("note").textContent = note;
  for (const [route, times] of [["normal", normal], ["near", near]]) {
    $(`${route}-slow`).textContent = ms(times.length ? slow(times) : null);
    $(`${route}-first`).textContent = ms(first[route]);
    $(`${route}-lost`).textContent = String(tried - times.length);
  }
  $("more").hidden = false;
  button.disabled = false;
  button.textContent = "Test again";
});
