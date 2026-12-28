import { request } from '../../shared/http';
import type { TimelineEvent } from '../../shared/types';

export type AdminAuthStatus = { authenticated: boolean };
export type AdminTimelineEventStatus = 'DRAFT' | 'PUBLISHED' | 'REJECTED';
export type AdminTimelineEventCounts = { total: number; draft: number; published: number; rejected: number };
export type AdminTimelineEventPage = {
  items: TimelineEvent[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  counts: AdminTimelineEventCounts;
};

export const loginAdmin = (password: string) => request<AdminAuthStatus>('/admin/auth/login', { method: 'POST', body: JSON.stringify({ password }) });
export const logoutAdmin = async () => { const response = await fetch('/api/v1/admin/auth/logout', { method: 'POST', credentials: 'include' }); if (!response.ok) throw new Error((await response.text()) || `요청에 실패했습니다 (${response.status})`); };
export const getAdminAuthStatus = () => request<AdminAuthStatus>('/admin/auth/me');
export const getAdminEvents = (params: { status: AdminTimelineEventStatus; page: number; size?: number }) => {
  const query = new URLSearchParams({
    status: params.status,
    page: String(params.page),
    size: String(params.size ?? 10),
  });
  return request<AdminTimelineEventPage>(`/admin/timeline-events?${query}`);
};
export const updateEvent = (id: number, payload: object) => request<TimelineEvent>(`/admin/timeline-events/${id}`, { method: 'PUT', body: JSON.stringify(payload) });
export const publishEvent = (id: number, payload: object) => request<TimelineEvent>(`/admin/timeline-events/${id}/publish`, { method: 'POST', body: JSON.stringify(payload) });
export const rejectEvent = (id: number, version: number) => request<TimelineEvent>(`/admin/timeline-events/${id}/reject`, { method: 'POST', body: JSON.stringify({ version }) });
