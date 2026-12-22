// 기본 측정(LOADTEST_PLAN §3): 요청률을 0에서 MAX_RATE까지 10분 동안 늘린 뒤 2분 유지한다.
//   MAX_RATE        최대 요청률(req/s). 로컬 사전 테스트로 정한다. 기본 100
//   RAMP / HOLD     증가·유지 시간. 기본 10m / 2m (바꾸면 이전 측정과 직접 비교하지 않는다)
//   PRE_VUS / MAX_VUS  미리 만들 VU 수 / 최대 VU 수. 모자라면 dropped_iterations가 k6 쪽 한계로 생긴다
import { ensureLogin } from '../lib/session.js';
import { oneQuery } from '../lib/mix.js';
import { requirePassword, JUDGE_THRESHOLDS, ABORT_THRESHOLDS } from '../lib/config.js';
import { makeSummary } from '../lib/summary.js';

const MAX_RATE = Number(__ENV.MAX_RATE || 100);

export const options = {
  noCookiesReset: true,
  scenarios: {
    ramp: {
      executor: 'ramping-arrival-rate',
      startRate: 0,
      timeUnit: '1s',
      preAllocatedVUs: Number(__ENV.PRE_VUS || 50),
      maxVUs: Number(__ENV.MAX_VUS || 500),
      stages: [
        { target: MAX_RATE, duration: __ENV.RAMP || '10m' },
        { target: MAX_RATE, duration: __ENV.HOLD || '2m' },
      ],
    },
  },
  thresholds: mergeThresholds(JUDGE_THRESHOLDS, ABORT_THRESHOLDS),
};

export function setup() {
  requirePassword();
}

export default function () {
  ensureLogin();
  oneQuery();
}

export const handleSummary = makeSummary(`load-${MAX_RATE}rps`);

function mergeThresholds(a, b) {
  const out = { ...a };
  for (const [k, v] of Object.entries(b)) out[k] = [...(out[k] || []), ...v];
  return out;
}
