// 스크립트 동작 확인: VU 1개가 로그인한 뒤 조회 API를 모두 한 번씩, 3번 반복해 부른다.
// 2번째 반복부터 로그인 없이 200이 나오면 쿠키(세션)가 반복 사이에 유지되는 것이다.
import { ensureLogin } from '../lib/session.js';
import { MIX, oneQuery, loadPools } from '../lib/mix.js';
import { requirePassword } from '../lib/config.js';
import { makeSummary } from '../lib/summary.js';

export const options = {
  noCookiesReset: true,
  scenarios: {
    smoke: { executor: 'per-vu-iterations', vus: 1, iterations: 3, maxDuration: '1m' },
  },
  thresholds: {
    checks: ['rate==1.0'],
    'http_reqs{kind:query,expected_response:true}': ['count>=0'],
    'http_req_duration{kind:query,expected_response:true}': ['avg>=0'],
    'http_req_failed{kind:query}': ['rate==0'],
    'http_req_failed{name:auth_login}': ['rate==0'],
    'http_reqs{name:auth_login}': ['count>=0'],
  },
};

// 로그인한 뒤 추적할 LOT을 모아 모든 VU에 넘긴다
export function setup() {
  requirePassword();
  ensureLogin();
  return loadPools();
}

export default function (pools) {
  ensureLogin();
  for (const entry of MIX) oneQuery(pools, entry);
}

export const handleSummary = makeSummary('smoke');
