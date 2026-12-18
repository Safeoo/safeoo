<script setup>
import { onMounted, onUnmounted, ref } from 'vue'
import { api } from '../api/client.js'

const result = ref(null)
const loading = ref(true)
const error = ref('')
const labels = { FRESH: '정상', NO_DATA: '미수신', STALE: '수신 지연' }
const kst = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul', dateStyle: 'medium', timeStyle: 'medium',
})
let mounted = true

function formatTime(value) {
  return kst.format(new Date(value))
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const response = await api('/api/freshness')
    if (mounted) result.value = response
  } catch (cause) {
    if (mounted) error.value = cause.message || '최신성 정보를 조회하지 못했습니다.'
  } finally {
    if (mounted) loading.value = false
  }
}

onMounted(load)
onUnmounted(() => { mounted = false })
</script>

<template>
  <section class="freshness" aria-labelledby="freshness-title" :aria-busy="loading">
    <div class="freshness-header">
      <h2 id="freshness-title">사업장 데이터 최신성</h2>
      <button type="button" :disabled="loading" @click="load">새로고침</button>
    </div>
    <p v-if="loading" role="status">최신성 정보를 조회하고 있습니다.</p>
    <p v-else-if="error" role="alert" class="error">{{ error }}</p>
    <template v-else-if="result">
      <p class="muted">
        원천 기준 시각
        <time v-if="result.dataAsOf" :datetime="result.dataAsOf">{{ formatTime(result.dataAsOf) }} (KST)</time>
        <span v-else>수신 기록 없음</span>
      </p>
      <p v-if="!result.content.length" class="muted">등록된 사업장이 없습니다.</p>
      <div v-else class="freshness-table">
        <table aria-label="사업장별 수신 상태">
          <thead>
            <tr>
              <th scope="col">사업장</th><th scope="col">수신 상태</th><th scope="col">마지막 파일 (KST)</th>
              <th scope="col">마지막 거래 (KST)</th><th scope="col">마지막 순번</th><th scope="col">순번 누락</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="site in result.content" :key="site.siteCode">
              <th scope="row">{{ site.siteName }} ({{ site.siteCode }})</th>
              <td>
                <span :class="['feed-status', site.status]">{{ labels[site.status] ?? '상태 확인 필요' }}</span>
                <small v-if="site.status === 'STALE'">기대 주기 {{ site.expectedIntervalMin }}분의 2배 초과</small>
              </td>
              <td><time v-if="site.lastFileAt" :datetime="site.lastFileAt">{{ formatTime(site.lastFileAt) }}</time><span v-else>기록 없음</span></td>
              <td><time v-if="site.lastTxnAt" :datetime="site.lastTxnAt">{{ formatTime(site.lastTxnAt) }}</time><span v-else>기록 없음</span></td>
              <td>{{ site.lastSeq ?? '—' }}</td>
              <td>
                <strong v-if="site.missingSeq?.trim()" class="gap-warning">누락 {{ site.missingSeq }}</strong>
                <span v-else>{{ site.status === 'NO_DATA' ? '—' : '없음' }}</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </template>
  </section>
</template>

<style scoped>
.freshness { margin-top: 1.5rem; }
.freshness-header { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: .75rem; }
h2 { font-size: 1.15rem; margin: 0; }
.freshness-table { overflow-x: auto; background: white; border: 1px solid var(--line); border-radius: 8px; }
table { width: 100%; border-collapse: collapse; }
th, td { text-align: left; padding: .7rem .8rem; border-bottom: 1px solid var(--line); }
thead { background: #f0f3f7; }
time { white-space: nowrap; }
.feed-status { display: inline-block; border-radius: 4px; padding: .2rem .4rem; font-weight: 600; background: #eef1f4; }
.FRESH { background: #e6f5eb; color: #18633a; }
.NO_DATA, .STALE, .gap-warning { color: #962234; }
.NO_DATA, .STALE { background: #fff0f1; }
small { display: block; margin-top: .25rem; }
</style>
