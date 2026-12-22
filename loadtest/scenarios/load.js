// 기본 측정(LOADTEST_PLAN §3): 동시 사용자(VU)를 0에서 MAX_VUS까지 10분 동안 늘린 뒤 2분 유지한다.
// VU 하나는 조회 1건을 보내고 응답을 받은 뒤 think time(기본 1초)을 쉬고 다음 조회를 보낸다.
// 서버가 한계에 닿으면 VU가 늘어도 TPS가 더 오르지 않고 지연만 늘어난다. 이 정체 지점이 병목 신호다.
//   MAX_VUS     최대 VU. 기본 150 (목표 30 TPS ≈ VU 36의 약 4배). AWS 탐색 측정으로 조정한다
//   RAMP / HOLD 증가·유지 시간. 기본 10m / 2m (바꾸면 이전 측정과 직접 비교하지 않는다)
//   THINK       think time(초). 기본 1
import { sleep } from 'k6';
import { ensureLogin } from '../lib/session.js';
import { oneQuery, loadPools } from '../lib/mix.js';
import { requirePassword, THINK, JUDGE_THRESHOLDS, ABORT_THRESHOLDS } from '../lib/config.js';
import { makeSummary } from '../lib/summary.js';

const MAX_VUS = Number(__ENV.MAX_VUS || 150);

export const options = {
  noCookiesReset: true,
  scenarios: {
    ramp: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { target: MAX_VUS, duration: __ENV.RAMP || '10m' },
        { target: MAX_VUS, duration: __ENV.HOLD || '2m' },
      ],
      gracefulRampDown: '10s',
    },
  },
  thresholds: mergeThresholds(JUDGE_THRESHOLDS, ABORT_THRESHOLDS),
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

export const handleSummary = makeSummary(`load-${MAX_VUS}vu`);

function mergeThresholds(a, b) {
  const out = { ...a };
  for (const [k, v] of Object.entries(b)) out[k] = [...(out[k] || []), ...v];
  return out;
}
