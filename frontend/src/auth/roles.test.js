import { describe, it, expect } from 'vitest'
import { menuFor, checkAccess, dashboardCards } from './roles.js'

describe('역할별 메뉴 (PROJECT_SPEC §9.2)', () => {
  it('재고관리 담당자', () => {
    expect(menuFor('INVENTORY_MANAGER').map((m) => m.label)).toEqual([
      '대시보드', '재고 조회', '소비기한 임박', '재고 변동 및 이동 불일치', 'LOT 및 납품 추적',
    ])
  })

  it('품질관리 담당자', () => {
    expect(menuFor('QUALITY_MANAGER').map((m) => m.label)).toEqual([
      '대시보드', '재고 조회', 'LOT 및 납품 추적', '회수 공고', '회수 건', '보고서',
    ])
  })

  it('시스템 관리자', () => {
    expect(menuFor('ADMIN').map((m) => m.label)).toEqual([
      '대시보드', '재고 조회', '소비기한 임박', '이동 불일치', 'LOT 및 납품 추적', '회수 공고', '회수 건', '보고서', '운영',
    ])
  })

  it('모르는 역할에는 메뉴가 없다', () => {
    expect(menuFor('GUEST')).toEqual([])
  })
})

describe('대시보드 카드 (PROJECT_SPEC §9.1)', () => {
  it.each([
    ['INVENTORY_MANAGER', ['재고 요약', '소비기한 임박', '이동 불일치']],
    ['QUALITY_MANAGER', ['재고 요약', '신규 공고', '검토 대기']],
    ['ADMIN', ['재고 요약', '소비기한 임박', '이동 불일치', '신규 공고', '검토 대기']],
  ])('%s', (role, titles) => {
    expect(dashboardCards(role).map((c) => c.title)).toEqual(titles)
  })
})

describe('화면 이동 권한', () => {
  const qa = { role: 'QUALITY_MANAGER' }
  const opsMeta = { roles: ['ADMIN'] }

  it('로그인하지 않으면 보호 화면 대신 로그인으로', () => {
    expect(checkAccess(opsMeta, null)).toBe('login')
    expect(checkAccess({}, null)).toBe('login')
  })

  it('역할이 맞지 않으면 접근 제한 안내로', () => {
    expect(checkAccess(opsMeta, qa)).toBe('forbidden')
  })

  it('역할이 맞으면 통과', () => {
    expect(checkAccess({ roles: ['QUALITY_MANAGER', 'ADMIN'] }, qa)).toBe('ok')
  })

  it('로그인한 사용자가 로그인 화면에 오면 대시보드로', () => {
    expect(checkAccess({ public: true, guestOnly: true }, qa)).toBe('home')
    expect(checkAccess({ public: true, guestOnly: true }, null)).toBe('ok')
  })
})
