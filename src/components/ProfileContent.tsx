import { useEffect, useRef, useState } from 'react';
import { Edit, MapPin, Phone, Mail, User, AlignLeft } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { ProfilePhoto } from './ProfilePhoto';
import { useToast } from '@/hooks/use-toast';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import { useAxios } from '@/hooks/use-axios';
import { useLocation } from 'react-router-dom';
import { useOwnProfile } from '@/hooks/use-own-profile';
import { parseOwnProfile, type OwnProfile as Profile } from '@/lib/own-profile';
import { ProfileLoadFeedback } from './ProfileLoadFeedback';
import { useAndroidBack } from '@/hooks/use-android-back';

export const ProfileContent = ({ startEditing = false }: { startEditing?: boolean }) => {
  const { fetch } = useAxios<unknown>();
  const preview = useLocation().pathname === '/preview';
  const { state, profile: saved, signedIn, retry, readyFocus, acceptSaved } = useOwnProfile<HTMLFormElement>(preview);
  const [editing, setEditing] = useState(startEditing);
  const [changes, setDraft] = useState<Profile | null>(null);
  const draft = editing ? changes ?? saved : null;
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);
  const { toast } = useToast();
  const [photo, setPhoto] = useState<string>();
  const [cropping, setCropping] = useState(false);
  const pending = useRef<AbortController | null>(null);
  useEffect(() => () => pending.current?.abort(), []);

  const save = async () => {
    if (!draft || cropping || pending.current) return;
    const controller = new AbortController();
    pending.current = controller;
    setSaving(true); setError('');
    try {
      const { name, about, phone, location } = draft;
      const result = await fetch('/profile', { method: 'PUT', signal: controller.signal, data: { name, about, phone, location, photo: photo?.split(",").pop() } });
      if (controller.signal.aborted) return;
      const confirmed = result.status === 200 ? parseOwnProfile(result.data) : null;
      if (confirmed) {
        acceptSaved(confirmed); setEditing(false); setDraft(null); setPhoto(undefined); toast({title: "Profile saved"});
      } else {
        setError(result.status === 400 ? 'Check the field lengths and enter a valid name or photo.' :
          'Could not confirm the save. Your edits are retained. Check your profile before trying again.');
      }
    } catch {
      if (!controller.signal.aborted) setError('Could not confirm the save. Your edits are retained.');
    } finally {
      if (pending.current === controller) {
        pending.current = null;
        if (!controller.signal.aborted) setSaving(false);
      }
    }
  };
  useAndroidBack(50, () => {
    if (!editing) return false;
    if (saving || cropping || pending.current) return true;
    if (changes || photo) {
      toast({ title: "Save or cancel your profile changes first" });
      return true;
    }
    setEditing(false);
    setError('');
    return true;
  });
  if (!signedIn) return <p className="text-muted-foreground">Sign in to view and edit your profile.</p>;
  if (!saved) return <ProfileLoadFeedback state={state} onRetry={retry} editing={editing} />;
  const profile = draft || saved;
  const fields = [
    { key: 'name', label: 'Display name', max: 120, icon: User },
    { key: 'about', label: 'About', max: 500, icon: AlignLeft },
    { key: 'phone', label: 'Phone', max: 64, icon: Phone },
    { key: 'location', label: 'Location', max: 200, icon: MapPin },
    { key: 'email', label: 'Sign-in email', max: 254, icon: Mail },
  ] as const;
  const invalid = fields.some(field => new TextEncoder().encode(profile[field.key]).length > field.max);
  const cancel = () => {
    setEditing(false);
    setDraft(null);
    setPhoto(undefined);
    setError('');
  };
  return (
    <form ref={readyFocus} tabIndex={-1} aria-label="Your profile" className="bliss-profile-form mx-auto w-full max-w-3xl space-y-4 pb-[max(1rem,env(safe-area-inset-bottom))]" data-editing={!!draft}
      onSubmit={event => { event.preventDefault(); if (!invalid) void save(); }}>
      <div className={`bliss-profile-identity flex flex-wrap items-center gap-5 border-b border-border pb-4 ${draft ? "justify-center" : ""}`}>
        <div className={draft ? "w-full max-w-sm" : "shrink-0"}><ProfilePhoto key={draft ? 'edit' : 'view'} src={photo ?? saved.avatar}
          editing={!!draft} disabled={saving} onChange={setPhoto} onBusy={setCropping} /></div>
        {!draft && (
          <div className="min-w-[10rem] flex-1 space-y-3">
            <h2 className="break-words text-2xl font-semibold tracking-tight">{saved.name}</h2>
            <Button type="button" variant="outline" className="rounded-lg" onClick={() => { setEditing(true); setError(''); }}>
              <Edit />Edit profile
            </Button>
          </div>
        )}
      </div>
      <div className="bliss-profile-fields divide-y divide-border">
        {fields.map(({ key, label, max, icon: Icon }) => {
          if (!draft && key === 'name') return null;
          const id = 'profile-' + key;
          const editable = draft && key !== 'email';
          const props = {
            id, value: profile[key], maxLength: max, disabled: saving,
            className: 'bg-background text-base border-[var(--bliss-control-border)]',
            onChange: (event: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) =>
              setDraft({ ...profile, [key]: event.target.value }),
          };
          return (
            <div key={key} className="flex min-w-0 gap-4 py-3">
              <Icon size={18} className="mt-0.5 shrink-0 text-teal-700 dark:text-teal-300" />
              <div className="min-w-0 flex-1 space-y-1.5">
                <label htmlFor={editable ? id : undefined} className="block text-sm font-medium text-muted-foreground">{label}</label>
                {editable ? key === 'about' ? <Textarea {...props} rows={3} /> :
                  <Input {...props} required={key === 'name'} type={key === 'phone' ? 'tel' : 'text'} /> :
                  <p className="whitespace-pre-wrap [overflow-wrap:anywhere]">{profile[key] || 'Not set'}</p>}
                {editable && new TextEncoder().encode(profile[key]).length > max &&
                  <p className="text-sm text-red-600 dark:text-red-300">Shorten this field to {max} bytes.</p>}
              </div>
            </div>
          );
        })}
      </div>
      <p className="bliss-profile-footer text-sm text-muted-foreground">Chat contacts see your name and photo. Your other details are private.</p>
      {error && <p role="alert" className="bliss-profile-footer text-sm text-red-600 dark:text-red-300">{error}</p>}
      {draft && (
        <div className="bliss-profile-footer sticky bottom-0 flex flex-wrap justify-end gap-3 border-t border-border bg-background py-3">
          <Button type="button" variant="outline" disabled={saving || cropping} onClick={cancel}>Cancel</Button>
          <Button type="submit" disabled={saving || cropping || invalid || !draft.name.trim()}
            className="min-w-[9rem] bg-teal-700 text-white hover:bg-teal-800">{saving ? 'Saving…' : 'Save changes'}</Button>
        </div>
      )}
    </form>
  );
};
