import { request } from '../shared/http';
import type { TimelineEvent } from '../shared/types';

export const getPublished = () => request<TimelineEvent[]>('/timeline-events');
