
import React from 'react';
import { Link } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { LucideIcon } from 'lucide-react';

interface ActionButton {
  label: string;
  href?: string;
  onClick?: () => void;
  variant?: 'default' | 'outline';
  icon?: LucideIcon;
  className?: string;
}

interface ActionButtonsProps {
  buttons: ActionButton[];
  className?: string;
}

const ActionButtons: React.FC<ActionButtonsProps> = ({ 
  buttons, 
  className = "flex flex-col sm:flex-row gap-4 justify-center mb-8" 
}) => {
  return (
    <div className={className}>
      {buttons.map((button, index) => {
        const buttonContent = (
          <>
            {button.icon && <button.icon className="w-4 h-4 mr-2" />}
            {button.label}
          </>
        );

        const buttonElement = (
          <Button 
            key={index}
            variant={button.variant || 'default'} 
            onClick={button.onClick}
            className={button.className || (
              button.variant === 'outline' 
                ? "border-2 border-gray-200 text-gray-700 hover:bg-gray-50 px-6 py-3"
                : "bg-gradient-to-r from-blue-500 to-indigo-500 hover:from-blue-600 hover:to-indigo-600 text-white px-6 py-3"
            )}
          >
            {buttonContent}
          </Button>
        );

        return button.href ? (
          <Link key={index} to={button.href}>
            {buttonElement}
          </Link>
        ) : buttonElement;
      })}
    </div>
  );
};

export default ActionButtons;
