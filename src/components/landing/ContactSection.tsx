
import React, { useState } from 'react';
import { Send, Mail, Phone, MapPin, Twitter, Github, Linkedin } from 'lucide-react';
import LoadingButton from '@/components/LoadingButton';

const ContactSection = () => {
  const [isSubmitting, setIsSubmitting] = useState(false);

  const handleFormSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setIsSubmitting(true);
    
    // Simulate form submission
    setTimeout(() => {
      setIsSubmitting(false);
      // You could show a success message here
    }, 2000);
  };

  return (
    <div className="relative py-12 sm:py-16 lg:py-20" id="contact">
      {/* Background with gradient overlay */}
      <div className="absolute inset-0 bg-gradient-to-br from-slate-50 dark:from-background via-emerald-50/30 to-teal-50/50"></div>
      <div className="absolute inset-0">
        <div className="absolute top-10 right-10 w-32 sm:w-48 h-32 sm:h-48 bg-gradient-to-r from-emerald-200/40 to-teal-200/40 rounded-full blur-3xl"></div>
        <div className="absolute bottom-10 left-10 w-24 sm:w-40 h-24 sm:h-40 bg-gradient-to-r from-cyan-200/40 to-blue-200/40 rounded-full blur-2xl"></div>
      </div>
      
      <div className="relative max-w-7xl mx-auto px-4 sm:px-6 lg:px-8">
        <div className="text-center mb-12 sm:mb-16">
          <div className="inline-block mb-4">
            <span className="bg-gradient-to-r from-emerald-100 to-teal-100 text-emerald-700 px-3 py-1.5 sm:px-4 sm:py-2 rounded-full text-xs sm:text-sm font-medium">
              💬 Let's Connect
            </span>
          </div>
          <h2 className="text-2xl sm:text-3xl md:text-4xl font-bold text-gray-900 dark:text-foreground mb-4 sm:mb-6">
            Get in Touch
          </h2>
          <p className="text-base sm:text-lg text-gray-600 dark:text-muted-foreground max-w-2xl mx-auto leading-relaxed px-4 sm:px-0">
            Have questions? We'd love to hear from you. Send us a message and we'll respond as soon as possible.
          </p>
        </div>

        <div className="grid grid-cols-1 xl:grid-cols-2 gap-8 lg:gap-12">
          {/* Contact Information */}
          <div className="space-y-6 sm:space-y-8">
            <div className="bg-white/70 dark:bg-card backdrop-blur-sm rounded-3xl p-6 sm:p-8 shadow-xl border border-white/20">
              <h3 className="text-xl sm:text-2xl font-semibold text-gray-900 dark:text-foreground mb-6 sm:mb-8">Contact Information</h3>
              <div className="space-y-4 sm:space-y-6">
                <div className="flex items-start space-x-4 group">
                  <div className="w-12 h-12 sm:w-14 sm:h-14 bg-gradient-to-r from-emerald-500 to-emerald-600 rounded-2xl flex items-center justify-center shadow-lg group-hover:shadow-xl transition-shadow duration-300">
                    <Mail className="w-5 h-5 sm:w-6 sm:h-6 text-white" />
                  </div>
                  <div className="flex-1 min-w-0">
                    <div className="font-semibold text-gray-900 dark:text-foreground text-sm sm:text-base">Email</div>
                    <div className="text-gray-600 dark:text-muted-foreground text-sm sm:text-base break-all">hello@Whatsapp.com</div>
                  </div>
                </div>
                
                <div className="flex items-start space-x-4 group">
                  <div className="w-12 h-12 sm:w-14 sm:h-14 bg-gradient-to-r from-teal-500 to-teal-600 rounded-2xl flex items-center justify-center shadow-lg group-hover:shadow-xl transition-shadow duration-300">
                    <Phone className="w-5 h-5 sm:w-6 sm:h-6 text-white" />
                  </div>
                  <div className="flex-1 min-w-0">
                    <div className="font-semibold text-gray-900 dark:text-foreground text-sm sm:text-base">Phone</div>
                    <div className="text-gray-600 dark:text-muted-foreground text-sm sm:text-base">+1 (555) 123-4567</div>
                  </div>
                </div>
                
                <div className="flex items-start space-x-4 group">
                  <div className="w-12 h-12 sm:w-14 sm:h-14 bg-gradient-to-r from-cyan-500 to-cyan-600 rounded-2xl flex items-center justify-center shadow-lg group-hover:shadow-xl transition-shadow duration-300">
                    <MapPin className="w-5 h-5 sm:w-6 sm:h-6 text-white" />
                  </div>
                  <div className="flex-1 min-w-0">
                    <div className="font-semibold text-gray-900 dark:text-foreground text-sm sm:text-base">Office</div>
                    <div className="text-gray-600 dark:text-muted-foreground text-sm sm:text-base leading-relaxed">123 Tech Street, San Francisco, CA 94102</div>
                  </div>
                </div>
              </div>
            </div>

            {/* Social Links */}
            <div className="bg-white/70 dark:bg-card backdrop-blur-sm rounded-3xl p-6 sm:p-8 shadow-xl border border-white/20">
              <h4 className="text-lg sm:text-xl font-semibold text-gray-900 dark:text-foreground mb-4 sm:mb-6">Follow Us</h4>
              <div className="flex space-x-3 sm:space-x-4">
                <a href="#" className="w-12 h-12 sm:w-14 sm:h-14 bg-gradient-to-r from-blue-500 to-blue-600 rounded-2xl flex items-center justify-center text-white hover:shadow-xl transform hover:-translate-y-1 transition-all duration-300">
                  <Twitter className="w-5 h-5 sm:w-6 sm:h-6" />
                </a>
                <a href="#" className="w-12 h-12 sm:w-14 sm:h-14 bg-gradient-to-r from-gray-800 to-gray-900 rounded-2xl flex items-center justify-center text-white hover:shadow-xl transform hover:-translate-y-1 transition-all duration-300">
                  <Github className="w-5 h-5 sm:w-6 sm:h-6" />
                </a>
                <a href="#" className="w-12 h-12 sm:w-14 sm:h-14 bg-gradient-to-r from-blue-600 to-blue-700 rounded-2xl flex items-center justify-center text-white hover:shadow-xl transform hover:-translate-y-1 transition-all duration-300">
                  <Linkedin className="w-5 h-5 sm:w-6 sm:h-6" />
                </a>
              </div>
            </div>
          </div>

          {/* Enhanced Contact Form with LoadingButton */}
          <div className="bg-white/80 dark:bg-card backdrop-blur-sm rounded-3xl p-6 sm:p-8 shadow-2xl border border-white/20">
            <h3 className="text-xl sm:text-2xl font-semibold text-gray-900 dark:text-foreground mb-6 sm:mb-8">Send us a message</h3>
            <form className="space-y-4 sm:space-y-6" onSubmit={handleFormSubmit}>
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                <div>
                  <label htmlFor="firstName" className="block text-sm font-semibold text-gray-700 dark:text-foreground mb-2">
                    First Name
                  </label>
                  <input
                    type="text"
                    id="firstName"
                    className="w-full px-4 py-3 sm:py-4 border border-gray-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-emerald-500 focus:border-transparent transition-all duration-300 bg-white/50 dark:bg-card backdrop-blur-sm text-sm sm:text-base"
                    placeholder="John"
                  />
                </div>
                <div>
                  <label htmlFor="lastName" className="block text-sm font-semibold text-gray-700 dark:text-foreground mb-2">
                    Last Name
                  </label>
                  <input
                    type="text"
                    id="lastName"
                    className="w-full px-4 py-3 sm:py-4 border border-gray-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-emerald-500 focus:border-transparent transition-all duration-300 bg-white/50 dark:bg-card backdrop-blur-sm text-sm sm:text-base"
                    placeholder="Doe"
                  />
                </div>
              </div>
              
              <div>
                <label htmlFor="email" className="block text-sm font-semibold text-gray-700 dark:text-foreground mb-2">
                  Email
                </label>
                <input
                  type="email"
                  id="email"
                  className="w-full px-4 py-3 sm:py-4 border border-gray-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-emerald-500 focus:border-transparent transition-all duration-300 bg-white/50 dark:bg-card backdrop-blur-sm text-sm sm:text-base"
                  placeholder="john@example.com"
                />
              </div>
              
              <div>
                <label htmlFor="subject" className="block text-sm font-semibold text-gray-700 dark:text-foreground mb-2">
                  Subject
                </label>
                <input
                  type="text"
                  id="subject"
                  className="w-full px-4 py-3 sm:py-4 border border-gray-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-emerald-500 focus:border-transparent transition-all duration-300 bg-white/50 dark:bg-card backdrop-blur-sm text-sm sm:text-base"
                  placeholder="How can we help?"
                />
              </div>
              
              <div>
                <label htmlFor="message" className="block text-sm font-semibold text-gray-700 dark:text-foreground mb-2">
                  Message
                </label>
                <textarea
                  id="message"
                  rows={5}
                  className="w-full px-4 py-3 sm:py-4 border border-gray-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-emerald-500 focus:border-transparent transition-all duration-300 bg-white/50 dark:bg-card backdrop-blur-sm resize-none text-sm sm:text-base"
                  placeholder="Tell us more about your question or feedback..."
                ></textarea>
              </div>
              
              <LoadingButton 
                type="submit"
                loading={isSubmitting}
                loadingText="Sending..."
                className="w-full bg-gradient-to-r from-emerald-500 to-teal-500 hover:from-emerald-600 hover:to-teal-600 text-white py-3 sm:py-4 text-base sm:text-lg font-semibold rounded-xl shadow-xl hover:shadow-2xl transition-all duration-300 hover:-translate-y-1"
              >
                Send Message
                <Send className="ml-2 w-4 h-4 sm:w-5 sm:h-5" />
              </LoadingButton>
            </form>
          </div>
        </div>
      </div>
    </div>
  );
};

export default ContactSection;
