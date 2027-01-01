// Draws the app's cartoon styles and writes them as StyleMarks.kt and guest-art.ts: node scripts/native-styles.cjs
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
 planet:(f='#c9a8f5')=>`<circle cx="0" cy="-22" r="20" fill="${f}" ${L}/><path d="M-19-28c-22 11-14 20 14 12S34-38 18-35" fill="none" ${L} stroke-width="6"/><path d="M-19-28c-22 11-14 20 14 12S34-38 18-35" fill="none" stroke="#ffd98a" stroke-width="2.4" stroke-linecap="round"/>${face(0,-30,.7)}`,
 octopus:(f='#f2a0b5')=>`<path d="M-26-2c-2-6 4-8 4-14-6-36 50-36 44 0 0 6 6 8 4 14-3 6-9 2-9-2 0 8-11 8-11 0 0 8-12 8-12 0 0 8-11 8-11 0 0 4-6 8-9 2z" fill="${f}" ${L}/>${face(0,-24)}<g fill="#fff" opacity=".5"><circle cx="-12" cy="-35" r="2.4"/><circle cx="-6" cy="-38" r="1.6"/></g>`,
 whale:(f='#7fb6dd')=>`<path class="bob" d="M-10-32c0-9-9-10-10-4M-10-32c0-9 9-10 10-4" fill="none" ${L}/><path d="M33-15c-6-4-9-11-7-16 5 0 9 3 10 8 2-5 6-7 11-6 0 7-5 13-14 14z" fill="${f}" ${L}/><path d="M-36-12c0-24 50-26 58-3 3 6 8 5 11 0 2 12-8 17-18 15-17 2-51 4-51-12z" fill="${f}" ${L}/><path d="M-35-8c12 6 32 7 46 2-9 8-43 9-46-2z" fill="#e9f5fb"/>${face(-17,-16,.72)}`,
 turtle:()=>`<path d="M-15-4l-5 5h9zM9-4l6 5H6z" fill="#a8d878" ${L}/><path d="M13-8c0-10 4-16 10-16s10 5 9 10-5 8-10 8z" fill="#a8d878" ${L}/><path d="M-22-4c0-26 38-26 38 0z" fill="#6fae7c" ${L}/><path d="M-12-5l4-11h10l4 11M-8-16l-3-4M2-16l3-4" fill="none" ${L}/>${face(23,-16,.42)}`,
 fox:(f='#f0914f')=>`<path class="wag" d="M14-3c26 8 32-22 18-38 1 14-20 14-18 38z" fill="${f}" ${L}/><path d="M25-29c6-2 9-7 7-12 6 7 8 15 7 21-4 0-9-4-14-9z" fill="#fff6e6"/><path d="M-20 0c-4-18 3-32 20-32S24-18 20 0z" fill="${f}" ${L}/><path d="M-9 0c-2-10 1-17 9-17S11-10 9 0z" fill="#fff6e6"/><path d="M-25-44l-2-25 16 12q11-4 22 0l16-12-2 25c0 11-13 21-25 23-12-2-25-12-25-23z" fill="${f}" ${L}/><path d="M-24-41c10 0 14 8 24 12 10-4 14-12 24-12-1 9-13 17-24 19-11-2-23-10-24-19z" fill="#fff6e6"/><path d="M-21-54l-1-8 6 5zM21-54l1-8-6 5z" fill="#5a3a2a"/>${face(0,-41,.95)}<path d="M-7 0v-5M7 0v-5" ${L}/>`,
 owl:(f='#b98a5e')=>`<path d="M-19-38l-4-13 13 6zM19-38l4-13-13 6z" fill="${f}" ${L}/><path d="M-21 0c-6-22-4-47 21-47S27-22 21 0z" fill="${f}" ${L}/><path d="M-12 0c-3-13 2-20 12-20S15-13 12 0z" fill="#f3dfc0"/><path d="M-5-12l2 3 2-3M2-12l2 3 2-3M-2-6l2 3 2-3" fill="none" stroke="#b98a5e" stroke-width="1.8" stroke-linecap="round"/><circle cx="-9" cy="-31" r="9" fill="#fff" ${L}/><circle cx="9" cy="-31" r="9" fill="#fff" ${L}/><g class="eyes" fill="#22282a"><circle cx="-8" cy="-31" r="3.6"/><circle cx="8" cy="-31" r="3.6"/></g><path d="M-4-26h8l-4 7z" fill="#f7b23c" ${L} stroke-width="1.6"/>`,
 hedgehog:()=>`<path d="M-27 0l-3-8 6-2-4-8 7-1-1-8 8 1 1-8 7 4 4-7 5 6 6-5 3 8c10 2 16 10 17 18l8 6-8 4z" fill="#8a6a50" ${L}/><path d="M6 0c-4-14 2-22 10-22 9 2 12 8 13 13l8 5-7 4z" fill="#f3dfc0" ${L}/><circle cx="37" cy="-4" r="2.6" fill="#22282a"/><g class="eyes" fill="#22282a"><circle cx="18" cy="-12" r="2.2"/><circle cx="26" cy="-11" r="2"/></g><ellipse cx="17" cy="-6" rx="3" ry="1.800" fill="#f08a8a" opacity=".55"/>`,
 lamp:()=>`<path class="bob" d="M0-58c11 12 13 21 9 28-4 6-14 6-18 0-4-7-2-16 9-28z" fill="#ffc94d" ${L}/><path class="bob" d="M0-42c5 6 5 10 3 13-2 2-4 2-6 0-2-3-2-7 3-13z" fill="#fff3c4"/><path d="M-32-24c4 4 60 4 64 0-1 16-14 24-32 24s-31-8-32-24z" fill="#e07f4a" ${L}/><ellipse cx="0" cy="-24" rx="32" ry="5.500" fill="#b85a2c" ${L}/>${face(0,-12,.85)}<g fill="#ffd98a"><circle cx="-23" cy="-12" r="2"/><circle cx="23" cy="-12" r="2"/></g>`,
 snowman:()=>`<circle cx="0" cy="-18" r="20" fill="#fff" ${L}/><path d="M-18-26l-15-10M-27-32l-2-7M18-26l15-10M27-32l2-7" fill="none" ${L}/><circle cx="0" cy="-48" r="15.500" fill="#fff" ${L}/><path d="M-14-38q14 8 28 0l1 6q-15 8-30 0z" fill="#e5636b" ${L}/><path class="wag" d="M8-34l10 1-1 15-9-2z" fill="#e5636b" ${L}/><path d="M-16-60h32M-11-60v-15h22v15z" fill="#3b4347" ${L}/><path d="M-11-65h22v4h-22z" fill="#e5636b"/>${face(0,-49,.8)}<circle cx="0" cy="-19" r="2" fill="#22282a"/><circle cx="0" cy="-10" r="2" fill="#22282a"/>`,
 cupcake:()=>`<path d="M-21-26h42L15 0h-30z" fill="#f4b6c6" ${L}/><path d="M-11-25l3 24M0-25v24M11-25l-3 24" ${L} stroke-width="1.5" opacity=".35"/><path d="M-25-25c-5-8 2-14 7-13-2-9 8-13 12-10 2-9 16-8 16 1 8-1 12 6 9 11 7 1 8 8 5 11z" fill="#fff6e6" ${L}/><circle cx="2" cy="-58" r="5.500" fill="#e5636b" ${L}/><path d="M3-63c1-5 4-7 8-7" fill="none" ${L}/><g stroke-width="2.600" stroke-linecap="round"><path d="M-14-36l3 2" stroke="#7fae45"/><path d="M15-41l-3 2" stroke="#8868c8"/><path d="M-4-44l3-1" stroke="#3a86c2"/></g>${face(0,-15,.85)}`,
 gift:(f='#8868c8',b='#ffd36b')=>`<path d="M-20-28h40V0h-40z" fill="${f}" ${L}/><path d="M-24-37h48v10h-48z" fill="${f}" ${L}/><path d="M-4-37h8V0h-8z" fill="${b}"/><path d="M0-37c-5-14-19-13-17-5 1 5 10 5 17 5zM0-37c5-14 19-13 17-5-1 5-10 5-17 5z" fill="${b}" ${L}/>${face(0,-15,.85)}`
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
 ice:'<path d="M-7 0L0 15 7 0zM-9 0c-3-16 21-16 18 0z"/>',
 shell:'<path d="M0 11C-16 6-15-10 0-11 15-10 16 6 0 11zM0 11V-11M0 11L-8-8M0 11L8-8M-4 11h8"/>',
 sea:'<path d="M0-12l3.500 7.500 8 .5-5 6 3 9-9.500-4-9.500 4 3-9-5-6 8-.5z"/><circle cx="-2.500" cy="0" r=".8"/><circle cx="2.500" cy="0" r=".8"/>',
 wave:'<path d="M-15-4q5-6 10 0t10 0 10 0M-15 4q5-6 10 0t10 0 10 0"/>',
 pine:'<path d="M0-14l8 10H4l7 9H-11l7-9h-4zM-2 5v7h4V5"/>',
 acorn:'<path d="M-9-3c0 9 5 13 9 15 4-2 9-6 9-15zM-11-3c0-10 22-10 22 0zM0-10v-4"/>',
 feather:'<path d="M-10 11C-13-3-2-13 11-12 12 1 3 11-7 7M-10 11L5-6M-5 5l6 0M0 0l6-1"/>',
 berry:'<circle cx="-5" cy="5" r="5"/><circle cx="6" cy="6" r="5"/><path d="M-5 0C-4-7 0-10 4-12M6 1C6-5 5-9 4-12M4-12c3-3 8-2 9 1-3 2-7 3-9-1z"/>',
 lant:'<path d="M0-14v4M-5-10H5M-5-10c-7 6-7 12 0 18H5c7-6 7-12 0-18M-5 8H5M0-10v18M-2 8v5M2 8v5"/>',
 gift:'<path d="M-9-2H9v12H-9zM-11-7h22v5h-22zM0-7v17M0-7c-3-7-10-6-8-1M0-7c3-7 10-6 8-1"/>',
 ball:'<path d="M0-13c11 0 11 17 0 18-11-1-11-18 0-18zM-2 5h4M0 5c-3 4 3 5 0 10"/>',
 flake:'<path d="M0-12v24M-10.400-6l20.800 12M10.400-6l-20.800 12M-3-10l3 3 3-3M-3 10l3-3 3 3"/>'
};
const pine=(f,t)=>`<path d="M-4 0v-12h8V0z" fill="${t}"/><path d="M0-86l15 24H8l14 23H11l17 29h-56l17-29h-11l14-23h-7z" fill="${f}"/>`;
const weed=(f,h)=>`<path class="wag" d="M0 0c-9-${h*.3} 8-${h*.45} 0-${h*.7}s4-${h*.2} 1-${h*.3}" fill="none" stroke="${f}" stroke-width="5" stroke-linecap="round"/>`;
const coral=f=>`<path d="M0 0v-22M0-8c-10-2-12-8-12-15M0-13c9-2 11-7 11-13M-12-16l-5-5" fill="none" stroke="${f}" stroke-width="5.500" stroke-linecap="round"/>`;
const bubble=(x,y,r)=>`<circle class="bob" cx="${x}" cy="${y}" r="${r}" fill="#fff" opacity=".55"/>`;
/* Lights on a string, over the top edge. */
const lights=(y,c)=>`<g class="top"><path d="M0 ${y}q43 30 86 0t87 0 87 0 86 0" fill="none" stroke="#22282a" stroke-width="1.800"/>${[[22,12],[43,15],[64,12],[108,-12],[130,-15],[151,-12],[195,12],[216,15],[238,12],[281,-12],[303,-15],[325,-12]].map(([x,d],i)=>`<circle cx="${x}" cy="${y+d+6}" r="5" fill="${c[i%c.length]}" stroke="#22282a" stroke-width="1.600"/>`).join('')}</g>`;
const balloon=(x,y,f)=>`<g transform="translate(${x} ${y})"><path class="bob" d="M0-20c15 0 15 27 0 29-15-2-15-29 0-29z" fill="${f}" ${L}/><path d="M0 9c-5 11 5 17 0 30" fill="none" ${L}/></g>`;
const lantern=(x,y,s,f)=>`<g class="top"><path d="M${x} -60V${y-18*s}" ${L}/><g transform="translate(${x} ${y}) scale(${s})"><path d="M-9-18H9M-9-18c-13 9-13 21 0 30H9c13-9 13-21 0-30z" fill="${f}" ${L}/><path d="M-4-17c-6 9-6 19 0 28M4-17c6 9 6 19 0 28M-3 12v8M3 12v8" fill="none" ${L}/></g></g>`;
const hill=(y,a,f)=>`<path d="M0 ${y}q60-${a} 130-6t120-2 110-4V260H0z" fill="${f}"/>`;
function scene(n, dark) {
 const k = (a, b) => dark ? b : a;
 const all = {
 Garden:()=>`<circle cx="236" cy="40" r="17" fill="${k('#ffe08a','#f4eecb')}" ${L}/>${at(150,64,.55,bob(C.cloud(k('#fff','#8fa9b3'))))}${hill(112,26,k('#b9dd8b','#2c4a2a'))}${hill(130,14,k('#9ccc6c','#22391f'))}${at(196,122,.62,C.sprout('#ffd36b','#7fae45'))}${at(256,128,.82,C.sprout())}${at(304,122,.5,C.sprout('#f7b5c4','#7fae45'))}`,
 Cats:()=>`<g class="top"><path d="M150-60v94M238-60v82" ${L}/><path d="M138 34h24l7 16h-38z" fill="${k('#fff3d6','#f5cf7f')}" ${L}/><path d="M226 22h24l7 16h-38z" fill="${k('#fff3d6','#f5cf7f')}" ${L}/></g><rect x="-4" y="122" width="356" height="9" rx="4" fill="${k('#c98f55','#6d4a2b')}" ${L}/>${at(176,122,.66,C.cat('#cfd3d6','#8d969b'))}${at(248,122,.9,C.cat())}${at(310,122,.58,C.cat('#4c5357','#2d3235'))}`,
 Rainy:()=>`${at(168,52,.72,bob(C.cloud(k('#fff','#7d98a3'))))}${at(262,40,.6,bob(C.cloud(k('#eaf3f6','#6c8792'))))}<g class="rain" stroke="${k('#5f9db4','#6fb0c8')}" stroke-width="2" stroke-linecap="round">${[[140,70],[160,84],[182,68],[206,88],[228,66],[250,82],[274,62],[298,78],[322,60],[120,90]].map(([x,y])=>`<path d="M${x} ${y}l-3 9"/>`).join('')}</g><path d="M0 120q22-7 44 0t44 0 44 0 44 0 44 0 44 0 44 0 44 0V260H0z" fill="${k('#8cc3d4','#234653')}"/><g transform="translate(176 122) scale(1.15)"><path d="M-22-6h44l-9 14h-26z" fill="#fff" ${L}/><path d="M0-6l-11 0L0-27 11-6z" fill="#ffd36b" ${L}/></g>${at(258,126,.8,C.frog())}`,
 Space:()=>`<g fill="${k('#fff','#ffe9a8')}">${[[120,28,2],[150,66,1.6],[196,22,2.2],[220,80,1.5],[318,30,2],[330,92,1.7],[100,80,1.6]].map(a=>`<circle cx="${a[0]}" cy="${a[1]}" r="${a[2]}"/>`).join('')}</g>${at(164,86,.8,bob(C.planet()))}<g transform="translate(278 46) rotate(38) scale(1.1)"><path d="M0-26c12 10 12 24 8 36H-8c-4-12-4-26 8-36z" fill="#fff" ${L}/><path d="M-8 2l-9 12 9-3M8 2l9 12-9-3" fill="#f7a35c" ${L}/><circle cy="-6" r="4.5" fill="#8ecff6" ${L}/><path d="M-4 13l4 11 4-11z" fill="#ffd36b" ${L}/></g><path d="M0 132q90-34 190-14t160 2V260H0z" fill="${k('#a98fdd','#3c2f68')}"/><g fill="${k('#9679d0','#30254f')}"><ellipse cx="120" cy="134" rx="13" ry="4"/><ellipse cx="318" cy="134" rx="10" ry="3.4"/></g>${at(238,122,.72,C.astro())}`,
 Snacks:()=>`<path class="top" d="M0-60h346v80q-12 12-24 0-12 12-24.500 0-12 12-24.500 0-12 12-24.500 0-12 12-25 0-12 12-24.500 0-12 12-24.500 0-12 12-25 0-12 12-24.500 0-12 12-24.500 0-12 12-25 0-12 12-24.500 0-12 12-24.500 0-12 12-24.500 0z" fill="${k('#fff1e8','#5b3426')}" opacity=".75"/><rect x="-4" y="122" width="356" height="9" rx="4" fill="${k('#e78d6b','#7b412b')}" ${L}/>${at(172,122,.78,C.samosa())}${at(238,122,.84,C.chai())}${at(304,122,.76,C.mango())}`,
 Ocean:()=>`<path d="M150-60l-40 190h54l12-190zM250-60l-16 190h60l-18-190z" fill="#fff" opacity="${k('.22','.05')}"/>${at(158,62,.86,bob(C.whale(k('#7fb6dd','#5d93bb'))))}${bubble(206,54,4)}${bubble(214,38,2.800)}${bubble(292,70,3.600)}${bubble(300,52,2.400)}<path d="M0 126q60-16 130-5t120-2 110-3V260H0z" fill="${k('#f1dcae','#41545c')}"/>${at(142,125,1,weed(k('#6fb27f','#3f7d62'),46))}${at(153,125,1,weed(k('#8cc98f','#549a78'),32))}${at(206,122,.9,coral(k('#f08a7c','#b8655d')))}${at(252,123,.86,C.octopus())}${at(308,120,.74,C.turtle())}${at(338,120,1,weed(k('#6fb27f','#3f7d62'),52))}`,
 Forest:()=>`<circle cx="270" cy="34" r="15" fill="${k('#fff0c2','#f4eecb')}" ${L}/>${[[118,116,.8],[152,112,1.05],[214,112,.9],[318,112,1.1],[344,116,.8]].map(([x,y,s])=>at(x,y,s,pine(k('#9cc4a0','#234536'),k('#b59a7c','#1b2f27')))).join('')}${hill(116,10,k('#86b57e','#28483a'))}${hill(128,12,k('#6fa267','#1c372b'))}<g transform="translate(304 124) scale(.9)"><path d="M-22 0v-22h44V0z" fill="${k('#b98a5e','#7a5a40')}" ${L}/><ellipse cx="0" cy="-22" rx="22" ry="5.500" fill="${k('#e8cfa8','#b0906c')}" ${L}/></g>${at(304,104,.62,C.owl())}${at(174,126,.72,C.hedgehog())}${at(240,126,.9,C.fox())}`,
 Festival:()=>`${lights(-2,['#ffd36b','#f28b82','#8ecff6','#a8d878'])}${lantern(152,46,.95,k('#f28b82','#d9655c'))}${lantern(292,38,.8,k('#ffd36b','#f0b23c'))}<rect x="-4" y="122" width="356" height="9" rx="4" fill="${k('#c77aa0','#6b3350')}" ${L}/>${at(174,122,.72,C.gift())}${at(240,122,.9,C.lamp())}${at(306,122,.6,C.lamp())}`,
 FestivalSnow:()=>`${lights(-2,['#ffd36b','#f28b82','#8ecff6','#a8d878'])}${at(166,118,1,pine(k('#6fa37c','#2f5f48'),k('#a3805f','#4a3a2c')))}${[[166,40,'#ffd36b'],[158,62,'#f28b82'],[174,72,'#8ecff6'],[152,92,'#ffd36b'],[172,98,'#f28b82']].map(([x,y,c])=>`<circle cx="${x}" cy="${y}" r="3.600" fill="${c}"/>`).join('')}<g class="rain" fill="#fff" opacity=".9">${[[110,30],[136,62],[196,34],[212,72],[268,40],[290,66],[330,36],[96,86],[320,88]].map(([x,y])=>`<circle class="rain" cx="${x}" cy="${y}" r="2.400"/>`).join('')}</g>${hill(124,12,k('#ffffff','#a9bfca'))}${at(246,126,.9,C.snowman())}${at(308,124,.72,C.gift('#e5636b','#fff3c4'))}`,
 FestivalParty:()=>`<g class="top"><path d="M0-4q43 22 86 0t87 0 87 0 86 0" fill="none" ${L}/>${[[18,4,'#f28b82'],[40,7,'#ffd36b'],[62,4,'#8ecff6'],[105,-12,'#a8d878'],[127,-15,'#f28b82'],[149,-12,'#ffd36b'],[191,4,'#cdb6f5'],[213,7,'#a8d878'],[235,4,'#f28b82'],[278,-12,'#ffd36b'],[300,-15,'#8ecff6'],[322,-12,'#cdb6f5']].map(([x,y,c])=>`<path d="M${x-8} ${y-1}h16l-8 15z" fill="${c}" ${L}/>`).join('')}</g>${balloon(146,64,'#f28b82')}${balloon(168,52,'#8ecff6')}${balloon(302,50,'#ffd36b')}<rect x="-4" y="122" width="356" height="9" rx="4" fill="${k('#c77aa0','#6b3350')}" ${L}/>${at(158,122,.66,C.gift('#7fb6dd','#fff3c4'))}${at(238,122,.92,C.cupcake())}${at(308,122,.72,C.gift())}`
 };
 return all[n]();
}
/* What a style adds to a profile picture: a circle of radius 23 around (0,0). "@" is the picture's own colour. */
const extras = {
 CatsUnder: '<path d="M-20-10l-1-19 16 9zM20-10l1-19-16 9z" fill="@" stroke="@" stroke-width="3"/><path d="M-16-17l0-7 6 4zM16-17l0-7-6 4z" fill="#f2a6a6"/>',
 GardenUnder: '<path d="M0-21c-2-10-12-12-17-9 2 8 9 12 17 9zM0-21c2-10 11-13 17-11-1 9-9 14-17 11z" fill="#8fbd55"/>',
 RainyOver: '<g transform="translate(18 -18) rotate(18) scale(.82)"><path d="M0-1v11c0 5 7 5 7 0" fill="none" stroke="#34829f" stroke-width="2.6"/><path d="M-14 0c1-18 27-18 28 0-4-3-7-3-9.3 0-3-3-6.4-3-9.4 0C-7-3-10-3-14 0z" fill="#5fb0cb" stroke="#fff" stroke-width="2"/></g>',
 SpaceOver: '<path transform="scale(.9)" d="M-23 4C-39 14-27 21-1 12S40-11 22-9" fill="none" stroke="#a98fdd" stroke-width="4"/>',
 SnacksUnder: '<path d="M-10-25c-5-5 4-7 0-12M0-27c-5-5 4-7 0-12M10-25c-5-5 4-7 0-12" fill="none" stroke="#d9a88f" stroke-width="2.6"/>',
 OceanOver: '<g fill="#bfe6f5" stroke="#5b9fc0" stroke-width="1.800"><circle cx="17" cy="-17" r="5.500"/><circle cx="24" cy="-28" r="3.400"/><circle cx="15" cy="-30" r="2.200"/></g>',
 ForestUnder: '<path d="M-21-8l-3-21 17 10zM21-8l3-21-17 10z" fill="#f0914f" stroke="#f0914f" stroke-width="3"/><path d="M-18-17l-3-9 8 5zM18-17l3-9-8 5z" fill="#5a3a2a"/>',
 FestivalOver: '<g transform="translate(13 -17) rotate(28)"><path d="M-9 4L0-18 9 4q-9 4-18 0z" fill="#cdb6f5" stroke="#fff" stroke-width="2"/><path d="M-5.500-4q5 2 9 0" fill="none" stroke="#e5636b" stroke-width="2.600"/><circle cx="0" cy="-19" r="3.200" fill="#ffd36b"/></g>'
};
const kinds = {Garden:["leaf","flower","snail","mush"], Cats:["cath","paw","fish","yarn"], Rainy:["umb","drop","boat","cloud"], Space:["star","plan","rock","moon"], Snacks:["cup","sam","man","ice"], Ocean:["shell","sea","fish","wave"], Forest:["pine","acorn","feather","berry"], Festival:["lant","gift","star","ball"], FestivalSnow:["flake","gift","star","pine"], FestivalParty:["ball","gift","star","ice"]};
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
const motion = {wag:"w", bob:"b", eyes:"e", rain:"r", top:"t", part:"h"};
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
/* ---- The character on the home page's bar: its body, its faces, and what it puts on or plays with. */
const ln = L + ' fill="none"';
const pair = (left, right) => [left, right];
const eyes = {
 Plain: pair('<circle cx="0" cy="0" r="2.3" fill="#22282a" class="eyes"/>', '<circle cx="0" cy="0" r="2.3" fill="#22282a" class="eyes"/>'),
 Happy: pair(`<path d="M-3 1.200q3-4.500 6 0" ${ln}/>`, `<path d="M-3 1.200q3-4.500 6 0" ${ln}/>`),
 Sleepy: pair(`<path d="M-3 0q3 3.500 6 0" ${ln}/>`, `<path d="M-3 0q3 3.500 6 0" ${ln}/>`),
 Wow: pair('<circle cx="0" cy="-1" r="3.600" fill="#22282a"/><circle cx="1.200" cy="-2.200" r="1.200" fill="#fff"/>', '<circle cx="0" cy="-1" r="3.600" fill="#22282a"/><circle cx="1.200" cy="-2.200" r="1.200" fill="#fff"/>')};
const mouths = {
 Plain: `<path d="M-3.5 4.5q3.5 4 7 0" ${ln}/>`,
 Happy: `<path d="M-5 4.500h10q-1 6-5 6t-5-6z" fill="#8c3a40" ${L}/>`,
 Sleepy: '<ellipse cx="0" cy="6.500" rx="1.800" ry="2.100" fill="#22282a"/>',
 Wow: `<ellipse cx="0" cy="8" rx="2.800" ry="3.600" fill="#8c3a40" ${L}/>`};
const cheeks = '<g fill="#f08a8a" opacity=".55"><ellipse cx="-12.500" cy="5" rx="3.400" ry="2.100"/><ellipse cx="12.500" cy="5" rx="3.400" ry="2.100"/></g>';
const look = (m, x, y, s) => at(x, y, s, at(-7, 0, 1, eyes[m][0]) + at(7, 0, 1, eyes[m][1]) + mouths[m] + cheeks);
/* The frog's eyes sit on top of its head. */
const frogLook = m => at(-15, -37, m === "Plain" ? 1.3 : 1, eyes[m][0]) + at(9, -37, m === "Plain" ? 1.3 : 1, eyes[m][1]) +
 (m === "Plain" ? `<path d="M-10-23q7 6 14 0" ${ln}/>` : at(-3, -28, 1, mouths[m])) + '<g fill="#f08a8a" opacity=".55"><ellipse cx="-19" cy="-24" rx="3.6" ry="2.1"/><ellipse cx="13" cy="-24" rx="3.6" ry="2.1"/></g>';
const without = (svg, part, to = "") => { if (!svg.includes(part)) throw Error("not in the drawing: " + part); return svg.replace(part, to); };
const group = (svg, pattern) => { if (!pattern.test(svg)) throw Error(pattern); return svg.replace(pattern, '<g class="part">$&</g>'); };
/* f: where the face is and its size; cap: where the nightcap sits; arm: shoulder and colour; toy: what comes past, and its colour. */
const friends = {
 Garden: {art:C.sprout(), f:[0,-24,1], cap:-41, arm:[-22,-14,"#cfe14f"], toy:["snail","#f5c38a"]},
 Cats: {art:C.cat(), f:[0,-38,1], cap:-52, arm:[-18,-13,"#f5b66b"], toy:["yarn","#f28b82"]},
 Rainy: {art:C.frog(), f:[-3,-37,1], cap:-43, arm:[-25,-11,"#a8d878"], toy:["boat","#fff3d6"]},
 Space: {art:C.astro(), f:[0,-48,.9], cap:-71, toy:["star","#ffd36b"]},
 Snacks: {art:C.chai(), f:[0,-25,.92], cap:-51, arm:[-16,-16,"#d99a5f"], toy:["man","#ffc94d"]},
 Ocean: {art:C.octopus(), f:[0,-24,1], cap:-39, arm:[-22,-12,"#f2a0b5"], toy:["fish","#ffd36b"]},
 Forest: {art:C.fox(), f:[0,-41,.95], cap:-56, arm:[-17,-14,"#f0914f"], toy:["acorn","#d9a066"]},
 Festival: {art:group(C.lamp(), /<path class="bob"[^>]*><path class="bob"[^>]*>/), f:[0,-12,.85], cap:-25, arm:[-28,-12,"#e07f4a"], toy:["star","#ffd36b"]},
 FestivalSnow: {art:group(C.snowman(), /<path d="M-16-60h32[^>]*><path d="M-11-65h22[^>]*>/), f:[0,-49,.8], cap:-60, toy:["gift","#f28b82"]},
 FestivalParty: {art:group(C.cupcake(), /<circle cx="2" cy="-58"[^>]*><path d="M3-63[^>]*>/), f:[0,-15,.85], cap:-50, arm:[-18,-13,"#f4b6c6"], toy:["gift","#8ecff6"]}};
const props = {
 Letter: `<path d="M-15-10h30v20h-30z" fill="#fff" ${L}/><path d="M-15-9L0 3 15-9" ${ln}/><circle cx="14" cy="-10" r="5.500" fill="#e5484d" ${L}/>`,
 Heart: at(0, 0, 2.2, '<path d="M0 3.800C-6-.5-4.500-5.500-1.800-4.700-.6-4.300 0-3 0-3S.6-4.300 1.800-4.700C4.500-5.500 6-.5 0 3.800z" fill="#e5484d" stroke="#22282a" stroke-width=".8"/>'),
 Bubble: '<circle r="8" fill="#bfe6f5" opacity=".9" stroke="#5b9fc0" stroke-width="2"/><path d="M-4-3q1-2 3-2.500" fill="none" stroke="#fff" stroke-width="2"/>',
 Spark: '<path d="M0-9l2.500 6.500L9 0 2.500 2.500 0 9-2.500 2.500-9 0l6.500-2.500z" fill="#ffc94d" stroke="#22282a" stroke-width="1.500"/>',
 Flower: [0,72,144,216,288].map(r => `<g transform="rotate(${r})"><ellipse cx="0" cy="-8" rx="5" ry="7.500" fill="#f4a3bd" ${L}/></g>`).join("") + `<circle r="5" fill="#ffd36b" ${L}/>`,
 Fly: '<g fill="#dcebf0" stroke="#22282a" stroke-width="1.300"><ellipse cx="-4" cy="-5" rx="5" ry="3"/><ellipse cx="4" cy="-5" rx="5" ry="3"/></g><circle r="4" fill="#22282a"/>',
 Zed: '<path d="M-4-4h8l-8 8h8" fill="none" stroke="*" stroke-width="2.600"/>'};
const art = {};
for (const n of Object.keys(kinds)) {
  art[n + "Day"] = scene(n, false);
  art[n + "Night"] = scene(n, true);
  art[n + "Tile"] = tile(n);
  const c = friends[n], [x, y, s] = c.f;
  art[n + "Friend"] = n !== "Rainy" ? without(c.art, face(...(n === "Forest" || n === "Festival" || n === "FestivalSnow" || n === "FestivalParty" || n === "Snacks" || n === "Space" ? c.f : [x, y])))
    : c.art.slice(0, c.art.indexOf('<g class="eyes"')) + '<path d="M20-14q8-1 10-7" fill="none" ' + L + '/>';
  for (const m of Object.keys(eyes)) art[n + m] = n === "Rainy" ? frogLook(m) : look(m, x, y, s);
  if (c.arm) art[n + "Arm"] = at(c.arm[0], c.arm[1], 1, `<g fill="none"><path d="M0 0Q-9-1-14-13" stroke="#22282a" stroke-width="12.400"/><path d="M0 0Q-9-1-14-13" stroke="${c.arm[2]}" stroke-width="8"/></g>`);
  art[n + "Cap"] = at(n === "Rainy" ? -3 : 0, c.cap, 1, `<path d="M-15 0C-12-22 8-28 24-10c-6-2-8 1-9 10z" fill="#7f9fe0" ${L}/><path d="M-17-3q17-6 34 0v6q-17-6-34 0z" fill="#fff" ${L}/><circle cx="25" cy="-9" r="5" fill="#fff" ${L}/>`);
  art[n + "Sun"] = at(x, y, s, `<path d="M-13-4h11v4q-1 5-5.500 5T-13 0zM2-4h11v4q-1 5-5.500 5T2 0z" fill="#22282a"/><path d="M-3-3h6M-13-3l-5-1M13-3l5-1" ${ln}/><path d="M-10.500-1.500l3-1M4.500-1.500l3-1" stroke="#fff" fill="none" stroke-width="1.400"/>`);
  art[n + "Toy"] = `<g fill="${c.toy[1]}" stroke="#22282a" stroke-width="1.8">${M[c.toy[0]]}</g>`;
}
Object.assign(art, extras, props);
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
/* The same drawings as plain SVG for the web's guest pages. */
const web = {};
for (const n of Object.keys(kinds)) for (const part of ["Day", "Night", "Friend", "Plain", "Happy", "Sleepy", "Wow", "Arm", "Under", "Over"]) if (art[n + part]) web[n + part] = art[n + part];
fs.writeFileSync("src/components/guest/guest-art.ts", "/** Made by scripts/native-styles.cjs: change the drawings there. */\nexport const guestArt: Record<string, string> = " + JSON.stringify(web, null, 1) + ";\n");
