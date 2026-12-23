import { request } from '../../shared/http';
import type { TimelineEvent } from '../../shared/types';

export type AdminAuthStatus = { authenticated: boolean };

export const loginAdmin = (password: string) => request<AdminAuthStatus>('/admin/auth/login', { method: 'POST', body: JSON.stringify({ password }) });
export const logoutAdmin = async () => { const response = await fetch('/api/v1/admin/auth/logout', { method: 'POST', credentials: 'include' }); if (!response.ok) throw new Error((await response.text()) || `요청에 실패했습니다 (${response.status})`); };
export const getAdminAuthStatus = () => request<AdminAuthStatus>('/admin/auth/me');
export const getAdminEvents = () => request<TimelineEvent[]>('/admin/timeline-events');
export const updateEvent = (id: number, payload: object) => request<TimelineEvent>(`/admin/timeline-events/${id}`, { method: 'PUT', body: JSON.stringify(payload) });
export const publishEvent = (id: number, payload: object) => request<TimelineEvent>(`/admin/timeline-events/${id}/publish`, { method: 'POST', body: JSON.stringify(payload) });
export const rejectEvent = (id: number, version: number) => request<TimelineEvent>(`/admin/timeline-events/${id}/reject`, { method: 'POST', body: JSON.stringify({ version }) });
