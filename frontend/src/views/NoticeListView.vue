<script setup>
// SCR-07 회수 공고 목록 (F05-02). 조건·페이지는 주소에 두어 상세에서 돌아와도 그대로다(§9.2).
// 대시보드 카드에서 오면 카드의 초기 필터(firstSeenFrom·firstSeenTo, candidateStatus)가 주소로 넘어온다(§9.1).
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '../api/client.js'
import { AI_STATUS, CANDIDATE_STATUS, MATCH_STATUS, WARN, date, time } from '../notice/labels.js'

const route = useRoute()
const router = useRouter()
const filters = reactive({ from: '', to: '', matchStatus: '', candidateStatus: '' })
const result = ref(null)
const loading = ref(false)
const error = ref('')
const reload = ref(0)
const number = new Intl.NumberFormat('ko-KR')

const text = (value) => (typeof value === 'string' ? value.trim() : '')
const firstSeen = computed(() => ({ from: text(route.query.firstSeenFrom), to: text(route.query.firstSeenTo) }))
const pageCount = computed(() => Math.max(1, Math.ceil(result.value.total / result.value.size)))

/** 카드에서 왔고 목록 기준 시각이 더 최신인데 건수가 다르면 안내한다(§9.1) */
const cardChange = computed(() => {
  const count = Number(text(route.query.cardCount))
  const asOf = text(route.query.cardAsOf)
  if (!result.value || !text(route.query.cardCount) || !Number.isInteger(count) || !asOf || !result.value.dataAsOf) return null
  if (new Date(result.value.dataAsOf) <= new Date(asOf) || result.value.total === count) return null
  return { card: count, now: result.value.total }
})

function search(overrides = {}) {
  const next = { ...filters, ...overrides }
  const query = { ...route.query }
  delete query.page
  delete query.cardCount
  delete query.cardAsOf
  for (const field of Object.keys(filters)) {
    query[field] = text(next[field]) || undefined
  }
  return router.push({ path: '/notices', query })
}

function clearFilters() {
  if (!Object.keys(route.query).length) reload.value++
  else router.push('/notices')
}

function clearFirstSeen() {
  const query = { ...route.query, firstSeenFrom: undefined, firstSeenTo: undefined, page: undefined, cardCount: undefined, cardAsOf: undefined }
  return router.push({ path: '/notices', query })
}

function changePage(page) {
  return router.push({ path: '/notices', query: { ...route.query, page: page ? String(page) : undefined } })
}

watch([() => route.fullPath, reload], async (_, __, onCleanup) => {
  if (route.path !== '/notices') return
  for (const field of Object.keys(filters)) filters[field] = text(route.query[field])
  const page = Number(text(route.query.page))
  const params = new URLSearchParams({ page: String(Number.isInteger(page) && page > 0 ? page : 0), size: '50' })
  for (const [field, value] of Object.entries(filters)) {
    if (value) params.set(field, value)
  }
  if (firstSeen.value.from) params.set('firstSeenFrom', firstSeen.value.from)
  if (firstSeen.value.to) params.set('firstSeenTo', firstSeen.value.to)

  let active = true
  onCleanup(() => { active = false })
  result.value = null
  error.value = ''
  loading.value = true
  try {
    const response = await api(`/api/notices?${params}`)
    if (active) result.value = response
  } catch (e) {
    if (active) error.value = e.details?.[0]?.message ?? e.message ?? '공고를 조회하지 못했습니다.'
  } finally {
    if (active) loading.value = false
  }
}, { immediate: true })
</script>

<template>
  <h1>회수 공고</h1>

  <form class="notice-filters" @submit.prevent="search()">
    <label>등록일 시작 <input v-model="filters.from" type="date" /></label>
    <label>등록일 끝 <input v-model="filters.to" type="date" /></label>
    <label>매칭 상태
      <select v-model="filters.matchStatus" @change="search()">
        <option value="">전체</option>
        <option v-for="(label, value) in MATCH_STATUS" :key="value" :value="value">{{ label }}</option>
      </select>
    </label>
    <label>후보 검토 상태
      <select v-model="filters.candidateStatus" @change="search()">
        <option value="">전체</option>
        <option v-for="(label, value) in CANDIDATE_STATUS" :key="value" :value="value">{{ label }} 후보 있음</option>
      </select>
    </label>
    <button type="submit">조회</button>
    <button type="button" @click="clearFilters">초기화</button>
    <button type="button" :disabled="loading" @click="reload++">새로고침</button>
  </form>

  <p v-if="firstSeen.from || firstSeen.to" class="chip">
    최초 수집 {{ time(firstSeen.from) }} ~ {{ time(firstSeen.to) }}
    <button type="button" @click="clearFirstSeen">조건 해제</button>
  </p>

  <section aria-label="회수 공고 목록" :aria-busy="loading">
    <p v-if="loading" role="status">공고를 조회하고 있습니다.</p>
    <div v-else-if="error" class="notice-error">
      <p class="error" role="alert">{{ error }}</p>
      <button type="button" @click="reload++">다시 조회</button>
    </div>
    <template v-else-if="result">
      <div class="notice-meta" aria-live="polite">
        <strong>전체 {{ number.format(result.total) }}건</strong>
        <span v-if="cardChange" class="update-note" role="status">
          데이터가 갱신되어 카드 {{ number.format(cardChange.card) }}건 → 현재 {{ number.format(cardChange.now) }}건
        </span>
        <span class="muted">원천 기준 시각
          <time v-if="result.dataAsOf" :datetime="result.dataAsOf">{{ time(result.dataAsOf) }} (KST)</time>
          <span v-else>없음</span>
        </span>
      </div>
      <p v-if="!result.content.length" class="muted">
        {{ result.total ? '이 페이지에는 결과가 없습니다.' : '조건에 맞는 공고가 없습니다.' }}
      </p>
      <div v-else class="notice-table">
        <table aria-label="회수 공고">
          <thead>
            <tr><th>최초 수집</th><th>등록일</th><th>제품명</th><th>업체</th><th>회수 등급</th><th>AI 요약</th><th>매칭 상태</th><th class="num">후보(대기/전체)</th></tr>
          </thead>
          <tbody>
            <tr v-for="n in result.content" :key="n.noticeId" :data-notice="n.noticeId">
              <td>{{ time(n.firstSeenAt) }}</td>
              <td>{{ date(n.createdAt) }}</td>
              <td><RouterLink :to="`/notices/${n.noticeId}`">{{ n.productName || '(제품명 없음)' }}</RouterLink></td>
              <td>{{ n.businessName || '—' }}</td>
              <td>{{ n.gradeName || '—' }}</td>
              <td>
                <template v-if="n.hazardType">{{ n.hazardType }} ({{ n.severityHint }})</template>
                <span v-else-if="WARN.has(n.aiStatus)" class="badge warn">{{ AI_STATUS[n.aiStatus] }}</span>
                <span v-else class="muted">대기</span>
              </td>
              <td><span class="badge" :class="{ warn: WARN.has(n.matchStatus) }">{{ MATCH_STATUS[n.matchStatus] ?? n.matchStatus ?? '—' }}</span></td>
              <td class="num">
                <strong v-if="n.pendingCount">{{ n.pendingCount }}</strong><span v-else>0</span>
                / {{ n.candidateCount }}
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <nav v-if="result.page || pageCount > 1" class="notice-pages" aria-label="공고 목록 페이지">
        <button type="button" :disabled="result.page === 0" @click="changePage(Math.min(result.page - 1, pageCount - 1))">이전</button>
        <span>{{ result.page + 1 }} / {{ pageCount }} 페이지</span>
        <button type="button" :disabled="result.page + 1 >= pageCount" @click="changePage(result.page + 1)">다음</button>
      </nav>
    </template>
  </section>
</template>

<style scoped>
.notice-filters, .notice-meta, .notice-pages, .notice-error {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.75rem 1rem;
}
.notice-filters { align-items: end; margin-bottom: 1rem; }
.notice-filters label { display: grid; gap: 0.35rem; font-size: 0.9rem; }
.notice-filters select { font: inherit; padding: 0.45rem 0.6rem; background: white; border: 1px solid var(--line); border-radius: 6px; }
.chip { display: inline-flex; align-items: center; gap: 0.6rem; margin: 0 0 1rem; padding: 0.35rem 0.6rem; border-radius: 6px; background: #eaf1fb; }
.chip button { padding: 0.15rem 0.5rem; font-size: 0.85rem; }
.notice-meta { justify-content: space-between; margin-bottom: 0.75rem; }
.update-note { padding: 0.2rem 0.5rem; border-radius: 4px; color: #794700; background: #fff4df; }
.notice-table { overflow-x: auto; background: white; border: 1px solid var(--line); border-radius: 8px; }
table { width: 100%; border-collapse: collapse; white-space: nowrap; }
th, td { text-align: left; padding: 0.6rem 0.9rem; }
th { background: #f0f3f7; }
tbody tr + tr { border-top: 1px solid var(--line); }
.badge { font-size: 0.8rem; padding: 0.1rem 0.45rem; border-radius: 4px; background: #eef1f4; }
.badge.warn { color: #962234; background: #fff0f1; }
.notice-pages { justify-content: end; margin-top: 1rem; }
</style>
