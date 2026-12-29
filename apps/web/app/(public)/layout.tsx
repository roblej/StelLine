import type { Metadata } from 'next';
import './public.css';

export const metadata: Metadata = {
  title: 'StelLine · Stellive Timeline',
  description: '스텔라이브의 소식과 일정을 한눈에 보는 팬 타임라인',
  appleWebApp: {
    capable: true,
    title: 'StelLine',
    statusBarStyle: 'default',
  },
  icons: {
    icon: [{ url: '/icon.svg', type: 'image/svg+xml' }],
    apple: [{ url: '/apple-touch-icon.png', sizes: '180x180', type: 'image/png' }],
  },
};

export default function PublicLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return children;
}
