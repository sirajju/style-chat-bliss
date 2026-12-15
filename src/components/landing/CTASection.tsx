
import React from 'react';
import { Link } from 'react-router-dom';
import { Button } from '@/components/ui/button';

const CTASection = () => {
  return (
    <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-12 sm:py-16 lg:py-20">
      <div className="bg-gradient-to-r from-emerald-500 to-teal-500 rounded-2xl sm:rounded-3xl p-8 sm:p-12 text-center text-white shadow-2xl">
        <h2 className="text-2xl sm:text-3xl md:text-4xl font-bold mb-4 sm:mb-6">
          Ready to Get Started?
        </h2>
        <p className="text-lg sm:text-xl mb-6 sm:mb-8 opacity-90 max-w-2xl mx-auto">
          Join millions of users who trust us with their conversations
        </p>
        <Link to="/register">
          <Button size="lg" className="bg-white dark:bg-card text-emerald-600 hover:bg-gray-100 dark:hover:bg-accent px-6 sm:px-8 py-3 text-base sm:text-lg font-semibold shadow-xl hover:shadow-2xl transition-all duration-300 hover:-translate-y-1">
            Create Your Account
          </Button>
        </Link>
      </div>
    </div>
  );
};

export default CTASection;
