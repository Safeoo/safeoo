import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { createApp } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { api } from '../api/client.js'
import { session } from '../auth/session.js'
import RecallView from './RecallView.vue'

vi.mock('../api/client.js', () => ({ api: vi.fn() }))
let app, host
beforeEach(() => { api.mockReset(); session.user = { role: 'QUALITY_MANAGER' } })
afterEach(() => { app?.unmount(); host?.remove(); session.user = null })

async function mount(path) {
  const router = createRouter({ history: createMemoryHistory(), routes: [
    { path: '/recalls', component: RecallView }, { path: '/recalls/:id', component: RecallView },
    { path: '/notices/:id', component: { template: '<div />' } },
  ] })
  await router.push(path)
  host = document.createElement('div'); document.body.append(host)
  app = createApp(RecallView).use(router); app.mount(host)
}

it('회수 건 목록에서 상세로 이동할 수 있다', async () => {
  api.mockResolvedValue({ content: [{ caseId: 7, noticeId: 3, status: 'REGISTERED', createdAt: '2026-12-22T10:00' }], total: 1, size: 50 })
  await mount('/recalls')
  await vi.waitFor(() => expect(host.textContent).toContain('등록'))
  expect(host.textContent).not.toContain('REGISTERED')
  expect(host.querySelector('a[href="/recalls/7"]')).not.toBeNull()
})

it('품질관리 담당자는 LOT 확정과 상태 변경을 할 수 있다', async () => {
  api.mockImplementation(async (path, options) => {
    if (options?.method) return {}
    return { caseId: 7, noticeId: 3, status: 'REGISTERED',
      lots: [{ lotId: 11, lotNo: 'P1', itemCode: 'P', selected: true }],
      stock: [{ lotId: 11, siteCode: 'F01', qty: 5 }],
      targets: [{ targetId: 20, targetType: 'CUSTOMER', targetCode: 'C1', lotId: 11, shippedQty: 8, confirmedReturnedQty: null }] }
  })
  await mount('/recalls/7')
  await vi.waitFor(() => expect(host.textContent).toContain('미확인'))
  expect([...host.querySelectorAll('button')].some(button => button.textContent === '회수 시작')).toBe(true)
  expect(host.textContent).not.toMatch(/IN_PROGRESS|CUSTOMER/)
  const save = [...host.querySelectorAll('button')].find(button => button.textContent === 'LOT 범위 확정')
  save.click()
  await vi.waitFor(() => expect(api.mock.calls.some(([, options]) => options?.method === 'PUT')).toBe(true))
  const refreshButton = () => [...host.querySelectorAll('button')].find(button => button.textContent === '최신 거래로 대상 갱신')
  await vi.waitFor(() => expect(refreshButton()?.disabled).toBe(false))
  const refresh = refreshButton()
  refresh.click()
  await vi.waitFor(() => expect(api.mock.calls.some(([path, options]) =>
    path === '/api/recalls/7/targets/refresh' && options?.method === 'POST')).toBe(true))
})

it('관리자는 상세를 읽을 수 있지만 수정 버튼은 보이지 않는다', async () => {
  session.user = { role: 'ADMIN' }
  api.mockResolvedValue({ caseId: 7, noticeId: 3, status: 'REGISTERED', lots: [], stock: [], targets: [] })
  await mount('/recalls/7')
  await vi.waitFor(() => expect(host.textContent).toContain('추적 결과 없음'))
  expect(host.querySelectorAll('button')).toHaveLength(0)
})

it('선택 해제한 LOT의 납품처 이력은 회수량을 수정할 수 없다', async () => {
  api.mockResolvedValue({ caseId: 7, noticeId: 3, status: 'IN_PROGRESS',
    lots: [{ lotId: 11, lotNo: 'P1', itemCode: 'P', selected: false }], stock: [],
    targets: [{ targetId: 20, targetType: 'CUSTOMER', targetCode: 'C1', lotId: 11,
      shippedQty: 8, confirmedReturnedQty: 2, selected: false }], blockRequests: [] })
  await mount('/recalls/7')
  await vi.waitFor(() => expect(host.textContent).toContain('C1'))
  expect(host.querySelector('input[type="number"]').disabled).toBe(true)
  expect([...host.querySelectorAll('button')].some(button => button.textContent === '저장')).toBe(false)
})

it('종료된 회수 건에는 대상 갱신 버튼이 보이지 않는다', async () => {
  api.mockResolvedValue({ caseId: 7, noticeId: 3, status: 'COMPLETED', lots: [], stock: [], targets: [] })
  await mount('/recalls/7')
  await vi.waitFor(() => expect(host.textContent).toContain('완료'))
  expect(host.textContent).not.toContain('최신 거래로 대상 갱신')
})

it('상세 문구는 가운뎃점 대신 쉼표와 연결어로 구분한다', async () => {
  api.mockResolvedValue({ caseId: 7, noticeId: 3, status: 'IN_PROGRESS',
    lots: [{ lotId: 11, lotNo: 'P1', itemCode: 'P', selected: true }], stock: [{ lotId: 11, siteCode: 'F01', qty: 5 }],
    targets: [{ targetId: 20, targetType: 'CUSTOMER', targetCode: 'C1', lotId: 11, shippedQty: 8, confirmedReturnedQty: null, selected: true }],
    blockRequests: [{ requestId: 1, siteCode: 'F01', lotId: 11, status: 'FAILED', message: '연결 실패' }] })
  await mount('/recalls/7')
  await vi.waitFor(() => expect(host.textContent).toContain('C1'))
  const text = host.textContent.replace(/\s+/g, ' ')
  expect(text).not.toContain('·')
  for (const shown of ['회수 건 7, 공고 3', '진행 중', '납품처 및 회수 대상', '차단 요청 및 실패 재전송', 'F01P1실패연결 실패']) {
    expect(text).toContain(shown)
  }
})

const inProgress = (targets) => ({ caseId: 7, noticeId: 3, status: 'IN_PROGRESS', createdAt: '2026-12-22T10:00',
  lots: [{ lotId: 11, lotNo: 'P1', itemCode: 'P', selected: true }], stock: [{ lotId: 11, siteCode: 'F01', qty: 5 }], blockRequests: [],
  targets: targets.map(([targetId, confirmedReturnedQty]) => ({ targetId, targetType: 'CUSTOMER', targetCode: `C${targetId}`, lotId: 11, shippedQty: 8, confirmedReturnedQty, selected: true })) })
const buttonOf = (text) => [...host.querySelectorAll('button')].find(button => button.textContent === text)

it('목록과 상세에 공고 제품명을 보이고, 공고 조회가 실패하면 번호로 대신한다', async () => {
  api.mockImplementation(async path => {
    if (path === '/api/notices/3') return { productName: '양념갈비', businessName: '업체' }
    if (path.startsWith('/api/notices/')) throw new Error('공고 오류')
    return { content: [3, 4].map(id => ({ caseId: id, noticeId: id, status: 'REGISTERED', createdAt: '2026-12-22T10:00' })), total: 2, size: 50 }
  })
  await mount('/recalls')
  await vi.waitFor(() => expect(host.textContent).toContain('양념갈비'))
  expect(host.textContent).toContain('공고 4')
  expect(host.textContent).toContain('2026. 12. 22. 오전 10:00')
  expect(host.querySelector('[role="alert"]')).toBeNull()
})

it('요약은 확정한 LOT만 더하고 미확인과 확인된 0을 구분한다', async () => {
  api.mockResolvedValue(inProgress([[20, 0], [21, null], [22, 3]]))
  await mount('/recalls/7')
  await vi.waitFor(() => expect(host.textContent).toContain('납품 3건 중 2건 확인, 1건 미확인'))
  expect([...host.querySelectorAll('.stats strong')].map(el => el.textContent)).toEqual(['1 / 1개', '5', '24', '3'])
})

it('한 납품처를 저장해도 다른 칸에 입력 중인 값은 남는다', async () => {
  let targets = [[20, null], [21, null]]
  api.mockImplementation(async (path, options) => {
    if (options?.method === 'PATCH') targets = [[20, 4], [21, null]]
    return inProgress(targets)
  })
  await mount('/recalls/7')
  await vi.waitFor(() => expect(host.querySelectorAll('.returned-qty')).toHaveLength(2))
  const type = (i, value) => { const input = host.querySelectorAll('.returned-qty')[i]; input.value = value; input.dispatchEvent(new Event('input')) }
  type(0, '4'); type(1, '6')
  await vi.waitFor(() => expect(buttonOf('저장').disabled).toBe(false))
  buttonOf('저장').click()
  await vi.waitFor(() => expect(host.textContent).toContain('확인 회수량을 저장했습니다.'))
  expect([...host.querySelectorAll('.returned-qty')].map(input => input.value)).toEqual(['4', '6'])
})

it('되돌릴 수 없는 완료와 취소는 확인을 거절하면 요청하지 않는다', async () => {
  const confirm = vi.fn(() => false)
  vi.stubGlobal('confirm', confirm)
  api.mockResolvedValue(inProgress([[20, null]]))
  await mount('/recalls/7')
  await vi.waitFor(() => expect(buttonOf('회수 취소')).toBeTruthy())
  buttonOf('회수 취소').click(); buttonOf('회수 완료').click()
  expect(confirm).toHaveBeenCalledTimes(2)
  expect(api.mock.calls.some(([, options]) => options?.method)).toBe(false)
  vi.unstubAllGlobals()
})
