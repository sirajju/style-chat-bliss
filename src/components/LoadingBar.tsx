
import React from 'react';
import { Progress } from '@/components/ui/progress';

interface LoadingBarProps {
  progress?: number;
  isLoading?: boolean;
  className?: string;
}

const LoadingBar: React.FC<LoadingBarProps> = ({ 
  progress = 0, 
  isLoading = false, 
  className = "" 
}) => {
  if (!isLoading && progress === 0) return null;

  return (
    <div className={`fixed top-0 left-0 right-0 z-50 ${className}`}>
      <Progress 
        value={progress} 
        className="h-1 rounded-none bg-muted [&>div]:bg-gradient-to-r [&>div]:from-emerald-500 [&>div]:to-emerald-600"
      />
    </div>
  );
};

export default LoadingBar;
