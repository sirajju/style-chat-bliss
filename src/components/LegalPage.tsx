import { useNavigate } from 'react-router-dom';
import { ArrowLeft } from 'lucide-react';
import { AuthLayout } from './AuthLayout';

export type LegalSection = { title: string; body: string };

/** Privacy policy / terms: readable in light and dark, with a working Back. */
export function LegalPage({ title, intro, sections }: { title: string; intro: string; sections: LegalSection[] }) {
  const navigate = useNavigate();
  return (
    <AuthLayout title={title} subtitle={intro}>
      <div className="max-h-[55vh] space-y-5 overflow-y-auto pr-1 text-sm leading-6 text-gray-700 dark:text-muted-foreground">
        {sections.map(s => (
          <section key={s.title}>
            <h2 className="mb-1 font-semibold text-gray-900 dark:text-foreground">{s.title}</h2>
            <p>{s.body}</p>
          </section>
        ))}
      </div>
      <div className="mt-6 border-t border-gray-200 pt-4 text-center dark:border-border">
        <button
          type="button"
          onClick={() => (window.history.length > 1 ? navigate(-1) : navigate('/'))}
          className="inline-flex items-center gap-2 rounded-md font-medium text-emerald-700 hover:text-emerald-800 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-emerald-500 dark:text-emerald-400 dark:hover:text-emerald-300"
        >
          <ArrowLeft size={16} aria-hidden="true" />Back
        </button>
      </div>
    </AuthLayout>
  );
}
