<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '../api/client.js'

const route = useRoute(); const router = useRouter()
const filter = reactive({ lotNo: '', itemCode: '', direction: 'backward', customerCode: '', from: '', to: '' })
const trace = ref([]); const deliveries = ref(null); const loading = ref(false); const error = ref('')
const products = computed(() => [...new Map(trace.value.map(row => {
  const lot = filter.direction === 'forward' ? row.relatedLotNo : row.lotNo
  const item = filter.direction === 'forward' ? row.relatedItemCode : row.itemCode
  return [JSON.stringify([item, lot]), { ...row, productLot: lot, productItem: item }]
})).values()])
const dateTime = new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', dateStyle: 'medium', timeStyle: 'medium' })
const number = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 3 })
function loadFilter() {
  for (const key of Object.keys(filter)) filter[key] = String(route.query[key] || (key === 'direction' ? 'backward' : ''))
}
async function search() {
  const q = Object.fromEntries(Object.entries(filter).filter(([, v]) => v))
  if (Object.keys(q).length === Object.keys(route.query).length &&
      Object.entries(q).every(([key, value]) => route.query[key] === value)) {
    await loadTrace()
  } else {
    await router.replace({ path: '/trace', query: q })
  }
}
function clearFilters() {
  Object.assign(filter, { lotNo: '', itemCode: '', direction: 'backward', customerCode: '', from: '', to: '' })
  if (route.path === '/trace' && !Object.keys(route.query).length) {
    trace.value = []
    deliveries.value = null
    error.value = ''
  } else router.replace('/trace')
}
async function loadTrace() {
  error.value = ''; loading.value = true
  try {
    if (!filter.lotNo) throw new Error('LOT 번호를 입력하세요.')
    trace.value = await api(`/api/trace/lots/${encodeURIComponent(filter.lotNo)}?${new URLSearchParams({ itemCode: filter.itemCode, direction: filter.direction })}`)
    const lots = filter.direction === 'forward' ? [...new Set(trace.value.map(row => row.relatedLotNo))] : [filter.lotNo]
    const content = []
    for (const lotNo of lots) {
      let page = 0
      let response
      do {
        const params = new URLSearchParams({ lotNo, size: '200', page: String(page) })
        for (const key of ['customerCode', 'from', 'to']) if (filter[key]) params.set(key, filter[key])
        response = await api(`/api/trace/deliveries?${params}`)
        content.push(...response.content)
        page++
      } while (page * response.size < response.total)
    }
    deliveries.value = { content }
  } catch (e) { error.value = e.details?.[0]?.message || e.message || '추적 조회에 실패했습니다.' }
  finally { loading.value = false }
}
watch(() => route.fullPath, () => {
  loadFilter()
  if (route.query.lotNo) loadTrace()
  else { trace.value = []; deliveries.value = null }
}, { immediate: true })
</script>

<template>
  <h1>LOT 및 납품 추적</h1>
  <form class="filters" @submit.prevent="search">
    <label>LOT 번호 <input v-model="filter.lotNo" required /></label>
    <label>품목 코드 <input v-model="filter.itemCode" /></label>
    <label>추적 방향 <select v-model="filter.direction"><option value="backward">역추적(원재료)</option><option value="forward">정추적(완제품)</option></select></label>
    <label>납품처 <input v-model="filter.customerCode" /></label>
    <label>시작일 <input v-model="filter.from" type="date" /></label><label>종료일 <input v-model="filter.to" type="date" /></label>
    <button>조회</button>
    <button type="button" @click="clearFilters">초기화</button>
  </form>
  <p v-if="loading" role="status">추적 정보를 조회하고 있습니다.</p><p v-if="error" class="error" role="alert">{{ error }}</p>
  <p v-if="!route.query.lotNo && !loading" class="muted">LOT 번호를 입력하면 계보와 이동 및 납품 이력을 함께 조회합니다.</p>
  <section v-if="!loading && !error && route.query.lotNo" aria-label="LOT 추적 결과">
    <h2>LOT genealogy</h2><p v-if="!trace.length" class="muted">연결된 LOT가 없습니다.</p>
    <div v-else class="table"><table><thead><tr><th>생산번호</th><th>관련 LOT</th><th>품목</th><th>사업장</th><th>공급사</th><th>사용량</th></tr></thead><tbody><tr v-for="row in trace" :key="`${row.productionNo}-${row.relatedLotNo}`"><td>{{ row.productionNo }}</td><td>{{ row.relatedLotNo }}</td><td>{{ row.relatedItemCode }}</td><td>{{ row.siteCode }}</td><td>{{ row.supplierCode || '-' }}</td><td>{{ number.format(row.qtyUsed) }}</td></tr></tbody></table></div>
    <section v-for="product in products" :key="`${product.productItem}/${product.productLot}`">
      <h2>{{ product.productItem }} / {{ product.productLot }} 유통 경로</h2>
      <ol v-if="product.movements?.length" class="movement-path">
        <li v-for="move in product.movements" :key="move.shipmentNo">
          <strong>{{ move.fromSite || '미확인' }} → {{ move.toSite || '미확인' }}</strong>
          <span>이동 {{ move.shipmentNo }}, 출고 {{ move.qtyOut ?? '미확인' }} / 입고 {{ move.qtyIn ?? '미확인' }}</span>
          <span class="badge" :class="{ warn: move.status === 'OVERDUE' || move.status === 'MISMATCH' }">{{ move.status }}</span>
        </li>
      </ol>
      <p v-if="!product.movements?.length">사업장 이동 이력이 없습니다.</p>
      <p v-for="delivery in product.netDeliveries" :key="delivery.customerCode">
        {{ delivery.customerCode }} 순납품량: {{ number.format(delivery.netQty) }} (전체 기간 출고 − 반품)
      </p>
    </section>
    <h2>납품 및 반품 이력</h2><p v-if="!deliveries?.content?.length" class="muted">납품 이력이 없습니다.</p>
    <div v-else class="table"><table><thead><tr><th>시각(KST)</th><th>유형</th><th>납품처</th><th>LOT</th><th>수량</th></tr></thead><tbody><tr v-for="row in deliveries.content" :key="row.txnId"><td>{{ dateTime.format(new Date(row.occurredAt)) }}</td><td>{{ row.txnType }}</td><td>{{ row.customerCode }}</td><td>{{ row.lotNo }}</td><td>{{ number.format(row.qty) }} {{ row.unit }}</td></tr></tbody></table></div>
  </section>
</template>

<style scoped>.filters{display:flex;flex-wrap:wrap;gap:1rem;align-items:end}.filters label{display:grid;gap:.3rem}.table{overflow:auto;background:#fff;border:1px solid var(--line);margin:.75rem 0}table{width:100%;border-collapse:collapse;white-space:nowrap}th,td{padding:.6rem .8rem;text-align:left}th{background:#f0f3f7}tbody tr+tr{border-top:1px solid var(--line)}.error{color:#b42318}.muted{color:#667085}</style>
