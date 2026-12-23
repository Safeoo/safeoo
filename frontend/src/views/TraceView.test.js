import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createApp, nextTick } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { api } from '../api/client.js'
import TraceView from './TraceView.vue'
vi.mock('../api/client.js', () => ({ api: vi.fn() }))
let app, host
beforeEach(() => { api.mockReset() })
afterEach(() => { app?.unmount(); host?.remove() })
async function mount(query) {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/trace', component: TraceView }] })
  await router.push(`/trace?${query}`)
  host = document.createElement('div'); document.body.append(host)
  app = createApp(TraceView).use(router); app.mount(host)
}
it('정추적에서 완제품 납품과 이동 경로 및 순납품량을 표시한다', async () => {
  api.mockImplementation(async path => path.includes('/lots/') ? [{
    lotNo: 'M1', itemCode: 'M', relatedLotNo: 'P1', relatedItemCode: 'P', productionNo: 'PR1', qtyUsed: 2,
    movements: [{ shipmentNo: 'S1', fromSite: 'F01', toSite: 'D01', qtyOut: 10, qtyIn: 10, status: 'RECEIVED' }],
    netDeliveries: [{ customerCode: 'C1', netQty: 8 }],
  }] : { content: [{ txnId: 1, lotNo: 'P1', customerCode: 'C1', txnType: 'DELIVERY', qty: -10, unit: 'EA', occurredAt: '2026-12-21T10:00:00+09:00' }], total: 1, size: 200 })
  await mount('lotNo=M1&direction=forward')
  await vi.waitFor(() => expect(host.textContent).toContain('순납품량: 8'))
  expect(host.textContent).toContain('F01 → D01')
  expect(host.textContent).toContain('입고 완료')
  expect(host.textContent).toContain('납품처 1곳')
  expect(host.textContent).not.toMatch(/genealogy|RECEIVED|DELIVERY/)
  expect(api.mock.calls.some(([path]) => path.includes('/deliveries?lotNo=P1'))).toBe(true)
})
it('빈 계보를 표시하고 정추적 납품 요청을 생략한다', async () => {
  api.mockResolvedValue([])
  await mount('lotNo=M1&direction=forward')
  await vi.waitFor(() => expect(host.textContent).toContain('연결된 LOT가 없습니다.'))
  expect(api.mock.calls.every(([path]) => path.includes('/lots/'))).toBe(true)
})
it('서버 오류를 화면에 표시한다', async () => {
  api.mockRejectedValue(new Error('조회 실패'))
  await mount('lotNo=M1&direction=forward')
  await vi.waitFor(() => expect(host.querySelector('[role="alert"]')?.textContent).toBe('조회 실패'))
})
it('필터 제출 때 추적과 납품을 각각 한 번만 조회한다', async () => {
  api.mockImplementation(async path => path.includes('/lots/')
    ? [{ lotNo: 'P1', itemCode: 'P', relatedLotNo: 'M1', relatedItemCode: 'M', productionNo: 'PR1' }]
    : { content: [], total: 0, size: 200 })
  await mount('lotNo=P1&direction=backward')
  await vi.waitFor(() => expect(api).toHaveBeenCalledTimes(2))
  api.mockClear()

  const input = host.querySelector('input')
  input.value = 'P2'; input.dispatchEvent(new Event('input', { bubbles: true }))
  await nextTick()
  host.querySelector('form').dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))

  await vi.waitFor(() => expect(api).toHaveBeenCalledTimes(2))
  expect(api.mock.calls.filter(([path]) => path.includes('/lots/'))).toHaveLength(1)
  expect(api.mock.calls.filter(([path]) => path.includes('/deliveries?'))).toHaveLength(1)
})
it('역추적에서 같은 완제품의 원재료를 한 묶음으로 모으고 납품처를 수량순으로 보인다', async () => {
  const row = (relatedLotNo) => ({ lotNo: 'P1', itemCode: 'P', relatedLotNo, relatedItemCode: 'M', productionNo: 'PR1', siteCode: 'F01', supplierCode: 'S1', qtyUsed: 2,
    movements: [], netDeliveries: [{ customerCode: 'C1', netQty: 3 }, { customerCode: 'C2', netQty: 9 }] })
  api.mockImplementation(async path => path.includes('/lots/') ? [row('M1'), row('M2')] : { content: [], total: 0, size: 200 })
  await mount('lotNo=P1&direction=backward')
  await vi.waitFor(() => expect(host.querySelectorAll('.flow-panel')).toHaveLength(1))
  expect(host.textContent).toContain('원재료 2종')
  expect(host.textContent).toContain('순납품량: 12')
  expect([...host.querySelectorAll('.customers li')].map(li => li.textContent)).toEqual(['C29', 'C13'])
})
