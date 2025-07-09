
import React, { useState, useEffect } from 'react';
import { Clock } from 'lucide-react';

interface MaintenanceTimerProps {
  initialMinutes?: number;
  onTimerEnd?: () => void;
  className?: string;
}

const MaintenanceTimer: React.FC<MaintenanceTimerProps> = ({
  initialMinutes = 30,
  onTimerEnd,
  className = ""
}) => {
  const [timeLeft, setTimeLeft] = useState(initialMinutes * 60); // Convert to seconds

  useEffect(() => {
    if (timeLeft <= 0) {
      onTimerEnd?.();
      return;
    }

    const timer = setInterval(() => {
      setTimeLeft(prev => prev - 1);
    }, 1000);

    return () => clearInterval(timer);
  }, [timeLeft, onTimerEnd]);

  const formatTime = (seconds: number) => {
    const hours = Math.floor(seconds / 3600);
    const minutes = Math.floor((seconds % 3600) / 60);
    const secs = seconds % 60;

    if (hours > 0) {
      return `${hours.toString().padStart(2, '0')}:${minutes.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}`;
    }
    return `${minutes.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}`;
  };

  const progressPercentage = ((initialMinutes * 60 - timeLeft) / (initialMinutes * 60)) * 100;

  return (
    <div className={`bg-gradient-to-r from-emerald-50 to-teal-50 dark:from-emerald-950/20 dark:to-teal-950/20 rounded-2xl p-6 border border-emerald-200 dark:border-emerald-800 ${className}`}>
      <div className="flex items-center justify-center space-x-3 mb-4">
        <Clock className="w-6 h-6 text-emerald-600 dark:text-emerald-400" />
        <span className="font-semibold text-emerald-700 dark:text-emerald-300">Estimated completion time</span>
      </div>
      
      <div className="text-center">
        <div className="text-4xl font-mono font-bold text-emerald-800 dark:text-emerald-200 mb-4">
          {formatTime(timeLeft)}
        </div>
        
        <div className="w-full bg-emerald-100 dark:bg-emerald-900/30 rounded-full h-3 mb-2">
          <div 
            className="bg-gradient-to-r from-emerald-500 to-teal-500 h-3 rounded-full transition-all duration-1000 ease-out"
            style={{ width: `${progressPercentage}%` }}
          ></div>
        </div>
        
        <p className="text-sm text-emerald-600 dark:text-emerald-400">
          {timeLeft > 0 ? `${Math.ceil(timeLeft / 60)} minutes remaining` : 'Maintenance complete!'}
        </p>
      </div>
    </div>
  );
};

export default MaintenanceTimer;
