import React, { useState } from 'react';
import { Link } from 'react-router-dom';
import { MessageCircle, Video, Users, Shield, Zap, Heart, Send, Smile, Mail, Phone, MapPin, Twitter, Github, Linkedin } from 'lucide-react';
import { Button } from '@/components/ui/button';
import LoadingButton from '@/components/LoadingButton';
import { useLoader } from '@/contexts/LoaderContext';
import Navbar from '@/components/Navbar';

const Landing = () => {
  const [isSubmitting, setIsSubmitting] = useState(false);
  const { setLoading, setLoadingText } = useLoader();

  const handleFormSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setIsSubmitting(true);
    
    // Simulate form submission
    setTimeout(() => {
      setIsSubmitting(false);
      // You could show a success message here
    }, 2000);
  };

  const handleGlobalLoaderDemo = () => {
    setLoadingText('Processing your request...');
    setLoading(true);
    
    setTimeout(() => {
      setLoading(false);
    }, 3000);
  };

  const features = [
    {
      icon: MessageCircle,
      title: "Instant Messaging",
      description: "Send messages in real-time with delivery receipts and emoji support"
    },
    {
      icon: Video,
      title: "Video & Voice Calls", 
      description: "High-quality video and voice calls with your friends and family"
    },
    {
      icon: Users,
      title: "Group Chats",
      description: "Create groups and chat with multiple people at once"
    },
    {
      icon: Shield,
      title: "Privacy & Security",
      description: "End-to-end encryption keeps your conversations private"
    },
    {
      icon: Zap,
      title: "Fast & Reliable",
      description: "Lightning-fast message delivery with 99.9% uptime"
    },
    {
      icon: Heart,
      title: "User Friendly",
      description: "Beautiful, intuitive interface designed for everyone"
    }
  ];

  return (
    <div className="min-h-screen bg-gradient-to-br from-emerald-50 via-teal-50 to-cyan-50">
      <Navbar />
      
      {/* Hero Section */}
      <div className="relative overflow-hidden pt-16">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-12 sm:py-16 lg:py-20">
          <div className="text-center relative">
            {/* Floating Chat Bubbles - Responsive positioning */}
            <div className="absolute inset-0 pointer-events-none hidden lg:block">
              <div className="absolute top-10 left-10 animate-bounce">
                <div className="bg-white/80 backdrop-blur-sm rounded-2xl p-3 shadow-lg">
                  <div className="flex items-center space-x-2">
                    <MessageCircle className="w-4 h-4 text-emerald-500" />
                    <span className="text-sm text-gray-600">Hey there! 👋</span>
                  </div>
                </div>
              </div>
              
              <div className="absolute top-32 right-16 animate-bounce delay-500">
                <div className="bg-gradient-to-r from-emerald-500 to-teal-500 rounded-2xl p-3 shadow-lg">
                  <div className="flex items-center space-x-2">
                    <Send className="w-4 h-4 text-white" />
                    <span className="text-sm text-white">Let's chat!</span>
                  </div>
                </div>
              </div>

              <div className="absolute bottom-20 left-20 animate-bounce delay-1000">
                <div className="bg-white/80 backdrop-blur-sm rounded-2xl p-3 shadow-lg">
                  <div className="flex items-center space-x-2">
                    <Smile className="w-4 h-4 text-teal-500" />
                    <span className="text-sm text-gray-600">😊 ❤️ 🚀</span>
                  </div>
                </div>
              </div>
            </div>

            <div className="relative z-10">
              <div className="inline-block mb-4">
                <span className="bg-gradient-to-r from-emerald-100 to-teal-100 text-emerald-700 px-3 py-1.5 sm:px-4 sm:py-2 rounded-full text-xs sm:text-sm font-medium">
                  ✨ The Future of Communication
                </span>
              </div>
              
              <h1 className="text-3xl sm:text-4xl md:text-5xl lg:text-6xl font-bold text-gray-900 mb-4 sm:mb-6 leading-tight">
                Connect with
                <span className="bg-gradient-to-r from-emerald-600 to-teal-600 bg-clip-text text-transparent block sm:inline">
                  {" "}Everyone
                </span>
                <br />
                <span className="text-2xl sm:text-3xl md:text-4xl text-gray-600 font-normal">
                  Everywhere
                </span>
              </h1>
              
              <p className="text-base sm:text-lg lg:text-xl text-gray-600 mb-6 sm:mb-8 max-w-3xl mx-auto leading-relaxed px-4 sm:px-0">
                The modern way to stay connected. Send messages, make calls, and share moments 
                with the people who matter most to you. Experience seamless communication like never before.
              </p>
              
              <div className="flex flex-col sm:flex-row gap-3 sm:gap-4 justify-center mb-6 sm:mb-8 px-4 sm:px-0">
                <Link to="/register" className="w-full sm:w-auto">
                  <Button size="lg" className="w-full sm:w-auto bg-gradient-to-r from-emerald-500 to-teal-500 hover:from-emerald-600 hover:to-teal-600 text-white px-6 sm:px-8 py-3 sm:py-4 text-base sm:text-lg shadow-xl hover:shadow-2xl transition-all duration-300 hover:-translate-y-1">
                    Get Started Free
                    <MessageCircle className="ml-2 w-4 h-4 sm:w-5 sm:h-5" />
                  </Button>
                </Link>
                <Link to="/login" className="w-full sm:w-auto">
                  <Button variant="outline" size="lg" className="w-full sm:w-auto border-2 border-emerald-200 text-emerald-700 hover:bg-emerald-50 hover:border-emerald-300 px-6 sm:px-8 py-3 sm:py-4 text-base sm:text-lg shadow-lg hover:shadow-xl transition-all duration-300">
                    Sign In
                    <span className="ml-2">→</span>
                  </Button>
                </Link>
              </div>

              {/* Demo buttons for loaders */}
              <div className="flex flex-col sm:flex-row gap-3 justify-center mb-6 px-4 sm:px-0">
                <Button 
                  variant="outline" 
                  onClick={handleGlobalLoaderDemo}
                  className="text-sm"
                >
                  Demo Global Loader
                </Button>
                <Link to="/maintenance">
                  <Button variant="outline" className="text-sm">
                    View Maintenance Page
                  </Button>
                </Link>
                <Link to="/banned">
                  <Button variant="outline" className="text-sm">
                    View Banned Page
                  </Button>
                </Link>
              </div>

              {/* Trust Indicators - Responsive layout */}
              <div className="flex flex-col sm:flex-row flex-wrap justify-center items-center gap-4 sm:gap-6 text-xs sm:text-sm text-gray-500 px-4 sm:px-0">
                <div className="flex items-center space-x-1">
                  <Shield className="w-3 h-3 sm:w-4 sm:h-4" />
                  <span>End-to-End Encrypted</span>
                </div>
                <div className="flex items-center space-x-1">
                  <Zap className="w-3 h-3 sm:w-4 sm:h-4" />
                  <span>Lightning Fast</span>
                </div>
                <div className="flex items-center space-x-1">
                  <Heart className="w-3 h-3 sm:w-4 sm:h-4" />
                  <span>10M+ Happy Users</span>
                </div>
              </div>
            </div>
          </div>
        </div>

        {/* Enhanced Background Decoration */}
        <div className="absolute inset-0 -z-10">
          <div className="absolute top-0 left-1/2 transform -translate-x-1/2 w-64 sm:w-96 h-64 sm:h-96 bg-gradient-to-r from-emerald-200 to-teal-200 rounded-full blur-3xl opacity-30 animate-pulse"></div>
          <div className="absolute bottom-0 right-0 w-48 sm:w-64 h-48 sm:h-64 bg-gradient-to-r from-cyan-200 to-blue-200 rounded-full blur-3xl opacity-20 animate-pulse delay-1000"></div>
          <div className="absolute top-1/2 left-0 w-24 sm:w-32 h-24 sm:h-32 bg-gradient-to-r from-purple-200 to-pink-200 rounded-full blur-2xl opacity-25 animate-pulse delay-500"></div>
        </div>
      </div>

      {/* Features Section */}
      <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-12 sm:py-16 lg:py-20" id="features">
        <div className="text-center mb-12 sm:mb-16">
          <h2 className="text-2xl sm:text-3xl md:text-4xl font-bold text-gray-900 mb-4 sm:mb-6">
            Why Choose Our Platform?
          </h2>
          <p className="text-base sm:text-lg text-gray-600 max-w-2xl mx-auto px-4 sm:px-0">
            Everything you need to stay connected, all in one beautiful app
          </p>
        </div>

        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-6 sm:gap-8">
          {features.map((feature, index) => (
            <div 
              key={index} 
              className="bg-white/60 backdrop-blur-sm rounded-2xl p-6 sm:p-8 shadow-xl hover:shadow-2xl transition-all duration-300 hover:-translate-y-1"
            >
              <div className="w-12 h-12 sm:w-16 sm:h-16 bg-gradient-to-r from-emerald-500 to-teal-500 rounded-2xl flex items-center justify-center mb-4 sm:mb-6">
                <feature.icon className="w-6 h-6 sm:w-8 sm:h-8 text-white" />
              </div>
              <h3 className="text-lg sm:text-xl font-semibold text-gray-900 mb-3 sm:mb-4">
                {feature.title}
              </h3>
              <p className="text-sm sm:text-base text-gray-600 leading-relaxed">
                {feature.description}
              </p>
            </div>
          ))}
        </div>
      </div>

      {/* Stats Section */}
      <div className="bg-white/40 backdrop-blur-sm py-12 sm:py-16 lg:py-20" id="about">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8">
          <div className="grid grid-cols-1 sm:grid-cols-3 gap-6 sm:gap-8 text-center">
            <div className="p-4">
              <div className="text-3xl sm:text-4xl font-bold text-emerald-600 mb-2">10M+</div>
              <div className="text-sm sm:text-base text-gray-600">Active Users</div>
            </div>
            <div className="p-4">
              <div className="text-3xl sm:text-4xl font-bold text-teal-600 mb-2">5B+</div>
              <div className="text-sm sm:text-base text-gray-600">Messages Sent</div>
            </div>
            <div className="p-4">
              <div className="text-3xl sm:text-4xl font-bold text-cyan-600 mb-2">99.9%</div>
              <div className="text-sm sm:text-base text-gray-600">Uptime</div>
            </div>
          </div>
        </div>
      </div>

      {/* Enhanced Contact Section */}
      <div className="relative py-12 sm:py-16 lg:py-20" id="contact">
        {/* Background with gradient overlay */}
        <div className="absolute inset-0 bg-gradient-to-br from-slate-50 via-emerald-50/30 to-teal-50/50"></div>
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
            <h2 className="text-2xl sm:text-3xl md:text-4xl font-bold text-gray-900 mb-4 sm:mb-6">
              Get in Touch
            </h2>
            <p className="text-base sm:text-lg text-gray-600 max-w-2xl mx-auto leading-relaxed px-4 sm:px-0">
              Have questions? We'd love to hear from you. Send us a message and we'll respond as soon as possible.
            </p>
          </div>

          <div className="grid grid-cols-1 xl:grid-cols-2 gap-8 lg:gap-12">
            {/* Contact Information */}
            <div className="space-y-6 sm:space-y-8">
              <div className="bg-white/70 backdrop-blur-sm rounded-3xl p-6 sm:p-8 shadow-xl border border-white/20">
                <h3 className="text-xl sm:text-2xl font-semibold text-gray-900 mb-6 sm:mb-8">Contact Information</h3>
                <div className="space-y-4 sm:space-y-6">
                  <div className="flex items-start space-x-4 group">
                    <div className="w-12 h-12 sm:w-14 sm:h-14 bg-gradient-to-r from-emerald-500 to-emerald-600 rounded-2xl flex items-center justify-center shadow-lg group-hover:shadow-xl transition-shadow duration-300">
                      <Mail className="w-5 h-5 sm:w-6 sm:h-6 text-white" />
                    </div>
                    <div className="flex-1 min-w-0">
                      <div className="font-semibold text-gray-900 text-sm sm:text-base">Email</div>
                      <div className="text-gray-600 text-sm sm:text-base break-all">hello@stylechat.com</div>
                    </div>
                  </div>
                  
                  <div className="flex items-start space-x-4 group">
                    <div className="w-12 h-12 sm:w-14 sm:h-14 bg-gradient-to-r from-teal-500 to-teal-600 rounded-2xl flex items-center justify-center shadow-lg group-hover:shadow-xl transition-shadow duration-300">
                      <Phone className="w-5 h-5 sm:w-6 sm:h-6 text-white" />
                    </div>
                    <div className="flex-1 min-w-0">
                      <div className="font-semibold text-gray-900 text-sm sm:text-base">Phone</div>
                      <div className="text-gray-600 text-sm sm:text-base">+1 (555) 123-4567</div>
                    </div>
                  </div>
                  
                  <div className="flex items-start space-x-4 group">
                    <div className="w-12 h-12 sm:w-14 sm:h-14 bg-gradient-to-r from-cyan-500 to-cyan-600 rounded-2xl flex items-center justify-center shadow-lg group-hover:shadow-xl transition-shadow duration-300">
                      <MapPin className="w-5 h-5 sm:w-6 sm:h-6 text-white" />
                    </div>
                    <div className="flex-1 min-w-0">
                      <div className="font-semibold text-gray-900 text-sm sm:text-base">Office</div>
                      <div className="text-gray-600 text-sm sm:text-base leading-relaxed">123 Tech Street, San Francisco, CA 94102</div>
                    </div>
                  </div>
                </div>
              </div>

              {/* Social Links */}
              <div className="bg-white/70 backdrop-blur-sm rounded-3xl p-6 sm:p-8 shadow-xl border border-white/20">
                <h4 className="text-lg sm:text-xl font-semibold text-gray-900 mb-4 sm:mb-6">Follow Us</h4>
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
            <div className="bg-white/80 backdrop-blur-sm rounded-3xl p-6 sm:p-8 shadow-2xl border border-white/20">
              <h3 className="text-xl sm:text-2xl font-semibold text-gray-900 mb-6 sm:mb-8">Send us a message</h3>
              <form className="space-y-4 sm:space-y-6" onSubmit={handleFormSubmit}>
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                  <div>
                    <label htmlFor="firstName" className="block text-sm font-semibold text-gray-700 mb-2">
                      First Name
                    </label>
                    <input
                      type="text"
                      id="firstName"
                      className="w-full px-4 py-3 sm:py-4 border border-gray-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-emerald-500 focus:border-transparent transition-all duration-300 bg-white/50 backdrop-blur-sm text-sm sm:text-base"
                      placeholder="John"
                    />
                  </div>
                  <div>
                    <label htmlFor="lastName" className="block text-sm font-semibold text-gray-700 mb-2">
                      Last Name
                    </label>
                    <input
                      type="text"
                      id="lastName"
                      className="w-full px-4 py-3 sm:py-4 border border-gray-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-emerald-500 focus:border-transparent transition-all duration-300 bg-white/50 backdrop-blur-sm text-sm sm:text-base"
                      placeholder="Doe"
                    />
                  </div>
                </div>
                
                <div>
                  <label htmlFor="email" className="block text-sm font-semibold text-gray-700 mb-2">
                    Email
                  </label>
                  <input
                    type="email"
                    id="email"
                    className="w-full px-4 py-3 sm:py-4 border border-gray-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-emerald-500 focus:border-transparent transition-all duration-300 bg-white/50 backdrop-blur-sm text-sm sm:text-base"
                    placeholder="john@example.com"
                  />
                </div>
                
                <div>
                  <label htmlFor="subject" className="block text-sm font-semibold text-gray-700 mb-2">
                    Subject
                  </label>
                  <input
                    type="text"
                    id="subject"
                    className="w-full px-4 py-3 sm:py-4 border border-gray-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-emerald-500 focus:border-transparent transition-all duration-300 bg-white/50 backdrop-blur-sm text-sm sm:text-base"
                    placeholder="How can we help?"
                  />
                </div>
                
                <div>
                  <label htmlFor="message" className="block text-sm font-semibold text-gray-700 mb-2">
                    Message
                  </label>
                  <textarea
                    id="message"
                    rows={5}
                    className="w-full px-4 py-3 sm:py-4 border border-gray-200 rounded-xl focus:outline-none focus:ring-2 focus:ring-emerald-500 focus:border-transparent transition-all duration-300 bg-white/50 backdrop-blur-sm resize-none text-sm sm:text-base"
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

      {/* CTA Section */}
      <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-12 sm:py-16 lg:py-20">
        <div className="bg-gradient-to-r from-emerald-500 to-teal-500 rounded-2xl sm:rounded-3xl p-8 sm:p-12 text-center text-white shadow-2xl">
          <h2 className="text-2xl sm:text-3xl md:text-4xl font-bold mb-4 sm:mb-6">
            Ready to Get Started?
          </h2>
          <p className="text-lg sm:text-xl mb-6 sm:mb-8 opacity-90 max-w-2xl mx-auto">
            Join millions of users who trust us with their conversations
          </p>
          <Link to="/register">
            <Button size="lg" className="bg-white text-emerald-600 hover:bg-gray-100 px-6 sm:px-8 py-3 text-base sm:text-lg font-semibold shadow-xl hover:shadow-2xl transition-all duration-300 hover:-translate-y-1">
              Create Your Account
            </Button>
          </Link>
        </div>
      </div>

      {/* Footer */}
      <footer className="bg-gray-900 text-white py-8 sm:py-12">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8">
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-6 sm:gap-8">
            <div className="col-span-1 sm:col-span-2 lg:col-span-1">
              <h3 className="text-lg font-semibold mb-4">StyleChat</h3>
              <p className="text-gray-400 text-sm sm:text-base leading-relaxed">
                The modern way to stay connected with friends and family.
              </p>
            </div>
            <div>
              <h4 className="font-semibold mb-4">Product</h4>
              <div className="space-y-2 text-gray-400 text-sm sm:text-base">
                <div>Features</div>
                <div>Security</div>
                <div>Pricing</div>
              </div>
            </div>
            <div>
              <h4 className="font-semibold mb-4">Company</h4>
              <div className="space-y-2 text-gray-400 text-sm sm:text-base">
                <div>About</div>
                <div>Careers</div>
                <div>Contact</div>
              </div>
            </div>
            <div>
              <h4 className="font-semibold mb-4">Legal</h4>
              <div className="space-y-2 text-gray-400 text-sm sm:text-base">
                <Link to="/privacy" className="block hover:text-white transition-colors">
                  Privacy Policy
                </Link>
                <Link to="/terms" className="block hover:text-white transition-colors">
                  Terms of Service
                </Link>
              </div>
            </div>
          </div>
          <div className="border-t border-gray-800 mt-6 sm:mt-8 pt-6 sm:pt-8 text-center text-gray-400 text-sm sm:text-base">
            <p>&copy; 2024 StyleChat. All rights reserved.</p>
          </div>
        </div>
      </footer>
    </div>
  );
};

export default Landing;
