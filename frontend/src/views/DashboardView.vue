<script setup>
// SCR-02 대시보드 (F07-01, PROJECT_SPEC §9.1). 카드 건수·기준 시각·초기 필터는 GET /api/ops/dashboard가 역할별로 준다.
import { computed, onMounted, onUnmounted, ref } from 'vue'
import SiteFreshness from '../components/SiteFreshness.vue'
import { api } from '../api/client.js'
import { session } from '../auth/session.js'
import { dashboardCards } from '../auth/roles.js'

const result = ref(null)
const loading = ref(true)
const error = ref('')
const number = new Intl.NumberFormat('ko-KR')
const kst = new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', dateStyle: 'medium', timeStyle: 'short' })
let mounted = true
/** 0건이 아니면 담당자가 처리할 일이 있는 카드 */
const ATTENTION = new Set(['EXPIRING', 'TRANSFER_DISCREPANCY', 'PENDING_REVIEW'])

/** 로딩 중에는 역할에 맞는 카드 자리만 보여 준다 */
const placeholders = computed(() => dashboardCards(session.user?.role))

/** 응답 카드에 화면 정보(제목·이동 경로)를 붙인다. 화면에 없는 카드는 보이지 않는다 */
const cards = computed(() => {
  const known = new Map(placeholders.value.map((c) => [c.key, c]))
  return (result.value?.cards ?? []).filter((c) => known.has(c.key)).map((c) => ({ ...c, ...known.get(c.key), link: link(known.get(c.key).to, c) }))
})

/** 카드의 초기 필터를 연결 목록의 쿼리로 넘긴다(§9.1, §10.1) */
function link(to, card) {
  const [path, search = ''] = to.split('?')
  return { path, query: { ...Object.fromEntries(new URLSearchParams(search)), ...card.filter, cardCount: String(card.count), cardAsOf: card.dataAsOf ?? null } }
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const response = await api('/api/ops/dashboard')
    if (mounted) result.value = response
  } catch (e) {
    if (mounted) error.value = e.message || '대시보드를 불러오지 못했습니다.'
  } finally {
    if (mounted) loading.value = false
  }
}

onMounted(load)
onUnmounted(() => { mounted = false })
</script>

<template>
  <div class="page-heading">
    <div><h1>대시보드</h1><p>현재 운영 현황을 확인하고 필요한 업무로 이동하세요.</p></div>
    <button type="button" :disabled="loading" @click="load">새로고침</button>
  </div>

  <div v-if="loading" class="cards" aria-busy="true">
    <div v-for="c in placeholders" :key="c.key" class="card skeleton" role="status">
      <strong>{{ c.title }}</strong>
      <span class="skeleton-bar" aria-label="불러오는 중"></span>
    </div>
  </div>

  <div v-else-if="error" class="dashboard-error">
    <p class="error" role="alert">{{ error }}</p>
    <button type="button" @click="load">다시 조회</button>
  </div>

  <template v-else>
    <p v-if="result?.freshness?.warning" class="freshness-alert" role="status">
      수신 이상 사업장이 있습니다
      (미수신 {{ result.freshness.noDataSites }}, 지연 {{ result.freshness.staleSites }}, 순번 누락 {{ result.freshness.missingSeqSites }}).
      재고 카드 수치가 최신이 아닐 수 있습니다.
    </p>
    <div class="cards">
      <RouterLink v-for="c in cards" :key="c.key" :to="c.link" class="card" :data-card="c.key" :class="{ attention: c.count > 0 && ATTENTION.has(c.key) }">
        <span class="card-head">
          <strong>{{ c.title }}</strong>
          <span v-if="c.feedWarning" class="badge" title="사업장 수신 이상: 아래 최신성 표를 확인하세요">최신성 경고</span>
        </span>
        <span class="count">{{ number.format(c.count) }}건</span>
        <span class="hint">{{ c.hint }}</span>
        <span v-if="c.expiredCount != null" class="expired">만료 {{ number.format(c.expiredCount) }}건 별도</span>
        <span class="muted as-of">
          기준
          <time v-if="c.dataAsOf" :datetime="c.dataAsOf">{{ kst.format(new Date(c.dataAsOf)) }}</time>
          <template v-else>시각 없음</template>
        </span>
      </RouterLink>
    </div>
  </template>

  <SiteFreshness />
</template>

<style scoped>
.card-head { display: flex; align-items: center; justify-content: space-between; gap: 0.5rem; }
.cards { grid-template-columns: repeat(auto-fit, minmax(170px, 1fr)); }
.card { align-content: start; border-top: 3px solid #b9c7da; }
.card.attention { border-top-color: #d98a1f; }
.hint { font-size: .84rem; color: #475569; }
.expired { font-size: .84rem; color: var(--danger); }
.count { font-size: 2rem; line-height: 1.2; font-weight: 700; color: var(--navy-deep); font-variant-numeric: tabular-nums; }
.as-of { align-self: end; font-size: 0.78rem; }
.badge { font-size: 0.75rem; font-weight: 600; padding: 0.1rem 0.4rem; border-radius: 4px; color: #962234; background: #fff0f1; white-space: nowrap; }
.freshness-alert { margin: 0 0 1rem; padding: 0.6rem 0.8rem; border-radius: 6px; color: #794700; background: #fff4df; }
.dashboard-error { display: flex; align-items: center; gap: 1rem; }
.skeleton-bar { display: block; height: 1.6rem; width: 60%; border-radius: 4px; background: #eef1f4; }
</style>
