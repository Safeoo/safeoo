// 회수 건·LOT 추적 화면의 상태 표시 이름과 시각·수량 형식 (PROJECT_SPEC §9.1 SCR-06, SCR-08)

export const CASE_STATUS = { REGISTERED: '등록', IN_PROGRESS: '진행 중', COMPLETED: '완료', CANCELLED: '취소' }
export const CASE_BADGE = { IN_PROGRESS: 'info', COMPLETED: 'ok' }
/** 다음 상태로 바꾸는 버튼 이름 */
export const CASE_ACTION = { IN_PROGRESS: '회수 시작', COMPLETED: '회수 완료', CANCELLED: '회수 취소' }

export const BLOCK_STATUS = { REQUESTED: '요청됨', SENT: '전송됨', ACKED: '차단 완료', FAILED: '실패' }
export const BLOCK_BADGE = { REQUESTED: 'info', SENT: 'info', ACKED: 'ok', FAILED: 'danger' }

export const TRANSFER_STATUS = {
  IN_TRANSIT: '이동 중', RECEIVED: '입고 완료', MISMATCH: '수량 불일치', OVERDUE: '입고 지연', IN_BEFORE_OUT: '출고 전 입고',
}
export const TXN_TYPE = { DELIVERY: '납품', RETURN: '반품' }

const number = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 3 })
const kst = new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', dateStyle: 'medium', timeStyle: 'short' })

export const qty = (value) => (value == null ? '—' : number.format(value))

/** 회수 건 API는 시간대 없는 KST 시각을 준다. 브라우저 시간대로 읽지 않게 +09:00을 붙인다 */
export function kstTime(value) {
  if (!value) return '—'
  return kst.format(new Date(/(Z|[+-]\d\d:\d\d)$/.test(value) ? value : `${value}+09:00`))
}
