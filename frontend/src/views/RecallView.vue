<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '../api/client.js'
import { session } from '../auth/session.js'

const route = useRoute(); const router = useRouter()
const detail = ref(null); const list = ref(null); const loading = ref(false); const saving = ref(false); const error = ref('')
const selectedLots = ref([]); const returned = reactive({})
const selectedSites = ref([])
const caseId = computed(() => route.params.id ? Number(route.params.id) : null)
const canEdit = computed(() => session.user?.role === 'QUALITY_MANAGER')
const page = computed(() => Math.max(0, Number(route.query.page) || 0))
const nextStatuses = computed(() => ({ REGISTERED: ['IN_PROGRESS', 'CANCELLED'], IN_PROGRESS: ['COMPLETED', 'CANCELLED'] })[detail.value?.status] || [])

async function load() {
  error.value = ''; loading.value = true
  try {
    if (caseId.value) {
      detail.value = await api(`/api/recalls/${caseId.value}`)
      selectedLots.value = detail.value.lots.filter(lot => lot.selected).map(lot => lot.lotId)
      selectedSites.value = []
      for (const target of detail.value.targets) returned[target.targetId] = target.confirmedReturnedQty ?? ''
    } else {
      list.value = await api(`/api/recalls?page=${page.value}&size=50`)
    }
  } catch (e) { error.value = e.message || '회수 건을 조회하지 못했습니다.' }
  finally { loading.value = false }
}

async function change(action) {
  if (!caseId.value || saving.value) return
  error.value = ''; saving.value = true
  try {
    if (action === 'lots') await api(`/api/recalls/${caseId.value}/lots`, { method: 'PUT', body: { lotIds: selectedLots.value } })
    else if (action === 'block') await api(`/api/recalls/${caseId.value}/block-requests`, { method: 'POST', body: { siteCodes: selectedSites.value } })
    else if (action === 'refresh') await api(`/api/recalls/${caseId.value}/targets/refresh`, { method: 'POST' })
    else if (action.startsWith('target:')) {
      const id = Number(action.slice(7))
      await api(`/api/recalls/${caseId.value}/targets/${id}`, { method: 'PATCH', body: { confirmedReturnedQty: Number(returned[id]) } })
    } else await api(`/api/recalls/${caseId.value}/status`, { method: 'PATCH', body: { status: action } })
    await load()
  } catch (e) {
    if (e.status === 409) await load()
    error.value = e.message || '변경하지 못했습니다.'
  } finally { saving.value = false }
}

watch(() => route.fullPath, load, { immediate: true })
</script>

<template>
  <h1>회수 건</h1>
  <p v-if="loading" role="status">회수 정보를 조회하고 있습니다.</p>
  <p v-if="error" class="error" role="alert">{{ error }}</p>

  <section v-if="!caseId && list && !loading">
    <p v-if="!list.content.length">등록된 회수 건이 없습니다.</p>
    <div v-else class="table"><table><thead><tr><th>회수 건</th><th>공고</th><th>상태</th><th>등록 시각</th></tr></thead>
      <tbody><tr v-for="row in list.content" :key="row.caseId"><td><RouterLink :to="`/recalls/${row.caseId}`">{{ row.caseId }}</RouterLink></td><td>{{ row.noticeId }}</td><td>{{ row.status }}</td><td>{{ row.createdAt }}</td></tr></tbody></table></div>
    <button :disabled="page === 0" @click="router.push({ path: '/recalls', query: { page: page - 1 } })">이전</button>
    <span>{{ page + 1 }} / {{ Math.max(1, Math.ceil(list.total / list.size)) }}</span>
    <button :disabled="(page + 1) * list.size >= list.total" @click="router.push({ path: '/recalls', query: { page: page + 1 } })">다음</button>
  </section>

  <section v-if="caseId && detail && !loading">
    <RouterLink to="/recalls">← 회수 건 목록</RouterLink>
    <p>회수 건 {{ detail.caseId }}, 공고 <RouterLink :to="`/notices/${detail.noticeId}`">{{ detail.noticeId }}</RouterLink>, {{ detail.status }}</p>
    <h2>대상 LOT</h2>
    <p v-if="!detail.lots.length">추적 결과 없음. 회수 건은 등록된 상태입니다.</p>
    <div v-else class="table"><table><thead><tr><th>선택</th><th>LOT</th><th>품목</th></tr></thead>
      <tbody><tr v-for="lot in detail.lots" :key="lot.lotId"><td><input type="checkbox" :value="lot.lotId" v-model="selectedLots" :disabled="!canEdit || saving || ['COMPLETED','CANCELLED'].includes(detail.status)" /></td><td>{{ lot.lotNo }}</td><td>{{ lot.itemCode }}</td></tr></tbody></table></div>
    <button v-if="canEdit && detail.lots.length && !['COMPLETED','CANCELLED'].includes(detail.status)" :disabled="saving" @click="change('lots')">LOT 범위 확정</button>

    <h2>사업장 재고</h2>
    <p v-if="!detail.stock.length">선택한 LOT의 사업장 재고가 없습니다.</p>
    <div v-else class="table"><table><thead><tr><th>LOT ID</th><th>사업장</th><th>재고 수량</th></tr></thead><tbody><tr v-for="row in detail.stock" :key="`${row.lotId}/${row.siteCode}`"><td>{{ row.lotId }}</td><td>{{ row.siteCode }}</td><td>{{ row.qty }}</td></tr></tbody></table></div>

    <h2>납품처 및 회수 대상</h2>
    <button v-if="canEdit && ['REGISTERED','IN_PROGRESS'].includes(detail.status)" :disabled="saving" @click="change('refresh')">최신 거래로 대상 갱신</button>
    <p>납품처의 현재 재고는 미확인입니다. 확인 회수량만 담당자가 입력합니다.</p>
    <p v-if="!detail.targets.length">회수 대상이 없습니다.</p>
    <div v-else class="table"><table><thead><tr><th>유형</th><th>대상</th><th>LOT ID</th><th>순납품량</th><th>확인 회수량</th></tr></thead>
      <tbody><tr v-for="target in detail.targets" :key="target.targetId"><td>{{ target.targetType }}</td><td>{{ target.targetCode }}</td><td>{{ target.lotId }}</td><td>{{ target.shippedQty ?? '—' }}</td>
        <td v-if="target.targetType === 'CUSTOMER'"><input v-model="returned[target.targetId]" class="returned-qty" aria-label="확인 회수량" type="number" min="0" :max="target.shippedQty" step="0.001" :disabled="!canEdit || saving || !target.selected || detail.status !== 'IN_PROGRESS'" />
          <button v-if="canEdit && target.selected && detail.status === 'IN_PROGRESS'" :disabled="saving || returned[target.targetId] === ''" @click="change(`target:${target.targetId}`)">저장</button></td><td v-else>—</td></tr></tbody></table></div>

    <h2>진행 상태</h2>
    <button v-for="status in canEdit ? nextStatuses : []" :key="status" :disabled="saving" @click="change(status)">{{ status }}</button>
    <section v-if="detail.status === 'IN_PROGRESS'">
      <h2>출고 차단 요청</h2>
      <label v-for="site in [...new Set(detail.stock.map(row => row.siteCode))]" :key="site">
        <input v-model="selectedSites" type="checkbox" :value="site" :disabled="!canEdit || saving" />{{ site }}
      </label>
      <button v-if="canEdit" :disabled="saving || !selectedSites.length" @click="change('block')">차단 요청 및 실패 재전송</button>
    </section>
    <p v-for="request in detail.blockRequests || []" :key="request.requestId">
      {{ request.siteCode }}, LOT {{ request.lotId }}, {{ request.status }} <span v-if="request.message">({{ request.message }})</span>
    </p>
  </section>
</template>

<style scoped>.table{overflow:auto;background:#fff;border:1px solid var(--line);margin:.75rem 0}table{width:100%;border-collapse:collapse;white-space:nowrap}th,td{padding:.6rem .8rem;text-align:left}th{background:#f0f3f7}tbody tr+tr{border-top:1px solid var(--line)}button{margin:.25rem}.returned-qty{width:8rem;vertical-align:middle}.error{color:#b42318}</style>
