
import React from 'react';

interface BackgroundDecorationsProps {
  variant?: 'default' | 'maintenance' | 'banned' | 'landing';
  className?: string;
}

const BackgroundDecorations: React.FC<BackgroundDecorationsProps> = ({ 
  variant = 'default',
  className = "absolute inset-0 -z-10"
}) => {
  const getDecorations = () => {
    switch (variant) {
      case 'maintenance':
        return (
          <>
            <div className="absolute top-1/4 left-1/4 w-32 h-32 bg-gradient-to-r from-emerald-200/40 to-teal-200/40 rounded-full blur-3xl"></div>
            <div className="absolute bottom-1/4 right-1/4 w-24 h-24 bg-gradient-to-r from-cyan-200/40 to-blue-200/40 rounded-full blur-2xl"></div>
          </>
        );
      case 'banned':
        return (
          <>
            <div className="absolute top-1/4 left-1/4 w-32 h-32 bg-gradient-to-r from-red-200/40 to-orange-200/40 rounded-full blur-3xl"></div>
            <div className="absolute bottom-1/4 right-1/4 w-24 h-24 bg-gradient-to-r from-orange-200/40 to-yellow-200/40 rounded-full blur-2xl"></div>
          </>
        );
      case 'landing':
        return (
          <>
            <div className="absolute top-0 left-1/2 transform -translate-x-1/2 w-64 sm:w-96 h-64 sm:h-96 bg-gradient-to-r from-emerald-200 to-teal-200 rounded-full blur-3xl opacity-30 animate-pulse"></div>
            <div className="absolute bottom-0 right-0 w-48 sm:w-64 h-48 sm:h-64 bg-gradient-to-r from-cyan-200 to-blue-200 rounded-full blur-3xl opacity-20 animate-pulse delay-1000"></div>
            <div className="absolute top-1/2 left-0 w-24 sm:w-32 h-24 sm:h-32 bg-gradient-to-r from-purple-200 to-pink-200 rounded-full blur-2xl opacity-25 animate-pulse delay-500"></div>
          </>
        );
      default:
        return (
          <>
            <div className="absolute top-1/4 left-1/4 w-32 h-32 bg-gradient-to-r from-emerald-200/40 to-teal-200/40 rounded-full blur-3xl"></div>
            <div className="absolute bottom-1/4 right-1/4 w-24 h-24 bg-gradient-to-r from-cyan-200/40 to-blue-200/40 rounded-full blur-2xl"></div>
          </>
        );
    }
  };

  return (
    <div className={className}>
      {getDecorations()}
    </div>
  );
};

export default BackgroundDecorations;
