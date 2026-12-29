import type { Category, PublicTimelineEvent } from '../shared/types';
import { categoryLabels } from '../shared/types';

export const DAY = 86_400_000;
export const KST_OFFSET_MS = 9 * 60 * 60 * 1000;

export const categoryClass: Record<Category, string> = {
  GOODS_SALE: 'goods', OFFLINE_EVENT: 'offline', MUSIC_RELEASE: 'music', TICKET: 'ticket', APPLICATION: 'application',
  ONLINE_EVENT: 'online', BROADCAST: 'broadcast', COLLABORATION: 'collaboration', ANNOUNCEMENT: 'announcement', OTHER: 'other'
};
export const categoryOrder = Object.keys(categoryLabels) as Category[];
export const weekdays = ['일', '월', '화', '수', '목', '금', '토'];
export const timeFormatter = new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', hour: '2-digit', minute: '2-digit', hour12: false });
const seoulDayFormatter = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit' });

export function seoulDayKey(value: Date | string): string {
  const date = typeof value === 'string' ? new Date(value) : value;
  return Number.isNaN(date.getTime()) ? '' : seoulDayFormatter.format(date);
}

export function seoulDay(value: Date | string): Date {
  const [year, month, day] = seoulDayKey(value).split('-').map(Number);
  return new Date(Date.UTC(year, month - 1, day));
}

export function todaySeoul(): Date {
  return seoulDay(new Date());
}

export function addDays(value: Date, days: number): Date {
  const result = new Date(value);
  result.setUTCDate(result.getUTCDate() + days);
  return result;
}

export function dayDistance(from: Date, to: Date): number {
  return Math.round((seoulDay(to).getTime() - seoulDay(from).getTime()) / DAY);
}

export function eventStart(event: PublicTimelineEvent): Date | null {
  return event.startsAt ? seoulDay(event.startsAt) : null;
}

export function eventEnd(event: PublicTimelineEvent): Date | null {
  return event.endsAt ? seoulDay(event.endsAt) : eventStart(event);
}

export function ddayLabel(startIdx: number, endIdx: number, todayIdx: number): string {
  if (todayIdx >= startIdx && todayIdx <= endIdx) {
    const left = endIdx - todayIdx;
    return left === 0 ? '오늘' : `진행중 · D-${left}`;
  }
  if (todayIdx < startIdx) return `D-${startIdx - todayIdx}`;
  return '종료';
}

/* Mobile helpers — all date math stays in UTC / Asia-Seoul to avoid local drift. */

export function seoulDayFromKey(key: string): Date {
  const [year, month, day] = key.split('-').map(Number);
  return new Date(Date.UTC(year, month - 1, day));
}

export function utcDateKey(date: Date): string {
  return `${date.getUTCFullYear()}-${String(date.getUTCMonth() + 1).padStart(2, '0')}-${String(date.getUTCDate()).padStart(2, '0')}`;
}

export function formatShortDay(key: string): string {
  const [, month, day] = key.split('-');
  return `${month}.${day}`;
}

export function eventSpanDays(start: Date, end: Date): number {
  return Math.max(1, dayDistance(start, end) + 1);
}

export function mobileEventBadge(event: PublicTimelineEvent, todayKey: string): { text: string; ended: boolean } {
  const start = eventStart(event);
  const end = eventEnd(event);
  if (!start || !end) return { text: '날짜 미정', ended: false };
  const today = seoulDayFromKey(todayKey);
  const startKey = utcDateKey(start);
  const endKey = utcDateKey(end);
  if (endKey < todayKey) return { text: '종료', ended: true };
  if (startKey <= todayKey && todayKey <= endKey) {
    if (startKey === endKey && endKey === todayKey && !event.allDay && event.startsAt) {
      return { text: timeFormatter.format(new Date(event.startsAt)), ended: false };
    }
    const left = dayDistance(today, end);
    return { text: left === 0 ? '오늘' : `진행중 · D-${left}`, ended: false };
  }
  return { text: `D-${dayDistance(today, start)}`, ended: false };
}
