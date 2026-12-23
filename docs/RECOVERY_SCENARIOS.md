# 장애 복구 검증 시나리오 (초안)

> 안정성 축 **장애 복구**(찬솔)의 검증 시나리오와 합격 기준이다(`docs/TEAM_PLAN.md` §1.3). 교차 검증자는 **예원**이며, 이 시나리오를 직접 실행해 재현하고 빠진 경우를 추가한다.
> 상태: 초안(2026-12-14). 2026-12-17 공고·AI 시나리오(RC-11~16, 21~23, 26)를, 2026-12-18 RC-24를 배치 통합 테스트로 자동화. 코드가 생기면 시나리오마다 배치 통합 테스트 또는 검증 SQL로 바꾸고, 아래 표의 "자동화" 칸을 채운다.
> 근거: `PROJECT_SPEC.md` F02-05~08, F05-01, F06-01·02·05, §7.3·§7.4, §10.3, §10.7, §12.3, NFR-REC-01.

## 1. 합격 기준

**장애가 나도 최종 결과가 장애가 없었을 때와 같고, 어떤 행도 두 번 반영되지 않는다.**

### 1.1 "같은 결과"를 비교하는 방법

같은 입력을 두 번 처리해 결과 스냅샷을 비교한다.

1. **기준 실행**: 빈 DB에서 장애 없이 끝까지 처리한다.
2. **장애 실행**: 빈 DB에서 같은 입력을 처리하다가 장애를 주입하고, 복구 절차(재시작·재처리)로 끝까지 처리한다.
3. 두 DB의 **결과 스냅샷**이 같으면 합격이다.

결과 스냅샷 (DB 종류와 무관하게 쓸 수 있게 집계만 쓴다):

| 항목 | 비교 |
|---|---|
| 거래 | 건수, 증감 수량 합계, `(site, source_txn_id)`별 `content_hash` 목록(키 순 정렬 후 비교) |
| 재고 잔량 | 사업장·LOT별 잔량 전체 행 |
| 파일 | 파일별 최종 상태, 정상·중복·오류 행 수 |
| 오류 | 오류 코드별 건수 |
| 공고 | 공고 수, `RTRVLDSUSE_SEQ` 목록, 공고별 내용 해시 |
| 불변식 | §12.2 정합성 SQL 전부 0행 (거래 합계 = 잔량, 음수 재고 0 등) |

거래는 키 목록과 수량 합계만으로는 부족하다. 키와 합계가 같아도 개별 거래의 LOT·유형·시각 등이 다를 수 있다(예: 두 거래의 수량이 서로 바뀐 경우). 그래서 키마다 원본 행의 `content_hash`(§10.3 Writer의 중복 판정 값)를 함께 비교한다. 재고 잔량은 사업장·LOT별 전체 행을 비교하므로 따로 해시를 두지 않는다.

메타 테이블(Spring Batch 실행 이력, `ai_call_log`)은 비교하지 않는다. 장애 실행에서 더 많은 것이 정상이다.

### 1.2 장애를 넣는 방법

| 방법 | 쓰는 곳 | 방식 |
|---|---|---|
| 예외 주입 (결정적) | 배치 통합 테스트 | 테스트 설정에서 Writer·Client를 감싸 *k*번째 chunk(또는 *k*번째 요청)에서 예외를 던진다. 운영 코드에 테스트용 분기를 넣지 않는다 |
| 프로세스 강제 종료 (실제) | 시연·교차 검증 | 적재 중 앱 프로세스를 강제 종료한다(Windows `taskkill /F /PID`, Linux `kill -9`). Batch 메타 테이블의 커밋 수로 중간 지점인지 확인한 뒤 종료한다 |
| 외부 장애 | 공고·AI | I0490: `MockRestServiceServer`로 오류 코드·지연 응답. LLM: 가짜 구현으로 타임아웃·스키마 위반 응답. 시연에서는 잘못된 키나 접근 불가 URL로 설정을 바꾼다 |
| DB 장애 | 시연 | 적재 중 DB 컨테이너를 멈췄다가 다시 띄운다 |

## 2. 시나리오

"단계"는 이 시나리오를 테스트로 만드는 작업이다. ⑪ = 3-3 장애 복구(12-17), STEP 4 = 찬솔 개인 개발(공고·AI).

### 2.1 거래 적재 (`fileScanJob`, `transactionIngestJob`)

| ID | 상황 (주입) | 기대 결과 | 확인 | 단계 |
|---|---|---|---|---|
| RC-01 | loadStep 중간에 강제 종료 → 같은 `fileId`로 재시작 | 실패한 chunk부터 이어서 처리. 결과 스냅샷이 기준 실행과 같다. 파일 상태 `PROCESSING`(종료 시점) → `FAILED` 표시 → 재시작 후 `COMPLETED` | 스냅샷 비교, 불변식 | ⑪ · 자동화 `IngestRecoveryTest`(chunk 2에서 실패시킨 뒤 실행·Step·파일을 실행 중으로 되돌려 강제 종료를 흉내 냄. 재시작 loadStep이 남은 5행만 읽음) |
| RC-02 | chunk 쓰기 도중 DB 예외 (거래 INSERT는 됐고 잔량 갱신 전) | chunk 전체가 롤백된다. 거래만 있고 잔량에 반영되지 않은 행 0 | 불변식(거래 합계 = 잔량) | ⑪ · 자동화 `IngestRecoveryTest`(잔량 UPSERT에서 트리거로 예외) |
| RC-03 | finalizeStep 실패 (archive 이동 실패) → 재시작 | loadStep은 다시 돌지 않고 finalizeStep만 실행. 거래 수 변화 0 | Step 실행 이력, 스냅샷 | ⑪ · 자동화 `IngestRecoveryTest`(완료 상태 갱신에서 트리거로 예외. 재시작 Step = finalizeStep만) |
| RC-04 | 재시작 대신 같은 파일을 처음부터 다시 실행 (운영 실수) | 파일 단위: `DUPLICATE_FILE`, 새 등록 0. 거래 단위 멱등으로도 재고 반영 0 | 스냅샷 변화 0 | ⑪ · 자동화 `IngestRecoveryTest`(같은 파일 재투입, 이름만 바꾼 재투입) |
| RC-05 | 적재 중 DB 컨테이너 중지 → 재기동 후 재시작 | Job `FAILED`, 재시작 결과가 RC-01과 같다 | 스냅샷 비교 | ⑪ · 자동화 `IngestRecoveryTest`(chunk 도중 `pg_terminate_backend`로 연결을 끊음. Batch가 UNKNOWN으로 남김 → 다음 적재가 FAILED로 정리하고 재시작). 컨테이너 중지는 시연에서 |
| RC-06 | 오류 행(미등록 코드) → 마스터 보정 → 재처리 (F02-06) | 재처리된 행 `REPROCESSED`, 재고 1회 반영. **재처리를 두 번 실행해도 1회** | 오류 상태, 불변식 | ⑪ · 자동화 `IngestRecoveryTest`(`IngestReprocessService`. 두 번 실행해도 1회, 이미 있는 거래면 중복으로 닫음, 재처리한 이동 출고·입고는 `transfer`에 반영) |
| RC-07 | `.done` 없이 CSV만 도착 → 나중에 `.done` 도착 | 첫 스캔: 처리하지 않음(등록 0). `.done` 도착 후 다음 스캔에서 정상 처리 | 파일 등록 수 | ⑪ · 자동화 `IngestRecoveryTest` |
| RC-08 | 지연 도착: seq 2보다 seq 3이 먼저 옴 | seq 3 정상 반영, `missing_seq` 기록 → seq 2 도착 후 반영되고 누락 해소 | `site_feed_status` | ⑩ · 자동화 `TransactionIngestJobTest`(지연 파일이 완료되면 순번 누락 해소) |
| RC-09 | 행 수·해시 불일치 파일 (전송 중 잘림) → 정상 파일 재전송 | 첫 파일 `REJECTED`, 재전송 파일 정상 처리 | 파일 상태 | ⑪ · 자동화 `IngestRecoveryTest`(재전송은 새 파일명. 같은 이름·다른 해시는 계약상 FILE_CONFLICT) |

**적재 복구 방식 (⑪, 2026-12-21)**
- 적재(`IngestService.runOnce`)는 advisory lock 안에서 돈다. 잠금을 잡은 뒤에도 실행 중으로 남은 Batch 실행은 끊긴 것이므로 `JobOperator.recover`로 FAILED, 처리 중(`PROCESSING`) 파일은 `FAILED`로 바꾼다(RC-01·05).
- 실패한 파일(`FAILED`)은 새 파일(`RECEIVED`)과 함께 생성 시각 순으로 같은 fileId로 다시 실행한다. 같은 JobInstance라 마지막으로 커밋한 chunk 다음부터 읽고, 끝난 Step은 다시 돌지 않는다. 같은 파일은 자동으로 3번까지만 실행한다.
- 롤백을 확인하지 못한 실행(UNKNOWN)은 재시작 전에 FAILED로 바꾼다. Spring Batch는 UNKNOWN에서 재시작을 거부하지만, 이 Job은 chunk 데이터와 읽은 위치가 같은 DB 트랜잭션이고 원장 INSERT가 멱등이라 안전하다(RC-05).
- 스캔은 적재를 기다리는 파일(`RECEIVED`·`PROCESSING`·`FAILED`, 같은 해시)을 중복으로 보고 옮기지 않는다. 옮기면 재시작이 읽을 파일이 없다.
- 오류 행 재처리(`IngestReprocessService`, F02-06)는 적재와 같은 LineMapper·검증기·`TxnWriter`로 OPEN 오류 행을 다시 쓴다. 반영된 행은 `REPROCESSED`, 아직 안 되는 행은 OPEN으로 두고 사유만 바꾼다(새 오류 행을 만들지 않음).

### 2.2 공고 수집 (`recallNoticeJob`)

| ID | 상황 (주입) | 기대 결과 | 확인 | 단계 |
|---|---|---|---|---|
| RC-11 | I0490이 오류 코드 반환 (INFO-300·500, ERROR-500 등) | fetchStep `FAILED`, 결과 코드·메시지 저장(키 마스킹). 공고 테이블 변화 0. 같은 `runDate`로 재시작하면 정상 수집 | Step 상태, 공고 수 | STEP 4 · 자동화 `RecallNoticeJobTest` |
| RC-12 | I0490 연결 실패·read timeout(30s 초과) | RC-11과 같다 | 같음 | STEP 4 · 자동화 `RecallNoticeJobTest` |
| RC-13 | I0490 INFO-200 (변경분 없음) | 정상 종료, 수집 0건. 실패로 처리하지 않는다 | Job `COMPLETED` | STEP 4 · 자동화 `RecallNoticeJobTest` |
| RC-14 | upsertStep 중 강제 종료 → 재시작 | 공고 행 증가 0(자연키). 내용이 바뀐 공고만 `last_changed_at` 갱신 | 공고 수·해시 | STEP 4 · 자동화 `RecallNoticeJobTest`(저장 중 DB 오류 주입. 수집·반영이 한 트랜잭션이라 전부 롤백) |
| RC-15 | 같은 날짜를 완료 후 다시 수집 | 공고 행 증가 0, 변경 없는 공고의 `last_changed_at` 그대로 | 스냅샷 변화 0 | STEP 4 · 자동화 `RecallNoticeJobTest` |
| RC-16 | 19시 전 실행으로 INFO-700 | 스케줄 이상으로 Step 실패 처리 + 운영 화면 표시(§8.5) | Step 상태 | STEP 4 · 자동화 `RecallNoticeJobTest` |
| RC-17 | pdfReportStep 실패 후 재실행 | 같은 날짜 보고서는 덮어써서 1개(`report` UNIQUE(type, date)) | 보고서 수 | STEP 4 |

### 2.3 AI (F06)

| ID | 상황 (주입) | 기대 결과 | 확인 | 단계 |
|---|---|---|---|---|
| RC-21 | AI-SUM 응답 30s 초과 | 그 공고만 `AI_FAILED`, 나머지 공고는 계속 처리(skip). Job `COMPLETED` | 공고 상태 | STEP 4 · 자동화 `RecallNoticeJobTest` |
| RC-22 | AI-SUM 응답이 JSON 스키마 위반 | RC-21과 같다. 잘못된 응답은 저장하지 않는다 | 요약 저장 0 | STEP 4 · 자동화 `RecallNoticeJobTest` |
| RC-23 | 같은 공고가 3회 연속 `AI_FAILED` | `MANUAL_REQUIRED`로 전이, 다음 실행부터 AI 호출 대상에서 빠짐. 수동 검색으로 후보 추가 가능(F06-05) | 상태 전이, 호출 수 | STEP 4 · 자동화 `RecallNoticeJobTest` |
| RC-24 | AI-MATCH가 Tool 결과에 없는 itemCode 반환 (환각) | 1회 재요청 → 또 실패하면 `AI_FAILED`. 후보 저장 0 | 후보 수 | STEP 4 · 자동화 `SpringAiNoticeMatcherTest`(재요청 후 실패), `RecallNoticeJobTest`(후보 0, 3회 후 `MANUAL_REQUIRED`) |
| RC-25 | LLM 키 만료·한도 초과 (401·429) | 해당 실행의 AI 대상 공고 전부 `AI_FAILED`, Job은 완료. 키를 바꾸고(설정만) 다음 실행에서 재시도 | 공고 상태 | STEP 4 |
| RC-26 | `safeoo.ai.enabled=false` | LLM 호출 0. 공고 → 수동 후보 → 회수 등록까지 가능(F06-05 인수 조건) | 호출 로그 0, 회수 등록 성공 | STEP 4 · 자동화 `RecallNoticeJobTest`(LLM 호출·로그 0, 규칙 후보 생성까지. 회수 등록은 F05-04 후) |

### 2.4 화면·API

| ID | 상황 | 기대 결과 | 확인 | 단계 |
|---|---|---|---|---|
| RC-31 | 다른 사용자가 먼저 상태를 바꾼 뒤 잘못된 상태 전이 요청 | 409 `INVALID_STATE`, 화면이 다시 조회해 현재 상태를 보여 준다. 데이터 변화 0 | API 테스트 | STEP 4 (각 기능 담당) |

## 3. 정해야 할 것

- **완료된 Job을 같은 날짜로 다시 돌리는 방법**: Spring Batch는 `COMPLETED` 인스턴스를 같은 파라미터로 다시 실행하지 않는다. 수동 재실행(F07-03, RC-15)용 식별 파라미터(예: 실행 시각)를 둘지 ⑨에서 윤수와 정한다. → `recallNoticeJob`은 정했다(2026-12-17): 완료된 날짜면 `RecallNoticeService`가 `rerunAt`을 더해 새 실행으로 돌리고, 실패한 날짜면 `runDate`만으로 재시작한다. 거래 적재 Job은 ⑨에서 정한다.
- **`FAILED` 파일의 표시 방법**: 강제 종료 시점에는 메타 테이블과 `ingest_file` 모두 `PROCESSING`으로 남는다. 앱 기동 시 남은 실행을 `FAILED`로 정리할지, 운영 화면에서 "중단됨"으로 표시할지 ⑨·⑪에서 정한다.
- **스냅샷 비교 SQL**: DB가 정해진 뒤(PR #6, DEC-019) ⑪에서 실제 SQL로 쓴다.
