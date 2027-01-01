import { useState, type InputHTMLAttributes, type ReactNode } from "react";
import { Eye, EyeOff } from "lucide-react";
import { InputOTP, InputOTPGroup, InputOTPSlot } from "@/components/ui/input-otp";

type Props = InputHTMLAttributes<HTMLInputElement> & { id: string; label: string; hint?: string };

export const Field = ({ label, hint, id, ...input }: Props) => (
  <div>
    <label htmlFor={id} className="g-label">{label}</label>
    <input id={id} className="g-input" aria-describedby={hint ? id + "-hint" : undefined} {...input} />
    {hint && <p id={id + "-hint"} className="g-muted mt-2 text-sm">{hint}</p>}
  </div>
);

export function PasswordField({ label, hint, id, ...input }: Props) {
  const [shown, setShown] = useState(false);
  return (
    <div>
      <label htmlFor={id} className="g-label">{label}</label>
      <div className="relative">
        <input id={id} className="g-input !pr-14" aria-describedby={hint ? id + "-hint" : undefined} {...input} type={shown ? "text" : "password"} />
        <button type="button" onClick={() => setShown(!shown)} aria-label={shown ? "Hide password" : "Show password"}
          className="g-muted absolute inset-y-1 right-1 grid w-12 place-items-center rounded-2xl">
          {shown ? <EyeOff className="h-5 w-5" aria-hidden="true" /> : <Eye className="h-5 w-5" aria-hidden="true" />}
        </button>
      </div>
      {hint && <p id={id + "-hint"} className="g-muted mt-2 text-sm">{hint}</p>}
    </div>
  );
}

export const CodeField = ({ value, onChange }: { value: string; onChange: (value: string) => void }) => (
  <InputOTP value={value} onChange={onChange} maxLength={6} aria-label="6-digit code" autoComplete="one-time-code" containerClassName="w-full">
    <InputOTPGroup className="w-full gap-2">
      {Array.from({ length: 6 }).map((_, index) => <InputOTPSlot key={index} index={index} className="g-slot" />)}
    </InputOTPGroup>
  </InputOTP>
);

export const FormError = ({ children }: { children: ReactNode }) => children ? <p role="alert" className="g-error">{children}</p> : null;
