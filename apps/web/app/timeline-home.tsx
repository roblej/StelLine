'use client';

import { useEffect, useMemo, useRef, useState } from 'react';
import { getPublished } from './api';
import { formatDate } from './format';
import type { Category, TimelineEvent } from './types';
import { categoryLabels } from './types';

const MINIMUM_DAYS = 90;
const DAY = 86_400_000;

const categoryClass: Record<Category, string> = {
  GOODS_SALE: 'goods', OFFLINE_EVENT: 'offline', MUSIC_RELEASE: 'music', TICKET: 'ticket', APPLICATION: 'application',
  ONLINE_EVENT: 'online', BROADCAST: 'broadcast', COLLABORATION: 'collaboration', ANNOUNCEMENT: 'announcement', OTHER: 'other'
};

function midnight(value: Date) { const result = new Date(value); result.setHours(0, 0, 0, 0); return result; }
function addDays(value: Date, days: number) { const result = new Date(value); result.setDate(result.getDate() + days); return result; }
function dayDistance(from: Date, to: Date) { return Math.round((midnight(to).getTime() - midnight(from).getTime()) / DAY); }
function eventStart(event: TimelineEvent) { return event.startsAt ? midnight(new Date(event.startsAt)) : null; }
function eventEnd(event: TimelineEvent) { return event.endsAt ? midnight(new Date(event.endsAt)) : eventStart(event); }
function isSingleDay(event: TimelineEvent) { return eventStart(event)!.getTime() === eventEnd(event)!.getTime(); }
function visualEnd(event: TimelineEvent) {
  const end = eventEnd(event)!;
  if (!isSingleDay(event)) return end;
  const labelDays = Math.max(1, Math.ceil((event.displayTitle.length * 8 + 34) / 52));
  return addDays(end, labelDays - 1);
}
function initialRange(events: TimelineEvent[]) {
  const dated = events.flatMap(event => [eventStart(event), eventEnd(event)]).filter((date): date is Date => date !== null).sort((a, b) => a.getTime() - b.getTime());
  const today = midnight(new Date());
  if (!dated.length) return { start: addDays(today, -45), days: MINIMUM_DAYS };
  const start = new Date(Math.min(addDays(dated[0], -21).getTime(), addDays(today, -45).getTime()));
  const end = new Date(Math.max(addDays(dated.at(-1)!, 21).getTime(), addDays(today, 45).getTime()));
  return { start, days: Math.max(MINIMUM_DAYS, dayDistance(start, end) + 1) };
}

function buildLanes(events: TimelineEvent[]) {
  const lanes: { events: TimelineEvent[]; endsAt: Date }[] = [];
  const ordered = [...events].sort((left, right) => eventStart(left)!.getTime() - eventStart(right)!.getTime());
  for (const event of ordered) {
    const start = eventStart(event)!;
    const end = visualEnd(event);
    const lane = lanes.find(candidate => candidate.endsAt < start);
    if (lane) {
      lane.events.push(event);
      lane.endsAt = end;
    } else {
      lanes.push({ events: [event], endsAt: end });
    }
  }
  return lanes.map(lane => lane.events);
}

export default function TimelineHome() {
  const [events, setEvents] = useState<TimelineEvent[]>([]);
  const [range, setRange] = useState(() => ({ start: addDays(midnight(new Date()), -45), days: MINIMUM_DAYS }));
  const [selected, setSelected] = useState<TimelineEvent | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const scrollRef = useRef<HTMLDivElement>(null);
  const dragRef = useRef<{ pointerId: number; startX: number; startScroll: number; moved: boolean } | null>(null);
  const suppressBarClickRef = useRef(false);

  useEffect(() => {
    getPublished()
      .then(result => { setEvents(result); setRange(initialRange(result)); })
      .catch(() => setError('타임라인을 불러오지 못했습니다. 서버가 실행 중인지 확인해 주세요.'))
      .finally(() => setLoading(false));
  }, []);

  const viewStart = range.start;
  const days = useMemo(() => Array.from({ length: range.days }, (_, index) => addDays(viewStart, index)), [range.days, viewStart]);
  const viewEnd = days.at(-1)!;

  useEffect(() => {
    if (loading || !scrollRef.current) return;
    const todayIndex = dayDistance(viewStart, new Date());
    if (todayIndex < 0 || todayIndex >= range.days) return;
    const scroll = scrollRef.current;
    requestAnimationFrame(() => {
      const dayCell = scroll.querySelector<HTMLElement>('.gantt-day-header > div');
      const dayWidth = dayCell?.getBoundingClientRect().width ?? 52;
      scroll.scrollLeft = Math.max(0, (todayIndex + 0.5) * dayWidth - scroll.clientWidth / 2);
    });
  }, [loading, range.days, viewStart]);

  const displayed = useMemo(() => events.filter(event => {
    const start = eventStart(event); const end = eventEnd(event);
    return start && end && start <= viewEnd && end >= viewStart;
  }), [events, viewStart, viewEnd]);
  const lanes = useMemo(() => buildLanes(displayed), [displayed]);

  useEffect(() => {
    const scroll = scrollRef.current;
    if (loading || !scroll) return;

    scroll.querySelectorAll<HTMLElement>('.gantt-bar:not(.single-day)').forEach(bar => {
      bar.style.setProperty('--bar-start', `${bar.offsetLeft}px`);
      bar.style.setProperty('--label-max-offset', `${Math.max(0, bar.clientWidth - 26)}px`);
    });
    const updateScrollPosition = () => {
      scroll.style.setProperty('--timeline-scroll-left', `${scroll.scrollLeft}px`);
    };

    updateScrollPosition();
    scroll.addEventListener('scroll', updateScrollPosition, { passive: true });
    return () => {
      scroll.removeEventListener('scroll', updateScrollPosition);
    };
  }, [loading, range.days, viewStart, displayed.length]);

  const monthMarkers = days.map((day, index) => index === 0 || day.getDate() === 1 ? { day, index } : null).filter((item): item is { day: Date; index: number } => item !== null);
  const months = new Intl.DateTimeFormat('ko-KR', { month: 'long' });
  const weekdays = new Intl.DateTimeFormat('ko-KR', { weekday: 'short' });

  const barStyle = (event: TimelineEvent) => {
    const rawStart = eventStart(event)!; const rawEnd = eventEnd(event)!;
    const start = Math.max(0, dayDistance(viewStart, rawStart));
    const end = Math.min(range.days - 1, dayDistance(viewStart, rawEnd));
    return { gridColumn: `${start + 1} / ${Math.max(start + 2, end + 2)}` };
  };

  const startDrag = (event: React.PointerEvent<HTMLDivElement>) => {
    if ((event.target as HTMLElement).closest('a')) return;
    const element = event.currentTarget;
    element.setPointerCapture(event.pointerId);
    dragRef.current = { pointerId: event.pointerId, startX: event.clientX, startScroll: element.scrollLeft, moved: false };
  };
  const drag = (event: React.PointerEvent<HTMLDivElement>) => {
    if (!dragRef.current || dragRef.current.pointerId !== event.pointerId) return;
    const distance = event.clientX - dragRef.current.startX;
    if (Math.abs(distance) > 6) {
      dragRef.current.moved = true;
      event.currentTarget.classList.add('is-dragging');
    }
    if (dragRef.current.moved) {
      event.currentTarget.scrollLeft = dragRef.current.startScroll - distance;
    }
  };
  const stopDrag = (event: React.PointerEvent<HTMLDivElement>) => {
    if (!dragRef.current || dragRef.current.pointerId !== event.pointerId) return;
    suppressBarClickRef.current = dragRef.current.moved;
    dragRef.current = null;
    event.currentTarget.classList.remove('is-dragging');
  };

  const openEvent = (event: TimelineEvent) => {
    if (suppressBarClickRef.current) {
      suppressBarClickRef.current = false;
      return;
    }
    setSelected(event);
  };

  return <main className="gantt-page">
    <header className="gantt-topbar"><a className="wordmark" href="/">STEL<span>·</span>LINE</a><div className="gantt-nav"><a className="active" href="#timeline">Timeline</a><a href="/admin">Admin</a></div></header>
    <section className="gantt-hero"><div><p className="eyebrow">STELLIVE FAN TIMELINE <i /></p><h1>Timeline</h1><p>공식 공지를 바탕으로 정리한 스텔라이브의 기간성 일정입니다.</p></div><p className="drag-hint">↔ 날짜 축을 좌우로 드래그해 탐색하세요</p></section>
    <section className="gantt-section" id="timeline">
      {loading && <div className="empty-state gantt-empty">별빛을 날짜 축에 배치하는 중이에요…</div>}
      {error && <div className="empty-state error gantt-empty">{error}</div>}
      {!loading && !error && <div ref={scrollRef} className="gantt-scroll" onPointerDown={startDrag} onPointerMove={drag} onPointerUp={stopDrag} onPointerCancel={stopDrag}><div className="gantt-board" style={{ '--days': range.days, minWidth: `${range.days * 52}px` } as React.CSSProperties}>
        <div className="gantt-months">{monthMarkers.map((marker, index) => <span key={marker.index} style={{ gridColumn: `${marker.index + 1} / ${(monthMarkers[index + 1]?.index ?? range.days) + 1}` }}>{months.format(marker.day)}</span>)}</div>
        <div className="gantt-day-header">{days.map(day => <div key={day.toISOString()} className={`${day.getDay() === 0 ? 'sunday' : day.getDay() === 6 ? 'saturday' : ''} ${dayDistance(day, new Date()) === 0 ? 'is-today' : ''}`}><span>{weekdays.format(day)}</span><strong>{day.getDate()}</strong></div>)}</div>
        <div className="gantt-lanes">
          {displayed.length === 0 && <div className="gantt-no-events">이 기간에는 게시된 일정이 없어요.</div>}
          {lanes.map((lane, index) => <div className="gantt-row" key={`lane-${index}`}>
            <div className="gantt-track">
              {days.map((day, index) => <span key={day.toISOString()} style={{ gridColumnStart: index + 1 }} className={`gantt-gridline ${dayDistance(day, new Date()) === 0 ? 'is-today' : ''}`} />)}
              {lane.map(event => <button key={event.id} className={`gantt-bar ${isSingleDay(event) ? 'single-day' : ''} ${event.category ? categoryClass[event.category] : 'other'}`} style={barStyle(event)} onClick={() => openEvent(event)} title={event.displayTitle} aria-label={event.displayTitle}><span>{event.displayTitle}</span></button>)}
            </div>
          </div>)}
        </div>
      </div></div>}
      <p className="gantt-guide">막대를 누르면 일정 상세와 원문 링크를 확인할 수 있습니다. · 시간대 Asia/Seoul</p>
    </section>
    {selected && <div className="timeline-detail-backdrop" onMouseDown={event => event.target === event.currentTarget && setSelected(null)}><aside className="timeline-detail"><button className="close-button" onClick={() => setSelected(null)}>×</button><span className={`category-pill ${selected.category ? categoryClass[selected.category] : 'other'}`}>{selected.category ? categoryLabels[selected.category] : '미분류'}</span><h2>{selected.displayTitle}</h2><p className="detail-date">{formatDate(selected.startsAt, selected.allDay)} {selected.endsAt && `– ${formatDate(selected.endsAt, selected.allDay)}`}</p>{selected.description && <p className="detail-description">{selected.description}</p>}<dl>{selected.location && <><dt>장소</dt><dd>{selected.location}</dd></>}{selected.salesChannel && <><dt>판매처</dt><dd>{selected.salesChannel}</dd></>}</dl><a className="source-button" href={selected.sourceUrl} target="_blank" rel="noreferrer">네이버 카페 원문 보기 ↗</a><p className="fan-notice">비공식 팬 타임라인입니다. 세부 사항은 원문 공지를 확인해 주세요.</p></aside></div>}
    <footer><span>STEL<span className="purple-text">·</span>LINE</span><span>made for the starlight</span></footer>
  </main>;
}
