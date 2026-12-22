import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { api } from '../api/client.js'
import InventoryView from './InventoryView.vue'

vi.mock('../api/client.js', () => ({ api: vi.fn() }))

const summary = {
  content: [{ code: 'F01', qtyByUnit: { EA: 4, KG: 1.25 } }],
  page: 0, size: 50, total: 55, dataAsOf: '2026-12-18T00:00:00Z',
}
const lots = {
  content: [{ siteCode: 'F01', itemCode: 'P01', itemName: '품목', lotId: 1, lotNo: 'L01',
    qty: 0, unit: 'EA', mfgDate: '2026-12-01', expiryDate: '2026-12-31' }],
  page: 0, size: 50, total: 1, dataAsOf: null,
}
let app, host, router

async function mount(path) {
  router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/inventory', component: InventoryView },
      { path: '/trace', component: { template: '<div />' } },
    ],
  })
  await router.push(path)
  app = createApp(InventoryView).use(router)
  host = document.createElement('div')
  document.body.append(host)
  app.mount(host)
  await nextTick()
}

function params() {
  return new URL(api.mock.lastCall[0], 'http://localhost').searchParams
}

beforeEach(() => api.mockReset())
afterEach(() => {
  app?.unmount()
  host?.remove()
})

describe('재고 조회', () => {
  it('사업장별 합계를 단위별로 표시하고 적용된 필터로 다음 페이지를 요청한다', async () => {
    api.mockResolvedValueOnce(summary).mockResolvedValueOnce({ ...summary, page: 1 })
    await mount('/inventory?itemCode=P01')
    expect(params().get('groupBy')).toBe('site')
    expect(params().get('includeZero')).toBe('false')
    expect(host.textContent).toContain('전체 55건')
    expect(host.textContent).toContain('KST')
    expect([...host.querySelectorAll('td')].slice(1).map(cell => cell.textContent)).toEqual(['4', '1.25'])
    host.querySelector('nav button:last-child').click()
    await vi.waitFor(() => expect(params().get('page')).toBe('1'))
    expect(params().get('itemCode')).toBe('P01')
  })

  it('LOT 필터와 잔량 0을 적용하고 품목 코드와 LOT 번호를 추적 화면에 넘긴다', async () => {
    api.mockResolvedValue(lots)
    await mount('/inventory?groupBy=lot&siteCode=F01&itemCode=P01&lotNo=L01&includeZero=true')
    expect(api.mock.lastCall[0]).toContain('/api/inventory?')
    expect(Object.fromEntries(params())).toMatchObject({ siteCode: 'F01', itemCode: 'P01', lotNo: 'L01', includeZero: 'true' })
    expect(host.textContent).toContain('0 EA')
    expect(host.textContent).toContain('2026-12-31')
    expect(host.querySelector('tbody a').getAttribute('href')).toBe('/trace?lotNo=L01&itemCode=P01')
  })

  it('적재 전 0건 카드에서 진입하면 최신 전체 건수와 갱신 안내를 표시한다', async () => {
    api.mockResolvedValue({ ...summary, total: 2 })
    await mount('/inventory?groupBy=site&cardCount=0&cardAsOf')
    expect(host.textContent).toContain('전체 2건')
    expect(host.textContent).toContain('데이터가 갱신되어 카드 0건 → 현재 2건')
    expect(params().has('cardCount')).toBe(false)
    expect(params().has('cardAsOf')).toBe(false)
    host.querySelector('tbody button').click()
    await vi.waitFor(() => expect(router.currentRoute.value.query.groupBy).toBe('lot'))
    expect(router.currentRoute.value.query).not.toHaveProperty('cardCount')
    expect(host.textContent).not.toContain('데이터가 갱신되어')
  })

  it('품목별 집계에서 LOT 상세로 이동한다', async () => {
    api.mockResolvedValueOnce({ ...summary, content: [{ code: 'P01', qtyByUnit: { EA: 4 } }] })
      .mockResolvedValueOnce(lots)
    await mount('/inventory?groupBy=item&siteCode=F01&includeZero=true')
    expect(params().get('groupBy')).toBe('item')
    host.querySelector('tbody button').click()
    await vi.waitFor(() => expect(api.mock.lastCall[0]).toContain('/api/inventory?'))
    expect(Object.fromEntries(params())).toMatchObject({ siteCode: 'F01', itemCode: 'P01', includeZero: 'true' })
  })

  it('오류를 안내하고 같은 조건으로 다시 조회해 빈 결과를 표시한다', async () => {
    api.mockRejectedValueOnce(new Error('권한이 없습니다.'))
      .mockResolvedValueOnce({ ...summary, content: [], total: 0, dataAsOf: null })
    await mount('/inventory?siteCode=F01')
    expect(host.querySelector('[role="alert"]').textContent).toBe('권한이 없습니다.')
    host.querySelector('.inventory-error button').click()
    await vi.waitFor(() => expect(host.textContent).toContain('조건에 맞는 재고가 없습니다.'))
    expect(api.mock.calls[0][0]).toBe(api.mock.calls[1][0])
  })

  it('늦게 도착한 이전 결과가 새 조건의 표를 덮어쓰지 않는다', async () => {
    let finishOldRequest
    api.mockImplementationOnce(() => new Promise(resolve => { finishOldRequest = resolve }))
      .mockResolvedValueOnce(lots)
    await mount('/inventory')
    await router.push('/inventory?groupBy=lot')
    await vi.waitFor(() => expect(host.textContent).toContain('L01'))
    finishOldRequest(summary)
    await Promise.resolve()
    await nextTick()
    expect(host.textContent).toContain('L01')
    expect(host.textContent).not.toContain('55건')
  })
})
