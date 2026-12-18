import { LegalPage } from '@/components/LegalPage';

const sections = [
  {
    title: 'Who runs this',
    body: 'Bliss is self-hosted. Your account and chats live on the server run by whoever set up this copy of Bliss, not on a company\'s cloud. That person is responsible for the server and its backups.',
  },
  {
    title: 'What the server stores',
    body: 'Your name, email, password hash, optional profile details (photo, about, phone, location), the chats you are in, and your messages and media. For chats with end-to-end encryption turned on, the server stores only encrypted data it cannot read.',
  },
  {
    title: 'End-to-end encryption',
    body: 'Encryption is turned on per chat, from the chat menu. In an encrypted chat, messages, photos, files, locations and contact cards are encrypted on your device and can only be read on your linked browsers and those of the people you chat with. Chats without it are protected in transit but readable by the server.',
  },
  {
    title: 'Who can see your details',
    body: 'People you chat with see your name and photo. Your about, phone and location follow your privacy settings. Blocked people see none of it.',
  },
  {
    title: 'Deleting things',
    body: 'Deleted messages are removed for everyone or just for you, as you choose. Disappearing messages are removed automatically after the time you set. View once media can be opened one time.',
  },
  {
    title: 'No tracking',
    body: 'Bliss has no ads and no analytics, and doesn\'t sell or share your data. In chats without encryption the server may fetch a preview of links you send. Map links only open an outside site when you tap them.',
  },
  {
    title: 'Your choices',
    body: 'You can edit your profile, export your chats from Settings, and ask the person who runs this server to delete your account.',
  },
];

const Privacy = () => <LegalPage title="Privacy" intro="What Bliss stores, and who can read it." sections={sections} />;

export default Privacy;
