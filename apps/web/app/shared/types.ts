export type Status = 'DRAFT' | 'PUBLISHED' | 'REJECTED' | 'HIDDEN' | 'CANCELLED';
export type Category = 'GOODS_SALE' | 'OFFLINE_EVENT' | 'MUSIC_RELEASE' | 'TICKET' | 'APPLICATION' | 'ONLINE_EVENT' | 'BROADCAST' | 'COLLABORATION' | 'ANNOUNCEMENT' | 'OTHER';

export type TimelineEvent = {
  id: number; articleId: number; sourceUrl: string; sourceTitle: string; sourceDescription: string | null;
  sourcePublishedAt: string | null; authorName: string | null; displayTitle: string; description: string | null;
  category: Category | null; startsAt: string | null; endsAt: string | null; allDay: boolean; location: string | null;
  salesChannel: string | null; status: Status; publishedAt: string | null; createdAt: string; updatedAt: string; version: number;
};

export type PublicTimelineEvent = {
  id: number; sourceUrl: string; displayTitle: string; description: string | null;
  category: Category | null; startsAt: string | null; endsAt: string | null; allDay: boolean;
  location: string | null; salesChannel: string | null; publishedAt: string | null;
};

export const categoryLabels: Record<Category, string> = {
  GOODS_SALE: '굿즈 · 판매', OFFLINE_EVENT: '오프라인', MUSIC_RELEASE: '음원 발매', TICKET: '티켓', APPLICATION: '신청',
  ONLINE_EVENT: '온라인', BROADCAST: '방송', COLLABORATION: '콜라보', ANNOUNCEMENT: '공지', OTHER: '기타'
};
