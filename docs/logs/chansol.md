# 찬솔 개발 기록

> 작업 단위가 끝날 때마다 날짜별 항목을 아래에 추가한다. AI가 쓰고 담당자가 확인한다.
> STEP 3에서 주담당이 바뀌면 다음 담당자의 AI 도구가 이 로그를 읽고 이어서 개발한다(TEAM_PLAN §10.5).
> 비밀값(키, 비밀번호)을 적지 않는다.

<!--
## YYYY-MM-DD · {작업 번호} {작업명}

### 구현
- 구현한 것 (PR 링크)

### 결정과 이유
- 주요 설계 결정과 고른 이유, 버린 대안

### 검증
- 테스트, 정합성 SQL, 성능 수치 (조건과 전후 값)

### 미해결
- 해결하지 못한 문제, 확인이 필요한 것

### 다음
- 다음 작업
-->

## 2026-12-11 · ③ 외부 API·AI 검증

### 구현
- I0490 실제 응답 fixture 7케이스 저장 (`fixtures/i0490/responses.json`, 정상 2 + 결과 코드별 5)
- AI-SUM·AI-MATCH 프롬프트 v0과 출력 JSON 스키마 (`docs/ai/prompts/`, `docs/ai/schemas/`)
- `PROJECT_SPEC.md` §8.5, §10.4, DEC-010, §14.2 갱신 (v0.4)

### 결정과 이유
- I0490 래퍼는 공개 샘플 키(`sample`)로 실호출해 확정했다. 인증키 없이도 응답 구조·결과 코드를 실제 값으로 고정할 수 있어서 수기 fixture보다 낫다.
- 오류 응답에 `row` 키가 없다 → 변환 클래스가 `row` 부재를 0건으로 처리해야 한다(NPE 방지). HTTP는 항상 200이므로 `RESULT.CODE`로만 판단한다.
- 날짜 파싱은 AI가 아니라 변환 클래스(정규식)에서 한다. 원문 형식이 6가지 이상이고, LOT 선택은 백엔드 계산 원칙(§7.4)이기 때문.
- LLM은 SSAFY GMS(OpenAI 호환)로 정했다. 기본 모델 `gpt-4.1-mini`. strict JSON 스키마와 Tool Calling이 게이트웨이를 거쳐 동작하는 것을 확인했다.
- 프롬프트는 backend가 아직 없어서 `docs/ai/`에 두고, ⑤ 이후 `src/main/resources/prompts/`로 옮긴다.

### 검증
- I0490 (2026-12-11 17:40경): INFO-000(정상), INFO-100(잘못된 키), INFO-200(데이터 없음), INFO-700(당일 19시 전 증분), ERROR-302(날짜 형식), ERROR-303(7일 초과 증분) 응답 구조 확인.
- LLM 핑: `gpt-4.1-mini` 1.73s, `gpt-4o-mini` 1.31s (HTTP 200).
- AI-SUM v0 스모크 (gpt-4.1-mini, temperature 0, 실제 공고 5건): 스키마 통과 5/5, 지연 2.68~3.24s, 입력 461~508·출력 94~121 토큰. 결과: `docs/ai/eval/2026-12-11_ai-sum_v0_smoke.json`.
- Tool Calling: `searchProducts` 호출 생성 확인 (finish_reason `tool_calls`, 1.39s).
- fixture·문서·결과 파일에 키 문자열 없음 확인.

### 미해결
- **I0490 인증키 미발급**. 샘플 키는 `startIdx/endIdx`를 무시하고 5건만 줘서 페이지 루프, ERROR-336, 실제 `total_count`, "호출제한 2000" 단위는 키 발급 후 확인.
- GMS 사용량·비용 한도 미확인.
- AI-SUM v0 문제: 요약에 "소비기한까지 회수된다" 같은 원문에 없는 해석 1건. v1에서 날짜를 요약에서 빼도록 수정.
- 결정 필요: `severityHint`를 AI에서 빼고 회수등급으로 계산할지, 위해 유형에 `영업·신고 위반`을 추가할지 (예원·팀 검토).
- `.env.example`은 `LLM_API_KEY`, 실제 로컬 `.env`는 `LLM_KEY`로 이름이 다름 → `.env`를 예시 이름에 맞춘다.

### 다음
- I0490 인증키 발급 후 페이지 루프·호출 제한 실확인, fixture 보강
- 12-14: 외부 API·LLM 연동 코드 환경, 3-3 장애 복구 검증 시나리오 초안

## 2026-12-11 · ③ 후속: 실제 키 확인, 팀 결정 반영, AI-SUM v1

### 구현
- 실제 키 응답 fixture 3케이스 추가 (`fixtures/i0490/responses.json`의 `realkey_*`)
- AI-SUM 프롬프트 v1(`docs/ai/prompts/ai-sum_v1.st`), 스키마에 `영업·신고 위반` 추가
- `PROJECT_SPEC.md` §8.5, §10.4, DEC-010, §14.2 갱신 (v0.5)

### 결정과 이유
- 팀 결정: `severityHint`는 AI가 정한다(백엔드 계산 안 함). 위해 유형에 `영업·신고 위반`을 추가한다. LLM 사용량은 필요한 만큼 쓰고 예비 키가 있다.
- 사유가 여러 개면 건강 위해(미생물·이물·화학)를 우선한다. 실제 데이터에 "무등록 제조 + 클로스트리디움 검출"처럼 섞인 사유가 있어서다.
- 페이지 루프 종료 조건은 `total_count`가 아니라 "받은 행 수 < 페이지 크기 또는 INFO-200"으로 정했다. `total_count`가 실제보다 1 작게 와서, 이 값으로 끝을 정하면 마지막 1건을 놓친다.

### 검증
- 실제 키: `1/1000` 399행(`total_count` 398), `397/401` 3행, `399/403` INFO-200, `5/1` ERROR-334, `CHNG_DT=20261204` 33행(`total_count` 32, 7월 등록 공고 포함). 응답 0.1~0.4s.
- AI-SUM v1 평가: 실제 공고 40건(최신 25건, 영업·신고 위반 8건, 등급이 비었거나 `자율회수`인 7건). 스키마 통과 40/40, 실패 0, 요약 내 날짜 0, 등급-심각도 불일치 0, 지연 평균 2.61s·p95 3.72s. 위해 유형 분포: 화학 12, 영업·신고 위반 10, 미생물 8, 표시기준 7, 기타 2, 이물 1.

### 미해결
- ERROR-336은 전체 데이터가 1,000건 미만이라 재현할 수 없다. 코드는 결과 코드 분기로 처리하고 테스트는 수기 fixture로 한다.
- 요약 문장 끝이 "~된다"와 "~됩니다"로 섞인다(v2 후보).
- AI-MATCH는 자사 품목 데이터와 Tool이 아직 없어 출력 평가를 못 했다(F01-06 정답 라벨 이후).

### 다음
- 12-14: 외부 API·LLM 연동 코드 환경, 3-3 장애 복구 검증 시나리오 초안

## 2026-12-14 · 외부 연동 설정 + 3-3 장애 복구 시나리오 초안

### 구현
- `PROJECT_SPEC.md` §10.7 외부 연동 설정 신설, §8.5 URL을 `https`로 변경
- `docs/RECOVERY_SCENARIOS.md` 장애 복구 검증 시나리오 초안 (RC-01~09 거래 적재, RC-11~17 공고, RC-21~26 AI, RC-31 API)
- `docs/tasks/chansol.md` 갱신

### 결정과 이유
- I0490은 `https`만 쓴다. 인증키가 URL 경로에 들어가서 `http`면 키가 평문으로 나간다. 발급 키로 `https` 응답을 확인했고 `http`와 응답이 같다.
- LLM 재시도는 Spring AI 자체 재시도를 끄고(`max-attempts=1`) 명세의 단위(AI-SUM 다음 실행 최대 3회, AI-MATCH 1회 재요청)에서만 한다. Spring AI 기본값(최대 10회, 지수 백오프)이 Step 재시도와 겹치면 공고 1건에 수 분이 걸린다.
- Spring AI `base-url`은 `/v1` 없이 둔다. Spring AI가 `/v1/chat/completions`를 붙이기 때문이다. ③에서 직접 호출할 때 쓴 주소(`.../v1`)와 다르다.
- I0490 HTTP 테스트는 `MockRestServiceServer`로 한다. 의존성을 늘리지 않는다.
- "재시작 결과 = 무중단 결과"는 같은 입력을 빈 DB 두 곳에 처리해 집계 스냅샷을 비교한다. DB 종류(PR #6)와 관계없이 쓸 수 있다.
- 코드는 ⑤ merge 뒤에 쓴다. 백엔드 뼈대가 없는 상태에서 만들면 ⑤와 충돌한다.

### 검증
- I0490 `https` 호출: 샘플 키 응답이 `http`와 같음(INFO-000, 5건), 발급 키 INFO-000.
- 시나리오 기대 결과를 명세(F02, F05, F06, §7.3·§7.4, §12.3)와 대조했다.
- Spring AI 설정 키와 동작(`base-url` 경로, 재시도)은 ⑤ 이후 실제 앱에서 확인해야 한다.

### 미해결
- 완료된 Job을 같은 날짜로 다시 돌릴 때 쓸 식별 파라미터 (윤수와 ⑨에서)
- 강제 종료 후 `PROCESSING`으로 남은 파일·실행의 정리 방법 (⑨·⑪)
- 스냅샷 비교 SQL은 DB 결정(DEC-019) 뒤 ⑪에서 작성

### 다음
- F05-01~03 공고 수집 Job·upsert·규칙 매칭 (12-15)

## 2026-12-15 · F05-01·F05-03 공고 수집·규칙 매칭 (DB 없는 부분)

### 구현
- `service.notice.i0490`: `I0490Client`(외부 경계) → `HttpI0490Client` / `FixtureI0490Client`, 응답 래퍼 `I0490Response`, 외부 DTO `I0490Row`, 변환 `I0490NoticeMapper`
- `service.notice`: `NoticeFetcher`(페이지 루프), `NoticeRuleMatcher`, `ItemFinder`
- `domain.notice`: `RecallNotice`, `DateRange`, `MatchMethod`, `RuleMatch`
- `config`: `I0490Properties`(`safeoo.i0490.*`), `I0490Config`(모드별 구현 선택). `application.yml`, `.env.example`에 `I0490_MODE`
- `backend/settings.gradle`: foojay toolchain 플러그인. JDK 25만 있는 PC에서 ⑤ 빌드가 실패했다

### 결정과 이유
- **⑥ DDL 전이라 DB를 쓰지 않는 부분만**: 공고 테이블을 내가 만들면 예원의 ⑥과 번호·내용이 겹친다. Job·upsert는 ⑥ 후에 붙인다.
- **I0490 클라이언트 재시도 없음**: 실패하면 Step을 실패시키고 같은 runDate로 재시작한다(§10.7). INFO-700도 실패(19:30 실행에서 나오면 스케줄 이상).
- **인증키 가리기**: RestClient 예외 메시지에 키가 든 URL이 들어간다. 메시지와 원인 예외 모두 `***`로 바꾸고, 원래 스택은 남긴다.
- **키가 없어도 앱은 뜬다**: 키 검사는 호출할 때 한다. 키 없는 팀원의 `contextLoads`가 깨지지 않게.
- **내용 해시 = 원문 19개 필드 고정 순서의 SHA-256**: 새 필드가 생겨도 해시는 그대로다. 필드 순서를 바꾸면 전체가 "변경"이 되니 바꾸지 않는다.
- **날짜 범위**: 문구 안 날짜를 모두 찾아 가장 이른 날~가장 늦은 날. 실제 399건을 보고 형식을 정했다: `2026-12-09`, `2026.12.09.`, `2027. 5. 21.`, `20271130`, `'27.04.01.`, `27.8.25`, 여러 날짜 나열. 연월만(`2012.12~2013.04`), 상대 기간, "미표시" 등은 날짜 없음 → F05-05에서 전체 LOT 후보.
- **바코드**: 쉼표로 여러 개가 오고(`8809003291000, 8809003291222`) "미표시", "무표시 제품" 같은 문구가 섞인다(399건 중 50건이 숫자만이 아님). 영문·숫자로만 된 조각만 쓴다.
- **규칙 매칭**: 바코드로 하나라도 찾으면 품목제조보고번호는 보지 않는다(§7.4 순서). `ItemFinder`는 ⑥ 후 MyBatis 매퍼가 확장해 구현한다(매퍼는 인터페이스 1구현 금지의 예외).
- **같은 공고가 두 페이지에 오면 나중 것을 남긴다**: 행 순서가 정렬되어 있지 않아 자연키로만 판단한다.

### 검증
- `./gradlew test --tests 'com.safeoo.service.*' --tests 'com.safeoo.config.*'`: 48개 통과
  - HTTP는 `MockRestServiceServer`에 fixture 원문을 돌려줌(https 경로, CHNG_DT, `row` 없는 오류 응답, 네트워크 오류 시 키 가림)
  - 매칭 순서를 일부러 깨뜨리면 `NoticeRuleMatcherTest`가 실패하는 것 확인
- `./gradlew test` 전체: DB 테스트 4개 실패. 원인은 이 PC 환경이다(`.env`에 DB 값 없음, 5432 포트에 Docker가 아닌 PostgreSQL이 응답). 처음에는 `NoticeFetcher` 생성자가 둘이라 컨텍스트가 뜨지 않았고 `@Autowired`로 고쳤다.

### 미해결
- Docker DB로 `contextLoads`·`bootRun` 확인은 아직(Docker Desktop을 켜지 않음).
- `ItemFinder` 실제 SQL, upsert, `match_candidate` 저장은 ⑥ 후.

### #8 리뷰 반영
- 복구 결과 비교에 `(site, source_txn_id)`별 `content_hash`를 추가했다. 키 목록과 수량 합계가 같아도 개별 거래 내용은 다를 수 있다는 의견. #8이 이 커밋 전에 merge되어 이 PR에 함께 넣었다.

### 다음
- 12-16: F06-01 공고 AI 요약 Step (Spring AI 2.0.x)

## 2026-12-16 · F06-01 공고 AI 요약 (DB 없는 부분)

### 구현
- Spring AI 2.0.3(`spring-ai-bom`, `spring-ai-starter-model-openai`), `application.yml`에 `spring.ai.openai.*`·`safeoo.ai.enabled`
- `ai`: `NoticeSummarizer` → `SpringAiNoticeSummarizer` / `DisabledNoticeSummarizer`, `SummaryResult`, `AiSummaryMapper`
- `domain.notice.NoticeSummary`(위해 유형·심각도 enum)
- 프롬프트 `ai-sum_v1.st`와 스키마를 `backend/src/main/resources/prompts/`로 옮김
- 명세 §10.4 프롬프트 위치, §10.7 LLM 설정 확정 (v0.9)

### 결정과 이유
- **응답은 strict json_schema로 받고 서버에서도 다시 검증**: 스키마 파일 하나를 요청과 검증에 같이 쓴다. 모르는 필드, 목록에 없는 위해 유형·심각도, 빈 요약, 300자 넘는 요약은 거부한다.
- **실패는 예외가 아니라 `FAILED` 결과**: 공고 하나의 실패가 Step을 멈추지 않게. 호출 예외는 예외 종류만 남긴다(메시지에 키·헤더가 섞일 수 있어서). 응답 원문은 `ai_call_log`용으로 남긴다.
- **입력 형식은 ③ v1 평가와 같게**: 원문 필드명 7개 JSON, 빈 값은 `""`. 평가 결과(40/40)를 그대로 기준으로 삼기 위해서다.
- **사용자 메시지를 템플릿으로 렌더링하지 않는다**: 공고 JSON의 `{}`가 템플릿 문법으로 해석되지 않게 `SystemMessage`·`UserMessage`를 직접 넘긴다.

### 실호출로 확인한 것 (GMS, gpt-4.1-mini, 공고 2건, 임시 테스트로 1회만 실행하고 커밋하지 않음)
- **`base-url`에 `/v1`을 넣어야 한다.** `.../api.openai.com/v1` 성공(2건 모두 스키마 통과), `/v1` 없이는 404. 2.0이 공식 `openai-java` SDK를 써서 1.x와 반대다. §10.7에 적어 두었던 "`/v1` 없이"를 고쳤다.
- **재시도는 `spring.ai.openai.max-retries`(기본 3)로 끈다.** `spring.ai.retry.*`는 2.0 OpenAI 스타터에 재시도 모듈이 없어 적용되지 않는다(자동 설정이 `TransientAiException` 클래스를 찾지 못함).
- 타임아웃은 `spring.ai.openai.timeout`.
- 첫 호출 11s, 두 번째 1.9s. 첫 호출은 SDK 초기화가 포함된 것으로 보인다. ⑪에서 30s 타임아웃 근처인지 다시 본다.
- 키 설정이 아예 없으면 OpenAI 자동 설정이 시작 때 실패한다. yml 기본값 `""`이면 뜬다. `safeoo.ai.enabled=false`여도 자동 설정은 돈다.

### 검증
- `./gradlew test --tests 'com.safeoo.ai.*' --tests 'com.safeoo.service.*' --tests 'com.safeoo.config.*'`: 67개 통과
  - LLM은 고정 응답 `ChatModel`로 대신했다. 요청 메시지 2개(시스템 v1, 공고 JSON), strict json_schema 옵션, 실패 처리 확인
  - 빈 Spring 컨텍스트에서 설정별 구현 선택과 키 없이 기동을 확인했다(Boot 자동 설정의 `JsonMapper` 사용)
- 고정 응답 `ChatModel`은 `getOptions()`가 OpenAI 옵션이어야 요청 옵션이 합쳐진다. `ChatClient`가 모델 옵션에 요청 옵션을 합치는 방식이라서다.

### 미해결
- 요약 결과·`ai_status`·`ai_retry` 저장, `ai_call_log`, aiSummaryStep(Chunk 10, fault-tolerant) 연결은 ⑥ 후.
- `AI_FAILED`가 3회면 `MANUAL_REQUIRED`가 되는 규칙은 상태 컬럼(`ai_status`, `match_status`) 확정 후 Step에서 구현한다.
- 팀원 `.env`에 `LLM_BASE_URL`을 `/v1` 없이 넣어 두었다면 고쳐야 한다.

### 다음
- 12-17: ⑪ 3-3 장애 복구

## 2026-12-17 · F05-01·F06-01 공고 배치 DB 연결 + 공고·AI 장애 복구 테스트

### 구현
- DAO 4개와 MyBatis XML: `RecallNoticeDao`, `MatchCandidateDao`, `ItemDao`(`ItemFinder` 구현), `AiCallLogDao`
- `recallNoticeJob(runDate)`: noticeFetchStep → ruleMatchStep → aiSummaryStep(Chunk 10), `RecallNoticeService`
- `recall_notice.raw_json`에 I0490 원문을 저장하고, 뒤 Step은 이 원문을 같은 변환(`I0490NoticeMapper.fromRawJson`)으로 다시 읽는다
- `SummaryResult`에 LLM 입력(`requestJson`)을 추가해 `ai_call_log.request_json`에 남긴다
- 명세 §10.3·§7.4 갱신(v0.10), RECOVERY_SCENARIOS 자동화 표시

### 결정과 이유
- **수집과 반영을 한 Tasklet 트랜잭션으로**: ⑥ 스키마에 staging 테이블이 없고 하루 변경분이 수백 건 이내라서다. 받는 도중 실패(RC-11·12)든 저장 도중 실패(RC-14)든 DB에는 아무것도 남지 않고, 재시작하면 처음부터 다시 받는다.
- **Step 대상은 DB 상태로 정한다**: 규칙 매칭은 `match_status = UNPROCESSED`, 요약은 `ai_status`가 없거나 `AI_FAILED`. Step 사이에 ID 목록을 넘기지 않으니 어디서 멈춰도 다시 돌리면 남은 것만 처리한다.
- **내용이 바뀐 공고만 갱신**: `ON CONFLICT … DO UPDATE … WHERE content_hash IS DISTINCT FROM` 이라 같은 내용이면 행·`last_changed_at`이 그대로다. 바뀐 공고는 매칭·요약 상태를 되돌려 다시 처리한다.
- **규칙 매칭이 없는 공고는 `UNPROCESSED`로 둔다**: `NO_MATCH`는 AI 매칭(F06-02)이 판단한다. 그 사이 품목 마스터가 늘면 다음 실행에서 규칙으로 잡힌다.
- **`ai_status`로 요약 상태를 따로 관리**: `match_status`는 후보 매칭 상태라서다. 실패마다 `ai_retry`를 올리고 3번째면 `MANUAL_REQUIRED`(§7.4에 추가).
- **완료된 날짜 재실행은 `rerunAt`**: Spring Batch는 완료된 JobInstance를 다시 실행하지 않는다. 실패한 날짜는 `runDate`만으로 실행해 같은 JobInstance로 재시작하게 했다.
- `ai_call_log.response_json`은 jsonb라, JSON이 아닌 응답(스키마 위반)은 JSON 문자열로 감싸 원문을 남긴다.

### 검증
- `RecallNoticeJobTest` 10개, 실제 PostgreSQL(Docker, 로컬은 5432가 다른 PostgreSQL이라 5433). I0490·LLM은 가짜 구현, 입력은 실제 응답 fixture 5건
  - 정상, RC-11·16(INFO-300·ERROR-500·INFO-700 후 같은 JobInstance로 재시작), RC-12, RC-13, RC-14(저장 중 DB 오류 → 전부 롤백 → 재시작 결과가 장애 없는 실행과 같음), RC-15, 내용 변경, RC-21·22, RC-23, RC-26
- 내용 해시 조건을 일부러 지우면 4개가 실패하는 것을 확인했다
- 전체 `./gradlew test`(DB 테스트 포함) 통과

### 미해결
- RC-26의 "회수 등록까지 가능"은 F05-04 후. 지금은 LLM 호출·로그 0과 규칙 후보 생성까지만 확인
- aiSummaryStep은 LLM 호출이 chunk 트랜잭션 안에 있다(최대 30s × 10건). 공고 수가 적어 지금은 두고, 실제 호출 시간이 길면 chunk를 줄인다
- 스케줄러(19:30)와 동시 실행 방지는 ⑫(윤수) 스케줄러 구조에 맞춰 붙인다

### 다음
- 12-18: F06-02 AI 후보 매칭

## 2026-12-18 · F06-02 AI 후보 매칭 (Tool Calling)

### 구현
- Tool: `ItemSearchTool`(`searchProducts`, `searchMaterials`), `PurchaseHistoryTool`(`getPurchaseHistory`). 읽기 전용, `ItemSearchService` → `ItemDao`
- `ItemDao`: 이름 부분 일치 + pg_trgm 유사도 검색, 원재료 입고 이력, 코드 → ID
- `NoticeMatcher` → `SpringAiNoticeMatcher`(프롬프트·스키마 `ai-match_v1`) / `DisabledNoticeMatcher`, `MatchResult`, `AiMatchMapper`
- aiMatchStep(Chunk 1)을 aiSummaryStep 뒤에 연결. AI 후보는 `method=AI`, `PENDING`, confidence·근거와 함께 저장
- `ai_call_log`에 `tool_calls` 기록. `prompt_id`·`prompt_version` 분리
- 명세 §10.3·§10.4 (v0.11), RECOVERY_SCENARIOS RC-24 자동화 표시
- #15 merge, #21 base를 dev로 변경

### 결정과 이유
- **Tool을 호출마다 새로 만든다**: 그 호출에서 Tool이 돌려준 품목 코드만 후보로 인정하려면 호출 단위로 모아야 한다. Bean으로 두면 동시 호출에서 섞인다.
- **검증 실패만 1번 재요청**: 환각 itemCode 등은 오류 내용을 붙여 다시 묻는다. 타임아웃·HTTP 오류는 다시 물어도 같을 가능성이 커서 다음 실행에 맡긴다.
- **매칭 실패 횟수는 `ai_call_log`로 센다**: `ai_retry`는 요약용이고 매칭용 칼럼이 없다. 마이그레이션을 추가하는 대신 공고가 마지막으로 바뀐 뒤의 `FAILED` 로그 수를 쓴다. 공고가 바뀌면 자연히 0부터 다시 센다.
- **strict 스키마에서 범위·개수 제약을 뺐다**: strict 모드가 받지 않는 키워드가 있을 수 있어서, `confidence` 0~1과 최대 5개는 서버에서만 본다.
- **Chunk 1**: Tool 호출이 여러 번 오가 공고 1건에 6~12초. 커밋 단위를 작게 해 DB 연결을 오래 잡지 않게 했다(어제 #21 리뷰에서 윤수가 짚은 부분).

### 찾은 문제
- `ai_call_log.prompt_version`이 `VARCHAR(10)`인데 `ai-match_v1`은 11자라 INSERT가 실패했다. 통합 테스트에서 잡았다. 프롬프트 이름은 `prompt_id`로, 버전은 `v1`만 넣게 바꿨다(요약도 같이).

### 검증
- 전체 `./gradlew test` 105개 통과(실제 PostgreSQL)
- `SpringAiNoticeMatcherTest`: 실제 Spring AI OpenAI 클라이언트 → 가짜 OpenAI 서버(`HttpServer`) → Tool 실행(DB) 전체 경로. tool_calls → Tool 결과가 다음 요청에 실림, 환각 시 재요청 후 실패, 재요청 성공, HTTP 500
- `RecallNoticeJobTest`에 3개 추가: 규칙 미매칭 공고만 AI 매칭, RC-24(실패 → 3번째 `MANUAL_REQUIRED` → 더 안 부름), 공고 변경 시 실패 횟수 초기화
- 실제 GMS 1회(공고 2건, 임시 테스트, 커밋 안 함): 갈비 공고는 Tool 2번으로 후보 1개(12.0s), 요거트 공고는 검색 3번 후 후보 없음과 이유(6.2s). Tool Calling + strict json_schema 같이 동작

### 미해결
- 원재료 경로(공고 제조업체 = 자사 공급사)는 테스트용 공급사 데이터로 실호출 확인을 아직 못 했다. 시뮬레이터 마스터가 들어오면 다시 본다
- 수동 검색(F06-05)은 `ItemSearchService`를 그대로 쓸 예정

### 다음
- 12-21: 공고 목록·상세, 후보 검토·수동 검색 화면

## 2026-12-21 · F06-02 리뷰 반영 (#25)

### 구현
- 검색 Tool을 부르지 않고 후보 없음으로 답하면 검증 실패로 보고 1번 재요청한다. 재요청에서도 같으면 `AI_FAILED`(윤수 리뷰)
- 공고 내용이 바뀌면 이전 내용으로 만든 미검토 규칙·AI 후보(`PENDING`)를 같은 트랜잭션에서 지운다. 검토된 후보와 수동 후보는 남긴다(예원 리뷰)
- `.env.example`의 `SAFEOO_AI_ENABLED=`·`LLM_BASE_URL=`·`LLM_MODEL=` 빈 값을 고쳤다
- 최신 dev를 merge commit으로 반영했다(이미 올린 PR 브랜치라 rebase·force push 대신)

### 결정과 이유
- **후보 없음은 검색한 뒤에만 받는다**: `NO_MATCH`는 다시 매칭하지 않는 종료 상태라, 찾아보지도 않은 "없음"이 확정되면 놓친 후보를 되찾을 길이 없다. `getPurchaseHistory`만 부른 경우도 검색으로 치지 않는다(품목 코드를 알아야 부를 수 있어서).
- **지우는 것은 기계가 만든 미검토 후보만**: 사람이 내린 판단(채택·기각)과 사람이 고른 후보(수동)는 공고가 바뀌어도 이력으로 남아야 한다. 칼럼을 추가하지 않고 기존 칼럼(`reviewed_at` < `last_changed_at`)으로 "공고 변경 전 검토"를 구분할 수 있어 마이그레이션을 늘리지 않았다. 화면 표시는 F05-02 후보 API에서 한다.
- 회수 건이 참조하는 후보는 지우지 않는다(조건에 `NOT EXISTS`). `PENDING`은 회수 건에 들어갈 수 없지만 FK 오류로 수집 Step 전체가 실패하지 않게 막아 두었다.
- **빈 환경 변수**: `.env`의 `KEY=`는 yml의 `${KEY:기본값}`을 빈 문자열로 덮어쓴다. `safeoo.ai.enabled`가 빈 값이면 `@ConditionalOnProperty`가 `true`·`false` 어느 쪽에도 맞지 않아 `NoticeSummarizer` Bean이 없고, 컨텍스트가 뜨지 않아 DB 테스트 55개가 실패했다.

### 검증
- 전체 `./gradlew test` 340개 통과(실제 PostgreSQL, Docker)
- 추가: `AiMatchMapperTest` 2개, `SpringAiNoticeMatcherTest` 2개(가짜 OpenAI 서버로 재요청 경로), `RecallNoticeJobTest` 1개(규칙·AI·수동·채택 후보가 섞인 공고 3건의 내용 변경)
- 삭제 SQL 조건을 일부러 망가뜨리면 새 `RecallNoticeJobTest`가 실패하는 것을 확인했다

### 미해결
- 공고 변경 전에 채택된 후보는 상태 전이가 없어 다시 검토할 수 없다. 화면에 "공고 변경 전 검토" 표시만 한다

### 다음
- F05-02 공고 목록·상세, F06-04/05 후보 검토·수동 검색 API와 화면

## 2026-12-21 · F05-02 공고 목록·상세, F06-04/05 후보 검토·수동 검색 (SCR-07)

### 구현
- API: `GET /api/notices`(매칭 상태·등록일·최초 수집 시각·후보 상태 조건, 페이지), `GET /api/notices/{id}`, `GET /api/notices/{id}/candidates`, `POST /api/candidates/{id}/review`, `POST /api/notices/{id}/candidates`, `GET /api/items/search`
- `NoticeQueryDao`(조회 SQL → DTO), `NoticeQueryService`, `CandidateReviewService`, `NoticeController`
- `CandidateStatus`(허용 전이 표 + `transitTo`), 공통 `InvalidStateTransitionException`(회수 건·차단 요청도 같이 쓸 수 있게 `domain` 바로 아래)
- 화면: `NoticeListView`(SCR-07 목록), `NoticeDetailView`(원문·AI 요약·후보 검토·수동 검색·회수 건 등록 버튼), 상세 경로 `/notices/:id`

### 결정과 이유
- **목록 조건·기준 시각은 대시보드 공고 카드와 같은 SQL**: 카드 건수 = 목록 total(§10.1)을 테스트로 묶었다(카드의 초기 필터로 목록을 열어 total·dataAsOf 비교). 후보 상태로 거르면 검토 시각까지 반영한 기준 시각을 쓴다.
- **`firstSeenFrom`·`firstSeenTo`는 문자열로 받아 직접 해석**: 오프셋의 `+`가 URL에서 공백으로 바뀌어 오는 경우가 있어서다. 다른 오프셋으로 와도 KST로 바꿔 비교한다.
- **검토는 후보 행을 `FOR UPDATE`로 잠그고 상태 전이 표를 거친다**: 두 사람이 같은 후보를 동시에 검토하면 뒤 요청은 이미 검토된 상태를 보고 409가 된다. 잠금을 빼면 테스트가 실패하는 것을 확인했다.
- **수동 후보도 `PENDING`**: 사람이 넣었어도 채택은 따로 한다. AI가 만든 후보와 같은 상태 흐름이라 회수 등록 조건(채택 후보, F05-04)이 하나로 유지된다. 같은 품목을 다시 넣으면 409.
- **"AI는 채택할 수 없다"(F06-04)**: AI Tool이 읽기 전용 3개뿐인지 리플렉션으로 검사하고, 검토 API는 관리자·재고관리 담당자에게 403인지 확인했다.
- **공고 변경 전 검토**는 `reviewed_at < last_changed_at`으로 계산해 화면에 표시한다(#25 리뷰 후속, 칼럼 추가 없음).
- 화면의 "카드 N건 → 현재 M건" 안내(§9.1)는 목록이 `cardCount`·`cardAsOf` 쿼리를 받으면 동작한다. 대시보드 카드 링크에 두 값을 붙이는 것은 윤수 화면이라 제안만 한다.
- 회수 건 등록 버튼은 `POST /api/recalls {noticeId, candidateIds}`(예원 F05-04)를 부르고, 성공하면 `/recalls/{caseId}`로 간다. 409면 후보를 다시 읽는다.

### 검증
- 백엔드 `./gradlew test` 371개 통과(실제 PostgreSQL). 추가: `NoticeApiTest` 19개, `CandidateStatusTest` 10개, `AiToolsReadOnlyTest` 2개
- 프론트 `npm test` 62개 통과(추가 15개), `vite build` 통과
- 기대값은 명세에서 손으로 계산했다(정렬 §10.1, 카드 기준 §9.1, 오류 형식 §10.1, 후보 상태 §7.4)

### 미해결
- `match_candidate`에 생성 시각이 없어 수동 추가 시각은 검토 대기 기준 시각에 반영되지 않는다(윤수 대시보드와 같은 한계)
- 후보의 "LOT 추적" 링크는 `/trace?itemCode=…&from=…`로 연다. SCR-06(예원)의 쿼리 이름과 맞춰야 한다
- 회수 건 등록은 예원 F05-04 API가 생긴 뒤 화면에서 끝까지 확인한다

### 다음
- 12-22: F09 위험 브리핑 PDF(pdfReportStep)와 보고서 목록·다운로드(SCR-09)

## 2026-12-22 · F09 위험 브리핑 PDF·보고서 목록·다운로드 (SCR-09)

### 구현
- `recallNoticeJob` 마지막에 `pdfReportStep`(`PdfReportTasklet`) 추가. 흐름은 `ReportService` → `RiskBriefDao`(조회 SQL) → `pdf.RiskBriefHtml`(문자열 템플릿) → `pdf.PdfRenderer`(Jsoup W3C DOM → Openhtmltopdf)
- 브리핑 내용: 수집 요약(신규·변경·요약 실패·검토 대기), 신규·변경 공고(AI 요약, 실패면 "요약 실패-원문 참조"와 회수 사유 원문), 후보 대기/채택/기각, 채택 후보의 영향(재고 LOT·사업장·수량, 납품 건수·납품처·수량, 원재료면 사용된 완제품 LOT), 사업장 데이터 최신성
- `GET /api/reports`, `GET /api/reports/{id}/file`, 화면 `ReportsView`(SCR-09)
- `RecallNoticeScheduler`(매일 19:30, `safeoo.recall.cron`)와 `RecallNoticeService`의 advisory lock(동시 실행 방지)
- 의존성 `io.github.openhtmltopdf:openhtmltopdf-pdfbox:1.2.4`, `org.jsoup:jsoup:1.21.2`, 글꼴 NanumGothic Regular·Bold(OFL, 라이선스 파일 동봉)

### 결정과 이유
- **브리핑 대상 = 보고 일자 00:00(KST)부터 생성 시각까지 수집·변경된 공고**: 끝을 그날 24:00으로 두면 실패한 날짜를 다음 날 재시작할 때 그때 수집한 공고가 빠진다. 완료된 날짜를 다시 만들어도(`rerunAt`) 같은 범위라 내용이 비지 않는다.
- **파일은 임시 파일에 쓴 뒤 바꿔 넣는다**: 쓰는 도중 멈춰도 반쯤 쓴 PDF가 보고서 자리에 남지 않는다. 같은 날짜는 파일·`report` 행을 덮어쓴다(UNIQUE(type, date)).
- **실패는 별도 트랜잭션(REQUIRES_NEW)으로 `FAILED`를 남기고 Step을 실패시킨다**: Step 트랜잭션은 롤백되므로 따로 남겨야 화면이 "생성 실패"를 보여 준다. 같은 날짜로 재시작하면 앞 Step은 완료 상태라 `pdfReportStep`만 다시 돈다(LLM 재호출 0).
- **잠금은 advisory lock**: 거래 적재(⑫)와 같은 이유다. 실행 이력의 "실행 중"으로 막으면 강제 종료 뒤 영영 막힌다. 번호는 거래 적재와 다르게 5_200_051.
- **영향 범위는 품목 전체 LOT 기준**: 공고 제조일·소비기한으로 LOT을 좁히는 것은 회수 건(F05-05, 예원)에서 한다고 PDF에도 적었다. 가상 데이터 표기(§7.4)를 넣었다.
- 라이브러리 버전은 배포 2주 이상 지난 것으로 골랐다. openhtmltopdf는 최근 며칠 간격으로 새 버전이 나와서 1.2.4(12-04)로 고정했다.
- 다운로드는 같은 출처 링크(`download` 속성)로 받는다. Blob을 다시 저장하는 코드가 필요 없다.

### 찾은 문제
- 쪽 바닥글(`@page` `@bottom-center`)은 body 글꼴을 물려받지 않아 Times-Roman으로 그려지고 한글이 `#`로 깨졌다. PDF에서 글자와 글꼴 이름을 다시 뽑는 테스트에서 잡았고, 여백 상자에 글꼴을 따로 지정했다.

### 검증
- 백엔드 `./gradlew test` 389개 통과. 추가: `PdfRendererTest` 5(한글 추출·글꼴 NanumGothic만·이스케이프·요약 실패 표기·빈 날), `RecallNoticeJobTest` 4(생성, 재실행 덮어쓰기, 실패 → `pdfReportStep`만 재시작, 잠금), `ReportApiTest` 6, `RecallNoticeSchedulerTest` 3
- 프론트 `npm test` 65개 통과, `vite build` 통과
- 실제 앱으로 확인(`bootRun`, I0490 fixture, AI 꺼짐, `RECALL_CRON` 1분): 스케줄이 돌아 공고 5건 수집 → PDF 65KB 생성 → `COMPLETED`. `quality` 계정으로 로그인해 공고 목록, 수동 후보 추가(201) → 채택(200) → 다시 검토(409), 품목 검색, 보고서 목록, PDF 다운로드(`application/pdf`, 파일 이름) 확인. 확인용으로 넣은 후보는 지웠다

### 미해결
- `match_candidate`에 생성 시각이 없어 브리핑의 채택 후보는 "그날 공고의 채택 후보 + 그날 이후 채택한 후보"로 고른다
- 수동 실행 API(F07-03, 윤수)가 `RecallNoticeService.run`을 부르면 `AlreadyRunningException`을 409 `JOB_ALREADY_RUNNING`으로 바꿔야 한다

### 다음
- 12-23: ⑪ 3-3 거래 적재 장애 복구 RC-01~09

## 2026-12-21 · ⑪ 3-3 거래 적재 장애 복구 (RC-01~09)

### 구현
- 끊긴 실행 정리: 적재 잠금 안에서 실행 중으로 남은 Batch 실행을 `JobOperator.recover`로 FAILED, 처리 중 파일을 FAILED로 바꾼다(`IngestService.recoverInterrupted`)
- 실패 파일 자동 재시작: `FAILED` 파일을 `RECEIVED`와 함께 생성 시각 순으로 같은 fileId로 실행한다. 같은 파일은 자동으로 3번까지
- 롤백을 확인하지 못한 실행(UNKNOWN)은 재시작 전에 FAILED로 정리(`releaseUnknown`)
- 스캔 수정: 적재를 기다리는 파일(RECEIVED·PROCESSING·FAILED, 같은 해시)을 DUPLICATE_FILE로 옮기지 않는다
- 오류 행 재처리 `IngestReprocessService`(F02-06). API(`POST /api/ops/errors/reprocess`, F07-03)는 윤수 운영 화면에서 붙인다
- `IngestRecoveryTest` 11개, `docs/RECOVERY_SCENARIOS.md` 자동화 표시와 복구 방식

### 결정과 이유
- **⑩(#33) 브랜치 위에 쌓았다**: ⑪은 ⑨⑩ 뒤 작업이고(TEAM_PLAN §2), RC-08(순번 누락)과 `TxnWriter`·`IngestService` 변경이 ⑩에 있다. dev에서 갈라지면 같은 줄을 서로 고쳐 충돌한다.
- **"실행 중" 판단은 잠금으로**: 적재는 advisory lock 안에서만 돌므로 잠금을 잡은 뒤에도 실행 중인 실행은 죽은 프로세스의 것이다. 시간 기준(오래된 실행)으로 판단하면 긴 적재를 잘못 끊을 수 있다.
- **UNKNOWN을 FAILED로 바꿔도 되는 이유**: chunk의 거래·잔량과 Step의 읽은 위치(ExecutionContext)는 같은 DataSource의 한 트랜잭션으로 함께 커밋·롤백된다. 원장 INSERT는 (사업장, 거래 ID) 멱등이라 다시 읽어도 두 번 반영되지 않는다. Spring Batch 기본값(재시작 거부)은 이런 보장이 없는 Job을 위한 것이다.
- **자동 재시작 3회 제한**: 원인이 남아 있는 파일(예: 깨진 데이터)을 1분마다 다시 돌리지 않게. 그 뒤는 운영자가 원인을 고치고 재시작한다.
- **재처리는 `TxnWriter`를 그대로 쓴다**: 거래 멱등·충돌·음수 잔량·이동 규칙을 두 곳에서 유지하지 않기 위해서다. Writer가 다시 격리한 행은 새 오류 행을 쓰지 않도록 오류 DAO를 감싸 모은 뒤 원래 오류 행의 사유만 바꾼다.
- **장애 주입은 DB 트리거**: 예외(`RAISE EXCEPTION`)와 연결 끊기(`pg_terminate_backend`)를 원하는 행·chunk에 정확히 넣을 수 있고 운영 코드에 테스트 분기가 없다(시나리오 §1.2). 강제 종료는 실패한 실행·Step·파일을 실행 중으로 되돌려 흉내 냈다.
- RC-09 재전송은 새 파일명으로 한다. 같은 이름·다른 해시는 계약상 `FILE_CONFLICT`(§8.2)라 시나리오 문구를 계약에 맞췄다.

### 찾은 문제
- 실패한 파일이 다음 스캔에서 DUPLICATE_FILE로 rejected/로 옮겨져 재시작할 수 없었다(RC-01·02 테스트로 재현, 위 스캔 수정)
- chunk 도중 DB 연결이 끊기면 Batch가 UNKNOWN으로 남기고 재시작을 거부했다(RC-05 테스트로 재현, `releaseUnknown`)

### 검증
- `./gradlew test` 332개 통과(이 브랜치 = ⑩ + ⑪). `IngestRecoveryTest` 11개: RC-01(재시작 loadStep이 남은 5행만 읽음), RC-02, RC-03(재시작 Step = finalizeStep만), RC-04, RC-05, RC-06 2개, RC-07, RC-09, 자동 재시작 한도, 실패 파일과 다음 파일 순서
- 복구 장치를 하나씩 빼면 해당 시나리오가 실패하는 것을 확인했다: 끊긴 실행 정리 → RC-01, UNKNOWN 정리 → RC-05, 스캔 수정 → RC-01·02·05·순서 테스트

### 미해결
- 재처리 API·버튼(F07-03)과 "자동 재시작 한도에 걸린 파일"의 수동 재시작은 운영 화면(윤수)과 맞춘다
- 재처리 뒤 `ingest_file`의 행 수(ok/error)는 처음 적재 값 그대로다. 오류 행 상태로 결과를 본다
- 실제 프로세스 강제 종료(`taskkill`)·DB 컨테이너 중지는 12-23 전원 검증 세션에서 시연으로 확인한다

### 다음
- 전원 안정성 검증 세션, AI 평가(§12.4)

## 2026-12-22 · ⑪ 최신 dev 반영 (#37)

### 구현
- #33(⑩)과 #39(거부 파일 사유 로그)가 merge된 dev를 merge commit으로 반영했다. 이미 올린 브랜치라 rebase·force push는 하지 않았다
- `FileScanTasklet` 충돌: #39의 거부 사유·조치 로그와 ⑪의 "적재를 기다리는 파일은 옮기지 않음"을 둘 다 남겼다
- RC-06 테스트 추가: 미등록 원재료의 입고·이동 출고(F01)·이동 입고(D01)를 마스터 보정 뒤 재처리하면 `transfer`가 `RECEIVED`가 된다
- 로그·`RECOVERY_SCENARIOS.md`의 ⑪ 날짜를 실제 작업일(12-21)로 고쳤다

### 결정과 이유
- **재처리에서 이동 재조정을 따로 부르지 않는다**: #33 merge 직전에 이동 재조정이 "이번 적재 파일의 이동 번호 + 48시간 지난 미입고"로 좁혀져, 재처리한 이동 거래가 빠질 수 있다고 봤다. 확인해 보니 #33부터 `TxnWriter`가 이동 거래를 쓸 때 `recordTransferLeg`로 `transfer`를 같이 갱신한다. 재처리도 같은 Writer를 써서 바로 반영되므로 코드는 바꾸지 않고 테스트로 고정했다. 기존 상태가 `OVERDUE`여도 입고가 들어오면 같은 UPSERT가 `RECEIVED`/`MISMATCH`로 바꾼다

### 검증
- 백엔드 `./gradlew test` 373개 통과(dev + ⑪. #35·#36 내용은 아직 dev에 없음), 프론트 51개 통과

### 미해결
- #39의 `RejectionAction.duplicate()` 중 "적재가 끝나지 않은 파일" 안내는 ⑪의 스캔 수정 뒤에는 같은 내용의 파일에서는 나오지 않는다. 정리 여부는 윤수와 정한다
