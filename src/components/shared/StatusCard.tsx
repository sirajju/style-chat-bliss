
import React from 'react';
import { LucideIcon } from 'lucide-react';

interface StatusCardProps {
  icon: LucideIcon;
  iconColor: string;
  title: string;
  description: string;
  children?: React.ReactNode;
  className?: string;
}

const StatusCard: React.FC<StatusCardProps> = ({
  icon: Icon,
  iconColor,
  title,
  description,
  children,
  className = "bg-white/80 backdrop-blur-sm rounded-3xl p-8 sm:p-12 shadow-2xl border border-white/20 mb-8"
}) => {
  return (
    <div className={className}>
      <div className={`w-16 h-16 bg-gradient-to-r ${iconColor} rounded-2xl flex items-center justify-center mx-auto mb-6 shadow-lg`}>
        <Icon className="w-8 h-8 text-white" />
      </div>
      
      <h1 className="text-3xl sm:text-4xl font-bold text-gray-900 dark:text-foreground mb-4">
        {title}
      </h1>
      
      <p className="text-lg text-gray-600 dark:text-muted-foreground mb-6 leading-relaxed">
        {description}
      </p>

      {children}
    </div>
  );
};

export default StatusCard;
