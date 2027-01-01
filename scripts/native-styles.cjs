// Draws the app's cartoon styles and writes them as StyleMarks.kt: node scripts/native-styles.cjs
// Everything is plain SVG here; the app gets one line per shape, already moved into place.
const fs = require("node:fs");
const L='stroke="#22282a" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"';
const face=(x,y,s=1)=>`<g transform="translate(${x} ${y}) scale(${s})"><g class="eyes" fill="#22282a"><circle cx="-7" cy="0" r="2.3"/><circle cx="7" cy="0" r="2.3"/></g><path d="M-3.5 4.5q3.5 4 7 0" fill="none" ${L}/><g fill="#f08a8a" opacity=".55"><ellipse cx="-12.5" cy="5" rx="3.4" ry="2.1"/><ellipse cx="12.5" cy="5" rx="3.4" ry="2.1"/></g></g>`;
/* characters stand on (0,0) */
const C={
 cat:(f='#f5b66b',d='#e0924a')=>`<path class="wag" d="M19-7c20 2 23-17 13-25" fill="none" stroke="#22282a" stroke-width="9.5" stroke-linecap="round"/><path class="wag" d="M19-7c20 2 23-17 13-25" fill="none" stroke="${f}" stroke-width="5.4" stroke-linecap="round"/><path d="M-21 0c-4-19 3-33 21-33S25-19 21 0z" fill="${f}" ${L}/><path d="M-9 0c-1-10 2-15 9-15s10 5 9 15z" fill="#fff6e6"/><path d="M-22-42l-2-22 14 9q10-4 20 0l14-9-2 22c4 20-10 25-22 25s-26-5-22-25z" fill="${f}" ${L}/><path d="M-4-55v7M0-56v9M4-55v7" stroke="${d}" stroke-width="2.6" stroke-linecap="round"/>${face(0,-38)}<path d="M-20-32l-10-2M-20-28l-9 3M20-32l10-2M20-28l9 3" ${L} stroke-width="1.5"/><path d="M-7 0v-5M7 0v-5" ${L}/>`,
 sprout:(f='#cfe14f',d='#7fae45')=>`<path d="M0-44c-2-12-1-16 0-20" fill="none" ${L}/><path d="M0-60c-4-13-16-15-23-11 3 11 13 15 23 11z" fill="${d}" ${L}/><path d="M0-63c3-13 14-17 22-14-1 12-12 18-22 14z" fill="${d}" ${L}/><path d="M-25 0c-5-27 5-46 25-46S30-27 25 0z" fill="${f}" ${L}/>${face(0,-24)}<path d="M-25-14c-7 0-10-5-10-9M25-14c7 0 10-5 10-9" fill="none" ${L}/>`,
 frog:()=>`<path d="M30 0V-70" ${L} stroke-width="3.4"/><path d="M-16-62C-6-92 62-96 74-58 50-72 10-74-16-62z" fill="#8cc26a" ${L}/><path d="M30-71c-6-7-14-9-20-9M30-71c8-8 18-9 24-7" fill="none" ${L} stroke-width="1.6"/><path d="M-27 0c-6-21 5-34 24-34S29-21 23 0z" fill="#a8d878" ${L}/><path d="M-13 0c-1-10 3-16 10-16S8-10 7 0z" fill="#eef8d8"/><circle cx="-15" cy="-37" r="8" fill="#a8d878" ${L}/><circle cx="9" cy="-37" r="8" fill="#a8d878" ${L}/><path d="M-22-30h38v9h-38z" fill="#a8d878"/><g class="eyes" fill="#22282a"><circle cx="-15" cy="-37" r="3"/><circle cx="9" cy="-37" r="3"/></g><path d="M-10-23q7 6 14 0" fill="none" ${L}/><path d="M20-14q8-1 10-7" fill="none" ${L}/><g fill="#f08a8a" opacity=".55"><ellipse cx="-19" cy="-24" rx="3.6" ry="2.1"/><ellipse cx="13" cy="-24" rx="3.6" ry="2.1"/></g>`,
 astro:()=>`<path d="M-15 0v-12h12V0zM3 0v-12h12V0z" fill="#e9ecf5" ${L}/><path d="M-20-10c-2-14 4-20 20-20s22 6 20 20z" fill="#fff" ${L}/><path d="M-7-22H7v8H-7z" fill="#f7a35c" ${L} stroke-width="1.8"/><path class="wag" d="M20-20c9-3 12-9 12-17" fill="none" ${L} stroke-width="7"/><path d="M-20-20c-8 2-10 7-9 12" fill="none" ${L}/><circle cx="0" cy="-48" r="25" fill="#fff" ${L}/><ellipse cx="0" cy="-47" rx="18.5" ry="16.5" fill="#bfe6c2" ${L}/>${face(0,-48,.9)}<path d="M-12-57q4-4 9-4" fill="none" stroke="#fff" stroke-width="2.6" stroke-linecap="round"/><path d="M0-73v-8" ${L}/><circle cx="0" cy="-84" r="3.6" fill="#f7a35c" ${L}/>`,
 chai:()=>`<path d="M-9-62c-6-7 5-10 0-17M8-62c-6-7 5-10 0-17" class="bob" fill="none" stroke="#a98e74" stroke-width="2.6" stroke-linecap="round"/><path d="M-20-54h40L16 0h-32z" fill="#fff8ec" ${L}/><path d="M-19-43h38L16 0h-32z" fill="#d99a5f" ${L}/><path d="M-19-43q9 5 19 0t19 0" fill="#f3cfa0" ${L} stroke-width="1.6"/>${face(0,-25,.92)}`,
 samosa:()=>`<path d="M0-54C7-54 33-10 31-4S-29 4-31-4-7-54 0-54z" fill="#f2b95a" ${L}/><path d="M-24-6q5-5 10 0t10 0 10 0 10 0 9-1" fill="none" stroke="#cf8b2e" stroke-width="2.2" stroke-linecap="round"/><path d="M-6-44q6 4 12 0" fill="none" stroke="#cf8b2e" stroke-width="2.2" stroke-linecap="round"/>${face(0,-25,.95)}`,
 mango:()=>`<path d="M2-46c17-5 30 9 27 25C26-4 10 0-4 0s-26-8-25-23c1-16 15-18 31-23z" fill="#ffc94d" ${L}/><path d="M14-44c11 3 15 13 14 22" fill="none" stroke="#f08a4b" stroke-width="4" stroke-linecap="round" opacity=".7"/><path d="M3-46v-7" ${L}/><path d="M3-52c5-11 17-11 22-7-5 9-14 11-22 7z" fill="#7fae45" ${L}/>${face(-2,-22)}`,
 cloud:(f='#fff')=>`<path d="M-28 0c-15 0-16-20-2-21 1-16 22-21 30-8 11-7 25 2 22 13C38-16 36 0 23 0z" fill="${f}" ${L}/>${face(-2,-11,.85)}`,
 planet:(f='#c9a8f5')=>`<circle cx="0" cy="-22" r="20" fill="${f}" ${L}/><path d="M-19-28c-22 11-14 20 14 12S34-38 18-35" fill="none" ${L} stroke-width="6"/><path d="M-19-28c-22 11-14 20 14 12S34-38 18-35" fill="none" stroke="#ffd98a" stroke-width="2.4" stroke-linecap="round"/>${face(0,-30,.7)}`
};
const at=(x,y,s,g,r=0)=>`<g transform="translate(${x} ${y}) scale(${s}) rotate(${r})">${g}</g>`;
const bob=g=>`<g class="bob">${g}</g>`;
/* small line motifs for the wallpaper, about 30 wide, centred */
const M={
 paw:'<ellipse cx="0" cy="5" rx="7" ry="5.6"/><circle cx="-9" cy="-3" r="2.8"/><circle cx="-3.4" cy="-8" r="3"/><circle cx="3.4" cy="-8" r="3"/><circle cx="9" cy="-3" r="2.8"/>',
 fish:'<path d="M-13 0C-6-9 5-8 9 0 5 8-6 9-13 0zM9 0l7-6v12z"/><circle cx="-6" cy="-1.5" r=".9"/>',
 yarn:'<circle r="10"/><path d="M-9-4C-2-8 5-6 9-2M-9 3c6-5 13-3 16 2M8 7c6 5 9 1 13 4"/>',
 cath:'<path d="M-11-2l-1-11 7 5q5-2 10 0l7-5-1 11c2 9-5 12-11 12s-13-3-11-12z"/><path d="M-5-1v1M5-1v1M-2 4q2 2 4 0"/>',
 leaf:'<path d="M-10 9C-11-6 0-12 12-11 12 2 4 11-10 9zM-10 9L4-4"/>',
 flower:'<circle r="3.4"/><path d="M0-3.400c-6-9 6-9 0 0M3.400 0c9-6 9 6 0 0M0 3.400c6 9-6 9 0 0M-3.400 0c-9 6-9-6 0 0"/><circle cx="0" cy="-7.500" r="4"/><circle cx="7.500" cy="0" r="4"/><circle cx="0" cy="7.500" r="4"/><circle cx="-7.500" cy="0" r="4"/>',
 snail:'<path d="M-14 9h22c6 0 7-8 5-15M13-6l4-5M13-6l-1-6"/><circle cx="-3" cy="0" r="8.500"/><path d="M-3 0c3-1 3 4-1 4s-5-7 1-8"/>',
 mush:'<path d="M-12 0c0-16 24-16 24 0zM-5 0v9c0 3 10 3 10 0V0"/><circle cx="-4" cy="-6" r="1.600"/><circle cx="4" cy="-5" r="2"/>',
 drop:'<path d="M0-11C7-2 8 1 8 4a8 8 0 0 1-16 0c0-3 1-6 8-15z"/>',
 umb:'<path d="M-14 0c1-18 27-18 28 0-4-3-7-3-9.300 0-3-3-6.400-3-9.400 0C-7-3-10-3-14 0zM0-1v11c0 5 7 5 7 0M0-13v-3"/>',
 boat:'<path d="M-14 3h28l-5 8H-9zM0 3v-16M0-13L11-1H0M-2-10L-10-1h8"/>',
 cloud:'<path d="M-11 7c-8 0-8-10-1-10 1-9 13-10 16-3 8-3 13 5 8 10-1 2-3 3-5 3z"/>',
 star:'<path d="M0-11l3 7.500 8 .500-6 5 2 8-7-4.500L-7 10l2-8-6-5 8-.500z"/>',
 plan:'<circle r="8"/><path d="M-7-4c-9 5-7 9 5 6S16-7 7-6"/>',
 rock:'<path d="M0-14c7 6 7 14 5 20H-5c-2-6-2-14 5-20zM-5 1l-6 7 6-1M5 1l6 7-6-1M-2 10l2 5 2-5"/><circle cx="0" cy="-3" r="2.400"/>',
 moon:'<path d="M5-11a11.500 11.500 0 1 0 6 15A9.500 9.500 0 0 1 5-11z"/>',
 cup:'<path d="M-9-5H9L7 11H-7zM-4-9c-3-3 2-4 0-7M3-9c-3-3 2-4 0-7"/>',
 sam:'<path d="M0-11C3-11 14 7 13 9S-12 11-13 9-3-11 0-11zM-7 5q2-2 4 0t4 0 4 0"/>',
 man:'<path d="M1-8c8-2 13 4 12 10S4 11-2 11s-12-4-11-10C-12-6-6-6 1-8zM1-8c1-7 7-7 10-5-2 5-6 7-10 5"/>',
 ice:'<path d="M-7 0L0 15 7 0zM-9 0c-3-16 21-16 18 0z"/>'
};
const hill=(y,a,f)=>`<path d="M0 ${y}q60-${a} 130-6t120-2 110-4V260H0z" fill="${f}"/>`;
function scene(n, dark) {
 const k = (a, b) => dark ? b : a;
 const all = {
 Garden:()=>`<circle cx="236" cy="40" r="17" fill="${k('#ffe08a','#f4eecb')}" ${L}/>${at(150,64,.55,bob(C.cloud(k('#fff','#8fa9b3'))))}${hill(112,26,k('#b9dd8b','#2c4a2a'))}${hill(130,14,k('#9ccc6c','#22391f'))}${at(196,122,.62,C.sprout('#ffd36b','#7fae45'))}${at(256,128,.82,C.sprout())}${at(304,122,.5,C.sprout('#f7b5c4','#7fae45'))}`,
 Cats:()=>`<g class="top"><path d="M150-60v94M238-60v82" ${L}/><path d="M138 34h24l7 16h-38z" fill="${k('#fff3d6','#f5cf7f')}" ${L}/><path d="M226 22h24l7 16h-38z" fill="${k('#fff3d6','#f5cf7f')}" ${L}/></g><rect x="-4" y="122" width="356" height="9" rx="4" fill="${k('#c98f55','#6d4a2b')}" ${L}/>${at(176,122,.66,C.cat('#cfd3d6','#8d969b'))}${at(248,122,.9,C.cat())}${at(310,122,.58,C.cat('#4c5357','#2d3235'))}`,
 Rainy:()=>`${at(168,52,.72,bob(C.cloud(k('#fff','#7d98a3'))))}${at(262,40,.6,bob(C.cloud(k('#eaf3f6','#6c8792'))))}<g class="rain" stroke="${k('#5f9db4','#6fb0c8')}" stroke-width="2" stroke-linecap="round">${[[140,70],[160,84],[182,68],[206,88],[228,66],[250,82],[274,62],[298,78],[322,60],[120,90]].map(([x,y])=>`<path d="M${x} ${y}l-3 9"/>`).join('')}</g><path d="M0 120q22-7 44 0t44 0 44 0 44 0 44 0 44 0 44 0 44 0V260H0z" fill="${k('#8cc3d4','#234653')}"/><g transform="translate(176 122) scale(1.15)"><path d="M-22-6h44l-9 14h-26z" fill="#fff" ${L}/><path d="M0-6l-11 0L0-27 11-6z" fill="#ffd36b" ${L}/></g>${at(258,126,.8,C.frog())}`,
 Space:()=>`<g fill="${k('#fff','#ffe9a8')}">${[[120,28,2],[150,66,1.6],[196,22,2.2],[220,80,1.5],[318,30,2],[330,92,1.7],[100,80,1.6]].map(a=>`<circle cx="${a[0]}" cy="${a[1]}" r="${a[2]}"/>`).join('')}</g>${at(164,86,.8,bob(C.planet()))}<g transform="translate(278 46) rotate(38) scale(1.1)"><path d="M0-26c12 10 12 24 8 36H-8c-4-12-4-26 8-36z" fill="#fff" ${L}/><path d="M-8 2l-9 12 9-3M8 2l9 12-9-3" fill="#f7a35c" ${L}/><circle cy="-6" r="4.5" fill="#8ecff6" ${L}/><path d="M-4 13l4 11 4-11z" fill="#ffd36b" ${L}/></g><path d="M0 132q90-34 190-14t160 2V260H0z" fill="${k('#a98fdd','#3c2f68')}"/><g fill="${k('#9679d0','#30254f')}"><ellipse cx="120" cy="134" rx="13" ry="4"/><ellipse cx="318" cy="134" rx="10" ry="3.4"/></g>${at(238,122,.72,C.astro())}`,
 Snacks:()=>`<path class="top" d="M0-60h346v80q-12 12-24 0-12 12-24.500 0-12 12-24.500 0-12 12-24.500 0-12 12-25 0-12 12-24.500 0-12 12-24.500 0-12 12-25 0-12 12-24.500 0-12 12-24.500 0-12 12-25 0-12 12-24.500 0-12 12-24.500 0-12 12-24.500 0z" fill="${k('#fff1e8','#5b3426')}" opacity=".75"/><rect x="-4" y="122" width="356" height="9" rx="4" fill="${k('#e78d6b','#7b412b')}" ${L}/>${at(172,122,.78,C.samosa())}${at(238,122,.84,C.chai())}${at(304,122,.76,C.mango())}`
 };
 return all[n]();
}
/* What a style adds to a profile picture: a circle of radius 23 around (0,0). "@" is the picture's own colour. */
const extras = {
 CatsUnder: '<path d="M-20-10l-1-19 16 9zM20-10l1-19-16 9z" fill="@" stroke="@" stroke-width="3"/><path d="M-16-17l0-7 6 4zM16-17l0-7-6 4z" fill="#f2a6a6"/>',
 GardenUnder: '<path d="M0-21c-2-10-12-12-17-9 2 8 9 12 17 9zM0-21c2-10 11-13 17-11-1 9-9 14-17 11z" fill="#8fbd55"/>',
 RainyOver: '<g transform="translate(18 -18) rotate(18) scale(.82)"><path d="M0-1v11c0 5 7 5 7 0" fill="none" stroke="#34829f" stroke-width="2.6"/><path d="M-14 0c1-18 27-18 28 0-4-3-7-3-9.3 0-3-3-6.4-3-9.4 0C-7-3-10-3-14 0z" fill="#5fb0cb" stroke="#fff" stroke-width="2"/></g>',
 SpaceOver: '<path transform="scale(.9)" d="M-23 4C-39 14-27 21-1 12S40-11 22-9" fill="none" stroke="#a98fdd" stroke-width="4"/>',
 SnacksUnder: '<path d="M-10-25c-5-5 4-7 0-12M0-27c-5-5 4-7 0-12M10-25c-5-5 4-7 0-12" fill="none" stroke="#d9a88f" stroke-width="2.6"/>'
};
const kinds = {Garden:["leaf","flower","snail","mush"], Cats:["cath","paw","fish","yarn"], Rainy:["umb","drop","boat","cloud"], Space:["star","plan","rock","moon"], Snacks:["cup","sam","man","ice"]};
const spots = [[28,30,-12,0],[92,22,10,1],[150,46,-6,2],[60,84,14,3],[122,98,-14,0],[24,138,8,2],[86,148,-8,1],[150,150,12,3]];
/* One 176 x 176 tile of the wallpaper; "*" takes the theme's colour. */
const tile = n => `<g fill="none" stroke="*" stroke-width="1.7">${spots.map(([x,y,r,i]) => `<g transform="translate(${x} ${y}) rotate(${r}) scale(1.08)">${M[kinds[n][i]]}</g>`).join("")}</g>`;

const times = (m, n) => [m[0]*n[0]+m[2]*n[1], m[1]*n[0]+m[3]*n[1], m[0]*n[2]+m[2]*n[3], m[1]*n[2]+m[3]*n[3], m[0]*n[4]+m[2]*n[5]+m[4], m[1]*n[4]+m[3]*n[5]+m[5]];
function moved(m, text = "") {
  for (const [, name, args] of text.matchAll(/(\w+)\(([^)]*)\)/g)) {
    const a = args.trim().split(/[\s,]+/).map(Number), r = a[0] * Math.PI / 180;
    if (name === "translate") m = times(m, [1,0,0,1,a[0],a[1] || 0]);
    else if (name === "scale") m = times(m, [a[0],0,0,a[1] ?? a[0],0,0]);
    else if (name === "rotate") m = times(m, [Math.cos(r),Math.sin(r),-Math.sin(r),Math.cos(r),0,0]);
    else throw Error(name);
  }
  return m;
}
const oval = (x, y, a, b) => `M${x-a} ${y}a${a} ${b} 0 1 0 ${2*a} 0a${a} ${b} 0 1 0 ${-2*a} 0z`;
function outline(type, p) {
  const n = key => +(p[key] || 0);
  if (type === "path") return p.d;
  if (type === "circle") return oval(n("cx"), n("cy"), n("r"), n("r"));
  if (type === "ellipse") return oval(n("cx"), n("cy"), n("rx"), n("ry"));
  if (type === "rect") return `M${n("x")} ${n("y")}h${n("width")}v${n("height")}h${-n("width")}z`;
  throw Error(type);
}
const round = (v, n) => String(+v.toFixed(n));
const hex = c => !c || c === "none" ? "" : c.length === 4 ? c.slice(1).replace(/./g, "$&$&") : c.replace("#", "");
const motion = {wag:"w", bob:"b", eyes:"e", rain:"r", top:"t"};
function marks(svg) {
  const lines = [], stack = [{m:[1,0,0,1,0,0], alpha:1, moves:""}];
  for (const [, close, type, attributes, single] of svg.matchAll(/<(\/?)(\w+)([^>]*?)(\/?)>/g)) {
    if (close) { stack.pop(); continue; }
    const p = {};
    for (const [, key, value] of attributes.matchAll(/([\w-]+)="([^"]*)"/g)) p[key] ??= value; // the first one counts, as in a browser
    const up = stack.at(-1);
    const now = {m:moved(up.m, p.transform), alpha:up.alpha * (p.opacity ?? 1), moves:up.moves + (motion[p.class] || ""),
      fill:p.fill ?? up.fill, stroke:p.stroke ?? up.stroke, width:p["stroke-width"] ?? up.width};
    if (type === "g") { if (!single) stack.push(now); continue; }
    const size = Math.sqrt(Math.abs(now.m[0]*now.m[3] - now.m[1]*now.m[2]));
    lines.push([outline(type, p), now.m.map(v => round(v, 4)).join(","), hex(now.fill ?? "#000"), hex(now.stroke), round((now.width ?? 1) * size, 2), round(now.alpha, 2), now.moves].join("|"));
  }
  return lines.join("\n");
}
const friends = {Garden:C.sprout(), Cats:C.cat(), Rainy:C.frog(), Space:C.astro(), Snacks:C.chai()};
const art = {};
for (const n of Object.keys(kinds)) {
  art[n + "Day"] = scene(n, false);
  art[n + "Night"] = scene(n, true);
  art[n + "Tile"] = tile(n);
  art[n + "Friend"] = friends[n];
}
Object.assign(art, extras);
fs.writeFileSync("native-android/app/src/main/java/app/bliss/mobile/StyleMarks.kt", `package app.bliss.mobile

/** Made by scripts/native-styles.cjs: change the drawings there. One shape a line, as [Art] reads them: outline, place, fill, line colour, line width, opacity, movement. */
internal object StyleMarks {
    fun of(name: String): String? = when (name) {
${Object.keys(art).map(n => `        "${n}" -> ${n}`).join("\n")}
        else -> null
    }
${Object.entries(art).map(([n, svg]) => `    private const val ${n} = """${marks(svg)}"""`).join("\n")}
}
`);
