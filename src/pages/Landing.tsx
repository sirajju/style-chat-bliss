import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { QRCodeSVG } from 'qrcode.react';
import {
  ArrowRight, BadgeCheck, Check, CheckCheck, ChevronDown, Download, EyeOff, FileArchive, Fingerprint, Globe, KeyRound,
  Lock, Mic, Phone, Play, Server, ShieldCheck, Smartphone, Sparkles, Timer, UserCheck, Video,
} from 'lucide-react';
import { Button } from '@/components/ui/button';
import { ThemeToggle } from '@/components/ThemeToggle';
import { BlissLogo, BlissMark } from '@/components/BlissLogo';
import { API_BASE } from '@/lib/api-base';
import { androidOffer, type AndroidOffer } from '@/lib/platform-gate';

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
  [offer.version && `Version ${offer.version}`, offer.megabytes && `${offer.megabytes} MB`, 'Android 8+'].filter(Boolean).join(' · ');

const rise = 'animate-in fade-in-0 slide-in-from-bottom-3 fill-mode-both duration-700 motion-reduce:animate-none';

function DownloadButton({ offer, size = 'lg', className = '' }: { offer: AndroidOffer; size?: 'lg' | 'default'; className?: string }) {
  return (
    <a href={offer.path} download="Bliss.apk" className={className}>
      <Button size={size} className="w-full gap-2 bg-emerald-600 text-white shadow-lg shadow-emerald-600/25 hover:bg-emerald-700">
        <Download className="h-4 w-4" />Download for Android
      </Button>
    </a>
  );
}

/** A phone showing a chat whose messages arrive one after another. */
function PhonePreview() {
  const bubble = 'max-w-[80%] rounded-2xl px-3 py-2 text-[13px] leading-5 shadow-sm';
  return (
    <div className="relative mx-auto w-full max-w-[19rem] sm:max-w-[21rem]" aria-hidden="true">
      <div className="absolute -inset-10 -z-10 rounded-full bg-gradient-to-tr from-emerald-400/35 via-teal-300/20 to-sky-300/25 blur-3xl" />
      <div className="rounded-[2.6rem] border border-black/10 bg-neutral-900 p-2.5 shadow-2xl shadow-emerald-900/20 dark:border-white/10">
        <div className="overflow-hidden rounded-[2.1rem] bg-[#efeae2] dark:bg-[#0b141a]">
          <div className="flex items-center gap-2.5 bg-emerald-700 px-4 pb-3 pt-5 text-white dark:bg-[#1f2c34]">
            <span className="grid h-9 w-9 place-items-center rounded-full bg-gradient-to-br from-amber-300 to-rose-400 text-xs font-bold text-white">AN</span>
            <div className="min-w-0 flex-1">
              <p className="text-sm font-semibold">Ananya</p>
              <p className="text-[11px] text-white/75">typing…</p>
            </div>
            <Video className="h-4 w-4 text-white/85" /><Phone className="ml-3 h-4 w-4 text-white/85" />
          </div>
          <div className="space-y-2 px-3 py-4">
            <p className={`mx-auto w-fit rounded-lg bg-amber-50 px-2.5 py-1 text-center text-[10.5px] text-amber-900 dark:bg-[#182229] dark:text-amber-200/90 ${rise}`}>
              <Lock className="mr-1 inline h-3 w-3 -translate-y-px" />Messages are end-to-end encrypted
            </p>
            <div className={`${bubble} rounded-tl-sm bg-white dark:bg-[#202c33] dark:text-neutral-100 ${rise} delay-300`}>
              Are we still on for Sunday? ☀️<span className="ml-2 align-bottom text-[10px] text-neutral-500">9:41</span>
            </div>
            <div className={`${bubble} ml-auto rounded-tr-sm bg-[#d9fdd3] dark:bg-[#005c4b] dark:text-neutral-100 ${rise} delay-700`}>
              Of course! I'll bring the cake 🎂
              <span className="ml-2 inline-flex items-center gap-0.5 align-bottom text-[10px] text-neutral-500 dark:text-white/60">9:42<CheckCheck className="h-3.5 w-3.5 text-sky-500" /></span>
            </div>
            <div className={`${bubble} flex items-center gap-2 rounded-tl-sm bg-white dark:bg-[#202c33] ${rise} delay-1000`}>
              <span className="grid h-7 w-7 place-items-center rounded-full bg-emerald-600 text-white"><Play className="ml-0.5 h-3.5 w-3.5" /></span>
              <span className="flex h-6 flex-1 items-center gap-[2px]">
                {[5, 9, 14, 8, 18, 11, 6, 15, 20, 9, 13, 7, 16, 10, 5, 12, 8].map((h, i) => (
                  <span key={i} className="w-[3px] rounded-full bg-emerald-600/70 dark:bg-emerald-400/70" style={{ height: h }} />
                ))}
              </span>
              <span className="text-[10px] text-neutral-500">0:14</span>
            </div>
            <div className={`${bubble} ml-auto w-fit rounded-tr-sm bg-[#d9fdd3] dark:bg-[#005c4b] dark:text-neutral-100 ${rise} delay-[1300ms]`}>
              See you there 💚
            </div>
          </div>
          <div className="flex items-center gap-2 px-3 pb-4">
            <div className="flex-1 rounded-full bg-white px-4 py-2 text-[12px] text-neutral-400 dark:bg-[#202c33]">Message</div>
            <span className="grid h-9 w-9 place-items-center rounded-full bg-emerald-600 text-white"><Mic className="h-4 w-4" /></span>
          </div>
        </div>
      </div>
      <div className={`absolute -left-6 top-24 hidden items-center gap-2 rounded-2xl border border-border/60 bg-background/90 px-3 py-2 text-xs font-medium shadow-xl backdrop-blur sm:flex ${rise} delay-500`}>
        <span className="grid h-7 w-7 place-items-center rounded-full bg-emerald-100 text-emerald-700 dark:bg-emerald-900/60 dark:text-emerald-300"><ShieldCheck className="h-4 w-4" /></span>
        Keys stay on your phone
      </div>
      <div className={`absolute -right-5 bottom-28 hidden items-center gap-2 rounded-2xl border border-border/60 bg-background/90 px-3 py-2 text-xs font-medium shadow-xl backdrop-blur sm:flex ${rise} delay-[1500ms]`}>
        <span className="grid h-7 w-7 place-items-center rounded-full bg-sky-100 text-sky-700 dark:bg-sky-900/60 dark:text-sky-300"><Video className="h-4 w-4" /></span>
        Video calls
      </div>
    </div>
  );
}

const features = [
  { icon: Lock, title: 'End-to-end encryption', body: 'Turn it on for any chat. Messages, photos and files are locked on your device; the server only ever holds noise.', wide: true },
  { icon: Phone, title: 'Voice and video calls', body: 'Clear one-to-one calls, straight from the chat.' },
  { icon: Mic, title: 'Voice notes', body: 'Hold to record, slide to cancel, send in a tap.' },
  { icon: Sparkles, title: 'Status, stickers and GIFs', body: 'Share a moment for 24 hours. Bring your WhatsApp stickers along.' },
  { icon: Timer, title: 'Disappearing messages', body: 'Clear new messages after 24 hours, 7 days or 90 days.' },
  { icon: EyeOff, title: 'View once', body: 'Photos and videos that open one time and are gone.' },
  { icon: Fingerprint, title: 'App lock and passkeys', body: 'Unlock with your fingerprint, sign in without a password.' },
  { icon: FileArchive, title: 'Backups you own', body: 'Export any chat with its media, or everything, whenever you like.', wide: true },
];

const steps = [
  { icon: Smartphone, title: 'Get Bliss', body: 'Install the Android app, or open Bliss in any browser.' },
  { icon: UserCheck, title: 'Ask to join', body: 'Create your account. The owner of this server gets your request.' },
  { icon: BadgeCheck, title: 'Start chatting', body: 'Once you are approved, Bliss tells you in-app and by email.' },
];

const faqs = [
  { q: 'Why do accounts need approval?', a: 'Bliss runs on a private server. The person who runs it approves each new account, so only people they know can join, and there is no spam.' },
  { q: 'Is the Android app safe to install?', a: 'It is signed with this server\'s own key and downloaded straight from it. Android may ask you to allow installs from your browser the first time.' },
  { q: 'Can the server read my messages?', a: 'Not in encrypted chats. Keys are created on your devices, and the server only stores encrypted data. Save your recovery key to move to a new phone.' },
  { q: 'Is there an iPhone app?', a: 'Not yet. On iPhone, open Bliss in Safari and add it to your Home Screen; it works like an app.' },
];

const Landing = () => {
  const offer = useAndroidOffer();
  const downloadUrl = offer && typeof window !== 'undefined' ? new URL(offer.path, window.location.origin).toString() : '';
  return (
    <div className="min-h-screen overflow-x-hidden bg-background text-foreground">
      <header className="sticky top-0 z-40 border-b border-border/50 bg-background/75 backdrop-blur-xl">
        <nav className="mx-auto flex max-w-6xl items-center justify-between gap-3 px-4 py-3 sm:px-6">
          <Link to="/" className="rounded-lg focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-500"><BlissLogo markClassName="h-9 w-9" /></Link>
          <div className="hidden items-center gap-1 md:flex">
            {[['#features', 'Features'], ['#privacy', 'Privacy'], ['#join', 'How it works'], ['#download', 'Download']].map(([href, label]) => (
              <a key={href} href={href} className="rounded-md px-3 py-2 text-sm font-medium text-muted-foreground transition-colors hover:text-foreground">{label}</a>
            ))}
          </div>
          <div className="flex items-center gap-1.5 sm:gap-2">
            <ThemeToggle />
            <Link to="/login"><Button variant="ghost" size="sm">Sign in</Button></Link>
            <a href="#download"><Button size="sm" className="bg-emerald-600 text-white hover:bg-emerald-700">Get Bliss</Button></a>
          </div>
        </nav>
      </header>

      <main>
        <section className="relative">
          <div className="pointer-events-none absolute inset-0 -z-10 bg-[radial-gradient(60rem_30rem_at_70%_-10%,rgba(16,185,129,0.16),transparent),radial-gradient(40rem_24rem_at_0%_20%,rgba(20,184,166,0.10),transparent)]" />
          <div className="mx-auto grid max-w-6xl items-center gap-14 px-4 pb-16 pt-12 sm:px-6 lg:grid-cols-[1.1fr_1fr] lg:pb-24 lg:pt-20">
            <div className="text-center lg:text-left">
              <p className={`mb-5 inline-flex items-center gap-1.5 rounded-full border border-emerald-600/20 bg-emerald-50 px-3 py-1 text-xs font-semibold text-emerald-800 dark:bg-emerald-950/60 dark:text-emerald-200 ${rise}`}>
                <Lock className="h-3.5 w-3.5" />Private · Invite-only · End-to-end encrypted
              </p>
              <h1 className={`text-[2.6rem] font-extrabold leading-[1.05] tracking-tight sm:text-6xl ${rise} delay-100`}>
                Your people.<br />
                <span className="bg-gradient-to-r from-emerald-600 via-teal-500 to-sky-500 bg-clip-text text-transparent">Your server.</span><br />
                Your messages.
              </h1>
              <p className={`mx-auto mt-6 max-w-xl text-base leading-7 text-muted-foreground sm:text-lg lg:mx-0 ${rise} delay-200`}>
                Bliss is a calm, familiar messenger for the people you trust. Chats, voice notes, calls and status updates, on a server that answers to you, not to advertisers.
              </p>
              <div className={`mx-auto mt-8 flex max-w-md flex-col gap-3 sm:max-w-none sm:flex-row sm:justify-center lg:justify-start ${rise} delay-300`}>
                {offer
                  ? <DownloadButton offer={offer} />
                  : <Link to="/register"><Button size="lg" className="w-full gap-2 bg-emerald-600 text-white shadow-lg shadow-emerald-600/25 hover:bg-emerald-700">Create your account<ArrowRight className="h-4 w-4" /></Button></Link>}
                <Link to={offer ? '/register' : '/login'}>
                  <Button size="lg" variant="outline" className="w-full gap-2"><Globe className="h-4 w-4" />{offer ? 'Use it in your browser' : 'Sign in'}</Button>
                </Link>
              </div>
              <p className={`mt-3 text-xs text-muted-foreground ${rise} delay-300`}>{offer ? offerLine(offer) : 'Works in any modern browser'}</p>
              <ul className={`mt-8 flex flex-wrap justify-center gap-x-5 gap-y-2 text-sm text-muted-foreground lg:justify-start ${rise} delay-500`}>
                {['No ads', 'No trackers', 'No phone number needed'].map(t => (
                  <li key={t} className="inline-flex items-center gap-1.5"><Check className="h-4 w-4 text-emerald-600" />{t}</li>
                ))}
              </ul>
            </div>
            <PhonePreview />
          </div>
        </section>

        <section id="features" className="scroll-mt-20 border-y border-border/50 bg-muted/30 py-20">
          <div className="mx-auto max-w-6xl px-4 sm:px-6">
            <p className="text-center text-sm font-semibold uppercase tracking-widest text-emerald-600">Features</p>
            <h2 className="mt-2 text-center text-3xl font-bold tracking-tight sm:text-4xl">Everything you expect. Nothing you don't.</h2>
            <p className="mx-auto mt-3 max-w-2xl text-center text-muted-foreground">The messenger you already know how to use, without handing your conversations to anyone.</p>
            <div className="mt-12 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
              {features.map(f => (
                <div key={f.title} className={`group flex gap-4 rounded-2xl border border-border/60 bg-background p-5 shadow-sm sm:block sm:p-6 transition duration-300 hover:-translate-y-0.5 hover:shadow-lg motion-reduce:transition-none ${f.wide ? 'lg:col-span-2' : ''}`}>
                  <span className="grid h-11 w-11 shrink-0 place-items-center rounded-xl bg-gradient-to-br from-emerald-500 to-teal-600 text-white shadow-md shadow-emerald-600/20 transition-transform duration-300 group-hover:scale-105"><f.icon className="h-5 w-5" /></span>
                  <div>
                    <h3 className="font-semibold sm:mt-5">{f.title}</h3>
                    <p className="mt-1 text-sm leading-6 text-muted-foreground sm:mt-1.5">{f.body}</p>
                  </div>
                </div>
              ))}
            </div>
          </div>
        </section>

        <section id="privacy" className="mx-auto max-w-6xl scroll-mt-20 px-4 py-20 sm:px-6">
          <div className="relative overflow-hidden rounded-[2rem] bg-neutral-950 p-8 text-white shadow-2xl sm:p-14">
            <div className="pointer-events-none absolute -right-24 -top-24 h-80 w-80 rounded-full bg-emerald-500/30 blur-3xl" />
            <div className="pointer-events-none absolute -bottom-32 -left-16 h-72 w-72 rounded-full bg-sky-500/20 blur-3xl" />
            <div className="relative grid gap-10 lg:grid-cols-[1.2fr_1fr] lg:items-center">
              <div>
                <p className="text-sm font-semibold uppercase tracking-widest text-emerald-400">Privacy</p>
                <h2 className="mt-2 text-3xl font-bold tracking-tight sm:text-4xl">Built so even the server can't snoop.</h2>
                <p className="mt-4 leading-7 text-white/75">In an encrypted chat, keys are created on your phone and never leave it unprotected. The server stores and forwards scrambled data it cannot open. Save your recovery key, and a new phone picks up right where you left off.</p>
              </div>
              <ul className="space-y-3">
                {[
                  [KeyRound, 'Keys made on your device'],
                  [Server, 'Runs on a server its owner controls'],
                  [ShieldCheck, 'A recovery key for your next phone'],
                  [EyeOff, 'No ads, analytics or data sales'],
                ].map(([Icon, text]) => {
                  const I = Icon as typeof Lock;
                  return (
                    <li key={text as string} className="flex items-center gap-3 rounded-2xl bg-white/[0.06] px-4 py-3 ring-1 ring-white/10">
                      <span className="grid h-9 w-9 place-items-center rounded-xl bg-emerald-500/15 text-emerald-300"><I className="h-[18px] w-[18px]" /></span>
                      <span className="text-sm font-medium">{text as string}</span>
                    </li>
                  );
                })}
              </ul>
            </div>
          </div>
        </section>

        <section id="join" className="scroll-mt-20 pb-20">
          <div className="mx-auto max-w-6xl px-4 sm:px-6">
            <p className="text-center text-sm font-semibold uppercase tracking-widest text-emerald-600">How it works</p>
            <h2 className="mt-2 text-center text-3xl font-bold tracking-tight sm:text-4xl">Joining takes a minute</h2>
            <ol className="mt-12 grid gap-4 md:grid-cols-3">
              {steps.map((s, i) => (
                <li key={s.title} className="relative flex gap-4 rounded-2xl border border-border/60 bg-background p-5 shadow-sm md:block md:p-6">
                  <span className="absolute right-5 top-4 text-5xl font-black text-emerald-600/10">{i + 1}</span>
                  <span className="grid h-11 w-11 shrink-0 place-items-center rounded-xl bg-emerald-100 text-emerald-700 dark:bg-emerald-900/50 dark:text-emerald-300"><s.icon className="h-5 w-5" /></span>
                  <div className="pr-8 md:pr-0">
                    <h3 className="font-semibold md:mt-5">{s.title}</h3>
                    <p className="mt-1 text-sm leading-6 text-muted-foreground md:mt-1.5">{s.body}</p>
                  </div>
                </li>
              ))}
            </ol>
          </div>
        </section>

        <section id="download" className="scroll-mt-20 border-t border-border/50 bg-gradient-to-b from-emerald-50/70 to-background py-20 dark:from-emerald-950/20">
          <div className="mx-auto max-w-6xl px-4 sm:px-6">
            <div className="text-center">
              <BlissMark className="mx-auto h-14 w-14" />
              <h2 className="mt-5 text-3xl font-bold tracking-tight sm:text-4xl">Get Bliss</h2>
              <p className="mx-auto mt-3 max-w-xl text-muted-foreground">On your phone, or right here in the browser. Same account, same chats.</p>
            </div>
            <div className="mx-auto mt-10 grid max-w-4xl gap-4 md:grid-cols-2">
              <div className="flex flex-col rounded-3xl border border-border/60 bg-background p-7 shadow-sm">
                <div className="flex items-center gap-3">
                  <span className="grid h-11 w-11 place-items-center rounded-xl bg-emerald-600 text-white"><Smartphone className="h-5 w-5" /></span>
                  <div>
                    <h3 className="font-semibold">Android app</h3>
                    <p className="text-xs text-muted-foreground">{offer ? offerLine(offer) : 'Not available on this server yet'}</p>
                  </div>
                </div>
                {offer ? (
                  <>
                    <div className="mt-6 flex items-center gap-5">
                      <div className="hidden rounded-2xl bg-white p-2.5 shadow-inner ring-1 ring-black/5 sm:block">
                        <QRCodeSVG value={downloadUrl} size={112} level="M" fgColor="#065f46" />
                      </div>
                      <p className="text-sm leading-6 text-muted-foreground"><span className="hidden sm:inline">Scan with your phone's camera, or tap below on your phone. </span>Android may ask you to allow installs from your browser the first time.</p>
                    </div>
                    <DownloadButton offer={offer} className="mt-6" />
                  </>
                ) : (
                  <p className="mt-6 text-sm leading-6 text-muted-foreground">Use Bliss in your browser for now: it works on every phone and computer.</p>
                )}
              </div>
              <div className="flex flex-col rounded-3xl border border-border/60 bg-background p-7 shadow-sm">
                <div className="flex items-center gap-3">
                  <span className="grid h-11 w-11 place-items-center rounded-xl bg-sky-600 text-white"><Globe className="h-5 w-5" /></span>
                  <div>
                    <h3 className="font-semibold">Web and iPhone</h3>
                    <p className="text-xs text-muted-foreground">Chrome, Edge, Firefox, Safari</p>
                  </div>
                </div>
                <p className="mt-6 flex-1 text-sm leading-6 text-muted-foreground">Open Bliss in your browser on any computer. On iPhone, open it in Safari and choose Add to Home Screen to use it like an app.</p>
                <div className="mt-6 grid grid-cols-2 gap-3">
                  <Link to="/register"><Button className="w-full bg-neutral-900 text-white hover:bg-neutral-800 dark:bg-white dark:text-neutral-900 dark:hover:bg-neutral-200">Create account</Button></Link>
                  <Link to="/login"><Button variant="outline" className="w-full">Sign in</Button></Link>
                </div>
              </div>
            </div>
          </div>
        </section>

        <section className="mx-auto max-w-3xl px-4 py-20 sm:px-6">
          <h2 className="text-center text-3xl font-bold tracking-tight">Questions</h2>
          <div className="mt-8 divide-y divide-border/60 rounded-2xl border border-border/60 bg-background">
            {faqs.map(f => (
              <details key={f.q} className="group px-5 py-4 [&_summary::-webkit-details-marker]:hidden">
                <summary className="flex cursor-pointer list-none items-center justify-between gap-4 font-medium">
                  {f.q}<ChevronDown className="h-4 w-4 shrink-0 text-muted-foreground transition-transform group-open:rotate-180" />
                </summary>
                <p className="mt-3 text-sm leading-6 text-muted-foreground">{f.a}</p>
              </details>
            ))}
          </div>
        </section>
      </main>

      <footer className="border-t border-border/50">
        <div className="mx-auto flex max-w-6xl flex-col items-center justify-between gap-4 px-4 py-8 text-sm text-muted-foreground sm:flex-row sm:px-6">
          <div className="flex items-center gap-2"><BlissMark className="h-6 w-6" /><span>Bliss · Private messaging on a server you trust</span></div>
          <div className="flex gap-5">
            <Link to="/privacy" className="hover:text-foreground">Privacy</Link>
            <Link to="/terms" className="hover:text-foreground">Terms</Link>
            <Link to="/login" className="hover:text-foreground">Sign in</Link>
          </div>
        </div>
      </footer>
    </div>
  );
};

export default Landing;
