
import React from 'react';
import { Link } from 'react-router-dom';
import { Settings, Clock, MessageCircle, ArrowLeft } from 'lucide-react';
import { Button } from '@/components/ui/button';

const Maintenance = () => {
  return (
    <div className="min-h-screen bg-gradient-to-br from-slate-50 via-emerald-50/30 to-teal-50/50 flex items-center justify-center p-4">
      <div className="max-w-2xl w-full text-center">
        {/* Background decoration */}
        <div className="absolute inset-0 -z-10">
          <div className="absolute top-1/4 left-1/4 w-32 h-32 bg-gradient-to-r from-emerald-200/40 to-teal-200/40 rounded-full blur-3xl"></div>
          <div className="absolute bottom-1/4 right-1/4 w-24 h-24 bg-gradient-to-r from-cyan-200/40 to-blue-200/40 rounded-full blur-2xl"></div>
        </div>

        {/* Logo */}
        <div className="flex justify-center mb-8">
          <div className="w-20 h-20 bg-gradient-to-r from-emerald-500 to-teal-500 rounded-2xl flex items-center justify-center shadow-xl">
            <MessageCircle className="w-10 h-10 text-white" />
          </div>
        </div>

        {/* Main content */}
        <div className="bg-white/80 backdrop-blur-sm rounded-3xl p-8 sm:p-12 shadow-2xl border border-white/20 mb-8">
          <div className="w-16 h-16 bg-gradient-to-r from-orange-500 to-amber-500 rounded-2xl flex items-center justify-center mx-auto mb-6 shadow-lg">
            <Settings className="w-8 h-8 text-white animate-spin" style={{ animationDuration: '3s' }} />
          </div>
          
          <h1 className="text-3xl sm:text-4xl font-bold text-gray-900 mb-4">
            Under Maintenance
          </h1>
          
          <p className="text-lg text-gray-600 mb-6 leading-relaxed">
            We're currently performing scheduled maintenance to improve your experience. 
            We'll be back online soon!
          </p>

          <div className="flex items-center justify-center space-x-2 text-emerald-600 mb-8">
            <Clock className="w-5 h-5" />
            <span className="font-semibold">Estimated time: 30 minutes</span>
          </div>

          <div className="bg-emerald-50 border border-emerald-200 rounded-xl p-4 mb-8">
            <h3 className="font-semibold text-emerald-800 mb-2">What we're working on:</h3>
            <ul className="text-emerald-700 text-sm space-y-1 text-left max-w-md mx-auto">
              <li>• Performance improvements</li>
              <li>• Security updates</li>
              <li>• New feature deployments</li>
              <li>• Database optimizations</li>
            </ul>
          </div>
        </div>

        {/* Actions */}
        <div className="flex flex-col sm:flex-row gap-4 justify-center">
          <Link to="/">
            <Button variant="outline" className="border-2 border-emerald-200 text-emerald-700 hover:bg-emerald-50 px-6 py-3">
              <ArrowLeft className="w-4 h-4 mr-2" />
              Back to Home
            </Button>
          </Link>
          <Button 
            onClick={() => window.location.reload()} 
            className="bg-gradient-to-r from-emerald-500 to-teal-500 hover:from-emerald-600 hover:to-teal-600 text-white px-6 py-3"
          >
            Check Again
          </Button>
        </div>

        {/* Contact info */}
        <div className="mt-8 text-gray-500 text-sm">
          <p>Need immediate assistance? Contact us at</p>
          <a href="mailto:support@stylechat.com" className="text-emerald-600 hover:text-emerald-700 font-medium">
            support@stylechat.com
          </a>
        </div>
      </div>
    </div>
  );
};

export default Maintenance;
