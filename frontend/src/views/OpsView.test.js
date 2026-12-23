import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createApp, nextTick } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import { api } from '../api/client.js'
import OpsView from './OpsView.vue'

vi.mock('../api/client.js', () => ({ api: vi.fn() }))

const page = (content, extra = {}) => ({
  content, page: 0, size: 50, total: content.length, dataAsOf: '2026-12-19T10:00:00+09:00', ...extra,
})
const failedJob = {
  executionId: 7, jobName: 'transactionIngestJob', status: 'FAILED', startedAt: '2026-12-19T09:00:00+09:00',
  endedAt: '2026-12-19T09:01:05+09:00', durationMs: 65000, readCount: 1000, writeCount: 900, skipCount: 2, fileErrorRows: 5,
  rowsPerSecond: 15.4, fileId: 3, fileName: 'F01_20261214090000_000001.csv', failureReason: '연결이 끊어졌습니다',
}
const file = {
  fileId: 3, fileName: 'F01_20261214090000_000001.csv', siteCode: 'F01', status: 'COMPLETED_WITH_ERRORS',
  expectedRows: 16, totalRows: 16, okRows: 4, dupRows: 1, errorRows: 11, receivedAt: null, processedAt: null, message: null,
}
let app, host, router

async function mount(path) {
  router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/ops', component: OpsView }] })
  await router.push(path)
  app = createApp(OpsView).use(router)
  host = document.createElement('div')
  document.body.append(host)
  app.mount(host)
  await nextTick()
  await nextTick()
}

const lastUrl = () => new URL(api.mock.lastCall[0], 'http://localhost')
const button = (label) => [...host.querySelectorAll('button')].find((b) => b.textContent.includes(label))

beforeEach(() => api.mockReset())
afterEach(() => {
  app?.unmount()
  host?.remove()
})

describe('운영', () => {
  it('Job 이력에 상태·처리량·실패 원인을 보여준다', async () => {
    api.mockResolvedValue(page([failedJob]))
    await mount('/ops')
    expect(lastUrl().pathname).toBe('/api/ops/jobs')
    for (const shown of ['거래 적재', '실패', '1분 5초', '15.4', '연결이 끊어졌습니다']) {
      expect(host.textContent).toContain(shown)
    }
  })

  it('이 실행의 건너뜀과 파일 누적 오류를 다른 열로 보여준다', async () => {
    api.mockResolvedValue(page([failedJob, { ...failedJob, executionId: 8, fileId: null, fileName: null, fileErrorRows: null }]))
    await mount('/ops')
    const headers = [...host.querySelectorAll('thead th')].map((th) => th.textContent)
    const cells = (row) => [...host.querySelectorAll('tbody > tr:first-child')[row].children].map((td) => td.textContent.trim())
    const skipAt = headers.indexOf('건너뜀(이 실행)')
    const fileAt = headers.indexOf('파일 오류(누적)')
    expect(skipAt).toBeGreaterThan(-1)
    expect(fileAt).toBeGreaterThan(-1)
    expect([cells(0)[skipAt], cells(0)[fileAt]]).toEqual(['2', '5'])
    expect(cells(1)[fileAt]).toBe('—')
  })

  it('Job → 파일 → 오류 행으로 좁혀 간다', async () => {
    api.mockResolvedValueOnce(page([failedJob])).mockResolvedValueOnce(page([file])).mockResolvedValueOnce(page([]))
    await mount('/ops')
    button('F01_2026').click()
    await vi.waitFor(() => expect(lastUrl().pathname).toBe('/api/ops/files'))
    expect(lastUrl().searchParams.get('jobExecutionId')).toBe('7')
    await vi.waitFor(() => expect(button('11')).toBeTruthy())
    button('11').click()
    await vi.waitFor(() => expect(lastUrl().pathname).toBe('/api/ops/errors'))
    expect(lastUrl().searchParams.get('fileId')).toBe('3')
    await vi.waitFor(() => expect(host.textContent).toContain('조건에 맞는 오류 행이 없습니다.'))
  })

  it('실행을 펼치면 단계별 결과를 보여준다', async () => {
    api.mockResolvedValueOnce(page([failedJob])).mockResolvedValueOnce({
      job: failedJob,
      steps: [{ stepName: 'loadStep', status: 'FAILED', durationMs: 500, readCount: 1000, writeCount: 900, skipCount: 2, commitCount: 1, rollbackCount: 3 }],
    })
    await mount('/ops')
    button('단계').click()
    await vi.waitFor(() => expect(host.textContent).toContain('loadStep'))
    expect(lastUrl().pathname).toBe('/api/ops/jobs/7')
    expect(host.textContent).toContain('롤백 3')
  })

  it('다른 탭의 필터는 보내지 않고, 필터를 바꾸면 첫 페이지로 간다', async () => {
    api.mockResolvedValue(page([file], { page: 2, total: 120 }))
    await mount('/ops?tab=files&status=FAILED&fileId=9&page=2')
    expect(Object.fromEntries(lastUrl().searchParams)).toEqual({ page: '2', size: '50', status: 'FAILED' })
    const select = host.querySelector('select')
    select.value = 'REJECTED'
    select.dispatchEvent(new Event('change'))
    await vi.waitFor(() => expect(lastUrl().searchParams.get('status')).toBe('REJECTED'))
    expect(lastUrl().searchParams.get('page')).toBe('0')
  })

  it.each([
    ['files', 'jobExecutionId'],
    ['errors', 'fileId'],
  ])('%s 탭에서 조회하지 않은 입력값도 초기화하면 비우고 다시 조회한다', async (tab, field) => {
    api.mockResolvedValue(page([]))
    await mount(`/ops?tab=${tab}`)
    const calls = api.mock.calls.length
    const input = host.querySelector('input')
    input.value = '12'
    input.dispatchEvent(new Event('input'))
    await nextTick()
    button('초기화').click()
    await vi.waitFor(() => expect(api.mock.calls.length).toBe(calls + 1))
    expect(host.querySelector('input').value).toBe('')
    expect(lastUrl().searchParams.has(field)).toBe(false)
    expect(router.currentRoute.value.query).toEqual({ tab })
  })

  it('URL 조건을 입력칸에서 지운 뒤 초기화해도 이전 조건이 되살아나지 않는다', async () => {
    api.mockResolvedValue(page([file]))
    await mount('/ops?tab=files&jobExecutionId=7')
    const calls = api.mock.calls.length
    const input = host.querySelector('input')
    input.value = ''
    input.dispatchEvent(new Event('input'))
    await nextTick()
    button('초기화').click()
    await vi.waitFor(() => expect(api.mock.calls.length).toBe(calls + 1))
    expect(router.currentRoute.value.query).toEqual({ tab: 'files' })
    expect(Object.fromEntries(lastUrl().searchParams)).toEqual({ page: '0', size: '50' })
    expect(host.querySelector('input').value).toBe('')
  })

  it('초기화하면 현재 탭은 두고 URL의 필터와 page를 모두 지운다', async () => {
    api.mockResolvedValue(page([file], { page: 2, total: 120 }))
    await mount('/ops?tab=files&jobExecutionId=7&status=FAILED&page=2')
    button('초기화').click()
    await vi.waitFor(() => expect(router.currentRoute.value.query).toEqual({ tab: 'files' }))
    await vi.waitFor(() => expect(Object.fromEntries(lastUrl().searchParams)).toEqual({ page: '0', size: '50' }))
    expect(host.querySelector('input').value).toBe('')
    expect(host.querySelector('select').value).toBe('')
  })

  it('조회에 실패하면 오류를 보여주고 다시 조회할 수 있다', async () => {
    api.mockRejectedValueOnce(Object.assign(new Error('서버 오류'), { details: [] })).mockResolvedValueOnce(page([]))
    await mount('/ops')
    await vi.waitFor(() => expect(host.querySelector('[role=alert]').textContent).toBe('서버 오류'))
    button('새로고침').click()
    await vi.waitFor(() => expect(host.textContent).toContain('실행 이력이 없습니다.'))
  })

  it('모니터링 탭은 API를 부르지 않고 Grafana 앱 대시보드를 화면 안에 보여준다', async () => {
    await mount('/ops?tab=monitoring')
    expect(api).not.toHaveBeenCalled()
    const frame = host.querySelector('iframe')
    const src = new URL(frame.getAttribute('src'), 'http://localhost')
    expect(src.pathname).toBe('/grafana/d/safeoo-app/')
    expect(src.searchParams.has('kiosk')).toBe(true)
    const link = host.querySelector('a[target=_blank]')
    expect(new URL(link.getAttribute('href'), 'http://localhost').searchParams.has('kiosk')).toBe(false)
    expect(host.querySelector('form')).toBeNull()
  })

  it('모니터링 탭에서 다른 탭으로 가면 다시 조회한다', async () => {
    api.mockResolvedValue(page([failedJob]))
    await mount('/ops?tab=monitoring')
    button('Job 이력').click()
    await vi.waitFor(() => expect(lastUrl().pathname).toBe('/api/ops/jobs'))
    await vi.waitFor(() => expect(host.textContent).toContain('연결이 끊어졌습니다'))
    expect(host.querySelector('iframe')).toBeNull()
  })
})
