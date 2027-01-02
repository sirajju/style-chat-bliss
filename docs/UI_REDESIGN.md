# How Bliss looks

One look for both apps: a pale page, white pieces floating on it, near-black for the main action and one accent colour. After dark the same pieces on near-black. The Android app sets the look and the web app follows it.

## Where the values live

| | Android | Web |
|---|---|---|
| Page, cards, text, avatars | `Look.kt` | the first blocks of `src/index.css` |
| Accent colours | `Paints.kt` | `data-accent` in `src/index.css`, `src/lib/appearance.ts` |
| Your own bubbles | `Look.bubbles`, `Night` | `--bliss-own-*` in `src/index.css` |

Change one side and change the other. The names stored on the server (`emerald`, `blue`, `violet`, `rose`, `amber`, `slate`) stay as they are. People see Lime, Ocean, Lilac, Rose, Honey and Graphite. Android also has Mint and Coral.

## The pieces

- **Tab bar.** Chats, Updates, one large round button, Calls, You. It floats at the bottom of a phone and stands at the side of a wide window. On Android the large button is the camera; on the web it starts a chat. On a phone an open chat covers the bar.
- **Chat.** The wallpaper fills the whole chat. The header, the message box and the round buttons float on it.
- **Bubbles.** Corners of 22 px, 7 px where the tail is. Ticks stay grey until the message is read, then turn blue, in every colour.
- **Settings.** White groups of rows on the page, one small tile with an icon per row.
- **Main action.** Near-black with white text; off-white with dark text after dark. The accent is for sending, counts and what is switched on.
- **People without a photo** get their initials on a quiet tint. The same name has the same tint in both apps.

On the web the shared pieces are `bliss-island`, `bliss-round`, `bliss-group` and `bliss-tab` in `src/index.css`, and `src/components/AppNav.tsx`.

## Rules

- Text needs a contrast of 4.5 to 1 against what is behind it, in every colour and in both modes.
- Everything works with the keyboard, and the focus is visible.
- Respect "reduce motion".
- Nothing scrolls sideways at 320 px.
- Write what happens: "Save changes", not "Submit". No capitals for decoration.

## Checking it in a browser

`/preview` on the development server shows the web app with made-up chats. `tests/ui-redesign.browser.mjs` opens it, and a signed-in app with made-up answers, in a real browser. It needs Playwright, in a folder of its own:

```sh
VITE_API_BASE_URL=/api npm run dev -- --host 127.0.0.1 --port 4183 --strictPort

PLAYWRIGHT_MODULE=file:///path/to/node_modules/playwright/index.mjs \
BLISS_UI_PART=preview \
BLISS_UI_URL=http://127.0.0.1:4183 \
BLISS_UI_SCREENSHOTS=/tmp/bliss-ui \
node tests/ui-redesign.browser.mjs
```

It refuses any address that isn't your own computer. `BLISS_UI_PART` runs one part. `preview`, `calls`, `profile-loading` and `self-chat` work. The other parts wait for things the app no longer shows, and failed before the web app was redesigned too.

On Android, `app/src/test/java/app/bliss/mobile/snap/` draws the screens without a phone.
