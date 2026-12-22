// 회수 공고·후보 상태의 화면 표시 이름 (PROJECT_SPEC §7.4). 공고 화면(SCR-07)과 보고서 화면(SCR-09)이 같이 쓴다.

export const MATCH_STATUS = {
  UNPROCESSED: '미처리',
  RULE_MATCHED: '규칙 일치',
  AI_CANDIDATES: 'AI 후보',
  NO_MATCH: '일치 없음',
  AI_FAILED: 'AI 실패',
  MANUAL_REQUIRED: '수동 확인 필요',
}

export const AI_STATUS = {
  SUCCESS: '요약 완료',
  AI_FAILED: '요약 실패',
  MANUAL_REQUIRED: '요약 실패(수동 확인)',
}

export const CANDIDATE_STATUS = {
  PENDING: '검토 대기',
  ACCEPTED: '채택',
  REJECTED: '기각',
}

export const MATCH_METHOD = {
  RULE_BARCODE: '바코드 일치',
  RULE_REPORT_NO: '품목제조보고번호 일치',
  AI: 'AI 추천',
  MANUAL: '수동 추가',
}

export const ITEM_TYPE = { PRODUCT: '완제품', MATERIAL: '원재료' }

/** 주의가 필요한 상태(빨간 배지) */
export const WARN = new Set(['AI_FAILED', 'MANUAL_REQUIRED', 'REJECTED'])

const kst = new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', dateStyle: 'short', timeStyle: 'short' })
const kstDate = new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', dateStyle: 'short' })

export const time = (value) => (value ? kst.format(new Date(value)) : '—')
export const date = (value) => (value ? kstDate.format(new Date(value)) : '—')
