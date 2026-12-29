import type { Viewport } from 'next';
import './globals.css';

export const viewport: Viewport = { themeColor: '#f6f9ff' };

export default function RootLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  return <html lang="ko"><body>{children}</body></html>;
}
