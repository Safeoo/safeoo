// 로그인 사용자 상태. 화면 어디서나 session.user로 읽는다.
import { reactive } from 'vue'
import { api, ApiError, refreshCsrf } from '../api/client.js'

export const session = reactive({
  user: null, // {userId, username, name, role}
  loaded: false,
})

/** 첫 화면 진입 때 한 번: CSRF 토큰을 받고 로그인 상태를 확인한다. */
export async function loadSession() {
  if (session.loaded) return
  await refreshCsrf()
  try {
    session.user = await api('/api/auth/me', { quiet: true })
  } catch (e) {
    if (!(e instanceof ApiError) || e.status !== 401) throw e
    session.user = null
  }
  session.loaded = true
}

export async function login(username, password) {
  await refreshCsrf()
  const me = await api('/api/auth/login', { method: 'POST', body: { username, password }, quiet: true })
  await refreshCsrf() // 로그인 때 서버가 토큰을 바꾼다
  session.user = me
  return me
}

export async function logout() {
  try {
    await api('/api/auth/logout', { method: 'POST', quiet: true })
  } finally {
    session.user = null
    await refreshCsrf().catch(() => {})
  }
}

/** 세션 만료(401)를 받았을 때. 서버를 다시 부르지 않고 상태만 비운다. */
export function clearSession() {
  session.user = null
}
