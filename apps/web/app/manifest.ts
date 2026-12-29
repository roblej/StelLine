import type { MetadataRoute } from 'next';

export default function manifest(): MetadataRoute.Manifest {
  return {
    name: 'StelLine · Stellive Timeline',
    short_name: 'StelLine',
    description: '스텔라이브의 소식과 일정을 한눈에 보는 팬 타임라인',
    start_url: '/',
    scope: '/',
    display: 'standalone',
    lang: 'ko',
    background_color: '#f6f9ff',
    theme_color: '#f6f9ff',
    icons: [
      { src: '/icons/icon-192.png', sizes: '192x192', type: 'image/png', purpose: 'any' },
      { src: '/icons/icon-512.png', sizes: '512x512', type: 'image/png', purpose: 'any' },
      { src: '/icons/icon-maskable-512.png', sizes: '512x512', type: 'image/png', purpose: 'maskable' },
    ],
  };
}
