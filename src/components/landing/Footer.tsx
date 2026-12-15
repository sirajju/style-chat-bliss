
import React from 'react';
import { Link } from 'react-router-dom';

const Footer = () => {
  return (
    <footer className="bg-gray-900 text-white py-8 sm:py-12">
      <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8">
        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-6 sm:gap-8">
          <div className="col-span-1 sm:col-span-2 lg:col-span-1">
            <h3 className="text-lg font-semibold mb-4">Whatsapp</h3>
            <p className="text-gray-400 dark:text-muted-foreground text-sm sm:text-base leading-relaxed">
              The modern way to stay connected with friends and family.
            </p>
          </div>
          <div>
            <h4 className="font-semibold mb-4">Product</h4>
            <div className="space-y-2 text-gray-400 dark:text-muted-foreground text-sm sm:text-base">
              <div>Features</div>
              <div>Security</div>
              <div>Pricing</div>
            </div>
          </div>
          <div>
            <h4 className="font-semibold mb-4">Company</h4>
            <div className="space-y-2 text-gray-400 dark:text-muted-foreground text-sm sm:text-base">
              <div>About</div>
              <div>Careers</div>
              <div>Contact</div>
            </div>
          </div>
          <div>
            <h4 className="font-semibold mb-4">Legal</h4>
            <div className="space-y-2 text-gray-400 dark:text-muted-foreground text-sm sm:text-base">
              <Link to="/privacy" className="block hover:text-white transition-colors">
                Privacy Policy
              </Link>
              <Link to="/terms" className="block hover:text-white transition-colors">
                Terms of Service
              </Link>
            </div>
          </div>
        </div>
        <div className="border-t border-gray-800 mt-6 sm:mt-8 pt-6 sm:pt-8 text-center text-gray-400 dark:text-muted-foreground text-sm sm:text-base">
          <p>&copy; 2024 Whatsapp. All rights reserved.</p>
        </div>
      </div>
    </footer>
  );
};

export default Footer;
