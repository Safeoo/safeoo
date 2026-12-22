// 배치 실행 중 검증(LOADTEST_PLAN §7 ②): 배치 적재가 도는 동안 일정한 요청률로 조회한다.
// 기준은 p95 ≤ 2초(NFR-PERF-03, 배치 실행 중). 적재 Job을 시작한 직후에 실행한다.
//   RATE      요청률(req/s). 기본 30 (목표 처리량)
//   DURATION  측정 시간. 기본 10m (적재가 끝나기 전까지만 의미가 있다)
import { ensureLogin } from '../lib/session.js';
import { oneQuery } from '../lib/mix.js';
import { requirePassword, ABORT_THRESHOLDS } from '../lib/config.js';
import { makeSummary } from '../lib/summary.js';

const RATE = Number(__ENV.RATE || 30);

export const options = {
  noCookiesReset: true,
  scenarios: {
    steady: {
      executor: 'constant-arrival-rate',
      rate: RATE,
      timeUnit: '1s',
      duration: __ENV.DURATION || '10m',
      preAllocatedVUs: Number(__ENV.PRE_VUS || 30),
      maxVUs: Number(__ENV.MAX_VUS || 300),
    },
  },
  thresholds: {
    ...ABORT_THRESHOLDS,
    'http_req_duration{kind:query,expected_response:true}': ['p(95)<2000'],
    'http_reqs{kind:query,expected_response:true}': ['count>=0'],
  },
};

export function setup() {
  requirePassword();
}

export default function () {
  ensureLogin();
  oneQuery();
}

export const handleSummary = makeSummary(`batch-concurrent-${RATE}rps`);
