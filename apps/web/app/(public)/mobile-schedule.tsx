'use client';

import { memo, useMemo } from 'react';
import type { TimelineEvent } from '../shared/types';
import { categoryLabels } from '../shared/types';
import {
  categoryClass, weekdays, timeFormatter,
  seoulDayFromKey, utcDateKey, formatShortDay, eventSpanDays, mobileEventBadge,
  eventStart, eventEnd,
} from './schedule-utils';

type MobileScheduleProps = {
  events: TimelineEvent[];
  todayKey: string;
  view: 'calendar' | 'agenda';
  selectedDateKey: string;
  calYear: number;
  calMonth: number;
  selectedEventId: number | null;
  onSelectDate: (key: string) => void;
  onShiftMonth: (delta: number) => void;
  onSelectEvent: (event: TimelineEvent) => void;
};

type DatedEvent = {
  event: TimelineEvent;
  startKey: string;
  endKey: string;
};

function toDated(event: TimelineEvent): DatedEvent | null {
  const start = eventStart(event);
  const end = eventEnd(event);
  if (!start || !end) return null;
  if (Number.isNaN(start.getTime()) || Number.isNaN(end.getTime())) return null;
  const startKey = utcDateKey(start);
  const endKey = utcDateKey(end) < startKey ? startKey : utcDateKey(end);
  return { event, startKey, endKey };
}

function categoryLabel(event: TimelineEvent) {
  return event.category ? categoryLabels[event.category] : '미분류';
}

function categoryName(event: TimelineEvent) {
  return categoryClass[event.category ?? 'OTHER'];
}

function dayLabel(key: string) {
  const date = seoulDayFromKey(key);
  return `${formatShortDay(key)} (${weekdays[date.getUTCDay()]})`;
}

function periodLabel(event: TimelineEvent, startKey: string, endKey: string) {
  if (startKey === endKey) {
    if (event.allDay || !event.startsAt) return `${formatShortDay(startKey)} 종일`;
    return `${formatShortDay(startKey)} ${timeFormatter.format(new Date(event.startsAt))}`;
  }
  const span = eventSpanDays(seoulDayFromKey(startKey), seoulDayFromKey(endKey));
  return `${formatShortDay(startKey)} – ${formatShortDay(endKey)} (${span}일간)`;
}

function EventCard({
  event, startKey, endKey, todayKey, selected, onSelectEvent,
}: {
  event: TimelineEvent;
  startKey: string;
  endKey: string;
  todayKey: string;
  selected: boolean;
  onSelectEvent: (event: TimelineEvent) => void;
}) {
  const badge = mobileEventBadge(event, todayKey);
  return (
    <button
      type="button"
      className={`ev-card ${categoryName(event)}${selected ? ' selected' : ''}${badge.ended ? ' ended' : ''}`}
      onClick={() => onSelectEvent(event)}
      aria-label={`${categoryLabel(event)} ${event.displayTitle} ${periodLabel(event, startKey, endKey)}`}
    >
      <span className="ev-top">
        <span className="ev-pill">{categoryLabel(event)}</span>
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
  events, todayKey, view, selectedDateKey, calYear, calMonth, selectedEventId,
  onSelectDate, onShiftMonth, onSelectEvent,
}: MobileScheduleProps) {
  const dated = useMemo(
    () => events.map(toDated).filter((item): item is DatedEvent => item !== null),
    [events],
  );

  const calendarCells = useMemo(() => {
    const firstOfMonth = new Date(Date.UTC(calYear, calMonth, 1));
    const startDow = firstOfMonth.getUTCDay();
    const daysInMonth = new Date(Date.UTC(calYear, calMonth + 1, 0)).getUTCDate();
    const cellCount = Math.ceil((startDow + daysInMonth) / 7) * 7;
    const gridDays = Array.from({ length: cellCount }, (_, index) => new Date(Date.UTC(calYear, calMonth, 1 - startDow + index)));
    return gridDays.map(day => {
      const key = utcDateKey(day);
      const dow = day.getUTCDay();
      const outside = day.getUTCMonth() !== calMonth;
      const isToday = key === todayKey;
      const isSelected = key === selectedDateKey;
      const dayEvents = dated
        .filter(item => item.startKey <= key && item.endKey >= key)
        .sort((a, b) => a.startKey.localeCompare(b.startKey) || a.endKey.localeCompare(b.endKey));
      const multi = dayEvents.filter(item => item.startKey !== item.endKey);
      const single = dayEvents.filter(item => item.startKey === item.endKey);
      const bars = multi.slice(0, 2);
      const dots = single.slice(0, 3);
      const extra = (multi.length - bars.length) + (single.length - dots.length);
      return { day, key, dow, outside, isToday, isSelected, bars, dots, extra, count: dayEvents.length };
    });
  }, [dated, calYear, calMonth, selectedDateKey, todayKey]);

  const selectedDated = useMemo(
    () => dated
      .filter(item => item.startKey <= selectedDateKey && item.endKey >= selectedDateKey)
      .sort((a, b) => a.startKey.localeCompare(b.startKey) || a.endKey.localeCompare(b.endKey)),
    [dated, selectedDateKey],
  );

  const ongoing = useMemo(
    () => dated
      .filter(item => item.startKey !== item.endKey && item.startKey <= todayKey && item.endKey >= todayKey)
      .sort((a, b) => a.endKey.localeCompare(b.endKey) || a.startKey.localeCompare(b.startKey)),
    [dated, todayKey],
  );

  const { upcoming, agendaGroups } = useMemo(() => {
    const upcomingItems = dated
      .filter(item => item.endKey >= todayKey
        && !(item.startKey <= todayKey && item.endKey >= todayKey && item.startKey !== item.endKey))
      .sort((a, b) => a.startKey.localeCompare(b.startKey) || a.endKey.localeCompare(b.endKey));
    const groups: { key: string; items: DatedEvent[] }[] = [];
    for (const item of upcomingItems) {
      const last = groups.at(-1);
      if (last && last.key === item.startKey) last.items.push(item);
      else groups.push({ key: item.startKey, items: [item] });
    }
    return { upcoming: upcomingItems, agendaGroups: groups };
  }, [dated, todayKey]);

  const renderList = (items: DatedEvent[]) => (
    items.length === 0 ? (
      <div className="mobile-empty">이 날짜에는 일정이 없어요.</div>
    ) : (
      <div className="event-list">
        {items.map(({ event, startKey, endKey }) => (
          <EventCard
            key={event.id}
            event={event}
            startKey={startKey}
            endKey={endKey}
            todayKey={todayKey}
            selected={selectedEventId === event.id}
            onSelectEvent={onSelectEvent}
          />
        ))}
      </div>
    )
  );

  if (view === 'agenda') {
    return (
      <div className="mobile-schedule">
        <section className="mobile-section">
          <div className="mobile-sec-head">
            <h2 className="mobile-sec-title">✦ 지금 진행 중</h2>
            <span className="mobile-sec-count">{ongoing.length}</span>
          </div>
          {ongoing.length === 0 ? (
            <div className="mobile-empty compact">지금 진행 중인 기간 일정이 없어요.</div>
          ) : (
            <div className="ongoing-strip">
              {ongoing.map(({ event, startKey, endKey }) => {
                const badge = mobileEventBadge(event, todayKey);
                return (
                  <button
                    key={event.id}
                    type="button"
                    className={`ongoing-card ${categoryName(event)}${selectedEventId === event.id ? ' selected' : ''}`}
                    onClick={() => onSelectEvent(event)}
                    aria-label={`${categoryLabel(event)} ${event.displayTitle} ${periodLabel(event, startKey, endKey)}`}
                  >
                    <span className="ev-top">
                      <span className="ev-pill">{categoryLabel(event)}</span>
                      <span className="ev-dday">{badge.text}</span>
                    </span>
                    <span className="ev-title">{event.displayTitle}</span>
                    <span className="ev-meta">{periodLabel(event, startKey, endKey)}</span>
                  </button>
                );
              })}
            </div>
          )}
        </section>

        <section className="mobile-section">
          <div className="mobile-sec-head">
            <h2 className="mobile-sec-title">다가오는 일정</h2>
            <span className="mobile-sec-count">{upcoming.length}</span>
          </div>
          {agendaGroups.length === 0 ? (
            <div className="mobile-empty">다가오는 일정이 없어요.</div>
          ) : (
            <div className="agenda-list">
              {agendaGroups.map(group => (
                <div className="agenda-group" key={group.key} data-agenda-today={group.key === todayKey ? 'true' : undefined}>
                  <span className="agenda-dot" aria-hidden="true" />
                  <div className="agenda-date">
                    <span className="agenda-date-label">{dayLabel(group.key)}</span>
                    {group.key === todayKey && <span className="today-badge">오늘</span>}
                  </div>
                  {renderList(group.items)}
                </div>
              ))}
            </div>
          )}
        </section>
      </div>
    );
  }

  return (
    <div className="mobile-schedule">
      <section className="cal-card">
        <div className="cal-head">
          <div className="cal-month">
            <strong>{calYear}.{String(calMonth + 1).padStart(2, '0')}</strong>
            <span>{calMonth + 1}월</span>
          </div>
          <div className="cal-nav">
            <button type="button" className="cal-icon-btn" aria-label="이전 달" onClick={() => onShiftMonth(-1)}>‹</button>
            <button type="button" className="cal-icon-btn" aria-label="다음 달" onClick={() => onShiftMonth(1)}>›</button>
          </div>
        </div>
        <div className="cal-weekdays">
          {weekdays.map((weekday, index) => (
            <span key={weekday} className={`cal-dow${index === 0 ? ' sun' : ''}${index === 6 ? ' sat' : ''}`}>{weekday}</span>
          ))}
        </div>
        <div className="cal-grid">
          {calendarCells.map(({ day, key, dow, outside, isToday, isSelected, bars, dots, extra, count }) => {
            return (
              <button
                key={key}
                type="button"
                className={`cal-day${outside ? ' outside' : ''}${dow === 0 ? ' sun' : ''}${dow === 6 ? ' sat' : ''}${isToday ? ' today-cell' : ''}${isSelected ? ' selected' : ''}`}
                onClick={() => onSelectDate(key)}
                aria-current={isToday ? 'date' : undefined}
                aria-pressed={isSelected}
                aria-label={`${dayLabel(key)}${isToday ? ' 오늘' : ''} 일정 ${count}건`}
              >
                <span className={`cal-day-num${isToday ? ' today' : ''}${isSelected ? ' selected' : ''}`}>{day.getUTCDate()}</span>
                <span className="cal-bars">
                  {bars.map(({ event }) => (
                    <span key={event.id} className={`cal-mini-bar ${categoryName(event)}`} />
                  ))}
                </span>
                <span className="cal-dots">
                  {dots.map(({ event }) => (
                    <span key={event.id} className={`cal-dot ${categoryName(event)}`} />
                  ))}
                  {extra > 0 && <span className="cal-more">+{extra}</span>}
                </span>
              </button>
            );
          })}
        </div>
      </section>

      <section className="mobile-section">
        <div className="mobile-sec-head">
          <h2 className="mobile-sec-title">
            {dayLabel(selectedDateKey)}
            {selectedDateKey === todayKey && <span className="today-badge">오늘</span>}
          </h2>
          <span className="mobile-sec-count">{selectedDated.length}건</span>
        </div>
        {renderList(selectedDated)}
      </section>
    </div>
  );
}

export default memo(MobileSchedule);
