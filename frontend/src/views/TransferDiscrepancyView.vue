<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import CardUpdateNotice from '../components/CardUpdateNotice.vue'
import { api } from '../api/client.js'

const route = useRoute()
const router = useRouter()
const combined = 'MISMATCH,OVERDUE'
const labels = { MISMATCH: '수량 불일치', OVERDUE: '입고 지연' }
const filter = reactive({ siteCode: '', status: combined })
const result = ref(null)
const error = ref('')
const loading = ref(true)
const retry = ref(0)
const pages = computed(() => Math.max(1, Math.ceil(result.value.total / result.value.size)))
const number = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 3 })

function textParam(value) {
  return typeof value === 'string' ? value.trim() : ''
}

function appliedStatus() {
  const status = textParam(route.query.status)
  return Object.hasOwn(labels, status) ? status : combined
}

watch([() => route.query.siteCode, () => route.query.status], () => {
  filter.siteCode = textParam(route.query.siteCode)
  filter.status = appliedStatus()
}, { immediate: true })

async function search() {
  const failure = await router.push({ query: { tab: 'discrepancies', siteCode: filter.siteCode.trim() || undefined, status: filter.status } })
  if (failure) retry.value++
}

function changePage(page) {
  router.push({ query: { ...route.query, tab: 'discrepancies', page: page ? String(page) : undefined } })
}

watch([() => route.fullPath, retry], async (_, __, onCleanup) => {
  if (route.path !== '/inventory/movements') return
  let active = true
  onCleanup(() => { active = false })
  const rawPage = Number(textParam(route.query.page))
  const page = Number.isInteger(rawPage) && rawPage >= 0 && rawPage <= 2147483647 ? rawPage : 0
  const params = new URLSearchParams({ status: appliedStatus(), page: String(page), size: '50' })
  const siteCode = textParam(route.query.siteCode)
  if (siteCode) params.set('siteCode', siteCode)

  loading.value = true
  result.value = null
  error.value = ''
  try {
    const response = await api(`/api/transfers?${params}`)
    if (active) result.value = response
  } catch (cause) {
    if (active) error.value = cause.details?.[0]?.message || cause.message || '이동 불일치 목록을 조회하지 못했습니다.'
  } finally {
    if (active) loading.value = false
  }
}, { immediate: true })

const kst = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul', dateStyle: 'medium', timeStyle: 'medium',
})
</script>

<template>
  <h1>이동 불일치</h1>
  <form class="transfer-filters" @submit.prevent="search">
    <label>사업장 코드(출발 또는 도착) <input v-model="filter.siteCode" /></label>
    <label>상태
      <select v-model="filter.status">
        <option :value="combined">전체</option>
        <option v-for="(label, status) in labels" :key="status" :value="status">{{ label }}</option>
      </select>
    </label>
    <button type="submit">조회</button>
  </form>
  <section aria-label="이동 불일치 조회 결과" :aria-busy="loading">
    <p v-if="loading" role="status">이동 불일치 목록을 조회하고 있습니다.</p>
    <div v-else-if="error">
      <p class="error" role="alert">{{ error }}</p>
      <button type="button" @click="retry++">다시 조회</button>
    </div>
    <template v-else-if="result">
      <div class="transfer-meta" aria-live="polite">
        <strong>전체 {{ number.format(result.total) }}건</strong>
        <CardUpdateNotice :result="result" />
        <span class="muted">원천 기준 시각
          <time v-if="result.dataAsOf" :datetime="result.dataAsOf">{{ kst.format(new Date(result.dataAsOf)) }} (KST)</time>
          <span v-else>없음</span>
        </span>
      </div>
      <div v-if="result.content.length" class="transfer-table">
        <table aria-label="이동 불일치 목록">
          <thead><tr>
            <th scope="col">이동 번호</th><th scope="col">출발 사업장</th><th scope="col">도착 사업장</th>
            <th scope="col">LOT</th><th scope="col">출고 수량</th><th scope="col">입고 수량</th>
            <th scope="col" aria-sort="descending">출고 시각 (KST)</th><th scope="col">상태</th>
          </tr></thead>
          <tbody>
            <tr v-for="row in result.content" :key="row.shipmentNo">
              <td>{{ row.shipmentNo }}</td><td>{{ row.fromSiteCode ?? '—' }}</td><td>{{ row.toSiteCode ?? '—' }}</td>
              <td>{{ row.lotNo ?? '—' }}</td><td>{{ row.qtyOut == null ? '—' : number.format(row.qtyOut) }}</td>
              <td>{{ row.qtyIn == null ? '미입고' : number.format(row.qtyIn) }}</td>
              <td><time v-if="row.outAt" :datetime="row.outAt">{{ kst.format(new Date(row.outAt)) }}</time><span v-else>—</span></td>
              <td><span :class="['transfer-status', row.status]">{{ labels[row.status] ?? row.status }}</span></td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="muted">{{ result.total ? '이 페이지에는 이동 건이 없습니다.' : '조건에 맞는 이동 불일치가 없습니다.' }}</p>
      <nav v-if="result.page || pages > 1" class="transfer-pages" aria-label="이동 불일치 페이지">
        <button type="button" :disabled="result.page === 0" @click="changePage(Math.min(result.page - 1, pages - 1))">이전</button>
        <span>{{ result.page + 1 }} / {{ pages }} 페이지</span>
        <button type="button" :disabled="result.page + 1 >= pages" @click="changePage(result.page + 1)">다음</button>
      </nav>
    </template>
  </section>
</template>

<style scoped>
.transfer-filters, .transfer-meta, .transfer-pages { display: flex; flex-wrap: wrap; gap: .75rem 1rem; align-items: center; }
.transfer-filters { align-items: end; margin-bottom: 1rem; }
.transfer-filters label { display: grid; gap: .35rem; font-size: .9rem; }
select { font: inherit; padding: .45rem .6rem; border: 1px solid var(--line); border-radius: 6px; background: white; }
.transfer-meta { justify-content: space-between; margin-bottom: .75rem; }
.transfer-table { overflow-x: auto; background: white; border: 1px solid var(--line); border-radius: 6px; }
table { width: 100%; border-collapse: collapse; white-space: nowrap; }
th, td { padding: .65rem .85rem; text-align: left; }
th { background: #f0f3f7; }
tbody tr + tr { border-top: 1px solid var(--line); }
.transfer-status { display: inline-block; padding: .2rem .4rem; border-radius: 4px; font-weight: 600; }
.MISMATCH { color: #962234; background: #fff0f1; }
.OVERDUE { color: #794700; background: #fff4df; }
.transfer-pages { margin-top: .75rem; justify-content: end; }
</style>
