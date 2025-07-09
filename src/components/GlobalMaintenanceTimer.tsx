
import React, { useState, useEffect } from 'react';
import { Clock, X } from 'lucide-react';

interface GlobalMaintenanceTimerProps {
  initialMinutes?: number;
  onTimerEnd?: () => void;
}

const GlobalMaintenanceTimer: React.FC<GlobalMaintenanceTimerProps> = ({
  initialMinutes = 30,
  onTimerEnd
}) => {
  const [timeLeft, setTimeLeft] = useState(initialMinutes * 60); // Convert to seconds
  const [isDismissed, setIsDismissed] = useState(false);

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

  if (isDismissed || timeLeft <= 0) return null;

  return (
    <div className="fixed top-0 left-0 right-0 z-40 bg-gradient-to-r from-orange-50 to-amber-50 dark:from-orange-950/20 dark:to-amber-950/20 border-b border-orange-200 dark:border-orange-800 p-3">
      <div className="max-w-6xl mx-auto flex items-center justify-between">
        <div className="flex items-center space-x-3">
          <Clock className="w-5 h-5 text-orange-600 dark:text-orange-400" />
          <div className="flex items-center space-x-2">
            <span className="text-sm font-medium text-orange-700 dark:text-orange-300">
              Scheduled maintenance in:
            </span>
            <span className="font-mono font-bold text-orange-800 dark:text-orange-200 bg-orange-100 dark:bg-orange-900/30 px-2 py-1 rounded">
              {formatTime(timeLeft)}
            </span>
          </div>
        </div>
        <button
          onClick={() => setIsDismissed(true)}
          className="text-orange-600 dark:text-orange-400 hover:text-orange-800 dark:hover:text-orange-200 transition-colors"
        >
          <X className="w-4 h-4" />
        </button>
      </div>
    </div>
  );
};

export default GlobalMaintenanceTimer;
