import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { QRCodeSVG } from 'qrcode.react';
import { Camera, CheckCheck, CircleDashed, Download, Globe, MessageCircle, Mic, MoreVertical, Phone, Play, Search, User } from 'lucide-react';
import { ThemeToggle } from '@/components/ThemeToggle';
import { API_BASE } from '@/lib/api-base';
import { androidOffer, type AndroidOffer } from '@/lib/platform-gate';
import { Brand, Face, Friend, GuestPage, Scene } from '@/components/guest/Guest';
import { guestLooks, pickLook, useGuestLook, type GuestLook } from '@/components/guest/looks';

/** The Android app, when the owner has put one on this server. Null while loading or when there is none. */
function useAndroidOffer() {
  const [offer, setOffer] = useState<AndroidOffer | null>(null);
  useEffect(() => {
    let active = true;
    fetch(`${API_BASE}/platform`, { cache: 'no-store' })
      .then(r => (r.ok ? r.json() : null))
      .then(body => { if (active) setOffer(androidOffer(body)); })
      .catch(() => { /* offline or an older server: no download */ });
    return () => { active = false; };
  }, []);
  return offer;
}

const offerLine = (offer: AndroidOffer) =>
  [offer.version && `Version ${offer.version}`, offer.megabytes && `${offer.megabytes} MB`, 'Android 8 or newer'].filter(Boolean).join(', ');

const DownloadButton = ({ offer, className = '' }: { offer: AndroidOffer; className?: string }) => (
  <a href={offer.path} download="Bliss.apk" className={'g-btn ' + className}><Download className="h-5 w-5" aria-hidden="true" />Download for Android</a>
);

const chats = [
  { letters: 'M', tone: '#e6dcea', name: 'Maya', text: 'See you tomorrow 👋', time: '1:20 pm', unread: 3 },
  { letters: 'WT', tone: '#e3dbe9', name: 'Weekend trip', text: 'Sam: Train at 8', time: '12:22 pm' },
  { letters: 'L', tone: '#dfe7c2', name: 'Leo', text: 'Voice message', time: '11:05 am', unread: 1 },
  { letters: 'BC', tone: '#dbe2ea', name: 'Book club', text: 'Chapter four by Friday', time: 'Yesterday' },
];

/** The Android app's home page in the chosen look. */
function Device({ look }: { look: GuestLook }) {
  return (
    <div className="g-device" aria-hidden="true">
      <div className="g-screen">
        <div className="relative h-[112px] overflow-hidden" style={{ background: 'var(--g-sky)' }}>
          <Scene look={look} className="absolute bottom-0 left-0 w-full" />
          <div className="relative flex items-center justify-between px-4 pt-4"><b className="text-[17px] tracking-tight">Bliss</b><MoreVertical className="h-4 w-4" /></div>
        </div>
        <div className="relative -mt-4 px-3">
          <div className="g-island flex h-8 items-center gap-2 px-3" style={{ boxShadow: 'none' }}><Search className="g-muted h-3.5 w-3.5" /><span className="g-muted">Search</span></div>
          <div className="mt-2.5 flex gap-1.5 font-semibold">
            <span className="rounded-full px-3 py-1" style={{ background: 'var(--g-ink)', color: 'var(--g-onink)' }}>All</span>
            {['Unread 2', 'Groups'].map(t => <span key={t} className="g-island g-muted px-3 py-1" style={{ boxShadow: 'none' }}>{t}</span>)}
          </div>
          <div className="mt-3 space-y-2.5">
            {chats.map(c => (
              <div key={c.name} className="flex items-center gap-2.5 px-1">
                <Face look={look} letters={c.letters} tone={c.tone} size={36} />
                <div className="min-w-0 flex-1"><b className="block text-[12px]">{c.name}</b><span className="g-muted block truncate">{c.text}</span></div>
                <div className="text-right"><span className="block text-[10px]" style={{ color: c.unread ? 'var(--g-link)' : 'var(--g-muted)' }}>{c.time}</span>
                  {c.unread ? <b className="ml-auto mt-0.5 grid h-4 w-fit min-w-4 place-items-center rounded-full px-1 text-[9px]" style={{ background: 'var(--g-bright)', color: 'var(--g-on)' }}>{c.unread}</b> : <span className="block h-[18px]" />}</div>
              </div>
            ))}
          </div>
        </div>
        <div className="absolute inset-x-2.5 bottom-3">
          <Friend look={look} className="absolute bottom-[calc(100%-3px)] left-1 h-14" />
          <div className="g-island relative grid h-[52px] grid-cols-5 items-center rounded-[26px] text-center text-[8px] font-semibold">
            {([[MessageCircle, 'Chats'], [CircleDashed, 'Updates'], null, [Phone, 'Calls'], [User, 'You']] as const).map((tab, i) => {
              if (!tab) return <span key="camera" className="mx-auto -mt-7 grid h-12 w-12 place-items-center rounded-full border-2 text-white" style={{ background: '#15181a', borderColor: 'var(--g-card)', boxShadow: '0 0 0 2px var(--g-deep)' }}><Camera className="h-4 w-4" /></span>;
              const [Icon, label] = tab;
              return <span key={label} className={i ? 'g-muted' : ''}><Icon className="mx-auto mb-0.5 h-4 w-4" />{label}</span>;
            })}
          </div>
        </div>
      </div>
    </div>
  );
}

/** Eight styles to try on. The whole page changes with the choice. */
function LookPicker({ look }: { look: GuestLook }) {
  return (
    <fieldset className="g-island g-looks">
      <legend className="sr-only">Try a style</legend>
      {guestLooks.map(l => (
        <label key={l.id} className="g-look" title={l.id}>
          <input type="radio" name="look" value={l.id} aria-label={`${l.id}: ${l.about}`} checked={l.id === look.id} onChange={() => pickLook(l.id)} />
          <span style={{ background: l.sky }}><Friend look={l} className="mx-auto mt-[14%] h-[86%] w-[86%]" /></span>
        </label>
      ))}
    </fieldset>
  );
}

/** Hold to film, let go to send: the app's camera button, with a character in front of the lens. */
function HoldToFilm({ look }: { look: GuestLook }) {
  const [held, setHeld] = useState(false);
  const [note, setNote] = useState('Hold the button');
  const since = useRef(0);
  const start = () => { if (since.current) return; since.current = Date.now(); setHeld(true); setNote('Filming. Let go to send'); };
  const stop = (send: boolean) => {
    if (!since.current) return;
    const seconds = (Date.now() - since.current) / 1000;
    since.current = 0;
    setHeld(false);
    setNote(send && seconds >= 0.6 ? `Sent to Maya, ${Math.max(1, Math.round(seconds))} s` : 'Hold it a little longer');
  };
  return (
    <div className="g-card flex flex-col items-center overflow-hidden px-6 pb-8 pt-7">
      <div className="g-lens relative grid h-56 w-56 place-items-end overflow-hidden rounded-full" data-on={held} style={{ background: 'var(--g-sky)' }}>
        <Friend look={look} mood={held ? 'Happy' : 'Sleepy'} wave={held} className="mx-auto h-44" />
      </div>
      <button type="button" className="g-hold mt-6" data-on={held} aria-label="Camera button: hold to try it"
        onPointerDown={e => { if (e.button) return; e.currentTarget.setPointerCapture(e.pointerId); start(); }}
        onPointerUp={() => stop(true)} onPointerCancel={() => stop(false)} onContextMenu={e => e.preventDefault()}
        onKeyDown={e => { if (e.key === ' ' || e.key === 'Enter') { e.preventDefault(); start(); } }}
        onKeyUp={e => { if (e.key === ' ' || e.key === 'Enter') stop(true); }} onBlur={() => stop(false)}>
        <Camera className="h-7 w-7" aria-hidden="true" />
      </button>
      <p role="status" className="mt-4 text-[15px] font-semibold">{note}</p>
    </div>
  );
}

const ways = [
  ['Tap', 'for the camera, with photos and video.'],
  ['Hold', 'for a quick round video of yourself.'],
  ['Swipe up', 'to keep filming with your hands free.'],
  ['Turn sideways', 'for a voice message or a new chat.'],
];

const faqs = [
  { q: 'Do I need a phone number?', a: 'No. You sign up with your name, an email address and a password.' },
  { q: 'Why does my account need approval?', a: 'Bliss runs on a private server. The person who runs it approves each new account, so only people they know can join.' },
  { q: 'Can the server read my messages?', a: 'Not in chats with encryption turned on: the keys are made on your devices. You turn it on for each chat from its menu. Chats without it are protected on the way, but the server can read them.' },
  { q: 'Is the Android app safe to install?', a: "It is signed and comes straight from this server. Android may ask you to allow installs from your browser the first time." },
  { q: 'Is there an iPhone app?', a: 'Not yet. Open Bliss in Safari and choose Add to Home Screen. It then opens like an app.' },
  { q: 'What happens if I lose my phone?', a: 'Sign in on the new one. For encrypted chats you also need your recovery key, so save it somewhere safe.' },
];

/** Questions as a chat: ask one and the answer comes back. */
function Ask({ look }: { look: GuestLook }) {
  const [asked, setAsked] = useState([0]);
  const left = faqs.map((_, i) => i).filter(i => !asked.includes(i));
  return (
    <div>
      <div className="space-y-2.5" aria-live="polite">
        {asked.map(i => (
          <div key={i} className="space-y-2.5">
            <p className="g-bubble own">{faqs[i].q}<CheckCheck className="ml-2 inline h-4 w-4 text-[#1769b5] dark:text-[#6bb5f5]" aria-hidden="true" /></p>
            <div className="flex items-end gap-2"><Face look={look} letters="B" tone="#dfe7c2" size={34} /><p className="g-bubble">{faqs[i].a}</p></div>
          </div>
        ))}
      </div>
      {left.length > 0 && <div className="mt-6 flex flex-wrap justify-end gap-2">
        {left.map(i => <button key={i} type="button" className="g-btn plain small" onClick={() => setAsked(a => [...a, i])}>{faqs[i].q}</button>)}
      </div>}
    </div>
  );
}

const wave = [7, 12, 18, 10, 24, 15, 8, 20, 27, 12, 17, 9, 22, 14, 7, 16, 11, 19, 25, 13, 8, 15, 10, 6];
const wrap = 'mx-auto w-full max-w-6xl px-5 sm:px-8';
const heading = 'text-[2rem] font-bold leading-[1.1] sm:text-[2.75rem]';

const Landing = () => {
  const offer = useAndroidOffer();
  const look = useGuestLook();
  const downloadUrl = offer && typeof window !== 'undefined' ? new URL(offer.path, window.location.origin).toString() : '';
  return (
    <GuestPage className="min-h-screen overflow-x-clip">
      <header className="sticky top-3 z-40 h-0">
        <nav aria-label="Main" className="g-island mx-auto flex h-[60px] w-[calc(100%-24px)] max-w-6xl items-center gap-1 pl-3 pr-2">
          <Link to="/" className="mr-auto rounded-2xl"><Brand size={38} /></Link>
          {[['#inside', 'What it does'], ['#join', 'How to join'], ['#questions', 'Questions']].map(([href, label]) => (
            <a key={href} href={href} className="g-muted hidden rounded-full px-3.5 py-2.5 text-[15px] font-medium hover:underline lg:block">{label}</a>
          ))}
          <ThemeToggle />
          <Link to="/login" className="g-btn small">Sign in</Link>
        </nav>
      </header>

      <main>
        <section className="g-hero">
          <Scene look={look} wide />
          <div className={wrap + ' g-stand relative pt-32 min-[1152px]:pt-44'}>
            <div className="max-w-[34rem]">
              <h1 className="text-[2.75rem] font-bold leading-[1.03] sm:text-[4rem]">A small messenger for your own people</h1>
              <p className="mt-5 max-w-[30rem] text-lg leading-8" style={{ color: 'var(--g-soft)' }}>
                Chats, calls, voice notes and updates, on a server run by someone you know. No ads, no trackers, no phone number.
              </p>
              <div className="mt-7 flex flex-col gap-3 sm:flex-row">
                {offer ? <DownloadButton offer={offer} /> : <Link to="/register" className="g-btn">Create your account</Link>}
                <Link to={offer ? '/register' : '/login'} className="g-btn plain">{offer && <Globe className="h-5 w-5" aria-hidden="true" />}{offer ? 'Use it in your browser' : 'Sign in'}</Link>
              </div>
              {offer && <p className="mt-3 text-sm" style={{ color: 'var(--g-soft)' }}>{offerLine(offer)}</p>}
            </div>
            <div className="g-phone"><Device look={look} /></div>
          </div>
        </section>
        <LookPicker look={look} />
        <p className="g-muted mx-auto mt-4 max-w-md px-5 text-center text-[15px]">Pick a style. In the Android app it dresses your chats, and its character lives on your tab bar.</p>

        <section id="inside" className={wrap + ' scroll-mt-20 pt-24 sm:pt-32'}>
          <div className="grid items-center gap-10 lg:grid-cols-2 lg:gap-20">
            <div>
              <h2 className={heading}>One button for the camera and your voice</h2>
              <dl className="mt-7">
                {ways.map(([how, what]) => (
                  <div key={how} className="flex gap-4 border-t py-3.5" style={{ borderColor: 'var(--g-hair)' }}>
                    <dt className="w-32 shrink-0 font-semibold">{how}</dt><dd className="g-muted">{what}</dd>
                  </div>
                ))}
              </dl>
              <p className="g-muted mt-4 text-[15px]">This button is part of the Android app.</p>
            </div>
            <HoldToFilm look={look} />
          </div>
        </section>

        <section className={wrap + ' pt-24 sm:pt-32'}>
          <h2 className={heading + ' max-w-2xl'}>The things you use every day, kept between you</h2>
          <div className="mt-10 grid gap-4 lg:grid-cols-5">
            <div className="g-card p-6 sm:p-8 lg:col-span-3">
              <div className="space-y-2.5" aria-hidden="true">
                <p className="g-bubble own">The spare key is under the blue pot</p>
                <p className="g-bubble break-all font-mono !text-[13px]" style={{ color: 'var(--g-muted)' }}>q8Zr+1vXn0cT/7LmYw2eKd9</p>
              </div>
              <h3 className="mt-7 text-xl font-bold">What you write, and what the server sees</h3>
              <p className="g-muted mt-2 leading-7">Turn on end-to-end encryption for a chat and its messages, photos and files are locked on your device. Only the people in the chat can open them.</p>
            </div>
            <div className="g-card flex flex-col p-6 sm:p-8 lg:col-span-2">
              <div className="g-bubble own flex w-full max-w-[280px] items-center gap-3 !ml-0" aria-hidden="true">
                <span className="grid h-10 w-10 shrink-0 place-items-center rounded-full text-white" style={{ background: '#15181a' }}><Play className="ml-0.5 h-4 w-4" fill="currentColor" /></span>
                <span className="flex h-7 flex-1 items-center gap-[3px]">{wave.map((h, i) => <span key={i} className="w-[3px] rounded-full" style={{ height: h, background: 'var(--g-deep)', opacity: i < 9 ? 1 : .45 }} />)}</span>
              </div>
              <h3 className="mt-7 text-xl font-bold">Voice notes and calls</h3>
              <p className="g-muted mt-2 leading-7">Record a voice note, or start a voice or video call straight from the chat.</p>
            </div>
            <div className="g-card p-6 sm:p-8 lg:col-span-2">
              <div className="flex items-center gap-3" aria-hidden="true">
                <span className="grid h-14 w-14 place-items-center rounded-full border-2 border-dashed text-xl font-bold" style={{ borderColor: 'var(--g-deep)' }}>1</span><b>Photo</b>
              </div>
              <h3 className="mt-7 text-xl font-bold">Gone when you want it gone</h3>
              <p className="g-muted mt-2 leading-7">Send a photo that opens once. Or let new messages clear after 24 hours, 7 days or 90 days.</p>
            </div>
            <div className="g-card p-6 sm:p-8 lg:col-span-3">
              <h3 className="text-xl font-bold">And the rest</h3>
              <ul className="g-muted mt-4 grid gap-x-8 gap-y-3 leading-6 sm:grid-cols-2">
                {['Updates that last 24 hours', 'Stickers, GIFs and reactions', 'Groups', 'App lock, and sign-in with a passkey', 'Reminders and messages sent later', 'Countdowns you share in a chat', 'Chats you can export with their media', 'A dark look for the evening'].map(t => <li key={t}>{t}</li>)}
              </ul>
            </div>
          </div>
        </section>

        <section id="join" className={wrap + ' scroll-mt-20 pt-24 sm:pt-32'}>
          <h2 className={heading}>How to join</h2>
          <ol className="mt-10 grid gap-8 md:grid-cols-3 md:gap-10">
            {[['Create your account', 'In the app or in any browser. Your name, an email address and a password are enough.'],
              ['Wait for a yes', 'The person who runs this server gets your request and approves it.'],
              ['Say hello', 'Sign in and find the people you know. If email is set up here, you get a message when you are in.']].map(([title, body], i) => (
              <li key={title}>
                <span className="g-tile text-lg font-bold" aria-hidden="true">{i + 1}</span>
                <h3 className="mt-4 text-xl font-bold">{title}</h3>
                <p className="g-muted mt-1.5 leading-7">{body}</p>
              </li>
            ))}
          </ol>
          <div id="download" className="mt-12 grid scroll-mt-24 gap-4 md:grid-cols-2">
            <div className="g-card flex flex-col p-6 sm:p-8">
              <h3 className="text-xl font-bold">Android</h3>
              {offer ? <>
                <div className="mt-3 flex flex-1 items-start gap-6">
                  <p className="g-muted flex-1 leading-7"><span className="hidden sm:inline">Scan the code with your phone, or download the app here. </span>Android may ask you to allow installs from your browser the first time.</p>
                  <div className="hidden rounded-[20px] border bg-white p-3 sm:block" style={{ borderColor: 'var(--g-hair)' }}><QRCodeSVG value={downloadUrl} size={108} level="M" fgColor="#15181a" title="Download link for the Android app" /></div>
                </div>
                <DownloadButton offer={offer} className="mt-6" />
                <p className="g-muted mt-3 text-center text-sm">{offerLine(offer)}</p>
              </> : <p className="g-muted mt-3 leading-7">This server doesn't offer the Android app yet. Bliss works in the browser on every phone and computer.</p>}
            </div>
            <div className="g-card flex flex-col p-6 sm:p-8">
              <h3 className="text-xl font-bold">Computer and iPhone</h3>
              <p className="g-muted mt-3 flex-1 leading-7">Bliss opens in Chrome, Edge, Firefox and Safari. On iPhone, open it in Safari and choose Add to Home Screen.</p>
              <div className="mt-6 flex flex-col gap-3 sm:flex-row">
                <Link to="/register" className="g-btn flex-1">Create account</Link>
                <Link to="/login" className="g-btn plain flex-1">Sign in</Link>
              </div>
            </div>
          </div>
        </section>

        <section id="questions" className="mx-auto w-full max-w-2xl scroll-mt-20 px-5 pt-24 sm:pt-32">
          <h2 className={heading + ' mb-8 text-center'}>Questions</h2>
          <Ask look={look} />
        </section>
      </main>

      <footer className={wrap + ' mt-24'}>
        <Friend look={look} className="h-20" />
        <div className="flex flex-col gap-4 border-t py-7 sm:flex-row sm:items-center sm:justify-between" style={{ borderColor: 'var(--g-hair)' }}>
          <p className="g-muted text-[15px]">Bliss runs on a server you trust.</p>
          <div className="flex gap-6 text-[15px]">
            <Link to="/privacy" className="g-link">Privacy</Link><Link to="/terms" className="g-link">Terms</Link><Link to="/login" className="g-link">Sign in</Link>
          </div>
        </div>
      </footer>
    </GuestPage>
  );
};

export default Landing;
