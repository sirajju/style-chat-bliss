/* Runs before the application bundle and first painted shell. Only reads local
   appearance preferences; never reads session, chat, or encryption data. */
(() => {
  const isMode = value => value === "light" || value === "dark" || value === "system";
  let mode;
  try {
    const saved = JSON.parse(window.localStorage.getItem("bliss.appearance") || "null");
    if (isMode(saved?.theme)) mode = saved.theme;
  } catch { /* unavailable or malformed preference */ }
  if (!mode) {
    try {
      const legacy = window.localStorage.getItem("vite-ui-theme");
      if (isMode(legacy)) mode = legacy;
    } catch { /* use the system fallback */ }
  }
  const dark = mode === "dark" || ((mode === "system" || !mode) && window.matchMedia("(prefers-color-scheme: dark)").matches);
  document.documentElement.classList.toggle("dark", dark);
  document.documentElement.classList.toggle("light", !dark);
  document.querySelector('meta[name="theme-color"]')?.setAttribute("content", dark ? "#0c1318" : "#ffffff");
})();
