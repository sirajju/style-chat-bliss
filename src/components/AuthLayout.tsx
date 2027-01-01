import React from 'react';
import { Link } from 'react-router-dom';
import { useIsMobile } from '@/hooks/use-mobile';
import { usesAppEntry } from '@/lib/platform';
import { Brand, Friend, GuestPage, Scene, type Mood } from './guest/Guest';
import { useGuestLook } from './guest/looks';

interface AuthLayoutProps {
  children: React.ReactNode;
  title: string;
  subtitle?: string;
  /** How the character on the card's edge looks: it shuts its eyes while a password is typed. */
  mood?: Mood;
  /** More room for reading. */
  wide?: boolean;
}

export const AuthLayout = ({ children, title, subtitle, mood = 'Plain', wide = false }: AuthLayoutProps) => {
  const appEntry = usesAppEntry(useIsMobile());
  const look = useGuestLook();
  const brandClass = 'absolute left-5 top-5 z-10 rounded-2xl sm:left-1/2 sm:top-10 sm:-translate-x-1/2';
  return (
    <GuestPage className="g-auth">
      {appEntry ? <div className={brandClass}><Brand /></div> : <Link to="/" aria-label="Bliss home" className={brandClass}><Brand /></Link>}
      <div className="g-auth-sky"><Scene look={look} wide /></div>
      <main className={'g-sheet' + (wide ? ' wide' : '')}>
        <div className="g-sitter"><Friend look={look} mood={mood} /></div>
        <div className="mb-7 text-center">
          <h1 className="text-[1.75rem] font-bold leading-tight">{title}</h1>
          {subtitle && <p className="g-muted mt-2">{subtitle}</p>}
        </div>
        {children}
      </main>
    </GuestPage>
  );
};
