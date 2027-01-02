import { Friend } from "@/components/guest/Guest";
import { lookVars, useGuestLook } from "@/components/guest/looks";

/** The character from the app's styles, waving from the empty pane. */
export default function WelcomeFriend() {
  const look = useGuestLook();
  return <div className="guest !bg-transparent" style={lookVars(look)}><Friend look={look} mood="Happy" wave className="mx-auto h-28 w-auto" /></div>;
}
