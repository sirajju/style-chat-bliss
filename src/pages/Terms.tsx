import { LegalPage } from '@/components/LegalPage';

const sections = [
  {
    title: '1. Using Bliss',
    body: 'By creating an account you agree to use this Bliss server responsibly and to follow any extra rules set by the person who runs it.',
  },
  {
    title: '2. Your account',
    body: 'Keep your password and recovery codes safe. You are responsible for what is sent from your account.',
  },
  {
    title: '3. Privacy and data',
    body: 'How your information is stored and protected is described on the Privacy page.',
  },
  {
    title: '4. Conduct',
    body: 'Don\'t use Bliss to harass people, send spam, or share illegal content. Accounts that break these rules can be suspended by the server\'s operator.',
  },
  {
    title: '5. Availability',
    body: 'Bliss runs on a server that may be restarted or updated from time to time. Export your chats if you need a copy of them.',
  },
  {
    title: '6. Changes',
    body: 'These terms may be updated. Continuing to use Bliss after a change means you accept the new terms.',
  },
];

const Terms = () => <LegalPage title="Terms" intro="The short version: be kind, keep your account safe." sections={sections} />;

export default Terms;
