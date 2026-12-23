<script setup>
// SCR-09 보고서 (F09-02). 일자별 위험 브리핑 PDF 목록과 다운로드. 조건·페이지는 주소에 둔다.
// 다운로드는 같은 출처 링크(download 속성)로 연다. 브라우저가 세션 쿠키를 붙여 받고 파일로 저장하므로 api()로 받아
// Blob을 다시 저장하는 코드가 필요 없다. 내려받을 수 없는 보고서(생성 실패)에는 링크를 두지 않는다.
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '../api/client.js'
import { time } from '../notice/labels.js'

const TYPES = { RISK_BRIEF: '일일 위험 브리핑' }
const STATUS = { SUCCESS: '생성 완료', FAILED: '생성 실패' }

const route = useRoute()
const router = useRouter()
const filters = reactive({ from: '', to: '' })
const result = ref(null)
const loading = ref(false)
const error = ref('')
const reload = ref(0)

const text = (value) => (typeof value === 'string' ? value.trim() : '')
const pageCount = computed(() => Math.max(1, Math.ceil(result.value.total / result.value.size)))
const fileName = (r) => `${r.reportDate.replaceAll('-', '')}_risk_brief.pdf`

function search() {
  return router.push({ path: '/reports', query: { from: text(filters.from) || undefined, to: text(filters.to) || undefined } })
}

function clearFilters() {
  if (!Object.keys(route.query).length) reload.value++
  else router.push('/reports')
}

function changePage(page) {
  return router.push({ path: '/reports', query: { ...route.query, page: page ? String(page) : undefined } })
}

watch([() => route.fullPath, reload], async (_, __, onCleanup) => {
  if (route.path !== '/reports') return
  filters.from = text(route.query.from)
  filters.to = text(route.query.to)
  const page = Number(text(route.query.page))
  const params = new URLSearchParams({ page: String(Number.isInteger(page) && page > 0 ? page : 0), size: '50' })
  if (filters.from) params.set('from', filters.from)
  if (filters.to) params.set('to', filters.to)

  let active = true
  onCleanup(() => { active = false })
  result.value = null
  error.value = ''
  loading.value = true
  try {
    const response = await api(`/api/reports?${params}`)
    if (active) result.value = response
  } catch (e) {
    if (active) error.value = e.details?.[0]?.message ?? e.message ?? '보고서를 조회하지 못했습니다.'
  } finally {
    if (active) loading.value = false
  }
}, { immediate: true })
</script>

<template>
  <h1>보고서</h1>

  <form class="report-filters" @submit.prevent="search()">
    <label>보고서 일자 시작 <input v-model="filters.from" type="date" /></label>
    <label>보고서 일자 끝 <input v-model="filters.to" type="date" /></label>
    <button type="submit">조회</button>
    <button type="button" @click="clearFilters">초기화</button>
    <button type="button" :disabled="loading" @click="reload++">새로고침</button>
  </form>

  <section aria-label="보고서 목록" :aria-busy="loading">
    <p v-if="loading" role="status">보고서를 조회하고 있습니다.</p>
    <div v-else-if="error" class="report-error">
      <p class="error" role="alert">{{ error }}</p>
      <button type="button" @click="reload++">다시 조회</button>
    </div>
    <template v-else-if="result">
      <div class="report-meta">
        <strong>전체 {{ result.total }}건</strong>
        <span class="muted">마지막 생성
          <time v-if="result.dataAsOf" :datetime="result.dataAsOf">{{ time(result.dataAsOf) }} (KST)</time>
          <span v-else>없음</span>
        </span>
      </div>
      <p v-if="!result.content.length" class="muted">
        {{ result.total ? '이 페이지에는 결과가 없습니다.' : '조건에 맞는 보고서가 없습니다. 보고서는 매일 19:30 공고 수집 뒤 만들어집니다.' }}
      </p>
      <div v-else class="report-table">
        <table aria-label="보고서">
          <thead><tr><th>보고서 일자</th><th>종류</th><th>상태</th><th>생성 시각</th><th>파일</th></tr></thead>
          <tbody>
            <tr v-for="r in result.content" :key="r.reportId" :data-report="r.reportId">
              <td>{{ r.reportDate }}</td>
              <td>{{ TYPES[r.reportType] ?? r.reportType }}</td>
              <td><span class="badge" :class="{ warn: r.status !== 'SUCCESS' }">{{ STATUS[r.status] ?? r.status }}</span></td>
              <td>{{ time(r.createdAt) }}</td>
              <td>
                <a v-if="r.downloadable" :href="`/api/reports/${r.reportId}/file`" :download="fileName(r)">PDF 다운로드</a>
                <span v-else class="muted">생성 실패 — 운영 화면에서 그날 공고 수집을 다시 실행하면 다시 만듭니다.</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <nav v-if="result.page || pageCount > 1" class="report-pages" aria-label="보고서 목록 페이지">
        <button type="button" :disabled="result.page === 0" @click="changePage(Math.min(result.page - 1, pageCount - 1))">이전</button>
        <span>{{ result.page + 1 }} / {{ pageCount }} 페이지</span>
        <button type="button" :disabled="result.page + 1 >= pageCount" @click="changePage(result.page + 1)">다음</button>
      </nav>
    </template>
  </section>
</template>

<style scoped>
.report-filters, .report-meta, .report-pages, .report-error { display: flex; flex-wrap: wrap; align-items: center; gap: 0.75rem 1rem; }
.report-filters { align-items: end; margin-bottom: 1rem; }
.report-filters label { display: grid; gap: 0.35rem; font-size: 0.9rem; }
.report-meta { justify-content: space-between; margin-bottom: 0.75rem; }
.report-table { overflow-x: auto; background: white; border: 1px solid var(--line); border-radius: 8px; }
table { width: 100%; border-collapse: collapse; }
th, td { text-align: left; padding: 0.6rem 0.9rem; white-space: nowrap; }
th { background: #f0f3f7; }
tbody tr + tr { border-top: 1px solid var(--line); }
.badge { font-size: 0.8rem; padding: 0.1rem 0.45rem; border-radius: 4px; color: #116329; background: #dafbe1; }
.badge.warn { color: #962234; background: #fff0f1; }
.report-pages { justify-content: end; margin-top: 1rem; }
</style>
