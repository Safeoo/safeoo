<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import CardUpdateNotice from '../components/CardUpdateNotice.vue'
import { api } from '../api/client.js'

const route = useRoute()
const router = useRouter()
const modes = { site: '사업장별', item: '품목별', lot: 'LOT별' }
const mode = ref('site')
const filters = reactive({ siteCode: '', itemCode: '', lotNo: '', includeZero: false })
const result = ref(null)
const loading = ref(false)
const error = ref('')
const retry = ref(0)
const isLot = computed(() => mode.value === 'lot')
const pageCount = computed(() => Math.max(1, Math.ceil(result.value.total / result.value.size)))
const timestamp = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul', dateStyle: 'medium', timeStyle: 'medium',
})
const quantity = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 6 })

function queryText(value) {
  return typeof value === 'string' ? value.trim() : ''
}

function search(page = 0, overrides = {}) {
  const current = { ...filters, ...overrides }
  return router.push({
    path: '/inventory',
    query: {
      groupBy: mode.value,
      siteCode: current.siteCode.trim() || undefined,
      itemCode: current.itemCode.trim() || undefined,
      lotNo: isLot.value ? current.lotNo.trim() || undefined : undefined,
      includeZero: current.includeZero ? 'true' : undefined,
      page: page ? String(page) : undefined,
    },
  }).then(failure => {
    if (failure && route.path === '/inventory' && !page) retry.value++
  })
}

function clearFilters() {
  mode.value = 'site'
  Object.assign(filters, { siteCode: '', itemCode: '', lotNo: '', includeZero: false })
  return router.push('/inventory').then(failure => {
    if (failure) retry.value++
  })
}

function showLots(code) {
  const field = mode.value === 'site' ? 'siteCode' : 'itemCode'
  return router.push({
    path: '/inventory',
    query: { ...route.query, groupBy: 'lot', [field]: code, lotNo: undefined, page: undefined, cardCount: undefined, cardAsOf: undefined },
  })
}

function changePage(page) {
  // 페이지 이동에는 마지막으로 적용한 조건만 사용한다.
  router.push({ path: '/inventory', query: { ...route.query, page: page ? String(page) : undefined } })
}

watch([() => route.fullPath, retry], async (_, __, onCleanup) => {
  if (route.path !== '/inventory') return
  const query = route.query
  mode.value = Object.hasOwn(modes, query.groupBy) && typeof query.groupBy === 'string'
    ? query.groupBy : (queryText(query.lotNo) ? 'lot' : 'site')
  Object.assign(filters, {
    siteCode: queryText(query.siteCode),
    itemCode: queryText(query.itemCode),
    lotNo: isLot.value ? queryText(query.lotNo) : '',
    includeZero: query.includeZero === 'true',
  })
  const rawPage = Number(queryText(query.page))
  const page = Number.isInteger(rawPage) && rawPage >= 0 && rawPage <= 2147483647 ? rawPage : 0
  const params = new URLSearchParams({ page: String(page), size: '50', includeZero: String(filters.includeZero) })
  for (const field of ['siteCode', 'itemCode', 'lotNo']) {
    if (filters[field]) params.set(field, filters[field])
  }
  if (!isLot.value) params.set('groupBy', mode.value)

  let active = true
  onCleanup(() => { active = false })
  result.value = null
  error.value = ''
  loading.value = true
  try {
    const endpoint = isLot.value ? '/api/inventory' : '/api/inventory/summary'
    const response = await api(`${endpoint}?${params}`)
    if (active) result.value = response
  } catch (e) {
    if (active) error.value = e.message || '재고를 조회하지 못했습니다.'
  } finally {
    if (active) loading.value = false
  }
}, { immediate: true })
</script>

<template>
  <h1>재고 조회</h1>

  <form class="inventory-filters" @submit.prevent="search()">
    <label>집계 수준
      <select v-model="mode" @change="search()">
        <option v-for="(label, value) in modes" :key="value" :value="value">{{ label }}</option>
      </select>
    </label>
    <label>사업장 코드 <input v-model="filters.siteCode" /></label>
    <label>품목 코드 <input v-model="filters.itemCode" /></label>
    <label v-if="isLot">LOT 번호 <input v-model="filters.lotNo" /></label>
    <label class="zero-filter"><input v-model="filters.includeZero" type="checkbox" /> 잔량 0 포함</label>
    <button type="submit">조회</button>
    <button type="button" @click="clearFilters">초기화</button>
  </form>

  <section aria-label="재고 조회 결과" :aria-busy="loading">
    <p v-if="loading" role="status">재고를 조회하고 있습니다.</p>
    <div v-else-if="error" class="inventory-error">
      <p class="error" role="alert">{{ error }}</p>
      <button type="button" @click="retry++">다시 조회</button>
    </div>
    <template v-else-if="result">
      <div class="inventory-meta" aria-live="polite">
        <strong>전체 {{ quantity.format(result.total) }}건</strong>
        <CardUpdateNotice :result="result" />
        <span class="muted">원천 기준 시각
          <time v-if="result.dataAsOf" :datetime="result.dataAsOf">{{ timestamp.format(new Date(result.dataAsOf)) }} (KST)</time>
          <span v-else>없음</span>
        </span>
      </div>
      <p v-if="!result.content.length" class="muted">
        {{ result.total ? '이 페이지에는 결과가 없습니다.' : '조건에 맞는 재고가 없습니다.' }}
      </p>
      <div v-else class="inventory-table">
        <table v-if="isLot" aria-label="LOT별 재고">
          <thead><tr><th>사업장</th><th>품목 코드</th><th>품목명</th><th>LOT 번호</th><th class="num">잔량</th><th>제조일</th><th>소비기한</th></tr></thead>
          <tbody>
            <tr v-for="row in result.content" :key="`${row.siteCode}:${row.lotId}`">
              <td>{{ row.siteCode }}</td><td>{{ row.itemCode }}</td><td>{{ row.itemName }}</td>
              <td><RouterLink :to="{ path: '/trace', query: { lotNo: row.lotNo, itemCode: row.itemCode } }">{{ row.lotNo }}</RouterLink></td>
              <td class="num">{{ quantity.format(row.qty) }} {{ row.unit }}</td><td>{{ row.mfgDate ?? '—' }}</td><td>{{ row.expiryDate ?? '—' }}</td>
            </tr>
          </tbody>
        </table>
        <table v-else :aria-label="`${modes[mode]} 재고`">
          <thead><tr><th>{{ mode === 'site' ? '사업장 코드' : '품목 코드' }}</th><th class="num">잔량 (EA)</th><th class="num">잔량 (KG)</th></tr></thead>
          <tbody>
            <tr v-for="row in result.content" :key="row.code">
              <td><button type="button" class="drill-down" @click="showLots(row.code)">{{ row.code }}<span class="muted"> LOT 보기</span></button></td>
              <td class="num">{{ row.qtyByUnit.EA == null ? '—' : quantity.format(row.qtyByUnit.EA) }}</td>
              <td class="num">{{ row.qtyByUnit.KG == null ? '—' : quantity.format(row.qtyByUnit.KG) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <nav v-if="result.page || pageCount > 1" class="inventory-pages" aria-label="재고 결과 페이지">
        <button type="button" :disabled="result.page === 0" @click="changePage(Math.min(result.page - 1, pageCount - 1))">이전</button>
        <span>{{ result.page + 1 }} / {{ pageCount }} 페이지</span>
        <button type="button" :disabled="result.page + 1 >= pageCount" @click="changePage(result.page + 1)">다음</button>
      </nav>
    </template>
  </section>
</template>

<style scoped>
.inventory-filters, .inventory-meta, .inventory-pages, .inventory-error {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.75rem 1rem;
}
.inventory-filters { align-items: end; margin-bottom: 1.25rem; }
.inventory-filters label { display: grid; gap: 0.35rem; font-size: 0.9rem; }
.inventory-filters select {
  font: inherit;
  padding: 0.45rem 0.6rem;
  background: white;
  border: 1px solid var(--line);
  border-radius: 6px;
}
.inventory-filters .zero-filter { display: flex; align-items: center; align-self: center; }
.zero-filter input { width: auto; }
.inventory-meta { justify-content: space-between; margin-bottom: 0.75rem; }
.inventory-table { overflow-x: auto; background: white; border: 1px solid var(--line); border-radius: 8px; }
table { width: 100%; border-collapse: collapse; white-space: nowrap; }
th, td { text-align: left; padding: 0.7rem 1rem; }
th { background: #f0f3f7; }
tbody tr + tr { border-top: 1px solid var(--line); }
.drill-down { color: var(--accent); }
.inventory-pages { justify-content: end; margin-top: 1rem; }
</style>
