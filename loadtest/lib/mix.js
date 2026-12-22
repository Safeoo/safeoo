import http from 'k6/http';
import { check } from 'k6';
import { BASE_URL, QUERY } from './config.js';
import { markLoggedOut } from './session.js';

// 시나리오 비율(LOADTEST_PLAN §4).
// 2026-12-22 기준 dev에는 재고·대시보드·운영 API만 있다. LOT 추적(25%)·회수·공고(5%) 비율은
// 계획서대로 재고 조회에 합쳐 재고 80%, 대시보드·운영 20%로 둔다. 해당 API가 merge되면 아래에 추가하고
// 비율을 50 / 25 / 20 / 5로 되돌린다. 비율을 바꾸면 이전 측정과 직접 비교하지 않는다.
const SITES = [
  'F01', 'F02', 'F03', 'F04', 'F05',
  ...Array.from({ length: 20 }, (_, i) => `D${String(i + 1).padStart(2, '0')}`),
];

function pick(list) {
  return list[Math.floor(Math.random() * list.length)];
}

// 사업장을 무작위로 골라 같은 조건만 반복 조회하지 않게 한다(캐시 효과로 결과가 왜곡되지 않게).
export const MIX = [
  { name: 'inventory_lots', weight: 30, path: () => `/api/inventory?siteCode=${pick(SITES)}&page=0&size=50` },
  { name: 'inventory_summary', weight: 25, path: () => `/api/inventory/summary?groupBy=${pick(['site', 'item'])}&page=0&size=50` },
  { name: 'inventory_expiring', weight: 25, path: () => `/api/inventory/expiring?siteCode=${pick(SITES)}&days=30&page=0&size=50` },
  { name: 'ops_dashboard', weight: 10, path: () => '/api/ops/dashboard' },
  { name: 'freshness', weight: 10, path: () => '/api/freshness' },
];

const TOTAL = MIX.reduce((sum, e) => sum + e.weight, 0);

function choose() {
  let r = Math.random() * TOTAL;
  for (const e of MIX) {
    r -= e.weight;
    if (r < 0) return e;
  }
  return MIX[MIX.length - 1];
}

// 반복 1회 = 조회 요청 1건(LOADTEST_PLAN §3).
export function oneQuery(entry = choose()) {
  const res = http.get(`${BASE_URL}${entry.path()}`, { tags: { ...QUERY, name: entry.name } });
  if (res.status === 401) markLoggedOut();
  check(res, { 'query 200': (r) => r.status === 200 });
  return res;
}
