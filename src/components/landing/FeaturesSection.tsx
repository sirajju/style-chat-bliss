
import React from 'react';
import { MessageCircle, Video, Users, Shield, Zap, Heart } from 'lucide-react';

const FeaturesSection = () => {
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
    <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-12 sm:py-16 lg:py-20" id="features">
      <div className="text-center mb-12 sm:mb-16">
        <h2 className="text-2xl sm:text-3xl md:text-4xl font-bold text-gray-900 dark:text-foreground mb-4 sm:mb-6">
          Why Choose Our Platform?
        </h2>
        <p className="text-base sm:text-lg text-gray-600 dark:text-muted-foreground max-w-2xl mx-auto px-4 sm:px-0">
          Everything you need to stay connected, all in one beautiful app
        </p>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-6 sm:gap-8">
        {features.map((feature, index) => (
          <div 
            key={index} 
            className="bg-white/60 dark:bg-card backdrop-blur-sm rounded-2xl p-6 sm:p-8 shadow-xl hover:shadow-2xl transition-all duration-300 hover:-translate-y-1"
          >
            <div className="w-12 h-12 sm:w-16 sm:h-16 bg-gradient-to-r from-emerald-500 to-teal-500 rounded-2xl flex items-center justify-center mb-4 sm:mb-6">
              <feature.icon className="w-6 h-6 sm:w-8 sm:h-8 text-white" />
            </div>
            <h3 className="text-lg sm:text-xl font-semibold text-gray-900 dark:text-foreground mb-3 sm:mb-4">
              {feature.title}
            </h3>
            <p className="text-sm sm:text-base text-gray-600 dark:text-muted-foreground leading-relaxed">
              {feature.description}
            </p>
          </div>
        ))}
      </div>
    </div>
  );
};

export default FeaturesSection;
