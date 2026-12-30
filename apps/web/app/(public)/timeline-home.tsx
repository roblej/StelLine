'use client';

import { useCallback, useEffect, useMemo, useRef, useState, type CSSProperties, type PointerEvent as ReactPointerEvent } from 'react';
import { getPublished } from './api';
import { formatDate } from '../shared/format';
import type { Category, PublicTimelineEvent } from '../shared/types';
import { categoryLabels } from '../shared/types';
import MobileSchedule from './mobile-schedule';
import {
  KST_OFFSET_MS, addDays, categoryClass, categoryOrder, dayDistance, ddayLabel,
  eventEnd, eventStart, seoulDayKey, timeFormatter, todaySeoul, weekdays,
} from './schedule-utils';

const MINIMUM_DAYS = 90;
const MAXIMUM_RANGE_DAYS = 365;
const MAX_RANGE_OFFSET_DAYS = 180;
const DAY_WIDTH = 58;
const MAX_TAILED_DAYS = 3;
const REFRESH_COOLDOWN_MS = 5000;
const LOAD_ERROR_MESSAGE = '타임라인을 불러오지 못했습니다. 서버가 실행 중인지 확인해 주세요.';

type HoverRange = { start: number; end: number };
type PlacedEvent = {
  event: PublicTimelineEvent;
  className: string;
  label: string;
  startIdx: number;
  endIdx: number;
  spanDays: number;
  meta: string;
  tailed: boolean;
  truncated: boolean;
  expandWidth: number;
  visualEnd: number;
};
type DragState = { pointerId: number; startX: number; startScroll: number; moved: boolean; captured: boolean };

function monthKey(day: Date) { return `${day.getUTCFullYear()}.${String(day.getUTCMonth() + 1).padStart(2, '0')}`; }

function initialRange(events: PublicTimelineEvent[]) {
  const dated = events.flatMap(event => [eventStart(event), eventEnd(event)]).filter((date): date is Date => date !== null).sort((a, b) => a.getTime() - b.getTime());
  const today = todaySeoul();
  if (!dated.length) return { start: addDays(today, -45), days: MINIMUM_DAYS };
  const earliestAllowed = addDays(today, -MAX_RANGE_OFFSET_DAYS);
  const latestAllowed = addDays(today, MAX_RANGE_OFFSET_DAYS);
  const rawStart = new Date(Math.min(addDays(dated[0], -21).getTime(), addDays(today, -45).getTime()));
  const rawEnd = new Date(Math.max(addDays(dated.at(-1)!, 21).getTime(), addDays(today, 45).getTime()));
  const start = new Date(Math.max(rawStart.getTime(), earliestAllowed.getTime()));
  const end = new Date(Math.min(rawEnd.getTime(), latestAllowed.getTime()));
  const days = Math.min(MAXIMUM_RANGE_DAYS, Math.max(MINIMUM_DAYS, dayDistance(start, end) + 1));
  return { start, days };
}

function estimateTextPx(text: string, widePx: number, narrowPx: number, spacePx: number): number {
  let total = 0;
  for (const ch of text) {
    if (/\s/.test(ch)) total += spacePx;
    else if (/^[\x21-\x7E]$/.test(ch)) total += narrowPx;
    else total += widePx;
  }
  return total;
}

function estimateContentPx(label: string, title: string, meta: string) {
  const labelPx = estimateTextPx(label, 10.2, 6.4, 3.2) + 16;
  const titlePx = estimateTextPx(title, 12.0, 7.5, 3.6);
  const metaPx = estimateTextPx(meta, 10.5, 6.6, 3.5);
  return labelPx + titlePx + metaPx + 48;
}

function placeEvents(events: PublicTimelineEvent[], viewStart: Date, dayCount: number, todayIdx: number): PlacedEvent[] {
  return events.flatMap(event => {
    const rawStart = eventStart(event);
    const rawEnd = eventEnd(event);
    if (!rawStart || !rawEnd) return [];
    const startIdx = Math.max(0, dayDistance(viewStart, rawStart));
    const endIdx = Math.min(dayCount - 1, dayDistance(viewStart, rawEnd));
    if (endIdx < startIdx) return [];
    const spanDays = endIdx - startIdx + 1;
    const category = event.category ?? 'OTHER';
    const label = event.category ? categoryLabels[event.category] : '미분류';
    const meta = spanDays === 1 && !event.allDay && event.startsAt
      ? timeFormatter.format(new Date(event.startsAt))
      : ddayLabel(startIdx, endIdx, todayIdx);
    const barWidth = spanDays * DAY_WIDTH - 12;
    const contentPx = estimateContentPx(label, event.displayTitle, meta);
    const overflows = contentPx > barWidth;
    const tailed = spanDays <= MAX_TAILED_DAYS && overflows;
    const truncated = !tailed && overflows;
    const expandWidth = truncated ? Math.min(560, Math.max(barWidth, Math.ceil(contentPx) + 20)) : barWidth;
    let visualEnd = endIdx;
    if (tailed) {
      const catPx = spanDays === 1 ? estimateTextPx(label, 10.2, 6.4, 3.2) + 24 : 0;
      const tailPx = catPx + estimateTextPx(event.displayTitle, 12.0, 7.5, 3.6) + estimateTextPx(meta, 10.5, 6.6, 3.5) + 56;
      const totalPx = spanDays * DAY_WIDTH + tailPx;
      visualEnd = startIdx + Math.max(spanDays, Math.ceil(totalPx / DAY_WIDTH)) - 1;
    }
    return [{ event, className: categoryClass[category], label, startIdx, endIdx, spanDays, meta, tailed, truncated, expandWidth, visualEnd }];
  });
}

function buildLanes(items: PlacedEvent[]) {
  const ordered = [...items].sort((left, right) => left.startIdx - right.startIdx || right.visualEnd - left.visualEnd);
  const lanes: PlacedEvent[][] = [];
  for (const item of ordered) {
    const lane = lanes.find(candidate => candidate[candidate.length - 1].visualEnd < item.startIdx);
    if (lane) lane.push(item);
    else lanes.push([item]);
  }
  return lanes;
}

export default function TimelineHome({ initialEvents = null }: { initialEvents?: PublicTimelineEvent[] | null }) {
  const hasInitialData = Array.isArray(initialEvents);
  const seedEvents: PublicTimelineEvent[] = hasInitialData ? initialEvents : [];
  const [events, setEvents] = useState<PublicTimelineEvent[]>(() => (hasInitialData ? seedEvents : []));
  const [range, setRange] = useState(() => (hasInitialData ? initialRange(seedEvents) : { start: addDays(todaySeoul(), -45), days: MINIMUM_DAYS }));
  const [todayDate, setTodayDate] = useState<Date>(() => todaySeoul());
  const [selected, setSelected] = useState<PublicTimelineEvent | null>(null);
  const [activeCategory, setActiveCategory] = useState<'ALL' | Category>('ALL');
  const [hoveredRange, setHoveredRange] = useState<HoverRange | null>(null);
  const [loading, setLoading] = useState(!hasInitialData);
  const [error, setError] = useState('');
  const scrollRef = useRef<HTMLDivElement>(null);
  const rangeRef = useRef(range);
  const dragRef = useRef<DragState | null>(null);
  const suppressBarClickRef = useRef(false);
  const hasInitialDesktopScrollRef = useRef(false);
  const eventsRef = useRef<PublicTimelineEvent[]>(hasInitialData ? seedEvents : []);
  const inFlightRef = useRef(false);
  const lastFetchedAtRef = useRef(0);
  const requestIdRef = useRef(0);

  const fetchEvents = useCallback((initial: boolean) => {
    if (inFlightRef.current) return;
    const now = Date.now();
    if (!initial && now - lastFetchedAtRef.current < REFRESH_COOLDOWN_MS) return;
    inFlightRef.current = true;
    lastFetchedAtRef.current = now;
    const requestId = ++requestIdRef.current;
    getPublished()
      .then(result => {
        if (requestId !== requestIdRef.current) return;
        const previousEvents = eventsRef.current;
        const nextRange = initialRange(result);
        if (initial || previousEvents.length === 0) {
          rangeRef.current = nextRange;
          setRange(nextRange);
        } else {
          const previousRange = rangeRef.current;
          const previousEnd = addDays(previousRange.start, previousRange.days - 1);
          const nextEnd = addDays(nextRange.start, nextRange.days - 1);
          const mergedStart = new Date(Math.min(previousRange.start.getTime(), nextRange.start.getTime()));
          const mergedEnd = new Date(Math.max(previousEnd.getTime(), nextEnd.getTime()));
          const mergedDays = Math.max(previousRange.days, dayDistance(mergedStart, mergedEnd) + 1);
          const prependedDays = Math.max(0, dayDistance(mergedStart, previousRange.start));
          if (mergedStart.getTime() !== previousRange.start.getTime() || mergedDays !== previousRange.days) {
            const mergedRange = { start: mergedStart, days: mergedDays };
            rangeRef.current = mergedRange;
            setRange(mergedRange);
          }
          if (prependedDays > 0) {
            requestAnimationFrame(() => {
              if (scrollRef.current) scrollRef.current.scrollLeft += prependedDays * DAY_WIDTH;
            });
          }
        }
        eventsRef.current = result;
        setEvents(result);
        setError('');
        setSelected(previous => (previous ? (result.find(event => event.id === previous.id) ?? null) : null));
        setActiveCategory(current => {
          if (current === 'ALL') return current;
          return result.some(event => (event.category ?? 'OTHER') === current) ? current : 'ALL';
        });
      })
      .catch(() => {
        if (requestId !== requestIdRef.current) return;
        if (initial || eventsRef.current.length === 0) setError(LOAD_ERROR_MESSAGE);
      })
      .finally(() => {
        if (requestId !== requestIdRef.current) return;
        inFlightRef.current = false;
        if (initial) setLoading(false);
      });
  }, []);

  useEffect(() => {
    rangeRef.current = range;
  }, [range]);

  useEffect(() => {
    if (hasInitialData) {
      lastFetchedAtRef.current = Date.now();
    } else {
      fetchEvents(true);
    }
    const onVisibilityChange = () => { if (document.visibilityState === 'visible') fetchEvents(false); };
    const onFocus = () => fetchEvents(false);
    document.addEventListener('visibilitychange', onVisibilityChange);
    window.addEventListener('focus', onFocus);
    return () => {
      document.removeEventListener('visibilitychange', onVisibilityChange);
      window.removeEventListener('focus', onFocus);
      requestIdRef.current += 1;
      inFlightRef.current = false;
    };
  }, [fetchEvents, hasInitialData]);

  useEffect(() => {
    let timeoutId = 0;
    const scheduleNextMidnight = () => {
      const now = Date.now();
      const kstNow = new Date(now + KST_OFFSET_MS);
      const nextMidnight = Date.UTC(kstNow.getUTCFullYear(), kstNow.getUTCMonth(), kstNow.getUTCDate() + 1) - KST_OFFSET_MS;
      timeoutId = window.setTimeout(() => {
        setTodayDate(todaySeoul());
        scheduleNextMidnight();
      }, Math.max(1000, nextMidnight - now + 500));
    };
    const refreshToday = () => setTodayDate(todaySeoul());
    const onVisibilityChange = () => { if (document.visibilityState === 'visible') refreshToday(); };
    document.addEventListener('visibilitychange', onVisibilityChange);
    window.addEventListener('focus', refreshToday);
    scheduleNextMidnight();
    return () => {
      window.clearTimeout(timeoutId);
      document.removeEventListener('visibilitychange', onVisibilityChange);
      window.removeEventListener('focus', refreshToday);
    };
  }, []);

  useEffect(() => {
    if (!selected) return;
    const onKeyDown = (event: KeyboardEvent) => { if (event.key === 'Escape') setSelected(null); };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [selected]);

  const viewStart = range.start;
  const days = useMemo(() => Array.from({ length: range.days }, (_, index) => addDays(viewStart, index)), [range.days, viewStart]);
  const viewEnd = days.at(-1)!;
  const todayIndex = useMemo(() => dayDistance(viewStart, todayDate), [viewStart, todayDate]);
  const safeTodayIndex = Math.max(0, Math.min(range.days - 1, todayIndex));

  const monthGroups = useMemo(() => {
    const groups: { key: string; label: string; count: number }[] = [];
    for (const day of days) {
      const key = monthKey(day);
      const last = groups.at(-1);
      if (last && last.key === key) last.count++;
      else groups.push({ key, label: key, count: 1 });
    }
    return groups;
  }, [days]);

  const presentCategories = useMemo(() => categoryOrder.filter(category => events.some(event => event.category === category)), [events]);

  const displayed = useMemo(() => events.filter(event => {
    const start = eventStart(event);
    const end = eventEnd(event);
    return Boolean(start && end && start <= viewEnd && end >= viewStart);
  }), [events, viewStart, viewEnd]);

  const filtered = useMemo(() => activeCategory === 'ALL' ? displayed : displayed.filter(event => event.category === activeCategory), [displayed, activeCategory]);
  const allCategoryFiltered = useMemo(() => activeCategory === 'ALL' ? events : events.filter(event => event.category === activeCategory), [events, activeCategory]);
  const placed = useMemo(() => placeEvents(filtered, viewStart, range.days, todayIndex), [filtered, viewStart, range.days, todayIndex]);
  const lanes = useMemo(() => buildLanes(placed), [placed]);
  const todayKey = seoulDayKey(todayDate);

  const scrollToToday = useCallback((smooth = true) => {
    const scroll = scrollRef.current;
    if (!scroll) return;
    const target = Math.max(0, safeTodayIndex * DAY_WIDTH - scroll.clientWidth * 0.22);
    scroll.scrollTo({ left: target, behavior: smooth ? 'smooth' : 'auto' });
  }, [safeTodayIndex]);

  useEffect(() => {
    hasInitialDesktopScrollRef.current = false;
    if (loading || error || !scrollRef.current) return;
    const scroll = scrollRef.current;
    const frame = requestAnimationFrame(() => {
      if (hasInitialDesktopScrollRef.current || scroll.clientWidth <= 0) return;
      scrollToToday(false);
      hasInitialDesktopScrollRef.current = true;
    });
    return () => cancelAnimationFrame(frame);
  }, [loading, error, range.days, viewStart, scrollToToday]);

  useEffect(() => {
    if (loading || error || !scrollRef.current) return;
    if (typeof ResizeObserver === 'undefined') return;
    const scroll = scrollRef.current;
    const observer = new ResizeObserver(() => {
      if (hasInitialDesktopScrollRef.current || scroll.clientWidth <= 0) return;
      scrollToToday(false);
      hasInitialDesktopScrollRef.current = true;
    });
    observer.observe(scroll);
    return () => observer.disconnect();
  }, [loading, error, range.days, viewStart, scrollToToday]);

  const startDrag = (event: ReactPointerEvent<HTMLDivElement>) => {
    if (event.pointerType === 'mouse' && event.button !== 0) return;
    const target = event.target as HTMLElement;
    if (target.closest('a')) return;
    const element = event.currentTarget;
    const onEventButton = Boolean(target.closest('.event-bar, .tailed-event'));
    let captured = false;
    if (!onEventButton) {
      try {
        element.setPointerCapture(event.pointerId);
        captured = true;
      } catch {
        captured = false;
      }
    }
    dragRef.current = { pointerId: event.pointerId, startX: event.clientX, startScroll: element.scrollLeft, moved: false, captured };
  };

  const drag = (event: ReactPointerEvent<HTMLDivElement>) => {
    const state = dragRef.current;
    if (!state || state.pointerId !== event.pointerId) return;
    const distance = event.clientX - state.startX;
    if (!state.moved && Math.abs(distance) > 6) {
      state.moved = true;
      event.currentTarget.classList.add('is-dragging');
      if (!state.captured) {
        try {
          event.currentTarget.setPointerCapture(event.pointerId);
          state.captured = true;
        } catch {
          state.captured = false;
        }
      }
    }
    if (state.moved) {
      event.preventDefault();
      event.currentTarget.scrollLeft = state.startScroll - distance;
    }
  };

  const stopDrag = (event: ReactPointerEvent<HTMLDivElement>) => {
    const state = dragRef.current;
    if (!state || state.pointerId !== event.pointerId) return;
    if (state.captured) {
      try {
        if (event.currentTarget.hasPointerCapture(event.pointerId)) event.currentTarget.releasePointerCapture(event.pointerId);
      } catch {
        // Pointer capture can already be released by the browser.
      }
    }
    suppressBarClickRef.current = state.moved;
    if (state.moved) {
      window.setTimeout(() => { suppressBarClickRef.current = false; }, 60);
    }
    dragRef.current = null;
    event.currentTarget.classList.remove('is-dragging');
  };

  const openEvent = useCallback((event: PublicTimelineEvent) => {
    if (suppressBarClickRef.current) {
      suppressBarClickRef.current = false;
      return;
    }
    setSelected(event);
  }, []);

  const selectCategory = (category: 'ALL' | Category) => {
    setActiveCategory(category);
    setHoveredRange(null);
  };

  const handleTodayClick = () => {
    if (window.matchMedia('(max-width: 768px)').matches) {
      const todayGroup = document.querySelector('[data-agenda-today="true"]');
      if (todayGroup) {
        todayGroup.scrollIntoView({ behavior: 'smooth', block: 'start' });
      } else {
        const mobileSchedule = document.querySelector('.mobile-schedule');
        if (mobileSchedule) mobileSchedule.scrollIntoView({ behavior: 'smooth', block: 'start' });
        else window.scrollTo({ top: 0, behavior: 'smooth' });
      }
      return;
    }
    if (scrollRef.current && scrollRef.current.clientWidth > 0) scrollToToday(true);
  };

  const hoverRange = (item: PlacedEvent) => setHoveredRange({ start: item.startIdx, end: item.endIdx });
  const clearHover = () => setHoveredRange(null);

  const selectedStart = selected ? eventStart(selected) : null;
  const selectedEnd = selected ? eventEnd(selected) : null;
  const selectedSpan = selected && selectedStart && selectedEnd ? Math.max(1, dayDistance(selectedStart, selectedEnd) + 1) : 1;
  const selectedClass = selected ? categoryClass[selected.category ?? 'OTHER'] : 'other';
  const selectedLabel = selected?.category ? categoryLabels[selected.category] : '미분류';
  const selectedDate = selected
    ? (() => {
        const startLabel = formatDate(selected.startsAt, selected.allDay);
        if (!selected.startsAt || !selected.endsAt) return startLabel;
        const sameDate = selected.allDay
          ? seoulDayKey(selected.startsAt) === seoulDayKey(selected.endsAt)
          : selected.startsAt === selected.endsAt;
        return sameDate ? startLabel : `${startLabel} – ${formatDate(selected.endsAt, selected.allDay)}`;
      })()
    : '';

  return <>
    <svg className="constellation-bg" viewBox="0 0 1440 900" fill="none" xmlns="http://www.w3.org/2000/svg" preserveAspectRatio="xMidYMid slice" aria-hidden="true">
      <path d="M120 140 L260 190 L380 120 L510 185" stroke="#8b9cf0" strokeOpacity="0.32" strokeWidth="1" strokeDasharray="3 4" />
      <path d="M1040 95 L1180 160 L1320 110 L1385 210" stroke="#9d8df2" strokeOpacity="0.34" strokeWidth="1" strokeDasharray="3 4" />
      <circle cx="120" cy="140" r="3" fill="#7c66ff" fillOpacity="0.45" />
      <circle cx="260" cy="190" r="2.5" fill="#4f7cff" fillOpacity="0.45" />
      <circle cx="380" cy="120" r="4" fill="#38bdf8" fillOpacity="0.45" />
      <circle cx="1040" cy="95" r="2.5" fill="#7c66ff" fillOpacity="0.45" />
      <circle cx="1180" cy="160" r="4" fill="#4f7cff" fillOpacity="0.42" />
      <circle cx="1320" cy="110" r="2.5" fill="#38bdf8" fillOpacity="0.48" />
    </svg>

    <main className="gantt-page">
      <header className="topbar">
        <a className="wordmark" href="/">STEL<span className="wordmark-star">✦</span>LINE</a>
        <div className="nav-right">
          <span className="nav-pill">Timeline</span>
          <div className="mobile-top-actions">
            <button type="button" className="mobile-today-btn" onClick={handleTodayClick}>오늘</button>
          </div>
        </div>
      </header>

      <section className="hero">
        <div className="hero-copy">
          <p className="eyebrow"><span className="eyebrow-dot" />STELLIVE FAN TIMELINE</p>
          <h1>스텔라이브 타임라인</h1>
          <p className="hero-sub">
            스텔라이브의 굿즈·행사·음원 발매 등 공식 공지 일정을 한눈에 확인하세요.
          </p>
        </div>
        <div className="hero-meta">
          <div className="legend-pill">
            <span className="legend-item"><span className="legend-bar" />기간 안에 제목 포함</span>
            <span className="legend-item"><span className="legend-tail"><span className="legend-tail-a" /><span className="legend-tail-b" /></span>짧은 일정 (제목 연장)</span>
          </div>
          <button className="today-btn" type="button" onClick={() => scrollToToday(true)}>✦ 오늘로 이동</button>
        </div>
      </section>

      <section className="toolbar">
        <div className="chip-group" role="group" aria-label="카테고리 필터">
          <button type="button" className={`chip all${activeCategory === 'ALL' ? ' active' : ''}`} aria-pressed={activeCategory === 'ALL'} onClick={() => selectCategory('ALL')}>
            <span className="chip-dot" />전체
          </button>
          {presentCategories.map(category => (
            <button key={category} type="button" className={`chip ${categoryClass[category]}${activeCategory === category ? ' active' : ''}`} aria-pressed={activeCategory === category} onClick={() => selectCategory(category)}>
              <span className="chip-dot" />{categoryLabels[category]}
            </button>
          ))}
        </div>
      </section>

      <div className="board-wrap">
        {loading && <div className="empty-state">별빛을 날짜 축에 배치하는 중이에요…</div>}
        {!loading && error && <div className="empty-state error">{error}</div>}
        {!loading && !error && (
          <MobileSchedule
            events={allCategoryFiltered}
            todayKey={todayKey}
            selectedEventId={selected?.id ?? null}
            onSelectEvent={openEvent}
          />
        )}
        {!loading && !error && (
          <div className="gantt-card">
            <div ref={scrollRef} className="gantt-scroller" onPointerDown={startDrag} onPointerMove={drag} onPointerUp={stopDrag} onPointerCancel={stopDrag}>
              <div className="gantt-canvas" style={{ width: range.days * DAY_WIDTH }}>
                <div className="month-row">
                  {monthGroups.map(group => (
                    <div className="month-cell" key={group.key} style={{ width: group.count * DAY_WIDTH }}>{group.label}</div>
                  ))}
                </div>
                <div className="day-row">
                  {days.map((day, index) => {
                    const dow = day.getUTCDay();
                    const isToday = index === todayIndex;
                    const highlighted = Boolean(hoveredRange && index >= hoveredRange.start && index <= hoveredRange.end);
                    return (
                      <div key={day.toISOString()} className={`day-cell${dow === 0 ? ' sun' : ''}${dow === 6 ? ' sat' : ''}${isToday ? ' today' : ''}${highlighted ? ' col-highlight' : ''}`}>
                        <span className="day-dow">{weekdays[dow]}</span>
                        <span className="day-num">{day.getUTCDate()}</span>
                      </div>
                    );
                  })}
                </div>
                <div className="lanes-area">
                  <div className="grid-cols" aria-hidden="true">
                    {days.map((day, index) => {
                      const dow = day.getUTCDay();
                      const isToday = index === todayIndex;
                      const highlighted = Boolean(hoveredRange && index >= hoveredRange.start && index <= hoveredRange.end);
                      return (
                        <span key={day.toISOString()} className={`grid-col${dow === 0 || dow === 6 ? ' weekend' : ''}${isToday ? ' today-col' : ''}${highlighted ? ' col-highlight' : ''}`} />
                      );
                    })}
                  </div>
                  {todayIndex >= 0 && todayIndex < range.days && (
                    <div className="today-line" style={{ left: todayIndex * DAY_WIDTH + DAY_WIDTH / 2 }}><span className="today-tag">오늘</span></div>
                  )}
                  {lanes.length === 0 && <div className="gantt-no-events">이 기간에는 표시할 일정이 없어요.</div>}
                  {lanes.map((lane, laneIndex) => (
                    <div className="lane-row" key={`lane-${laneIndex}`}>
                      {lane.map(item => {
                        const { event, className, label, startIdx, endIdx, spanDays, meta, tailed, truncated, expandWidth } = item;
                        const sizeStyle: CSSProperties = tailed ? { left: startIdx * DAY_WIDTH + 6 } : ({ left: startIdx * DAY_WIDTH + 6, '--bar-w': `${spanDays * DAY_WIDTH - 12}px`, '--bar-expand-w': `${expandWidth}px` } as CSSProperties);
                        const commonProps = {
                          type: 'button' as const,
                          className: `${tailed ? 'tailed-event' : 'event-bar'} ${className}${!tailed && truncated ? ' is-truncated' : ''}${selected?.id === event.id ? ' selected' : ''}`,
                          style: sizeStyle,
                          title: event.displayTitle,
                          'aria-label': `${label} ${event.displayTitle} ${meta}`,
                          onMouseEnter: () => hoverRange(item),
                          onMouseLeave: clearHover,
                          onFocus: () => hoverRange(item),
                          onBlur: clearHover,
                          onClick: () => openEvent(event),
                        };
                        if (tailed) {
                          return (
                            <button key={event.id} {...commonProps}>
                              <span className={spanDays > 1 ? 'tailed-span tailed-span-multi' : 'tailed-span'} style={{ width: spanDays * DAY_WIDTH - 6 }}>
                                {spanDays === 1
                                  ? <span className="tailed-star">✦</span>
                                  : <><span className="bar-cat">{label}</span><span className="tailed-days">{spanDays}일</span></>}
                              </span>
                              <span className="tailed-glass">
                                {spanDays === 1 && <span className="capsule-cat">{label}</span>}
                                <span className="capsule-title">{event.displayTitle}</span>
                                <span className="capsule-meta">{meta}</span>
                              </span>
                            </button>
                          );
                        }
                        return (
                          <button key={event.id} {...commonProps}>
                            <span className="bar-track">
                              <span className="bar-sticky">
                                <span className="bar-cat">{label}</span>
                                <span className="bar-title">{event.displayTitle}</span>
                              </span>
                            </span>
                            <span className="bar-dday">{meta}</span>
                          </button>
                        );
                      })}
                    </div>
                  ))}
                </div>
              </div>
            </div>
          </div>
        )}
        <p className="gantt-guide">막대를 누르면 일정 상세와 원문 링크를 확인할 수 있습니다. · 날짜 축을 좌우로 드래그해 탐색하세요 · 시간대 Asia/Seoul</p>
      </div>

      <footer className="footer">
        <span className="footer-brand">STEL·LINE</span>
        <span className="footer-note">본 사이트는 스텔라이브(StelLive) 공식 사이트가 아닌 비공식 팬 사이트입니다.</span>
      </footer>
    </main>

    <div className={`drawer-backdrop${selected ? ' open' : ''}`} onClick={() => setSelected(null)} aria-hidden="true" />
    <aside className={`drawer${selected ? ' open' : ''}`} aria-hidden={!selected} aria-label="일정 상세">
      <div className="sheet-handle" aria-hidden="true" />
      {selected && (
        <>
          <div className="drawer-head">
            <div className="drawer-badges">
              <span className={`drawer-pill ${selectedClass}`}>{selectedLabel}</span>
              <span className="drawer-type-tag">{selectedSpan === 1 ? '✦ 1일 일정' : `${selectedSpan}일 기간 일정`}</span>
            </div>
            <button className="close-button" type="button" onClick={() => setSelected(null)} aria-label="닫기">×</button>
          </div>
          <h2 className="drawer-title">{selected.displayTitle}</h2>
          <div className="drawer-date">{selectedDate}</div>
          {selected.description && <p className="drawer-desc">{selected.description}</p>}
          {(selected.location || selected.salesChannel) && (
            <dl className="drawer-dl">
              {selected.location && <><dt>장소</dt><dd>{selected.location}</dd></>}
              {selected.salesChannel && <><dt>판매처</dt><dd>{selected.salesChannel}</dd></>}
            </dl>
          )}
          <a className="drawer-cta" href={selected.sourceUrl} target="_blank" rel="noreferrer">네이버 카페 원문 보기 ↗</a>
          <p className="drawer-disclaimer">비공식 팬 타임라인 · 정확한 안내는 원문 공지를 확인해 주세요.</p>
        </>
      )}
    </aside>
  </>;
}
