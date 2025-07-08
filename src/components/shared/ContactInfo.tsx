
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
          <a href={`mailto:${email}`} className="text-primary hover:text-primary/80 font-medium transition-colors">
            {email}
          </a>
          {phone && (
            <>
              <span className="text-muted-foreground">•</span>
              <a href={`tel:${phone}`} className="text-primary hover:text-primary/80 font-medium transition-colors">
                {phone}
              </a>
            </>
          )}
        </div>
      )}
      {address && (
        <p className="mt-2 text-xs text-muted-foreground">{address}</p>
      )}
    </div>
  );
};

export default ContactInfo;
