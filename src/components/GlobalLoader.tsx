
import React from 'react';
import { useLoader } from '@/contexts/LoaderContext';
import { Loader2 } from 'lucide-react';

const GlobalLoader = () => {
  const { isLoading, loadingText } = useLoader();

  if (!isLoading) return null;

  return (
    <div className="fixed inset-0 z-[9999] bg-black/50 backdrop-blur-sm flex items-center justify-center">
      <div className="bg-white rounded-2xl p-8 shadow-2xl flex flex-col items-center space-y-4 max-w-sm mx-4">
        <Loader2 className="w-12 h-12 text-emerald-500 animate-spin" />
        <div className="text-center">
          <h3 className="text-lg font-semibold text-gray-900 mb-2">Loading</h3>
          {loadingText && (
            <p className="text-gray-600 text-sm">{loadingText}</p>
          )}
        </div>
      </div>
    </div>
  );
};

export default GlobalLoader;
