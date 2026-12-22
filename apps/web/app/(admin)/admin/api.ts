import { request } from '../../shared/http';
import type { TimelineEvent } from '../../shared/types';

export const getAdminEvents = () => request<TimelineEvent[]>('/admin/timeline-events');
export const updateEvent = (id: number, payload: object) => request<TimelineEvent>(`/admin/timeline-events/${id}`, { method: 'PUT', body: JSON.stringify(payload) });
export const publishEvent = (id: number, payload: object) => request<TimelineEvent>(`/admin/timeline-events/${id}/publish`, { method: 'POST', body: JSON.stringify(payload) });
export const rejectEvent = (id: number, version: number) => request<TimelineEvent>(`/admin/timeline-events/${id}/reject`, { method: 'POST', body: JSON.stringify({ version }) });
