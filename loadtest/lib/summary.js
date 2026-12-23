import { textSummary } from 'https://jslib.k6.io/k6-summary/0.1.0/index.js';

// 테스트가 끝나면 핵심 수치를 한 줄 요약과 JSON으로 남긴다.
// JSON은 data/loadtest/(Git 제외)에 쓰고, docs/evidence/perf/에는 요약 수치만 옮긴다.
export function makeSummary(label) {
  return function handleSummary(data) {
    const m = data.metrics;
    const v = (name, key) => (m[name] && m[name].values ? m[name].values[key] : undefined);
    const okCount = v('http_reqs{kind:query,expected_response:true}', 'count') || 0;
    const seconds = data.state.testRunDurationMs / 1000;
    const result = {
      label,
      baseUrl: __ENV.BASE_URL || 'http://localhost:8080',
      durationSec: Math.round(seconds),
      queryOk: okCount,
      tpsAvg: +(okCount / seconds).toFixed(2),
      latencyAvgMs: round(v('http_req_duration{kind:query,expected_response:true}', 'avg')),
      latencyP95Ms: round(v('http_req_duration{kind:query,expected_response:true}', 'p(95)')),
      errorRate: v('http_req_failed{kind:query}', 'rate'),
      // 로그인: 정상이면 횟수 ≈ 최대 VU 수, 실패율 0
      loginCount: v('http_reqs{name:auth_login}', 'count') || 0,
      loginFailRate: v('http_req_failed{name:auth_login}', 'rate'),
      vusMax: v('vus_max', 'max'),
    };
    const stamp = new Date().toISOString().replace(/[:.]/g, '-');
    return {
      stdout: textSummary(data, { indent: ' ', enableColors: false }) + '\n\n' + JSON.stringify(result, null, 2) + '\n',
      [`data/loadtest/${stamp}-${label}-summary.json`]: JSON.stringify({ result, metrics: data.metrics }, null, 2),
    };
  };
}

function round(x) {
  return x === undefined ? undefined : Math.round(x * 10) / 10;
}
