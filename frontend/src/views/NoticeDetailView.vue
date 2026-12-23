<script setup>
// SCR-07 회수 공고 상세 (F05-02, F06-02·04·05). 원문 → AI 요약 → 후보 검토 → 수동 검색 → 회수 건 등록.
// 검토·수동 추가·회수 건 등록은 품질관리 담당자만 한다. 관리자는 읽기 전용이다(§9.1). 서버도 역할을 다시 검사한다.
// 409(이미 검토됨·이미 후보)를 받으면 후보 목록을 다시 읽어 최신 상태를 보여 준다(§10.1 409 표).
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api } from '../api/client.js'
import { session } from '../auth/session.js'
import { AI_STATUS, CANDIDATE_STATUS, ITEM_TYPE, MATCH_METHOD, MATCH_STATUS, WARN, date, time } from '../notice/labels.js'

const route = useRoute()
const router = useRouter()
const notice = ref(null)
const candidates = ref(null)
const loading = ref(false)
const error = ref('')
const message = ref('')
const busy = ref(false)
const comments = reactive({})
const search = reactive({ q: '', type: '', results: null, error: '', loading: false })

const noticeId = computed(() => route.params.id)
const canEdit = computed(() => session.user?.role === 'QUALITY_MANAGER')
const accepted = computed(() => (candidates.value?.candidates ?? []).filter((c) => c.status === 'ACCEPTED'))
const candidateCodes = computed(() => new Set((candidates.value?.candidates ?? []).map((c) => c.item.itemCode)))
const aiSummaryFailed = computed(() => WARN.has(notice.value?.aiStatus))
const matchFailed = computed(() => ['AI_FAILED', 'MANUAL_REQUIRED'].includes(notice.value?.matchStatus))

const SEVERITY_BADGE = { 높음: 'danger', 중간: 'warn', 낮음: 'ok' }
const percent = (value) => (value == null ? '규칙 또는 수동' : `${Math.round(Number(value) * 100)}%`)

async function loadCandidates() {
  candidates.value = await api(`/api/notices/${noticeId.value}/candidates`)
}

watch(noticeId, async (id, _, onCleanup) => {
  if (!id) return
  let active = true
  onCleanup(() => { active = false })
  notice.value = null
  candidates.value = null
  error.value = ''
  message.value = ''
  loading.value = true
  try {
    const [detail, list] = await Promise.all([api(`/api/notices/${id}`), api(`/api/notices/${id}/candidates`)])
    if (active) {
      notice.value = detail
      candidates.value = list
    }
  } catch (e) {
    if (active) error.value = e.status === 404 ? '공고를 찾을 수 없습니다. 목록에서 다시 선택하세요.' : (e.message || '공고를 불러오지 못했습니다.')
  } finally {
    if (active) loading.value = false
  }
}, { immediate: true })

/** 서버 변경 요청 하나를 보낸다. 409면 최신 후보를 다시 읽고 안내만 한다 */
async function change(request, done) {
  busy.value = true
  message.value = ''
  try {
    const response = await request()
    await done?.(response)
  } catch (e) {
    message.value = e.details?.[0]?.message ?? e.message
    if (e.status === 409) await loadCandidates().catch(() => {})
  } finally {
    busy.value = false
  }
}

function review(candidate, decision) {
  return change(
    () => api(`/api/candidates/${candidate.candidateId}/review`, {
      method: 'POST',
      body: { decision, comment: comments[candidate.candidateId] || null },
    }),
    async () => {
      delete comments[candidate.candidateId]
      await loadCandidates()
    },
  )
}

async function searchItems() {
  search.error = ''
  search.results = null
  if (!search.q.trim()) {
    search.error = '검색어를 입력하세요.'
    return
  }
  search.loading = true
  try {
    const params = new URLSearchParams({ q: search.q.trim() })
    if (search.type) params.set('type', search.type)
    search.results = (await api(`/api/items/search?${params}`)).content
  } catch (e) {
    search.error = e.details?.[0]?.message ?? e.message
  } finally {
    search.loading = false
  }
}

function addCandidate(item) {
  return change(
    () => api(`/api/notices/${noticeId.value}/candidates`, { method: 'POST', body: { itemCode: item.itemCode } }),
    () => loadCandidates(),
  )
}

/** 채택한 후보로 회수 건을 등록한다(F05-04, 예원). 성공하면 생성된 회수 건 상세로 간다(§9.2) */
function registerRecall() {
  return change(
    () => api('/api/recalls', {
      method: 'POST',
      body: { noticeId: Number(noticeId.value), candidateIds: accepted.value.map((c) => c.candidateId) },
    }),
    (response) => router.push(`/recalls/${response.caseId}`),
  )
}

function backToList() {
  const back = window.history.state?.back
  if (typeof back === 'string' && back.startsWith('/notices') && !back.startsWith('/notices/')) router.back()
  else router.push('/notices')
}
</script>

<template>
  <p><button type="button" class="link" @click="backToList">← 공고 목록</button></p>

  <p v-if="loading" role="status">공고를 불러오고 있습니다.</p>
  <p v-else-if="error" class="error" role="alert">{{ error }}</p>

  <template v-else-if="notice">
    <h1>{{ notice.productName || '(제품명 없음)' }}</h1>
    <p class="muted head">
      {{ notice.businessName || '업체 정보 없음' }}, 회수 등급 {{ notice.gradeName || '—' }},
      매칭 <span class="badge" :class="{ warn: WARN.has(notice.matchStatus) }">{{ MATCH_STATUS[notice.matchStatus] ?? '—' }}</span>,
      최초 수집 {{ time(notice.firstSeenAt) }}
      <template v-if="notice.lastChangedAt && notice.lastChangedAt !== notice.firstSeenAt">, 최종 변경 {{ time(notice.lastChangedAt) }}</template>
    </p>

    <section class="panel ai" aria-labelledby="ai-summary">
      <h2 id="ai-summary"><span class="ai-mark" aria-hidden="true">AI</span> 요약</h2>
      <template v-if="notice.aiSummary">
        <p class="summary">{{ notice.aiSummary.summary }}</p>
        <dl class="ai-facts">
          <div><dt>위해 유형{{ ' ' }}</dt><dd>{{ notice.aiSummary.hazardType }}</dd></div>
          <div><dt>심각도{{ ' ' }}</dt><dd><span class="badge severity" :class="SEVERITY_BADGE[notice.aiSummary.severityHint]">{{ notice.aiSummary.severityHint }}</span></dd></div>
          <div><dt>식별 정보{{ ' ' }}</dt><dd>{{ notice.aiSummary.keyIdentifiers.productName || '—' }} / {{ notice.aiSummary.keyIdentifiers.manufacturer || '—' }}</dd></div>
        </dl>
      </template>
      <p v-else-if="aiSummaryFailed" class="warning" role="status">
        요약 실패 — 원문을 참조하세요. ({{ AI_STATUS[notice.aiStatus] }}, {{ notice.aiRetry }}회 실패<template v-if="notice.lastAiError">: {{ notice.lastAiError }}</template>)
      </p>
      <p v-else class="muted">아직 요약하지 않았습니다. AI가 꺼져 있으면 원문으로 판단합니다.</p>
    </section>

    <section class="panel" aria-labelledby="original">
      <h2 id="original">공고 원문</h2>
      <dl class="fields">
        <dt>회수 사유</dt><dd>{{ notice.reason || '—' }}</dd>
        <dt>제조업체</dt><dd>{{ notice.businessName || '—' }}</dd>
        <dt>바코드</dt><dd>{{ notice.barcode || '—' }}</dd>
        <dt>품목제조보고번호</dt><dd>{{ notice.reportNo || '—' }}</dd>
        <dt>제조일자</dt><dd>{{ notice.mfgDateText || '—' }}</dd>
        <dt>소비기한</dt><dd>{{ notice.expiryText || '—' }}</dd>
        <dt>품목 유형</dt><dd>{{ notice.productType || '—' }}</dd>
        <dt>등록일</dt><dd>{{ date(notice.createdAt) }}</dd>
        <dt>공고 번호</dt><dd>{{ notice.rtrvldsuseSeq }}</dd>
      </dl>
    </section>

    <section class="panel" aria-labelledby="candidates">
      <h2 id="candidates">자사 품목 후보</h2>
      <p v-if="matchFailed" class="warning" role="status">
        AI 후보 매칭에 실패했습니다<template v-if="notice.matchStatus === 'MANUAL_REQUIRED'">(3회, 더는 자동으로 다시 시도하지 않음)</template>.
        수동 검색으로 후보를 추가하세요.
      </p>
      <p v-else-if="notice.matchStatus === 'NO_MATCH' && notice.aiNoMatchReason" class="muted">AI 판단: {{ notice.aiNoMatchReason }}</p>
      <p class="muted note">자사 품목, LOT 및 거래 이력은 가상 데이터(시연용)입니다. 실제 업체의 거래 사실이 아닙니다.</p>
      <p v-if="message" class="error" role="alert">{{ message }}</p>

      <p v-if="!candidates?.candidates.length" class="muted">후보가 없습니다.<template v-if="canEdit"> 아래 수동 검색으로 추가할 수 있습니다.</template></p>
      <div v-else class="table">
        <table aria-label="후보">
          <thead><tr><th>품목</th><th>찾은 방법</th><th>신뢰도</th><th>근거</th><th>상태</th><th v-if="canEdit">검토</th></tr></thead>
          <tbody>
            <tr v-for="c in candidates.candidates" :key="c.candidateId" :data-candidate="c.candidateId">
              <td>
                <strong>{{ c.item.itemCode }}</strong> {{ c.item.name }}
                <span class="muted">({{ ITEM_TYPE[c.item.type] ?? c.item.type }})</span>
                <span v-if="c.item.virtual" class="badge">가상 데이터(시연용)</span>
                <br /><RouterLink :to="{ path: '/trace', query: { itemCode: c.item.itemCode, from: route.fullPath } }">LOT 추적</RouterLink>
              </td>
              <td>{{ MATCH_METHOD[c.method] ?? c.method }}</td>
              <td>{{ percent(c.confidence) }}</td>
              <td class="evidence">{{ c.evidence || '—' }}</td>
              <td>
                <span class="badge" :class="{ warn: WARN.has(c.status), ok: c.status === 'ACCEPTED' }">{{ CANDIDATE_STATUS[c.status] }}</span>
                <span v-if="c.reviewedBeforeChange" class="badge warn" title="공고 내용이 바뀌기 전에 검토했습니다">공고 변경 전 검토</span>
                <div v-if="c.reviewedAt" class="muted small">{{ c.reviewedBy }}, {{ time(c.reviewedAt) }}<template v-if="c.reviewComment">, {{ c.reviewComment }}</template></div>
              </td>
              <td v-if="canEdit">
                <template v-if="c.status === 'PENDING'">
                  <input v-model="comments[c.candidateId]" maxlength="500" placeholder="코멘트(선택)" :aria-label="`${c.item.itemCode} 코멘트`" />
                  <span class="actions">
                    <button type="button" class="primary" :disabled="busy" @click="review(c, 'ACCEPT')">채택</button>
                    <button type="button" :disabled="busy" @click="review(c, 'REJECT')">기각</button>
                  </span>
                </template>
                <span v-else class="muted">검토 완료</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <div v-if="canEdit" class="register">
        <button type="button" class="primary" :disabled="busy || !accepted.length" @click="registerRecall">회수 건 등록</button>
        <span class="muted">{{ accepted.length ? `채택한 후보 ${accepted.length}개로 등록합니다.` : '채택한 후보가 있어야 등록할 수 있습니다.' }}</span>
      </div>
    </section>

    <section v-if="canEdit" class="panel" aria-labelledby="manual">
      <h2 id="manual">품목 수동 검색</h2>
      <form class="search" @submit.prevent="searchItems">
        <input v-model="search.q" placeholder="품목명 일부" aria-label="품목명" />
        <select v-model="search.type" aria-label="품목 유형">
          <option value="">전체</option>
          <option v-for="(label, value) in ITEM_TYPE" :key="value" :value="value">{{ label }}</option>
        </select>
        <button type="submit" :disabled="search.loading">검색</button>
      </form>
      <p v-if="search.error" class="error" role="alert">{{ search.error }}</p>
      <p v-else-if="search.results && !search.results.length" class="muted">검색 결과가 없습니다.</p>
      <ul v-else-if="search.results" class="results">
        <li v-for="item in search.results" :key="item.itemCode" :data-item="item.itemCode">
          <span><strong>{{ item.itemCode }}</strong> {{ item.name }} <span class="muted">({{ ITEM_TYPE[item.itemType] ?? item.itemType }}<template v-if="item.supplierName">, {{ item.supplierName }}</template>)</span></span>
          <button type="button" :disabled="busy || candidateCodes.has(item.itemCode)" @click="addCandidate(item)">
            {{ candidateCodes.has(item.itemCode) ? '후보에 있음' : '후보 추가' }}
          </button>
        </li>
      </ul>
    </section>
  </template>
</template>

<style scoped>
.head { margin-top: -0.5rem; }
.panel { margin-bottom: 1.25rem; padding: 1rem 1.25rem; background: white; border: 1px solid var(--line); border-radius: 8px; }
.panel h2 { font-size: 1.05rem; margin: 0 0 0.75rem; }
.ai { border-color: #b9dccb; border-left: 4px solid var(--green); background: linear-gradient(90deg, #f1f9f5, #fff 60%); }
.ai-mark { padding: .12rem .42rem; border-radius: 5px; background: var(--green); color: #fff; font-size: .82rem; }
.summary { font-size: 1.15rem; font-weight: 600; margin: 0 0 0.9rem; color: var(--navy-deep); }
.ai-facts { display: flex; flex-wrap: wrap; gap: .6rem 2.2rem; margin: 0; }
.ai-facts dt { margin-bottom: .2rem; color: var(--muted); font-size: .8rem; }
.ai-facts dd { margin: 0; font-weight: 600; }
.badge.severity { font-size: .85rem; }
.fields { display: grid; grid-template-columns: max-content 1fr; gap: 0.4rem 1rem; margin: 0; }
.fields dt { color: #656d76; }
.fields dd { margin: 0; white-space: pre-wrap; }
.warning { padding: 0.5rem 0.7rem; border-radius: 6px; color: #794700; background: #fff4df; }
.note { font-size: 0.85rem; }
.table { overflow-x: auto; }
table { width: 100%; border-collapse: collapse; }
th, td { text-align: left; padding: 0.55rem 0.7rem; vertical-align: top; }
th { background: #f0f3f7; white-space: nowrap; }
tbody tr + tr { border-top: 1px solid var(--line); }
.evidence { max-width: 22rem; }
.small { font-size: 0.8rem; margin-top: 0.25rem; }
.badge { display: inline-block; font-size: 0.8rem; padding: 0.1rem 0.45rem; margin-right: 0.25rem; border-radius: 4px; background: #eef1f4; white-space: nowrap; }
.badge.warn { color: #962234; background: #fff0f1; }
.badge.ok { color: #116329; background: #dafbe1; }
.actions { display: flex; gap: 0.4rem; margin-top: 0.4rem; }
button.primary { background: var(--accent); color: #fff; border-color: var(--accent); }
button.link { border: none; background: none; padding: 0; color: var(--accent); }
.register { display: flex; align-items: center; gap: 0.75rem; margin-top: 1rem; }
.search { display: flex; gap: 0.5rem; max-width: 36rem; }
.search input { flex: 1; }
.search button { flex: none; }
.search select { flex: none; width: auto; font: inherit; padding: 0.45rem 0.6rem; border: 1px solid var(--line); border-radius: 6px; background: white; }
.results { list-style: none; padding: 0; margin: 0.75rem 0 0; }
.results li { display: flex; justify-content: space-between; align-items: center; gap: 1rem; padding: 0.45rem 0; border-top: 1px solid var(--line); }
</style>
