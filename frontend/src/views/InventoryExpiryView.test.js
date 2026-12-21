import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { api } from '../api/client.js'
import InventoryExpiryView from './InventoryExpiryView.vue'

vi.mock('../api/client.js', () => ({ api: vi.fn() }))

const path = '/inventory/expiring'
let app, host, router

function readRequest(url) {
  const parsed = new URL(url, 'http://localhost')
  expect(parsed.pathname).toBe('/api/inventory/expiring')
  return Object.fromEntries(parsed.searchParams)
}

function reply(url) {
  const { status, page, size } = readRequest(url)
  return {
    content: [{ siteCode: 'F01', itemCode: 'P01', itemName: '품목', lotId: 1, lotNo: status + '-' + page,
      expiryDate: status === 'EXPIRING' ? '2027-01-17' : '2026-12-17', qty: 3, unit: 'EA' }],
    page: Number(page), size: Number(size), total: status === 'EXPIRING' ? 51 : 101,
    dataAsOf: '2026-12-18T00:00:00Z',
  }
}

function lastRequest() {
  return readRequest(api.mock.lastCall[0])
}

async function mount(query = '') {
  router = createRouter({ history: createMemoryHistory(), routes: [{ path, component: InventoryExpiryView }] })
  await router.push(path + query)
  app = createApp(InventoryExpiryView).use(router)
  host = document.createElement('div')
  document.body.append(host)
  app.mount(host)
}

beforeEach(() => {
  api.mockReset().mockImplementation(async url => reply(url))
})
afterEach(() => {
  app?.unmount()
  host?.remove()
})

describe('임박·만료 재고 조회', () => {
  it('임박 기본 30일과 만료를 별도 조회하고 각각의 전체 건수와 기준 시각을 표시한다', async () => {
    await mount()
    expect(api.mock.calls.map(([url]) => readRequest(url))).toEqual([
      { status: 'EXPIRING', days: '30', page: '0', size: '50' },
      { status: 'EXPIRED', page: '0', size: '50' },
    ])
    await vi.waitFor(() => expect(host.querySelector('[aria-label="임박 재고"]').textContent).toContain('임박 51건'))
    expect(host.querySelector('[aria-label="만료 재고"]').textContent).toContain('만료 101건')
    expect(host.querySelector('[aria-label="만료 재고"]').textContent).not.toContain('EXPIRING-0')
    expect(host.querySelectorAll('time')).toHaveLength(2)
    expect(host.textContent).toContain('KST')
  })

  it('초기 URL 필터를 사용하고 폼에서 필터를 적용하면 두 페이지를 초기화한다', async () => {
    await mount('?siteCode=F01&baseDate=2026-12-18&days=0&page=1&expiredPage=2')
    expect(readRequest(api.mock.calls[0][0])).toMatchObject({ siteCode: 'F01', baseDate: '2026-12-18', days: '0', page: '1' })
    expect(lastRequest()).toMatchObject({ siteCode: 'F01', baseDate: '2026-12-18', page: '2' })
    const input = host.querySelector('input')
    input.value = 'D01'
    input.dispatchEvent(new Event('input'))
    host.querySelector('form').dispatchEvent(new Event('submit', { cancelable: true }))
    await vi.waitFor(() => expect(lastRequest()).toMatchObject({ siteCode: 'D01', page: '0' }))
    expect(readRequest(api.mock.calls[2][0])).toMatchObject({ status: 'EXPIRING', siteCode: 'D01', days: '0', page: '0' })
  })

  it('임박과 만료 페이지를 독립적으로 이동하고 필터를 유지한다', async () => {
    await mount('?siteCode=F01')
    await vi.waitFor(() => expect(host.querySelector('[aria-label="만료 페이지"]')).not.toBeNull())
    host.querySelector('[aria-label="만료 페이지"] button:last-child').click()
    await vi.waitFor(() => expect(lastRequest()).toMatchObject({ status: 'EXPIRED', siteCode: 'F01', page: '1' }))
    expect(api).toHaveBeenCalledTimes(3)
    host.querySelector('[aria-label="임박 페이지"] button:last-child').click()
    await vi.waitFor(() => expect(lastRequest()).toMatchObject({ status: 'EXPIRING', siteCode: 'F01', page: '1' }))
    expect(host.querySelector('[aria-label="만료 재고"]').textContent).toContain('EXPIRED-1')
    expect(api).toHaveBeenCalledTimes(4)
  })

  it('한 목록의 오류가 다른 목록을 숨기지 않고 오류 목록만 다시 조회한다', async () => {
    api.mockRejectedValueOnce(new Error('일시적인 조회 오류'))
    await mount()
    await vi.waitFor(() => expect(host.querySelector('[role="alert"]').textContent).toBe('일시적인 조회 오류'))
    expect(host.querySelector('[aria-label="만료 재고"]').textContent).toContain('만료 101건')
    host.querySelector('[aria-label="임박 재고"] button').click()
    await vi.waitFor(() => expect(lastRequest().status).toBe('EXPIRING'))
    expect(api).toHaveBeenCalledTimes(3)
  })
})
