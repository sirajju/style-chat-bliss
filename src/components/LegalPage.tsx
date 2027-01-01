import { useNavigate } from 'react-router-dom';
import { AuthLayout } from './AuthLayout';

export type LegalSection = { title: string; body: string };

/** Privacy policy / terms: readable in light and dark, with a working Back. */
export function LegalPage({ title, intro, sections }: { title: string; intro: string; sections: LegalSection[] }) {
  const navigate = useNavigate();
  return (
    <AuthLayout title={title} subtitle={intro} wide>
      <div className="space-y-6 leading-7">
        {sections.map(s => (
          <section key={s.title}>
            <h2 className="mb-1 text-lg font-bold">{s.title}</h2>
            <p className="g-muted">{s.body}</p>
          </section>
        ))}
      </div>
      <button type="button" onClick={() => (window.history.length > 1 ? navigate(-1) : navigate('/'))} className="g-btn plain mt-8 w-full">Back</button>
    </AuthLayout>
  );
}
