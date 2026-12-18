import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { api } from '../api/client.js'
import { session } from '../auth/session.js'
import InventoryActivityView from './InventoryActivityView.vue'

vi.mock('../api/client.js', () => ({ api: vi.fn() }))

const path = '/inventory/movements'
const date = '2026-12-18T17:00:00+09:00'
let app, host, router

function response(page = 0) {
  return {
    page, size: 50, total: 51, dataAsOf: date,
    content: [{ txnId: 10 - page, sourceTxnId: 'TX-' + page, siteCode: 'F01', itemCode: 'I01',
      lotNo: 'L01', txnType: 'XFER_OUT', qtyDelta: -3, unit: 'EA', occurredAt: date }],
  }
}

async function mount(query = '', role = 'INVENTORY_MANAGER') {
  session.user = { role }
  router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path, component: InventoryActivityView,
      meta: { screen: 'SCR-05', menu: { label: { ADMIN: '이동 불일치' } } } }],
  })
  await router.push(path + query)
  host = document.createElement('div')
  document.body.append(host)
  app = createApp(InventoryActivityView).use(router)
  app.mount(host)
}

function params() {
  return Object.fromEntries(new URL(api.mock.lastCall[0], 'http://localhost').searchParams)
}

beforeEach(() => { api.mockReset() })
afterEach(() => {
  app?.unmount()
  host?.remove()
  session.user = null
})

describe('재고 변동 이력', () => {
  it('사업장·LOT·기간 필터를 유지하고 전체 건수와 거래 시각을 표시하며 페이지를 이동한다', async () => {
    api.mockResolvedValueOnce(response()).mockResolvedValueOnce(response(1))
    await mount('?siteCode=F01&lotNo=L01&from=2026-12-18&to=2026-12-18')
    await vi.waitFor(() => expect(host.textContent).toContain('전체 51건'))
    const filters = { siteCode: 'F01', lotNo: 'L01', from: '2026-12-18', to: '2026-12-18', size: '50' }
    expect(params()).toEqual({ ...filters, page: '0' })
    expect(host.querySelector('tbody time').dateTime).toBe(date)
    expect(host.textContent).toContain('-3 EA')
    host.querySelector('nav button:last-child').click()
    await vi.waitFor(() => expect(host.textContent).toContain('TX-1'))
    expect(params()).toEqual({ ...filters, page: '1' })
    expect(host.textContent).toContain('전체 51건')
    const lot = host.querySelectorAll('input')[1]
    lot.value = 'L02'
    lot.dispatchEvent(new Event('input'))
    api.mockResolvedValueOnce({ ...response(), total: 0, content: [], dataAsOf: null })
    host.querySelector('form').dispatchEvent(new Event('submit', { cancelable: true }))
    await vi.waitFor(() => expect(host.textContent).toContain('조건에 맞는 거래가 없습니다.'))
    expect(params()).toEqual({ ...filters, lotNo: 'L02', page: '0' })
  })

  it('역전된 기간은 화면에서 안내하고 요청하지 않는다', async () => {
    api.mockResolvedValue(response())
    await mount()
    const dates = host.querySelectorAll('input[type=date]')
    for (const [index, value] of ['2026-12-19', '2026-12-18'].entries()) {
      dates[index].value = value
      dates[index].dispatchEvent(new Event('input'))
    }
    host.querySelector('form').dispatchEvent(new Event('submit', { cancelable: true }))
    await vi.waitFor(() => expect(host.querySelector('[role="alert"]').textContent).toContain('종료일'))
    expect(api).toHaveBeenCalledTimes(1)
  })

  it('관리자에게 이력 화면을 표시하거나 이력 API를 요청하지 않는다', async () => {
    await mount('', 'ADMIN')
    expect(host.textContent).toContain('이동 불일치')
    expect(host.textContent).not.toContain('재고 변동 이력')
    expect(api).toHaveBeenCalledOnce()
    expect(api.mock.lastCall[0]).toMatch(/^\/api\/transfers\?/)
  })
})
