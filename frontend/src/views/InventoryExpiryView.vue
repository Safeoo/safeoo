<script setup>
import { reactive, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import CardUpdateNotice from '../components/CardUpdateNotice.vue'
import { api } from '../api/client.js'

const route = useRoute()
const router = useRouter()
const path = '/inventory/expiring'
const defaultDays = 30
const maxInt = 2147483647
const filter = reactive({ siteCode: '', baseDate: '', days: defaultDays })
const sections = reactive([
  { status: 'EXPIRING', title: '임박', pageKey: 'page', retry: 0, result: null, error: '', loading: true },
  { status: 'EXPIRED', title: '만료', pageKey: 'expiredPage', retry: 0, result: null, error: '', loading: true },
])
const dateTime = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul', dateStyle: 'medium', timeStyle: 'medium',
})
const number = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 6 })

function textParam(value) {
  return typeof value === 'string' ? value.trim() : ''
}

function intParam(value, fallback) {
  const text = textParam(value)
  return /^\d+$/.test(text) && Number(text) <= maxInt ? Number(text) : fallback
}

function readFilters(query) {
  return {
    siteCode: textParam(query.siteCode),
    baseDate: textParam(query.baseDate),
    days: intParam(query.days, defaultDays),
  }
}

watch([() => route.query.siteCode, () => route.query.baseDate, () => route.query.days], () => {
  Object.assign(filter, readFilters(route.query))
}, { immediate: true })

function search() {
  return router.push({
    path,
    query: {
      siteCode: filter.siteCode.trim() || undefined,
      baseDate: filter.baseDate || undefined,
      days: String(filter.days === '' ? defaultDays : filter.days),
    },
  }).then(failure => {
    if (failure) sections.forEach(section => { section.retry++ })
  })
}

function changePage(section, page) {
  router.push({ path, query: { ...route.query, [section.pageKey]: page ? String(page) : undefined } })
}

function pages(result) {
  return Math.max(1, Math.ceil(result.total / result.size))
}

function requestUrl(section) {
  if (route.path !== path) return null
  const { siteCode, baseDate, days } = readFilters(route.query)
  const params = new URLSearchParams({
    status: section.status,
    page: String(intParam(route.query[section.pageKey], 0)),
    size: '50',
  })
  if (section.status === 'EXPIRING') params.set('days', String(days))
  if (siteCode) params.set('siteCode', siteCode)
  if (baseDate) params.set('baseDate', baseDate)
  return `/api/inventory/expiring?${params}`
}

for (const section of sections) {
  watch([() => requestUrl(section), () => section.retry], async ([url], _, onCleanup) => {
    if (!url) return
    let active = true
    onCleanup(() => { active = false })
    section.loading = true
    section.error = ''
    section.result = null
    try {
      const response = await api(url)
      if (active) section.result = response
    } catch (error) {
      if (active) section.error = error.message || '재고를 조회하지 못했습니다.'
    } finally {
      if (active) section.loading = false
    }
  }, { immediate: true })
}
</script>

<template>
  <h1>소비기한 임박 및 만료 재고</h1>
  <form class="expiry-filters" @submit.prevent="search">
    <label>사업장 코드 <input v-model="filter.siteCode" /></label>
    <label>기준일 <input v-model="filter.baseDate" type="date" min="0001-01-01" max="9999-12-31" /></label>
    <label>임박 기간 (일) <input v-model.number="filter.days" type="number" min="0" :max="maxInt" step="1" /></label>
    <button type="submit">조회</button>
  </form>
  <p class="muted expiry-note">기준일을 비우면 오늘(KST)을 적용합니다. 임박 기간은 만료 목록에 적용하지 않습니다.</p>

  <section v-for="section in sections" :key="section.status" class="expiry-section"
    :aria-label="section.title + ' 재고'" :aria-busy="section.loading">
    <h2 :class="section.status === 'EXPIRED' ? 'expired' : 'expiring'">{{ section.title }}</h2>
    <p v-if="section.loading" role="status">조회 중입니다.</p>
    <template v-else-if="section.error">
      <p class="error" role="alert">{{ section.error }}</p>
      <button type="button" @click="section.retry++">다시 조회</button>
    </template>
    <template v-else-if="section.result">
      <div class="expiry-meta" aria-live="polite">
        <strong>{{ section.title }} {{ number.format(section.result.total) }}건</strong>
        <CardUpdateNotice v-if="section.status === 'EXPIRING'" :result="section.result" />
        <span class="muted">원천 기준 시각
          <time v-if="section.result.dataAsOf" :datetime="section.result.dataAsOf">
            {{ dateTime.format(new Date(section.result.dataAsOf)) }} (KST)
          </time>
          <span v-else>없음</span>
        </span>
      </div>
      <div v-if="section.result.content.length" class="expiry-table">
        <table :aria-label="section.title + ' LOT 목록'">
          <thead><tr><th scope="col">사업장</th><th scope="col">품목 코드</th><th scope="col">품목명</th><th scope="col">LOT 번호</th><th scope="col">소비기한</th><th scope="col">잔량</th></tr></thead>
          <tbody>
            <tr v-for="row in section.result.content" :key="`${row.siteCode}:${row.lotId}`">
              <td>{{ row.siteCode }}</td><td>{{ row.itemCode }}</td><td>{{ row.itemName }}</td>
              <td>{{ row.lotNo }}</td><td>{{ row.expiryDate }}</td><td>{{ number.format(row.qty) }} {{ row.unit }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="muted">{{ section.result.total ? '이 페이지에는 결과가 없습니다.' : '조건에 맞는 재고가 없습니다.' }}</p>
      <nav v-if="section.result.page || pages(section.result) > 1" class="expiry-pages" :aria-label="section.title + ' 페이지'">
        <button type="button" :disabled="section.result.page === 0"
          @click="changePage(section, Math.min(section.result.page - 1, pages(section.result) - 1))">이전</button>
        <span>{{ section.result.page + 1 }} / {{ pages(section.result) }} 페이지</span>
        <button type="button" :disabled="section.result.page + 1 >= pages(section.result)"
          @click="changePage(section, section.result.page + 1)">다음</button>
      </nav>
    </template>
  </section>
</template>

<style scoped>
.expiry-filters, .expiry-meta, .expiry-pages { display: flex; flex-wrap: wrap; gap: .75rem 1rem; align-items: center; }
.expiry-filters { align-items: end; }
.expiry-filters label { display: grid; gap: .35rem; font-size: .9rem; }
.expiry-note { font-size: .9rem; }
.expiry-section { margin-top: 1.25rem; background: white; border: 1px solid var(--line); border-radius: 8px; padding: 1rem; }
.expiry-section h2 { font-size: 1.15rem; margin: 0 0 .75rem; }
.expiring { color: #895400; }
.expired { color: #a40e26; }
.expiry-meta { justify-content: space-between; margin-bottom: .75rem; }
.expiry-table { overflow-x: auto; border: 1px solid var(--line); border-radius: 6px; }
table { width: 100%; border-collapse: collapse; white-space: nowrap; }
th, td { padding: .65rem .85rem; text-align: left; }
th { background: #f0f3f7; }
tbody tr + tr { border-top: 1px solid var(--line); }
.expiry-pages { margin-top: .75rem; justify-content: end; }
</style>
