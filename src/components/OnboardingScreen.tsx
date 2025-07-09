
import React from 'react';
import { MessageCircle, Users, Shield, Zap, ArrowRight, Sparkles } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { ActivePanel } from '@/pages/Index';

interface OnboardingScreenProps {
  onStartChat: () => void;
  onPanelChange: (panel: ActivePanel) => void;
}

export const OnboardingScreen: React.FC<OnboardingScreenProps> = ({ 
  onStartChat, 
  onPanelChange 
}) => {
  const features = [
    {
      icon: MessageCircle,
      title: 'Instant Messaging',
      description: 'Send messages instantly with real-time delivery status'
    },
    {
      icon: Users,
      title: 'Group Chats',
      description: 'Create group conversations with multiple participants'
    },
    {
      icon: Shield,
      title: 'Secure & Private',
      description: 'Your conversations are encrypted and completely private'
    },
    {
      icon: Zap,
      title: 'Lightning Fast',
      description: 'Experience blazing fast performance across all devices'
    }
  ];

  return (
    <div className="flex-1 flex items-center justify-center bg-gradient-to-br from-background via-muted/20 to-accent/20 dark:from-background dark:via-muted/10 dark:to-accent/10">
      <div className="max-w-2xl mx-auto px-8 text-center">
        {/* Welcome Header */}
        <div className="mb-12">
          <div className="relative inline-block mb-6">
            <div className="w-20 h-20 bg-gradient-to-br from-emerald-500 to-teal-600 rounded-2xl flex items-center justify-center shadow-2xl shadow-emerald-500/25 dark:shadow-emerald-500/20">
              <MessageCircle className="h-10 w-10 text-white" />
            </div>
            <div className="absolute -top-1 -right-1 w-6 h-6 bg-green-500 border-2 border-background rounded-full animate-pulse"></div>
            <Sparkles className="absolute -top-2 -left-2 h-5 w-5 text-emerald-400 animate-pulse" />
          </div>
          
          <h1 className="text-4xl font-bold text-foreground mb-4 bg-gradient-to-r from-emerald-600 to-teal-600 bg-clip-text text-transparent dark:from-emerald-400 dark:to-teal-400">
            Welcome to StyleChat
          </h1>
          <p className="text-xl text-muted-foreground leading-relaxed">
            Connect with friends, family, and colleagues in a beautiful, 
            secure messaging experience designed for the modern world.
          </p>
        </div>

        {/* Features Grid */}
        <div className="grid grid-cols-1 md:grid-cols-2 gap-6 mb-12">
          {features.map((feature, index) => (
            <div
              key={feature.title}
              className="p-6 bg-card border border-border rounded-xl hover:shadow-lg transition-all duration-300 hover:scale-105 dark:hover:shadow-emerald-500/10"
              style={{ animationDelay: `${index * 100}ms` }}
            >
              <div className="w-12 h-12 bg-gradient-to-br from-emerald-100 to-teal-100 dark:from-emerald-900/50 dark:to-teal-900/50 rounded-lg flex items-center justify-center mb-4 mx-auto">
                <feature.icon className="h-6 w-6 text-emerald-600 dark:text-emerald-400" />
              </div>
              <h3 className="font-semibold text-foreground mb-2">{feature.title}</h3>
              <p className="text-sm text-muted-foreground leading-relaxed">
                {feature.description}
              </p>
            </div>
          ))}
        </div>

        {/* Call to Action */}
        <div className="space-y-4">
          <Button
            onClick={onStartChat}
            size="lg"
            className="bg-gradient-to-r from-emerald-500 to-teal-500 hover:from-emerald-600 hover:to-teal-600 text-white px-8 py-3 rounded-xl shadow-lg hover:shadow-emerald-500/25 transition-all duration-300 group"
          >
            Start Your First Chat
            <ArrowRight className="ml-2 h-5 w-5 group-hover:translate-x-1 transition-transform" />
          </Button>
          
          <p className="text-sm text-muted-foreground">
            or{' '}
            <button
              onClick={() => onPanelChange('new-chat')}
              className="text-emerald-600 dark:text-emerald-400 hover:underline font-medium"
            >
              browse contacts
            </button>
            {' '}to get started
          </p>
        </div>

        {/* Bottom Stats */}
        <div className="mt-16 pt-8 border-t border-border">
          <div className="grid grid-cols-3 gap-8">
            <div>
              <div className="text-2xl font-bold text-emerald-600 dark:text-emerald-400">1M+</div>
              <div className="text-sm text-muted-foreground">Active Users</div>
            </div>
            <div>
              <div className="text-2xl font-bold text-emerald-600 dark:text-emerald-400">99.9%</div>
              <div className="text-sm text-muted-foreground">Uptime</div>
            </div>
            <div>
              <div className="text-2xl font-bold text-emerald-600 dark:text-emerald-400">24/7</div>
              <div className="text-sm text-muted-foreground">Support</div>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};
