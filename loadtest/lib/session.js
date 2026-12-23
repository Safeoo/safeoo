import http from 'k6/http';
import { check, fail, sleep } from 'k6';
import { BASE_URL, USER, PASSWORD, THINK } from './config.js';

// VU마다 한 번만 로그인하고 세션 쿠키를 반복 사이에 유지한다(LOADTEST_PLAN §4).
// 쿠키가 유지되려면 옵션에 noCookiesReset: true가 있어야 한다. 없으면 k6가 반복마다 쿠키를 지운다.
let loggedIn = false;

const AUTH = { kind: 'auth' };

function xsrfToken() {
  const jar = http.cookieJar();
  const cookies = jar.cookiesForURL(BASE_URL);
  return cookies['XSRF-TOKEN'] ? cookies['XSRF-TOKEN'][0] : '';
}

export function ensureLogin() {
  if (loggedIn) return;

  // 1) CSRF 토큰을 XSRF-TOKEN 쿠키로 받는다(204)
  const csrf = http.get(`${BASE_URL}/api/auth/csrf`, { tags: { ...AUTH, name: 'auth_csrf' } });
  check(csrf, { 'csrf 204': (r) => r.status === 204 });

  // 2) 토큰을 X-XSRF-TOKEN 헤더에 실어 로그인한다(frontend/src/api/client.js와 같은 방식)
  const res = http.post(
    `${BASE_URL}/api/auth/login`,
    JSON.stringify({ username: USER, password: PASSWORD }),
    {
      headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': xsrfToken() },
      tags: { ...AUTH, name: 'auth_login' },
    },
  );
  if (!check(res, { 'login 200': (r) => r.status === 200 })) {
    // 바로 끝내면 다음 반복이 쉬지 않고 다시 로그인한다. 로그인은 비밀번호 해시 검증으로 비싸서 그 자체가 부하가 된다
    sleep(THINK);
    fail(`로그인 실패: status ${res.status}`);
  }
  loggedIn = true;
}

// 세션이 끊긴 응답(401)을 받으면 다음 반복에서 다시 로그인한다.
export function markLoggedOut() {
  loggedIn = false;
}
