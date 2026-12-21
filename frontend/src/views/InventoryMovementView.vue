<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '../api/client.js'

const route = useRoute()
const router = useRouter()
const path = '/inventory/movements'
const fields = ['siteCode', 'lotNo', 'from', 'to']
const filter = reactive({ siteCode: '', lotNo: '', from: '', to: '' })
const result = ref(null)
const loading = ref(true)
const error = ref('')
const inputError = ref('')
const retry = ref(0)
const pages = computed(() => Math.max(1, Math.ceil(result.value.total / result.value.size)))
const dateTime = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul', dateStyle: 'medium', timeStyle: 'medium',
})
const number = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 3 })
const delta = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 3, signDisplay: 'exceptZero' })

function textParam(value) {
  return typeof value === 'string' ? value.trim() : ''
}

watch(fields.map(field => () => route.query[field]), () => {
  for (const field of fields) filter[field] = textParam(route.query[field])
  inputError.value = ''
}, { immediate: true })

async function search() {
  inputError.value = ''
  if (filter.from && filter.to && filter.from > filter.to) {
    inputError.value = '종료일은 시작일과 같거나 이후여야 합니다.'
    return
  }
  const query = Object.fromEntries(fields.map(field => [field, filter[field].trim() || undefined]))
  const failure = await router.push({ path, query })
  if (failure) retry.value++
}

function goToPage(page) {
  router.push({ path, query: { ...route.query, page: page ? String(page) : undefined } })
}

watch([() => route.fullPath, retry], async (_, __, onCleanup) => {
  if (route.path !== path) return
  let active = true
  onCleanup(() => { active = false })
  const rawPage = Number(textParam(route.query.page))
  const page = Number.isInteger(rawPage) && rawPage >= 0 && rawPage <= 2147483647 ? rawPage : 0
  const params = new URLSearchParams({ page: String(page), size: '50' })
  for (const field of fields) {
    const value = textParam(route.query[field])
    if (value) params.set(field, value)
  }

  loading.value = true
  error.value = ''
  result.value = null
  try {
    const response = await api(`/api/inventory/movements?${params}`)
    if (active) result.value = response
  } catch (cause) {
    if (active) error.value = cause.details?.[0]?.message || cause.message || '재고 변동 이력을 조회하지 못했습니다.'
  } finally {
    if (active) loading.value = false
  }
}, { immediate: true })
</script>

<template>
  <h1>재고 변동 이력</h1>
  <form class="movement-filters" @submit.prevent="search">
    <label>사업장 코드 <input v-model="filter.siteCode" /></label>
    <label>LOT 번호 <input v-model="filter.lotNo" /></label>
    <label>시작일 <input v-model="filter.from" type="date" min="0001-01-01" max="9999-12-31" /></label>
    <label>종료일 <input v-model="filter.to" type="date" min="0001-01-01" max="9999-12-31" /></label>
    <button type="submit">조회</button>
  </form>
  <p class="muted">조회 기간은 시작일과 종료일을 모두 포함합니다 (KST).</p>
  <p v-if="inputError" role="alert" class="error">{{ inputError }}</p>

  <section aria-label="재고 변동 조회 결과" :aria-busy="loading">
    <p v-if="loading" role="status">재고 변동 이력을 조회하고 있습니다.</p>
    <div v-else-if="error">
      <p role="alert" class="error">{{ error }}</p>
      <button type="button" @click="retry++">다시 조회</button>
    </div>
    <template v-else-if="result">
      <div class="movement-meta" aria-live="polite">
        <strong>전체 {{ number.format(result.total) }}건</strong>
        <span class="muted">
          원천 기준 시각
          <time v-if="result.dataAsOf" :datetime="result.dataAsOf">{{ dateTime.format(new Date(result.dataAsOf)) }} (KST)</time>
          <span v-else>없음</span>
        </span>
      </div>
      <div v-if="result.content.length" class="movement-table">
        <table aria-label="재고 변동 이력">
          <thead><tr>
            <th scope="col" aria-sort="descending">거래 시각 (KST)</th><th scope="col">거래 ID</th>
            <th scope="col">사업장</th><th scope="col">품목 코드</th><th scope="col">LOT 번호</th>
            <th scope="col">거래 유형</th><th scope="col">변동 수량</th>
          </tr></thead>
          <tbody>
            <tr v-for="row in result.content" :key="row.txnId">
              <td><time :datetime="row.occurredAt">{{ dateTime.format(new Date(row.occurredAt)) }}</time></td>
              <td>{{ row.sourceTxnId }}</td><td>{{ row.siteCode }}</td><td>{{ row.itemCode }}</td>
              <td>{{ row.lotNo }}</td><td>{{ row.txnType }}</td><td>{{ delta.format(row.qtyDelta) }} {{ row.unit }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="muted">{{ result.total ? '이 페이지에는 거래가 없습니다.' : '조건에 맞는 거래가 없습니다.' }}</p>
      <nav v-if="result.page || pages > 1" class="movement-pages" aria-label="변동 이력 페이지">
        <button type="button" :disabled="result.page === 0" @click="goToPage(Math.min(result.page - 1, pages - 1))">이전</button>
        <span>{{ result.page + 1 }} / {{ pages }} 페이지</span>
        <button type="button" :disabled="result.page + 1 >= pages" @click="goToPage(result.page + 1)">다음</button>
      </nav>
    </template>
  </section>
</template>

<style scoped>
.movement-filters, .movement-meta, .movement-pages { display: flex; flex-wrap: wrap; gap: .75rem 1rem; align-items: center; }
.movement-filters { align-items: end; }
.movement-filters label { display: grid; gap: .35rem; font-size: .9rem; }
.movement-meta { justify-content: space-between; margin-bottom: .75rem; }
.movement-table { overflow-x: auto; background: white; border: 1px solid var(--line); border-radius: 6px; }
table { width: 100%; border-collapse: collapse; white-space: nowrap; }
th, td { padding: .65rem .85rem; text-align: left; }
th { background: #f0f3f7; }
tbody tr + tr { border-top: 1px solid var(--line); }
.movement-pages { margin-top: .75rem; justify-content: end; }
</style>
