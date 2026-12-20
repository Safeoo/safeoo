import { describe, it, expect, beforeEach, vi } from 'vitest'
import { api, ApiError, setUnauthorizedHandler } from './client.js'

function json(status, body) {
  return new Response(body === undefined ? null : JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

function clearCookies() {
  document.cookie.split('; ').filter(Boolean).forEach((c) => {
    document.cookie = `${c.split('=')[0]}=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/`
  })
}

describe('api client (PROJECT_SPEC §10.1 인증과 CSRF)', () => {
  let fetchMock
  let unauthorized

  beforeEach(() => {
    clearCookies()
    fetchMock = vi.fn()
    vi.stubGlobal('fetch', fetchMock)
    unauthorized = vi.fn()
    setUnauthorizedHandler(unauthorized)
  })

  it('변경 요청(POST·PUT·PATCH·DELETE)에는 XSRF-TOKEN 쿠키 값을 X-XSRF-TOKEN 헤더로 보낸다', async () => {
    document.cookie = 'XSRF-TOKEN=abc%2B1'
    for (const method of ['POST', 'PUT', 'PATCH', 'DELETE']) {
      fetchMock.mockResolvedValueOnce(json(204))
      await api('/api/x', { method })
      expect(fetchMock.mock.lastCall[1].headers['X-XSRF-TOKEN']).toBe('abc+1')
    }
  })

  it('조회(GET)에는 CSRF 헤더를 붙이지 않는다', async () => {
    document.cookie = 'XSRF-TOKEN=abc'
    fetchMock.mockResolvedValueOnce(json(200, { ok: true }))
    expect(await api('/api/x')).toEqual({ ok: true })
    expect(fetchMock.mock.lastCall[1].headers['X-XSRF-TOKEN']).toBeUndefined()
  })

  it('본문은 JSON으로 보내고 세션 쿠키를 함께 보낸다', async () => {
    fetchMock.mockResolvedValueOnce(json(200, {}))
    await api('/api/x', { method: 'POST', body: { a: 1 } })
    const [, init] = fetchMock.mock.lastCall
    expect(init.body).toBe('{"a":1}')
    expect(init.headers['Content-Type']).toBe('application/json')
    expect(init.credentials).toBe('include')
  })

  it('오류 응답을 공통 형식의 ApiError로 바꾼다', async () => {
    fetchMock.mockResolvedValueOnce(json(400, {
      code: 'VALIDATION_FAILED', message: '입력 오류', details: [{ field: 'a', message: '필수' }], traceId: 't1',
    }))
    const err = await api('/api/x').catch((e) => e)
    expect(err).toBeInstanceOf(ApiError)
    expect(err).toMatchObject({ status: 400, code: 'VALIDATION_FAILED', message: '입력 오류', traceId: 't1' })
    expect(err.details).toEqual([{ field: 'a', message: '필수' }])
  })

  it('본문이 JSON이 아닌 오류도 ApiError로 바꾼다', async () => {
    fetchMock.mockResolvedValueOnce(new Response('bad gateway', { status: 502 }))
    const err = await api('/api/x').catch((e) => e)
    expect(err).toMatchObject({ status: 502, code: 'UNKNOWN' })
  })

  it('401 AUTH_REQUIRED는 로그인 화면 이동 처리를 부른다', async () => {
    fetchMock.mockResolvedValueOnce(json(401, { code: 'AUTH_REQUIRED', message: '로그인이 필요합니다.' }))
    await expect(api('/api/x')).rejects.toMatchObject({ code: 'AUTH_REQUIRED' })
    expect(unauthorized).toHaveBeenCalledOnce()
  })

  it('quiet 호출(로그인 여부 확인)은 401이어도 화면을 옮기지 않는다', async () => {
    fetchMock.mockResolvedValueOnce(json(401, { code: 'AUTH_REQUIRED' }))
    await expect(api('/api/auth/me', { quiet: true })).rejects.toMatchObject({ status: 401 })
    expect(unauthorized).not.toHaveBeenCalled()
  })

  it('403 FORBIDDEN은 화면을 옮기지 않고 오류만 돌려준다', async () => {
    fetchMock.mockResolvedValueOnce(json(403, { code: 'FORBIDDEN', message: '권한이 없습니다.' }))
    await expect(api('/api/x')).rejects.toMatchObject({ code: 'FORBIDDEN' })
    expect(unauthorized).not.toHaveBeenCalled()
    expect(fetchMock).toHaveBeenCalledOnce()
  })

  it('CSRF_INVALID면 토큰을 새로 받고, 세션이 살아 있으면 자동 재전송 없이 오류를 돌려준다', async () => {
    fetchMock
      .mockResolvedValueOnce(json(403, { code: 'CSRF_INVALID' }))
      .mockResolvedValueOnce(json(204))
      .mockResolvedValueOnce(json(200, { role: 'ADMIN' }))
    await expect(api('/api/x', { method: 'POST' })).rejects.toMatchObject({ code: 'CSRF_INVALID' })
    expect(fetchMock.mock.calls.map((c) => c[0])).toEqual(['/api/x', '/api/auth/csrf', '/api/auth/me'])
    expect(unauthorized).not.toHaveBeenCalled()
  })

  it('CSRF_INVALID인데 세션도 만료됐으면 로그인 화면으로 보낸다', async () => {
    fetchMock
      .mockResolvedValueOnce(json(403, { code: 'CSRF_INVALID' }))
      .mockResolvedValueOnce(json(204))
      .mockResolvedValueOnce(json(401, { code: 'AUTH_REQUIRED' }))
    await expect(api('/api/x', { method: 'POST' })).rejects.toMatchObject({ code: 'CSRF_INVALID' })
    expect(unauthorized).toHaveBeenCalledOnce()
  })
})
