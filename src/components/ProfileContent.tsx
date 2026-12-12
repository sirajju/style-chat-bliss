import { useEffect, useRef, useState } from 'react';
import { Edit, MapPin, Phone, Mail } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Avatar, AvatarFallback } from '@/components/ui/avatar';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import { useAxios } from '@/hooks/use-axios';
import { useLocation } from 'react-router-dom';

type Profile = { name: string; email: string; about: string; phone: string; location: string };
export const ProfileContent = () => {
  const { fetch } = useAxios<Profile>();
  const preview = useLocation().pathname === '/preview';
  const [saved, setSaved] = useState<Profile | null>(null);
  const [draft, setDraft] = useState<Profile | null>(null);
  const [error, setError] = useState('');
  const [retry, setRetry] = useState(0);
  const [saving, setSaving] = useState(false);
  const pending = useRef(false);
  useEffect(() => {
    if (preview) return;
    const controller = new AbortController();
    setError('');
    void fetch('/profile', { signal: controller.signal }).then(result => {
      if (controller.signal.aborted) return;
      if (result.status === 200) setSaved(result.data as Profile);
      else setError('Unable to load your profile.');
    });
    return () => controller.abort();
  }, [fetch, preview, retry]);
  const save = async () => {
    if (!draft || pending.current) return;
    pending.current = true; setSaving(true); setError('');
    try {
      const { name, about, phone, location } = draft;
      const result = await fetch('/profile', { method: 'PUT', data: { name, about, phone, location } });
      if (result.status === 200) { setSaved(result.data as Profile); setDraft(null); }
      else setError(result.status === 400 ? 'Check the field lengths and enter a name.' : 'Could not save. Your edits are retained.');
    } finally { pending.current = false; setSaving(false); }
  };
  if (preview) return <p className="text-muted-foreground">Sign in to view and edit your profile.</p>;
  if (!saved) return <div role="status" className="space-y-3"><p>{error || 'Loading profile…'}</p>{error && <Button onClick={() => setRetry(n => n + 1)}>Retry</Button>}</div>;
  const profile = draft || saved;
  const fields = [{key:'name', label:'Name', max:120}, {key:'about', label:'About', max:500}, {key:'phone', label:'Phone', max:64, icon:Phone}, {key:'email', label:'Email', max:254, icon:Mail}, {key:'location', label:'Location', max:200, icon:MapPin}] as const;
  return <div className="space-y-6">
    <div className="flex flex-col items-center space-y-4">
      <Avatar className="w-32 h-32 shadow-lg"><AvatarFallback>{profile.name.split(' ').map(n => n[0]).join('').slice(0,2)}</AvatarFallback></Avatar>
      <Button variant="ghost" size="sm" disabled={saving} className="text-emerald-600 dark:text-emerald-400" onClick={() => {setError('');setDraft(draft ? null : {...saved});}}><Edit size={16} className="mr-2"/>{draft ? 'Cancel' : 'Edit Profile'}</Button>
    </div>
    <form className="space-y-4" onSubmit={e => {e.preventDefault();void save();}}>
      {fields.map(field => {
        const id = 'profile-' + field.key;
        const props = {id, value:profile[field.key], maxLength:field.max, disabled:saving, onChange:(e:React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) => setDraft(old => old ? {...old,[field.key]:e.target.value} : old)};
        return <div key={field.key}>
          <label htmlFor={draft && field.key !== 'email' ? id : undefined} className="block text-sm font-medium mb-2">{field.label}</label>
          {draft && field.key !== 'email' ? field.key === 'about' ? <Textarea {...props} rows={2}/> : <Input {...props} required={field.key === 'name'}/> : <p className="break-words text-foreground">{profile[field.key] || 'Not set'}</p>}
        </div>;
      })}
      {error && <p role="alert" className="text-sm text-destructive">{error}</p>}
      {draft && <div className="flex gap-3"><Button type="submit" disabled={saving} className="flex-1 bg-emerald-500 hover:bg-emerald-600">{saving ? 'Saving…' : 'Save Changes'}</Button><Button type="button" variant="outline" disabled={saving} onClick={() => {setDraft(null);setError('');}}>Cancel</Button></div>}
    </form>
    <p className="text-sm text-muted-foreground">Email is your sign-in identity. Profile photos and security settings are not yet supported.</p>
  </div>;
};
