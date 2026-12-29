'use client';

import { memo, useMemo, useState } from 'react';
import type { PublicTimelineEvent } from '../shared/types';
import { categoryLabels } from '../shared/types';
import {
  categoryClass, weekdays, timeFormatter,
  seoulDayFromKey, utcDateKey, formatShortDay, eventSpanDays, mobileEventBadge,
  eventStart, eventEnd, dayDistance,
} from './schedule-utils';

type MobileScheduleProps = {
  events: PublicTimelineEvent[];
  todayKey: string;
  selectedEventId: number | null;
  onSelectEvent: (event: PublicTimelineEvent) => void;
};

type DatedEvent = {
  event: PublicTimelineEvent;
  startKey: string;
  endKey: string;
};

type TimelineKind = 'open' | 'single' | 'closing';

type TimelineEntry = {
  dateKey: string;
  kind: TimelineKind;
  item: DatedEvent;
};

function toDated(event: PublicTimelineEvent): DatedEvent | null {
  const start = eventStart(event);
  const end = eventEnd(event);
  if (!start || !end) return null;
  if (Number.isNaN(start.getTime()) || Number.isNaN(end.getTime())) return null;
  const startKey = utcDateKey(start);
  const endKey = utcDateKey(end) < startKey ? startKey : utcDateKey(end);
  return { event, startKey, endKey };
}

function categoryLabel(event: PublicTimelineEvent) {
  return event.category ? categoryLabels[event.category] : '미분류';
}

function categoryName(event: PublicTimelineEvent) {
  return categoryClass[event.category ?? 'OTHER'];
}

function dayLabel(key: string) {
  const date = seoulDayFromKey(key);
  return `${formatShortDay(key)} (${weekdays[date.getUTCDay()]})`;
}

function periodLabel(event: PublicTimelineEvent, startKey: string, endKey: string) {
  if (startKey === endKey) {
    if (event.allDay || !event.startsAt) return `${formatShortDay(startKey)} 종일`;
    return `${formatShortDay(startKey)} ${timeFormatter.format(new Date(event.startsAt))}`;
  }
  const span = eventSpanDays(seoulDayFromKey(startKey), seoulDayFromKey(endKey));
  return `${formatShortDay(startKey)} – ${formatShortDay(endKey)} (${span}일간)`;
}

function EventCard({
  event, startKey, endKey, todayKey, selected, kind, onSelectEvent,
}: {
  event: PublicTimelineEvent;
  startKey: string;
  endKey: string;
  todayKey: string;
  selected: boolean;
  kind: TimelineKind;
  onSelectEvent: (event: PublicTimelineEvent) => void;
}) {
  const badge = mobileEventBadge(event, todayKey);
  return (
    <button
      type="button"
      className={`ev-card ${categoryName(event)}${selected ? ' selected' : ''}${kind === 'closing' ? ' closing' : ''}`}
      onClick={() => onSelectEvent(event)}
      aria-label={`${categoryLabel(event)} ${event.displayTitle} ${periodLabel(event, startKey, endKey)}`}
    >
      <span className="ev-top">
        <span className="ev-badges">
          <span className="ev-pill">{categoryLabel(event)}</span>
          {kind === 'open' && <span className="kind-chip open">오픈</span>}
          {kind === 'closing' && <span className="kind-chip closing">마감</span>}
        </span>
        <span className={`ev-dday${badge.ended ? ' ended' : ''}`}>{badge.text}</span>
      </span>
      <span className="ev-title">{event.displayTitle}</span>
      <span className="ev-meta">{periodLabel(event, startKey, endKey)}</span>
      {(event.location || event.salesChannel) && (
        <span className="ev-meta ev-place">
          {event.location && <span>📍 {event.location}</span>}
          {event.salesChannel && <span>🛍 {event.salesChannel}</span>}
        </span>
      )}
    </button>
  );
}

function MobileSchedule({
  events, todayKey, selectedEventId, onSelectEvent,
}: MobileScheduleProps) {
  const [showAllOngoing, setShowAllOngoing] = useState(false);
  const [showClosing, setShowClosing] = useState(true);

  const today = useMemo(() => seoulDayFromKey(todayKey), [todayKey]);

  const dated = useMemo(
    () => events.map(toDated).filter((item): item is DatedEvent => item !== null),
    [events],
  );

  const ongoing = useMemo(
    () => dated
      .filter(item => item.startKey !== item.endKey && item.startKey <= todayKey && item.endKey >= todayKey)
      .sort((a, b) =>
        a.endKey.localeCompare(b.endKey)
        || a.startKey.localeCompare(b.startKey)
        || a.event.id - b.event.id),
    [dated, todayKey],
  );

  const visibleOngoing = showAllOngoing ? ongoing : ongoing.slice(0, 3);

  const timelineGroups = useMemo(() => {
    const entries: TimelineEntry[] = [];
    for (const item of dated) {
      if (item.startKey >= todayKey) {
        entries.push({ dateKey: item.startKey, kind: item.startKey !== item.endKey ? 'open' : 'single', item });
      }
    }
    if (showClosing) {
      for (const item of dated) {
        if (item.startKey !== item.endKey && item.endKey >= todayKey) {
          entries.push({ dateKey: item.endKey, kind: 'closing', item });
        }
      }
    }
    entries.sort((a, b) =>
      a.dateKey.localeCompare(b.dateKey)
      || (a.kind === 'closing' ? 0 : 1) - (b.kind === 'closing' ? 0 : 1)
      || a.item.startKey.localeCompare(b.item.startKey)
      || a.item.event.id - b.item.event.id);
    const groups: { key: string; entries: TimelineEntry[] }[] = [];
    for (const entry of entries) {
      const last = groups.at(-1);
      if (last && last.key === entry.dateKey) last.entries.push(entry);
      else groups.push({ key: entry.dateKey, entries: [entry] });
    }
    return groups;
  }, [dated, todayKey, showClosing]);

  const entryCount = useMemo(
    () => timelineGroups.reduce((total, group) => total + group.entries.length, 0),
    [timelineGroups],
  );

  return (
    <div className="mobile-schedule">
      <section className="mobile-section">
        <div className="mobile-sec-head">
          <div className="mobile-sec-title-wrap">
            <h2 className="mobile-sec-title">✦ 지금 진행 중</h2>
            <span className="mobile-sec-count">{ongoing.length}</span>
          </div>
          <span className="mobile-sec-sub">마감 임박순</span>
        </div>
        {ongoing.length === 0 ? (
          <div className="mobile-empty compact">지금 진행 중인 기간 일정이 없어요.</div>
        ) : (
          <div className="ongoing-box">
            {visibleOngoing.map(({ event, startKey, endKey }) => {
              const start = seoulDayFromKey(startKey);
              const end = seoulDayFromKey(endKey);
              const left = dayDistance(today, end);
              const total = eventSpanDays(start, end);
              const elapsed = Math.max(1, dayDistance(start, today) + 1);
              const pct = Math.min(100, Math.max(6, Math.round((elapsed / total) * 100)));
              return (
                <button
                  key={event.id}
                  type="button"
                  className={`ongoing-row ${categoryName(event)}${selectedEventId === event.id ? ' selected' : ''}`}
                  onClick={() => onSelectEvent(event)}
                  aria-label={`${categoryLabel(event)} ${event.displayTitle} ${periodLabel(event, startKey, endKey)}`}
                >
                  <span className="ongoing-top">
                    <span className="ongoing-left">
                      <span className="ev-pill">{categoryLabel(event)}</span>
                      <span className="ongoing-title">{event.displayTitle}</span>
                    </span>
                    <span className={`ev-dday${left <= 2 ? ' urgent' : ''}`}>
                      {left === 0 ? '오늘 마감' : `D-${left}`}
                    </span>
                  </span>
                  <span className="ongoing-progress">
                    <span className="ongoing-progress-track">
                      <span className="ongoing-progress-fill" style={{ width: `${pct}%` }} />
                    </span>
                    <span className="ongoing-progress-meta">
                      {`${formatShortDay(startKey)}~${formatShortDay(endKey)}`}
                    </span>
                  </span>
                </button>
              );
            })}
            {ongoing.length > 3 && (
              <button
                type="button"
                className="ongoing-expand-btn"
                aria-expanded={showAllOngoing}
                onClick={() => setShowAllOngoing(open => !open)}
              >
                {showAllOngoing ? '접기 ▴' : `진행 중 ${ongoing.length - 3}건 더보기 ▾`}
              </button>
            )}
          </div>
        )}
      </section>

      <section className="mobile-section">
        <div className="mobile-sec-head">
          <div className="mobile-sec-title-wrap">
            <h2 className="mobile-sec-title">다가오는 타임라인</h2>
            <span className="mobile-sec-count">{entryCount}</span>
          </div>
          <label className="closing-toggle">
            <input
              type="checkbox"
              checked={showClosing}
              onChange={event => setShowClosing(event.target.checked)}
            />
            <span>마감일 표시</span>
          </label>
        </div>
        {timelineGroups.length === 0 ? (
          <div className="mobile-empty">다가오는 일정이 없어요.</div>
        ) : (
          <div className="agenda-list">
            {timelineGroups.map(group => {
              const isToday = group.key === todayKey;
              const rel = isToday ? null : `D-${dayDistance(today, seoulDayFromKey(group.key))}`;
              return (
                <div
                  className="agenda-group"
                  key={group.key}
                  data-agenda-today={isToday ? 'true' : undefined}
                >
                  <span className="agenda-dot" aria-hidden="true" />
                  <div className="agenda-date">
                    <span className="agenda-date-label">{dayLabel(group.key)}</span>
                    {isToday
                      ? <span className="today-badge">오늘</span>
                      : rel && <span className="agenda-rel">{rel}</span>}
                  </div>
                  <div className="event-list">
                    {group.entries.map(({ kind, item: { event, startKey, endKey } }) => (
                      <EventCard
                        key={`${kind}-${event.id}`}
                        event={event}
                        startKey={startKey}
                        endKey={endKey}
                        todayKey={todayKey}
                        selected={selectedEventId === event.id}
                        kind={kind}
                        onSelectEvent={onSelectEvent}
                      />
                    ))}
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </section>
    </div>
  );
}

export default memo(MobileSchedule);
