import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { api } from '../api/client.js'
import { session } from '../auth/session.js'
import NoticeDetailView from './NoticeDetailView.vue'

vi.mock('../api/client.js', () => ({ api: vi.fn(), ApiError: class extends Error {}, refreshCsrf: vi.fn() }))

const notice = (extra = {}) => ({
  noticeId: 31, rtrvldsuseSeq: '3000238597', productName: '양념 돼지갈비', reason: '대장균 기준 초과',
  businessName: '업체A', barcode: '8809292031349', reportNo: null, mfgDateText: '2026-12-01', expiryText: '2027-06-01',
  productType: '식육가공품', gradeName: '1등급', createdAt: '2026-12-16T09:00:00+09:00',
  firstSeenAt: '2026-12-16T19:30:00+09:00', lastChangedAt: '2026-12-16T19:30:00+09:00',
  matchStatus: 'AI_CANDIDATES', aiStatus: 'SUCCESS', aiRetry: 0,
  aiSummary: { summary: '대장균 초과로 회수한다.', hazardType: '미생물', severityHint: '높음',
    keyIdentifiers: { productName: '양념 돼지갈비', manufacturer: '업체A', mfgDate: null, expiry: null } },
  aiNoMatchReason: null, lastAiError: null, ...extra,
})
const candidate = (id, extra = {}) => ({
  candidateId: id, noticeId: 31, item: { itemCode: `P-00${id}`, name: `품목${id}`, type: 'PRODUCT', virtual: false },
  method: 'AI', confidence: 0.82, evidence: 'searchProducts 결과', status: 'PENDING',
  reviewedBy: null, reviewedAt: null, reviewComment: null, reviewedBeforeChange: false, ...extra,
})
const candidates = (list) => ({ noticeId: 31, matchStatus: 'AI_CANDIDATES', candidates: list, aiGenerated: true })
let app, host, router, server

/** 주소·메서드별 응답. 함수면 호출 때 계산한다 */
function respond(routes) {
  server = routes
  api.mockImplementation((url, options = {}) => {
    const key = `${options.method ?? 'GET'} ${url.split('?')[0]}`
    const handler = server[key]
    if (!handler) return Promise.reject(new Error(`unexpected ${key}`))
    return typeof handler === 'function' ? handler(options) : Promise.resolve(handler)
  })
}

async function mount(role = 'QUALITY_MANAGER') {
  session.user = { role }
  router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/notices', component: { template: '<div />' } },
      { path: '/notices/:id', component: NoticeDetailView },
      { path: '/recalls/:id', component: { template: '<div />' } },
      { path: '/trace', component: { template: '<div />' } },
    ],
  })
  await router.push('/notices/31')
  app = createApp(NoticeDetailView).use(router)
  host = document.createElement('div')
  document.body.append(host)
  app.mount(host)
  await vi.waitFor(() => expect(host.querySelector('h1')).not.toBeNull())
}

const calls = (key) => api.mock.calls.filter(([url, o = {}]) => `${o.method ?? 'GET'} ${url.split('?')[0]}` === key)
const button = (scope, text) => [...scope.querySelectorAll('button')].find((b) => b.textContent.trim() === text)

beforeEach(() => {
  api.mockReset()
})
afterEach(() => {
  app?.unmount()
  host?.remove()
  session.user = null
})

describe('회수 공고 상세', () => {
  it('원문·AI 요약·후보를 보여 주고, 가상 품목과 공고 변경 전 검토를 표시한다', async () => {
    respond({
      'GET /api/notices/31': notice(),
      'GET /api/notices/31/candidates': candidates([
        candidate(1, { item: { itemCode: 'P-001', name: '양념 돼지갈비 1kg', type: 'PRODUCT', virtual: true } }),
        candidate(2, { method: 'RULE_BARCODE', confidence: null, status: 'ACCEPTED', reviewedBy: '품질 담당',
          reviewedAt: '2026-12-15T10:00:00+09:00', reviewedBeforeChange: true }),
      ]),
    })
    await mount()

    expect(host.textContent).toContain('대장균 초과로 회수한다.')
    expect(host.textContent).toContain('위해 유형 미생물')
    expect(host.textContent).toContain('8809292031349')
    const rows = host.querySelectorAll('tbody tr')
    expect(rows[0].textContent).toContain('가상 데이터(시연용)')
    expect(rows[0].textContent).toContain('82%')
    expect(rows[0].querySelector('a').getAttribute('href')).toContain('/trace?itemCode=P-001')
    expect(rows[1].textContent).toContain('바코드 일치')
    expect(rows[1].textContent).toContain('공고 변경 전 검토')
    expect(button(rows[0], '채택')).toBeDefined()
    expect(button(rows[1], '채택')).toBeUndefined()
  })

  it('요약에 실패한 공고는 "요약 실패-원문 참조"와 실패 사유를, 매칭 실패면 수동 검색 안내를 보여 준다', async () => {
    respond({
      'GET /api/notices/31': notice({ aiStatus: 'AI_FAILED', aiRetry: 2, aiSummary: null, matchStatus: 'MANUAL_REQUIRED',
        lastAiError: 'AI 호출 실패: SocketTimeoutException' }),
      'GET /api/notices/31/candidates': candidates([]),
    })
    await mount()

    expect(host.textContent).toContain('요약 실패 — 원문을 참조하세요.')
    expect(host.textContent).toContain('2회 실패')
    expect(host.textContent).toContain('SocketTimeoutException')
    expect(host.textContent).toContain('수동 검색으로 후보를 추가하세요')
    expect(host.textContent).toContain('대장균 기준 초과')
  })

  it('관리자는 읽기 전용이다: 검토·수동 검색·회수 건 등록이 없다', async () => {
    respond({ 'GET /api/notices/31': notice(), 'GET /api/notices/31/candidates': candidates([candidate(1)]) })
    await mount('ADMIN')

    expect(button(host, '채택')).toBeUndefined()
    expect(button(host, '회수 건 등록')).toBeUndefined()
    expect(host.textContent).not.toContain('품목 수동 검색')
  })

  it('채택하면 코멘트와 함께 요청하고 후보를 다시 읽는다', async () => {
    let state = 'PENDING'
    respond({
      'GET /api/notices/31': notice(),
      'GET /api/notices/31/candidates': () => Promise.resolve(candidates([candidate(1, { status: state })])),
      'POST /api/candidates/1/review': () => { state = 'ACCEPTED'; return Promise.resolve(candidate(1, { status: 'ACCEPTED' })) },
    })
    await mount()

    const input = host.querySelector('tbody input')
    input.value = '제품명 일치'
    input.dispatchEvent(new Event('input'))
    button(host.querySelector('tbody'), '채택').click()

    await vi.waitFor(() => expect(host.querySelector('tbody').textContent).toContain('검토 완료'))
    expect(calls('POST /api/candidates/1/review')[0][1].body).toEqual({ decision: 'ACCEPT', comment: '제품명 일치' })
    expect(calls('GET /api/notices/31/candidates')).toHaveLength(2)
  })

  it('이미 검토된 후보(409)면 안내하고 최신 후보를 다시 읽는다', async () => {
    let reviewed = false
    respond({
      'GET /api/notices/31': notice(),
      'GET /api/notices/31/candidates': () => Promise.resolve(candidates([candidate(1, reviewed ? { status: 'REJECTED' } : {})])),
      'POST /api/candidates/1/review': () => {
        reviewed = true
        return Promise.reject(Object.assign(new Error('이미 검토된 후보입니다. 최신 상태를 다시 확인하세요.'), { status: 409 }))
      },
    })
    await mount()

    button(host.querySelector('tbody'), '채택').click()

    await vi.waitFor(() => expect(host.querySelector('[role="alert"]').textContent).toContain('이미 검토된 후보'))
    await vi.waitFor(() => expect(host.querySelector('tbody').textContent).toContain('기각'))
  })

  it('수동 검색 결과를 후보로 추가하고, 이미 후보인 품목은 추가 버튼을 막는다', async () => {
    let list = [candidate(1)]
    respond({
      'GET /api/notices/31': notice({ matchStatus: 'NO_MATCH', aiNoMatchReason: '자사 품목 없음' }),
      'GET /api/notices/31/candidates': () => Promise.resolve(candidates(list)),
      'GET /api/items/search': { content: [
        { itemCode: 'P-001', itemType: 'PRODUCT', name: '품목1', category: null, supplierName: null },
        { itemCode: 'M-001', itemType: 'MATERIAL', name: '볶음참깨', category: null, supplierName: '참깨상회' },
      ] },
      'POST /api/notices/31/candidates': () => {
        list = [...list, candidate(2, { item: { itemCode: 'M-001', name: '볶음참깨', type: 'MATERIAL', virtual: false }, method: 'MANUAL', confidence: null })]
        return Promise.resolve(list[1])
      },
    })
    await mount()
    expect(host.textContent).toContain('AI 판단: 자사 품목 없음')

    const q = host.querySelector('input[aria-label="품목명"]')
    q.value = '참깨'
    q.dispatchEvent(new Event('input'))
    host.querySelector('form.search').dispatchEvent(new Event('submit'))
    await vi.waitFor(() => expect(host.querySelectorAll('.results li')).toHaveLength(2))
    expect(calls('GET /api/items/search')[0][0]).toContain('q=%EC%B0%B8%EA%B9%A8')

    const [existing, material] = host.querySelectorAll('.results li')
    expect(existing.querySelector('button').disabled).toBe(true)
    material.querySelector('button').click()

    await vi.waitFor(() => expect(host.querySelectorAll('tbody tr')).toHaveLength(2))
    expect(calls('POST /api/notices/31/candidates')[0][1].body).toEqual({ itemCode: 'M-001' })
    expect(host.querySelector('tbody').textContent).toContain('수동 추가')
  })

  it('채택한 후보가 있어야 회수 건을 등록할 수 있고, 등록하면 생성된 회수 건 상세로 간다', async () => {
    respond({
      'GET /api/notices/31': notice(),
      'GET /api/notices/31/candidates': candidates([candidate(1), candidate(2, { status: 'ACCEPTED' }), candidate(3, { status: 'ACCEPTED' })]),
      'POST /api/recalls': { caseId: 7 },
    })
    await mount()

    const register = button(host, '회수 건 등록')
    expect(register.disabled).toBe(false)
    register.click()

    await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/recalls/7'))
    expect(calls('POST /api/recalls')[0][1].body).toEqual({ noticeId: 31, candidateIds: [2, 3] })
  })

  it('채택한 후보가 없으면 회수 건 등록 버튼이 비활성이다', async () => {
    respond({ 'GET /api/notices/31': notice(), 'GET /api/notices/31/candidates': candidates([candidate(1)]) })
    await mount()

    expect(button(host, '회수 건 등록').disabled).toBe(true)
    expect(host.textContent).toContain('채택한 후보가 있어야 등록할 수 있습니다.')
  })

  it('없는 공고는 목록으로 돌아가라고 안내한다', async () => {
    api.mockRejectedValue(Object.assign(new Error('공고를 찾을 수 없습니다.'), { status: 404 }))
    session.user = { role: 'QUALITY_MANAGER' }
    router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/notices/:id', component: NoticeDetailView }, { path: '/notices', component: { template: '<div />' } }] })
    await router.push('/notices/999')
    app = createApp(NoticeDetailView).use(router)
    host = document.createElement('div')
    document.body.append(host)
    app.mount(host)
    await nextTick()

    await vi.waitFor(() => expect(host.querySelector('[role="alert"]').textContent).toContain('목록에서 다시 선택하세요'))
  })
})
