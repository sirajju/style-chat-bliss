import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { ArrowRight, Check, Smartphone, CheckCheck, EyeOff, FileArchive, Image, Lock, MapPin, Server, ShieldCheck, Smile, Timer } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { ThemeToggle } from '@/components/ThemeToggle';
import { BlissLogo, BlissMark } from '@/components/BlissLogo';
import { API_BASE } from '@/lib/api-base';
import { androidOffer, type AndroidOffer } from '@/lib/platform-gate';

const features = [
  { icon: Lock, title: 'End-to-end encryption', body: 'Turn it on for any chat. Messages, photos and files are locked on your device, so even the server can\'t read them.' },
  { icon: Server, title: 'Your own server', body: 'Bliss runs on a machine you or someone you trust controls. No ads, no tracking, no data sold.' },
  { icon: Timer, title: 'Disappearing messages', body: 'Set a chat to clear new messages after 24 hours, 7 days or 90 days.' },
  { icon: EyeOff, title: 'View once', body: 'Send a photo or video that can be opened one time, and never saved.' },
  { icon: Image, title: 'Photos, voice and files', body: 'Albums, voice notes, documents, stickers and reactions, all inline.' },
  { icon: MapPin, title: 'Locations and contacts', body: 'Share where you are or a contact card, without a map company watching.' },
  { icon: ShieldCheck, title: 'Privacy controls', body: 'Choose who sees your photo and details, block people, and verify safety numbers.' },
  { icon: FileArchive, title: 'Export and backup', body: 'Download any chat, or all of them, with your media, whenever you like.' },
];

function ChatPreview() {
  return (
    <div className="relative mx-auto w-full max-w-sm" aria-hidden="true">
      <div className="absolute -inset-6 rounded-[2.5rem] bg-gradient-to-br from-emerald-400/30 to-teal-500/20 blur-2xl" />
      <div className="relative overflow-hidden rounded-[2rem] border border-white/60 bg-white shadow-2xl dark:border-border dark:bg-card">
        <div className="flex items-center gap-3 bg-gradient-to-r from-emerald-600 to-teal-600 px-4 py-3 text-white">
          <span className="grid h-9 w-9 place-items-center rounded-full bg-white/20 text-sm font-semibold">MA</span>
          <div className="min-w-0 flex-1">
            <p className="text-sm font-semibold">Maya</p>
            <p className="text-xs text-white/80">online</p>
          </div>
          <Lock className="h-4 w-4 text-white/80" />
        </div>
        <div className="space-y-2.5 bg-[#efeae2] px-3 py-4 text-sm dark:bg-background">
          <p className="mx-auto w-fit rounded-lg bg-amber-50 px-2.5 py-1 text-center text-[11px] text-amber-900 dark:bg-amber-950/50 dark:text-amber-200">
            <Lock className="mr-1 inline h-3 w-3 -translate-y-px" />Messages are end-to-end encrypted
          </p>
          <div className="max-w-[78%] rounded-2xl rounded-tl-sm bg-white px-3 py-2 shadow-sm dark:bg-muted">
            Dinner at ours on Friday? 🍝
            <span className="ml-2 align-bottom text-[10px] text-muted-foreground">7:41</span>
          </div>
          <div className="ml-auto w-fit max-w-[78%] rounded-2xl rounded-tr-sm bg-emerald-100 px-3 py-2 shadow-sm dark:bg-emerald-900/60">
            Yes please! I'll bring dessert
            <span className="ml-2 inline-flex items-center gap-0.5 align-bottom text-[10px] text-emerald-800/70 dark:text-emerald-200/70">7:42<CheckCheck className="h-3 w-3 text-sky-500" /></span>
          </div>
          <div className="max-w-[78%] rounded-2xl rounded-tl-sm bg-white p-1.5 shadow-sm dark:bg-muted">
            <div className="flex h-20 items-center justify-center rounded-xl bg-gradient-to-br from-emerald-200 via-teal-100 to-sky-200 text-emerald-700 dark:from-emerald-900 dark:via-teal-900 dark:to-sky-900 dark:text-emerald-200">
              <MapPin className="mr-1 h-4 w-4" /><span className="text-xs font-medium">Shared a location</span>
            </div>
          </div>
          <div className="ml-auto flex w-fit items-center gap-1.5 rounded-full bg-white px-2.5 py-1 text-xs shadow-sm dark:bg-muted">
            <Smile className="h-3.5 w-3.5 text-amber-500" />❤️ 2
          </div>
        </div>
      </div>
    </div>
  );
}

/** The Android app, when the owner has put one on this server. Nothing is shown otherwise. */
function AndroidDownload() {
  const [offer, setOffer] = useState<AndroidOffer | null>(null);
  useEffect(() => {
    let active = true;
    fetch(`${API_BASE}/platform`, { cache: 'no-store' })
      .then(r => (r.ok ? r.json() : null))
      .then(body => { if (active) setOffer(androidOffer(body)); })
      .catch(() => { /* offline or an older server: no button */ });
    return () => { active = false; };
  }, []);
  if (!offer) return null;
  return (
    <div className="mt-4 flex flex-col items-center gap-1.5 lg:items-start">
      <a href={offer.path} download="Bliss.apk">
        <Button size="lg" variant="outline" className="w-full gap-2 border-emerald-600/40 sm:w-auto">
          <Smartphone className="h-4 w-4" />Download for Android
        </Button>
      </a>
      <p className="text-xs text-muted-foreground">
        {[offer.version && `Version ${offer.version}`, offer.megabytes && `${offer.megabytes} MB`, 'Android 8 or newer'].filter(Boolean).join(' · ')}
      </p>
    </div>
  );
}

const Landing = () => (
  <div className="min-h-screen bg-gradient-to-b from-emerald-50 via-white to-teal-50 text-foreground dark:from-background dark:via-background dark:to-card">
    <header className="sticky top-0 z-40 border-b border-emerald-100/70 bg-white/80 backdrop-blur-md dark:border-border dark:bg-background/80">
      <nav className="mx-auto flex max-w-6xl items-center justify-between gap-3 px-4 py-3 sm:px-6">
        <Link to="/" className="rounded-lg focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-500"><BlissLogo markClassName="h-9 w-9" /></Link>
        <div className="flex items-center gap-1.5 sm:gap-2">
          <a href="#features" className="hidden rounded-md px-3 py-2 text-sm font-medium text-muted-foreground hover:text-foreground sm:block">Features</a>
          <a href="#privacy" className="hidden rounded-md px-3 py-2 text-sm font-medium text-muted-foreground hover:text-foreground sm:block">Privacy</a>
          <ThemeToggle />
          <Link to="/login"><Button variant="ghost" size="sm">Sign in</Button></Link>
          <Link to="/register" className="hidden sm:block"><Button size="sm" className="bg-emerald-600 text-white hover:bg-emerald-700">Create account</Button></Link>
        </div>
      </nav>
    </header>

    <main>
      <section className="mx-auto grid max-w-6xl items-center gap-12 px-4 py-14 sm:px-6 lg:grid-cols-2 lg:py-24">
        <div className="text-center lg:text-left">
          <p className="mb-4 inline-flex items-center gap-1.5 rounded-full bg-emerald-100 px-3 py-1 text-xs font-medium text-emerald-800 dark:bg-emerald-900/50 dark:text-emerald-200">
            <Lock className="h-3.5 w-3.5" />Private by design
          </p>
          <h1 className="text-4xl font-bold leading-tight tracking-tight sm:text-5xl">
            Chat with the people you love,{' '}
            <span className="bg-gradient-to-r from-emerald-600 to-teal-600 bg-clip-text text-transparent">on your own terms.</span>
          </h1>
          <p className="mx-auto mt-5 max-w-xl text-base leading-7 text-muted-foreground sm:text-lg lg:mx-0">
            Bliss is a calm, familiar messenger that runs on your own server. Messages, photos, voice notes and calls, with end-to-end encryption whenever you want it.
          </p>
          <div className="mt-8 flex flex-col justify-center gap-3 sm:flex-row lg:justify-start">
            <Link to="/register"><Button size="lg" className="w-full gap-2 bg-emerald-600 text-white shadow-lg shadow-emerald-600/20 hover:bg-emerald-700 sm:w-auto">Create your account<ArrowRight className="h-4 w-4" /></Button></Link>
            <Link to="/login"><Button size="lg" variant="outline" className="w-full sm:w-auto">I already have one</Button></Link>
          </div>
          <AndroidDownload />
          <ul className="mt-8 flex flex-wrap justify-center gap-x-5 gap-y-2 text-sm text-muted-foreground lg:justify-start">
            {['No ads', 'No tracking', 'Free and self-hosted'].map(t => (
              <li key={t} className="inline-flex items-center gap-1.5"><Check className="h-4 w-4 text-emerald-600" />{t}</li>
            ))}
          </ul>
        </div>
        <ChatPreview />
      </section>

      <section id="features" className="scroll-mt-20 border-y border-emerald-100/70 bg-white/60 py-16 dark:border-border dark:bg-card/40">
        <div className="mx-auto max-w-6xl px-4 sm:px-6">
          <h2 className="text-center text-3xl font-bold tracking-tight">Everything you expect from a messenger</h2>
          <p className="mx-auto mt-3 max-w-2xl text-center text-muted-foreground">The features you use every day, without handing your conversations to anyone else.</p>
          <div className="mt-10 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            {features.map(f => (
              <div key={f.title} className="rounded-2xl border border-border/70 bg-background p-5 shadow-sm">
                <span className="grid h-10 w-10 place-items-center rounded-xl bg-emerald-100 text-emerald-700 dark:bg-emerald-900/50 dark:text-emerald-300"><f.icon className="h-5 w-5" /></span>
                <h3 className="mt-4 font-semibold">{f.title}</h3>
                <p className="mt-1.5 text-sm leading-6 text-muted-foreground">{f.body}</p>
              </div>
            ))}
          </div>
        </div>
      </section>

      <section id="privacy" className="mx-auto max-w-6xl scroll-mt-20 px-4 py-16 sm:px-6">
        <div className="grid gap-8 rounded-3xl bg-gradient-to-br from-emerald-600 to-teal-700 p-8 text-white shadow-xl sm:p-12 lg:grid-cols-[1.2fr_1fr] lg:items-center">
          <div>
            <h2 className="text-3xl font-bold tracking-tight">How your privacy works</h2>
            <p className="mt-3 leading-7 text-white/85">Turn on encryption in a chat and Bliss creates keys on your device. Only your browsers and the people in the chat can unlock it. Save a recovery key so a new device can read older messages too.</p>
          </div>
          <ol className="space-y-3 text-sm">
            {['Your device locks each message before it leaves.', 'The server stores only the locked version.', 'Your contacts\' devices unlock it on arrival.'].map((t, i) => (
              <li key={t} className="flex items-start gap-3 rounded-xl bg-white/10 p-3"><span className="grid h-6 w-6 shrink-0 place-items-center rounded-full bg-white text-xs font-bold text-teal-700">{i + 1}</span>{t}</li>
            ))}
          </ol>
        </div>
      </section>

      <section className="mx-auto max-w-3xl px-4 pb-20 text-center sm:px-6">
        <BlissMark className="mx-auto h-14 w-14" />
        <h2 className="mt-5 text-3xl font-bold tracking-tight">Ready when you are</h2>
        <p className="mt-3 text-muted-foreground">Create an account, find a friend by their email, and say hello.</p>
        <Link to="/register"><Button size="lg" className="mt-7 gap-2 bg-emerald-600 text-white hover:bg-emerald-700">Get started<ArrowRight className="h-4 w-4" /></Button></Link>
      </section>
    </main>

    <footer className="border-t border-border/70 py-8">
      <div className="mx-auto flex max-w-6xl flex-col items-center justify-between gap-4 px-4 text-sm text-muted-foreground sm:flex-row sm:px-6">
        <span className="inline-flex items-center gap-2"><BlissMark className="h-6 w-6" />Bliss</span>
        <nav className="flex gap-5">
          <Link to="/privacy" className="hover:text-foreground">Privacy</Link>
          <Link to="/terms" className="hover:text-foreground">Terms</Link>
          <Link to="/login" className="hover:text-foreground">Sign in</Link>
        </nav>
      </div>
    </footer>
  </div>
);

export default Landing;
