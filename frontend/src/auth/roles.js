// 역할별 메뉴(PROJECT_SPEC §9.2)와 화면 권한(§3.2, §9.4).
// 버튼·메뉴를 숨기는 것은 편의일 뿐이다. 실제 권한은 서버(ApiAccessRules)가 검사한다.

export const ROLES = {
  INVENTORY_MANAGER: '재고관리 담당자',
  QUALITY_MANAGER: '품질관리 담당자',
  ADMIN: '시스템 관리자',
}

const ALL = Object.keys(ROLES)
const INV = 'INVENTORY_MANAGER'
const QA = 'QUALITY_MANAGER'
const ADM = 'ADMIN'

/** 메뉴 순서는 §9.2 표의 순서다. label이 객체면 역할마다 이름이 다르다. */
export const MENU = [
  { path: '/dashboard', label: '대시보드', screen: 'SCR-02', roles: ALL },
  { path: '/inventory', label: '재고 조회', screen: 'SCR-03', roles: ALL },
  { path: '/inventory/expiring', label: '소비기한 임박', screen: 'SCR-04', roles: [INV, ADM] },
  {
    path: '/inventory/movements',
    label: { [INV]: '재고 변동 및 이동 불일치', [ADM]: '이동 불일치' },
    screen: 'SCR-05',
    roles: [INV, ADM],
  },
  { path: '/trace', label: 'LOT 및 납품 추적', screen: 'SCR-06', roles: ALL },
  { path: '/notices', label: '회수 공고', screen: 'SCR-07', roles: [QA, ADM] },
  { path: '/recalls', label: '회수 건', screen: 'SCR-08', roles: [QA, ADM] },
  { path: '/reports', label: '보고서', screen: 'SCR-09', roles: [QA, ADM] },
  { path: '/ops', label: '운영', screen: 'SCR-10', roles: [ADM] },
]

export function labelFor(item, role) {
  return typeof item.label === 'string' ? item.label : item.label[role]
}

export function menuFor(role) {
  return MENU.filter((m) => m.roles.includes(role)).map((m) => ({ ...m, label: labelFor(m, role) }))
}

/**
 * 화면 이동 가능 여부. 라우터 가드가 쓴다.
 * @returns 'ok' | 'login' | 'home' | 'forbidden'
 */
export function checkAccess(meta, user) {
  if (meta.public) return user && meta.guestOnly ? 'home' : 'ok'
  if (!user) return 'login'
  if (meta.roles && !meta.roles.includes(user.role)) return 'forbidden'
  return 'ok'
}

/** 대시보드 카드(§9.1). 순서는 §10.1 기본 정렬: 재고 요약 → 임박 → 불일치 → 신규 공고 → 검토 대기. */
// key는 GET /api/ops/dashboard 응답의 카드 key. 이동할 때 to에 응답의 초기 필터(filter)를 쿼리로 더한다. hint는 무엇을 센 건수인지 알려 준다.
const CARDS = [
  { key: 'INVENTORY_SUMMARY', title: '재고 요약', hint: '재고가 있는 사업장', to: '/inventory', roles: ALL },
  { key: 'EXPIRING', title: '소비기한 임박', hint: '소비기한이 곧 끝나는 LOT', to: '/inventory/expiring', roles: [INV, ADM] },
  { key: 'TRANSFER_DISCREPANCY', title: '이동 불일치', hint: '출고와 입고가 맞지 않는 이동', to: '/inventory/movements?tab=discrepancies', roles: [INV, ADM] },
  { key: 'NEW_NOTICES', title: '신규 공고', hint: '최근 7일에 수집한 공고', to: '/notices', roles: [QA, ADM] },
  { key: 'PENDING_REVIEW', title: '검토 대기', hint: '검토할 후보가 있는 공고', to: '/notices', roles: [QA, ADM] },
]

export function dashboardCards(role) {
  return CARDS.filter((c) => c.roles.includes(role))
}
