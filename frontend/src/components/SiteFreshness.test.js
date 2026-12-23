import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp } from 'vue'
import { api } from '../api/client.js'
import SiteFreshness from './SiteFreshness.vue'

vi.mock('../api/client.js', () => ({ api: vi.fn() }))

const freshAt = '2026-12-18T10:00:00+09:00'
const txnAt = '2026-12-18T09:45:00+09:00'
let app, host

function mount() {
  app = createApp(SiteFreshness)
  host = document.createElement('div')
  document.body.append(host)
  app.mount(host)
}

beforeEach(() => { api.mockReset() })
afterEach(() => {
  app?.unmount()
  host?.remove()
})

describe('사업장 데이터 최신성', () => {
  it('원천 기준 시각과 사업장별 파일·거래 시각, 미수신, 지연, 누락을 표시한다', async () => {
    api.mockResolvedValue({
      dataAsOf: freshAt,
      content: [
        { siteCode: 'F01', siteName: '공장', status: 'FRESH', lastFileAt: freshAt, lastTxnAt: txnAt, lastSeq: 6, missingSeq: '3,5' },
        { siteCode: 'D01', siteName: '센터', status: 'STALE', expectedIntervalMin: 30, lastFileAt: txnAt, lastTxnAt: null },
        { siteCode: 'D02', siteName: '미수신 센터', status: 'NO_DATA', lastFileAt: null, lastTxnAt: null },
      ],
    })
    mount()
    await vi.waitFor(() => expect(host.querySelectorAll('tbody tr')).toHaveLength(3))
    const [fresh, stale, missing] = host.querySelectorAll('tbody tr')
    expect(api).toHaveBeenCalledWith('/api/freshness')
    expect([...fresh.querySelectorAll('time')].map(node => node.dateTime)).toEqual([freshAt, txnAt])
    expect(host.querySelector('time').dateTime).toBe(freshAt)
    expect(fresh.textContent).toContain('정상')
    expect(fresh.textContent).toContain('누락 3,5')
    expect(stale.textContent).toContain('수신 지연')
    expect(stale.textContent).toContain('기대 주기 30분의 2배 초과')
    expect(missing.querySelector('.feed-status').textContent).toBe('미수신')
    expect(missing.querySelectorAll('time')).toHaveLength(0)
  })

  it('조회 실패 후 새로고침으로 빈 결과를 표시한다', async () => {
    api.mockRejectedValueOnce(new Error('조회 오류')).mockResolvedValueOnce({ dataAsOf: null, content: [] })
    mount()
    await vi.waitFor(() => expect(host.querySelector('[role="alert"]').textContent).toBe('조회 오류'))
    host.querySelector('button').click()
    await vi.waitFor(() => expect(host.textContent).toContain('등록된 사업장이 없습니다.'))
    expect(host.textContent).toContain('수신 기록 없음')
    expect(api).toHaveBeenCalledTimes(2)
  })

  it('모두 정상이면 표를 접고, 이상이 있으면 펼쳐서 그 사업장을 먼저 보인다', async () => {
    const site = (siteCode, extra) => ({ siteCode, siteName: siteCode, status: 'FRESH', lastFileAt: freshAt, lastTxnAt: txnAt, lastSeq: 1, ...extra })
    api.mockResolvedValueOnce({ dataAsOf: freshAt, content: [site('D01'), site('D02')] })
      .mockResolvedValueOnce({ dataAsOf: freshAt, content: [site('D01'), site('D02', { status: 'STALE' })] })
    mount()
    await vi.waitFor(() => expect(host.querySelector('details')).toBeTruthy())
    expect(host.querySelector('details').open).toBe(false)
    expect(host.querySelector('.freshness-counts').textContent).toContain('정상 2')
    host.querySelector('button').click()
    await vi.waitFor(() => expect(host.querySelector('details')?.open).toBe(true))
    expect(host.querySelector('tbody tr').textContent).toContain('D02')
  })
})
