'use client';

import { useEffect } from 'react';

const PRETENDARD_LINK_ID = 'pretendard-variable-stylesheet';
const PRETENDARD_HREF = 'https://cdn.jsdelivr.net/gh/orioncactus/pretendard@v1.3.9/dist/web/variable/pretendardvariable-dynamic-subset.min.css';

export default function PretendardLoader() {
  useEffect(() => {
    if (document.getElementById(PRETENDARD_LINK_ID)) return;
    const link = document.createElement('link');
    link.id = PRETENDARD_LINK_ID;
    link.rel = 'stylesheet';
    link.href = PRETENDARD_HREF;
    document.head.appendChild(link);
  }, []);

  return null;
}
