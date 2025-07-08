
import React from 'react';
import { LucideIcon } from 'lucide-react';

interface InfoCardProps {
  icon: LucideIcon;
  title: string;
  content: React.ReactNode;
  variant?: 'success' | 'warning' | 'error' | 'info';
  className?: string;
}

const InfoCard: React.FC<InfoCardProps> = ({
  icon: Icon,
  title,
  content,
  variant = 'info',
  className
}) => {
  const getVariantStyles = () => {
    switch (variant) {
      case 'success':
        return {
          bg: 'bg-emerald-50 border-emerald-200',
          iconColor: 'text-emerald-500',
          titleColor: 'text-emerald-800',
          textColor: 'text-emerald-700'
        };
      case 'warning':
        return {
          bg: 'bg-amber-50 border-amber-200',
          iconColor: 'text-amber-500',
          titleColor: 'text-amber-800',
          textColor: 'text-amber-700'
        };
      case 'error':
        return {
          bg: 'bg-red-50 border-red-200',
          iconColor: 'text-red-500',
          titleColor: 'text-red-800',
          textColor: 'text-red-700'
        };
      default:
        return {
          bg: 'bg-blue-50 border-blue-200',
          iconColor: 'text-blue-500',
          titleColor: 'text-blue-800',
          textColor: 'text-blue-700'
        };
    }
  };

  const styles = getVariantStyles();
  const defaultClassName = `${styles.bg} border rounded-xl p-6 mb-8`;

  return (
    <div className={className || defaultClassName}>
      <div className="flex items-start space-x-3">
        <Icon className={`w-6 h-6 ${styles.iconColor} flex-shrink-0 mt-0.5`} />
        <div className="text-left">
          <h3 className={`font-semibold ${styles.titleColor} mb-2`}>{title}</h3>
          <div className={styles.textColor}>
            {content}
          </div>
        </div>
      </div>
    </div>
  );
};

export default InfoCard;
