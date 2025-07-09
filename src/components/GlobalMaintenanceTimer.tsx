
import React, { useState, useEffect } from 'react';
import { Clock, Settings, X, AlertTriangle } from 'lucide-react';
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

  const getUrgencyLevel = () => {
    if (timeLeft <= 300) return 'critical'; // 5 minutes
    if (timeLeft <= 900) return 'warning'; // 15 minutes
    return 'normal';
  };

  const urgency = getUrgencyLevel();

  if (isDismissed || timeLeft <= 0) return null;

  return (
    <div className="fixed top-4 right-4 z-50">
      <Popover open={isOpen} onOpenChange={setIsOpen}>
        <PopoverTrigger asChild>
          <button 
            className={`
              relative group rounded-full p-4 shadow-2xl transition-all duration-300 
              hover:scale-110 transform-gpu backdrop-blur-sm border-2
              ${urgency === 'critical' 
                ? 'bg-gradient-to-br from-red-500 to-red-600 border-red-400 animate-pulse' 
                : urgency === 'warning'
                ? 'bg-gradient-to-br from-orange-500 to-amber-500 border-orange-400 hover:from-orange-600 hover:to-amber-600'
                : 'bg-gradient-to-br from-emerald-500 to-teal-500 border-emerald-400 hover:from-emerald-600 hover:to-teal-600'
              }
              text-white hover:shadow-xl
            `}
          >
            <Clock className="w-6 h-6 group-hover:rotate-12 transition-transform duration-200" />
            <div className={`
              absolute -top-2 -right-2 text-white text-xs rounded-full w-7 h-7 
              flex items-center justify-center font-bold shadow-lg
              ${urgency === 'critical' 
                ? 'bg-red-600 animate-bounce' 
                : urgency === 'warning'
                ? 'bg-orange-600 animate-pulse'
                : 'bg-emerald-600'
              }
            `}>
              {urgency === 'critical' ? (
                <AlertTriangle className="w-3 h-3" />
              ) : (
                '!'
              )}
            </div>
            
            <div className="absolute inset-0 rounded-full bg-white/10 opacity-0 group-hover:opacity-100 transition-opacity duration-200" />
          </button>
        </PopoverTrigger>
        
        <PopoverContent className="w-80 p-0 shadow-xl border-0" align="end">
          <div className="bg-gradient-to-br from-orange-50 via-amber-50 to-yellow-50 dark:from-orange-950/30 dark:via-amber-950/30 dark:to-yellow-950/30 border-b border-orange-200 dark:border-orange-800 p-5">
            <div className="flex items-center justify-between mb-4">
              <div className="flex items-center space-x-3">
                <div className="p-2 rounded-full bg-orange-100 dark:bg-orange-900/50">
                  <Settings className="w-5 h-5 text-orange-600 dark:text-orange-400" />
                </div>
                <div>
                  <h3 className="font-bold text-orange-900 dark:text-orange-100 text-lg">
                    Scheduled Maintenance
                  </h3>
                  <p className="text-xs text-orange-600 dark:text-orange-400">
                    System will be temporarily unavailable
                  </p>
                </div>
              </div>
              <button
                onClick={() => setIsDismissed(true)}
                className="text-orange-500 dark:text-orange-400 hover:text-orange-700 dark:hover:text-orange-200 transition-colors p-1 rounded-full hover:bg-orange-100 dark:hover:bg-orange-900/50"
              >
                <X className="w-4 h-4" />
              </button>
            </div>
            
            <div className="text-center mb-5">
              <div className="text-sm text-orange-700 dark:text-orange-300 mb-3 font-medium">
                Maintenance starts in:
              </div>
              <div className={`
                font-mono font-bold text-3xl px-6 py-4 rounded-xl shadow-inner
                ${urgency === 'critical'
                  ? 'text-red-800 dark:text-red-200 bg-red-100 dark:bg-red-900/40 border-2 border-red-200 dark:border-red-800'
                  : urgency === 'warning'
                  ? 'text-orange-800 dark:text-orange-200 bg-orange-100 dark:bg-orange-900/40 border-2 border-orange-200 dark:border-orange-800'
                  : 'text-emerald-800 dark:text-emerald-200 bg-emerald-100 dark:bg-emerald-900/40 border-2 border-emerald-200 dark:border-emerald-800'
                }
              `}>
                {formatTime(timeLeft)}
              </div>
            </div>
            
            <div className="space-y-3">
              <div className="text-sm text-orange-700 dark:text-orange-300 font-medium">
                Planned improvements:
              </div>
              <div className="space-y-2 text-xs text-orange-600 dark:text-orange-400">
                <div className="flex items-center space-x-2">
                  <div className="w-1.5 h-1.5 rounded-full bg-emerald-500"></div>
                  <span>Performance optimizations</span>
                </div>
                <div className="flex items-center space-x-2">
                  <div className="w-1.5 h-1.5 rounded-full bg-blue-500"></div>
                  <span>Security updates</span>
                </div>
                <div className="flex items-center space-x-2">
                  <div className="w-1.5 h-1.5 rounded-full bg-purple-500"></div>
                  <span>New feature deployments</span>
                </div>
              </div>
            </div>
          </div>
        </PopoverContent>
      </Popover>
    </div>
  );
};

export default GlobalMaintenanceTimer;
