import { useEffect, useRef, useState } from 'react';
import { Edit, MapPin, Phone, Mail, User, AlignLeft } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { ProfilePhoto } from './ProfilePhoto';
import { useToast } from '@/hooks/use-toast';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import { useAxios } from '@/hooks/use-axios';
import { useLocation } from 'react-router-dom';

type Profile = { avatar: string; name: string; email: string; about: string; phone: string; location: string };
export const ProfileContent = ({ startEditing = false }: { startEditing?: boolean }) => {
  const { fetch } = useAxios<Profile>();
  const preview = useLocation().pathname === '/preview';
  const [saved, setSaved] = useState<Profile | null>(null);
  const [draft, setDraft] = useState<Profile | null>(null);
  const [error, setError] = useState('');
  const [retry, setRetry] = useState(0);
  const [saving, setSaving] = useState(false);
  const { toast } = useToast();
  const [photo, setPhoto] = useState<string>();
  const [cropping, setCropping] = useState(false);
  const pending = useRef(false);
  useEffect(() => {
    if (preview) return;
    const controller = new AbortController();
    setError('');
    void fetch('/profile', { signal: controller.signal }).then(result => {
      if (controller.signal.aborted) return;
      if (result.status === 200) {
        setSaved(result.data as Profile);
        if (startEditing) setDraft(result.data as Profile);
      }
      else setError('Unable to load your profile.');
    });
    return () => controller.abort();
  }, [fetch, preview, retry, startEditing]);
  const save = async () => {
    if (!draft || cropping || pending.current) return;
    pending.current = true; setSaving(true); setError('');
    try {
      const { name, about, phone, location } = draft;
      const result = await fetch('/profile', { method: 'PUT', data: { name, about, phone, location, photo: photo?.split(",").pop() } });
      if (result.status === 200) { setSaved(result.data as Profile); setDraft(null); setPhoto(undefined); toast({title: "Profile saved"}); }
      else setError(result.status === 400 ? 'Check the field lengths and enter a name.' : 'Could not save. Your edits are retained.');
    } finally { pending.current = false; setSaving(false); }
  };
  if (preview) return <p className="text-muted-foreground">Sign in to view and edit your profile.</p>;
  if (!saved) return <div role="status" className="space-y-3"><p>{error || 'Loading profile…'}</p>{error && <Button onClick={() => setRetry(n => n + 1)}>Retry</Button>}</div>;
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
    setDraft(null);
    setPhoto(undefined);
    setError('');
  };
  return (
    <form className="mx-auto w-full max-w-xl space-y-5 pb-[max(1rem,env(safe-area-inset-bottom))]"
      onSubmit={event => { event.preventDefault(); if (!invalid) void save(); }}>
      <div className="flex flex-col items-center gap-3 pt-2 text-center">
        <ProfilePhoto key={draft ? 'edit' : 'view'} src={photo ?? saved.avatar}
          editing={!!draft} disabled={saving} onChange={setPhoto} onBusy={setCropping} />
        {!draft && (
          <>
            <h2 className="max-w-full break-words text-xl font-semibold">{saved.name}</h2>
            <Button type="button" variant="outline" onClick={() => setDraft({ ...saved })}>
              <Edit />Edit profile
            </Button>
          </>
        )}
      </div>
      <div className="divide-y rounded-2xl border bg-card px-4 shadow-sm sm:px-6">
        {fields.map(({ key, label, max, icon: Icon }) => {
          if (!draft && key === 'name') return null;
          const id = 'profile-' + key;
          const editable = draft && key !== 'email';
          const props = {
            id, value: profile[key], maxLength: max, disabled: saving,
            className: 'bg-background text-base',
            onChange: (event: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) =>
              setDraft({ ...profile, [key]: event.target.value }),
          };
          return (
            <div key={key} className="flex min-w-0 gap-3 py-4">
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
      <p className="text-sm text-muted-foreground">Chat contacts see your name and photo. Your other details are private.</p>
      {error && <p role="alert" className="text-sm text-red-600 dark:text-red-300">{error}</p>}
      {draft && (
        <div className="sticky bottom-0 flex flex-wrap gap-2 rounded-xl border bg-card p-2 shadow-sm">
          <Button type="button" variant="outline" disabled={saving || cropping} onClick={cancel}>Cancel</Button>
          <Button type="submit" disabled={saving || cropping || invalid || !draft.name.trim()}
            className="flex-1 bg-teal-700 text-white hover:bg-teal-800">{saving ? 'Saving…' : 'Save changes'}</Button>
        </div>
      )}
    </form>
  );
};
