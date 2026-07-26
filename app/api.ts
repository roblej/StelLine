import type { TimelineEvent } from './types';

const base = '/api/v1';

async function request<T>(path: string, options?: RequestInit): Promise<T> {
  const response = await fetch(`${base}${path}`, { ...options, headers: { 'Content-Type': 'application/json', ...options?.headers } });
  if (!response.ok) throw new Error((await response.text()) || `요청에 실패했습니다 (${response.status})`);
  return response.json();
}

export const getPublished = () => request<TimelineEvent[]>('/timeline-events');
export const getAdminEvents = () => request<TimelineEvent[]>('/admin/timeline-events');
export const updateEvent = (id: number, payload: object) => request<TimelineEvent>(`/admin/timeline-events/${id}`, { method: 'PUT', body: JSON.stringify(payload) });
export const publishEvent = (id: number, payload: object) => request<TimelineEvent>(`/admin/timeline-events/${id}/publish`, { method: 'POST', body: JSON.stringify(payload) });
export const rejectEvent = (id: number, version: number) => request<TimelineEvent>(`/admin/timeline-events/${id}/reject`, { method: 'POST', body: JSON.stringify({ version }) });
