
import React from 'react';

const StatsSection = () => {
  return (
    <div className="bg-white/40 dark:bg-gray-800/40 backdrop-blur-sm py-12 sm:py-16 lg:py-20 transition-colors duration-300" id="about">
      <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8">
        <div className="grid grid-cols-1 sm:grid-cols-3 gap-6 sm:gap-8 text-center">
          <div className="p-4">
            <div className="text-3xl sm:text-4xl font-bold text-emerald-600 dark:text-emerald-400 mb-2">10M+</div>
            <div className="text-sm sm:text-base text-gray-600 dark:text-gray-300">Active Users</div>
          </div>
          <div className="p-4">
            <div className="text-3xl sm:text-4xl font-bold text-teal-600 dark:text-teal-400 mb-2">5B+</div>
            <div className="text-sm sm:text-base text-gray-600 dark:text-gray-300">Messages Sent</div>
          </div>
          <div className="p-4">
            <div className="text-3xl sm:text-4xl font-bold text-cyan-600 dark:text-cyan-400 mb-2">99.9%</div>
            <div className="text-sm sm:text-base text-gray-600 dark:text-gray-300">Uptime</div>
          </div>
        </div>
      </div>
    </div>
  );
};

export default StatsSection;
