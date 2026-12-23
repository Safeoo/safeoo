// 공통 설정. 값은 모두 환경 변수로 바꾼다(docs/infra/LOADTEST_PLAN.md §3).
//   BASE_URL            대상 주소. 로컬 http://localhost:8080, AWS는 CloudFront 도메인(보조 측정은 ALB 주소)
//   LOADTEST_USER       로그인 계정. 기본 inventory(재고 담당: 재고·LOT 추적·대시보드·최신성 API를 모두 부를 수 있음)
//   LOADTEST_PASSWORD   로그인 비밀번호. 코드·문서에 적지 않는다(실행할 때 환경 변수로 넘긴다)
//   THINK               think time(초). 조회 응답을 받은 뒤 다음 조회까지 쉬는 시간. 기본 1

export const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8080').replace(/\/$/, '');
export const USER = __ENV.LOADTEST_USER || 'inventory';
export const PASSWORD = __ENV.LOADTEST_PASSWORD || '';
export const THINK = Number(__ENV.THINK || 1);

// 조회 요청만 TPS·지연 집계에 넣는다. 로그인 요청은 kind=auth로 따로 태그한다.
export const QUERY = { kind: 'query' };

// 판단 기준(LOADTEST_PLAN §6). 넘어도 중단하지 않고 결과에 PASS/FAIL로 남긴다.
export const JUDGE_THRESHOLDS = {
  'http_req_duration{kind:query,expected_response:true}': ['avg<200', 'p(95)<1000'],
  'http_req_failed{kind:query}': ['rate<0.01'],
  // 로그인 실패는 조회 오류율에 잡히지 않는다(kind=auth). 실패한 VU는 조회를 보내지 않아 실제 부하만 줄어드므로 따로 본다
  'http_req_failed{name:auth_login}': ['rate<0.01'],
  // TPS 계산용. 값과 상관없이 항상 통과하는 조건을 걸어 하위 지표가 결과에 남게 한다.
  'http_reqs{kind:query,expected_response:true}': ['count>=0'],
  // 로그인 횟수 기록용. 정상이면 최대 VU 수와 비슷하다. 크게 많으면 세션이 자주 끊긴다는 신호
  'http_reqs{name:auth_login}': ['count>=0'],
};

// 자동 중단(LOADTEST_PLAN §3). k6 임계값은 테스트 시작부터의 누적값으로 판정한다.
// 시작 1분은 판정을 미뤄 초반 소수 요청의 흔들림으로 멈추지 않게 한다.
export const ABORT_THRESHOLDS = {
  'http_req_failed{kind:query}': [{ threshold: 'rate<0.05', abortOnFail: true, delayAbortEval: '1m' }],
  'http_req_duration{kind:query}': [{ threshold: 'p(95)<3000', abortOnFail: true, delayAbortEval: '1m' }],
  'http_req_failed{name:auth_login}': [{ threshold: 'rate<0.05', abortOnFail: true, delayAbortEval: '1m' }],
};

export function requirePassword() {
  if (!PASSWORD) {
    throw new Error('LOADTEST_PASSWORD 환경 변수가 비어 있다. loadtest/README.md의 실행 방법을 본다');
  }
}
