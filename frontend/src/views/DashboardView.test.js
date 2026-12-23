import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { api } from '../api/client.js'
import { session } from '../auth/session.js'
import DashboardView from './DashboardView.vue'

vi.mock('../api/client.js', () => ({ api: vi.fn(), ApiError: class extends Error {}, refreshCsrf: vi.fn() }))

const asOf = '2027-05-15T09:30:00+09:00'
const card = (key, count, extra = {}) => ({ key, count, expiredCount: null, dataAsOf: asOf, feedWarning: false, filter: {}, ...extra })
const adminDashboard = {
  cards: [
    card('INVENTORY_SUMMARY', 2, { feedWarning: true, filter: { groupBy: 'site' } }),
    card('EXPIRING', 3, { expiredCount: 1, feedWarning: true, filter: { baseDate: '2027-05-15', days: '30' } }),
    card('TRANSFER_DISCREPANCY', 0, { feedWarning: true, filter: { tab: 'discrepancies' } }),
    card('NEW_NOTICES', 2, { dataAsOf: null, filter: { firstSeenFrom: '2027-05-09T00:00+09:00', firstSeenTo: '2027-05-15T10:00+09:00' } }),
    card('PENDING_REVIEW', 2, { filter: { candidateStatus: 'PENDING' } }),
  ],
  freshness: { staleSites: 1, noDataSites: 2, missingSeqSites: 0, warning: true, dataAsOf: asOf },
}
let app, host, router

/** 대시보드 API와 아래 최신성 표(/api/freshness)를 주소로 나눠 응답한다 */
function respond(dashboard) {
  api.mockImplementation((url) => (url === '/api/ops/dashboard'
    ? dashboard()
    : Promise.resolve({ dataAsOf: null, content: [] })))
}

async function mount(role) {
  session.user = { role }
  router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/:any(.*)*', component: DashboardView }] })
  await router.push('/dashboard')
  app = createApp(DashboardView).use(router)
  host = document.createElement('div')
  document.body.append(host)
  app.mount(host)
}

const cardEl = (key) => host.querySelector(`[data-card="${key}"]`)
const hrefOf = (key) => new URL(cardEl(key).getAttribute('href'), 'http://localhost')

beforeEach(() => api.mockReset())
afterEach(() => {
  app?.unmount()
  host?.remove()
  session.user = null
})

describe('대시보드 (SCR-02)', () => {
  it('카드마다 건수·기준 시각을 보여 주고, 데이터가 없으면 0건이다', async () => {
    respond(() => Promise.resolve(adminDashboard))
    await mount('ADMIN')
    await vi.waitFor(() => expect(host.querySelectorAll('[data-card]')).toHaveLength(5))
    expect([...host.querySelectorAll('[data-card] strong')].map((el) => el.textContent))
      .toEqual(['재고 요약', '소비기한 임박', '이동 불일치', '신규 공고', '검토 대기'])
    expect(cardEl('EXPIRING').textContent).toContain('3건')
    expect(cardEl('EXPIRING').textContent).toContain('만료 1건 별도')
    expect(cardEl('TRANSFER_DISCREPANCY').textContent).toContain('0건')
    expect(cardEl('INVENTORY_SUMMARY').querySelector('time').dateTime).toBe(asOf)
    expect(cardEl('NEW_NOTICES').textContent).toContain('시각 없음')
  })

  it('카드를 누르면 응답의 초기 필터를 그대로 연결 목록의 쿼리로 넘긴다', async () => {
    respond(() => Promise.resolve(adminDashboard))
    await mount('ADMIN')
    await vi.waitFor(() => expect(cardEl('EXPIRING')).toBeTruthy())
    expect(hrefOf('EXPIRING').pathname).toBe('/inventory/expiring')
    expect(Object.fromEntries(hrefOf('EXPIRING').searchParams)).toEqual({ baseDate: '2027-05-15', days: '30', cardCount: '3', cardAsOf: asOf })
    expect(hrefOf('TRANSFER_DISCREPANCY').pathname).toBe('/inventory/movements')
    expect(hrefOf('TRANSFER_DISCREPANCY').searchParams.get('tab')).toBe('discrepancies')
    expect(Object.fromEntries(hrefOf('NEW_NOTICES').searchParams))
      .toEqual({ firstSeenFrom: '2027-05-09T00:00+09:00', firstSeenTo: '2027-05-15T10:00+09:00', cardCount: '2', cardAsOf: '' })
    expect(hrefOf('TRANSFER_DISCREPANCY').searchParams.get('cardCount')).toBe('0')
    expect(hrefOf('PENDING_REVIEW').searchParams.get('candidateStatus')).toBe('PENDING')
  })

  it('수신 이상 사업장이 있으면 안내와 재고 카드의 최신성 경고 배지를 보여 준다', async () => {
    respond(() => Promise.resolve(adminDashboard))
    await mount('ADMIN')
    await vi.waitFor(() => expect(cardEl('INVENTORY_SUMMARY')).toBeTruthy())
    expect(host.querySelector('.freshness-alert').textContent).toContain('미수신 2 · 지연 1 · 순번 누락 0')
    const badged = [...host.querySelectorAll('[data-card]')].filter((el) => el.querySelector('.badge'))
      .map((el) => el.dataset.card)
    expect(badged).toEqual(['INVENTORY_SUMMARY', 'EXPIRING', 'TRANSFER_DISCREPANCY'])
  })

  it('불러오는 동안 역할에 맞는 카드 자리를 보여 주고, 실패하면 다시 조회할 수 있다', async () => {
    let fail
    respond(() => new Promise((_, reject) => { fail = reject }))
    await mount('QUALITY_MANAGER')
    await vi.waitFor(() => expect(host.querySelectorAll('.skeleton')).toHaveLength(3))
    expect([...host.querySelectorAll('.skeleton strong')].map((el) => el.textContent)).toEqual(['재고 요약', '신규 공고', '검토 대기'])
    fail(new Error('서버 오류'))
    await vi.waitFor(() => expect(host.querySelector('[role="alert"]').textContent).toBe('서버 오류'))
    respond(() => Promise.resolve({ cards: [card('INVENTORY_SUMMARY', 4)], freshness: { warning: false } }))
    host.querySelector('.dashboard-error button').click()
    await vi.waitFor(() => expect(cardEl('INVENTORY_SUMMARY').textContent).toContain('4건'))
    expect(host.querySelector('.freshness-alert')).toBeNull()
  })
})
