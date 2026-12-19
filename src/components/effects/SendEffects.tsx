import { useEffect, useRef } from "react";
import type { SendEffect } from "@/lib/message-fx";

/**
 * Full-screen send effects drawn on one canvas above the app. Nothing here is
 * interactive and it never blocks input; it is skipped entirely for people who
 * ask their system for reduced motion.
 */

import { CANCEL_EFFECT_PREVIEW, EFFECT_EVENT as EVENT, type EffectRequest as Request } from "@/lib/send-effects";

type P = {
  x: number; y: number; vx: number; vy: number; g: number; drag: number;
  size: number; rot: number; vr: number; color: string; life: number; max: number;
  kind: "rect" | "dot" | "ring" | "glyph" | "balloon" | "drop" | "rocket" | "beam";
  glyph?: string; sway?: number; phase?: number; burst?: boolean;
};

const PALETTE = ["#f43f5e", "#f59e0b", "#facc15", "#22c55e", "#06b6d4", "#3b82f6", "#a855f7", "#ec4899"];
const pick = <T,>(a: readonly T[]) => a[Math.floor(Math.random() * a.length)];
const rand = (a: number, b: number) => a + Math.random() * (b - a);

function particle(o: Partial<P> & Pick<P, "x" | "y" | "kind">): P {
  return { vx: 0, vy: 0, g: 0, drag: 1, size: 8, rot: 0, vr: 0, color: pick(PALETTE), life: 0, max: 240, ...o };
}

/** Spawns particles for frame `f` (60 per second) of an effect; returns false when it has finished spawning. */
function spawn(effect: SendEffect, f: number, W: number, H: number, out: P[], emoji: string): boolean {
  const fall = (glyphs: readonly string[], n: number, until: number, size: [number, number]) => {
    if (f > until) return false;
    for (let i = 0; i < n; i++) out.push(particle({ kind: "glyph", glyph: pick(glyphs), x: rand(0, W), y: rand(-80, -20), vy: rand(2, 4.5), vx: rand(-.6, .6), size: rand(...size), rot: rand(-.5, .5), vr: rand(-.04, .04), sway: rand(.5, 1.5), phase: rand(0, 6), max: 400 }));
    return true;
  };
  const rise = (glyphs: readonly string[], n: number, until: number) => {
    if (f > until) return false;
    for (let i = 0; i < n; i++) out.push(particle({ kind: "glyph", glyph: pick(glyphs), x: rand(W * .05, W * .95), y: H + rand(10, 60), vy: rand(-4.5, -2.2), size: rand(22, 40), sway: rand(.6, 1.4), phase: rand(0, 6), max: 400 }));
    return true;
  };
  const every = (k: number) => f % k === 0;
  switch (effect) {
    case "confetti":
      if (f > 70) return false;
      for (let i = 0; i < 7; i++) out.push(particle({ kind: "rect", x: rand(0, W), y: rand(-40, -5), vx: rand(-2, 2), vy: rand(2, 5), g: .05, drag: .995, size: rand(6, 11), rot: rand(0, 6), vr: rand(-.2, .2), sway: rand(1, 2.5), phase: rand(0, 6), max: 380 }));
      return true;
    case "popper":
      if (f === 0) for (const side of [0, 1]) {
        out.push(particle({ kind: "glyph", glyph: "🎉", x: side ? W - 40 : 40, y: H - 40, size: 54, max: 50, rot: side ? -.6 : .6 }));
        for (let i = 0; i < 150; i++) {
          const a = side ? rand(-2.75, -1.75) : rand(-1.4, -.4), s = rand(9, 21);
          out.push(particle({ kind: Math.random() < .7 ? "rect" : "dot", x: side ? W - 30 : 30, y: H - 30, vx: Math.cos(a) * s, vy: Math.sin(a) * s, g: .32, drag: .975, size: rand(5, 10), rot: rand(0, 6), vr: rand(-.3, .3), sway: rand(.5, 1.5), phase: rand(0, 6), max: 300 }));
        }
      }
      return f < 1;
    case "balloons":
      if (f > 90) return false;
      if (every(5)) out.push(particle({ kind: "balloon", x: rand(W * .05, W * .95), y: H + 80, vy: rand(-4, -2.4), size: rand(26, 40), sway: rand(.4, 1), phase: rand(0, 6), max: 500 }));
      return true;
    case "fireworks":
      if (f > 110) return false;
      if (every(22)) out.push(particle({ kind: "rocket", x: rand(W * .15, W * .85), y: H, vx: rand(-1, 1), vy: -rand(Math.sqrt(H) * .42, Math.sqrt(H) * .55), g: .16, size: 3, max: 200 }));
      return true;
    case "hearts": return rise(["❤️", "💖", "💕", "💗", "💘"], every(3) ? 1 : 0, 100) ;
    case "kiss":
      if (f === 0) for (let i = 0; i < 36; i++) { const a = rand(0, Math.PI * 2), s = rand(2, 9); out.push(particle({ kind: "glyph", glyph: pick(["💋", "😘", "💕"]), x: W / 2, y: H / 2, vx: Math.cos(a) * s, vy: Math.sin(a) * s, drag: .96, size: rand(24, 44), max: 120 })); }
      return f < 1;
    case "stars":
      if (f > 100) return false;
      if (every(2)) out.push(particle({ kind: "glyph", glyph: pick(["⭐", "✨", "🌟", "💫"]), x: rand(-W * .2, W), y: rand(-60, -10), vx: rand(2, 4), vy: rand(3, 6), size: rand(16, 34), vr: rand(-.1, .1), max: 300 }));
      return true;
    case "snow":
      if (f > 130) return false;
      for (let i = 0; i < 2; i++) out.push(particle({ kind: "dot", color: "#e0f2fe", x: rand(0, W), y: rand(-20, -5), vy: rand(1, 2.6), size: rand(2.5, 6), sway: rand(.4, 1.2), phase: rand(0, 6), max: 600 }));
      return true;
    case "petals": return fall(["🌸", "🌺", "🌷", "💮"], every(4) ? 1 : 0, 120, [18, 30]);
    case "money": return fall(["💸", "💵", "💰", "🪙"], every(3) ? 1 : 0, 100, [22, 36]);
    case "emoji": return fall([emoji || "😂"], every(2) ? 1 : 0, 100, [24, 42]);
    case "bubbles":
      if (f > 110) return false;
      if (every(3)) out.push(particle({ kind: "ring", color: pick(["#7dd3fc", "#a5b4fc", "#f0abfc", "#99f6e4"]), x: rand(0, W), y: H + 30, vy: rand(-3.5, -1.5), size: rand(8, 26), sway: rand(.4, 1.4), phase: rand(0, 6), max: 500 }));
      return true;
    case "rain":
      if (f > 100) return false;
      for (let i = 0; i < 5; i++) out.push(particle({ kind: "drop", color: "#60a5fa", x: rand(0, W + 100), y: rand(-60, -10), vx: -2, vy: rand(13, 19), size: rand(10, 20), max: 120 }));
      return true;
    case "lasers":
      if (f === 0) for (let i = 0; i < 8; i++) out.push(particle({ kind: "beam", x: i % 2 ? W : 0, y: H, rot: (i % 2 ? Math.PI + .5 : -.5) - rand(.2, 1.1) * (i % 2 ? -1 : 1), vr: rand(.012, .03) * (Math.random() < .5 ? -1 : 1), size: rand(3, 6), color: pick(["#22d3ee", "#e879f9", "#a3e635", "#f43f5e", "#facc15"]), max: 150 }));
      return f < 1;
  }
}

function drawBalloon(c: CanvasRenderingContext2D, p: P) {
  const r = p.size;
  c.strokeStyle = "rgba(100,116,139,.7)"; c.lineWidth = 1.2;
  c.beginPath(); c.moveTo(0, r * 1.2); c.quadraticCurveTo(r * .3, r * 1.9, -r * .1, r * 2.6); c.stroke();
  c.fillStyle = p.color;
  c.beginPath(); c.ellipse(0, 0, r * .85, r * 1.05, 0, 0, Math.PI * 2); c.fill();
  c.beginPath(); c.moveTo(-r * .14, r * 1.02); c.lineTo(r * .14, r * 1.02); c.lineTo(0, r * 1.2); c.fill();
  c.fillStyle = "rgba(255,255,255,.45)";
  c.beginPath(); c.ellipse(-r * .3, -r * .38, r * .18, r * .3, -.5, 0, Math.PI * 2); c.fill();
}

export function EffectLayer() {
  const canvas = useRef<HTMLCanvasElement>(null);
  useEffect(() => {
    const el = canvas.current;
    if (!el) return;
    const ctx = el.getContext("2d");
    if (!ctx) return;
    const parts: P[] = [];
    const runs: { effect: SendEffect; f: number; lastFrame: number; emoji: string; spawning: boolean }[] = [];
    let raf = 0, last = 0, W = 0, H = 0, previewing = false;
    const resize = () => {
      const dpr = Math.min(window.innerWidth < 640 ? 1 : 1.5, window.devicePixelRatio || 1);
      W = window.innerWidth; H = window.innerHeight;
      el.width = W * dpr; el.height = H * dpr;
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    };
    const frame = (now: number) => {
      const dt = Math.min(3, last ? (now - last) / 16.67 : 1);
      last = now;
      for (const r of runs) if (r.spawning) {
        const frameNumber = Math.floor(r.f);
        if (frameNumber !== r.lastFrame) {
          r.spawning = spawn(r.effect, frameNumber, W, H, parts, r.emoji);
          r.lastFrame = frameNumber;
        }
        r.f += dt;
      }
      const budget = W < 640 ? 320 : 560;
      if (parts.length > budget) parts.splice(0, parts.length - budget);
      for (let i = runs.length - 1; i >= 0; i--) if (!runs[i].spawning) runs.splice(i, 1);
      ctx.clearRect(0, 0, W, H);
      for (let i = parts.length - 1; i >= 0; i--) {
        const p = parts[i];
        p.life += dt;
        p.vx *= Math.pow(p.drag, dt); p.vy = p.vy * Math.pow(p.drag, dt) + p.g * dt;
        p.x += (p.vx + (p.sway ? Math.sin(p.life / 18 + (p.phase || 0)) * p.sway : 0)) * dt;
        p.y += p.vy * dt;
        p.rot += p.vr * dt;
        if (p.kind === "rocket" && p.vy >= -1.5) {
          for (let k = 0; k < 70; k++) { const a = rand(0, Math.PI * 2), s = rand(1, 6.5); parts.push(particle({ kind: "dot", color: p.color, x: p.x, y: p.y, vx: Math.cos(a) * s, vy: Math.sin(a) * s, g: .06, drag: .975, size: rand(1.8, 3.2), max: rand(55, 90), burst: true })); }
          parts.splice(i, 1);
          continue;
        }
        const gone = p.life > p.max || p.y > H + 120 || p.y < -200 || p.x < -200 || p.x > W + 200;
        if (gone) { parts.splice(i, 1); continue; }
        const fade = Math.min(1, (p.max - p.life) / 25);
        ctx.save();
        ctx.globalAlpha = Math.max(0, fade);
        ctx.translate(p.x, p.y);
        ctx.rotate(p.rot);
        switch (p.kind) {
          case "rect": ctx.fillStyle = p.color; ctx.scale(1, Math.cos(p.life / 6 + (p.phase || 0))); ctx.fillRect(-p.size / 2, -p.size / 4, p.size, p.size / 2); break;
          case "dot":
            ctx.fillStyle = p.color;
            if (p.burst) { ctx.shadowColor = p.color; ctx.shadowBlur = 8; }
            if (p.color === "#e0f2fe") { ctx.shadowColor = "rgba(14,116,144,.55)"; ctx.shadowBlur = 3; }
            ctx.beginPath(); ctx.arc(0, 0, p.size, 0, Math.PI * 2); ctx.fill(); break;
          case "ring":
            ctx.strokeStyle = p.color; ctx.lineWidth = 1.6; ctx.fillStyle = "rgba(255,255,255,.12)";
            ctx.beginPath(); ctx.arc(0, 0, p.size, 0, Math.PI * 2); ctx.fill(); ctx.stroke();
            ctx.fillStyle = "rgba(255,255,255,.7)"; ctx.beginPath(); ctx.arc(-p.size * .35, -p.size * .35, p.size * .18, 0, Math.PI * 2); ctx.fill(); break;
          case "glyph": ctx.font = `${p.size}px "Apple Color Emoji","Segoe UI Emoji","Noto Color Emoji",sans-serif`; ctx.textAlign = "center"; ctx.textBaseline = "middle"; ctx.fillText(p.glyph || "✨", 0, 0); break;
          case "balloon": drawBalloon(ctx, p); break;
          case "drop": ctx.strokeStyle = p.color; ctx.globalAlpha *= .6; ctx.lineWidth = 1.5; ctx.beginPath(); ctx.moveTo(0, 0); ctx.lineTo(p.vx * 1.2, -p.size); ctx.stroke(); break;
          case "rocket": ctx.fillStyle = "#fde68a"; ctx.shadowColor = "#f59e0b"; ctx.shadowBlur = 10; ctx.beginPath(); ctx.arc(0, 0, 3, 0, Math.PI * 2); ctx.fill(); break;
          case "beam": {
            ctx.globalCompositeOperation = "lighter";
            const len = Math.hypot(W, H);
            const grad = ctx.createLinearGradient(0, 0, len, 0);
            grad.addColorStop(0, p.color); grad.addColorStop(1, "transparent");
            ctx.strokeStyle = grad; ctx.lineWidth = p.size; ctx.shadowColor = p.color; ctx.shadowBlur = 14;
            ctx.beginPath(); ctx.moveTo(0, 0); ctx.lineTo(len, 0); ctx.stroke(); break;
          }
        }
        ctx.restore();
      }
      raf = parts.length || runs.length ? requestAnimationFrame(frame) : 0;
      if (!raf) { last = 0; previewing = false; ctx.clearRect(0, 0, W, H); el.style.display = "none"; }
    };
    const stopPreview = () => {
      if (!previewing) return;
      cancelAnimationFrame(raf);
      raf = 0; last = 0; previewing = false;
      parts.length = 0; runs.length = 0;
      ctx.clearRect(0, 0, W, H);
      el.style.display = "none";
    };
    const start = (e: Event) => {
      const { effect, emoji, preview } = (e as CustomEvent<Request>).detail;
      if (preview && raf && !previewing) return; // never interrupt an actual message
      stopPreview();
      if (runs.length >= 2) return;
      previewing = !!preview;
      el.style.display = "block";
      if (W !== window.innerWidth || H !== window.innerHeight) resize();
      runs.push({ effect, f: 0, lastFrame: -1, emoji: emoji || "😂", spawning: true });
      if (!raf) raf = requestAnimationFrame(frame);
    };
    window.addEventListener(EVENT, start);
    window.addEventListener(CANCEL_EFFECT_PREVIEW, stopPreview);
    window.addEventListener("resize", resize);
    return () => { window.removeEventListener(EVENT, start); window.removeEventListener(CANCEL_EFFECT_PREVIEW, stopPreview); window.removeEventListener("resize", resize); cancelAnimationFrame(raf); };
  }, []);
  return <canvas ref={canvas} aria-hidden="true" data-send-effects className="pointer-events-none fixed inset-0 z-[90] h-full w-full" style={{ display: "none" }} />;
}
