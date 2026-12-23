<script setup>
// SCR-10 운영 (F07-02). Job 이력 → 파일 상태 → 오류 행으로 좁혀 본다(§9.4).
// 탭·필터·페이지는 주소에 두어 뒤로 가기와 새로고침에도 그대로 남는다.
// 모니터링 탭은 Grafana 앱 대시보드를 그대로 보여준다(API 조회 없음). /grafana/는 개발 때 Vite가,
// AWS에서는 CloudFront → ALB가 Grafana로 넘긴다. AWS Grafana는 익명 접근을 막아 두어 처음 한 번 Grafana 로그인이 필요하다.
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '../api/client.js'

const TABS = {
  jobs: { label: 'Job 이력', endpoint: '/api/ops/jobs', filters: ['name'], empty: '실행 이력이 없습니다.' },
  files: { label: '파일 상태', endpoint: '/api/ops/files', filters: ['status', 'jobExecutionId'], empty: '조건에 맞는 파일이 없습니다.' },
  errors: { label: '오류 행', endpoint: '/api/ops/errors', filters: ['fileId', 'status'], empty: '조건에 맞는 오류 행이 없습니다.' },
  monitoring: { label: '모니터링' },
}
// kiosk: Grafana 메뉴를 숨긴다. 시간 범위·서버 선택은 대시보드 안에서 바꾼다
const GRAFANA_DASHBOARD = '/grafana/d/safeoo-app/?orgId=1&from=now-30m&to=now&refresh=5s'
const GRAFANA_EMBED = `${GRAFANA_DASHBOARD}&kiosk&theme=light`
const JOB_NAMES = { fileScanJob: '파일 스캔', transactionIngestJob: '거래 적재', recallNoticeJob: '회수 공고 수집' }
const JOB_STATUS = {
  STARTING: '시작 중', STARTED: '실행 중', STOPPING: '중지 중', STOPPED: '중지됨',
  COMPLETED: '완료', FAILED: '실패', ABANDONED: '포기', UNKNOWN: '알 수 없음',
}
const FILE_STATUS = {
  RECEIVED: '수신', PROCESSING: '처리 중', COMPLETED: '완료',
  COMPLETED_WITH_ERRORS: '완료(오류 있음)', FAILED: '실패', REJECTED: '거부',
}
const ERROR_STATUS = { OPEN: '확인 필요', REPROCESSED: '재처리됨', IGNORED: '무시' }
const BAD = new Set(['FAILED', 'REJECTED', 'UNKNOWN', 'ABANDONED', 'OPEN'])

const route = useRoute()
const router = useRouter()
const filters = reactive({ name: '', status: '', jobExecutionId: '', fileId: '' })
const result = ref(null)
const loading = ref(false)
const error = ref('')
const reload = ref(0)
const detail = ref(null)
const detailError = ref('')

const tab = computed(() => (typeof route.query.tab === 'string' && Object.hasOwn(TABS, route.query.tab) ? route.query.tab : 'jobs'))
const isMonitoring = computed(() => tab.value === 'monitoring')
const statusOptions = computed(() => (tab.value === 'files' ? FILE_STATUS : ERROR_STATUS))
const pageCount = computed(() => Math.max(1, Math.ceil(result.value.total / result.value.size)))

const number = new Intl.NumberFormat('ko-KR')
const timestamp = new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', dateStyle: 'short', timeStyle: 'medium' })
const time = (value) => (value ? timestamp.format(new Date(value)) : '—')
const count = (value) => (value == null ? '—' : number.format(value))

function duration(ms) {
  if (ms == null) return '—'
  if (ms < 60_000) return `${(ms / 1000).toFixed(1)}초`
  return `${Math.floor(ms / 60_000)}분 ${Math.round((ms % 60_000) / 1000)}초`
}

function text(value) {
  return typeof value === 'string' ? value.trim() : ''
}

function go(nextTab, query = {}) {
  return router.push({ path: '/ops', query: { tab: nextTab, ...query } })
}

/** 필터를 바꾸면 첫 페이지부터 다시 본다. */
function search() {
  const query = {}
  for (const field of TABS[tab.value].filters) {
    const value = String(filters[field]).trim()
    if (value) query[field] = value
  }
  return go(tab.value, query)
}

/** 현재 탭은 두고 입력값과 주소의 필터·page를 비운다. 주소가 이미 비어 있으면 다시 조회만 한다. */
function clearFilters() {
  for (const field of Object.keys(filters)) filters[field] = ''
  return go(tab.value).then(failure => { if (failure) reload.value++ })
}

function changePage(page) {
  return router.push({ path: '/ops', query: { ...route.query, page: page ? String(page) : undefined } })
}

async function toggleDetail(executionId) {
  detailError.value = ''
  if (detail.value?.job.executionId === executionId) {
    detail.value = null
    return
  }
  const opened = result.value
  try {
    const response = await api(`/api/ops/jobs/${executionId}`)
    if (result.value === opened) detail.value = response
  } catch (e) {
    if (result.value === opened) detailError.value = e.message
  }
}

watch([() => route.fullPath, reload], async (_, __, onCleanup) => {
  if (route.path !== '/ops') return
  if (isMonitoring.value) {
    result.value = null
    return
  }
  const { endpoint, filters: fields } = TABS[tab.value]
  const page = Number(text(route.query.page))
  const params = new URLSearchParams({ page: String(Number.isInteger(page) && page > 0 ? page : 0), size: '50' })
  for (const field of Object.keys(filters)) {
    filters[field] = fields.includes(field) ? text(route.query[field]) : ''
    if (filters[field]) params.set(field, filters[field])
  }

  let active = true
  onCleanup(() => { active = false })
  result.value = null
  detail.value = null
  detailError.value = ''
  error.value = ''
  loading.value = true
  try {
    const response = await api(`${endpoint}?${params}`)
    if (active) result.value = response
  } catch (e) {
    if (active) error.value = e.details?.[0]?.message ?? e.message
  } finally {
    if (active) loading.value = false
  }
}, { immediate: true })
</script>

<template>
  <h1>운영</h1>

  <nav class="ops-tabs" aria-label="운영 항목">
    <button v-for="(t, key) in TABS" :key="key" type="button" :aria-current="tab === key ? 'page' : undefined" @click="go(key)">
      {{ t.label }}
    </button>
  </nav>

  <section v-if="isMonitoring" aria-label="모니터링">
    <div class="ops-bar ops-meta">
      <span><strong>Grafana · Safeoo 앱 성능</strong> <span class="muted">5초마다 갱신, 시간 범위는 대시보드 안에서 바꿉니다</span></span>
      <a :href="GRAFANA_DASHBOARD" target="_blank" rel="noopener">새 창에서 열기 ↗</a>
    </div>
    <iframe class="grafana" :src="GRAFANA_EMBED" title="Grafana Safeoo 앱 성능 대시보드" />
    <p class="muted">처음 열 때 Grafana 로그인 화면이 나오면 모니터링 읽기 전용 계정으로 로그인합니다. 서버·DB 지표는 새 창에서 "Safeoo 인프라" 대시보드를 엽니다.</p>
  </section>

  <form v-else class="ops-bar" @submit.prevent="search()">
    <label v-if="tab === 'jobs'">Job
      <select v-model="filters.name" @change="search()">
        <option value="">전체</option>
        <option v-for="(label, name) in JOB_NAMES" :key="name" :value="name">{{ label }}</option>
      </select>
    </label>
    <label v-if="tab === 'files'">실행 ID <input v-model="filters.jobExecutionId" inputmode="numeric" /></label>
    <label v-if="tab === 'errors'">파일 ID <input v-model="filters.fileId" inputmode="numeric" /></label>
    <label v-if="tab !== 'jobs'">상태
      <select v-model="filters.status" @change="search()">
        <option value="">전체</option>
        <option v-for="(label, value) in statusOptions" :key="value" :value="value">{{ label }}</option>
      </select>
    </label>
    <button v-if="tab !== 'jobs'" type="submit">조회</button>
    <button type="button" @click="clearFilters">초기화</button>
    <button type="button" :disabled="loading" @click="reload++">새로고침</button>
  </form>

  <section v-if="!isMonitoring" :aria-label="TABS[tab].label" :aria-busy="loading">
    <p v-if="loading" role="status">조회하고 있습니다.</p>
    <p v-else-if="error" class="error" role="alert">{{ error }}</p>
    <template v-else-if="result">
      <div class="ops-bar ops-meta" aria-live="polite">
        <strong>전체 {{ count(result.total) }}건</strong>
        <span class="muted">기준 시각 {{ time(result.dataAsOf) }} (KST)</span>
      </div>
      <p v-if="detailError" class="error" role="alert">{{ detailError }}</p>
      <p v-if="!result.content.length" class="muted">{{ result.total ? '이 페이지에는 결과가 없습니다.' : TABS[tab].empty }}</p>

      <div v-else class="ops-table">
        <table v-if="tab === 'jobs'">
          <thead>
            <tr><th>실행 ID</th><th>Job</th><th>상태</th><th>시작</th><th>소요 시간</th><th>읽음</th><th>건너뜀(이 실행)</th><th>파일 오류(누적)</th><th>처리량(행/초)</th><th>파일</th><th>실패 원인</th></tr>
          </thead>
          <tbody v-for="job in result.content" :key="job.executionId">
            <tr>
              <td>
                <button type="button" class="link" :aria-expanded="detail?.job.executionId === job.executionId" @click="toggleDetail(job.executionId)">
                  {{ job.executionId }} <span class="muted">단계</span>
                </button>
              </td>
              <td>{{ JOB_NAMES[job.jobName] ?? job.jobName }}</td>
              <td><span class="badge" :class="{ danger: BAD.has(job.status), ok: job.status === 'COMPLETED' }">{{ JOB_STATUS[job.status] ?? job.status }}</span></td>
              <td>{{ time(job.startedAt) }}</td>
              <td>{{ duration(job.durationMs) }}</td>
              <td>{{ count(job.readCount) }}</td>
              <td>{{ count(job.skipCount) }}</td>
              <td>{{ count(job.fileErrorRows) }}</td>
              <td>{{ count(job.rowsPerSecond) }}</td>
              <td>
                <button v-if="job.fileId" type="button" class="link" @click="go('files', { jobExecutionId: String(job.executionId) })">{{ job.fileName }}</button>
                <template v-else>—</template>
              </td>
              <td class="long">{{ job.failureReason ?? '—' }}</td>
            </tr>
            <tr v-if="detail?.job.executionId === job.executionId">
              <td colspan="11">
                <ul class="steps">
                  <li v-for="step in detail.steps" :key="step.stepName">
                    <strong>{{ step.stepName }}</strong>,
                    <span :class="{ error: BAD.has(step.status) }">{{ JOB_STATUS[step.status] ?? step.status }}</span>
                    {{ duration(step.durationMs) }}, 읽음 {{ count(step.readCount) }}, 저장 {{ count(step.writeCount) }},
                    건너뜀 {{ count(step.skipCount) }}, 커밋 {{ count(step.commitCount) }}, 롤백 {{ count(step.rollbackCount) }}
                  </li>
                </ul>
                <span v-if="!detail.steps.length" class="muted">실행된 단계가 없습니다.</span>
              </td>
            </tr>
          </tbody>
        </table>

        <table v-else-if="tab === 'files'">
          <thead>
            <tr><th>파일 ID</th><th>파일명</th><th>사업장</th><th>상태</th><th>전체</th><th>정상</th><th>중복</th><th>오류</th><th>수신</th><th>처리 완료</th><th>메시지</th></tr>
          </thead>
          <tbody>
            <tr v-for="file in result.content" :key="file.fileId">
              <td>{{ file.fileId }}</td>
              <td>{{ file.fileName }}</td>
              <td>{{ file.siteCode ?? '—' }}</td>
              <td><span class="badge" :class="{ danger: BAD.has(file.status), ok: file.status === 'COMPLETED' }">{{ FILE_STATUS[file.status] ?? file.status }}</span></td>
              <td>{{ count(file.totalRows ?? file.expectedRows) }}</td>
              <td>{{ count(file.okRows) }}</td>
              <td>{{ count(file.dupRows) }}</td>
              <td>
                <button v-if="file.errorRows" type="button" class="link" @click="go('errors', { fileId: String(file.fileId) })">{{ count(file.errorRows) }} <span class="muted">보기</span></button>
                <template v-else>{{ count(file.errorRows) }}</template>
              </td>
              <td>{{ time(file.receivedAt) }}</td>
              <td>{{ time(file.processedAt) }}</td>
              <td class="long">{{ file.message ?? '—' }}</td>
            </tr>
          </tbody>
        </table>

        <table v-else>
          <thead><tr><th>파일</th><th>행 번호</th><th>오류 코드</th><th>메시지</th><th>상태</th><th>원본 행</th></tr></thead>
          <tbody>
            <tr v-for="row in result.content" :key="row.errorId">
              <td>{{ row.fileName ?? row.fileId }}</td>
              <td>{{ row.lineNo }}</td>
              <td>{{ row.errorCode }}</td>
              <td class="long">{{ row.message }}</td>
              <td><span class="badge" :class="{ danger: BAD.has(row.status), ok: row.status === 'REPROCESSED' }">{{ ERROR_STATUS[row.status] ?? row.status }}</span></td>
              <td class="long"><code>{{ row.rawLine }}</code></td>
            </tr>
          </tbody>
        </table>
      </div>

      <nav v-if="result.page || pageCount > 1" class="ops-bar ops-pages" aria-label="페이지">
        <button type="button" :disabled="result.page === 0" @click="changePage(Math.min(result.page, pageCount) - 1)">이전</button>
        <span>{{ result.page + 1 }} / {{ pageCount }} 페이지</span>
        <button type="button" :disabled="result.page + 1 >= pageCount" @click="changePage(result.page + 1)">다음</button>
      </nav>
    </template>
  </section>
</template>

<style scoped>
.ops-tabs { display: flex; gap: 0.5rem; margin-bottom: 1rem; }
.ops-tabs [aria-current] { border-color: var(--accent); color: var(--accent); font-weight: 600; }
.ops-bar { display: flex; flex-wrap: wrap; align-items: end; gap: 0.75rem 1rem; margin-bottom: 1rem; }
.ops-bar label { display: grid; gap: 0.35rem; font-size: 0.9rem; }
.ops-bar select { font: inherit; padding: 0.45rem 0.6rem; background: #fff; border: 1px solid var(--line); border-radius: 6px; }
.ops-meta { justify-content: space-between; margin-bottom: 0.75rem; }
.ops-pages { justify-content: end; align-items: center; margin: 1rem 0 0; }
.ops-table { overflow-x: auto; background: #fff; border: 1px solid var(--line); border-radius: 8px; }
table { width: 100%; border-collapse: collapse; white-space: nowrap; font-size: 0.92rem; }
th, td { text-align: left; padding: 0.6rem 0.8rem; vertical-align: top; }
th { background: #f0f3f7; }
tbody tr { border-top: 1px solid var(--line); }
.long { white-space: normal; min-width: 14rem; max-width: 32rem; overflow-wrap: anywhere; }
.link { padding: 0; border: 0; background: none; color: var(--accent); }
.grafana { display: block; width: 100%; height: 75vh; min-height: 32rem; background: #fff; border: 1px solid var(--line); border-radius: 8px; }
.steps { margin: 0; padding-left: 1.2rem; display: grid; gap: 0.4rem; }
</style>
