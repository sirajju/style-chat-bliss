import { useEffect, useRef, useState } from 'react';
import { Camera, Trash2, UserRound } from 'lucide-react';
import { Avatar, AvatarImage, AvatarFallback } from '@/components/ui/avatar';
import { Button } from '@/components/ui/button';

type Props = {
  src: string;
  /** Whose photo: their initials stand in when there is none. */
  name?: string;
  editing: boolean;
  disabled: boolean;
  onChange: (photo: string) => void;
  onBusy: (busy: boolean) => void;
};

const center = { zoom: 1, horizontal: 50, vertical: 50 };

export function ProfilePhoto({ src, name, editing, disabled, onChange, onBusy }: Props) {
  const input = useRef<HTMLInputElement>(null);
  const canvas = useRef<HTMLCanvasElement>(null);
  const [image, setImage] = useState<HTMLImageElement>();
  const [crop, setCrop] = useState(center);
  const [error, setError] = useState('');
  const [reading, setReading] = useState(false);

  useEffect(() => {
    const context = canvas.current?.getContext('2d');
    if (!image || !context) return;
    const size = Math.min(image.width, image.height) / crop.zoom;
    const left = (image.width - size) * crop.horizontal / 100;
    const top = (image.height - size) * crop.vertical / 100;
    context.fillStyle = '#ffffff';
    context.fillRect(0, 0, 256, 256);
    context.drawImage(image, left, top, size, size, 0, 0, 256, 256);
  }, [image, crop]);

  const select = async (file: File) => {
    setError('');
    if (!['image/png', 'image/jpeg', 'image/webp'].includes(file.type) || file.size > 5 * 1024 * 1024) {
      setError('Choose a JPG, PNG or WebP image up to 5 MiB.');
      return;
    }
    onBusy(true);
    setReading(true);
    const url = URL.createObjectURL(file);
    try {
      const picture = new Image();
      picture.src = url;
      await picture.decode();
      if (!picture.width || picture.width * picture.height > 40000000) throw new Error();
      setCrop(center);
      setImage(picture);
    } catch {
      setError('Could not open this photo. Try a smaller image.');
      onBusy(false);
    } finally {
      URL.revokeObjectURL(url);
      setReading(false);
    }
  };

  const closeCrop = () => {
    setImage(undefined);
    setError('');
    onBusy(false);
  };

  const apply = () => {
    if (!canvas.current) return;
    // Leave space for text fields in the existing 64 KiB profile request.
    for (const quality of [0.9, 0.8, 0.65, 0.5]) {
      const data = canvas.current.toDataURL('image/jpeg', quality);
      if (data.startsWith('data:image/jpeg;base64,') && data.length < 56000) {
        onChange(data);
        closeCrop();
        return;
      }
    }
    setError('Choose a different photo or zoom in.');
  };

  return (
    <div className="flex w-full flex-col items-center gap-3">
      {image ? (
        <>
          <canvas ref={canvas} width={256} height={256} aria-label="Photo crop preview"
            className="h-40 w-40 rounded-full ring-4 ring-card" />
          <div className="grid w-full max-w-xs gap-2">
            {(['zoom', 'horizontal', 'vertical'] as const).map(axis => (
              <label key={axis} className="flex items-center gap-3 text-sm capitalize">
                <span className="w-20">{axis}</span>
                <input type="range" className="min-w-0 flex-1 accent-teal-600"
                  min={axis === 'zoom' ? 1 : 0} max={axis === 'zoom' ? 4 : 100}
                  step={axis === 'zoom' ? 0.05 : 1} value={crop[axis]}
                  onChange={event => setCrop({ ...crop, [axis]: event.target.valueAsNumber })} />
              </label>
            ))}
          </div>
          <div className="flex flex-wrap justify-center gap-2">
            <Button type="button" variant="outline" onClick={closeCrop}>Cancel crop</Button>
            <Button type="button" onClick={apply}>Use photo</Button>
          </div>
        </>
      ) : (
        <>
          <Avatar className="h-28 w-28 ring-4 ring-card shadow-md sm:h-32 sm:w-32">
            <AvatarImage src={src} alt="Your profile photo" />
            <AvatarFallback name={name} className="text-4xl">{name ? name.trim().split(/\s+/).slice(0, 2).map(word => Array.from(word)[0]).join("") : <UserRound className="h-10 w-10" aria-hidden="true" />}</AvatarFallback>
          </Avatar>
          {editing && (
            <>
              <input hidden ref={input} type="file" accept="image/png,image/jpeg,image/webp"
                onChange={event => {
                  const file = event.target.files?.[0];
                  event.target.value = '';
                  if (file) void select(file);
                }} />
              <div className="flex flex-wrap justify-center gap-2">
                <Button type="button" variant="outline" disabled={disabled || reading} onClick={() => input.current?.click()}>
                  <Camera />{reading ? 'Opening…' : src ? 'Change photo' : 'Add photo'}
                </Button>
                {src && <Button type="button" variant="ghost" disabled={disabled || reading}
                  onClick={() => { setError(''); onChange(''); }}>
                  <Trash2 />Remove
                </Button>}
              </div>
              <p className="text-center text-xs text-muted-foreground">JPG, PNG or WebP · Up to 5 MiB</p>
            </>
          )}
        </>
      )}
      {error && <p role="alert" className="text-center text-sm text-red-600 dark:text-red-300">{error}</p>}
    </div>
  );
}
