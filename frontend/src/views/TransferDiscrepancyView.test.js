import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { api } from '../api/client.js'
import { session } from '../auth/session.js'
import { dashboardCards } from '../auth/roles.js'
import InventoryActivityView from './InventoryActivityView.vue'

vi.mock('../api/client.js', () => ({ api: vi.fn() }))

let app, host
const outAt = '2026-12-18T17:00:00+09:00'
const row = { shipmentNo: 'S01', fromSiteCode: 'F01', toSiteCode: 'D01',
  lotNo: 'L01', qtyOut: 5, qtyIn: null, outAt, status: 'OVERDUE' }

async function mount(location, role = 'INVENTORY_MANAGER') {
  session.user = { role }
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: '/inventory/movements', component: InventoryActivityView }],
  })
  await router.push(location)
  host = document.createElement('div')
  document.body.append(host)
  app = createApp(InventoryActivityView).use(router)
  app.mount(host)
}

function request() {
  return new URL(api.mock.lastCall[0], 'http://localhost')
}

beforeEach(() => { api.mockReset() })
afterEach(() => {
  app?.unmount()
  host?.remove()
  session.user = null
})

describe('이동 불일치', () => {
  it('대시보드에서 바로 열리고 기본 두 상태와 페이지를 유지한다', async () => {
    api.mockResolvedValueOnce({ content: [row], page: 0, size: 50, total: 51, dataAsOf: outAt })
      .mockResolvedValueOnce({ content: [{ ...row, status: 'MISMATCH', qtyIn: 0 }], page: 1, size: 50, total: 51, dataAsOf: outAt })
    const card = dashboardCards('INVENTORY_MANAGER').find(item => item.title === '이동 불일치')
    await mount(card.to + '&siteCode=F01')
    await vi.waitFor(() => expect(host.textContent).toContain('전체 51건'))
    expect(request().pathname).toBe('/api/transfers')
    expect(request().searchParams.get('status')).toBe('MISMATCH,OVERDUE')
    expect(host.textContent).toContain('입고 지연')
    expect(host.textContent).toContain('미입고')
    expect(host.querySelector('time').dateTime).toBe(outAt)
    const status = host.querySelector('select')
    status.value = 'MISMATCH'
    status.dispatchEvent(new Event('change'))
    host.querySelector('[aria-label="이동 불일치 페이지"] button:last-child').click()
    await vi.waitFor(() => expect(host.querySelector('tbody tr').cells[5].textContent).toBe('0'))
    expect(Object.fromEntries(request().searchParams)).toEqual({ siteCode: 'F01', status: 'MISMATCH,OVERDUE', page: '1', size: '50' })
    expect(host.querySelector('tbody tr').cells[5].textContent).toBe('0')
  })

  it('관리자는 불일치만 조회하고 상태를 변경하면 첫 페이지부터 표시한다', async () => {
    api.mockResolvedValue({ content: [], page: 0, size: 50, total: 0, dataAsOf: null })
    await mount('/inventory/movements?page=1', 'ADMIN')
    expect(host.querySelector('[aria-label="재고 변동 화면"]')).toBeNull()
    expect(host.textContent).not.toContain('변동 이력')
    const select = host.querySelector('select')
    select.value = 'OVERDUE'
    select.dispatchEvent(new Event('change'))
    host.querySelector('form').dispatchEvent(new Event('submit', { cancelable: true }))
    await vi.waitFor(() => expect(request().searchParams.get('status')).toBe('OVERDUE'))
    expect(request().searchParams.get('page')).toBe('0')
    expect(api.mock.calls.every(([url]) => url.startsWith('/api/transfers?'))).toBe(true)
  })
})
