import http from 'k6/http';
import { check, fail } from 'k6';
import { BASE_URL, QUERY } from './config.js';
import { markLoggedOut } from './session.js';

// 시나리오 비율(LOADTEST_PLAN §4): 재고 50, LOT 추적 25, 대시보드·운영 20, 회수·공고 5.
// 회수·공고 API는 품질 담당 권한이라 이 계정(재고 담당)으로는 부를 수 없고 데이터도 비어 있어,
// 계획서대로 그 5%를 재고 조회에 합친다(재고 55). 비율을 바꾸면 이전 측정과 직접 비교하지 않는다.
const SITES = [
  'F01', 'F02', 'F03', 'F04', 'F05',
  ...Array.from({ length: 20 }, (_, i) => `D${String(i + 1).padStart(2, '0')}`),
];

function pick(list) {
  return list[Math.floor(Math.random() * list.length)];
}

const enc = encodeURIComponent;

// 사업장·LOT을 무작위로 골라 같은 조건만 반복 조회하지 않게 한다(캐시 효과로 결과가 왜곡되지 않게).
// LOT 추적은 setup()에서 모은 실제 LOT(pools)을 쓴다. 없는 LOT을 조회하면 빈 결과가 바로 나와 부하가 작게 잡힌다.
export const MIX = [
  { name: 'inventory_lots', weight: 20, path: () => `/api/inventory?siteCode=${pick(SITES)}&page=0&size=50` },
  { name: 'inventory_summary', weight: 15, path: () => `/api/inventory/summary?groupBy=${pick(['site', 'item'])}&page=0&size=50` },
  { name: 'inventory_expiring', weight: 20, path: () => `/api/inventory/expiring?siteCode=${pick(SITES)}&days=30&page=0&size=50` },
  { name: 'trace_backward', weight: 10, path: (p) => lotPath(pick(p.products), 'backward') },
  { name: 'trace_forward', weight: 8, path: (p) => lotPath(pick(p.materials), 'forward') },
  { name: 'trace_deliveries', weight: 7, path: (p) => `/api/trace/deliveries?lotNo=${enc(pick(p.products).lotNo)}&page=0&size=50` },
  { name: 'ops_dashboard', weight: 10, path: () => '/api/ops/dashboard' },
  { name: 'freshness', weight: 10, path: () => '/api/freshness' },
];

function lotPath(lot, direction) {
  return `/api/trace/lots/${enc(lot.lotNo)}?itemCode=${enc(lot.itemCode)}&direction=${direction}`;
}

// setup()에서 한 번 실행: 납품된 제품 LOT(역추적·납품 조회용)과 그 원료 LOT(정추적용)을 모은다.
// 이 요청은 kind=setup으로 태그해 TPS·지연 집계에서 뺀다.
const SETUP = { tags: { kind: 'setup' } };

export function loadPools() {
  const products = new Map();
  for (const page of [0, 1, 2, 3, 4]) {
    const res = http.get(`${BASE_URL}/api/trace/deliveries?page=${page}&size=200`, SETUP);
    if (res.status !== 200) fail(`LOT 목록 조회 실패: status ${res.status}`);
    for (const d of res.json('content')) {
      if (d.lotNo && d.itemCode) products.set(d.lotNo, { lotNo: d.lotNo, itemCode: d.itemCode });
    }
  }
  const productList = [...products.values()];

  const materials = new Map();
  for (const lot of productList.slice(0, 40)) {
    const res = http.get(`${BASE_URL}${lotPath(lot, 'backward')}`, SETUP);
    if (res.status !== 200) continue;
    for (const t of res.json()) {
      if (t.relatedLotNo && t.relatedItemCode) {
        materials.set(t.relatedLotNo, { lotNo: t.relatedLotNo, itemCode: t.relatedItemCode });
      }
    }
  }
  const materialList = [...materials.values()];

  if (productList.length === 0 || materialList.length === 0) {
    fail(`추적할 LOT이 없음: 제품 ${productList.length}, 원료 ${materialList.length}. 데이터 적재를 확인한다`);
  }
  console.log(`LOT 풀: 제품 ${productList.length}개, 원료 ${materialList.length}개`);
  return { products: productList, materials: materialList };
}

const TOTAL = MIX.reduce((sum, e) => sum + e.weight, 0);

function choose() {
  let r = Math.random() * TOTAL;
  for (const e of MIX) {
    r -= e.weight;
    if (r < 0) return e;
  }
  return MIX[MIX.length - 1];
}

// 반복 1회 = 조회 요청 1건 + think time(시나리오에서 sleep). LOADTEST_PLAN §3
export function oneQuery(pools, entry = choose()) {
  const res = http.get(`${BASE_URL}${entry.path(pools)}`, { tags: { ...QUERY, name: entry.name } });
  if (res.status === 401) markLoggedOut();
  check(res, { 'query 200': (r) => r.status === 200 });
  return res;
}
