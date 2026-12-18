import { createRoot } from 'react-dom/client'
import { ConnectionNotice } from "./components/InstallBliss"
import App from './App.tsx'
import './index.css'

createRoot(document.getElementById("root")!).render(<><ConnectionNotice/><App /></>);
if (import.meta.env.PROD && "serviceWorker" in navigator && window.isSecureContext) {
  void navigator.serviceWorker.register("/bliss-push.js",{updateViaCache:"none"}).catch(()=>console.warn("Bliss offline access unavailable"));
}
