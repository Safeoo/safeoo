# Safeoo(세이푸) 프로젝트 명세서 (PROJECT_SPEC)

> **문서 지위**: 단일 원본 명세(SSOT). `docs/USE_CASE_DIAGRAM.md`는 이 문서에서 파생되며, 충돌 시 이 문서가 우선한다. 진행 순서·담당·검수는 `docs/TEAM_PLAN.md`가 다룬다.
> **버전**: v0.3 (2026-12-11) · **작성**: Claude Code 초안 → 팀 검토·확정(작업 ①②③④)
> **결정 상태 표기**: `확정(팀)` · `확정(공식 자료)` · `설계 결정` · `가정` · `검증 필요`

---

## 1. 개요

### 1.1 목적과 문제
- **목적**: 사업장별로 분산된 생산·입출고·납품 데이터를 본사 중앙 DB로 통합하고, 재고 정합성 관리와 생산·유통 이력 추적을 통해 위해식품 회수 업무를 지원한다.
- **문제(가정 기업 A사)**: 사업장마다 독립 시스템을 운영하여 본사에서 통합 재고·유통 이력을 조회하기 어렵고, 재고 불일치·소비기한 임박·회수 대상 LOT/납품처 파악이 늦다.
- **기대 효과**: 회수 공고 발생 시 관련 자사 제품·원재료 후보 → LOT → 재고·납품처까지 한 흐름으로 확인. 배치 기반 증분 적재로 최신성·정합성을 수치로 확인.

### 1.2 기업 가정 (`가정`, 실제 기업 아님)

| 항목 | 값 |
|---|---|
| 기업 | 중견 식품 제조기업 A사 (가상) |
| 사업장 | 제조공장 5 (`F01`~`F05`), 물류센터 20 (`D01`~`D20`) |
| 외부 납품처 | 500 (`C0001`~`C0500`), 로그인 사용자 아님 |
| 관리 품목 | 1,000종 = 완제품 400 + 원재료 600 (DEC-009) |
| 원재료 공급사 | 80 (가상, 공고 연결용 일부는 실제 공고의 업체명 사용 – 4.4 정책 참조) |
| 사용자 | 본사 재고관리 담당자, 품질관리 담당자, 시스템 관리자 |

### 1.3 범위

| 구분 | 내용 |
|---|---|
| 개발 대상 | 본사 통합 시스템(웹+API), Spring Batch 적재·정합성·공고 수집 배치, 재고·LOT·회수 관리, 식약처 I0490 연동, AI 위험 분석(Spring AI), PDF 브리핑, 운영 모니터링, Python 가상 데이터 Simulator |
| 제외 | 실제 공장/물류 ERP·WMS, 납품처 판매 시스템, 물리적 회수 작업, 외부 납품처 잔여 재고 추적(데이터 미제공 가정), 실제 출고 차단(모의 연동만), 클라우드 배포·비용 발생 작업 |

---

## 2. 필수 요건

핵심 기술: **Spring Batch**(주기 수집·가공 저장·AI 요약·PDF 생성·스케줄러를 모두 구현), **Spring AI**(LLM 연동과 Tool Calling, Planner 제외). 프론트는 Vue 3 + Vite. DEC-001~003, DEC-005.

| ID | 요건 | 대응 기능 | 비고 |
|---|---|---|---|
| R-01 | Spring Batch 핵심 기능 전부 구현 | R-03~R-07 | 축소 불가 |
| R-02 | 기술 적용이 드러나는 소스 구조 | §11 패키지(`config`·`tasklet`·`scheduler`·`pdf`·`ai`·`domain`·`dao`) | 패키지 구조 캡처 |
| R-03 | 주기 수집 Job | F02-01, F05-01 | `transactionIngestJob`(사업장 CSV), `recallNoticeJob`(I0490) |
| R-04 | 가공(정제·구조화) 후 DB 저장 | F02-02, F02-03, F05-01 | 표준화 Processor, 공고 필드 정제(Jsoup), MyBatis 저장 |
| R-05 | 생성형 AI 요약, 실패 처리, 결과 DB 저장 | F06-01 | 실패 시 `AI_FAILED` 후 다음 실행 재시도 |
| R-06 | AI 결과 PDF 자동 생성 | F09-01 | Openhtmltopdf 일일 위험 브리핑 |
| R-07 | 사용자 요청 없이 정해진 주기 실행 | F02-08 | Spring Scheduler(cron 설정값) |
| R-08 | 고찰 보고서 (SHOULD) | 발표·제출 | 배치 장단점, 데이터 품질→AI 결과 영향, 운영 개선 |
| R-09 | 서비스 안의 AI 기능 (필수) | F06-01, F06-02 | 개발 도구(Claude 등)로 코드를 쓴 것은 근거가 아니다 |
| R-10 | AI 관련 주요 코드 캡처 | F06 | 위치 목록 §10.6 |
| R-11 | 생성형 AI 활용 논리·프롬프트 캡처 | F06-06, F01-07 | `prompts/` 버전 관리, `ai_call_log`, 데이터 생성 프롬프트 보존 |
| R-12 | 발표 자료에 AI 구현·프롬프트 포함 | 발표·제출 | 발표 자료에 AI 섹션 고정 |
| R-13 | 제출: 소스·데이터셋·PDF·README, AI 코드·프롬프트 | 발표·제출 | 제출 형식(파일명·채널) 검증 필요 |
| R-14 | Spring AI 구조: Client·Tool·Prompt 분리, Tool 결과 기반 응답 | F06-02, F06-03 | Tool/Service/Dao 분리, 단일·다중 Tool 연쇄 |

---

## 3. 사용자·권한

### 3.1 액터

| 액터 | 유형 | 설명 |
|---|---|---|
| 재고관리 담당자 (`INVENTORY_MANAGER`) | 사용자 | 재고·변동·소비기한·이동 불일치 확인, LOT 추적 조회 |
| 품질관리 담당자 (`QUALITY_MANAGER`) | 사용자 | 공고 조회, AI 후보 검토, LOT 추적, 회수 건 관리, 보고서 열람 |
| 시스템 관리자 (`ADMIN`) | 사용자 | 역할별로 허용된 업무 화면 조회, 배치·파일·오류 모니터링, 수동 실행·재처리 |
| 가상 사업장 시스템 | 외부 시스템 | Python Simulator가 모사. 거래 CSV 제공, 출고 차단 요청 수신·ACK 반환 |
| 식약처 Open API (I0490) | 외부 시스템 | 회수·판매중지 공고 제공 |
| LLM 제공자 | 외부 시스템 | Spring AI를 통해 호출되는 생성형 AI API |

- Spring Batch, Scheduler, DB, AI 모듈은 시스템 **내부** 구성요소다. 시간 기반 자동 실행은 유스케이스가 아닌 시스템 흐름(SF-01~03, §6.4)으로 기술한다.
- Simulator는 개발 범위지만 본사 시스템 관점에서는 외부 데이터 공급자다.
- 외부 납품처는 액터가 아니다(데이터 대상).

### 3.2 역할별 접근 범위 (`설계 결정`, DEC-011)

| 기능 영역 | INVENTORY_MANAGER | QUALITY_MANAGER | ADMIN |
|---|---|---|---|
| F03-01/02 통합·LOT별 재고 조회 | R | R | R |
| F03-03 소비기한 임박 조회 | R | - | R |
| F03-04 재고 변동 이력 조회 | R | - | - |
| F03-05 이동 불일치 조회 | R | - | R |
| F03-06 데이터 최신성 조회 | R | R | R |
| F04 LOT·납품 추적 | R | R | R |
| F05 공고 조회 | - | R | R |
| F05 회수 건 목록·상세 조회 | - | R | R |
| F05 회수 건 등록·LOT 확정·회수량 저장·상태 변경·차단 요청 | - | RW | - |
| F06 후보·근거 조회 | - | R | R |
| F06 후보 채택·기각·수동 추가·AI 분석 요청 | - | RW | - |
| F07 대시보드 (§9.1) | R(재고 요약·임박·불일치) | R(재고 요약·신규 공고·검토 대기) | R(카드 5개) |
| F07 배치 모니터링·수동 실행·재처리 | - | - | RW |
| F09 보고서 | - | R | R |

---

## 4. 기능 요구사항 및 인수 조건(AC)

우선순위: MUST(필수 요건·핵심 흐름) / SHOULD(일정 여유 시, 축소 1순위) / COULD(후속) / 제외.
AC 표기: **G**iven / **W**hen / **T**hen.

### F01 데이터 시뮬레이터 (Python)

| ID | 세부 기능 | 우선 | 선행 | 인수 조건 |
|---|---|---|---|---|
| F01-01 | 마스터(사업장·품목·BOM·공급사·납품처) 및 seed SQL 생성 | MUST | - | G seed=42 W 2회 생성 T 두 결과 파일 해시 동일. 품목 1,000·사업장 25·납품처 500 |
| F01-02 | 초기 1년치 거래 CSV 생성 (기준 시점 T0=2025-12-01 00:00 KST, 기초재고 0) | MUST | F01-01 | 생성 거래를 순서대로 합산하면 모든 (사업장, LOT) 잔량 ≥ 0. 모든 TRANSFER_OUT은 동일 shipment_no의 TRANSFER_IN을 가짐(이상 시나리오 제외) |
| F01-03 | 증분 tick 생성 (마지막 상태 이어서 생성) | MUST | F01-02 | 상태 파일에서 재개, LOT·잔량 연속성 유지. 1 tick = 사업장별 파일 1개 이하 |
| F01-04 | 전달 완료 규칙 준수 (`.tmp` 작성 → rename → `.done` 작성) | MUST | F01-01 | `.done` 없는 CSV는 배치가 읽지 않음(F02-01과 연동) |
| F01-05 | 이상 시나리오 주입 플래그: 중복 파일, 중복 거래, seq 누락, 지연 도착, 잘못된 값, 이동 수량 불일치, 거래량 급증(×10) | MUST(급증은 SHOULD) | F01-03 | 시나리오별 기대 결과표(§12.3)와 실제 배치 결과 일치 |
| F01-06 | 회수 공고 연결 가상 품목·이력 생성 (정상 일치/유사 표기/불일치) + 정답 라벨 | MUST | F01-01, F05-01 fixture | 연결 공고 30건 이상, 라벨 파일에 공고별 정답 품목 또는 "없음" |
| F01-07 | 생성형 AI로 유사 표기 변형 생성(오프라인 1회, 결과 고정 저장, 프롬프트 보존) | SHOULD | F01-06 | 프롬프트·출력 파일이 저장소에 존재, 런타임 생성 없음 |
| F01-08 | 출고 차단 요청 수신(outbox 읽기) 및 ACK CSV 반환 | SHOULD | F05-06 | 요청 파일 1건당 ACK 1건 |

### F02 데이터 통합 (Spring Batch)

| ID | 세부 기능 | 우선 | 선행 | 인수 조건 |
|---|---|---|---|---|
| F02-01 | 파일 감지·등록: `inbox/{site}/`에서 `.done` 있는 CSV만 등록, 파일 단위 멱등 | MUST | F01-04 | G 동일 파일명·동일 sha256 재전달 W 스캔 T `ingest_file` 신규 행 0, 상태 `DUPLICATE_FILE` 로그. 동일 파일명·다른 해시 → `REJECTED`(FILE_CONFLICT) |
| F02-02 | 검증·표준화(단위 대소문자·공백 정리, 날짜 ISO-8601+09:00, 코드 존재, 수량>0) | MUST | F02-01 | 잘못된 행은 `ingest_error`에 행 번호·원문·오류코드 저장, 정상 행은 계속 처리 |
| F02-03 | 거래 적재: (site_code, source_txn_id) 멱등 | MUST | F02-02 | G 이미 적재된 거래 ID 재수신(내용 동일) W 적재 T 재고 반영 1회, `dup_rows`+1. 내용 다르면 `TXN_CONFLICT` 오류 격리 |
| F02-04 | 재고 집계 반영 (거래 INSERT 성공 시에만 같은 트랜잭션에서 `inventory_balance` 갱신) | MUST | F02-03 | 적재 후 `SUM(txn 증감) = balance` (사업장·LOT 단위) 불일치 0건 |
| F02-05 | 오류 격리: 음수 재고·미등록 코드·형식 오류·충돌 | MUST | F02-02 | 오류 행은 재고 미반영, 파일 상태 `COMPLETED_WITH_ERRORS` |
| F02-06 | 오류 행 재처리 (마스터 보정 후 OPEN 오류 재적용) | SHOULD | F02-05 | 재처리 성공 행 `REPROCESSED`, 재고 1회 반영 |
| F02-07 | 배치 재시작: 실패 Job을 같은 파라미터로 재시작 시 실패 chunk부터 | MUST | F02-03 | G 적재 중 강제 종료 W 재시작 T 최종 거래 수·재고가 무중단 실행 결과와 동일 |
| F02-08 | 스케줄 자동 실행 (적재 주기: 운영 가정 10분 / 데모 1분, 설정값) | MUST | F02-01 | 사용자 요청 없이 주기 실행 로그 존재 |

### F03 재고 관리

| ID | 세부 기능 | 우선 | 선행 | 인수 조건 |
|---|---|---|---|---|
| F03-01 | 통합 재고 조회 (전체/사업장/품목별 합계, 페이지) | MUST | F02-04 | 필터 조합 결과가 balance 합계와 일치 |
| F03-02 | LOT별 재고 조회 (제조일·소비기한 포함) | MUST | F02-04 | 잔량 0 LOT는 기본 숨김, 옵션으로 표시 |
| F03-03 | 소비기한 임박 재고 (기준일+N일, 기본 N=30) | MUST | F03-02 | 기준일 이전 만료 LOT은 "만료"로 별도 표시 |
| F03-04 | 재고 변동 이력 (LOT/사업장/기간) | MUST | F02-03 | 이력 누적합 = 현재 잔량 |
| F03-05 | 이동 불일치 탐지·조회 (`OVERDUE` 48h, `MISMATCH` 수량 차이) | MUST | F02-08 | 시나리오 "이동 수량 불일치" 주입 건이 모두 MISMATCH로 조회 |
| F03-06 | 데이터 최신성 표시 (사업장별 최종 파일·거래 시각, 미수신 사업장, seq 누락) | MUST | F02-01 | 기대 주기×2 초과 미수신 사업장은 `STALE` 표시 |

### F04 생산·유통 추적

| ID | 세부 기능 | 우선 | 선행 | 인수 조건 |
|---|---|---|---|---|
| F04-01 | 역추적: 완제품 LOT → 투입 원재료 LOT → 공급사·입고 이력 | MUST | F02-03 | 생산 거래의 production_no로 연결된 모든 원재료 LOT 반환 |
| F04-02 | 정추적: 원재료 LOT → 완제품 LOT → 사업장 이동 → 납품처 | MUST | F04-01 | 결과의 납품 수량 합 = 해당 LOT의 DELIVERY 합 − RETURN 합 |
| F04-03 | 납품처별 출고·반품 이력 | MUST | F02-03 | 기간·납품처 필터 |

### F05 위해식품 회수 관리

| ID | 세부 기능 | 우선 | 선행 | 인수 조건 |
|---|---|---|---|---|
| F05-01 | I0490 공고 수집 배치 (CHNG_DT 증분, 1,000건 페이지, 신규/변경 식별) | MUST | - | 동일 공고 재수집 시 행 증가 0, 내용 해시 변경 시 `last_changed_at` 갱신 |
| F05-02 | 공고 목록·상세 (AI 요약·매칭 상태 포함) | MUST | F05-01 | 매칭 상태 필터 동작 |
| F05-03 | 규칙 매칭: 바코드 → 품목제조보고번호 순 정확 일치 | MUST | F05-01 | 정답 라벨의 식별자 일치 사례 100% 매칭 |
| F05-04 | 회수 건 등록 (승인된 후보 기반, 품질관리 담당자만) | MUST | F06-04 | 후보 `ACCEPTED` 없으면 등록 불가(409) |
| F05-05 | 회수 대상 LOT·사업장 재고·납품처 추출 (백엔드 계산) | MUST | F04-02 | 공고 제조일/소비기한이 있으면 해당 LOT만 기본 선택, 없으면 전체 후보 제시 후 담당자 확정 |
| F05-06 | 출고 차단 요청 모의 연동 (outbox 파일 → Simulator ACK) | SHOULD | F05-05 | 상태 REQUESTED→SENT→ACKED, 실패 시 FAILED 재전송 |
| F05-07 | 회수 진행 상태·확인 회수량 관리 | MUST(상태) / SHOULD(수량) | F05-04 | 미확인 외부 재고는 "미확인"으로 표시, 확정 수량처럼 표시 금지 |

### F06 AI 위험 분석 (Spring AI)

| ID | 세부 기능 | 우선 | 선행 | 인수 조건 |
|---|---|---|---|---|
| F06-01 | 공고 AI 요약(배치): 위해 유형·핵심 식별자·요약문 JSON | MUST | F05-01 | 스키마 검증 통과 시 저장, 실패/타임아웃 시 `AI_FAILED`, 다음 실행 재시도(최대 3회) |
| F06-02 | AI 후보 매칭: 규칙 미매칭 공고에 대해 Tool(`searchProducts`, `searchMaterials`, `getPurchaseHistory`)로 후보 수집 후 후보·근거·신뢰도 제시 | MUST | F06-01, F05-03 | 응답의 모든 target_id가 Tool 결과에 존재(환각 ID 0건, 서버 검증). 후보는 `PENDING`으로만 저장 |
| F06-03 | AI 영향 분석(요청형): 다중 Tool 연쇄(후보→LOT→재고→납품)로 근거 요약 | SHOULD | F06-02, F04-02 | 수치는 Tool 결과 값만 인용(검증: 응답 수치 ⊂ Tool 결과) |
| F06-04 | 담당자 검토: 후보 채택/기각 + 코멘트 | MUST | F06-02 | AI는 상태를 ACCEPTED로 바꿀 수 없음(권한 테스트) |
| F06-05 | AI 실패 대체: 품목 수동 검색으로 후보 직접 추가 | MUST | F06-02 | LLM 비활성 설정에서도 공고→후보→회수 등록 가능 |
| F06-06 | 프롬프트·호출 로그 보존 (`prompts/` 버전, `ai_call_log`, 비밀값 마스킹) | MUST | F06-01 | 로그에 API 키 문자열 0건 |

### F07 통합 운영 관리

| ID | 세부 기능 | 우선 | 선행 | 인수 조건 |
|---|---|---|---|---|
| F07-01 | 대시보드: 재고 요약, 임박·불일치 건수, 신규 공고·검토 대기, 최신성 | MUST | F03, F05 | 각 카드 수치 = 상세 화면 건수 |
| F07-02 | 배치 실행 이력·처리량·오류 (Spring Batch 메타 + ingest_file) | MUST | F02 | 최근 실행 목록, 실패 원인 메시지 표시 |
| F07-03 | 수동 실행·재처리 (ADMIN) | SHOULD | F07-02 | 실행 중 동일 Job 재요청 시 409 |
| F07-04 | 장애 알림 (외부 메신저) | COULD | F07-02 | 이번 범위 제외, 대시보드 배지로 대체 |

### F08 인증 및 권한

| ID | 세부 기능 | 우선 | 선행 | 인수 조건 |
|---|---|---|---|---|
| F08-01 | 로그인/로그아웃 (세션, seed 계정 3종) | MUST | - | 미인증 API 호출 401 |
| F08-02 | 역할 기반 접근 제어 (§3.2) | MUST | F08-01 | 권한 없는 호출 403, 매트릭스 전 항목 테스트 |
| F08-03 | 사용자 관리 화면 | COULD | F08-01 | 제외(앱 시작 시 데모 계정 seed, 비밀번호는 `.env`의 `DEMO_USER_PASSWORD`) |

### F09 위험 브리핑 보고서 (R-06)

| ID | 세부 기능 | 우선 | 선행 | 인수 조건 |
|---|---|---|---|---|
| F09-01 | 일일 위험 브리핑 PDF 자동 생성: 수집 요약, 신규/변경 공고 AI 요약, 매칭 후보·검토 상태, 채택 후보의 영향 LOT·재고·납품 요약, 데이터 최신성 | MUST | F06-01 | 스케줄 실행 후 PDF 생성, 한글 깨짐 없음, AI 실패 공고는 "요약 실패-원문 참조" 표기 |
| F09-02 | 보고서 목록·다운로드 | MUST | F09-01 | QUALITY_MANAGER·ADMIN만 다운로드 |

---

## 5. 비기능 요구사항

> 아래 수치는 **잠정 목표(가정)**이며 달성 성과가 아니다. Baseline 측정(⑫ 3-4) 후 조정한다. 측정 환경: 개발 노트북 1대, Docker PostgreSQL 18, 기본 규모 데이터.

| ID | 영역 | 요구사항 | 잠정 목표 | 측정 방법 |
|---|---|---|---|---|
| NFR-PERF-01 | 성능 | 초기 적재 처리량 | 기본 규모 100만 행 ≤ 30분 | Job 실행 시간, rows/s |
| NFR-PERF-02 | 성능 | 증분 처리 | 1만 행 파일 ≤ 2분 | 동일 |
| NFR-PERF-03 | 성능 | 주요 조회 API p95 (재고·추적) | ≤ 1초 (배치 미실행), ≤ 2초 (배치 실행 중) | 간단 부하 스크립트(k6 또는 Python) 100회 |
| NFR-INT-01 | 정합성 | 재처리·재전송·재시작 후 중복 반영 0 | 0건 | 검증 SQL(§12.2) |
| NFR-INT-02 | 정합성 | 거래 합계 = 재고 잔량 | 불일치 0건 | 검증 SQL |
| NFR-INT-03 | 정합성 | LOT 추적 완전성 | 생산 거래 대비 genealogy 누락 0 | 검증 SQL |
| NFR-REC-01 | 장애 복구 | 배치 강제 종료 후 재시작 | 결과 동일 | 장애 테스트 |
| NFR-OPS-01 | 운영성 | 파일·Job 상태, 실패 원인, 최신성 화면 확인 | SCR-10 | 시연 |
| NFR-SEC-01 | 보안 | 비밀값은 환경변수/.env(미커밋), BCrypt 비밀번호, DB 계정 최소 권한, 로그 마스킹 | 저장소 비밀값 0건 | grep 점검 |
| NFR-AI-01 | AI | 후보 Recall@5(유사 표기 사례), 불일치 사례 오탐률, 환각 ID | Recall@5 ≥ 0.8, 오탐 ≤ 0.2, 환각 0 (잠정) | §12.4 평가 |
| NFR-AI-02 | AI | 불확실성 표시·담당자 승인 | 모든 AI 결과에 신뢰도·"AI 제안" 라벨 | 화면 점검 |

---

## 6. 유스케이스

### 6.1 액터-유스케이스-기능 매핑

| UC ID | 유스케이스 | 주 액터 | 보조 액터 | 기능 ID | 관계 |
|---|---|---|---|---|---|
| UC-01 | 로그인·로그아웃 | 3개 역할 | - | F08-01, F08-02 | - |
| UC-02 | 통합 재고 조회 | 재고관리, 품질관리, 관리자 | - | F03-01, F03-02, F03-06 | - |
| UC-03 | 소비기한 임박 재고 확인 | 재고관리, 관리자(읽기 전용) | - | F03-03 | - |
| UC-04 | 재고 변동·이동 불일치 확인 | 변동 이력: 재고관리 / 이동 불일치: 재고관리, 관리자(읽기 전용) | - | F03-04, F03-05 | - |
| UC-05 | LOT 생산·유통 및 납품 추적 | 재고관리, 품질관리, 관리자(읽기 전용) | - | F04-01~03 | - |
| UC-06 | 회수 공고·후보 정보 조회 | 품질관리, 관리자(읽기 전용) | - | F05-02, F06-01 | - |
| UC-07 | 위험 후보 검토 | 품질관리 | - | F05-03, F06-02, F06-04, F06-05 | UC-06 «include» |
| UC-08 | AI 영향 분석 요청 | 품질관리 | LLM 제공자 | F06-03 | UC-07 «extend» (근거가 부족할 때) |
| UC-09 | 회수 건 조회·등록·관리 | 조회: 품질관리, 관리자(읽기 전용) / 등록·관리: 품질관리 | - | F05-04, F05-05, F05-07 | UC-05 «include» |
| UC-10 | 출고 차단 요청 | 품질관리 | 가상 사업장 시스템 | F05-06, F01-08 | UC-09 «extend» (출고 중인 대상 LOT 존재 시) |
| UC-11 | 위험 브리핑 보고서 열람 | 품질관리, 관리자 | - | F09-02 | - |
| UC-12 | 대시보드 조회·배치 모니터링 | 대시보드: 세 역할(§9.1 카드 권한 적용) / 배치 모니터링: 관리자 | - | F07-01, F07-02 | - |
| UC-13 | 배치 수동 실행·오류 재처리 | 관리자 | - | F07-03, F02-06 | - |
| UC-14 | 사업장 거래 데이터 제공 | 가상 사업장 시스템 | - | F01-01~05, F02-01~05, F02-07, F02-08, F03-05 | 시스템 흐름 SF-01로 상세 |
| UC-15 | 회수 공고 제공 | 식약처 Open API | LLM 제공자 | F05-01, F05-03, F06-01, F06-02, F06-06, F09-01 | 시스템 흐름 SF-02로 상세 |

- UC-01은 로그인 성공 시 대시보드로 이동한다. 로그아웃 또는 세션 만료 시 로그인 화면으로 이동한다.
- UC-12의 대시보드는 카드 권한에 따라 초기 필터를 적용한 상세 목록으로 연결한다. 운영 화면은 관리자만 접근한다. Job 이력 → 관련 파일 → 오류 행 순서로 확인하고, 관리자 수동 실행·재처리(UC-13) 후 결과를 확인한다.

다이어그램은 `docs/USE_CASE_DIAGRAM.md` 참조(이 표에서 파생).

### 6.2 핵심 시나리오 – UC-07 위험 후보 검토
- **사전 조건**: 품질관리 담당자 로그인, SF-02로 공고 수집·요약 완료.
- **정상 흐름**: ① 공고 목록에서 `AI_CANDIDATES` 공고 선택 ② 공고 원문·AI 요약·후보 목록(대상, 방법 RULE/AI, 신뢰도, 근거) 확인 ③ 후보별 [LOT 추적 보기]로 영향 확인(UC-05) 후 같은 후보로 복귀 ④ 채택/기각 및 코멘트 저장 ⑤ 채택 시 [회수 건 등록] 활성화.
- **예외**: E1 AI 실패(`AI_FAILED`) → 상단 경고 + 수동 품목 검색으로 후보 추가(F06-05). E2 후보 없음(`NO_MATCH`) → "관련 자사 품목 없음(AI 판단)" 표시, 담당자가 수동 검색 가능. E3 이미 검토된 후보 재검토 → `409 INVALID_STATE`, 공고 상세에서 후보 목록을 다시 조회하고 가능한 작업을 갱신.

### 6.3 핵심 시나리오 – UC-09 회수 건 등록·관리
- **조회**: 품질관리 담당자와 시스템 관리자가 회수 건 목록·상세를 조회한다. 관리자는 읽기 전용이다.
- **등록·관리 흐름(품질관리 담당자)**: ① 채택 후보로 회수 건 생성 후 생성된 회수 건 상세로 이동 ② 시스템이 대상 LOT(완제품 또는 원재료→정추적 완제품) 추출, 공고 제조일/소비기한으로 기본 선택 ③ 담당자가 LOT 범위 확정 ④ 사업장 재고·납품처별 출고 수량 표시 ⑤ 상태 `REGISTERED → IN_PROGRESS`, 필요 시 차단 요청(UC-10) ⑥ 납품처별 확인 회수량 입력 ⑦ `COMPLETED`.
- **예외**: E1 LOT 0건 → 등록 유지, "추적 결과 없음" 기록. E2 잘못된 상태 전이 → `409 INVALID_STATE`, 회수 건 상세를 다시 조회하고 가능한 전이를 갱신. E3 차단 ACK 미수신(설정 시간 초과) → `FAILED`, 재전송 버튼. E4 채택 후보 부족으로 등록 실패 → `409 INVALID_STATE`, 공고 상세에서 후보 목록을 다시 조회하고 등록 가능 여부를 갱신.

### 6.4 시스템 흐름 (내부 자동화, 유스케이스 아님)
- **SF-01 거래 적재**: Scheduler → `transactionIngestJob`(파일별 1 JobInstance) → `reconciliationJob`.
- **SF-02 공고 처리**: Scheduler(매일 19:30, I0490 당일 변경분은 19시 이후 조회 가능 – INFO-700) → `recallNoticeJob`: fetch → upsert → ruleMatch → aiSummary → aiMatch → pdfReport.
- **SF-03 차단 요청 ACK 수집**: Scheduler → outbox/ACK 파일 처리(SHOULD).

---

## 7. 비즈니스 정책

### 7.1 거래 유형과 재고 증감 (`설계 결정`, DEC-012)

| txn_type | 발생 사업장 | 대상 | 증감 | 필수 참조 |
|---|---|---|---|---|
| MATERIAL_RECEIPT | 공장 | 원재료 LOT | + | counterparty=공급사, mfg/expiry 필수 |
| PRODUCTION_CONSUME | 공장 | 원재료 LOT | − | ref_no=production_no |
| PRODUCTION_OUTPUT | 공장 | 완제품 LOT | + | ref_no=production_no, mfg/expiry 필수 |
| TRANSFER_OUT | 공장/물류 | 완제품 LOT | − | ref_no=shipment_no, counterparty=도착 사업장 |
| TRANSFER_IN | 공장/물류 | 완제품 LOT | + | ref_no=shipment_no, counterparty=출발 사업장 |
| DELIVERY | 물류(공장 직납 허용) | 완제품 LOT | − | counterparty=납품처 |
| RETURN | 물류 | 완제품 LOT | + | counterparty=납품처, ref_no=원 납품 txn_id |
| DISPOSAL | 공장/물류 | 모든 LOT | − | - |

- 지원하지 않는 거래(재고 실사 조정, 원재료 사업장 간 이동, 분할 포장 등)는 범위 제외. 수신 시 `UNSUPPORTED_TYPE` 오류.
- **정정 정책**: 거래 수정·삭제는 없다. 정정은 상쇄 거래(반대 방향) + 신규 거래로 표현한다. 같은 거래 ID로 내용이 다른 재전송은 `TXN_CONFLICT`.
- **거래 ID 유일성 범위**: `(site_code, source_txn_id)`. 사업장 시스템이 부여. 형식(§8.2)에 사업장 코드가 들어가므로 RETURN의 `ref_no`(원 납품 txn_id)만으로 원 거래를 특정할 수 있다.
- **LOT 날짜**: MATERIAL_RECEIPT·PRODUCTION_OUTPUT은 같은 LOT가 이미 있어도 mfg/expiry를 항상 보낸다. 기존 LOT와 다르거나 expiry < mfg이면 `LOT_DATE_MISMATCH`.
- **음수 재고**: 허용하지 않는다. 적용 시 잔량 < 0이면 행을 `NEGATIVE_STOCK` 격리, 이후 재처리(늦게 도착한 선행 거래 대비).
- **늦게 도착한 거래**: occurred_at과 무관하게 수신 순서로 반영(잔량은 합계라 순서 무관). 이력 화면은 occurred_at 기준 정렬.
- **단위**: 완제품 `EA`, 원재료 `KG` 또는 `EA`(품목 마스터 기준). 수량 DECIMAL(15,3): 소수 셋째 자리까지, `EA`는 정수만. 단위가 마스터와 다르면 `UNIT_MISMATCH`.
- **기준 시각**: 모든 시각은 KST(+09:00). DB `TIMESTAMP`(타임존 없음)는 KST로 저장.

### 7.2 이동 정합성
- shipment_no로 TRANSFER_OUT과 TRANSFER_IN을 매칭.
- 상태: `IN_TRANSIT` → `RECEIVED`(수량 일치) | `MISMATCH`(수량 불일치) ; `IN_TRANSIT`이 out_at + 48h 초과 시 `OVERDUE` → 이후 IN 도착 시 RECEIVED/MISMATCH. (48h: `가정`)
- IN이 OUT보다 먼저 도착하면 `IN_BEFORE_OUT`으로 보류 후 다음 정합성 실행에서 매칭.

### 7.3 파일 상태 전이 (`ingest_file.status`)
`RECEIVED` → `PROCESSING` → `COMPLETED` | `COMPLETED_WITH_ERRORS` | `FAILED`(재시작 시 `PROCESSING`) ; 등록 단계 거부 `REJECTED`(파일 단위 오류 코드는 §8.2: 해시 충돌, 행 수·해시 불일치, 파일명·헤더 오류). 파일 seq 공백은 `site_feed_status.missing_seq`에 기록.

### 7.4 회수·AI 정책
- 제품 식별(어떤 자사 품목인가)과 회수 대상 제조분 식별(어떤 LOT인가)을 구분한다. 전자는 규칙/AI 후보 + 담당자 검토, 후자는 백엔드 계산 + 담당자 확정.
- 매칭 우선순위: ① 바코드 정확 일치 ② 품목제조보고번호 정확 일치 ③ AI 후보. ①②는 `RULE`로 표기되며 검토 시 기본 채택 제안(자동 확정 아님).
- 원재료 경로: 공고 제조업체 = 자사 원재료 공급사이고 제품명이 원재료와 유사하면 원재료 후보 → 정추적으로 완제품 LOT 산출.
- AI는 읽기 전용 Tool만 사용하며, 회수 확정·차단 실행·상태 변경 Tool은 제공하지 않는다. 수량 계산·LOT 관계는 백엔드 SQL 결과만 사용.
- 공고 상태(`match_status`): `UNPROCESSED` → `RULE_MATCHED` | `AI_CANDIDATES` | `NO_MATCH` | `AI_FAILED`(재시도 3회 후 `MANUAL_REQUIRED`).
- 공고 요약 상태(`ai_status`, F06-01): 없음(대기) → `SUCCESS` | `AI_FAILED`(`ai_retry` +1, 다음 실행에서 다시 요약) → 3번째 실패면 `MANUAL_REQUIRED`(더는 LLM을 부르지 않음). 공고 내용이 바뀌면(해시 변경) 요약·매칭 상태를 처음으로 되돌린다.
- 후보 상태: `PENDING` → `ACCEPTED` | `REJECTED` (사람만 전이).
- 회수 건 상태: `REGISTERED` → `IN_PROGRESS` → `COMPLETED`; `REGISTERED`/`IN_PROGRESS` → `CANCELLED`.
- 차단 요청 상태: `REQUESTED` → `SENT` → `ACKED` | `FAILED`(→ 재전송 시 `SENT`).
- 납품처 회수: 출고 수량(확정, 사내 데이터)과 확인 회수량(담당자 입력)만 표시. 납품처 잔여 재고는 "미확인".
- 공고와 연결된 가상 이력은 화면·PDF에 "가상 데이터(시연용)" 표기. 실제 업체의 거래 사실로 표현하지 않는다.

### 7.5 데이터 최신성
- 사업장별 `last_file_at`, `last_txn_at`, 기대 주기(운영 가정 1시간, 데모 5분). `now − last_file_at > 2×주기` → `STALE`.
- 화면 상단에 "원천 데이터 기준 시각(가장 오래된 사업장 기준)"과 "조회 시각"을 구분 표시. API 응답은 실시간이지만 원천은 배치 주기만큼 지연됨을 명시.

---

## 8. 데이터 설계

### 8.1 생성 규모 (`설계 결정`, DEC-009)

| 구분 | 규모 | 용도 |
|---|---|---|
| 기본(개발·시연) | 초기 1년 약 100만 거래 행, 활성 LOT 약 5만 | 기본 적재·기능 개발 |
| 증분(데모) | 5분 주기, 사업장별 50~300행 | 스케줄 시연 |
| 증분(운영 가정) | 1시간 주기, 일 약 3천 행 | 문서상 가정 |
| 부하 | 초기 500만 행(scale=5) | ⑭ 통합·성능 개선, 시간 부족 시 생략 |

- 분포: 품목 판매량 파레토(상위 20% 품목이 출고 70%), 요일·월 계절성 약하게, 원재료 소비기한 30~365일, 완제품 7~540일.

### 8.2 파일 계약 (CSV) – `설계 결정`(① 확정안, 예원·찬솔 검토)

**파일**
- 경로: `data/inbox/{SITE}/{SITE}_{yyyyMMddHHmmss}_{seq6}.csv` + 같은 이름의 `.done`
  - `yyyyMMddHHmmss`: 파일 생성 시각(KST)
  - `seq6`: 사업장별로 1부터 1씩 증가하는 6자리 번호(0으로 채움). 빠진 번호는 seq 누락으로 기록(`site_feed_status.missing_seq`)
- 작성 절차: `.csv.tmp` 작성 → rename `.csv` → `.done` 작성. 배치는 `.done` 존재 시에만 처리.
- `.done` 내용(JSON): `{"file":"F01_20261214093000_000123.csv","rows":245,"sha256":"..."}`
  - `rows`: 헤더를 뺀 데이터 행 수
  - `sha256`: CSV 파일 바이트 전체의 SHA-256, 소문자 16진수 64자
- 인코딩 UTF-8(BOM 없음), 구분자 `,`, RFC 4180 인용, 헤더 1행(아래 컬럼 순서 그대로), 줄바꿈 LF 또는 CRLF.
- 빈 칸(`,,`)은 값 없음.
- 처리 후 이동: `data/archive/{yyyyMMdd}/`, 거부 파일 `data/rejected/`.
- `data/inbox/{SITE}/ack/`(차단 요청 ACK)는 거래 파일 스캔 대상이 아니다.

**식별자 형식**

| 대상 | 형식 | 예 | 비고 |
|---|---|---|---|
| 사업장 | 공장 `F01`~`F05`, 물류센터 `D01`~`D20` | `F01`, `D12` | §1.2 |
| 납품처 | `C0001`~`C0500` | `C0042` | |
| 공급사 | `S001`~`S080` | `S017` | |
| 품목 | 완제품 `P0001`~`P0400`, 원재료 `M0001`~`M0600` | `P0123`, `M0412` | 첫 글자로 유형 구분 |
| LOT 번호 | `{품목코드}-{제조일 yyyyMMdd}-{순번 2자리}` | `P0123-20261214-01` | 품목코드가 들어가 전사 유일. DB 키는 `(item_id, lot_no)` 유지 |
| 거래 ID | `{사업장}-T{순번 9자리}` | `F01-T000000123` | 사업장별 증가, 전사 유일 |
| 생산 번호 | `PR-{공장}-{yyyyMMdd}-{순번 3자리}` | `PR-F01-20261214-003` | |
| 출고 번호 | `SH-{출발 사업장}-{yyyyMMdd}-{순번 4자리}` | `SH-F01-20261214-0007` | 출고 1건 = LOT 1개(④ `transfer` PK 결정에 맞춤) |

**컬럼** (헤더 순서)

| 컬럼 | 타입 | 필수 | 설명 |
|---|---|---|---|
| txn_id | string(40) | Y | 거래 ID 형식 |
| txn_type | enum | Y | §7.1 8종 |
| occurred_at | ISO-8601, `+09:00` 포함 | Y | 발생 시각. 예 `2026-12-14T09:30:00+09:00` |
| site_code | string | Y | 파일 사업장과 같아야 함 |
| item_type | PRODUCT/MATERIAL | Y | 품목 마스터와 같아야 함 |
| item_code | string(20) | Y | 품목 마스터 코드 |
| lot_no | string(40) | Y | LOT 번호 형식 |
| qty | decimal | Y | > 0, 소수 셋째 자리까지, `EA`는 정수. 증감 방향은 유형으로 결정 |
| unit | string | Y | `EA`/`KG` (대소문자 무관, 대문자로 표준화) |
| counterparty_type | SITE/CUSTOMER/SUPPLIER | 조건 | 아래 표 |
| counterparty_code | string(10) | 조건 | 아래 표 |
| ref_no | string(40) | 조건 | 아래 표 |
| mfg_date, expiry_date | yyyy-MM-dd | 조건 | 아래 표 |

**거래 유형별 조건부 컬럼** ("-"는 비워 둔다. 값이 있으면 `INVALID_FORMAT`)

| txn_type | 발생 사업장 | item_type | counterparty | ref_no | mfg/expiry |
|---|---|---|---|---|---|
| MATERIAL_RECEIPT | 공장 | MATERIAL | SUPPLIER / 공급사 | - | 필수 |
| PRODUCTION_CONSUME | 공장 | MATERIAL | - | 생산 번호 | - |
| PRODUCTION_OUTPUT | 공장 | PRODUCT | - | 생산 번호 | 필수 |
| TRANSFER_OUT | 공장/물류 | PRODUCT | SITE / 도착 사업장 | 출고 번호 | - |
| TRANSFER_IN | 공장/물류 | PRODUCT | SITE / 출발 사업장 | 출고 번호 | - |
| DELIVERY | 물류·공장 | PRODUCT | CUSTOMER / 납품처 | - | - |
| RETURN | 물류 | PRODUCT | CUSTOMER / 납품처 | 원 DELIVERY 거래 ID | - |
| DISPOSAL | 공장/물류 | 모두 | - | - | - |

**오류 코드**

| 단위 | 코드 | 조건 | 처리 |
|---|---|---|---|
| 파일 | `DUPLICATE_FILE` | 같은 파일명·같은 해시 재전달 | 등록하지 않고 로그만 |
| 파일 | `FILE_CONFLICT` | 같은 파일명·다른 해시 | `REJECTED` |
| 파일 | `FILE_NAME_INVALID` | 파일명 형식 오류, 폴더 사업장과 파일명 사업장 불일치 | `REJECTED` |
| 파일 | `ROW_COUNT_MISMATCH` | `.done`의 `rows` ≠ 실제 데이터 행 수 | `REJECTED` |
| 파일 | `HASH_MISMATCH` | `.done`의 `sha256` ≠ 실제 해시 | `REJECTED` |
| 파일 | `HEADER_INVALID` | 헤더가 컬럼 순서와 다름 | `REJECTED` |
| 행 | `MISSING_FIELD` | 필수·조건부 필수 값 없음 | 행 격리 |
| 행 | `INVALID_FORMAT` | 형식·자릿수 오류, 비워야 할 칸에 값, 거래 상대 유형이 표와 다름 | 행 격리 |
| 행 | `UNSUPPORTED_TYPE` | 8종 외 거래 유형 | 행 격리 |
| 행 | `SITE_MISMATCH` | `site_code` ≠ 파일 사업장 | 행 격리 |
| 행 | `INVALID_SITE_FOR_TYPE` | 그 사업장 종류에서 발생할 수 없는 유형 | 행 격리 |
| 행 | `UNKNOWN_CODE` | 미등록 품목·사업장·거래처 코드 | 행 격리 |
| 행 | `ITEM_TYPE_MISMATCH` | `item_type`이 마스터 또는 유형 대상과 다름 | 행 격리 |
| 행 | `INVALID_QTY` | qty ≤ 0, `EA`인데 소수 | 행 격리 |
| 행 | `UNIT_MISMATCH` | 단위가 품목 마스터와 다름 | 행 격리 |
| 행 | `LOT_DATE_MISMATCH` | expiry < mfg, 기존 LOT와 날짜 다름 | 행 격리 |
| 행 | `TXN_CONFLICT` | 같은 거래 ID·다른 내용 | 행 격리 |
| 행 | `NEGATIVE_STOCK` | 반영하면 잔량 < 0 | 행 격리, 이후 재처리 |

- 한 행에 오류가 여럿이면 처음 판정된 코드 하나만 기록한다. 기본 컬럼(필수·형식·유형) → 사업장 → 코드·마스터 → 유형별 조건부 컬럼 → 수량·단위·날짜 순으로 판정한다.
- `TXN_CONFLICT`, `NEGATIVE_STOCK`, 기존 LOT와의 `LOT_DATE_MISMATCH`는 DB 상태가 필요해 Writer 단계에서 판정한다(§10.3). 나머지는 Processor에서 판정한다.
- 예시 파일과 검증 스크립트: `docs/samples/`

출고 차단 요청: `data/outbox/{SITE}/BLOCK_{request_id}.csv` (request_id, lot_no, item_code, reason, requested_at) → ACK: `data/inbox/{SITE}/ack/ACK_{request_id}.csv` (request_id, result OK/FAIL, applied_at, message).

### 8.3 주요 엔티티 (DDL 초안, PostgreSQL 18) – `검증 필요`(④에서 확정)

```sql
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- 마스터
CREATE TABLE site (site_id INT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, site_code VARCHAR(10) UNIQUE NOT NULL,
  site_type VARCHAR(30) CHECK (site_type IN ('FACTORY','DC')) NOT NULL, name VARCHAR(100) NOT NULL, expected_interval_min INT NOT NULL DEFAULT 60);
CREATE TABLE supplier (supplier_id INT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, supplier_code VARCHAR(10) UNIQUE, name VARCHAR(200), is_virtual BOOL DEFAULT TRUE);
CREATE TABLE customer (customer_id INT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, customer_code VARCHAR(10) UNIQUE, name VARCHAR(200), region VARCHAR(50));
CREATE TABLE item (item_id INT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, item_code VARCHAR(20) UNIQUE NOT NULL,
  item_type VARCHAR(30) CHECK (item_type IN ('PRODUCT','MATERIAL')) NOT NULL, name VARCHAR(200) NOT NULL, unit VARCHAR(5) NOT NULL,
  barcode VARCHAR(20), report_no VARCHAR(30), category VARCHAR(100), supplier_id INT NULL, shelf_life_days INT,
  is_recall_linked BOOL DEFAULT FALSE);
CREATE INDEX ix_item_barcode ON item (barcode);
CREATE INDEX ix_item_report ON item (report_no);
CREATE INDEX ix_item_name ON item USING gin (name gin_trgm_ops);
CREATE TABLE bom (product_id INT, material_id INT, qty_per_unit DECIMAL(12,4), PRIMARY KEY(product_id, material_id));

-- LOT·거래·재고
CREATE TABLE lot (lot_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, lot_no VARCHAR(40) NOT NULL, item_id INT NOT NULL,
  origin_site_id INT, mfg_date DATE, expiry_date DATE, CONSTRAINT uk_lot UNIQUE (item_id, lot_no));
CREATE INDEX ix_lot_expiry ON lot (expiry_date);
CREATE TABLE inventory_txn (txn_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, site_id INT NOT NULL, source_txn_id VARCHAR(40) NOT NULL,
  txn_type VARCHAR(20) NOT NULL, lot_id BIGINT NOT NULL, qty_delta DECIMAL(15,3) NOT NULL,
  counterparty_type VARCHAR(10), counterparty_code VARCHAR(10), ref_no VARCHAR(40), occurred_at TIMESTAMP NOT NULL,
  file_id BIGINT NOT NULL, content_hash CHAR(64) NOT NULL, ingested_at TIMESTAMP NOT NULL, CONSTRAINT uk_txn UNIQUE (site_id, source_txn_id));
CREATE INDEX ix_txn_lot ON inventory_txn (lot_id, occurred_at);
CREATE INDEX ix_txn_ref ON inventory_txn (ref_no);
CREATE INDEX ix_txn_site_time ON inventory_txn (site_id, occurred_at);
CREATE INDEX ix_txn_cp ON inventory_txn (counterparty_type, counterparty_code, occurred_at);
CREATE TABLE inventory_balance (site_id INT, lot_id BIGINT, qty DECIMAL(15,3) NOT NULL, last_txn_id BIGINT, updated_at TIMESTAMP,
  PRIMARY KEY(site_id, lot_id));
CREATE INDEX ix_bal_lot ON inventory_balance (lot_id);
CREATE TABLE lot_genealogy (product_lot_id BIGINT, material_lot_id BIGINT, production_no VARCHAR(40), site_id INT, qty_used DECIMAL(15,3),
  PRIMARY KEY(product_lot_id, material_lot_id, production_no));
CREATE INDEX ix_gen_mat ON lot_genealogy (material_lot_id);
CREATE TABLE transfer (shipment_no VARCHAR(40) PRIMARY KEY, from_site_id INT, to_site_id INT, lot_id BIGINT,
  qty_out DECIMAL(15,3), qty_in DECIMAL(15,3), out_at TIMESTAMP, in_at TIMESTAMP,
  status VARCHAR(30) CHECK (status IN ('IN_TRANSIT','RECEIVED','MISMATCH','OVERDUE','IN_BEFORE_OUT')));
CREATE INDEX ix_tr_status ON transfer (status);

-- 적재 운영
CREATE TABLE ingest_file (file_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, site_id INT, file_name VARCHAR(100) UNIQUE, file_seq INT,
  sha256 CHAR(64), expected_rows INT, total_rows INT, ok_rows INT, dup_rows INT, error_rows INT,
  status VARCHAR(30), job_execution_id BIGINT, received_at TIMESTAMP, processed_at TIMESTAMP, message VARCHAR(500));
CREATE TABLE ingest_error (error_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, file_id BIGINT, line_no INT, raw_line TEXT,
  error_code VARCHAR(30), message VARCHAR(500), status VARCHAR(30) CHECK (status IN ('OPEN','REPROCESSED','IGNORED')) DEFAULT 'OPEN');
CREATE INDEX ix_err ON ingest_error (file_id, status);
CREATE TABLE site_feed_status (site_id INT PRIMARY KEY, last_file_at TIMESTAMP, last_txn_at TIMESTAMP, last_seq INT, missing_seq VARCHAR(200), status VARCHAR(10));

-- 사용자·공고·AI·회수
CREATE TABLE app_user (user_id INT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, username VARCHAR(50) UNIQUE, password_hash VARCHAR(100), role VARCHAR(30), name VARCHAR(50), active BOOL NOT NULL DEFAULT TRUE);
CREATE TABLE recall_notice (notice_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, rtrvldsuse_seq VARCHAR(20) UNIQUE NOT NULL,
  prdtnm VARCHAR(300), rtrvlprvns TEXT, bsshnm VARCHAR(200), brcdno VARCHAR(50), prdlst_report_no VARCHAR(50),
  mnfdt VARCHAR(50), distbtmlmt VARCHAR(100), prdlst_type VARCHAR(100), rtrvl_grdcd_nm VARCHAR(30), cret_dtm TIMESTAMP,
  raw_json JSONB, content_hash CHAR(64), first_seen_at TIMESTAMP, last_changed_at TIMESTAMP,
  ai_summary JSONB, ai_status VARCHAR(20), ai_retry INT DEFAULT 0, match_status VARCHAR(20));
CREATE INDEX ix_notice_cret ON recall_notice (cret_dtm);
CREATE TABLE match_candidate (candidate_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, notice_id BIGINT NOT NULL, item_id INT NOT NULL,
  method VARCHAR(30) CHECK (method IN ('RULE_BARCODE','RULE_REPORT_NO','AI','MANUAL')), confidence DECIMAL(4,3), evidence TEXT,
  status VARCHAR(30) CHECK (status IN ('PENDING','ACCEPTED','REJECTED')) DEFAULT 'PENDING', reviewed_by INT, reviewed_at TIMESTAMP, review_comment VARCHAR(500), CONSTRAINT uk_cand UNIQUE (notice_id, item_id),
  FOREIGN KEY (notice_id) REFERENCES recall_notice(notice_id) ON DELETE RESTRICT,
  FOREIGN KEY (item_id) REFERENCES item(item_id) ON DELETE RESTRICT,
  FOREIGN KEY (reviewed_by) REFERENCES app_user(user_id) ON DELETE RESTRICT);
CREATE TABLE recall_case (case_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, notice_id BIGINT NOT NULL, status VARCHAR(20), created_by INT NOT NULL, created_at TIMESTAMP, closed_at TIMESTAMP, note TEXT,
  FOREIGN KEY (notice_id) REFERENCES recall_notice(notice_id) ON DELETE RESTRICT,
  FOREIGN KEY (created_by) REFERENCES app_user(user_id) ON DELETE RESTRICT);
CREATE TABLE recall_case_lot (case_id BIGINT NOT NULL, lot_id BIGINT NOT NULL, source_candidate_id BIGINT, selected BOOL, PRIMARY KEY(case_id, lot_id),
  FOREIGN KEY (case_id) REFERENCES recall_case(case_id) ON DELETE RESTRICT,
  FOREIGN KEY (lot_id) REFERENCES lot(lot_id) ON DELETE RESTRICT,
  FOREIGN KEY (source_candidate_id) REFERENCES match_candidate(candidate_id) ON DELETE RESTRICT);
CREATE TABLE recall_case_target (target_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, case_id BIGINT NOT NULL, target_type VARCHAR(30) CHECK (target_type IN ('SITE','CUSTOMER')),
  target_code VARCHAR(10), lot_id BIGINT NOT NULL, shipped_qty DECIMAL(15,3), confirmed_returned_qty DECIMAL(15,3), status VARCHAR(20),
  FOREIGN KEY (case_id) REFERENCES recall_case(case_id) ON DELETE RESTRICT,
  FOREIGN KEY (lot_id) REFERENCES lot(lot_id) ON DELETE RESTRICT);
CREATE TABLE block_request (request_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, case_id BIGINT NOT NULL, site_id INT NOT NULL, lot_id BIGINT NOT NULL, status VARCHAR(10),
  requested_at TIMESTAMP, sent_at TIMESTAMP, acked_at TIMESTAMP, message VARCHAR(500),
  FOREIGN KEY (case_id) REFERENCES recall_case(case_id) ON DELETE RESTRICT,
  FOREIGN KEY (site_id) REFERENCES site(site_id) ON DELETE RESTRICT,
  FOREIGN KEY (lot_id) REFERENCES lot(lot_id) ON DELETE RESTRICT);
CREATE TABLE ai_call_log (log_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, purpose VARCHAR(30), prompt_id VARCHAR(50), prompt_version VARCHAR(10),
  model VARCHAR(50), ref_type VARCHAR(20), ref_id BIGINT, request_json JSONB, response_json JSONB, tool_calls JSONB,
  latency_ms INT, status VARCHAR(10), error VARCHAR(500), created_at TIMESTAMP);
CREATE INDEX ix_ai_ref ON ai_call_log (ref_type, ref_id);
CREATE TABLE report (report_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, report_type VARCHAR(30), report_date DATE, file_path VARCHAR(300),
  status VARCHAR(10), job_execution_id BIGINT, created_at TIMESTAMP, CONSTRAINT uk_report UNIQUE (report_type, report_date));
-- + Spring Batch 메타 테이블(BATCH_*) 표준 스키마
```

**식별 키와 적재 검증**

- `transfer`는 출고 번호 한 건에 LOT 하나를 연결한다. 중복 거래를 제거한 후 같은 `shipment_no`의 OUT·IN에서 LOT과 출발·도착 사업장이 일치하는지 확인한다. 같은 방향의 별도 거래나 관계 불일치는 계약 위반으로 격리한다. 한쪽 거래만 도착하면 §7.2에 따라 대기 상태로 저장한다.
- LOT 식별은 `(item_id, lot_no)`로 유지한다. LOT 번호의 품목 접두어를 CSV의 품목 코드와 비교하고, 품목·제조일별 신규 순번은 사업장 간에 중복되지 않게 발급한다. 이동 시 같은 LOT을 참조하고 잔량은 `(site_id, lot_id)`로 나눈다.
- DEC-013을 적용해 거래의 사업장·LOT·원본 파일·유형별 상대방·원 납품, 잔량의 사업장·LOT·최종 거래, 생산 계보와 이동의 사업장·LOT 관계는 논리 참조로 관리한다. 파일과 거래의 사업장이 일치해야 하며, 반품은 원 납품의 LOT·납품처를 확인한다. 참조 오류 행은 잔량 반영 전에 격리한다. 거래 저장과 잔량 갱신은 같은 트랜잭션에서 처리한다. 생산 계보는 같은 사업장·생산번호의 입출력 거래로 계산한다.

**FK와 삭제 정책**

- 회수·후보의 물리 FK는 DDL에 명시한 관계에 적용하고 모두 `ON DELETE RESTRICT`로 설정한다. 연쇄 삭제 없이 공고·품목·사용자·LOT·회수 및 차단 이력을 보존한다. 계정은 `active`로 비활성화하고, 회수 대상 LOT 제외는 `selected`로, 회수 완료는 상태·종료 시각으로 기록한다.
- 회수 LOT의 선정 후보는 연결할 때 같은 공고에 속한 `ACCEPTED` 후보인지 확인한다. 신규 회수 대상과 차단 요청은 해당 회수 건의 `recall_case_lot.selected = true`인 LOT에만 생성한다. 차단 요청의 사업장도 해당 LOT의 회수 범위에 속해야 한다. 생성 트랜잭션에서 이 조건을 검증한다. 이후 LOT 선택이 해제돼도 기존 회수 대상과 차단 요청 이력은 보존한다. 미검토 후보의 검토자와 후보가 없는 LOT의 `source_candidate_id`는 `NULL`을 허용한다.
- `recall_case_target.target_code`는 `target_type`별 사업장·납품처 마스터를 확인한다. 보고서의 실행 ID와 AI 호출 로그의 유형·대상 ID는 저장 시 확인하는 논리 참조다. 보고서와 호출 로그는 별도 보존 정책을 적용한다. 검증 SQL은 §12.2를 따른다.

### 8.4 ERD (요약)

관계 라벨의 `FK`는 물리 FK, `논리`는 적재·저장 검증과 검증 SQL로 관리하는 관계다.

```mermaid
erDiagram
    SITE ||--o{ INVENTORY_TXN : "논리 사업장"
    ITEM ||--o{ LOT : "논리 품목"
    LOT ||--o{ INVENTORY_TXN : "논리 거래 LOT"
    SITE ||--o{ INVENTORY_BALANCE : "논리 사업장"
    LOT ||--o{ INVENTORY_BALANCE : "논리 LOT"
    INVENTORY_TXN o|--o{ INVENTORY_BALANCE : "논리 최종 거래"
    LOT ||--o{ LOT_GENEALOGY : "논리 완제품 LOT"
    LOT ||--o{ LOT_GENEALOGY : "논리 원재료 LOT"
    SITE ||--o{ LOT_GENEALOGY : "논리 생산 사업장"
    SITE ||--o{ TRANSFER : "논리 출발 및 도착 사업장"
    LOT ||--o{ TRANSFER : "논리 이동 LOT"
    INGEST_FILE ||--o{ INVENTORY_TXN : "논리 원본 파일"
    INGEST_FILE ||--o{ INGEST_ERROR : "논리 오류 파일"
    RECALL_NOTICE ||--o{ MATCH_CANDIDATE : "FK 공고"
    ITEM ||--o{ MATCH_CANDIDATE : "FK 후보 품목"
    APP_USER o|--o{ MATCH_CANDIDATE : "FK 검토자"
    APP_USER ||--o{ RECALL_CASE : "FK 등록자"
    RECALL_NOTICE ||--o{ RECALL_CASE : "FK 원천 공고"
    RECALL_CASE ||--o{ RECALL_CASE_LOT : "FK 회수 건"
    LOT ||--o{ RECALL_CASE_LOT : "FK 대상 LOT"
    MATCH_CANDIDATE o|--o{ RECALL_CASE_LOT : "FK 선정 근거"
    RECALL_CASE ||--o{ RECALL_CASE_TARGET : "FK 회수 건"
    LOT ||--o{ RECALL_CASE_TARGET : "FK 대상 LOT"
    SITE o|--o{ RECALL_CASE_TARGET : "논리 SITE 유형"
    CUSTOMER o|--o{ RECALL_CASE_TARGET : "논리 CUSTOMER 유형"
    RECALL_CASE ||--o{ BLOCK_REQUEST : "FK 회수 건"
    SITE ||--o{ BLOCK_REQUEST : "FK 차단 사업장"
    LOT ||--o{ BLOCK_REQUEST : "FK 차단 LOT"
    BATCH_JOB_EXECUTION o|--o{ REPORT : "논리 생성 실행"
    SUPPLIER o|--o{ ITEM : "논리 원재료 공급"
```

`transfer.shipment_no`는 이동 한 건의 PK다. `lot`의 유일 키는 `(item_id, lot_no)`이며 사업장별 잔량은 `(site_id, lot_id)`로 식별한다. `ai_call_log.ref_type/ref_id`는 유형별 대상을 가리키는 논리 참조다.

### 8.5 I0490 외부 데이터 계약 (`확정(공식 자료)` – 페이지 확인 2026-12-10, 래퍼·결과 코드 `확정(실호출)` 2026-12-11 샘플 키, 페이지 루프 `검증 필요`)
- URL: `https://openapi.foodsafetykorea.go.kr/api/{keyId}/I0490/json/{startIdx}/{endIdx}[/CHNG_DT=YYYYMMDD]`. 공식 페이지 예시는 `http`지만 인증키가 URL 경로에 들어가므로 **`https`만 쓴다**(2026-12-14 발급 키로 https 응답 확인, http와 응답 동일).
- 선택 파라미터: `CRET_DTM`(등록일), `PRDLST_REPORT_NO`, `CHNG_DT`(해당일 이후 변경분). 날짜는 `YYYYMMDD`만 허용(`2026-12-09`는 ERROR-302).
- 제약: 1회 최대 1,000건(ERROR-336), 증분 파라미터 없으면 시간당 100회(INFO-320), 06~19시 300회(ERROR-503), 당일 변경분은 19시 이후(INFO-700, 실호출 확인), 증분 조회는 7일 이내(ERROR-303, 실호출 확인). 메타 "호출제한 2000"의 기준 단위는 미확인.
- 응답 래퍼(실호출 확인): `{"I0490": {"total_count": "<문자열>", "row": [...], "RESULT": {"MSG": "...", "CODE": "INFO-000"}}}`
  - `total_count`는 문자열. 오류 시 `""`(INFO-100) 또는 `"0"`.
  - **오류·데이터 없음 응답에는 `row` 키가 없다**(빈 배열 아님). 변환 클래스는 `row` 부재를 0건으로 처리한다.
  - HTTP 상태는 오류여도 200. 성공 판단은 `RESULT.CODE`로만 한다.
- 응답 필드: PRDTNM, RTRVLPRVNS, BSSHNM, ADDR, TELNO, BRCDNO, FRMLCUNIT, MNFDT, RTRVLPLANDOC_RTRVLMTHD, DISTBTMLMT, PRDLST_TYPE, IMG_FILE_PATH, PRDLST_CD, CRET_DTM, RTRVLDSUSE_SEQ(자연키), PRDLST_REPORT_NO, RTRVL_GRDCD_NM, PRDLST_CD_NM, LCNS_NO. 모두 문자열.
- 결과 코드: INFO-000 정상, INFO-200 데이터 없음(정상 종료로 처리), 그 외 INFO-1xx/3xx/4xx/5xx/6xx/700, ERROR-* 는 Step 실패 + 메시지 저장. INFO-700은 19:30 실행에서는 나오지 않아야 하므로 나오면 스케줄 이상으로 본다.
- 값 품질(실호출 확인):
  - 빈 값은 `null`이 아니라 `""` (BRCDNO, PRDLST_REPORT_NO, TELNO, LCNS_NO, RTRVLPLANDOC_RTRVLMTHD 등). 규칙 매칭(§7.4 ①②)은 빈 문자열을 "식별자 없음"으로 처리한다.
  - `CRET_DTM`: `yyyy-MM-dd HH:mm:ss.SSSSSS`(마이크로초 6자리).
  - `IMG_FILE_PATH`: URL 여러 개를 `", "`로 이어 붙인 문자열.
  - `MNFDT`·`DISTBTMLMT`: `데이터없음`, `(제조일자) 2025.12.12. ~ 2026.12.09.`(기간), `(제조일자)2026-03-12~2026-09-22`, `소비기한 2027. 5. 21.`, `(소비기한) 2027-11-18`, `(소비기한) 제조일로부터 1년`(상대 기간) 등 형식이 제각각 → 원문 보관 + 변환 클래스에서 정규식으로 파싱 가능한 경우만 날짜(시작~끝) 사용. 상대 기간·파싱 실패는 날짜 없음으로 두고 F05-05에서 전체 LOT 후보 제시.
- 실제 키 확인(2026-12-11 18시경):
  - **전체 데이터가 약 400건**(2013~2026 등록, 2026년분 219건)이다. 1,000건 한 페이지에 다 들어온다.
  - **`total_count`가 실제 행 수보다 1 작다**(`total_count` 398, 실제 399행 / 증분 32, 실제 33행). 페이지 루프는 `total_count`로 끝을 정하지 않는다. **받은 행 수 < 페이지 크기이거나 INFO-200이면 종료**한다. 수집 건수 지표도 받은 행 수로 센다.
  - 범위를 넘는 요청(`399/403`)은 INFO-200, `5/1`은 ERROR-334.
  - 행 순서는 `RTRVLDSUSE_SEQ`·`CRET_DTM` 어느 쪽으로도 정렬되어 있지 않다 → 순서에 기대지 않고 자연키 upsert만으로 멱등을 보장한다.
  - 증분(`CHNG_DT=20261204`) 결과에 7월 등록 공고도 섞여 온다 → 오래된 공고도 변경될 수 있으므로 내용 해시 비교(F05-01)가 필요하다.
  - 빈 값 비율(399행): BRCDNO 167, PRDLST_REPORT_NO 199, MNFDT `데이터없음` 190, DISTBTMLMT 38. 규칙 매칭(바코드·품목제조보고번호)으로 잡을 수 있는 공고는 절반 정도라 AI 매칭이 필요하다.
  - `RTRVL_GRDCD_NM` 값: `1등급` 139, `2등급` 77, `3등급` 173, `""` 8, `자율회수` 2.
- fixture: `fixtures/i0490/responses.json` (실제 응답 10케이스: 샘플 키 7 + 발급 키 3). 케이스 목록과 미검증 항목은 `fixtures/i0490/README.md`.
- 미검증: ERROR-336(1,000건 초과)은 전체 데이터가 1,000건보다 적어 재현되지 않았다(`1/1001`도 INFO-000). 메타 "호출제한 2000"의 단위.

---

## 9. 화면 설계

| 화면 ID | 화면 | 액터 | 주요 행동·전환 | 상태 처리 |
|---|---|---|---|---|
| SCR-01 | 로그인 | 전체 | 로그인 → SCR-02 | 오류: 인증 실패 메시지 |
| SCR-02 | 대시보드 | 전체(카드 권한별) | 카드 클릭 → 초기 필터를 적용한 상세 목록(§9.1) | 로딩 스켈레톤, 데이터 없음 "0건", 카드별 원천 기준 시각, 최신성 경고 배지 |
| SCR-03 | 재고 조회 | 재고·품질·관리자 | 필터(사업장/품목/LOT), 행 → SCR-06 | 빈 결과 안내, 원천 기준 시각 표시 |
| SCR-04 | 소비기한 임박 | 재고관리·관리자(읽기 전용) | N일 선택, CSV 다운로드(COULD) | 만료/임박 구분 색 |
| SCR-05 | 재고 변동·이동 불일치 | 변동: 재고관리 / 불일치: 재고관리·관리자(읽기 전용) | 탭: 변동 이력 / 불일치 목록 | OVERDUE·MISMATCH 배지 |
| SCR-06 | LOT·납품 추적 | 재고·품질·관리자(읽기 전용) | LOT 입력 → 역/정추적 트리, 납품처 표 | LOT 없음, 추적 결과 없음 |
| SCR-07 | 회수 공고 목록·상세 | 품질관리·관리자(읽기 전용) | 상세: 원문·AI 요약·후보 검토·수동 검색·[AI 영향 분석](SHOULD)·[회수 건 등록] | AI_FAILED 경고, 후보 없음, AI 응답 대기 스피너(타임아웃 30s) |
| SCR-08 | 회수 건 목록·상세 | 품질관리·관리자(읽기 전용) | LOT 확정, 납품처 회수량 입력, 차단 요청, 상태 변경 | 상태 전이 불가 버튼 비활성, 미확인 수량 표기 |
| SCR-09 | 보고서 | 품질·관리자 | 일자별 PDF 다운로드 | 생성 실패 표시 |
| SCR-10 | 운영(배치·파일·오류) | 관리자 | Job 이력, 파일 상태, 오류 행, 수동 실행, 재처리 | 실행 중 버튼 비활성 |

### 9.1 대시보드 카드와 상세 목록

| 카드 | 노출 역할 | 도착 화면 | 초기 필터와 집계 단위 |
|---|---|---|---|
| 재고 요약 | 재고관리·품질관리·관리자 | SCR-03 재고 조회 | 카드의 사업장·품목 범위, 집계 수준(사업장별·품목별·LOT별), 잔량 0 포함 여부를 유지한다. 전체 요약은 전체 범위로 열고 조회 결과 행을 센다. 재고 수량 합계가 있으면 건수와 별도 지표로 표시한다. |
| 소비기한 임박 | 재고관리·관리자 | SCR-04 소비기한 임박 | 카드와 같은 사업장·기준일·기간을 적용한다. 기준일부터 기준일+N일(기본 30일)까지의 LOT 행을 센다. 이미 만료된 LOT은 별도로 표시하고 임박 건수에서 제외한다. |
| 이동 불일치 | 재고관리·관리자 | SCR-05 불일치 탭 | 카드와 같은 사업장 범위에서 `MISMATCH` 또는 `OVERDUE`인 이동 건을 센다. 같은 이동 건은 한 번만 센다. |
| 신규 공고 | 품질관리·관리자 | SCR-07 공고 목록 | 최초 수집 시각(`first_seen_at`) 기준으로 공고를 센다. 기본 기간은 오늘 포함 최근 7일(KST)로, 6일 전 00:00부터 카드 조회 기준 시각까지다. 기존 공고의 수정은 집계에서 제외한다. 클릭 시 계산된 시작·종료 시각을 그대로 넘긴다. |
| 검토 대기 | 품질관리·관리자 | SCR-07 공고 목록 | `PENDING` 후보가 하나 이상 있는 공고만 표시한다. 대기 후보가 여러 개여도 공고 한 건으로 센다. |

- 관리자는 임박·불일치·공고 상세를 읽기 전용으로 조회하고 필터를 변경할 수 있다. 공고 후보 검토·수동 추가·AI 분석 요청·회수 건 등록은 품질관리 담당자에게만 제공한다.
- 카드 건수 아래와 상세 목록 상단의 필터 또는 전체 건수 옆에 실제 `dataAsOf`를 표시한다. 원천이 다르면 각 카드에 해당 원천의 기준 시각을 표시한다.
- 목록 진입 시 초기 필터를 유지한 채 최신 데이터의 `total`과 `dataAsOf`를 표시한다. 배치 갱신 또는 후보 검토 등 집계에 영향을 주는 변경으로 목록 기준 시각이 카드보다 최신이고 건수가 달라졌다면 전체 건수 옆에 `데이터가 갱신되어 카드 12건 → 현재 14건`처럼 안내한다.

### 9.2 역할별 메뉴와 화면 이동

| 역할 | 메뉴 | 주요 흐름 |
|---|---|---|
| 재고관리 담당자 | 대시보드, 재고 조회, 소비기한 임박, 재고 변동·이동 불일치(두 탭), LOT·납품 추적 | 재고 조회에서 행 선택 → LOT 추적. 임박·불일치 카드는 각각 임박 목록과 불일치 탭으로 이동. |
| 품질관리 담당자 | 대시보드, 재고 조회, LOT·납품 추적, 회수 공고, 회수 건, 보고서 | 신규 공고·검토 대기 카드 → 공고 목록 → 공고 상세 → 후보의 LOT 추적 → 같은 후보로 복귀 → 후보 채택 → 회수 건 등록 → 생성된 회수 건 상세. |
| 시스템 관리자 | 대시보드, 재고 조회, 소비기한 임박, 이동 불일치, LOT·납품 추적, 회수 공고, 회수 건, 보고서, 운영 | 운영에서 Job 이력 → 관련 파일 → 오류 행 → 재처리 결과. 임박·불일치·LOT 추적·공고·회수 건은 읽기 전용. |

세 역할 모두 로그인 성공 후 대시보드로 이동한다. 상세에서 목록으로 복귀하면 이전 필터와 페이지를 복원한다. 로그아웃과 세션 만료 시 로그인 화면으로 이동한다.

### 9.3 기본 와이어프레임

```text
SCR-01 [Safeoo] [아이디] [비밀번호] [로그인] / 인증 실패 안내
공통   [Safeoo] [역할별 메뉴] [사용자] [로그아웃]
SCR-02 [권한별 카드: 건수 / 원천 기준 시각 / 최신성 경고]
SCR-03 [사업장 / 품목 / LOT / 잔량 0 포함] → [전체 건수 / 기준 시각 / 재고 표 / 페이지]
SCR-04 [사업장 / 기준일 / N일] → [임박 건수 / 기준 시각 / 임박 표 / 페이지] [만료 표 / 페이지]
SCR-05 [변동 이력 / 이동 불일치] → [탭별 필터 / 목록 / 페이지]
SCR-06 [이전 화면 / 품목 / LOT / 추적 방향] → [추적 트리 / LOT 상세] → [납품처 / 기간 / 출고·반품 이력]
SCR-07 [기간 / 매칭 상태 / 검토 상태 / 공고 목록] → [원문 / AI 요약 / 후보 / LOT 추적]
       품질관리 전용 [채택 / 기각 / 수동 추가 / AI 영향 분석 / 회수 건 등록]
SCR-08 [회수 건 목록] → [진행 상태 / 대상 LOT / 사업장 재고 / 납품처 회수량 / 차단 상태]
       품질관리 전용 [LOT 확정 / 회수량 저장 / 상태 변경 / 차단 요청]
SCR-09 [조회 기간] → [보고서 일자 / 생성 상태 / 실패 안내 / PDF 다운로드]
SCR-10 [Job 이력] → [파일 상태] → [오류 행] → [재처리 결과]
       [Job 수동 실행] [재처리] 동일 Job 실행 중에는 해당 버튼 비활성
```

### 9.4 화면별 데이터·필터 및 ④ ERD 인계

| 화면 | 접근 | 필요한 데이터 | 필터와 동작 | ④ ERD 검토 |
|---|---|---|---|---|
| SCR-01 로그인 | 공개 | 아이디·비밀번호 입력, 인증 실패 안내 | 성공 → 대시보드 | 사용자명 유일성, 역할, 비밀번호 해시 |
| SCR-02 대시보드 | 세 역할, 카드별 권한 §9.1 | 카드별 건수·원천 기준 시각·최신성 경고, 사업장별 최종 파일·거래 시각 및 누락 상태 | 카드 → 초기 필터가 적용된 상세 목록 | 사업장과 수신 상태 연결, 원천별 기준 시각 산정 |
| SCR-03 재고 조회 | 세 역할 | 사업장·품목·LOT·잔량·소비기한, 전체 건수·기준 시각 | 사업장·품목·LOT, 잔량 0 포함, 사업장별·품목별·LOT별 집계. 행 → LOT 추적 | 사업장×LOT 잔량 키, LOT과 품목 관계 |
| SCR-04 소비기한 임박 | 재고관리·관리자(읽기 전용) | 사업장·품목·LOT·소비기한·잔량, 임박 건수·기준 시각. 만료 목록은 별도 표시 | 사업장·기준일·N일(기본 30일) | 소비기한과 사업장별 잔량 연결 |
| SCR-05 변동·불일치 | 변동은 재고관리만, 불일치는 재고관리·관리자(읽기 전용) | 변동은 거래 시각·유형·수량·LOT·사업장. 불일치는 이동 번호·출발/도착 사업장·LOT·출고/입고 수량·상태·전체 건수·기준 시각 | 변동은 사업장·LOT·기간. 불일치는 사업장·MISMATCH/OVERDUE. 관리자에게 불일치 탭만 표시 | 거래의 LOT·사업장·시각, 이동 식별 키와 출발/도착 사업장, 사업장 필터의 적용 방향 |
| SCR-06 LOT·납품 추적 | 세 역할, 관리자 읽기 전용 | 원재료·완제품 LOT 트리, 생산번호·공급사·입고·사업장 이동, 납품처별 출고·반품 | 품목·LOT·정/역추적, 납품처·기간. 이전 화면으로 복귀 | LOT 번호의 유일 범위, 생산 계보 키, 공급사·납품처와 거래 관계 |
| SCR-07 회수 공고 | 품질관리·관리자(읽기 전용) | 공고 원문·최초 수집 시각·매칭 상태·AI 요약, 후보 품목·근거·신뢰도·검토 상태 | 기간·매칭 상태·후보 상태. 후보 → LOT 추적 → 같은 후보로 복귀. 품질관리만 후보 검토·수동 추가·AI 분석·회수 건 등록 | 외부 공고 식별자, 최초 수집 시각, 공고→후보→품목 관계, 검토자·시각 |
| SCR-08 회수 건 | 품질관리·관리자(읽기 전용) | 회수 건·연결 공고·진행 상태, 대상 LOT·사업장 재고, 납품처별 출고·확인 회수량, 차단 요청 상태 | 목록에서 회수 건 선택. 등록 성공 → 해당 상세. 품질관리만 LOT 확정·회수량 저장·상태 변경·차단 요청. 목록 추가 필터는 미정 | 회수 건과 공고·채택 후보·LOT 관계, 사업장/납품처 대상, 미확인 수량과 확인된 0 구분, 차단 상태 |
| SCR-09 보고서 | 품질관리·관리자 | 보고서 일자·생성 상태·실패 안내·PDF 다운로드 | 조회 기간 | 보고서 유형×일자 유일성, 파일 및 생성 Job 연결 |
| SCR-10 운영 | 관리자 | Job 실행 시각·상태·처리량·실패 원인, 파일·사업장·처리 상태, 오류 행 번호·코드·메시지, 재처리 결과 | Job명·파일 상태·파일 ID·오류 상태. Job → 관련 파일 → 오류 행 → 재처리 결과 | 실행 ID→파일→오류 연결, 원본과 재처리 실행 결과 연결 |

프론트엔드: Vue 3 + Vite SPA(`frontend/`). 빌드 결과를 Spring Boot 정적 리소스로 제공하고, 화면 경로는 `index.html`로 돌려 라우터가 처리한다. 모든 API 호출은 공통 API 클라이언트(`frontend/src/api/client.js`: fetch 래퍼·CSRF·오류 처리) 한 곳을 지나고, 역할별 메뉴·화면 권한은 `frontend/src/auth/roles.js`에 둔다. (DEC-005)

---

## 10. API 및 기술 계약 (초안, ②에서 확정)

### 10.1 공통
- Base `/api`, JSON(UTF-8). 인증: Spring Security 세션(JSESSIONID, HttpOnly, SameSite=Lax) + CSRF 토큰(쿠키→헤더).
- 페이지: `?page=0&size=50`(최대 200) → `{ "content": [...], "page":0, "size":50, "total": 1234 }`
- 응답 메타(조회 API): `"dataAsOf": "2026-12-14T09:30:00+09:00"`(원천 데이터 기준 시각). 대시보드는 카드별 값과 해당 원천의 `dataAsOf`를 반환한다. 상세 목록은 실제 조회에 사용한 기준 시각을 반환한다. 검토 대기 카드와 해당 공고 목록은 같은 기준으로 `dataAsOf`를 계산한다. 배치 갱신뿐 아니라 후보의 추가·검토 등 `PENDING` 공고 집계에 영향을 주는 변경의 반영 시각을 포함한다.
- §9.1의 카드 건수와 연결된 목록의 `total`은 같은 권한 범위·초기 필터·`dataAsOf`에서 일치해야 한다. `total`은 페이지 분할 전 전체 건수다. 임박 목록에 만료 LOT을 함께 표시하는 경우 임박 `total`은 별도로 유지한다. 같은 기준 시각에서 건수가 다르면 정합성 오류로 검증한다.
- 상세 목록은 최신 데이터로 조회한다. 최초 진입 때 카드의 필터를 유지하고, 목록의 `dataAsOf`가 더 최신이며 `total`이 달라지면 §9.1의 갱신 안내를 표시한다.
- 오류: `{ "code": "VALIDATION_FAILED", "message": "...", "details": [...], "traceId": "..." }`

| 오류 코드 | HTTP | 의미 |
|---|---|---|
| AUTH_REQUIRED | 401 | 미인증 |
| LOGIN_FAILED | 401 | 아이디·비밀번호 불일치 또는 비활성 계정(어느 쪽인지 구분하지 않음) |
| FORBIDDEN | 403 | 권한 없음 |
| CSRF_INVALID | 403 | CSRF 토큰 누락 또는 불일치 |
| NOT_FOUND | 404 | 대상 없음 |
| VALIDATION_FAILED | 400 | 입력 오류 |
| INVALID_STATE | 409 | 허용되지 않는 상태 전이 / 이미 검토됨 |
| JOB_ALREADY_RUNNING | 409 | 동일 Job 실행 중 |
| AI_UNAVAILABLE | 503 | LLM 실패·비활성 (수동 기능 안내) |
| EXTERNAL_API_FAILED | 502 | I0490 실패 |

#### 성공 응답과 오류 처리

- 페이징 응답은 최상위에 `content`, `page`, `size`, `total`, `dataAsOf`를 둔다. 대시보드 응답은 카드별 건수·`dataAsOf`·초기 필터를 제공한다. 초기 필터의 키와 값은 연결 목록의 쿼리 파라미터와 일치시킨다.
- 후보 검토 성공은 변경된 후보 상태를 반환한다. 회수 건 등록은 `201`과 `caseId`를 반환한다. 비동기 Job 실행·재처리는 `202`와 상태 조회에 사용할 실행 ID를 반환한다.
- PDF 다운로드 성공은 `application/pdf`와 `Content-Disposition` 파일명을 반환한다. 실패에는 공통 JSON 오류 형식을 사용한다.
- 빈 목록은 `200`, `content: []`, `total: 0`을 반환한다. 상세 대상이 없으면 `404 NOT_FOUND`를 반환하고 목록 복귀를 안내한다. `400 VALIDATION_FAILED`는 `details`에 `field`와 `message`를 담고 화면은 입력을 유지한다.
- 공고의 저장 상태가 `AI_FAILED`면 상세 조회는 `200`을 반환한다. 화면은 경고를 표시하고 품질관리 담당자에게 수동 검색을 제공한다. 요청형 AI 분석의 `503 AI_UNAVAILABLE`은 공고 상세를 유지하고 품질관리 담당자에게 수동 기능을 안내한다.

| 409 발생 요청 | 재조회 대상 | 화면 처리 |
|---|---|---|
| 후보 채택·기각 또는 채택 후보 부족으로 회수 건 등록 실패 (`INVALID_STATE`) | `GET /api/notices/{id}/candidates` | 같은 공고에서 최신 후보 상태와 가능한 작업을 표시한다. |
| 회수 건 상태 변경 (`INVALID_STATE`) | `GET /api/recalls/{id}` | 같은 회수 건에서 최신 상태와 가능한 전이를 표시한다. |
| Job 실행·재처리 (`JOB_ALREADY_RUNNING`) | 해당 Job 최신 실행 상태. 파일 단위 재처리는 선택한 파일 상태도 조회 | 탭·필터를 유지한다. 실행 중에는 버튼을 비활성화하고 종료 상태 확인 후 다시 활성화한다. |

409 처리 시 변경 요청은 화면에서 사용자가 다시 선택할 때 전송한다.

#### 페이징과 기본 정렬

페이징 목록은 `page=0`, 기본 `size=50`, 최대 `size=200`을 적용한다. 권한과 필터를 적용한 전체 건수를 `total`로 반환한다. 필터 또는 페이지 크기 변경 시 첫 페이지로 이동하고, 상세에서 목록으로 돌아올 때 필터와 페이지를 복원한다.

| 대상 | 적용 범위 | 기본 정렬 (↑ 오름차순, ↓ 내림차순) |
|---|---|---|
| SCR-02 대시보드 | 미적용 | 재고 요약 → 임박 → 불일치 → 신규 공고 → 검토 대기 중 허용된 카드 |
| SCR-03 재고 | 적용 | 사업장 코드 ↑, 품목 코드 ↑, LOT 번호 ↑, LOT ID ↑. 집계는 해당 사업장·품목 키 ↑ |
| SCR-04 임박·만료 | 각각 적용 | 임박은 소비기한 ↑, 만료는 소비기한 ↓. 동률은 사업장 코드 ↑, 품목 코드 ↑, LOT ID ↑ |
| SCR-05 변동·불일치 | 각각 적용 | 변동은 거래 발생 시각 ↓, 거래 ID ↓. 불일치는 출고 시각 ↓, 이동 건 식별 키 ↑(④ 확정) |
| SCR-06 추적·납품 | 추적 트리 미적용, 납품 이력 적용 | 트리는 생산·이동 관계 순. 납품 이력은 거래 발생 시각 ↓, 거래 ID ↓ |
| SCR-07 공고·후보 | 공고 목록 적용, 상세 후보 미적용 | 공고는 최초 수집 시각 ↓, 공고 ID ↓. 후보는 대기 우선, 신뢰도 ↓(값 없음은 뒤), 후보 ID ↑ |
| SCR-08 회수 건 | 목록 적용, 상세 목록 미적용 | 회수 건은 등록 시각 ↓, 회수 건 ID ↓. 상세는 LOT 번호 ↑, 납품처 코드 ↑, 차단 요청 시각 ↓ |
| SCR-09 보고서 | 적용 | 보고서 일자 ↓, 보고서 ID ↓ |
| SCR-10 Job·파일·오류 | 각각 적용 | Job은 시작 시각 ↓, 실행 ID ↓. 파일은 수신 시각 ↓, 파일 ID ↓. 오류는 선택 파일의 행 번호 ↑, 오류 ID ↑ |

#### 인증과 CSRF

- 로그인 성공 후 `GET /api/auth/me`로 사용자 ID·이름·역할을 읽고 메뉴를 구성한다. 로그인 실패는 로그인 화면에 표시한다. 보호 API의 `401 AUTH_REQUIRED`는 로그인 화면으로 이동하고, `403 FORBIDDEN`은 접근 제한을 안내한다. 메뉴·버튼 권한과 별도로 API에서 역할을 검사한다.
- 최초 진입과 로그인 전에 공개 `GET /api/auth/csrf`로 토큰을 발급한다. 서버는 토큰을 생성해 `204`, `Set-Cookie: XSRF-TOKEN=…`, `Cache-Control: no-store`로 응답한다.
- 공통 API 클라이언트는 동일 출처의 `POST`·`PUT`·`PATCH`·`DELETE` 요청 직전에 `XSRF-TOKEN` 쿠키를 읽어 `X-XSRF-TOKEN` 헤더로 전송한다. 로그인·로그아웃도 CSRF 검증 대상이다. 토큰 쿠키는 스크립트에서 읽을 수 있게 하고, 세션 쿠키 `JSESSIONID`는 `HttpOnly`와 `SameSite=Lax`를 사용한다.
- 로그인·로그아웃 성공 직후 CSRF 발급 API를 다시 호출하고 새 토큰을 받은 뒤 이동한 화면을 초기화한다.
- 토큰 누락·불일치에는 `403 CSRF_INVALID`를 반환한다. 세션이 유효하면 토큰을 새로 발급하고 기존 입력을 유지한 채 재실행을 안내한다. 세션이 만료됐으면 로그인 화면으로 이동한다.

### 10.2 엔드포인트

| 메서드·경로 | 기능 | 권한 |
|---|---|---|
| GET `/api/auth/csrf` | F08, 토큰 발급 | 공개 |
| POST `/api/auth/login` `{username,password}` | F08, 세션 생성 | 공개·CSRF 검증 |
| POST `/api/auth/logout` | F08, 세션 종료 | 인증·CSRF 검증 |
| GET `/api/auth/me` | F08, 사용자 ID·이름·역할 | 인증 |
| GET `/api/inventory?siteCode&itemCode&lotNo&includeZero&page&size` | F03-01/02 | INV,QA,ADM |
| GET `/api/inventory/summary?groupBy=site 또는 item&siteCode&itemCode&includeZero&page&size` | F03-01 | INV,QA,ADM |
| GET `/api/inventory/expiring?days=30&siteCode&baseDate&status&page&size` | F03-03 | INV,ADM |
| GET `/api/inventory/movements?lotNo&siteCode&from&to&page&size` | F03-04 | INV |
| GET `/api/transfers?status=MISMATCH,OVERDUE&siteCode&page&size` | F03-05 | INV,ADM |
| GET `/api/freshness` | F03-06 | 인증 |
| GET `/api/trace/lots/{lotNo}?itemCode&direction=backward|forward` | F04-01/02 | INV,QA,ADM |
| GET `/api/trace/deliveries?customerCode&lotNo&from&to&page&size` | F04-03 | INV,QA,ADM |
| GET `/api/notices?matchStatus&from&to&firstSeenFrom&firstSeenTo&candidateStatus&page&size` / GET `/api/notices/{id}` | F05-02 | QA,ADM |
| GET `/api/notices/{id}/candidates` | F06-02 | QA,ADM |
| POST `/api/candidates/{id}/review` `{decision:"ACCEPT"|"REJECT", comment}` | F06-04 | QA |
| POST `/api/notices/{id}/candidates` `{itemCode}` (수동 추가) | F06-05 | QA |
| GET `/api/items/search?q&type` | F06-05 | QA,ADM |
| POST `/api/notices/{id}/ai-analysis` `{question?}` | F06-03 | QA |
| POST `/api/recalls` `{noticeId, candidateIds[]}` → `{caseId}` | F05-04 | QA |
| GET `/api/recalls?page&size` / GET `/api/recalls/{id}` (LOT·대상·차단요청 포함) | F05-05/07 | QA,ADM |
| PUT `/api/recalls/{id}/lots` `{lotIds[]}` | F05-05 | QA |
| PATCH `/api/recalls/{id}/status` `{status}` | F05-07 | QA |
| PATCH `/api/recalls/{id}/targets/{targetId}` `{confirmedReturnedQty}` | F05-07 | QA |
| POST `/api/recalls/{id}/block-requests` `{siteCodes[]}` | F05-06 | QA |
| GET `/api/reports?from&to&page&size` / GET `/api/reports/{id}/file` | F09-02 | QA,ADM |
| GET `/api/ops/dashboard` | F07-01 | 인증(역할별 필드) |
| GET `/api/ops/jobs?name&page&size` / GET `/api/ops/files?status&jobExecutionId&page&size` / GET `/api/ops/errors?fileId&status&page&size` | F07-02 | ADM |
| GET `/api/ops/jobs/{executionId}` / GET `/api/ops/files/{fileId}` | F07-02, 실행·파일 상태 조회 | ADM |
| POST `/api/ops/jobs/{jobName}/run` / POST `/api/ops/errors/reprocess` `{fileId?}` | F07-03, F02-06 | ADM |

응답 예 – `GET /api/notices/{id}/candidates`:
```json
{ "noticeId": 31, "matchStatus": "AI_CANDIDATES",
  "candidates": [ { "candidateId": 88, "item": {"itemCode":"M0412","name":"국산 볶음참깨 1kg","type":"MATERIAL"},
    "method": "AI", "confidence": 0.82, "evidence": "공고 제조업체명과 공급사 일치, 제품명 '볶음참깨'와 원재료명 유사",
    "status": "PENDING" } ],
  "aiGenerated": true }
```

임박 조회의 `status` 기본값은 `EXPIRING`이다. `EXPIRED`는 같은 기준일 이전에 만료된 LOT을 별도 페이지로 조회한다.

납품 이력의 `lotNo` 필터는 §8.2의 품목 코드가 포함된 전사 유일 LOT 번호를 사용한다. 사업장 간 이동 후에도 같은 LOT 번호로 조회한다.

공고 목록의 `firstSeenFrom`·`firstSeenTo`는 오프셋을 포함한 시각으로 받아 `first_seen_at`에 양 끝을 포함해 적용한다. `candidateStatus=PENDING`은 해당 상태 후보가 하나 이상 있는 공고를 조회하며 `total`은 공고 단위로 계산한다.

### 10.3 Batch Job·Step (DEC-007)

| Job | 파라미터 | Step | 유형 | 재시작·트랜잭션 |
|---|---|---|---|---|
| `fileScanJob` | runAt | scanStep | Tasklet | `.done` 검사·해시·행수 → `ingest_file` 등록, 파일별 ingest Job 순차 실행 |
| `transactionIngestJob` | fileId | loadStep | Chunk(1000): FlatFileItemReader → ValidateProcessor → TxnWriter | chunk 단위 커밋. Writer(chunk 하나 = 한 트랜잭션, 판정 후 INSERT): ① 같은 거래 ID의 기존 거래를 조회해 `content_hash` 비교, 같으면 중복(`dup_rows`+1), 다르면 `TXN_CONFLICT` 격리(chunk 안 중복 ID 포함) ② 관련 `(site_id, lot_id)` 잔량을 `FOR UPDATE`로 조회하고 파일 줄 순서대로 누적, 음수가 되는 행은 `NEGATIVE_STOCK` 격리하고 누적에서 제외 ③ 통과한 행만 `INSERT … ON CONFLICT (site_id, source_txn_id) DO NOTHING RETURNING` ④ 돌려받은 행만 `(site_id, lot_id)`별 합산해 balance UPSERT(`ON CONFLICT … DO UPDATE`)·genealogy·transfer 갱신. 검증 오류는 Skip + SkipListener로 `ingest_error`. 재시작 시 Reader 위치 복원, 멱등키로 이중 반영 방지 |
| | | finalizeStep | Tasklet | 집계 카운트, 상태 확정, archive 이동 |
| `reconciliationJob` | runAt | transferMatchStep → freshnessStep | Tasklet | 재실행 안전(상태 재계산) |
| `recallNoticeJob` | runDate (완료된 날짜 재실행 시 `rerunAt` 추가) | noticeFetchStep(Tasklet: 페이지 루프로 전부 받은 뒤 `ON CONFLICT (rtrvldsuse_seq)` upsert, 한 트랜잭션) → ruleMatchStep(Tasklet, `UNPROCESSED` 대상) → aiSummaryStep(Chunk 10, 대상 `ai_status` 없음·`AI_FAILED`, 실패는 예외 없이 `AI_FAILED`) → aiMatchStep(Chunk 1, 대상 `match_status` `UNPROCESSED`·`AI_FAILED`) → pdfReportStep | 혼합 | 각 Step이 대상을 DB 상태(`match_status`, `ai_status`)로 정하므로 Step 간 전달 값이 없고, 어느 Step에서 멈춰도 재시작하면 남은 것만 처리한다. 하루 변경분이 수백 건 이내라 staging 테이블 없이 수집·반영을 한 트랜잭션으로 묶는다. `report` UNIQUE(type,date)로 PDF 재생성 시 덮어쓰기 |
| `blockAckJob` (SHOULD) | runAt | ackStep | Tasklet | request_id 멱등 |

스케줄(`application.yml`, 프로파일별): `ingest.cron` 데모 `0 */1 * * * *` / 운영 가정 `0 */10 * * * *`; `recall.cron` `0 30 19 * * *`; 동일 Job 동시 실행 방지(실행 중이면 건너뜀).

### 10.4 AI 계약 (Spring AI) – DEC-008
- 구성(R-14): `controller`(요청 수신) / `ai.tool`(`ItemSearchTool`, `PurchaseHistoryTool`, `LotTraceTool`, `InventoryTool` – 읽기 전용, Service 위임) / `service` / `dao`(MyBatis) / `ai.config`(ChatClient·모델 설정) / `prompts/*.st`(버전 관리).
- **AI-SUM (F06-01)** 입력: 공고 필드(PRDTNM, RTRVLPRVNS, BSSHNM, PRDLST_TYPE, MNFDT, DISTBTMLMT, RTRVL_GRDCD_NM). 출력 JSON:
  `{ "summary": "2문장 이내", "hazardType": "미생물|이물|화학|표시기준|영업·신고 위반|기타", "keyIdentifiers": {"productName":"", "manufacturer":"", "mfgDate":null, "expiry":null}, "severityHint": "높음|중간|낮음" }`
  - `hazardType`: 사유가 여러 개면 건강 위해(미생물·이물·화학)를 우선하고, `영업·신고 위반`은 그것만 있을 때 쓴다(팀 결정 2026-12-11).
  - `severityHint`: AI가 정한다(팀 결정 2026-12-11). 프롬프트 규칙은 1등급=높음, 2등급=중간, 3등급=낮음이다. 등급이 비었거나 `자율회수`이면 회수 사유로 판단한다.
- **AI-MATCH (F06-02)** 입력: 공고 요약 + 원문 핵심 필드. Tool: `searchProducts(keyword)`, `searchMaterials(keyword, supplierName)`, `getPurchaseHistory(itemCode)`. 출력 JSON: `{ "candidates":[{"itemCode":"", "confidence":0.0~1.0, "evidence":"Tool 결과 인용"}], "noMatchReason": null }` (최대 5개). 서버 검증: itemCode ∈ Tool 결과, confidence 범위, 실패 시 1회 재요청 후 AI_FAILED. 검증을 통과한 후보에는 신뢰도 상한을 적용한다(아래).
  - 구현(2026-12-18): Tool은 `ai.tool`의 `ItemSearchTool`(`searchProducts`, `searchMaterials`)·`PurchaseHistoryTool`(`getPurchaseHistory`), 읽기 전용이며 `ItemSearchService` → `ItemDao`(이름 부분 일치·pg_trgm 유사도, 최대 10건 / 입고 이력 최대 20건)에 위임한다. `searchMaterials`에 품목명 없이 공급사명만 주면 그 공급사의 원재료 목록(품목 코드 순, 최대 10건)을 돌려준다(2026-12-23, v3). 완제품 검색과 수동 검색 API(`/api/items/search`)는 계속 품목명이 있어야 한다. Tool은 호출마다 새로 만들어 그 호출에서 Tool이 돌려준 품목 코드만 후보로 인정한다.
  - 입력: 사용자 메시지 JSON(`summary`, `PRDTNM`, `BSSHNM`, `PRDLST_TYPE`, `RTRVLPRVNS`). 요약이 없거나 실패했으면 `summary`는 빈 값. 응답은 strict json_schema(`ai-match_v3.schema.json`, v1과 같은 구조). strict 모드에 맞춰 개수·범위 제약은 스키마에서 빼고 서버에서 검증한다.
  - 재요청: 서버 검증 실패(환각 itemCode, 범위, 빈 근거, 5개 초과, 스키마 위반)면 오류 내용을 붙여 1번 다시 요청한다. 호출 자체의 실패(타임아웃·HTTP 오류)는 다시 요청하지 않는다. 각 요청을 `ai_call_log`에 `SUCCESS`·`RETRY`·`FAILED`로 남기고 Tool 호출 내역은 `tool_calls`에 둔다.
  - 실패 횟수: 공고에 매칭 실패 칼럼이 없어, 공고 내용이 마지막으로 바뀐 뒤(`last_changed_at`)의 `AI_MATCH` `FAILED` 로그 수로 센다. 3번째면 `MANUAL_REQUIRED`.
  - 신뢰도 상한(2026-12-23, `ai.ConfidenceCap`): 자사 완제품은 자사가 만든 것이라 다른 회사의 공고 제품과 이름이 같아도 같은 제품일 가능성이 낮다. 공고 제품이 자사와 이어지는 경로는 "공고 제조업체에게서 원재료를 샀다"이므로, 그것을 Tool 결과로 확인한 정도로 상한을 둔다. 매입 이력(`getPurchaseHistory`)의 공급사가 공고 제조업체와 같으면 상한 없음, 품목 공급사만 같으면 0.7, 그 밖(이름만 비슷함, 공고에 제조업체 없음)은 0.3.
    - 판단은 모델이 쓴 근거가 아니라 그 호출의 Tool 결과(품목 공급사, 매입 이력 공급사)로 한다. 회사 이름은 법인 표기(`(주)`, `주식회사`, `농업회사법인` 등)·띄어쓰기·기호를 빼고 한쪽이 다른 쪽을 포함하면 같은 회사로 본다(정규화 뒤 2자 미만은 비교하지 않음).
    - 상한을 넘으면 거부하지 않고 값을 낮춘다. 근거 끝에 `[서버 조정: 신뢰도 0.90 → 0.30. 이유]`를 붙이고 조정한 신뢰도 순으로 다시 정렬한다. 모델 원래 응답은 `ai_call_log.response_json`에 그대로 남는다.
  - 프롬프트 v2 규칙(2026-12-23, `ai-match_v2.st`): 검색 순서는 공고 제조업체로 원재료 검색 → 찾은 원재료의 매입 이력 확인 → 완제품 검색. 매입 이력이 0건이거나 매입처가 공고 제조업체가 아닌 원재료는 후보에서 뺀다(팀 결정 2026-12-23, 사지 않았거나 다른 업체에서 산 원재료에는 회수 대상 제품이 들어올 수 없음). 신뢰도 기준은 0.8~1.0(매입처가 공고 제조업체와 같음)과 0.1~0.3(이름만 같거나 비슷함) 두 등급이고, 근거는 "일치: … 차이: …" 형식으로 Tool 결과와 공고 원문 값만 쓴다. 서버 0.7 상한은 모델이 매입처가 다른 원재료를 높게 줄 때의 안전장치다.
  - 프롬프트 v3 규칙(2026-12-23, `ai-match_v3.st`, 현행): v2에 더해, 공고 제조업체로 원재료를 이름 검색한 결과가 0건이면 품목명 없이 공급사명만으로 그 업체의 원재료 목록을 본다. 자사 품목명은 공고 제품명과 맞춤법·외래어 표기·어순이 다를 수 있으므로 같은 물품인지는 이름 글자가 아니라 무엇인지(제품 종류, 주원료, 형태)로 판단한다. 공급사 목록에 있다는 것만으로는 후보에 넣지 않는다.
  - 실호출 확인(GMS gpt-4.1-mini, 공고 2건): Tool Calling과 strict json_schema를 함께 써도 동작한다. 1건은 `searchMaterials`→`searchProducts` 2번 호출로 후보 1개(12.0s, 첫 호출), 1건은 검색 3번 후 후보 없음과 이유(6.2s).
- **AI-IMPACT (F06-03, SHOULD)**: Tool 연쇄 `getLots(itemCode)` → `getInventory(lotIds)` → `getDeliveries(lotIds)`, 최종 응답은 Tool 결과 수치만 인용.
- 공통: temperature 0~0.2, 타임아웃 30s, 응답 JSON 스키마 검증(BeanOutputConverter), 모든 호출 `ai_call_log` 기록, 비활성 플래그 `safeoo.ai.enabled=false` 시 수동 경로만.
- 모델·제공자(③ 확인, 2026-12-11): SSAFY GMS(OpenAI 호환 게이트웨이). base-url `https://gms.ssafy.io/gmsapi/api.openai.com/v1`, 키는 팀원 개인 GMS 키를 `.env`로 주입. 기본 모델 `gpt-4.1-mini`(대체 `gpt-4o-mini`). 확인한 기능: Chat Completions, `response_format: json_schema`(strict), Tool Calling(`tools`/`tool_calls`).
- 측정(③ 스모크, gpt-4.1-mini, 실제 공고 5건): AI-SUM 스키마 통과 5/5, 지연 2.7~3.2s, 1건당 입력 약 470·출력 약 100 토큰. Tool Calling 1회 1.4s. 결과: `docs/ai/eval/2026-12-11_ai-sum_v0_smoke.json`.
- 프롬프트·스키마: 앱이 쓰는 현행 버전은 `backend/src/main/resources/prompts/`(`ai-sum_v1.st`, `ai-sum_v1.schema.json`, `ai-match_v3.st`, `ai-match_v3.schema.json`. 이전 `ai-match_v1.*`·`ai-match_v2.*`도 같은 위치에 둔다). `ai_call_log`에는 `prompt_id`(`ai-sum`, `ai-match`)와 `prompt_version`(`v1`, `v2`, `v3`)을 나눠 넣는다(`prompt_version`이 10자라서). 이전 버전과 아직 코드에 없는 것은 `docs/ai/prompts/`(`ai-sum_v0.st`, `ai-match_v0.st`)와 `docs/ai/schemas/`. 새 버전은 `prompts/`에 파일을 추가하고 이전 버전은 지우지 않는다.
- 프롬프트 버전별 결과(§12.4 기록):
  - v0 → v1 변경: 요약에서 날짜 제외. v0에서는 소비기한을 "~까지 회수된다"로 잘못 서술한 사례가 1건 있었다. 위해 유형에 `영업·신고 위반`을 추가하고 유형별 정의를 넣었다. 등급이 없거나 `자율회수`일 때 규칙을 정했다.
  - v1 평가(gpt-4.1-mini, 실제 공고 40건): 25건은 최신 공고, 8건은 영업·신고 위반 공고, 7건은 등급이 비었거나 `자율회수`인 공고다. 결과는 스키마 통과 40/40, 호출 실패 0, 요약 내 날짜 0건, 등급-심각도 불일치 0건, 지연 평균 2.61s·p95 3.72s·최대 4.55s. 결과 파일은 `docs/ai/eval/2026-12-11_ai-sum_v1_eval40.json`.
  - 남은 개선점: 문장 끝이 "~된다"와 "~됩니다"로 섞인다.
  - AI-MATCH v1 → v2 변경: v1은 신뢰도 기준 없이 "Tool 결과 인용"만 요구해, 실제 공고(들기름, 제조업체 성림방앗간)에서 이름만 같은 자사 완제품 5개를 모두 0.9로, 근거는 품목명뿐으로 냈다. v2에 위 규칙(검색 순서, 매입 0건·매입처 불일치 제외, 신뢰도 두 등급, 일치·차이 근거)을 넣었다.
  - AI-MATCH v2 확인(gpt-4.1-mini, 2026-12-17 실제 공고 20건, 정식 평가 아님): 데모 마스터 그대로면 20건 모두 후보 없음(데모 공급사 이름이 가상이라 제조업체와 맞지 않음, 들기름은 "제조업체가 달라 관련 품목으로 보기 어렵다"). 로컬 시험 데이터로 공고 제조업체와 같은 공급사·원재료를 넣으면, 그 업체 매입이 있는 원재료만 0.9로 올리고 매입일·LOT을 근거로 인용했다. 매입 0건, 다른 업체에서 매입한 경우는 제외했다.
  - AI-MATCH v1·v2 평가(gpt-4.1-mini, 2026-12-23, 버전별 3회): `fixtures/i0490/ground_truth_draft.json`의 유사 표기 10건·일치 없음 10건, 정답은 `evaluation_demo/master_items.json`. 평가 DB에는 유사 표기 정답 원재료마다 공고 제조업체 이름의 가상 공급사와 입고 1건을 넣었다(매입처 = 제조업체 경로만 평가). Recall@5 v1 0.167 → v2 0.9, 일치 없음 오탐률 둘 다 0, 환각 ID·재시도·실패 0, 평균 지연 4.8s → 6.1s. v1은 제조업체 이름을 품목명 검색어로 넣거나 완제품만 찾고 매입 이력을 보지 않았다. 결과 파일 `docs/ai/eval/2026-12-23_ai-match_v1_v2_eval20.md`.
  - AI-MATCH v2 → v3 변경과 평가(세트 B, 버전별 3회): v2는 공고 제품명과 자사 품목명의 표기가 크게 다르면(trigram 유사도 0.2 미만) 원재료를 찾지 못했다. 세트 B는 위 데이터에 함정 3건(일치 없음 공고의 제조업체가 다른 물품을 공급)을 더했다. Recall@5 v2 0.9 → v3 1.0, 함정 오탐 0/9 → 1/9, 일치 없음 오탐률 0 → 0.033, 지연 6.5s → 6.0s. 결과 파일 `docs/ai/eval/2026-12-23_ai-match_v2_v3_eval20b.md`.
  - 남은 개선점(AI-MATCH): v3 오탐 1건은 "공고 제조업체에게서 매입한 원재료는 반드시 넣는다"와 "다른 물품이면 넣지 않는다"의 충돌로 본다. 유통사를 거친 매입(매입처 ≠ 제조업체)은 평가 세트에 없다. 공급사 원재료 목록은 최대 10건이다.
- 저장(`recall_notice.ai_summary`, jsonb): 서버 검증을 통과한 AI-SUM 응답을 위 출력 JSON 구조 그대로 저장한다(라벨은 한글 값, `keyIdentifiers` 중첩 유지). 코드의 `NoticeSummary`는 이 JSON을 읽어 쓰는 형태이고 저장 구조가 아니다. 어떤 프롬프트 버전으로 만든 요약인지는 같은 공고의 `ai_call_log.prompt_version`으로 확인한다. `keyIdentifiers.productName`·`manufacturer`는 빈 문자열은 허용하고 누락·null은 거부한다.
- `keyIdentifiers.mfgDate`·`expiry`는 원문 문자열이며 날짜가 아니다. LOT 선택(F05-05)에는 AI 값이 아니라 §8.5 변환 클래스의 파싱 결과를 쓴다.

### 10.5 PDF 계약
- 템플릿: HTML(문자열 템플릿) → Jsoup으로 XHTML 정규화 → Openhtmltopdf 렌더링, 한글 폰트(Nanum Gothic, OFL) 임베드.
- 경로: `data/reports/{yyyy}/{yyyyMMdd}_risk_brief.pdf`.

### 10.6 AI 증빙 위치 (R-10, R-11)
`src/main/resources/prompts/` (런타임 프롬프트), `simulator/prompts/` (데이터 생성 프롬프트), `ai_call_log` 샘플 export, `docs/evidence/` (캡처). API 키는 어디에도 포함하지 않는다.

### 10.7 외부 연동 설정 (I0490·LLM) – `설계 결정`(2026-12-14), LLM 설정 `확정(실호출)`(2026-12-16, Spring AI 2.0.3·GMS)

I0490 설정은 F05-01, LLM 설정은 F06-01 PR에서 넣었다. 값은 `.env` → 환경변수 → `application.yml` 순서로 주입하고, 키 값은 yml에 쓰지 않는다.

**의존성**
- Spring AI BOM + `spring-ai-starter-model-openai` (OpenAI 호환 API → SSAFY GMS). **Spring AI 2.0.x**를 쓴다. 2.0.x가 Spring Boot 4.0·4.1을 지원하고(⑤에서 Boot 4.1 확정), 2.1은 Boot 4.2 기준이라 맞지 않는다. Gradle: `implementation platform('org.springframework.ai:spring-ai-bom:2.0.x')`, F06-01에서 **2.0.3**으로 고정했다.
  - 2.0은 1.x와 API가 일부 다르다(설정 키의 `.options` 제거, Tool Calling의 `internalToolExecutionEnabled`·`toolNames()` 삭제, 옵션 객체 불변). 1.x 예제를 그대로 쓰지 않는다.
- HTTP 클라이언트는 Spring `RestClient`(Boot 기본)를 쓴다. I0490 전용 라이브러리는 추가하지 않는다.
- 테스트: `spring-test`의 `MockRestServiceServer`로 I0490 HTTP를 대신한다. WireMock 등 추가 의존성은 쓰지 않는다.

**환경변수와 설정 키**

| 환경변수 (`.env`) | 설정 키 | 값·기본값 |
|---|---|---|
| `I0490_API_KEY` | `safeoo.i0490.api-key` | 필수. 없으면 수집 Step이 바로 실패한다(fixture 모드 제외) |
| - | `safeoo.i0490.base-url` | `https://openapi.foodsafetykorea.go.kr/api` |
| - | `safeoo.i0490.page-size` | `1000` (§8.5 최대값) |
| - | `safeoo.i0490.connect-timeout` / `read-timeout` | `5s` / `30s` |
| `LLM_API_KEY` | `spring.ai.openai.api-key` | 필수(`safeoo.ai.enabled=true`일 때). yml 기본값이 `""`라 키가 없어도 앱은 뜨고, 호출이 `AI_FAILED`가 된다. 설정 자체가 없으면 OpenAI 자동 설정이 시작 때 실패한다 |
| `LLM_BASE_URL` | `spring.ai.openai.base-url` | `https://gms.ssafy.io/gmsapi/api.openai.com/v1` (**`/v1` 포함**. 2.0은 공식 `openai-java` SDK를 써서 `/chat/completions`만 붙인다. `/v1`을 빼면 404. 1.x와 반대다) |
| `LLM_MODEL` | `spring.ai.openai.chat.model` | `gpt-4.1-mini` (2.0에서 `chat.options.model`은 deprecated) |
| - | `spring.ai.openai.chat.temperature` | `0`. 2.0부터 기본 temperature가 없으므로 반드시 지정한다 |
| - | `spring.ai.openai.max-retries` | `0` (아래 재시도 정책 참고. 기본값 3) |
| - | `spring.ai.openai.timeout` | `30s` (§10.4) |
| `SAFEOO_AI_ENABLED` | `safeoo.ai.enabled` | `true`. `false`면 AI 꺼짐 구현으로 수동 경로만 쓴다(CONVENTIONS §2.5) |

**재시도·타임아웃 정책 (장애 복구 축)**
- **재시도는 한 곳에서만 한다.** Spring AI 자체 재시도의 기본값은 최대 10회와 지수 백오프다. 이대로 두면 공고 1건에 수 분이 걸리고, 그 위에 Step 재시도(F06-01 최대 3회)까지 겹친다. 그래서 Spring AI 재시도를 끄고, 재시도는 명세가 정한 단위에서만 한다. 2.0에서는 SDK의 `spring.ai.openai.max-retries`(기본 3)가 재시도를 맡으므로 이 값을 `0`으로 둔다. `spring.ai.retry.*`는 2.0 OpenAI 스타터에 재시도 모듈이 없어 적용되지 않는다.
  - AI-SUM: 1건 실패 시 `AI_FAILED`로 기록하고 다음 실행에서 다시 시도한다. 3회 실패하면 `MANUAL_REQUIRED`가 된다(§7.4).
  - AI-MATCH: 서버 검증 실패 시 1회 재요청하고, 그래도 실패하면 `AI_FAILED`가 된다(§10.4).
  - I0490: 페이지 요청 실패 시 fetchStep을 실패시킨다. 같은 `runDate`로 재시작한다(`docs/RECOVERY_SCENARIOS.md` RC-11·RC-12).
- LLM 타임아웃은 30s다(§10.4). `spring.ai.openai.timeout`으로 건다.
- 로그·`ai_call_log`·예외 메시지에 I0490 URL을 남길 때는 `{keyId}` 경로 조각을 `***`로 가린다(NFR-SEC-01, F06-06).

**코드 경계 (CONVENTIONS §2.4·§2.5)**
- `I0490Client`(인터페이스, 외부 경계) → `HttpI0490Client`(RestClient) / `FixtureI0490Client`(`fixtures/i0490/responses.json`을 읽음. 테스트용, 키 없는 로컬 시연용).
- `I0490Client`는 `I0490Page(resultCode, message, totalCount, rows)`를 돌려준다. `row`가 없으면 빈 목록이다. 결과 코드 판단은 호출하는 Step에서 한다.
- AI 기능: `NoticeSummarizer`, `CandidateMatcher` 각각 AI 구현 / 꺼짐 구현 / 테스트 가짜.

---

## 11. 아키텍처·인프라

### 11.1 기술 선택 (DEC-005)

| 영역 | 선택 | 근거 |
|---|---|---|
| 언어·런타임 | Java 17, Spring Boot 4.1, Gradle | 팀 공통 역량, LTS 버전 |
| 배치 | Spring Batch 6, Spring Scheduler | 대용량 증분 적재, 재시작, 주기 실행 |
| 데이터 접근 | MyBatis | 적재·조회 SQL을 직접 제어(`ON CONFLICT`, `RETURNING`) |
| DB | PostgreSQL 18 + Flyway(DDL 버전 관리) | 멱등 적재(`ON CONFLICT`·`RETURNING`), 트랜잭션 DDL (DEC-019) / 팀 스키마 동기화 |
| AI | Spring AI (OpenAI 호환), Jackson | Spring 기반 LLM·Tool Calling 지원, 벤더 비종속 |
| PDF·HTML | Openhtmltopdf, Jsoup | HTML 템플릿 기반 PDF, 공고 HTML 정제 |
| 프론트 | Vue 3 + Vite, 빌드 결과를 Spring Boot 정적 제공 | 팀 선택(고정). 배포는 백엔드 하나, API 호출은 한 모듈에 모아 저장소 분리 가능 |
| Simulator | Python 3.11+ (표준 라이브러리 + Faker 선택) | 데이터 생성 스크립트에 적합 |
| 실행 환경 | 로컬 + Docker Compose(PostgreSQL) | 비용 0, 3인 동일 환경 |

### 11.2 논리 구성도

```mermaid
flowchart LR
    SIM[Python Simulator] -->|CSV + .done| IN[(data/inbox 공유 디렉터리)]
    OUT[(data/outbox)] -->|차단 요청| SIM
    subgraph APP[Safeoo Spring Boot 애플리케이션 - 단일 프로세스]
        SCH[Scheduler] --> JOB[Spring Batch Jobs]
        API[REST Controller] --> SVC[Service]
        AIM[AI: ChatClient + Tools] --> SVC
        JOB --> SVC
        JOB --> AIM
        SVC --> DAO[MyBatis DAO]
        WEB[Vue SPA 정적 제공]
    end
    IN --> JOB
    JOB --> OUT
    I0490[식약처 I0490] --> JOB
    AIM <--> LLM[LLM API]
    DAO <--> DB[(PostgreSQL 18)]
    JOB --> PDF[(data/reports PDF)]
    USER[본사 직원 브라우저] <--> WEB
    USER <--> API
```

- **배포 단위(DEC-006)**: API와 Batch를 하나의 Spring Boot 애플리케이션으로 운영(프로파일로 스케줄 on/off). 2주·3인에서 구성 단순화. 배치가 API 응답에 주는 영향은 NFR-PERF-03으로 측정하고, 문제 시 `batch` 프로파일 별도 프로세스로 분리(같은 jar, 재검토 조건).
- 패키지(R-02): `config`, `scheduler`, `batch.tasklet`, `batch.ingest`, `pdf`, `ai`(tool, config – planner는 미적용), `domain`, `dao`, `service`, `controller`.
- 저장소 구조(제안): `/backend`, `/frontend`(Vue), `/simulator`, `/docker-compose.yml`, `/data`(gitignore), `/docs`, `PROJECT_SPEC.md`.
- 보안: `.env`(gitignore) + `.env.example`, DB 앱 계정은 safeoo 스키마 DML/DDL만, 로그에서 키·비밀번호 마스킹.
- 운영: Spring Boot Actuator(health) + SCR-10. Prometheus/Grafana, Nginx, Kafka, Redis, Kubernetes, CI/CD는 도입하지 않음(DEC-014).

---

## 12. 테스트 및 검증

### 12.1 테스트 종류
| 종류 | 범위 | 도구 |
|---|---|---|
| 단위 | Processor 검증 규칙, 상태 전이, AI 응답 검증기 | JUnit 5 |
| 배치 통합 | ingest/reconciliation/recall Job (Testcontainers 또는 로컬 PostgreSQL) | spring-batch-test |
| API | 권한 매트릭스, 주요 AC | MockMvc |
| E2E 시연 | Simulator → 적재 → 공고 → 후보 → 회수 | 수동 체크리스트 |
| 부하·장애 | NFR-PERF, NFR-REC | 스크립트 + 강제 종료 |
| AI 평가 | §12.4 | 평가 스크립트 |

### 12.2 정합성 검증 SQL

아래 SQL은 각 결과가 0행이어야 한다. 거래와 파생 상태를 비교할 때는 적재 및 정합성 처리 완료 후 같은 DB 스냅샷에서 실행한다.

```sql
-- 거래의 부모 참조 및 원본 파일 사업장
SELECT t.txn_id
FROM inventory_txn t
LEFT JOIN site s ON s.site_id = t.site_id
LEFT JOIN lot l ON l.lot_id = t.lot_id
LEFT JOIN item i ON i.item_id = l.item_id
LEFT JOIN ingest_file f ON f.file_id = t.file_id
WHERE s.site_id IS NULL OR l.lot_id IS NULL OR i.item_id IS NULL
   OR f.file_id IS NULL OR NOT (f.site_id IS NOT DISTINCT FROM t.site_id);

-- 상대방 마스터 및 반품의 원 납품
SELECT t.txn_id
FROM inventory_txn t
WHERE (CASE t.txn_type
           WHEN 'MATERIAL_RECEIPT' THEN 'SUPPLIER'
           WHEN 'TRANSFER_OUT' THEN 'SITE'
           WHEN 'TRANSFER_IN' THEN 'SITE'
           WHEN 'DELIVERY' THEN 'CUSTOMER'
           WHEN 'RETURN' THEN 'CUSTOMER'
       END IS NOT NULL AND (t.counterparty_code IS NULL OR NOT (
           t.counterparty_type IS NOT DISTINCT FROM CASE t.txn_type
               WHEN 'MATERIAL_RECEIPT' THEN 'SUPPLIER'
               WHEN 'TRANSFER_OUT' THEN 'SITE'
               WHEN 'TRANSFER_IN' THEN 'SITE'
               ELSE 'CUSTOMER' END)))
   OR (t.counterparty_code IS NOT NULL AND NOT (
       (t.counterparty_type IS NOT DISTINCT FROM 'SITE' AND EXISTS
           (SELECT 1 FROM site s WHERE s.site_code = t.counterparty_code))
       OR (t.counterparty_type IS NOT DISTINCT FROM 'SUPPLIER' AND EXISTS
           (SELECT 1 FROM supplier s WHERE s.supplier_code = t.counterparty_code))
       OR (t.counterparty_type IS NOT DISTINCT FROM 'CUSTOMER' AND EXISTS
           (SELECT 1 FROM customer c WHERE c.customer_code = t.counterparty_code))))
   OR (t.txn_type = 'RETURN' AND NOT EXISTS (
       SELECT 1 FROM inventory_txn d
       WHERE d.source_txn_id = t.ref_no AND d.txn_type = 'DELIVERY'
         AND d.lot_id = t.lot_id AND d.counterparty_type = 'CUSTOMER'
         AND d.counterparty_code = t.counterparty_code));

-- 거래 합계와 잔량 양방향 검사
WITH totals AS (
    SELECT site_id, lot_id, SUM(qty_delta) AS qty
    FROM inventory_txn GROUP BY site_id, lot_id
)
SELECT t.site_id, t.lot_id
FROM totals t LEFT JOIN inventory_balance b USING (site_id, lot_id)
WHERE b.lot_id IS NULL OR t.qty <> b.qty
UNION ALL
SELECT b.site_id, b.lot_id
FROM inventory_balance b LEFT JOIN totals t USING (site_id, lot_id)
WHERE t.lot_id IS NULL;

SELECT b.site_id, b.lot_id
FROM inventory_balance b
LEFT JOIN site s ON s.site_id = b.site_id
LEFT JOIN lot l ON l.lot_id = b.lot_id
LEFT JOIN inventory_txn t ON t.txn_id = b.last_txn_id
WHERE b.qty < 0 OR s.site_id IS NULL OR l.lot_id IS NULL
   OR (b.last_txn_id IS NOT NULL
       AND (t.txn_id IS NULL OR t.site_id <> b.site_id OR t.lot_id <> b.lot_id));

-- 생산 계보와 거래를 양방향 비교한다. 양쪽 거래가 있는 생산 건이 대상이다.
WITH expected AS (
    SELECT o.lot_id AS product_lot_id, c.lot_id AS material_lot_id,
           o.ref_no AS production_no, o.site_id, SUM(c.qty_used) AS qty_used
    FROM (SELECT DISTINCT site_id, ref_no, lot_id FROM inventory_txn
          WHERE txn_type = 'PRODUCTION_OUTPUT') o
    JOIN (SELECT site_id, ref_no, lot_id, SUM(-qty_delta) AS qty_used
          FROM inventory_txn WHERE txn_type = 'PRODUCTION_CONSUME'
          GROUP BY site_id, ref_no, lot_id) c
      ON c.site_id = o.site_id AND c.ref_no = o.ref_no
    GROUP BY o.lot_id, c.lot_id, o.ref_no, o.site_id
)
SELECT e.product_lot_id, e.material_lot_id, e.production_no
FROM expected e LEFT JOIN lot_genealogy g
  USING (product_lot_id, material_lot_id, production_no, site_id)
WHERE g.production_no IS NULL OR NOT (g.qty_used IS NOT DISTINCT FROM e.qty_used)
UNION ALL
SELECT g.product_lot_id, g.material_lot_id, g.production_no
FROM lot_genealogy g
LEFT JOIN expected e USING (product_lot_id, material_lot_id, production_no, site_id)
LEFT JOIN site s ON s.site_id = g.site_id
LEFT JOIN lot p ON p.lot_id = g.product_lot_id
LEFT JOIN item pi ON pi.item_id = p.item_id
LEFT JOIN lot m ON m.lot_id = g.material_lot_id
LEFT JOIN item mi ON mi.item_id = m.item_id
WHERE e.production_no IS NULL OR s.site_id IS NULL
   OR NOT (pi.item_type IS NOT DISTINCT FROM 'PRODUCT') OR NOT (mi.item_type IS NOT DISTINCT FROM 'MATERIAL');

-- 이동 거래의 중복 방향, LOT·경로 불일치와 집계 누락
WITH legs AS (
    SELECT t.ref_no AS shipment_no, t.lot_id, t.txn_type,
           CASE WHEN t.txn_type = 'TRANSFER_OUT' THEN t.site_id ELSE peer.site_id END AS from_site_id,
           CASE WHEN t.txn_type = 'TRANSFER_IN' THEN t.site_id ELSE peer.site_id END AS to_site_id,
           t.qty_delta, t.occurred_at
    FROM inventory_txn t
    LEFT JOIN site peer ON peer.site_code = t.counterparty_code
    WHERE t.txn_type IN ('TRANSFER_OUT','TRANSFER_IN')
), expected AS (
    SELECT shipment_no, MIN(lot_id) AS lot_id, MIN(from_site_id) AS from_site_id,
           MIN(to_site_id) AS to_site_id, COUNT(*) AS leg_count,
           COUNT(from_site_id) AS from_count, COUNT(to_site_id) AS to_count,
           COUNT(DISTINCT lot_id) AS lots, COUNT(DISTINCT from_site_id) AS origins,
           COUNT(DISTINCT to_site_id) AS destinations,
           COUNT(*) FILTER (WHERE txn_type = 'TRANSFER_OUT') AS outs, COUNT(*) FILTER (WHERE txn_type = 'TRANSFER_IN') AS ins,
           MAX(CASE WHEN txn_type = 'TRANSFER_OUT' THEN -qty_delta END) AS qty_out,
           MAX(CASE WHEN txn_type = 'TRANSFER_IN' THEN qty_delta END) AS qty_in,
           MAX(CASE WHEN txn_type = 'TRANSFER_OUT' THEN occurred_at END) AS out_at,
           MAX(CASE WHEN txn_type = 'TRANSFER_IN' THEN occurred_at END) AS in_at
    FROM legs GROUP BY shipment_no
)
SELECT e.shipment_no
FROM expected e LEFT JOIN transfer t USING (shipment_no)
WHERE t.shipment_no IS NULL OR e.outs > 1 OR e.ins > 1
   OR e.from_count <> e.leg_count OR e.to_count <> e.leg_count
   OR e.lots <> 1 OR e.origins <> 1 OR e.destinations <> 1
   OR NOT (t.lot_id IS NOT DISTINCT FROM e.lot_id AND t.from_site_id IS NOT DISTINCT FROM e.from_site_id
       AND t.to_site_id IS NOT DISTINCT FROM e.to_site_id AND t.qty_out IS NOT DISTINCT FROM e.qty_out
       AND t.qty_in IS NOT DISTINCT FROM e.qty_in AND t.out_at IS NOT DISTINCT FROM e.out_at AND t.in_at IS NOT DISTINCT FROM e.in_at)
   OR NOT (t.status IS NOT DISTINCT FROM CASE
       WHEN e.outs = 0 THEN 'IN_BEFORE_OUT'
       WHEN e.ins = 0 AND CAST(:reconciled_at AS TIMESTAMP) > e.out_at + INTERVAL '48 hours' THEN 'OVERDUE'
       WHEN e.ins = 0 THEN 'IN_TRANSIT'
       WHEN e.qty_out = e.qty_in THEN 'RECEIVED'
       ELSE 'MISMATCH' END)
UNION ALL
SELECT t.shipment_no
FROM transfer t
LEFT JOIN expected e USING (shipment_no)
LEFT JOIN lot l ON l.lot_id = t.lot_id
LEFT JOIN site f ON f.site_id = t.from_site_id
LEFT JOIN site d ON d.site_id = t.to_site_id
WHERE e.shipment_no IS NULL OR l.lot_id IS NULL OR f.site_id IS NULL OR d.site_id IS NULL;

-- 회수 이력의 관계와 다형 대상의 논리 참조
-- 현재 selected 값은 생성 시점의 조건이다. 이후 선택 해제된 이력도 검사 대상에 포함한다.
SELECT cl.case_id, cl.lot_id
FROM recall_case_lot cl
JOIN recall_case rc ON rc.case_id = cl.case_id
JOIN match_candidate mc ON mc.candidate_id = cl.source_candidate_id
WHERE mc.notice_id <> rc.notice_id OR NOT (mc.status IS NOT DISTINCT FROM 'ACCEPTED');

SELECT t.target_id
FROM recall_case_target t
LEFT JOIN recall_case_lot cl ON cl.case_id = t.case_id AND cl.lot_id = t.lot_id
LEFT JOIN site s ON t.target_type = 'SITE' AND s.site_code = t.target_code
LEFT JOIN customer c ON t.target_type = 'CUSTOMER' AND c.customer_code = t.target_code
WHERE cl.case_id IS NULL
   OR (s.site_id IS NULL AND c.customer_id IS NULL);

SELECT b.request_id
FROM block_request b
WHERE NOT EXISTS (
    SELECT 1 FROM recall_case_target t
    JOIN site s ON s.site_code = t.target_code
    WHERE t.case_id = b.case_id AND t.lot_id = b.lot_id
      AND t.target_type = 'SITE' AND s.site_id = b.site_id
);
```

회수 대상·차단 요청의 사후 검증 SQL은 보존된 이력의 관계를 확인한다. 현재 `selected` 값으로 과거 이력을 위반 처리하지 않는다. 신규 생성 검증에서는 선택된 LOT의 생성 성공과, 선택 해제된 LOT의 생성 거부 및 기존 이력 보존을 확인한다.

이동 검증의 `:reconciled_at`은 마지막 이동 상태 계산에 사용한 기준 시각을 바인딩한다. `MISMATCH`·`OVERDUE`는 계산 상태와 일치하면 정상 검증 결과다. 보고서 실행 ID와 AI 로그 대상은 생성 시 확인하고, 사후 검증은 해당 대상의 보존 기간이 겹치는 범위에서 수행한다.

### 12.3 이상 시나리오 기대 결과
| 시나리오 | 기대 결과 |
|---|---|
| 동일 파일 재전달 | 파일 등록 0, 로그 DUPLICATE_FILE |
| 동일 거래 ID·동일 내용 | dup_rows 증가, 재고 변화 없음 |
| 동일 거래 ID·다른 내용 | TXN_CONFLICT 오류 격리 |
| seq 누락 | missing_seq 기록, 대시보드 경고 |
| 지연 도착(이전 occurred_at) | 정상 반영, 이력 정렬 정상 |
| 잘못된 값(음수, 미등록 코드, 단위) | 해당 행만 격리 |
| 이동 수량 불일치 | transfer MISMATCH |
| `.done` 누락 | 처리하지 않음 |
| 거래량 급증(×10) | 처리 시간 측정, 실패 없음 |
| 적재 중 강제 종료 | 재시작 후 정상 결과와 동일 |

### 12.4 AI 평가
- 데이터: F01-06 정답 라벨(공고 30건 이상: 식별자 일치 / 유사 표기 / 무관).
- 지표: 규칙 매칭 정확도, AI Recall@5(유사 표기), 무관 공고 오탐률(후보 생성 비율), 환각 ID 수, 요약 스키마 통과율, 평균 지연.
- 결과는 프롬프트 버전별로 기록(v1→v2 개선 전후), 발표 증빙에 포함.

### 12.5 증빙
테스트 결과표, 성능 측정(조건·전후 수치), AI 평가표, 코드/프롬프트 캡처, 생성 PDF, 시연 화면 캡처 → `docs/evidence/`.

---

## 13. WBS 및 일정

> 이 절은 요약이다. 진행 방식·담당·검수의 상세는 `docs/TEAM_PLAN.md`를 따른다(DEC-018).

### 13.1 일정 가정·역할 (DEC-004, DEC-018)
- 기간 2주: `확정(팀)`. 날짜: **가정** – 시작 2026-12-11(금), 개발 12-14(월)~12-23(수), 발표·제출 2026-12-24(목). 주말(12-12~13, 12-19~20)과 12-25 휴일 제외. 작업일 9일 + 발표일.
- 인원 3인: 윤수, 예원, 찬솔. 기능 담당과 별개로 각자 **안정성 한 축**을 책임진다.

| 담당 | 안정성 축 | 공통 작업 (주담당) | 개인 서비스 (STEP 4) |
|---|---|---|---|
| 윤수 | 처리 안정성 | ⓪ 저장소·문서, ① 데이터 설계, ⑤ 환경 구축, ⑦ 샘플 데이터, ⑧ 공통 UI, ⑨ 3-1 기본 적재, ⑫ 3-4 처리 안정성·대량 적재 | F07 운영, F08 인증·권한 |
| 예원 | 데이터 정합성 | ② UI/UX·공통 API 규칙, ④ ERD, ⑥ 공통 DB(Flyway), ⑩ 3-2 거래 흐름 확장·정합성 | F03 재고, F04 추적, F05-04~07 회수 |
| 찬솔 | 장애 복구 | ③ 외부 API·AI 검증, ⑪ 3-3 장애 복구 | F05-01~03 공고, F06 AI, F09 보고서 |

- 모든 작업은 주담당 1명 + PR 교차 검수. 화면은 기능 담당자가 직접 구현하고, 공통 UI 셸은 윤수가 제공(⑧).
- 1인 1일 = 약 8시간 가용 가정.
- 실제 날짜 확정 시 이 절과 `docs/TEAM_PLAN.md` §2.1을 함께 갱신.

### 13.2 WBS

| 작업 | STEP | 주담당 | 선행 | 일자 | 완료 조건 및 산출물 |
|---|---|---|---|---|---|
| ⓪ Git 저장소·문서 구조·`AGENTS.md` 초안 | 1 | 윤수 | - | 12-11(금) | 저장소에 문서·`AGENTS.md`·`docs/CONVENTIONS.md`·tasks/logs 파일 |
| ① 데이터 설계 | 1 | 윤수 | 명세, ⓪ | 12-11(금) | §7.1·§8.2 확정 PR, 샘플 CSV |
| ② UI/UX 기본 설계 + 공통 API 규칙 | 1 | 예원 | 명세, ⓪ | 12-11(금) | §9·§10 확정 PR |
| ③ 외부 API·AI 검증 | 1 | 찬솔 | 명세, ⓪ | 12-11(금) | §8.5·§10.4 확정 PR, I0490 응답 확인 또는 fixture, LLM 호출 확인, 인증키 신청 |
| ④ ERD·DB 스키마 설계 | 1 | 예원 | ①②③ | 12-14(월) | ERD·DDL·테이블 명세 확정 |
| ⑤ 프로젝트 환경 구축 | 2 | 윤수 | 기술 스택(§11) | 12-14(월) | 세 명 모두 받아서 실행, Spring Boot–PostgreSQL 연결, `.env.example`, `AGENTS.md` 실행 방법 |
| ⑥ 공통 DB 구축(Flyway) | 2 | 예원 | ④⑤ | 12-14(월) | Flyway로 공통 테이블 생성 |
| ⑦ 샘플 데이터 생성 | 2 | 윤수 | ① | 12-14(월) | 샘플 CSV·테스트용 마스터 데이터 |
| ⑧ 공통 UI 구현 | 2 | 윤수 | ②⑤ | 12-16(수) | 공통 레이아웃·fetch 래퍼 |
| ⑨ 3-1 기본 Batch 적재 | 3 | 윤수 | ⑤⑥⑦ | 12-15(화) | 샘플 CSV → 거래 원장·재고 정상 반영 |
| ⑩ 3-2 거래 흐름 확장·데이터 정합성 | 3 | 예원 | ⑨ | 12-15(화)~16(수) | 시뮬레이터 전체 거래 흐름·정답 라벨, 이상 데이터 주입 후 정합성 SQL 0건 |
| ⑪ 3-3 장애 복구 | 3 | 찬솔 | ⑨⑩ | 12-17(목) | 재시작 결과 = 무중단 결과, 재처리 행 1회 반영 |
| ⑫ 3-4 처리 안정성·대량 적재 | 3 | 윤수 | ⑩⑪ | 12-18(금) | 100만 건 스케줄러 주기 적재, 처리량 Baseline |
| ⑬ 개인 서비스 개발 | 4 | 윤수 / 예원 / 찬솔 | 기능별(`docs/TEAM_PLAN.md` §6.2) | 12-15(화)~22(화) | 기능별 AC 통과 (아래 표) |
| ⑭ 통합·성능 개선 | 5 | 축별 주담당 | 관련 기능 | 12-23(수) | 세 축 검증 결과표, 성능 전후 수치, AI 평가표, `docs/evidence/` |
| ⑮ 인프라 확장 (선택) | 5 | 추후 지정 | 핵심 기능·성능 검증 | - | 여유가 있을 때만 |
| 발표·제출 | - | 전원 | ⑭ | 12-24(목) | 발표 자료(AI 구현·코드·프롬프트), 고찰 보고서, README, 제출물 |

⑬ 개인 서비스 세부 (`docs/TEAM_PLAN.md` §2.1)

| 담당 | 기능 | 일자 |
|---|---|---|
| 윤수 | F08 인증·권한 | 12-16(수)~17(목) |
| 윤수 | F07-02 배치 실행 이력·오류 화면 | 12-17(목) |
| 윤수 | F07-01 운영 대시보드 | 12-21(월)~22(화) |
| 윤수 | F07-03 수동 실행·재처리 (SHOULD) | 12-22(화), 여유 시 |
| 예원 | F03 재고 조회 API·화면 | 12-17(목)~18(금) |
| 예원 | F04 LOT 정/역추적·납품 이력 | 12-21(월) |
| 예원 | F05-04~07 회수 건 등록·대상 LOT·상태 관리 | 12-22(화) |
| 찬솔 | F05-01~03 공고 수집 Job·upsert·규칙 매칭 | 12-15(화) |
| 찬솔 | F06-01 공고 AI 요약 Step | 12-16(수) |
| 찬솔 | F06-02 AI 후보 매칭(Tool Calling) | 12-18(금) |
| 찬솔 | F05-02, F06-04/05 공고 목록·상세, 후보 검토·수동 검색 화면 | 12-21(월) |
| 찬솔 | F09 위험 브리핑 PDF·보고서 화면 | 12-22(화) |

| 마일스톤 | 내용 | 일자 | 선행 작업 |
|---|---|---|---|
| M0 | 설계 확정 (ERD·DDL) | 12-14(월) | ①②③④ |
| M1 | 기본 적재 완료, 개인 개발 시작 가능 | 12-15(화) | ⑨ |
| M2 | 핵심 데이터 통합 완료 | 12-18(금) | ⑫ |
| M3 | 기능 개발 동결 | 12-22(화) | ⑬ |
| - | 발표·제출(가정) | 12-24(목) | ⑭ |

### 13.3 일정 위험과 축소 순서
여유가 없는 일정이다(작업일 9일, 버퍼 거의 없음). 지연 시 축소 순서: ① F06-03 AI 영향 분석(일정 미배정, 버퍼 생기면 찬솔이 수행) ② F05-06 차단 모의 연동(일정 미배정) ③ F05-07 확인 회수량 입력(SHOULD) ④ F01-05 급증 시나리오·부하 500만 행 ⑤ F02-06 재처리 UI(API만 유지) ⑥ F07-03 수동 실행. **R-01~R-07(Batch 필수)·R-09(AI 필수)·증빙 작업은 축소하지 않는다**(`docs/TEAM_PLAN.md` §9.1).

### 13.4 간트 차트
`docs/TEAM_PLAN.md` §2.1 일자별 계획과 §2 의존 관계 그래프 참조.

---

## 14. 의사결정 및 변경 이력

### 14.1 의사결정 기록

| 결정 ID | 영역 | 선택한 안 | 선택 근거/출처 | 상태 | 영향 범위 및 재검토 조건 |
|---|---|---|---|---|---|
| DEC-001 | 필수 요건 범위 | Spring Batch 핵심 기능(주기 수집·가공 저장·AI 요약·PDF·스케줄러)을 필수 요건으로 삼는다(§2) | 팀 확인(2026-12-10) | 확정(팀) | 요건이 바뀌면 §2 재작성 |
| DEC-002 | 핵심 기술 | Spring Batch 중심, R-03~R-07 전부 MUST | 핵심 과제(대용량 배치·증분 적재·멱등성·장애 복구)와 직접 일치, AI 요약·PDF·스케줄러를 업무 흐름에 자연스럽게 포함 | 설계 결정 | Spring AI 기능 비중을 높여야 하면 F06-03을 MUST로 상향 |
| DEC-003 | AI 기술 | Spring AI로 AI 기능 구현, Tool Calling 구조(R-14) 목표, Planner 제외 | Tool Calling 기반 후보 탐색, 2주 일정 | 설계 결정 | 일정 여유 시 F06-03 구현 |
| DEC-004 | 일정 | 2주, 개발 12-14~12-23, 발표 12-24 | 팀 확인 "2주", 기준일 12-10 | 기간 확정(팀)/날짜 가정 | 실제 일정 확인 시 WBS·간트 갱신 |
| DEC-005 | 기술 스택 | Java17·Spring Boot·Spring Batch·Scheduler·MyBatis·PostgreSQL(DEC-019, 처음 결정은 MySQL)·Spring AI·Jsoup·Openhtmltopdf, 프론트 Vue 3 + Vite(⑧, 처음 결정은 HTML/CSS/JS) | 팀 공통 역량(Spring·MyBatis·MySQL), 배치·AI·PDF 요구에 맞는 라이브러리, 프론트는 팀 선택 | 설계 결정 | API가 같으므로 프론트만 교체·분리 가능 |
| DEC-006 | 배포 단위 | API+Batch 단일 Spring Boot 앱, 로컬 + Docker Compose(PostgreSQL) | 3인·2주 복잡도, 비용 0 | 설계 결정 | 배치 중 API p95 > 2초면 batch 프로세스 분리 |
| DEC-007 | 파일 전달·멱등 | 공유 디렉터리, `.tmp→rename→.done`, 파일명+sha256 파일 멱등, (site, txn_id) 거래 멱등, 파일당 JobInstance | 배치 재시작·중복 방지 단순화 | 설계 결정 | 다중 서버 배포 시 SFTP/오브젝트 스토리지 검토 |
| DEC-008 | AI 적용 범위 | 공고 요약(배치) + 후보 매칭(Tool Calling) 필수, 영향 분석 선택. AI는 읽기 전용, 사람 승인 | AI 필수 요건(R-09), 회수 판단의 책임은 사람에게 | 설계 결정 | AI 평가 지표 미달 시 규칙 매칭 강화·프롬프트 개선 |
| DEC-009 | 데이터 규모 | 기본 100만 행/1년, 품목 400+600, 부하 500만 | 노트북 환경·2주 | 설계 결정 | Baseline이 목표의 2배 이상 여유면 규모 상향 |
| DEC-010 | LLM 제공자 | Spring AI OpenAI 호환 스타터 + SSAFY GMS 게이트웨이, 기본 모델 `gpt-4.1-mini` | OpenAI 호환 API가 가장 널리 지원됨, 벤더 비종속. ③에서 GMS로 JSON 스키마·Tool Calling 동작 확인. 사용량은 필요한 만큼 쓰고 예비 키가 있다(팀 확인) | 확정(실호출) | 키 한도 소진 시 예비 키로 교체(설정값만 변경), 평가 지표 미달 시 상위 모델 비교 |
| DEC-011 | 권한 | 3역할 RBAC, 사용자 관리는 seed | 범위 축소 | 설계 결정 | 사용자 관리 요구 시 F08-03 |
| DEC-012 | 거래 유형·재고 정책 | §7.1 8종, 음수 불허·격리, 정정=상쇄 거래 | 정합성 단순화 | 설계 결정 | 실사 조정 필요 시 ADJUST 추가 |
| DEC-013 | 대용량 테이블 FK | 물리 FK 미사용, 검증 SQL로 정합성 확인 | 적재 성능 | 설계 결정 | 측정 결과 FK 영향 미미하면 추가 |
| DEC-014 | 인프라 제외 | Kafka/Redis/K8s/Prometheus/CI 미도입 | 검증된 병목 없음, 2주·3인 범위 | 설계 결정 | 병목 측정 시 재검토 |
| DEC-015 | 공고 연결 데이터 | 실제 공고 일부의 제품명·업체명을 가상 원재료/공급사로 사용, "가상 데이터" 표기 | AI 매칭 평가용 데이터 필요, 실제 업체 거래로 오인 방지 | 설계 결정 | 표기 누락 금지 |
| DEC-016 | I0490 수집 | CHNG_DT 증분(전일), 매일 19:30, 1,000건 페이지, 키 없으면 fixture | 공식 페이지 제약(INFO-700, ERROR-303/336) | 확정(공식 자료)+실호출 검증 필요 | 호출 제한 단위 확인 후 주기 조정 |
| DEC-017 | 팀 구성 | 3인: 윤수(처리 안정성)·예원(데이터 정합성)·찬솔(장애 복구) | 팀 확인(2026-12-14) | 확정(팀) | 담당 조정 시 WBS 재배정 |
| DEC-018 | 진행 방식 | 작업 ⓪~⑮마다 주담당 1명 + PR 교차 검수. STEP 3 핵심 데이터 통합은 단계마다 주담당 교대(윤수→예원→찬솔→윤수). 안정성 3축(처리 윤수·정합성 예원·장애 복구 찬솔) 책임과 교차 검증 | `docs/TEAM_PLAN.md` §1, §5. 핵심 기술 경험을 세 명에게 나누기 위해 | 제안(팀 합의 전) | 실제 속도·업무량에 따라 담당 조정 |
| DEC-019 | DB | MySQL 8.4 → PostgreSQL 18 | 거래 멱등 적재에서 `ON CONFLICT`가 키 충돌만 무시하고 `RETURNING`으로 새 행만 재고에 반영. 트랜잭션 DDL로 Flyway 실패 복구가 쉬움. 상세: `docs/logs/yunsu.md` 2026-12-14 | 제안(팀 합의 전) | §8.3 DDL, §10.3 Writer. ⑥ 전까지 팀 반대 시 MySQL로 되돌림 |

### 14.2 미확인·검증 필요 항목
1. 최종 발표·제출 일자, 제출 형식 (R-13)
2. I0490 호출 제한 2000의 단위, ERROR-336 실재현 (인증키 발급·래퍼·페이지·`total_count`는 2026-12-11 확인, §8.5)
3. ~~LLM 키 경로·모델·비용 한도~~ → 2026-12-11 해결: SSAFY GMS, `gpt-4.1-mini`, 사용량은 필요한 만큼 쓰고 예비 키가 있음(§10.4, DEC-010)
4. 팀원 가용 시간 (이름·역할은 2026-12-14 확정: DEC-017)
5. 발표 평가 기준 상세

### 14.3 변경 이력
| 버전 | 일자 | 내용 |
|---|---|---|
| v0.1 | 2026-12-10 | 최초 작성(Claude Code 초안). 참고자료 확인, 팀 확인 4건 반영 |
| v0.2 | 2026-12-11 | §13 역할·WBS·마일스톤을 `docs/TEAM_PLAN.md` 기준(작업 ⓪~⑮, 안정성 3축)으로 교체, DEC-018 추가, 없는 파생 문서(WBS.md·GANTT.md) 언급과 옛 WBS 번호 참조 갱신 |
| v0.3 | 2026-12-11 | 포트폴리오용 정리: §0 참고자료 확인 결과 삭제, §2 요구사항 대응표를 필수 요건 표로 압축(R-01~R-14 유지), 외부 과제 문서 참조를 프로젝트 관점 표현으로 정리, 상태 표기에서 작성 도구·개인 표현 제거, 별도 WBS·간트 문서 계획 폐기(`docs/TEAM_PLAN.md`가 대신함) |
| v0.4 | 2026-12-11 | ③ 외부 API·AI 검증: §8.5 I0490 응답 래퍼·결과 코드·값 형식 실호출 확인 반영, fixture 추가. §10.4 LLM 제공자(SSAFY GMS)·모델·측정값·프롬프트 v0 위치·개선점 추가. DEC-010 갱신, §14.2 2·3 갱신 |
| v0.5 | 2026-12-11 | ③ 후속: I0490 실제 키 확인 결과 반영(`total_count` 1 작음, 전체 약 400건, 정렬 없음, 증분에 오래된 공고 포함). AI-SUM 팀 결정 반영(`severityHint`는 AI 유지, 위해 유형에 `영업·신고 위반` 추가), 프롬프트 v1과 40건 평가 결과 추가, DEC-010 사용량 확정 |
| v0.6 | 2026-12-14 | 팀원 표기를 A/B/C에서 이름으로 변경(윤수·예원·찬솔), DEC-017 확정, §14.2-4 갱신 |
| v0.7 | 2026-12-14 | ⑤ 사전 결정: DB를 MySQL 8.4에서 PostgreSQL 18로 변경 제안(DEC-019). DEC-005·DEC-006, §10.3 Writer(`ON CONFLICT … RETURNING`), §11 기술 선택·구성도, 성능 측정 환경, 기준 시각의 DB 자료형 갱신. §8.3 DDL은 ④(예원)에서 변환 |
| v0.8 | 2026-12-14 | §10.7 외부 연동 설정(I0490·LLM 설정 키, 재시도·타임아웃 정책, 코드 경계) 추가, §8.5 URL을 https로 변경. Spring AI 2.0.x(Boot 4.1 호환)와 2.0 설정 키(`chat.model`·`chat.temperature`) 반영 |
| v0.9 | 2026-12-16 | F06-01: §10.7 LLM 설정을 실호출로 확정(Spring AI 2.0.3, `base-url`에 `/v1` 포함, 재시도는 `spring.ai.openai.max-retries=0`, 타임아웃 `spring.ai.openai.timeout`), §10.4 프롬프트 위치를 `backend/src/main/resources/prompts/`로 변경 |
| v0.9.1 | 2026-12-17 | #15 리뷰 반영: §10.4 `ai_summary` 저장 구조(AI-SUM 응답 그대로)와 `keyIdentifiers` 필수 값 검증 명시 |
| v0.10 | 2026-12-17 | F05-01·F06-01 DB 연결: §10.3 `recallNoticeJob` Step 구성을 구현대로 갱신(수집·반영 한 Tasklet, Step 대상은 DB 상태), §7.4 `ai_status` 전이 추가 |
| v0.11 | 2026-12-18 | F06-02: §10.4 AI-MATCH 구현 내용(Tool·입력·재요청·실패 횟수·실호출 결과)과 프롬프트 v1 위치, `ai_call_log` 프롬프트 ID·버전 분리, §10.3 aiMatchStep |
| v0.12 | 2026-12-23 | F06-02: §10.4 AI-MATCH 신뢰도 상한(Tool 결과로 확인한 제조업체 경로별 상한 없음/0.7/0.3), 프롬프트 v2 규칙(매입 0건·매입처 불일치 원재료 제외, 신뢰도 두 등급, 일치·차이 근거)과 실호출 확인 결과 |
| v0.13 | 2026-12-23 | F06-02: §10.4 `searchMaterials` 공급사명만으로 원재료 목록, 프롬프트 v3 규칙(이름 검색 0건이면 공급사 목록에서 물품으로 판단), AI-MATCH v1·v2·v3 평가 결과와 남은 개선점 |
