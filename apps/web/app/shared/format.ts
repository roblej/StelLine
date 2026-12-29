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

const kstDateFormatter = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
});

const kstTimeFormatter = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Seoul',
  hourCycle: 'h23',
  hour: '2-digit',
  minute: '2-digit',
});

function partsToRecord(parts: Intl.DateTimeFormatPart[]) {
  return Object.fromEntries(parts.map((part) => [part.type, part.value]));
}

export function dateInput(value: string | null) {
  if (!value) return '';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '';
  const { year, month, day } = partsToRecord(kstDateFormatter.formatToParts(date));
  return `${year}-${month}-${day}`;
}

export function timeInput(value: string | null, allDay = false) {
  if (!value) return '';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '';
  const { hour, minute } = partsToRecord(kstTimeFormatter.formatToParts(date));
  if (allDay && hour === '00' && minute === '00') return '';
  return `${hour}:${minute}`;
}

export function toIso(date: string, time: string) {
  if (!date) return null;
  return new Date(`${date}T${time || '00:00'}:00+09:00`).toISOString();
}
