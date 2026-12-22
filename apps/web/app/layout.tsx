import type { Metadata } from 'next';
import './globals.css';

export const metadata: Metadata = {
  title: 'StelLine · Stellive Timeline',
  description: '스텔라이브의 소식과 일정을 한눈에 보는 팬 타임라인'
};

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return <html lang="ko"><body>{children}</body></html>;
}
