export function formatDate(value: string | null, allDay = false) {
  if (!value) return '날짜 미정';
  const date = new Date(value);
  return new Intl.DateTimeFormat('ko-KR', {
    timeZone: 'Asia/Seoul',
    ...(allDay
      ? { month: 'short', day: 'numeric', weekday: 'short' }
      : { month: 'short', day: 'numeric', weekday: 'short', hour: '2-digit', minute: '2-digit' }),
  }).format(date);
}

export function dateInput(value: string | null) {
  if (!value) return '';
  const date = new Date(value);
  const pad = (v: number) => String(v).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

export function toIso(value: string) { return value ? new Date(value).toISOString() : null; }
