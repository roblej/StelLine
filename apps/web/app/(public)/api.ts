import { request } from '../shared/http';
import type { PublicTimelineEvent } from '../shared/types';

export const getPublished = () => request<PublicTimelineEvent[]>('/timeline-events');
