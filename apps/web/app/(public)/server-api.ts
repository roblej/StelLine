import type { PublicTimelineEvent } from '../shared/types';

export async function getPublishedServer(): Promise<PublicTimelineEvent[] | null> {
  const backendUrl = process.env.BACKEND_URL ?? 'http://localhost:8080';
  try {
    const response = await fetch(`${backendUrl}/api/v1/timeline-events`, {
      cache: 'no-store',
      headers: { Accept: 'application/json' },
      signal: AbortSignal.timeout(4000),
    });
    if (!response.ok) return null;
    const data: unknown = await response.json();
    return Array.isArray(data) ? (data as PublicTimelineEvent[]) : null;
  } catch {
    return null;
  }
}
