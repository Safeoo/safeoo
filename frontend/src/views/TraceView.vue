<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '../api/client.js'
import { TRANSFER_STATUS, TXN_TYPE, qty } from '../recall/labels.js'

const route = useRoute(); const router = useRouter()
const filter = reactive({ lotNo: '', itemCode: '', direction: 'backward', customerCode: '', from: '', to: '' })
const trace = ref([]); const deliveries = ref(null); const loading = ref(false); const error = ref('')
// 조회 전에 방향 선택만 바꿔도 결과 해석이 바뀌지 않게, 조회한 주소의 방향을 쓴다
const forward = computed(() => route.query.direction === 'forward')
/** 완제품 LOT마다 원재료 → 생산 → 이동 → 납품처를 한 묶음으로 만든다. API는 원재료 LOT마다 한 행을 준다 */
const products = computed(() => {
  const groups = new Map()
  for (const row of trace.value) {
    const [item, lot, materialItem, materialLot] = forward.value
      ? [row.relatedItemCode, row.relatedLotNo, row.itemCode, row.lotNo]
      : [row.itemCode, row.lotNo, row.relatedItemCode, row.relatedLotNo]
    const key = JSON.stringify([item, lot])
    if (!groups.has(key)) groups.set(key, { ...row, key, item, lot, materials: [], productions: new Set(), sites: new Set() })
    const group = groups.get(key)
    group.materials.push({ item: materialItem, lot: materialLot, supplier: row.supplierCode, used: row.qtyUsed, productionNo: row.productionNo })
    if (row.productionNo) group.productions.add(row.productionNo)
    if (row.siteCode) group.sites.add(row.siteCode)
  }
  return [...groups.values()].map(group => {
    const customers = [...(group.netDeliveries ?? [])].sort((a, b) => b.netQty - a.netQty)
    return { ...group, movements: group.movements ?? [], customers, netTotal: customers.reduce((total, row) => total + Number(row.netQty), 0) }
  })
})
const dateTime = new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', dateStyle: 'medium', timeStyle: 'medium' })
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
    <button type="submit">조회</button>
    <button type="button" @click="clearFilters">초기화</button>
  </form>
  <p v-if="loading" role="status">추적 정보를 조회하고 있습니다.</p><p v-if="error" class="error" role="alert">{{ error }}</p>
  <p v-if="!route.query.lotNo && !loading" class="muted">LOT 번호를 입력하면 계보와 이동 및 납품 이력을 함께 조회합니다.</p>
  <section v-if="!loading && !error && route.query.lotNo" aria-label="LOT 추적 결과">
    <p v-if="!trace.length" class="muted">연결된 LOT가 없습니다.</p>
    <section v-for="(product, i) in products" :key="product.key" class="flow-panel" :aria-label="`${product.lot} 추적`">
      <h2>{{ product.lot }} <span class="muted">{{ forward ? '정추적' : '역추적' }}</span></h2>
      <ol class="flow">
        <li>
          <h3>원재료 <span>{{ product.materials.length }}종</span></h3>
          <div v-for="m in product.materials" :key="`${m.productionNo}-${m.lot}`" class="node" :class="{ searched: forward }">
            <strong>{{ m.lot }}</strong><span>공급사 {{ m.supplier || '—' }}, 사용량 {{ qty(m.used) }}</span></div>
        </li>
        <li>
          <h3>완제품</h3>
          <div class="node" :class="{ searched: !forward }"><strong>{{ product.lot }}</strong><span>품목 {{ product.item }}<template v-if="product.sites.size">, 생산 {{ [...product.sites].join(', ') }}</template></span>
            <span v-for="no in product.productions" :key="no">생산번호 {{ no }}</span></div>
        </li>
        <li>
          <h3>사업장 이동 <span>{{ product.movements.length }}건</span></h3>
          <p v-if="!product.movements.length" class="muted">사업장 이동 이력이 없습니다.</p>
          <div v-for="move in product.movements" :key="move.shipmentNo" class="node" :title="`이동 번호 ${move.shipmentNo}`">
            <strong>{{ move.fromSite || '미확인' }} → {{ move.toSite || '미확인' }}</strong>
            <span>출고 {{ move.qtyOut == null ? '미확인' : qty(move.qtyOut) }} / 입고 {{ move.qtyIn == null ? '미확인' : qty(move.qtyIn) }}</span>
            <span class="badge" :class="{ warn: ['OVERDUE', 'MISMATCH', 'IN_BEFORE_OUT'].includes(move.status), ok: move.status === 'RECEIVED' }">{{ TRANSFER_STATUS[move.status] ?? move.status }}</span></div>
        </li>
        <li>
          <h3>납품처 <span>{{ product.customers.length }}곳</span></h3>
          <p v-if="!product.customers.length" class="muted">납품 이력이 없습니다.</p>
          <div v-else class="node"><strong>순납품량: {{ qty(product.netTotal) }}</strong><span>전체 기간 출고 − 반품</span>
            <ul class="customers"><li v-for="c in product.customers" :key="c.customerCode"><span>{{ c.customerCode }}</span><strong>{{ qty(c.netQty) }}</strong></li></ul></div>
        </li>
      </ol>
    </section>
    <h2>납품 및 반품 이력 <span v-if="deliveries?.content?.length" class="muted">{{ deliveries.content.length }}건</span></h2><p v-if="!deliveries?.content?.length" class="muted">납품 이력이 없습니다.</p>
    <div v-else class="table history"><table><thead><tr><th>시각(KST)</th><th>유형</th><th>납품처</th><th>LOT</th><th class="num">수량</th></tr></thead><tbody><tr v-for="row in deliveries.content" :key="row.txnId"><td>{{ dateTime.format(new Date(row.occurredAt)) }}</td><td><span class="badge" :class="{ warn: row.txnType === 'RETURN' }">{{ TXN_TYPE[row.txnType] ?? row.txnType }}</span></td><td>{{ row.customerCode }}</td><td>{{ row.lotNo }}</td><td class="num">{{ qty(row.qty) }} {{ row.unit }}</td></tr></tbody></table></div>
  </section>
</template>

<style scoped>
.table table { white-space: nowrap; }
.history { max-height: 420px; }
h2 .muted { margin-left: .4rem; font-size: .85rem; font-weight: 500; }
.flow-panel { margin-bottom: 1.1rem; padding: 1rem 1.25rem 1.25rem; border: 1px solid var(--line); border-radius: var(--radius); background: #fff; box-shadow: var(--shadow); }
.flow-panel h2 { margin: 0 0 .9rem; }
.flow { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 2.2rem; margin: 0; padding: 0; list-style: none; }
.flow > li { position: relative; min-width: 0; }
.flow > li + li::before { content: '→'; position: absolute; left: -1.65rem; top: 2.5rem; color: var(--green); font-size: 1.2rem; font-weight: 700; }
.flow h3 { margin: 0 0 .6rem; padding-bottom: .4rem; border-bottom: 3px solid var(--green); color: var(--navy-deep); font-size: .92rem; }
.flow h3 span { float: right; color: var(--muted); font-size: .8rem; font-weight: 500; }
.node { display: grid; justify-items: start; gap: .2rem; margin-bottom: .5rem; padding: .6rem .75rem; border: 1px solid var(--line); border-radius: 7px; background: #f9fbfd; font-size: .8rem; overflow-wrap: anywhere; }
.node > strong { color: var(--navy-deep); font-size: .87rem; }
.node > span:not(.badge) { color: var(--muted); }
.node.searched { border-color: var(--green); background: #eef8f2; }
.customers { width: 100%; max-height: 260px; margin: .4rem 0 0; padding: 0; overflow: auto; list-style: none; }
.customers li { display: flex; justify-content: space-between; padding: .28rem .4rem .28rem 0; border-top: 1px solid var(--line); font-variant-numeric: tabular-nums; }
@media (max-width: 1100px) { .flow { grid-template-columns: 1fr; gap: 1rem; } .flow > li + li::before { content: none; } }
</style>
