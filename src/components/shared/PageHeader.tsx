
import React from 'react';
import { Link } from 'react-router-dom';
import { MessageCircle } from 'lucide-react';

interface PageHeaderProps {
  showLogo?: boolean;
  logoVariant?: 'default' | 'emerald-teal' | 'orange-amber' | 'red-orange';
  className?: string;
}

const PageHeader: React.FC<PageHeaderProps> = ({ 
  showLogo = true, 
  logoVariant = 'default',
  className = "flex justify-center mb-8"
}) => {
  const getLogoColors = () => {
    switch (logoVariant) {
      case 'emerald-teal':
        return 'from-emerald-500 to-teal-500';
      case 'orange-amber':
        return 'from-orange-500 to-amber-500';
      case 'red-orange':
        return 'from-red-500 to-orange-500';
      default:
        return 'from-emerald-500 to-teal-500';
    }
  };

  if (!showLogo) return null;

  return (
    <div className={className}>
      <Link to="/" className="w-20 h-20 bg-gradient-to-r rounded-2xl flex items-center justify-center shadow-xl">
        <div className={`w-20 h-20 bg-gradient-to-r ${getLogoColors()} rounded-2xl flex items-center justify-center shadow-xl`}>
          <MessageCircle className="w-10 h-10 text-white" />
        </div>
      </Link>
    </div>
  );
};

export default PageHeader;
