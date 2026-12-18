import { useEffect, useState } from "react";
import { Download, WifiOff } from "lucide-react";
import { Button } from "./ui/button";

interface Prompt extends Event {
  prompt(): Promise<void>;
  userChoice: Promise<{ outcome: string }>;
}
let installEvent: Prompt | undefined;
const update = () => window.dispatchEvent(new Event("bliss-install"));
window.addEventListener("beforeinstallprompt", (event) => {
  event.preventDefault();
  installEvent = event as Prompt;
  update();
});
window.addEventListener("appinstalled", () => {
  installEvent = undefined;
  update();
});

export function InstallBliss() {
  const [prompt, setPrompt] = useState(installEvent);
  const [installed, setInstalled] = useState(false);
  useEffect(() => {
    const done = () => setInstalled(true);
    window.addEventListener("appinstalled", done);
    return () => window.removeEventListener("appinstalled", done);
  }, []);
  useEffect(() => {
    const sync = () => setPrompt(installEvent);
    window.addEventListener("bliss-install", sync);
    return () => window.removeEventListener("bliss-install", sync);
  }, []);
  if (installed || matchMedia("(display-mode: standalone)").matches)
    return null;
  return (
    <div className="mx-4 my-3 rounded-xl bg-muted p-4 flex gap-3 items-start">
      <Download className="mt-1 shrink-0 text-primary" size={19} />
      <div>
        <p className="font-semibold">Install Bliss</p>
        {prompt ? (
          <Button
            size="sm"
            className="mt-2"
            onClick={async () => {
              try {
                await prompt.prompt();
                await prompt.userChoice;
              } finally {
                installEvent = undefined;
                update();
              }
            }}
          >
            Install app
          </Button>
        ) : (
          <p className="text-sm text-muted-foreground">
            {!window.isSecureContext
              ? "Open on trusted HTTPS to install."
              : /iPhone|iPad|iPod/.test(navigator.userAgent)
                ? "In Safari, choose Share → Add to Home Screen."
                : "Choose Install app or Add to Home Screen in your browser menu if available."}
          </p>
        )}
      </div>
    </div>
  );
}

export function ConnectionNotice() {
  const [offline, setOffline] = useState(!navigator.onLine);
  useEffect(() => {
    const sync = () => setOffline(!navigator.onLine);
    window.addEventListener("online", sync);
    window.addEventListener("offline", sync);
    return () => {
      window.removeEventListener("online", sync);
      window.removeEventListener("offline", sync);
    };
  }, []);
  return offline ? (
    <div
      role="status"
      className="fixed top-1 left-1/2 -translate-x-1/2 z-[80] bg-amber-100 text-amber-950 rounded-full px-4 py-2 flex items-center gap-2 text-xs shadow-md whitespace-nowrap pointer-events-none"
    >
      <WifiOff size={14} />
      Offline · Reconnect to send
    </div>
  ) : null;
}
