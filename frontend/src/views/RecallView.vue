<script setup>
// SCR-08 회수 건 목록·상세 (F05-04). 상세는 요약과 상태 변경을 맨 위에 두고, 납품처는 LOT별로 접어서 보여 준다.
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '../api/client.js'
import { session } from '../auth/session.js'
import { BLOCK_BADGE, BLOCK_STATUS, CASE_ACTION, CASE_BADGE, CASE_STATUS, kstTime, qty } from '../recall/labels.js'

const route = useRoute(); const router = useRouter()
const detail = ref(null); const list = ref(null); const loading = ref(false); const saving = ref(false); const error = ref('')
const message = ref('')
const notices = reactive({}); const itemNames = ref({})
const selectedLots = ref([]); const returned = reactive({})
const selectedSites = ref([])
const caseId = computed(() => route.params.id ? Number(route.params.id) : null)
const canEdit = computed(() => session.user?.role === 'QUALITY_MANAGER')
const page = computed(() => Math.max(0, Number(route.query.page) || 0))
const nextStatuses = computed(() => ({ REGISTERED: ['IN_PROGRESS', 'CANCELLED'], IN_PROGRESS: ['COMPLETED', 'CANCELLED'] })[detail.value?.status] || [])
const closed = computed(() => ['COMPLETED', 'CANCELLED'].includes(detail.value?.status))
const steps = computed(() => detail.value?.status === 'CANCELLED' ? ['REGISTERED', 'CANCELLED'] : ['REGISTERED', 'IN_PROGRESS', 'COMPLETED'])

const notice = computed(() => notices[detail.value?.noticeId])
const lotNo = computed(() => Object.fromEntries((detail.value?.lots ?? []).map(lot => [lot.lotId, lot.lotNo])))
const stockSites = computed(() => [...new Set((detail.value?.stock ?? []).map(row => row.siteCode))].sort())
const sum = (rows, key) => rows.reduce((total, row) => total + Number(row[key] ?? 0), 0)

/** LOT마다 사업장 재고, 납품처, 회수 확인 현황을 묶는다 */
const lotRows = computed(() => (detail.value?.lots ?? []).map(lot => {
  const stock = detail.value.stock.filter(row => row.lotId === lot.lotId)
  const targets = detail.value.targets.filter(row => row.lotId === lot.lotId)
  const customers = targets.filter(row => row.targetType === 'CUSTOMER')
  // 등록 뒤 재고가 빠진 사업장도 회수 대상 이력으로 남긴다
  const past = targets.filter(row => row.targetType !== 'CUSTOMER' && !stock.some(s => s.siteCode === row.targetCode))
  return {
    ...lot, customers,
    sites: [...stock, ...past.map(row => ({ siteCode: row.targetCode, qty: lot.selected ? 0 : null }))],
    stockQty: sum(stock, 'qty'), shippedQty: sum(customers, 'shippedQty'),
    confirmed: customers.filter(row => row.confirmedReturnedQty != null).length,
  }
}))
const summary = computed(() => {
  const lots = lotRows.value.filter(lot => lot.selected)
  const customers = lots.flatMap(lot => lot.customers)
  return {
    lots: lots.length, stock: sum(lots, 'stockQty'), shipped: sum(customers, 'shippedQty'),
    customers: new Set(customers.map(row => row.targetCode)).size,
    returned: sum(customers, 'confirmedReturnedQty'),
    confirmed: customers.filter(row => row.confirmedReturnedQty != null).length, targets: customers.length,
  }
})

/** 제품명은 회수 건 API에 없어 공고에서 읽는다. 실패해도 회수 업무는 계속할 수 있게 번호만 보인다 */
async function loadNotices(ids) {
  await Promise.allSettled([...new Set(ids)].filter(id => !notices[id]).map(async id => { notices[id] = await api(`/api/notices/${id}`) }))
}
async function loadItemNames(noticeId) {
  const response = await api(`/api/notices/${noticeId}/candidates`).catch(() => null)
  itemNames.value = Object.fromEntries((response?.candidates ?? []).map(c => [c.item.itemCode, c.item.name]))
}

async function load() {
  const path = route.fullPath; const id = caseId.value
  error.value = ''; loading.value = true
  if (detail.value?.caseId !== id) { detail.value = null; itemNames.value = {}; for (const key of Object.keys(returned)) delete returned[key] }
  try {
    if (id) {
      const response = await api(`/api/recalls/${id}`)
      if (route.fullPath !== path) return
      // 한 납품처를 저장한 뒤 다시 읽어도 다른 칸에 입력 중인 값은 지우지 않는다
      const before = Object.fromEntries((detail.value?.targets ?? []).map(t => [t.targetId, t.confirmedReturnedQty ?? '']))
      for (const target of response.targets) {
        const typed = returned[target.targetId]
        if (typed === undefined || typed === before[target.targetId]) returned[target.targetId] = target.confirmedReturnedQty ?? ''
      }
      const first = !detail.value
      detail.value = response
      selectedLots.value = response.lots.filter(lot => lot.selected).map(lot => lot.lotId)
      selectedSites.value = []
      if (first) { loadNotices([response.noticeId]); loadItemNames(response.noticeId) }
    } else {
      const response = await api(`/api/recalls?page=${page.value}&size=50`)
      if (route.fullPath !== path) return
      list.value = response
      loadNotices((response.content ?? []).map(row => row.noticeId))
    }
  } catch (e) { if (route.fullPath === path) error.value = e.message || '회수 건을 조회하지 못했습니다.' }
  finally { if (route.fullPath === path) loading.value = false }
}

async function change(action) {
  if (!caseId.value || saving.value) return
  // 완료와 취소는 되돌릴 수 없다
  if (['COMPLETED', 'CANCELLED'].includes(action) && !window.confirm(`${CASE_ACTION[action]} 처리하면 되돌릴 수 없습니다. 계속할까요?`)) return
  error.value = ''; message.value = ''; saving.value = true
  let done = '저장했습니다.'
  try {
    if (action === 'lots') { await api(`/api/recalls/${caseId.value}/lots`, { method: 'PUT', body: { lotIds: selectedLots.value } }); done = 'LOT 범위를 확정했습니다.' }
    else if (action === 'block') { await api(`/api/recalls/${caseId.value}/block-requests`, { method: 'POST', body: { siteCodes: selectedSites.value } }); done = '출고 차단을 요청했습니다.' }
    else if (action === 'refresh') { await api(`/api/recalls/${caseId.value}/targets/refresh`, { method: 'POST' }); done = '최신 거래를 반영했습니다.' }
    else if (action.startsWith('target:')) {
      const id = Number(action.slice(7))
      await api(`/api/recalls/${caseId.value}/targets/${id}`, { method: 'PATCH', body: { confirmedReturnedQty: Number(returned[id]) } })
      done = '확인 회수량을 저장했습니다.'
    } else { await api(`/api/recalls/${caseId.value}/status`, { method: 'PATCH', body: { status: action } }); done = `상태를 "${CASE_STATUS[action]}"(으)로 바꿨습니다.` }
    await load()
    if (!error.value) message.value = done
  } catch (e) {
    if (e.status === 409) await load()
    error.value = e.message || '변경하지 못했습니다.'
  } finally { saving.value = false }
}

watch(() => route.fullPath, () => { message.value = ''; load() }, { immediate: true })
</script>

<template>
  <template v-if="!caseId">
    <h1>회수 건</h1>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <p v-if="loading" role="status">회수 정보를 조회하고 있습니다.</p>
    <section v-else-if="list">
      <p class="list-total"><strong>전체 {{ qty(list.total) }}건</strong></p>
      <p v-if="!list.content.length" class="muted">등록된 회수 건이 없습니다.</p>
      <div v-else class="table"><table aria-label="회수 건"><thead><tr><th>회수 건</th><th>공고 제품명</th><th>업체</th><th>회수 등급</th><th>상태</th><th>등록 시각</th><th>종료 시각</th></tr></thead>
        <tbody><tr v-for="row in list.content" :key="row.caseId">
          <td><RouterLink :to="`/recalls/${row.caseId}`">#{{ row.caseId }}</RouterLink></td>
          <td><RouterLink :to="`/recalls/${row.caseId}`"><strong>{{ notices[row.noticeId]?.productName || `공고 ${row.noticeId}` }}</strong></RouterLink></td>
          <td>{{ notices[row.noticeId]?.businessName || '—' }}</td>
          <td>{{ notices[row.noticeId]?.gradeName || '—' }}</td>
          <td><span class="badge" :class="CASE_BADGE[row.status]">{{ CASE_STATUS[row.status] ?? row.status }}</span></td>
          <td>{{ kstTime(row.createdAt) }}</td><td>{{ kstTime(row.closedAt) }}</td>
        </tr></tbody></table></div>
      <nav v-if="page || list.total > list.size" class="pages" aria-label="회수 건 목록 페이지">
        <button :disabled="page === 0" @click="router.push({ path: '/recalls', query: { page: page - 1 } })">이전</button>
        <span>{{ page + 1 }} / {{ Math.max(1, Math.ceil(list.total / list.size)) }} 페이지</span>
        <button :disabled="(page + 1) * list.size >= list.total" @click="router.push({ path: '/recalls', query: { page: page + 1 } })">다음</button>
      </nav>
    </section>
  </template>

  <template v-else>
    <p class="back"><RouterLink to="/recalls">← 회수 건 목록</RouterLink></p>
    <p v-if="loading && !detail" role="status">회수 정보를 조회하고 있습니다.</p>
    <p v-if="error && !detail" class="error" role="alert">{{ error }}</p>

    <template v-if="detail">
      <header class="case-head">
        <div>
          <h1>{{ notice?.productName || `회수 건 ${detail.caseId}` }}
            <span class="badge case-status" :class="CASE_BADGE[detail.status]">{{ CASE_STATUS[detail.status] ?? detail.status }}</span></h1>
          <p class="muted">회수 건 {{ detail.caseId }}, <RouterLink :to="`/notices/${detail.noticeId}`">공고 {{ detail.noticeId }}</RouterLink><template v-if="notice?.businessName">, {{ notice.businessName }}</template><template v-if="notice?.gradeName">, {{ notice.gradeName }}</template>, 등록 {{ kstTime(detail.createdAt) }}<template v-if="detail.closedAt">, 종료 {{ kstTime(detail.closedAt) }}</template></p>
        </div>
        <div v-if="canEdit && nextStatuses.length" class="case-actions">
          <button v-for="status in nextStatuses" :key="status" type="button" :class="{ primary: status !== 'CANCELLED' }" :disabled="saving" @click="change(status)">{{ CASE_ACTION[status] }}</button>
        </div>
      </header>
      <ol class="steps" aria-label="진행 단계">
        <li v-for="(step, i) in steps" :key="step" :class="{ done: steps.indexOf(detail.status) >= i }" :aria-current="detail.status === step ? 'step' : undefined">{{ CASE_STATUS[step] }}</li>
      </ol>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <p v-else-if="message" class="saved" role="status">{{ message }}</p>

      <div class="cards stats">
        <div class="card"><span>대상 LOT</span><strong>{{ summary.lots }}<small> / {{ detail.lots.length }}개</small></strong><span class="muted">범위로 확정한 LOT</span></div>
        <div class="card"><span>사업장 재고</span><strong>{{ qty(summary.stock) }}</strong><span class="muted">{{ stockSites.length }}개 사업장에 남은 수량</span></div>
        <div class="card"><span>순납품량</span><strong>{{ qty(summary.shipped) }}</strong><span class="muted">납품처 {{ summary.customers }}곳, 출고 − 반품</span></div>
        <div class="card"><span>확인 회수량</span><strong>{{ qty(summary.returned) }}</strong><span class="muted">납품 {{ summary.targets }}건 중 {{ summary.confirmed }}건 확인, {{ summary.targets - summary.confirmed }}건 미확인</span></div>
      </div>

      <section class="panel">
        <div class="panel-head"><h2>대상 LOT</h2>
          <button v-if="canEdit && detail.lots.length && !closed" type="button" :disabled="saving" @click="change('lots')">LOT 범위 확정</button></div>
        <p v-if="!detail.lots.length" class="muted">추적 결과 없음. 회수 건은 등록된 상태입니다.</p>
        <div v-else class="table"><table><thead><tr><th>선택</th><th>LOT 번호</th><th>품목</th><th class="num">사업장 재고</th><th class="num">순납품량</th><th></th></tr></thead>
          <tbody><tr v-for="lot in lotRows" :key="lot.lotId">
            <td><input v-model="selectedLots" type="checkbox" :value="lot.lotId" :aria-label="`${lot.lotNo} 선택`" :disabled="!canEdit || saving || closed" /></td>
            <td><strong>{{ lot.lotNo }}</strong></td><td>{{ lot.itemCode }} <span class="muted">{{ itemNames[lot.itemCode] }}</span></td>
            <td class="num">{{ lot.selected ? qty(lot.stockQty) : '—' }}</td><td class="num">{{ lot.selected ? qty(lot.shippedQty) : '—' }}</td>
            <td><RouterLink :to="{ path: '/trace', query: { lotNo: lot.lotNo, itemCode: lot.itemCode } }">LOT 추적</RouterLink></td>
          </tr></tbody></table></div>
      </section>

      <section v-if="detail.status === 'IN_PROGRESS' || detail.blockRequests?.length" class="panel">
        <div class="panel-head"><h2>출고 차단 요청</h2>
          <button v-if="canEdit && detail.status === 'IN_PROGRESS'" type="button" class="primary" :disabled="saving || !selectedSites.length" @click="change('block')">차단 요청 및 실패 재전송</button></div>
        <template v-if="detail.status === 'IN_PROGRESS'">
          <p v-if="!stockSites.length" class="muted">차단할 사업장 재고가 없습니다.</p>
          <template v-else>
            <label v-if="canEdit" class="site-all"><input type="checkbox" :checked="selectedSites.length === stockSites.length" :disabled="saving" @change="selectedSites = $event.target.checked ? [...stockSites] : []" /> 재고가 있는 사업장 전체 선택</label>
            <div class="sites"><label v-for="site in stockSites" :key="site" class="site"><input v-model="selectedSites" type="checkbox" :value="site" :disabled="!canEdit || saving" />{{ site }}</label></div>
          </template>
        </template>
        <div v-if="detail.blockRequests?.length" class="table scroll"><table aria-label="차단 요청"><thead><tr><th>사업장</th><th>LOT 번호</th><th>상태</th><th>메시지</th></tr></thead>
          <tbody><tr v-for="request in detail.blockRequests" :key="request.requestId"><td>{{ request.siteCode }}</td><td>{{ lotNo[request.lotId] ?? request.lotId }}</td>
            <td><span class="badge" :class="BLOCK_BADGE[request.status]">{{ BLOCK_STATUS[request.status] ?? request.status }}</span></td><td>{{ request.message || '—' }}</td></tr></tbody></table></div>
      </section>

      <section class="panel">
        <div class="panel-head"><h2>납품처 및 회수 대상</h2>
          <button v-if="canEdit && !closed" type="button" :disabled="saving" @click="change('refresh')">최신 거래로 대상 갱신</button></div>
        <p class="muted">납품처의 현재 재고는 미확인입니다. 확인 회수량만 담당자가 입력합니다.</p>
        <p v-if="!detail.targets.length && !detail.stock.length" class="muted">회수 대상이 없습니다.</p>
        <template v-for="(lot, i) in lotRows" :key="lot.lotId">
          <details v-if="lot.customers.length || lot.sites.length" class="lot" :open="i === 0">
            <summary><strong>{{ lot.lotNo }}</strong><span v-if="!lot.selected" class="badge">범위 제외</span>
              <span class="lot-facts">사업장 {{ lot.sites.length }}곳, 납품처 {{ lot.customers.length }}곳, 회수 확인 {{ lot.confirmed }} / {{ lot.customers.length }}</span></summary>
            <p v-if="lot.sites.length" class="lot-sites"><span class="muted">사업장 재고</span><span v-for="site in lot.sites" :key="site.siteCode" class="chip">{{ site.siteCode }} <strong>{{ qty(site.qty) }}</strong></span></p>
            <div v-if="lot.customers.length" class="table scroll"><table><thead><tr><th>납품처</th><th class="num">순납품량</th><th>확인 회수량</th></tr></thead>
              <tbody><tr v-for="target in lot.customers" :key="target.targetId"><td>{{ target.targetCode }}</td><td class="num">{{ qty(target.shippedQty) }}</td>
                <td class="returned"><input v-model="returned[target.targetId]" class="returned-qty" :aria-label="`${target.targetCode} 확인 회수량`" type="number" placeholder="미확인" min="0" :max="target.shippedQty" step="0.001" :disabled="!canEdit || saving || !target.selected || detail.status !== 'IN_PROGRESS'" />
                  <button v-if="canEdit && target.selected && detail.status === 'IN_PROGRESS'" type="button" :disabled="saving || returned[target.targetId] === ''" @click="change(`target:${target.targetId}`)">저장</button>
                  <span v-if="target.confirmedReturnedQty != null" class="badge ok">확인됨</span></td></tr></tbody></table></div>
          </details>
        </template>
      </section>
    </template>
  </template>
</template>

<style scoped>
.back { margin: 0 0 .6rem; font-size: .88rem; }
.case-head, .panel-head { display: flex; align-items: flex-start; justify-content: space-between; flex-wrap: wrap; gap: .75rem 1.25rem; }
.case-head h1 { display: flex; align-items: center; flex-wrap: wrap; gap: .65rem; margin: 0 0 .3rem; }
.case-head p { margin: 0; font-size: .88rem; }
.case-status { font-size: .82rem !important; letter-spacing: 0; }
.case-actions { display: flex; gap: .5rem; }
button.primary { border-color: var(--navy); background: var(--navy); color: #fff; }
button.primary:hover:not(:disabled) { background: #294778; }
.steps { display: flex; gap: .5rem; margin: 1.1rem 0 1rem; padding: 0; list-style: none; }
.steps li { flex: 1; padding-top: .5rem; border-top: 4px solid var(--line); color: var(--muted); font-size: .82rem; }
.steps li.done { border-color: var(--green); color: var(--text); }
.steps li[aria-current] { font-weight: 700; }
.saved { margin: 0 0 1rem; padding: .55rem .8rem; border-radius: 7px; background: #e6f5ec; color: #176c48; }
.stats { margin-bottom: 1.1rem; }
.stats .card { gap: 4px; font-size: .84rem; }
.stats strong { color: var(--navy-deep); font-size: 1.6rem; font-variant-numeric: tabular-nums; }
.stats small { font-size: .9rem; font-weight: 500; color: var(--muted); }
.panel { margin-bottom: 1.1rem; padding: 1rem 1.25rem 1.2rem; border: 1px solid var(--line); border-radius: var(--radius); background: #fff; }
.panel-head { align-items: center; margin-bottom: .75rem; }
.panel h2 { margin: 0; }
.panel > .muted { margin: 0 0 .75rem; font-size: .86rem; }
.table table { white-space: nowrap; }
.scroll { max-height: 340px; }
.badge.info { background: #e8effd; color: #1d4fbf; }
.sites { display: flex; flex-wrap: wrap; gap: .5rem; margin-bottom: .9rem; }
.site, .site-all { display: inline-flex; align-items: center; gap: .4rem; font-size: .86rem; }
.site { padding: .35rem .65rem; border: 1px solid var(--line); border-radius: 7px; }
.site-all { margin-bottom: .6rem; }
.lot { border: 1px solid var(--line); border-radius: 7px; }
.lot + .lot { margin-top: .5rem; }
.lot summary { padding: .7rem .9rem; cursor: pointer; font-size: .9rem; }
.lot summary .badge { margin-left: .5rem; }
.lot-facts { float: right; color: var(--muted); font-size: .84rem; }
.lot-sites { display: flex; flex-wrap: wrap; align-items: center; gap: .45rem; margin: 0; padding: .1rem .9rem .8rem; font-size: .84rem; }
.chip { padding: .15rem .5rem; border-radius: 5px; background: #edf1f6; }
.lot .table { margin: 0 .9rem .9rem; }
.returned { width: 50%; }
.returned-qty { width: 8rem; margin-right: .5rem; }
.returned .badge { margin-left: .5rem; }
.list-total { margin: 0 0 .7rem; font-size: .88rem; }
.pages { display: flex; align-items: center; justify-content: flex-end; gap: .75rem; margin-top: 1rem; font-size: .85rem; }
</style>
