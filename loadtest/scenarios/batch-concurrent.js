// 배치 실행 중 검증(LOADTEST_PLAN §7 ②): 배치 적재가 도는 동안 일정한 VU로 조회한다.
// 기준은 p95 ≤ 2초(NFR-PERF-03, 배치 실행 중). 적재 Job을 시작한 직후에 실행한다.
//   VUS       동시 사용자. 기본 36 (think time 1초, 응답 약 0.2초일 때 약 30 TPS = 목표 처리량)
//   DURATION  측정 시간. 기본 10m (적재가 끝나기 전까지만 의미가 있다)
//   THINK     think time(초). 기본 1
import { sleep } from 'k6';
import { ensureLogin } from '../lib/session.js';
import { oneQuery, loadPools } from '../lib/mix.js';
import { requirePassword, THINK, ABORT_THRESHOLDS } from '../lib/config.js';
import { makeSummary } from '../lib/summary.js';

const VUS = Number(__ENV.VUS || 36);

export const options = {
  noCookiesReset: true,
  scenarios: {
    steady: {
      executor: 'constant-vus',
      vus: VUS,
      duration: __ENV.DURATION || '10m',
    },
  },
  thresholds: {
    ...ABORT_THRESHOLDS,
    'http_req_duration{kind:query,expected_response:true}': ['p(95)<2000'],
    'http_reqs{kind:query,expected_response:true}': ['count>=0'],
    'http_req_failed{name:auth_login}': [...ABORT_THRESHOLDS['http_req_failed{name:auth_login}'], 'rate<0.01'],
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
  oneQuery(pools);
  sleep(THINK);
}

export const handleSummary = makeSummary(`batch-concurrent-${VUS}vu`);
