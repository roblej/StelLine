'use client';

import { useCallback, useEffect, useRef, useState } from 'react';
import { useRouter } from 'next/navigation';
import { getAdminAuthStatus, getAdminEvents, logoutAdmin, publishEvent, rejectEvent, updateEvent } from './api';
import type { AdminTimelineEventCounts, AdminTimelineEventStatus } from './api';
import { isUnauthorized } from '../../shared/http';
import { dateInput, formatDate, timeInput, toIso } from '../../shared/format';
import type { Category, TimelineEvent } from '../../shared/types';
import { categoryLabels } from '../../shared/types';

const categories = Object.keys(categoryLabels) as Category[];
const PAGE_SIZE = 10;
type Filter = AdminTimelineEventStatus;
type FormState = { displayTitle: string; description: string; category: Category; startsDate: string; startsTime: string; endsDate: string; endsTime: string; allDay: boolean; location: string; salesChannel: string };

const formOf = (event: TimelineEvent): FormState => ({ displayTitle: event.displayTitle, description: event.description ?? '', category: event.category ?? 'ANNOUNCEMENT', startsDate: dateInput(event.startsAt), startsTime: timeInput(event.startsAt, event.allDay), endsDate: dateInput(event.endsAt), endsTime: timeInput(event.endsAt, event.allDay), allDay: event.allDay, location: event.location ?? '', salesChannel: event.salesChannel ?? '' });
const eventPayload = (event: TimelineEvent) => ({ displayTitle: event.displayTitle, description: event.description, category: event.category ?? 'ANNOUNCEMENT', startsAt: event.startsAt, endsAt: event.endsAt, allDay: event.allDay, location: event.location, salesChannel: event.salesChannel, version: event.version });

const buildPageItems = (currentPage: number, totalPages: number): Array<number | 'ellipsis'> => {
  if (totalPages <= 0) return [];
  const pages = new Set<number>([0, totalPages - 1]);
  for (let index = currentPage - 1; index <= currentPage + 1; index++) {
    if (index >= 0 && index < totalPages) pages.add(index);
  }
  const sorted = Array.from(pages).sort((a, b) => a - b);
  const items: Array<number | 'ellipsis'> = [];
  sorted.forEach((item, index) => {
    if (index > 0 && item - sorted[index - 1] > 1) items.push('ellipsis');
    items.push(item);
  });
  return items;
};

export default function AdminPage() {
  const router = useRouter();
  const [authorized, setAuthorized] = useState(false);
  const [events, setEvents] = useState<TimelineEvent[]>([]);
  const [selected, setSelected] = useState<TimelineEvent | null>(null);
  const [form, setForm] = useState<FormState | null>(null);
  const [filter, setFilter] = useState<Filter>('DRAFT');
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [totalElements, setTotalElements] = useState(0);
  const [counts, setCounts] = useState<AdminTimelineEventCounts>({ total: 0, draft: 0, published: 0, rejected: 0 });
  const [loading, setLoading] = useState(true);
  const [busyId, setBusyId] = useState<number | null>(null);
  const [message, setMessage] = useState('');
  const requestSequence = useRef(0);
  const activeQueryRef = useRef<{ filter: Filter; page: number }>({ filter: 'DRAFT', page: 0 });
  const redirectToLogin = useCallback(() => { router.replace('/admin/login'); }, [router]);
  const handleLogout = async () => {
    try {
      await logoutAdmin();
      router.replace('/admin/login');
    } catch {
      setMessage('로그아웃에 실패했습니다. 다시 시도해 주세요.');
    }
  };
  const load = useCallback(async (nextFilter: Filter, nextPage: number): Promise<'ok' | 'stale' | 'error'> => {
    const requestId = ++requestSequence.current;
    setLoading(true);
    try {
      const response = await getAdminEvents({ status: nextFilter, page: nextPage, size: PAGE_SIZE });
      if (requestId !== requestSequence.current) return 'stale';
      setFilter(nextFilter);
      setPage(response.page);
      setEvents(response.items);
      setTotalPages(response.totalPages);
      setTotalElements(response.totalElements);
      setCounts(response.counts);
      activeQueryRef.current = { filter: nextFilter, page: response.page };
      return 'ok';
    } catch (error) {
      if (requestId !== requestSequence.current) return 'stale';
      if (isUnauthorized(error)) { redirectToLogin(); return 'error'; }
      setMessage('관리자 데이터를 불러오지 못했습니다.');
      return 'error';
    } finally {
      if (requestId === requestSequence.current) setLoading(false);
    }
  }, [redirectToLogin]);
  useEffect(() => {
    let active = true;
    getAdminAuthStatus()
      .then((status) => {
        if (!active) return;
        if (!status.authenticated) { redirectToLogin(); return; }
        setAuthorized(true);
        void load('DRAFT', 0);
      })
      .catch(() => { if (active) redirectToLogin(); });
    return () => { active = false; };
  }, [load, redirectToLogin]);
  const closeEditor = () => { setSelected(null); setForm(null); };
  const openEditor = (event: TimelineEvent) => { setSelected(event); setForm(formOf(event)); setMessage(''); };
  const setField = (key: keyof FormState, value: string | boolean) => setForm(current => current ? { ...current, [key]: value } : current);
  const save = async () => {
    if (!selected || !form) return;
    setBusyId(selected.id);
    try {
      await updateEvent(selected.id, { displayTitle: form.displayTitle, description: form.description, category: form.category, startsAt: toIso(form.startsDate, form.startsTime), endsAt: toIso(form.endsDate, form.endsTime), allDay: form.allDay, location: form.location, salesChannel: form.salesChannel, version: selected.version });
      closeEditor();
      const reloadStatus = await load(activeQueryRef.current.filter, activeQueryRef.current.page);
      setMessage(reloadStatus === 'error'
        ? '변경사항을 저장했지만 목록을 새로고침하지 못했습니다. 새로고침을 눌러 주세요.'
        : '변경사항을 저장했습니다.');
    } catch (error) {
      if (isUnauthorized(error)) { redirectToLogin(); return; }
      setMessage('저장하지 못했습니다. 다른 관리자가 먼저 변경했을 수 있어요.');
    } finally {
      setBusyId(null);
    }
  };
  const approve = async (event: TimelineEvent) => {
    setBusyId(event.id);
    try {
      await publishEvent(event.id, eventPayload(event));
      const reloadStatus = await load(activeQueryRef.current.filter, activeQueryRef.current.page);
      setMessage(reloadStatus === 'error'
        ? '타임라인을 승인했지만 목록을 새로고침하지 못했습니다. 새로고침을 눌러 주세요.'
        : '타임라인을 승인하고 게시했습니다.');
    } catch (error) {
      if (isUnauthorized(error)) { redirectToLogin(); return; }
      setMessage('승인하지 못했습니다. 날짜와 카테고리를 먼저 확인해 주세요.');
    } finally {
      setBusyId(null);
    }
  };
  const reject = async (event: TimelineEvent) => {
    if (!window.confirm(`“${event.displayTitle}” 일정을 반려할까요?`)) return;
    setBusyId(event.id);
    try {
      await rejectEvent(event.id, event.version);
      const reloadStatus = await load(activeQueryRef.current.filter, activeQueryRef.current.page);
      setMessage(reloadStatus === 'error'
        ? '일정을 반려했지만 목록을 새로고침하지 못했습니다. 새로고침을 눌러 주세요.'
        : '일정을 반려했습니다. 반려 탭에서 확인할 수 있어요.');
    } catch (error) {
      if (isUnauthorized(error)) { redirectToLogin(); return; }
      setMessage('반려하지 못했습니다. 다른 관리자가 먼저 변경했을 수 있어요.');
    } finally {
      setBusyId(null);
    }
  };
  const withdraw = async (event: TimelineEvent) => {
    if (!window.confirm(`“${event.displayTitle}” 일정의 게시를 철회할까요?`)) return;
    setBusyId(event.id);
    try {
      await rejectEvent(event.id, event.version);
      const reloadStatus = await load(activeQueryRef.current.filter, activeQueryRef.current.page);
      setMessage(reloadStatus === 'error'
        ? '게시를 철회했지만 목록을 새로고침하지 못했습니다. 새로고침을 눌러 주세요.'
        : '게시를 철회했습니다.');
    } catch (error) {
      if (isUnauthorized(error)) { redirectToLogin(); return; }
      setMessage('게시를 철회하지 못했습니다. 다른 관리자가 먼저 변경했을 수 있어요.');
    } finally {
      setBusyId(null);
    }
  };
  const republish = async (event: TimelineEvent) => {
    if (!window.confirm(`“${event.displayTitle}” 일정을 재게시할까요?`)) return;
    setBusyId(event.id);
    try {
      await publishEvent(event.id, eventPayload(event));
      const reloadStatus = await load(activeQueryRef.current.filter, activeQueryRef.current.page);
      setMessage(reloadStatus === 'error'
        ? '일정을 재게시했지만 목록을 새로고침하지 못했습니다. 새로고침을 눌러 주세요.'
        : '일정을 재게시했습니다.');
    } catch (error) {
      if (isUnauthorized(error)) { redirectToLogin(); return; }
      setMessage('일정을 재게시하지 못했습니다. 내용과 날짜를 확인해 주세요.');
    } finally {
      setBusyId(null);
    }
  };
  const labelFor = (value: Filter) => value === 'DRAFT' ? '초안' : value === 'PUBLISHED' ? '게시됨' : '반려';
  const countFor = (value: Filter) => value === 'DRAFT' ? counts.draft : value === 'PUBLISHED' ? counts.published : counts.rejected;
  const statusLabel = (status: TimelineEvent['status']) => status === 'DRAFT' ? '초안' : status === 'PUBLISHED' ? '게시됨' : status === 'REJECTED' ? '반려' : status;

  if (!authorized) return <main className="admin-shell"><div className="empty-state">관리자 인증을 확인하는 중이에요…</div></main>;

  return <main className="admin-shell"><header className="admin-topbar"><a className="wordmark" href="/">STEL<span className="wordmark-star">✦</span>LINE</a><div><span className="admin-label">CURATION DESK</span><button type="button" className="logout-button" onClick={handleLogout}>로그아웃</button><a href="/" className="back-link">사이트 보기 ↗</a></div></header><div className="admin-layout"><aside className="admin-sidebar"><p className="eyebrow purple">BACK OFFICE</p><h1>Timeline<br /><em>관리자</em></h1><p className="side-copy">수집된 소식을 확인하고<br />별빛의 순간을 게시해 주세요.</p><div className="side-stats"><div><strong>{counts.total}</strong><span>전체</span></div><div><strong>{counts.draft}</strong><span>승인 대기</span></div></div></aside><section className="admin-content"><div className="admin-heading"><div><p className="eyebrow">CONTENT MANAGEMENT</p><h2>타임라인 관리</h2></div><button className="refresh-button" onClick={() => load(filter, page)}>↻ 새로고침</button></div><div className="admin-tabs">{(['DRAFT', 'PUBLISHED', 'REJECTED'] as const).map(tab => <button key={tab} className={filter === tab ? 'selected' : ''} disabled={loading || busyId !== null} onClick={() => void load(tab, 0)}>{labelFor(tab)} <span>{countFor(tab)}</span></button>)}</div>{message && <div className="toast">{message}</div>}{loading ? <div className="empty-state">데이터를 불러오는 중이에요…</div> : <><div className="admin-table"><div className="table-head"><span>콘텐츠</span><span>일정</span><span>분류</span><span>상태</span><span /></div>{events.map(event => <div className="table-row" key={event.id}><div className="content-cell"><span className="id-label">#{event.id} · 원문 #{event.articleId}</span><strong>{event.displayTitle}</strong><span>{event.sourceTitle}</span></div><div className="date-cell">{formatDate(event.startsAt, event.allDay)}{event.endsAt && <small>~ {formatDate(event.endsAt, event.allDay)}</small>}</div><div><span className="category-pill">{event.category ? categoryLabels[event.category] : '미분류'}</span></div><div><span className={`status-badge ${event.status.toLowerCase()}`}>{statusLabel(event.status)}</span></div><div className="row-actions"><button onClick={() => openEditor(event)}>수정</button>{event.status === 'DRAFT' && <><button className="approve" disabled={busyId === event.id} onClick={() => approve(event)}>{busyId === event.id ? '처리 중' : '승인'}</button><button className="reject" disabled={busyId === event.id} onClick={() => reject(event)}>반려</button></>}{event.status === 'PUBLISHED' && <button className="reject" disabled={busyId === event.id} onClick={() => withdraw(event)}>철회</button>}{event.status === 'REJECTED' && <button className="approve" disabled={busyId === event.id} onClick={() => republish(event)}>{busyId === event.id ? '처리 중' : '재게시'}</button>}<a href={event.sourceUrl} target="_blank" rel="noreferrer" title="원문 열기">↗</a></div></div>)}</div>{totalPages > 1 && <nav className="admin-pagination" aria-label="페이지네이션"><button type="button" onClick={() => void load(filter, page - 1)} disabled={loading || busyId !== null || page <= 0}>← 이전</button><div className="pagination-pages">{buildPageItems(page, totalPages).map((item, idx) => item === 'ellipsis' ? <span key={`ellipsis-${idx}`} className="pagination-ellipsis" aria-hidden="true">…</span> : <button key={item} type="button" className={item === page ? 'active' : ''} aria-current={item === page ? 'page' : undefined} disabled={loading || busyId !== null} onClick={() => item !== page && load(filter, item)}>{item + 1}</button>)}</div><button type="button" onClick={() => void load(filter, page + 1)} disabled={loading || busyId !== null || page >= totalPages - 1}>다음 →</button><span className="pagination-info">{page + 1} / {totalPages} · 총 {totalElements}개</span></nav>}</>}</section></div>{selected && form && <div className="modal-backdrop" onMouseDown={event => event.target === event.currentTarget && closeEditor()}><div className="editor-modal"><div className="modal-heading"><div><span className={`status-badge ${selected.status.toLowerCase()}`}>{selected.status === 'DRAFT' ? '초안 편집' : selected.status === 'REJECTED' ? '반려 일정 수정' : '게시됨 수정'}</span><h2>타임라인 편집</h2></div><button className="close-button" onClick={closeEditor}>×</button></div><p className="source-preview">원문 · <a href={selected.sourceUrl} target="_blank" rel="noreferrer">{selected.sourceTitle} ↗</a></p><div className="form-grid"><label className="wide">제목<input value={form.displayTitle} onChange={event => setField('displayTitle', event.target.value)} /></label><label>카테고리<select value={form.category} onChange={event => setField('category', event.target.value)}>{categories.map(category => <option key={category} value={category}>{categoryLabels[category]}</option>)}</select></label><label>판매/참여 채널<input value={form.salesChannel} placeholder="예: 공식 온라인 스토어" onChange={event => setField('salesChannel', event.target.value)} /></label><label>시작 일시<div className="date-time-row"><input type="date" value={form.startsDate} onChange={event => { const value = event.target.value; setForm(current => current ? { ...current, startsDate: value, startsTime: value ? current.startsTime : '' } : current); }} /><input type="time" value={form.startsTime} disabled={!form.startsDate} aria-label="시작 시간" onChange={event => setField('startsTime', event.target.value)} /></div></label><label>종료 일시<div className="date-time-row"><input type="date" value={form.endsDate} onChange={event => { const value = event.target.value; setForm(current => current ? { ...current, endsDate: value, endsTime: value ? current.endsTime : '' } : current); }} /><input type="time" value={form.endsTime} disabled={!form.endsDate} aria-label="종료 시간" onChange={event => setField('endsTime', event.target.value)} /></div></label><label className="wide">장소<input value={form.location} placeholder="온라인 / 장소 미정" onChange={event => setField('location', event.target.value)} /></label><label className="wide">설명<textarea rows={4} value={form.description} onChange={event => setField('description', event.target.value)} /></label><label className="checkbox"><input type="checkbox" checked={form.allDay} onChange={event => setField('allDay', event.target.checked)} /> 종일 일정</label></div><div className="modal-actions"><button className="cancel" onClick={closeEditor}>취소</button><button disabled={busyId === selected.id} onClick={save}>{busyId === selected.id ? '저장 중' : '변경 저장'}</button></div></div></div>}</main>;
}
