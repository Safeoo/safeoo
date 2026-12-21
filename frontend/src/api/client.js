// 모든 API 호출이 지나가는 한 곳(PROJECT_SPEC §10.1 "인증과 CSRF").
// 화면 코드는 fetch를 직접 쓰지 않고 api()만 쓴다. 프론트를 다른 저장소로 떼어 내도 BASE만 바꾸면 된다.

const BASE = import.meta.env.VITE_API_BASE ?? ''
const UNSAFE = new Set(['POST', 'PUT', 'PATCH', 'DELETE'])

/** 서버 공통 오류 형식 {code, message, details, traceId}를 담는다. */
export class ApiError extends Error {
  constructor(status, body) {
    super(body?.message || `요청을 처리하지 못했습니다. (HTTP ${status})`)
    this.status = status
    this.code = body?.code ?? 'UNKNOWN'
    this.details = body?.details ?? []
    this.traceId = body?.traceId ?? null
  }
}

let onUnauthorized = () => {}

/** 401 AUTH_REQUIRED를 받았을 때 할 일(로그인 화면 이동)을 main.js에서 한 번 정한다. */
export function setUnauthorizedHandler(handler) {
  onUnauthorized = handler
}

export function readCookie(name) {
  const prefix = `${name}=`
  const found = document.cookie.split('; ').find((c) => c.startsWith(prefix))
  return found ? decodeURIComponent(found.slice(prefix.length)) : null
}

/** CSRF 토큰을 새로 받는다. 서버가 XSRF-TOKEN 쿠키로 내려준다(204). */
export async function refreshCsrf() {
  await request('/api/auth/csrf')
}

/**
 * @param {string} path  '/api/...'
 * @param {{method?: string, body?: unknown, quiet?: boolean}} options
 *   quiet: 401이어도 로그인 화면으로 보내지 않는다(로그인 여부 확인용).
 */
export async function api(path, { method = 'GET', body, quiet = false } = {}) {
  try {
    return await request(path, { method, body })
  } catch (e) {
    if (!(e instanceof ApiError)) throw e
    if (e.code === 'AUTH_REQUIRED' && !quiet) onUnauthorized()
    if (e.code === 'CSRF_INVALID') await recoverCsrf()
    throw e
  }
}

// 토큰을 새로 받고, 세션까지 끊겼으면 로그인 화면으로 보낸다. 요청을 자동으로 다시 보내지는 않는다(입력은 화면이 유지).
async function recoverCsrf() {
  await refreshCsrf()
  try {
    await request('/api/auth/me')
  } catch (e) {
    if (e instanceof ApiError && e.code === 'AUTH_REQUIRED') onUnauthorized()
  }
}

async function request(path, { method = 'GET', body } = {}) {
  const headers = { Accept: 'application/json' }
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  if (UNSAFE.has(method)) {
    const token = readCookie('XSRF-TOKEN')
    if (token) headers['X-XSRF-TOKEN'] = token
  }

  const res = await fetch(BASE + path, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
    credentials: 'include',
  })

  if (res.ok) {
    if (res.status === 204) return null
    const type = res.headers.get('Content-Type') || ''
    return type.includes('application/json') ? res.json() : res
  }
  throw new ApiError(res.status, await res.json().catch(() => null))
}
