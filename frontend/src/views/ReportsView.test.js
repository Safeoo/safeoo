import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { api } from '../api/client.js'
import ReportsView from './ReportsView.vue'

vi.mock('../api/client.js', () => ({ api: vi.fn() }))

const reports = {
  content: [
    { reportId: 3, reportType: 'RISK_BRIEF', reportDate: '2026-12-18', status: 'SUCCESS', createdAt: '2026-12-18T19:33:05+09:00', jobExecutionId: 13, downloadable: true },
    { reportId: 2, reportType: 'RISK_BRIEF', reportDate: '2026-12-17', status: 'FAILED', createdAt: '2026-12-17T19:32:00+09:00', jobExecutionId: 12, downloadable: false },
  ],
  page: 0, size: 50, total: 2, dataAsOf: '2026-12-18T19:33:05+09:00',
}
let app, host, router

async function mount(path) {
  router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/reports', component: ReportsView }] })
  await router.push(path)
  app = createApp(ReportsView).use(router)
  host = document.createElement('div')
  document.body.append(host)
  app.mount(host)
  await vi.waitFor(() => expect(host.querySelector('[aria-busy="false"]')).not.toBeNull())
}

const params = () => new URL(api.mock.lastCall[0], 'http://localhost').searchParams

beforeEach(() => {
  api.mockReset()
})
afterEach(() => {
  app?.unmount()
  host?.remove()
})

describe('보고서', () => {
  it('일자별 보고서와 생성 상태를 보여 주고, 성공한 보고서만 PDF 링크를 준다', async () => {
    api.mockResolvedValue(reports)
    await mount('/reports')

    expect(api.mock.lastCall[0]).toContain('/api/reports?')
    const rows = host.querySelectorAll('tbody tr')
    expect(rows[0].textContent).toContain('일일 위험 브리핑')
    expect(rows[0].textContent).toContain('생성 완료')
    const link = rows[0].querySelector('a')
    expect(link.getAttribute('href')).toBe('/api/reports/3/file')
    expect(link.getAttribute('download')).toBe('20261218_risk_brief.pdf')
    expect(rows[1].textContent).toContain('생성 실패')
    expect(rows[1].querySelector('a')).toBeNull()
    expect(rows[1].querySelector('.badge.warn')).not.toBeNull()
    expect(host.textContent).toContain('전체 2건')
  })

  it('기간 조건을 주소와 API에 넘긴다', async () => {
    api.mockResolvedValue(reports)
    await mount('/reports?from=2026-12-16&to=2026-12-18&page=1')

    expect(params().get('from')).toBe('2026-12-16')
    expect(params().get('to')).toBe('2026-12-18')
    expect(params().get('page')).toBe('1')
  })

  it('보고서가 없으면 생성 시점을 안내한다', async () => {
    api.mockResolvedValue({ content: [], page: 0, size: 50, total: 0, dataAsOf: null })
    await mount('/reports')

    expect(host.textContent).toContain('매일 19:30 공고 수집 뒤 만들어집니다')
  })
})
