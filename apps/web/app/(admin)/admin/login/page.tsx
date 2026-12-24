'use client';

import { useEffect, useState, type FormEvent } from 'react';
import { useRouter } from 'next/navigation';
import { getAdminAuthStatus, loginAdmin } from '../api';
import { HttpError } from '../../../shared/http';

export default function AdminLoginPage() {
  const router = useRouter();
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    let active = true;
    getAdminAuthStatus()
      .then((status) => {
        if (active && status.authenticated) router.replace('/admin');
      })
      .catch(() => {
        // 인증 상태 확인 실패 시 로그인 화면을 그대로 유지합니다.
      });
    return () => {
      active = false;
    };
  }, [router]);

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!password.trim()) {
      setError('비밀번호를 입력해 주세요.');
      return;
    }
    setSubmitting(true);
    setError('');
    try {
      await loginAdmin(password);
      router.replace('/admin');
    } catch (err) {
      if (err instanceof HttpError && [400, 401, 403].includes(err.status)) {
        setError('비밀번호가 올바르지 않습니다.');
      } else {
        setError('로그인에 실패했습니다. 잠시 후 다시 시도해 주세요.');
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <main className="login-shell">
      <header className="admin-topbar">
        <a className="wordmark" href="/">STEL<span className="wordmark-star">✦</span>LINE</a>
        <div><span className="admin-label">CURATION DESK</span><a href="/" className="back-link">사이트 보기 ↗</a></div>
      </header>
      <section className="login-card">
        <p className="eyebrow purple">BACK OFFICE</p>
        <h1>관리자 <em>로그인</em></h1>
        <p className="side-copy">관리자 비밀번호를 입력해 주세요.</p>
        <form className="login-form" method="post" onSubmit={handleSubmit}>
          <label>
            비밀번호
            <input
              type="password"
              name="password"
              autoComplete="current-password"
              value={password}
              onChange={(event) => setPassword(event.target.value)}
              required
            />
          </label>
          {error && <p className="login-error" role="alert">{error}</p>}
          <button type="submit" disabled={submitting}>{submitting ? '확인 중…' : '로그인'}</button>
        </form>
      </section>
    </main>
  );
}
