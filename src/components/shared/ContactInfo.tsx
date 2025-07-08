
import React from 'react';

interface ContactInfoProps {
  email: string;
  phone?: string;
  address?: string;
  className?: string;
  children?: React.ReactNode;
}

const ContactInfo: React.FC<ContactInfoProps> = ({
  email,
  phone,
  address,
  className = "text-muted-foreground text-sm",
  children
}) => {
  return (
    <div className={className}>
      <p className="mb-2">Need help? Contact us at</p>
      {children ? (
        children
      ) : (
        <div className="space-x-4">
          <a href={`mailto:${email}`} className="text-blue-600 hover:text-blue-700 dark:text-blue-400 dark:hover:text-blue-300 font-medium">
            {email}
          </a>
          {phone && (
            <>
              <span>•</span>
              <a href={`tel:${phone}`} className="text-blue-600 hover:text-blue-700 dark:text-blue-400 dark:hover:text-blue-300 font-medium">
                {phone}
              </a>
            </>
          )}
        </div>
      )}
      {address && (
        <p className="mt-2 text-xs">{address}</p>
      )}
    </div>
  );
};

export default ContactInfo;
