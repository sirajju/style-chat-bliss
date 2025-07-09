
import React, { useState, useEffect } from 'react';
import { Clock, Settings, X } from 'lucide-react';
import { Popover, PopoverContent, PopoverTrigger } from '@/components/ui/popover';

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
  const [isOpen, setIsOpen] = useState(false);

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
    <div className="fixed top-4 right-4 z-50">
      <Popover open={isOpen} onOpenChange={setIsOpen}>
        <PopoverTrigger asChild>
          <button className="relative bg-gradient-to-r from-orange-500 to-amber-500 hover:from-orange-600 hover:to-amber-600 text-white rounded-full p-3 shadow-lg transition-all duration-200 hover:scale-110 animate-pulse">
            <Clock className="w-5 h-5" />
            <div className="absolute -top-1 -right-1 bg-red-500 text-white text-xs rounded-full w-6 h-6 flex items-center justify-center font-bold animate-bounce">
              !
            </div>
          </button>
        </PopoverTrigger>
        
        <PopoverContent className="w-80 p-0" align="end">
          <div className="bg-gradient-to-r from-orange-50 to-amber-50 dark:from-orange-950/20 dark:to-amber-950/20 border-b border-orange-200 dark:border-orange-800 p-4">
            <div className="flex items-center justify-between mb-3">
              <div className="flex items-center space-x-2">
                <Settings className="w-5 h-5 text-orange-600 dark:text-orange-400" />
                <h3 className="font-semibold text-orange-800 dark:text-orange-200">
                  Scheduled Maintenance
                </h3>
              </div>
              <button
                onClick={() => setIsDismissed(true)}
                className="text-orange-600 dark:text-orange-400 hover:text-orange-800 dark:hover:text-orange-200 transition-colors"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            
            <div className="text-center mb-4">
              <div className="text-sm text-orange-700 dark:text-orange-300 mb-2">
                Maintenance starts in:
              </div>
              <div className="font-mono font-bold text-2xl text-orange-800 dark:text-orange-200 bg-orange-100 dark:bg-orange-900/30 px-4 py-2 rounded-lg">
                {formatTime(timeLeft)}
              </div>
            </div>
            
            <div className="text-xs text-orange-600 dark:text-orange-400">
              <p className="mb-2">We're performing scheduled maintenance to improve your experience.</p>
              <div className="space-y-1">
                <div>• Performance improvements</div>
                <div>• Security updates</div>
                <div>• New feature deployments</div>
              </div>
            </div>
          </div>
        </PopoverContent>
      </Popover>
    </div>
  );
};

export default GlobalMaintenanceTimer;
