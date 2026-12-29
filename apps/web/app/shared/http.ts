const base = '/api/v1';

export class HttpError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.name = 'HttpError';
    this.status = status;
  }
}

export function isUnauthorized(error: unknown): boolean {
  return error instanceof HttpError && error.status === 401;
}

export async function request<T>(path: string, options?: RequestInit): Promise<T> {
  let signal = options?.signal;
  let controller: AbortController | undefined;
  let timeoutId: ReturnType<typeof setTimeout> | undefined;
  if (!signal) {
    if (typeof AbortSignal !== 'undefined' && typeof AbortSignal.timeout === 'function') {
      signal = AbortSignal.timeout(10000);
    } else if (typeof AbortController !== 'undefined') {
      controller = new AbortController();
      signal = controller.signal;
      timeoutId = setTimeout(() => controller!.abort(), 10000);
    }
  }
  try {
    const response = await fetch(`${base}${path}`, { ...options, signal, credentials: 'include', headers: { 'Content-Type': 'application/json', ...options?.headers } });
    if (!response.ok) throw new HttpError(response.status, (await response.text()) || `요청에 실패했습니다 (${response.status})`);
    return await response.json();
  } finally {
    if (timeoutId !== undefined) clearTimeout(timeoutId);
  }
}
