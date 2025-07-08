
import React from 'react';
import { Link } from 'react-router-dom';
import { Shield, AlertTriangle, MessageCircle, Mail, ArrowLeft } from 'lucide-react';
import { Button } from '@/components/ui/button';

const Banned = () => {
  return (
    <div className="min-h-screen bg-gradient-to-br from-red-50 via-orange-50/30 to-yellow-50/50 flex items-center justify-center p-4">
      <div className="max-w-2xl w-full text-center">
        {/* Background decoration */}
        <div className="absolute inset-0 -z-10">
          <div className="absolute top-1/4 left-1/4 w-32 h-32 bg-gradient-to-r from-red-200/40 to-orange-200/40 rounded-full blur-3xl"></div>
          <div className="absolute bottom-1/4 right-1/4 w-24 h-24 bg-gradient-to-r from-orange-200/40 to-yellow-200/40 rounded-full blur-2xl"></div>
        </div>

        {/* Logo */}
        <div className="flex justify-center mb-8">
          <div className="w-20 h-20 bg-gradient-to-r from-emerald-500 to-teal-500 rounded-2xl flex items-center justify-center shadow-xl">
            <MessageCircle className="w-10 h-10 text-white" />
          </div>
        </div>

        {/* Main content */}
        <div className="bg-white/80 backdrop-blur-sm rounded-3xl p-8 sm:p-12 shadow-2xl border border-white/20 mb-8">
          <div className="w-16 h-16 bg-gradient-to-r from-red-500 to-orange-500 rounded-2xl flex items-center justify-center mx-auto mb-6 shadow-lg">
            <Shield className="w-8 h-8 text-white" />
          </div>
          
          <h1 className="text-3xl sm:text-4xl font-bold text-gray-900 mb-4">
            Account Suspended
          </h1>
          
          <p className="text-lg text-gray-600 mb-6 leading-relaxed">
            Your account has been temporarily suspended due to a violation of our community guidelines.
          </p>

          <div className="bg-red-50 border border-red-200 rounded-xl p-6 mb-8">
            <div className="flex items-start space-x-3">
              <AlertTriangle className="w-6 h-6 text-red-500 flex-shrink-0 mt-0.5" />
              <div className="text-left">
                <h3 className="font-semibold text-red-800 mb-2">Reason for suspension:</h3>
                <p className="text-red-700 text-sm mb-4">
                  Multiple reports of inappropriate content and behavior that violates our terms of service.
                </p>
                <div className="text-red-600 text-sm">
                  <p className="font-medium mb-1">Suspension details:</p>
                  <ul className="space-y-1 pl-4">
                    <li>• Duration: 7 days</li>
                    <li>• Effective: January 15, 2024</li>
                    <li>• Case ID: #BAN-2024-001</li>
                  </ul>
                </div>
              </div>
            </div>
          </div>

          <div className="bg-blue-50 border border-blue-200 rounded-xl p-4 mb-8">
            <h3 className="font-semibold text-blue-800 mb-2">What happens next?</h3>
            <ul className="text-blue-700 text-sm space-y-1 text-left max-w-md mx-auto">
              <li>• Review our community guidelines</li>
              <li>• Your account will be automatically reinstated after the suspension period</li>
              <li>• You can appeal this decision if you believe it's incorrect</li>
              <li>• Repeated violations may result in permanent suspension</li>
            </ul>
          </div>
        </div>

        {/* Actions */}
        <div className="flex flex-col sm:flex-row gap-4 justify-center mb-8">
          <Link to="/">
            <Button variant="outline" className="border-2 border-gray-200 text-gray-700 hover:bg-gray-50 px-6 py-3">
              <ArrowLeft className="w-4 h-4 mr-2" />
              Back to Home
            </Button>
          </Link>
          <Button className="bg-gradient-to-r from-blue-500 to-indigo-500 hover:from-blue-600 hover:to-indigo-600 text-white px-6 py-3">
            <Mail className="w-4 h-4 mr-2" />
            Appeal Decision
          </Button>
        </div>

        {/* Contact info */}
        <div className="text-gray-500 text-sm">
          <p className="mb-2">Need help understanding our policies?</p>
          <div className="space-x-4">
            <a href="/terms" className="text-blue-600 hover:text-blue-700 font-medium">
              Community Guidelines
            </a>
            <span>•</span>
            <a href="mailto:appeals@stylechat.com" className="text-blue-600 hover:text-blue-700 font-medium">
              appeals@stylechat.com
            </a>
          </div>
        </div>
      </div>
    </div>
  );
};

export default Banned;
