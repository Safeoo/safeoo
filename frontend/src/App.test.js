import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp } from 'vue'
import { api } from './api/client.js'
import { session } from './auth/session.js'
import { router } from './router.js'
import App from './App.vue'

vi.mock('./api/client.js', () => ({ api: vi.fn(), ApiError: class extends Error {}, refreshCsrf: vi.fn() }))

const recall = { caseId: 7, noticeId: 3, status: 'REGISTERED', lots: [], stock: [], targets: [] }
let app, host

async function mountAt(role, path) {
  session.user = { name: '사용자', role }
  session.loaded = true
  await router.push(path)
  host = document.createElement('div')
  document.body.append(host)
  app = createApp(App).use(router)
  app.mount(host)
  await router.isReady()
}

const location = () => host.querySelector('[aria-label="현재 위치"]').textContent
const activeMenu = () => host.querySelector('.sidebar-nav [aria-current="page"]')

beforeEach(() => api.mockReset().mockResolvedValue(recall))
afterEach(async () => {
  app?.unmount()
  host?.remove()
  app = host = null
  session.user = null
  await router.push('/login').catch(() => {})
})

describe('회수 건 상세의 현재 위치', () => {
  it.each(['QUALITY_MANAGER', 'ADMIN'])('%s는 상세에서 회수 건 메뉴와 상세 위치를 본다', async (role) => {
    await mountAt(role, '/recalls/7')
    expect(router.currentRoute.value.path).toBe('/recalls/7')
    await vi.waitFor(() => expect(location()).toContain('회수 건'))
    expect(location()).toContain('상세')
    expect(location()).not.toContain('페이지')
    expect(activeMenu()?.getAttribute('href')).toBe('/recalls')
    expect(activeMenu()?.classList.contains('is-active')).toBe(true)
  })

  it('재고관리 담당자는 회수 건 상세에 들어갈 수 없다', async () => {
    await mountAt('INVENTORY_MANAGER', '/recalls/7')
    expect(router.currentRoute.value.path).toBe('/forbidden')
    expect(api).not.toHaveBeenCalledWith('/api/recalls/7')
  })
})
