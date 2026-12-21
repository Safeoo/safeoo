import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { api } from '../api/client.js'
import NoticeListView from './NoticeListView.vue'

vi.mock('../api/client.js', () => ({ api: vi.fn() }))

const row = (id, extra = {}) => ({
  noticeId: id, rtrvldsuseSeq: `S${id}`, productName: `제품${id}`, businessName: '업체', gradeName: '1등급',
  createdAt: '2027-05-10T09:00:00+09:00', firstSeenAt: '2027-05-10T19:30:00+09:00', lastChangedAt: '2027-05-10T19:30:00+09:00',
  matchStatus: 'RULE_MATCHED', aiStatus: 'SUCCESS', hazardType: '미생물', severityHint: '높음',
  candidateCount: 3, pendingCount: 2, ...extra,
})
const page = (content, extra = {}) => ({ content, page: 0, size: 50, total: content.length, dataAsOf: '2027-05-15T09:59:10+09:00', ...extra })
let app, host, router

async function mount(path) {
  router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/notices', component: NoticeListView },
      { path: '/notices/:id', component: { template: '<div />' } },
    ],
  })
  await router.push(path)
  app = createApp(NoticeListView).use(router)
  host = document.createElement('div')
  document.body.append(host)
  app.mount(host)
  await vi.waitFor(() => expect(host.querySelector('[aria-busy="false"]')).not.toBeNull())
}

const params = () => new URL(api.mock.lastCall[0], 'http://localhost').searchParams
const select = (label) => [...host.querySelectorAll('label')].find((l) => l.textContent.includes(label)).querySelector('select')

beforeEach(() => {
  api.mockReset()
})
afterEach(() => {
  app?.unmount()
  host?.remove()
})

describe('회수 공고 목록', () => {
  it('대시보드 카드의 초기 필터를 그대로 API에 넘기고, 최초 수집 조건을 표시한다', async () => {
    api.mockResolvedValue(page([row(1)]))
    await mount('/notices?firstSeenFrom=2027-05-09T00:00%2B09:00&firstSeenTo=2027-05-15T10:00%2B09:00')

    expect(api.mock.lastCall[0]).toContain('/api/notices?')
    expect(params().get('firstSeenFrom')).toBe('2027-05-09T00:00+09:00')
    expect(params().get('firstSeenTo')).toBe('2027-05-15T10:00+09:00')
    expect(params().get('page')).toBe('0')
    expect(host.querySelector('.chip').textContent).toContain('최초 수집')
    expect(host.textContent).toContain('전체 1건')
    expect(host.textContent).toContain('(KST)')
  })

  it('행마다 매칭 상태·AI 요약·대기/전체 후보 수를 보여 주고 상세로 연결한다', async () => {
    api.mockResolvedValue(page([
      row(1),
      row(2, { matchStatus: 'MANUAL_REQUIRED', aiStatus: 'AI_FAILED', hazardType: null, severityHint: null, candidateCount: 0, pendingCount: 0 }),
    ]))
    await mount('/notices')

    const rows = host.querySelectorAll('tbody tr')
    expect(rows[0].textContent).toContain('규칙 일치')
    expect(rows[0].textContent).toContain('미생물 · 높음')
    expect(rows[0].textContent.replace(/\s+/g, ' ')).toContain('2 / 3')
    expect(rows[0].querySelector('a').getAttribute('href')).toBe('/notices/1')
    expect(rows[1].textContent).toContain('수동 확인 필요')
    expect(rows[1].textContent).toContain('요약 실패')
    expect(rows[1].querySelector('.badge.warn')).not.toBeNull()
  })

  it('조건을 바꾸면 첫 페이지부터 다시 조회하고, 페이지 이동은 조건을 유지한다', async () => {
    api.mockResolvedValue(page([row(1)], { total: 120 }))
    await mount('/notices?candidateStatus=PENDING&page=1')
    expect(params().get('page')).toBe('1')
    expect(params().get('candidateStatus')).toBe('PENDING')

    const status = select('매칭 상태')
    status.value = 'AI_FAILED'
    status.dispatchEvent(new Event('change'))
    await vi.waitFor(() => expect(params().get('matchStatus')).toBe('AI_FAILED'))
    expect(params().get('page')).toBe('0')
    expect(params().get('candidateStatus')).toBe('PENDING')

    host.querySelector('nav button:last-child').click()
    await vi.waitFor(() => expect(params().get('page')).toBe('1'))
    expect(params().get('matchStatus')).toBe('AI_FAILED')
  })

  it('카드보다 목록 기준 시각이 최신이고 건수가 다르면 갱신 안내를 보여 준다(§9.1)', async () => {
    api.mockResolvedValue(page([row(1), row(2)], { total: 14, dataAsOf: '2027-05-15T10:05:00+09:00' }))
    await mount('/notices?candidateStatus=PENDING&cardCount=12&cardAsOf=2027-05-15T10:00%2B09:00')

    expect(host.querySelector('.update-note').textContent).toContain('카드 12건 → 현재 14건')
    expect(params().has('cardCount')).toBe(false)
  })

  it('건수가 같으면 안내하지 않고, 결과가 없으면 빈 결과를 알린다', async () => {
    api.mockResolvedValue(page([], { total: 0 }))
    await mount('/notices?cardCount=0&cardAsOf=2027-05-15T09:00%2B09:00')

    expect(host.querySelector('.update-note')).toBeNull()
    expect(host.textContent).toContain('조건에 맞는 공고가 없습니다.')
  })

  it('조회 오류는 서버의 필드 메시지를 보여 주고 다시 조회할 수 있다', async () => {
    api.mockRejectedValueOnce({ message: '입력을 확인하세요.', details: [{ field: 'to', message: '종료일은 시작일과 같거나 이후여야 합니다.' }] })
      .mockResolvedValueOnce(page([row(1)]))
    await mount('/notices?from=2027-05-14&to=2027-05-12')

    expect(host.querySelector('[role="alert"]').textContent).toContain('종료일은')
    host.querySelector('.notice-error button').click()
    await nextTick()
    await vi.waitFor(() => expect(host.textContent).toContain('전체 1건'))
  })
})
