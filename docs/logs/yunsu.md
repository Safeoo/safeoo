# 윤수 개발 기록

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

## 2026-12-11 · ⓪ 저장소·문서 구조

### 구현
- 협업 기반 문서: `CLAUDE.md`(Git·PR 규칙, AI 개발 지침), `docs/CONVENTIONS.md`(코드·테스트 규칙), PR 템플릿, `docs/tasks/`·`docs/logs/` 양식
- 저장소 설정 파일: `.gitignore`, `.gitattributes`, `.env.example`, `README.md`
- 기존 문서 정리
  - `PROJECT_SPEC.md` v0.2~v0.3: §13 역할·WBS를 작업 ⓪~⑮·안정성 3축 기준으로 교체, DEC-018 추가, 요구사항 대응표를 필수 요건 표로 압축(R-01~R-14 유지), 작성 과정 기록(§0) 삭제
  - `docs/TEAM_PLAN.md`: 구조도·브랜치 방식 반영, 시한 규칙 삭제, 일회성 절(지금 할 일, 문서 이관 계획) 삭제
  - `PROJECT_OVERVIEW.md`는 저장소에서 제외(팀원 간 별도 공유, 내용은 명세와 중복)

### 결정과 이유
- **브랜치: `main`(보존) + `dev`(작업).** 작업 브랜치는 `dev`에서 분기해 `dev`로 PR(Squash). `main`은 최초 커밋 후 제출 전에 `dev`를 한 번 Merge commit으로 합친다.
  - `dev` → `main`을 squash하면 두 브랜치 기록이 갈라져 다음 합칠 때 충돌한다.
  - 기본 브랜치를 `dev`로 둬서 PR 대상이 자동으로 `dev`가 되고, 브랜치 자동 삭제에서 `dev`가 보호된다.
  - 브랜치 보호는 걸지 않는다. `main`·`dev` 직접 push 금지는 사람이 지킨다.
- **Flyway 파일 이름: 정수 번호 `V{번호}__{설명}.sql`.**
  - 버린 대안: 날짜·시각 번호(`V202612111400__...`). 이름은 안 겹치지만 먼저 만든 파일이 늦게 merge되면 이미 더 높은 버전이 적용된 로컬 DB에서 Flyway 검증이 실패해, 결국 rebase 때 이름을 바꿔야 한다.
  - 정수 번호는 겹치면 Flyway가 즉시 오류를 내서 드러나고, rebase 때 번호만 올리면 된다. `outOfOrder`는 켜지 않는다.
- **DDD 적용 안 함, 패키지는 명세 §11 계층형.**
  - 명세 §11과 R-02가 계층형 패키지 구조를 정하고 있고, 2주 일정에 애그리거트·리포지토리 추상화는 과하다.
  - 대신 규칙이 모이는 곳만 enum으로: 거래 8종 부호(`TxnType`), 상태 전이 표(`transitTo`). 상태 변경은 service에서 `transitTo`를 거친다.
- **승인: 작성자가 아닌 팀원이면 누구든.** 공통 영역은 2명, 개인 기능은 1명 이상. 담당자 지정 승인은 두지 않는다(계층형 패키지에서는 파일별 담당을 나누기 어렵다).
- **리뷰·merge 시한 규칙을 두지 않는다.** 일정 관리는 `docs/TEAM_PLAN.md` §2.1 일자별 목표로 한다.
- **커밋 범위에 `team` 추가**(협업 문서용), `spec`은 명세와 파생 문서.
- **`.gitignore`는 `/data/` 전체 제외.** 하위 폴더를 나열하면 `data/rejected/`처럼 빠뜨리는 폴더가 생긴다. `logs/` 패턴이 `docs/logs/`까지 제외하지 않도록 `!docs/logs/`로 되살린다.
- **PR 양식은 짧게, 형식보다 가독성.** 개요(작업·담당), 변경 사항, 설계 결정, 검증, 리뷰 요청·미해결, 체크리스트 3줄만 둔다. 처음 양식(절 8개, 체크 9개)은 ① PR을 쓰면서 읽기 어렵다고 판단해 줄였다. 비밀값·Flyway·기록 확인은 남겼다. 안정성 영향 표시도 뺐다: 리뷰어는 CLAUDE.md §4의 축 검수자 규칙으로 정하면 되고, 양식에 따로 적을 필요는 없다. 원칙은 `CLAUDE.md` §4, `docs/TEAM_PLAN.md` §8.3에 적었다.
- **공통 지침 원본은 `AGENTS.md`, `CLAUDE.md`는 `@AGENTS.md` 한 줄.** 팀원이 Claude Code가 아닌 도구(Codex 등)를 써도 같은 규칙을 자동으로 읽게 하려고. `AGENTS.md`는 여러 AI 도구가 공통으로 읽는 이름이고, Claude Code는 `CLAUDE.md`만 읽어서 import 한 줄을 남긴다. 원본이 하나라 두 파일 내용이 어긋나지 않는다. 버린 대안: 두 파일에 같은 내용 복사(어긋날 위험), 심볼릭 링크(Windows에서 깨짐).
- **별도 WBS·간트 문서를 만들지 않는다.** `docs/TEAM_PLAN.md`가 작업·담당·일정을 다루고, 명세 §13에 요약이 있다.

### 미해결
- 위 결정은 윤수 초안. 예원·찬솔 합의 필요.
- DEC-017(팀 구성)은 실제 인원 확인 후 갱신.

### 다음
- GitHub 저장소 생성, 최초 커밋 push, `dev` 생성·기본 브랜치 지정, 예원·찬솔 초대
- ① 데이터 설계

## 2026-12-11 · ① 데이터 설계 (CSV 계약)

### 구현
- `PROJECT_SPEC.md` §8.2 파일 계약 확정안: 파일명·seq·`.done` 규칙, 식별자 형식 표, 컬럼 표, 거래 유형별 조건부 컬럼 표, 오류 코드 표(파일 6종·행 12종)
- §7.1: TRANSFER_IN 거래 상대(출발 사업장) 추가, LOT 날짜 규칙, 수량 자릿수 규칙. §7.3: 파일 거부 사유를 §8.2 오류 코드로 연결
- `docs/samples/`: 정상 샘플 2개(F01 공장, D01 물류센터), 오류 샘플 1개(F02, 한 줄에 오류 하나), 검증 스크립트 `check_samples.py`, 설명 README

### 결정과 이유
- **식별자 형식**
  - 품목 `P0001~P0400`(완제품)·`M0001~M0600`(원재료): 첫 글자로 유형이 보이고, 명세 예시 `M0412`와 맞다.
  - LOT `{품목코드}-{제조일}-{순번}`: 품목코드가 들어가 전사 유일 → "`lot_no` 유일 범위" 질문이 풀린다(DB 키는 `(item_id, lot_no)` 그대로). 제조일이 들어가 회수 공고의 제조일로 LOT를 고르기 쉽다.
  - 거래 ID `{사업장}-T{순번9}`: 사업장이 들어가 전사 유일 → RETURN의 `ref_no`(원 납품 거래 ID)가 어느 사업장 거래인지 모호하지 않다.
  - 생산 번호 `PR-…`, 출고 번호 `SH-…`: 접두어로 `ref_no`의 종류를 바로 구분한다.
  - 공급사 `S001~S080`: 명세에 개수(80)만 있고 형식이 없어서 정함.
- **TRANSFER_IN에 출발 사업장 필수**: 이동 매칭(§7.2) 때 출고 번호뿐 아니라 출발지까지 맞는지 검증할 수 있다.
- **MATERIAL_RECEIPT·PRODUCTION_OUTPUT은 항상 날짜 필수**: "신규 LOT일 때만"이면 Processor가 DB를 봐야 필수 여부를 알 수 있다. 항상 보내게 하면 형식 검사는 Processor에서, 기존 LOT와의 비교만 Writer에서 하면 된다.
- **오류 코드를 §8.2 한 표로**: 여러 절에 흩어져 있던 코드(UNSUPPORTED_TYPE, TXN_CONFLICT 등)에 빠진 코드(MISSING_FIELD, INVALID_FORMAT, SITE_MISMATCH 등)를 더해 한 곳에 모음. 판정 단계(Processor/Writer)도 표시해 ⑨에서 그대로 쓸 수 있게 함.
- **한 행에 오류가 여럿이면 처음 판정된 코드 하나만**: `ingest_error`가 행당 코드 하나라서. 판정 순서를 명세에 적어 구현마다 결과가 달라지지 않게 함.
- **출고 1건 = LOT 1개로 생성**: 현재 DDL(`transfer` PK = `shipment_no`)에 맞춤. ④에서 예원이 바꾸면 시뮬레이터를 맞춘다.
- **샘플 위치 `docs/samples/`**: `/data/`는 Git 제외라 계약 예시를 둘 수 없다. 대량 데이터가 아니라 계약 예시·테스트 fixture라 커밋한다.

### 검증
- `python docs/samples/check_samples.py`: 정상 샘플 2개 오류 0건, 오류 샘플 15개 줄이 기대 코드와 모두 일치, 음수 잔량 0건, 이동 OUT 300 = IN 300, 생산 계보 확인. 최종 잔량 F01 M0412 750 / M0101 397.5 / P0123 150, D01 P0123 105 (손으로 계산한 값과 같음).
- 검증 스크립트가 실제로 잡아내는지 확인: CSV 수량 1바이트 변조 → `HASH_MISMATCH`, `.done` 행 수 변조 → `ROW_COUNT_MISMATCH`, EA 소수 규칙 삭제 → 12줄이 `INVALID_QTY` 대신 `NEGATIVE_STOCK`으로 바뀌어 실패. 셋 다 실패로 잡힘.

### 미해결
- RETURN이 참조하는 원 납품 거래가 없거나 반품 수량이 납품 수량을 넘는 경우: 지연 도착과 얽혀 있어 ⑩(예원, 정합성)에서 정한다.
- 같은 생산 번호의 OUTPUT과 CONSUME이 다른 파일로 따로 도착할 때 LOT 계보를 언제 만드는지: ⑩에서 정한다.
- 원재료 단위(KG/EA)별 품목 범위는 임시 규칙. ⑦ 마스터 데이터에서 확정.
- 검증 스크립트는 Python 3.9에서 실행 확인(명세의 시뮬레이터 기준은 3.11+).

### 다음
- ① PR 생성(검수 예원·찬솔), 12-14 오전 교차 검수 후 merge
- ⑤ 환경 구축, ⑦ 샘플 CSV·마스터 데이터

## 2026-12-11 · ⓪ 후속: PR merge 방식 변경

### 구현
- `AGENTS.md` §4·부록: 작업 브랜치 → `dev`도 Squash 대신 Merge commit으로 합치도록 변경

### 결정과 이유
- **모든 PR을 Merge commit으로.** `dev` → `main`이 원래 Merge commit이라 방식을 하나로 통일하면 버튼을 잘못 고를 일이 없다. PR #1도 이미 Merge commit으로 들어가 기록 모양이 일관된다. 각자의 커밋이 남아 누가 무엇을 했는지 기록으로 보인다.
- 대신 중간 커밋이 `dev`에 그대로 남으므로 기존 커밋 규칙(커밋 하나 = 변경 하나, 컴파일이 깨진 커밋 금지, 메시지 형식)을 지킨다. 새 규칙은 두지 않는다.
- 버린 대안: Squash 유지. PR당 커밋 하나로 깔끔하지만, `dev` → `main`과 방식이 달라 혼동되고 개인 커밋 기록이 사라진다.

### 다음
- GitHub Settings → Pull Requests에서 "Allow squash merging"을 끄면 버튼 실수가 없어진다(선택).

## 2026-12-14 · ⑤ 사전 결정: DB 선정 (MySQL → PostgreSQL)

### 구현
- DB 비교 후 PostgreSQL로 변경 제안. 명세 DEC-019 추가, DEC-005·§10.3·§11 등 MySQL 표기와 공통 지침(`AGENTS.md`, `docs/CONVENTIONS.md`, `docs/TEAM_PLAN.md`, `README.md`) 갱신 [PR #6](https://github.com/Safeoo/safeoo/pull/6)
- §8.3 DDL은 예원 영역이라 수정하지 않고, PostgreSQL 변환표를 PR #5에 제안한다.

### 결정과 이유
- **배경**: DEC-005에서 팀 공통 역량을 근거로 MySQL 8.4를 정했다. ⑤에서 DB를 처음 띄우기 전에, 이 프로젝트의 핵심 작업에 맞는지 다시 비교했다. 지금은 Flyway 파일(⑥)과 코드가 없어 바꾸는 비용이 가장 적다.
- **비교 기준**: 이 프로젝트에서 DB가 맡는 핵심은 거래 CSV의 멱등 적재와 재고 정합성이다(NFR-INT, 안정성 축 정합성(예원)·장애 복구(찬솔)).

  | 기준 | MySQL 8.4 | PostgreSQL 18 |
  |---|---|---|
  | 중복 거래 무시 | `INSERT IGNORE`: 중복 키 말고도 잘리는 값·잘못된 값을 경고로 바꾸고 그대로 넣는다(strict 모드여도) | `ON CONFLICT DO NOTHING`: 지정한 키 충돌만 무시하고 나머지 오류는 그대로 낸다 |
  | 새로 들어간 거래만 재고 반영 | 영향 행 수로 판단해야 하는데, 배치 재작성 옵션을 켜면 행별 결과를 잃는다 | `RETURNING`이 새로 들어간 행만 돌려준다. SQL 한 번으로 끝난다 |
  | Flyway 마이그레이션 실패 | DDL이 즉시 확정돼 스키마가 중간 상태로 남는다. 직접 정리하고 `repair`가 필요하다 | DDL도 트랜잭션이라 파일 단위로 전부 롤백된다 |
  | 잘못된 값 차단 | `sql_mode`에 따라 동작이 달라진다 | 기본이 엄격하다 |
  | 상태별 대기열 조회 (`AI_FAILED` 재시도 등) | 부분 인덱스 없음 | 부분 인덱스 |
  | 공고 원문·AI 응답 JSON | `JSON` | `JSONB`(인덱스 가능) |
  | 한글 품목명 검색 (AI 후보 매칭) | ngram FULLTEXT 기본 내장 | `pg_trgm` 확장. 유사도 검색이라 표기가 조금 다른 이름도 찾는다 |
  | LOT 계보 재귀 조회, 100만~500만 행 성능 | 충분 | 충분 |
  | Spring Batch·Flyway·MyBatis 지원 | 지원 | 지원 |
  | 팀 익숙함 | 세 명 모두 사용 경험 | 새로 익혀야 한다 |

- **판단**
  - 기술 기준으로는 PostgreSQL이 낫다. 차이가 나는 항목(중복 무시의 정확성, 새 행만 반영, 실패 후 복구)이 모두 이 프로젝트의 핵심 작업이자 안정성 축 정합성(예원)·장애 복구(찬솔)에 해당한다.
  - MySQL이 나은 점은 팀 익숙함과 한글 FULLTEXT 기본 내장이다. 한글 검색은 `pg_trgm`으로 대체할 수 있다. 익숙함의 차이는 우리가 쓰는 범위에서 작다고 봤다. MyBatis로 SQL을 직접 쓰고 대부분 표준 SQL이며, 다른 문법은 `ON CONFLICT`, `RETURNING`, IDENTITY 정도다.
  - 그래서 PostgreSQL을 고른다. 판단의 전제는 "학습 부담이 2주 일정을 위협하지 않는다"이고, 이 전제가 깨지면 아래 재검토 조건에 따라 되돌린다.
- **버린 대안**
  - MySQL 8.4: 위 표의 중복 무시·새 행 판별·DDL 롤백 문제. 우회는 가능하다(아무것도 바꾸지 않는 `ON DUPLICATE KEY UPDATE`, 임시 테이블 비교). 하지만 핵심 작업마다 우회 코드를 두게 된다.
  - MariaDB: MySQL과 같은 문제가 있고, 한글 검색용 ngram 파서가 기본으로 없다.
  - H2·SQLite: 동시 쓰기와 대량 적재에 맞지 않는다. 테스트에서 메모리 DB를 쓰지 않는 규칙(`docs/CONVENTIONS.md`)과도 맞지 않는다.
- **이 결정으로 정해지는 적재 방식** (§10.3, ⑨에서 구현. chunk 하나를 한 트랜잭션으로, **판정을 먼저 하고 INSERT는 나중에**)
  1. 기존 거래 조회: 같은 거래 ID의 원장 행과 `content_hash`를 비교한다. 같으면 중복(`dup_rows`+1), 다르면 `TXN_CONFLICT` 격리. chunk 안에서 같은 ID가 두 번 나오는 경우도 여기서 거른다.
  2. 음수 판정: 관련 `(site_id, lot_id)` 잔량을 `FOR UPDATE`로 조회하고, 파일 줄 순서대로 누적한다. 음수가 되는 행은 `NEGATIVE_STOCK` 격리하고 누적에서 뺀다(`docs/samples` 오류 샘플 15·16줄과 같은 규칙).
  3. 통과한 행만 `INSERT … ON CONFLICT (site_id, source_txn_id) DO NOTHING RETURNING …`
  4. 돌려받은 행만 `(site_id, lot_id)`별로 합산해 재고 UPSERT(`ON CONFLICT (site_id, lot_id) DO UPDATE SET qty = inventory_balance.qty + EXCLUDED.qty`), 계보·이동 갱신
  - INSERT를 먼저 하면 `NEGATIVE_STOCK`으로 격리할 행이 원장에 들어가고, 재처리 때 "이미 있는 거래"로 걸러져 영영 반영되지 않는다. 그래서 판정이 먼저다(PR #6 예원 리뷰).
  - 이 순서에서 중복은 1단계에서 거르므로, `RETURNING`은 새 행 판별의 주 수단이 아니라 동시 실행 같은 예외 상황의 최종 안전장치다. PostgreSQL을 고른 판단은 그대로다: 키 충돌만 정확히 무시하는 점과 트랜잭션 DDL은 이 순서에서도 장점이다.

### 주의 (⑨에서 지킬 것)
- **새 행 판별은 `RETURNING` 결과로만 한다.** PostgreSQL JDBC도 `reWriteBatchedInserts=true`이면 배치 결과가 행별 성공 여부를 주지 않는다(`SUCCESS_NO_INFO`). 그래서 JDBC 배치의 영향 행 수로 판단하지 않는다. chunk를 여러 행 INSERT 한 문장으로 보내고 `RETURNING` 행을 받는다.
- **재고 UPSERT 전에 chunk 안에서 `(site_id, lot_id)`별로 합산한다.** 한 문장의 `ON CONFLICT DO UPDATE`가 같은 행을 두 번 바꾸면 PostgreSQL이 오류를 낸다. 한 chunk에 같은 LOT 거래가 여러 건 있으면 이 경우가 생긴다. 합산은 2단계 음수 판정을 통과한 행으로만 한다. 합산만 하면 최종 잔량이 양수여도 중간 음수를 놓친다(PR #6 예원 리뷰).

### 검증
- 이 항목은 문서 결정이다. 실제 확인은 ⑤에서 한다.
  - PostgreSQL 18 컨테이너 기동과 앱 연결
  - `pg_trgm`으로 한글 품목명 유사도 검색 쿼리 실행

### 미해결
- 팀 합의 전이다(DEC-019 상태: 제안). 예원·찬솔 승인이 필요하다.
- §8.3 DDL 변환은 예원이 PR #5에서 반영해야 한다(`AUTO_INCREMENT`→IDENTITY, `ENUM`→`VARCHAR`+`CHECK`, `FULLTEXT ngram`→`pg_trgm` GIN, `JSON`→`JSONB`, `DATETIME`→`TIMESTAMP`, 테이블 안의 `INDEX`→`CREATE INDEX`). `CREATE EXTENSION pg_trgm`은 ⑥ `V1`에 넣도록 제안한다.
- 팀 전원이 PostgreSQL 기본 사용법(psql 접속, 문법 차이)을 익혀야 한다.

### 재검토 조건
- ⑥ Flyway 적용 전까지 팀이 학습 부담이나 일정 위험을 이유로 반대하면 MySQL로 되돌린다. 이 경우 위 MySQL 우회 방식을 §10.3에 적는다.
- ⑥ 이후에는 되돌리지 않는다. 테이블과 SQL이 쌓여 바꾸는 비용이 커진다.

### 다음
- ⑤ 환경 구축 (`feat/a-env-setup`)

## 2026-12-14 · ⑤ 프로젝트 환경 구축

### 구현
- `backend/`: Spring Initializr로 생성(Java 17, Spring Boot 4.1.3, Gradle, 패키지 `com.safeoo`). 의존성: Web MVC, Batch(JDBC), MyBatis, PostgreSQL, Flyway, Validation, Actuator
- `docker-compose.yml`: PostgreSQL 18, 시간대 Asia/Seoul, 상태 확인(`pg_isready`), 데이터 볼륨
- `docker/postgres/init/01-create-app-user.sh`: 앱 계정 생성, safeoo DB와 `public` 스키마의 소유자로 지정
- `application.yml`: `.env` 읽기, DB 연결, Flyway, Batch 메타 테이블, MyBatis, health
- `DatabaseConnectionTest`: PostgreSQL 18 연결, 세션 시간대 KST, Batch 메타 테이블 생성
- `AGENTS.md` §7 실행·빌드·테스트, `README.md` 실행 방법, `.env.example` DB 절, 명세 §11.1 버전 표기

### 결정과 이유
- **Spring Boot 4.1.3**: 명세에는 3.x였지만 Initializr가 4.0 이상만 제공한다. 4.2.0은 MyBatis 스타터(4.1.0)의 지원 범위(4.2.0 미만) 밖이라 4.1의 최신 안정판을 골랐다. Spring Batch도 6이 된다.
- **Batch 스타터는 `spring-boot-starter-batch-jdbc`**: Boot 4부터 기본 Batch 스타터는 DB 없이 메모리에 실행 정보를 둔다. 재시작(⑪)과 실행 이력 화면(F07-02)에는 DB에 저장하는 JDBC 방식이 필요하다.
- **Batch 메타 테이블은 Spring 스크립트로 생성(`initialize-schema: always`)**: Flyway 파일로 만들면 예원의 마이그레이션 번호와 섞인다. 이미 있으면 건너뛴다(테스트 2회 연속 실행으로 확인).
- **앱 시작 때 Job 자동 실행 끔(`spring.batch.job.enabled: false`)**: 실행은 스케줄러와 수동 실행 API가 맡는다.
- **설정값은 루트 `.env` 하나**: `docker compose`와 앱이 같은 파일을 읽는다(`spring.config.import`). 값이 한 곳에만 있어 어긋나지 않는다.
- **앱 계정 = DB 소유자(슈퍼유저 아님)**: Flyway의 테이블 생성과 `pg_trgm` 설치(신뢰 확장이라 소유자면 가능)는 되고, 다른 DB·서버 설정 권한은 없다.
- **JVM 시간대 KST·인코딩 UTF-8 고정(`build.gradle`)**: JDBC 세션 시간대가 JVM 시간대를 따른다. Windows의 Java 17 기본 인코딩이 CP949라 한글 소스·CSV가 깨질 수 있다.
- **`reWriteBatchedInserts=true`**: 적재 처리량을 위해 켰다. 행별 영향 수를 잃으므로 새 행 판별은 `RETURNING`으로만 한다(DB 선정 항목의 주의).

### 검증
- `docker compose up -d` → `healthy`, init 스크립트 실행 확인
- 앱 계정 확인: `safeoo_app`, 슈퍼유저 아님, safeoo DB 소유자, 시간대 Asia/Seoul, 서버 18.7
- `pg_trgm` 한글 확인(앱 계정으로 설치 → 확인 → 삭제): `similarity('백설 국내산 참기름','백설참기름')` 0.308, `'참기름'·'들기름'` 0.143, `'참기름'·'고추장'` 0.000. GIN 인덱스에서 `LIKE '%참기%'` 검색 성공. 기본 로케일 `en_US.utf8`에서 한글 trigram이 만들어진다.
- `./gradlew test`: 4개 통과(연결 테스트 3, contextLoads 1). `--rerun-tasks`로 한 번 더 실행해도 통과(메타 테이블이 있을 때 재시작)
- `./gradlew bootRun` → `/actuator/health` `UP`, db `UP`
- 경고 2개는 예상한 것: MyBatis 매퍼 없음, Flyway 마이그레이션 없음(⑥ 전)

### 미해결
- Spring Batch 6은 5와 API가 일부 다르다. ⑨부터 5 기준 예제를 그대로 쓰지 않는다(`AGENTS.md` §7).
- 찬솔: Spring AI는 Boot 4와 호환되는 버전을 골라야 한다.
- health 상세(`show-details: always`)는 로컬 확인용이다. F08 인증 때 다시 정한다.
- Testcontainers는 넣지 않았다. 지금은 Docker DB 하나로 충분하고, 배치 테스트가 늘어 DB 격리가 필요해지면 ⑨ 이후에 검토한다.

### 다음
- ⑦ 샘플 CSV·마스터 데이터 (⑥ DDL 확정 후 마스터 seed)

## 2026-12-14 · ⑦ 샘플·마스터 데이터

### 구현
- `simulator/generate_master.py` (F01-01): 사업장 25, 공급사 80, 납품처 500, 품목 1,000(완제품 400 + 원료 500 + 포장재 100), BOM 1,948행을 seed 42로 생성 → PostgreSQL seed SQL
  - 전체: `data/generated/master_seed.sql` (Git 제외, 언제든 다시 생성)
  - 테스트용(`--profile test`): `backend/src/test/resources/seed/master_test.sql` (커밋). 사업장 전체 + `docs/samples` CSV가 쓰는 코드 + 그 BOM 원재료
- `simulator/README.md`: 사용법, 규모, 고정값
- `docs/samples/check_samples.py`: 임시 마스터 규칙 대신 생성기의 실제 마스터(seed 42)로 검증

### 결정과 이유
- **원재료 단위 범위 확정**: `M0001`~`M0500` KG(원료), `M0501`~`M0600` EA(포장재). ①의 임시 규칙을 그대로 확정했다. 샘플과 검증 스크립트가 이미 이 규칙을 쓴다.
- **샘플 품목 값 고정**: `M0412`(공급사 S017, 소비기한 180일), `M0101`(S003, 90일), `P0123`(180일, BOM M0412 0.5·M0101 0.2). 무작위로 만들면 `docs/samples`의 공급사·제조일~소비기한·생산 투입량과 어긋난다.
- **바코드는 GS1 `20` 접두, 품목보고번호는 `V` 접두**: 실제 상품 번호와 우연히 같으면 회수 공고 규칙 매칭(바코드·보고번호)에서 가짜 후보가 생긴다. `20`~`29`는 매장 내부용 번호대라 실제 유통 바코드와 겹치지 않고, 실제 보고번호는 숫자뿐이다.
- **전체 seed는 커밋하지 않고 테스트용 작은 seed만 커밋**: 전체(약 200KB)는 생성물이라 다시 만들면 된다. 테스트는 Git만 받아서 돌아가야 하므로 테스트용은 커밋한다. 둘 다 같은 생성 결과에서 나와 값이 어긋나지 않는다.
- **ID는 코드로 찾아 넣는다**: `supplier_id`, BOM의 `product_id`·`material_id`를 SQL 안에서 코드로 조인한다. IDENTITY 값에 기대지 않아 넣는 순서나 기존 데이터에 영향받지 않는다.
- **⑨ 적재 테스트는 `docs/samples` CSV를 그대로 읽는다(제안)**: 복사본을 두면 두 곳이 어긋난다.

### 검증
- 같은 seed로 두 번 생성: SHA-256 동일(`91b38205…`). seed 7은 다른 해시
- 검증용 임시 스키마에 PR #5 DDL의 마스터 테이블 5개를 PostgreSQL 문법으로 만들어 두 seed를 모두 적재한 뒤 스키마 삭제
  - 전체: 사업장 25, 공급사 80, 납품처 500, 품목 1,000(PRODUCT/EA 400, MATERIAL/KG 500, MATERIAL/EA 100), BOM 1,948
  - 공급사 없는 원재료 0, BOM 없는 완제품 0, BOM에 완제품이 원재료로 들어간 행 0, 이름 중복 0
  - 소비기한: 원료 33~365일, 완제품 10~540일(명세 범위 안)
  - 고정값: M0101 S003 90일, M0412 S017 180일, P0123 180일, BOM 일치
  - 테스트용: 사업장 25, 공급사 4, 납품처 2, 품목 5, BOM 3
- `python docs/samples/check_samples.py`: 실제 마스터 기준으로 통과. 오류 샘플의 미등록 품목 `M9999`는 그대로 `UNKNOWN_CODE`

### 미해결
- 실제 테이블 적재는 예원의 ⑥(Flyway) 이후에 확인한다. 컬럼이 PR #5와 달라지면 생성기의 `to_sql`을 맞춘다.
- 품목 이름과 BOM은 무작위 조합이라 의미가 맞지 않을 수 있다(예: 소면에 대두유). 적재·정합성 검증에는 영향이 없다. 공고와 연결된 품목(F01-06)은 3-2(예원)에서 따로 만든다.
- 생성기는 Python 3.9에서 실행 확인(명세 기준 3.11+). 3.9 이상 표준 라이브러리만 쓴다.

### 다음
- ⑥ merge 후: 이 브랜치를 rebase, 실제 테이블에 seed 적재 확인, ⑦ PR
- ⑨ 3-1 기본 Batch 적재 (12-15)

## 2026-12-17 · ⑦ 마무리: 실제 테이블 적재 확인

### 구현
- ⑥ [PR #13](https://github.com/Safeoo/safeoo/pull/13) merge 후 `dev`로 rebase(충돌 없음). 코드 변경 없음. 생성기의 컬럼이 `V1__create_application_schema.sql`의 `site`·`supplier`·`customer`·`item`·`bom`과 그대로 맞았다.

### 검증
- `./gradlew test --rerun-tasks` 통과. 로컬 DB에 Flyway V1 적용(`success = t`)
- 전체 seed 재생성: SHA-256 `91b38205…`로 12-14와 같음. 테스트용 seed도 재생성해 커밋된 파일과 차이 없음
- 실제 V1 테이블에 두 seed를 각각 빈 테이블에 적재, 오류 없음
  - 전체: 사업장 25, 공급사 80, 납품처 500, 품목 1,000(PRODUCT/EA 400, MATERIAL/KG 500, MATERIAL/EA 100), BOM 1,948. 공급사 없는 원재료 0, BOM 없는 완제품 0, BOM이 잘못된 유형을 가리키는 행 0, BOM 수량 0 이하 0
  - 테스트용: 사업장 25, 공급사 4, 납품처 2, 품목 5, BOM 3. 고정값(M0101 S003 90일, M0412 S017 180일, P0123 180일) 일치
  - 확인 후 마스터 테이블을 `TRUNCATE … RESTART IDENTITY CASCADE`로 비웠다
- `python docs/samples/check_samples.py` 통과

### 주의
- seed 파일 안에 `BEGIN;`·`COMMIT;`이 있다. 바깥에서 `BEGIN … ROLLBACK`으로 감싸도 파일의 `COMMIT`에서 확정된다. 시험 적재 후에는 직접 비워야 한다.

### 다음
- ⑦ PR (검수 예원·찬솔)
- ⑨ 3-1 기본 Batch 적재

## 2026-12-17 · ⑧ 공통 UI + F08 인증·권한

### 구현
- 로그인(F08-01): Spring Security 세션 + CSRF 쿠키. `GET /api/auth/csrf`(204, no-store), `POST /api/auth/login·logout`, `GET /api/auth/me`. 로그인 때 세션 ID를 바꾸고 CSRF 토큰도 새로 받게 한다
- 권한(F08-02): `config/ApiAccessRules`에 §10.2 표의 역할을 그대로 옮겼다. 표에 없는 `/api/**`는 관리자도 403. 화면 경로·정적 파일은 열어 둔다
- 오류: 401 `AUTH_REQUIRED`, 403 `FORBIDDEN`·`CSRF_INVALID`를 §10.1 형식(`code·message·details·traceId`)으로. 로그인 실패는 `LOGIN_FAILED`(401)를 새로 두고 명세 §10.1에 추가
- 데모 계정: `DemoUserSeeder`가 앱 시작 때 `inventory`·`quality`·`admin`을 `DEMO_USER_PASSWORD`로 만든다(BCrypt). 비어 있으면 건너뛰고, 있는 계정은 건드리지 않는다
- 화면: `frontend/`에 Vue 3 + Vite. 공통 API 클라이언트(`src/api/client.js`), 역할별 메뉴·카드·화면 권한(`src/auth/roles.js`), 라우터 가드, 로그인·대시보드 틀·접근 제한·404, 나머지 메뉴는 "준비 중" 자리. 빌드 결과를 Spring이 정적으로 제공하고(`SpaWebConfig`), 화면 경로는 `index.html`로 돌린다
- 명세: 프론트를 Vue 3로 변경(DEC-005, §9, §11). AGENTS §5에 API·화면 등록 규칙, §7에 화면 실행 방법

### 결정과 이유
- 데모 비밀번호를 seed SQL이 아니라 환경변수로 받는다: 비밀번호 해시를 커밋하지 않고, Flyway 번호를 쓰지 않는다
- 모르는 API는 막는다(deny by default): 권한 등록을 빠뜨리면 바로 403이 나서 드러난다. 대신 새 API마다 `ApiAccessRules`·`ApiAccessRulesTest`에 한 줄씩 추가해야 한다
- CSRF 핸들러는 XOR 없는 `CsrfTokenRequestAttributeHandler`: 화면이 쿠키 값을 그대로 헤더에 싣는 명세 방식과 맞춘다
- 프론트는 한 저장소, 한 배포: API 호출을 `client.js` 한 곳에 모으고 서버 템플릿을 쓰지 않아 나중에 저장소를 떼어 내도 BASE만 바꾸면 된다
- CSRF_INVALID에서 요청을 자동으로 다시 보내지 않는다(§10.1: 토큰 재발급 후 재실행 안내). 세션까지 끊겼으면 로그인 화면으로

### 검증
- `./gradlew test --rerun-tasks`: 209개 통과(DB 테스트 포함). 권한 매트릭스는 §10.2 표 전 항목을 역할 3개로 확인
- `npm test` 21개 통과, `npm run build` 성공
- 실제 앱(bootRun)에 임시 비밀번호로 세 역할 로그인: `/me` 역할 일치, 남의 역할 API 403, 내 역할 API는 통과(아직 컨트롤러가 없어 404), 로그아웃 후 `/me` 401, 틀린 비밀번호 `LOGIN_FAILED`, CSRF 없이 로그인 `CSRF_INVALID`, 화면 경로 `/inventory`는 `index.html`, 없는 정적 파일은 404. 로그에 비밀번호 없음. 확인 뒤 임시 계정은 지웠다

### 미해결
- `dev`에서 `bootRun`이 I0490 설정에서 실패한다: `I0490Properties`의 기본값 `../fixtures/i0490/responses.json`을 `Path`로 바꾸다 오류(테스트는 통과, 실제 서버 시작만 실패). 이 브랜치와 무관하며 찬솔에게 전달. 확인할 때는 `SAFEOO_I0490_FIXTUREPATH`에 절대 경로를 주어 우회했다
- spring-security-test의 `csrf()` 도우미는 토큰 저장소를 테스트용으로 바꿔 실제 쿠키 발급을 가린다. 인증 테스트는 화면과 같이 `/api/auth/csrf`로 받은 값을 쓴다
- 프론트 테스트 DOM은 happy-dom(jsdom 29가 vitest 5에서 테스트를 모으지 못함)

### 다음
- ⑧ PR (검수 예원·찬솔), ⑨ PR #17 검수 반영

## 2026-12-17 · ⑨ 3-1 기본 Batch 적재

### 구현
- `fileScanJob(runAt)` scanStep(`FileScanTasklet`): `inbox/{SITE}/`에서 `.done`이 있는 CSV를 검사해 `ingest_file`에 등록. 파일 단위 오류 6종 전부
- `transactionIngestJob(fileId)`
  - loadStep(chunk): `FlatFileItemReader` → `ValidateProcessor`(검증기 묶음) → `TxnWriter`. 검증 오류는 Skip, `IngestSkipListener`가 `ingest_error`에 줄 번호·원문·코드로 남긴다
  - finalizeStep(`IngestFinalizeTasklet`): 건수 집계, `COMPLETED`/`COMPLETED_WITH_ERRORS`, `archive/{yyyyMMdd}/` 이동
  - `IngestFileJobListener`: 시작 시 `PROCESSING`, 실패 시 `FAILED`
- `IngestService.runOnce()`: 스캔 Job → `RECEIVED` 파일마다 적재 Job을 차례로. 스케줄러(⑫)·수동 실행 API(F07-03)가 부를 진입점
- 행 검증기 7개(`batch/ingest/validator`): 컬럼 수·필수 값(`MISSING_FIELD`), 형식(`INVALID_FORMAT`), `UNSUPPORTED_TYPE`, `SITE_MISMATCH`, 품목·거래 상대 `UNKNOWN_CODE`
- MyBatis 매퍼 4개(`dao/`, XML은 `resources/mapper/`), `TxnType`·파일 상태·오류 코드 enum, `IngestProperties`(`safeoo.ingest.data-dir`, `chunk-size`), `Clock` 빈

### 결정과 이유
- **⑩과의 경계**: 파일 단위 규칙(처리 안정성 축)과 적재에 꼭 필요한 행 검증만 ⑨에서 한다. 나머지 행 검증기, `TXN_CONFLICT`·`NEGATIVE_STOCK` 판정, 계보·이동은 ⑩. `RowValidator` 주석에 ⑩ 검증기가 들어갈 `@Order` 번호를 비워 두었다(450, 550, 560, 600번대, 700번대). 명세 §8.2 판정 순서를 지키려면 번호 사이에 넣으면 된다.
- **적재 Job은 scanStep이 아니라 `IngestService`가 띄운다**: 명세 §10.3은 "scanStep이 파일별 ingest Job 순차 실행"이다. Tasklet 트랜잭션 안에서 다른 Job을 실행하면 그 Job의 chunk 트랜잭션이 바깥 트랜잭션에 합류해 chunk 단위 커밋이 깨진다. 명세 문구 수정은 공통 문서라 별도 PR로 제안한다.
- **Writer 순서**: LOT 생성(입고·생산만, `ON CONFLICT DO NOTHING`) → chunk의 LOT ID를 한 번에 조회 → 원장 여러 행 `INSERT … ON CONFLICT DO NOTHING RETURNING` → 돌려받은 행만 (site, lot)별 합산해 잔량 UPSERT. DB 선정 항목의 "⑨에서 지킬 것" 두 가지(새 행은 `RETURNING`으로만, 합산 후 UPSERT)를 지켰다. ⑩은 LOT 조회와 INSERT 사이에 판정 단계를 넣는다.
- **잔량 UPSERT는 (site, lot) 순으로 정렬해 보낸다**: 동시에 도는 Writer(⑫ 이후)끼리 행 잠금 순서가 같아 교착이 생기지 않게.
- **없는 LOT를 가리키는 거래(입고·생산 외)는 Writer에서 `UNKNOWN_CODE`로 격리**: 명세에 코드가 없다. 지연 도착이면 F02-06 재처리 대상이다. 정식 규칙은 ⑩에서 예원과 정한다.
- **건수는 loadStep ExecutionContext에 센다**(`ingest.okRows`, `ingest.dupRows`): `inventory_txn`에 `file_id` 인덱스가 없어 파일마다 `count(*)`하면 원장이 커질수록 느려진다. ExecutionContext는 chunk 커밋 때 같이 저장되어 재시작 후에도 이어진다. finalizeStep은 마지막 loadStep 실행(`getLastStepExecution`)에서 읽는다. 오류 수는 `ingest_error`(인덱스 `ix_err`)에서 센다. `정상 + 중복 + 오류 ≠ 전체`이면 경고 로그.
- **파일 해시·행 수는 스트림으로 한 번에**(`IncomingFileStats`): 100만 행 초기 파일을 메모리에 올리지 않는다.
- **형식 검증기가 DB 컬럼 길이·수량 자릿수(DECIMAL(15,3))를 막는다**: 긴 값이 Writer까지 가면 chunk 전체가 DB 오류로 실패해 적재가 멈춘다. 행 하나의 문제는 행 하나만 격리한다.
- **컬럼 수가 틀린 줄도 Reader에서 예외를 내지 않고** `malformed` 행으로 넘겨 `INVALID_FORMAT` 격리.
- **파일 이동은 커밋 뒤**(`TransactionSynchronization.afterCommit`): 커밋 전에 옮기면 커밋 실패 시 DB는 처리 전인데 파일이 사라진다.
- **스캔은 같은 이름의 기존 파일부터 본다**: 거부된 파일이 같은 이름으로 다시 오면 `file_name` UNIQUE 위반으로 스캔 전체가 멈춘다. `DUPLICATE_FILE`·`FILE_CONFLICT`는 등록할 수 없어 로그만 남기고 `rejected/`로 옮긴다(명세는 "로그만"이지만 inbox에 두면 매 스캔 다시 걸린다).
- **`content_hash`**: 표준화한 14개 값(앞뒤 공백 제거, 단위 대문자, 수량 끝 0 제거)을 이어 SHA-256. `1000.000`과 `1000`, `kg`와 `KG`는 같은 내용. ⑨는 저장만 하고 비교(`TXN_CONFLICT`)는 ⑩. 정의를 바꾸면 이미 적재한 거래와 비교가 어긋나므로 ⑩에서 확정 후 고정한다.

### 검증
- `./gradlew test` 전체 통과. 적재 관련 테스트
  - 단위: `TxnTypeTest`(8종 부호), `IngestFileNameTest`, `ValidateProcessorTest`(코드마다, 판정 순서, 해시 표준화), `IncomingFileStatsTest`(줄바꿈·CRLF·64KB 넘는 파일 해시)
  - 통합 `TransactionIngestJobTest` 9개(실제 PostgreSQL, chunk 3으로 여러 chunk·chunk 안 같은 LOT 합산까지)
    - 정상 샘플 2개: 잔량 F01 M0412 750 / M0101 397.5 / P0123 150, D01 P0123 105 (①에서 손으로 계산한 값). §12.2 부모 참조·원장=잔량·음수 0건
    - 같은 파일 재전달 → `DUPLICATE_FILE`, 같은 이름 다른 내용 → `FILE_CONFLICT`, 둘 다 등록 0·잔량 그대로
    - 같은 거래 8건을 새 파일명으로 재전송 → `ok 0, dup 8`, 원장 8건 그대로
    - 헤더·행 수·해시·파일명 위반 4종 → `REJECTED`와 코드, 원장 0건, `rejected/`로 이동. `.done` 없는 파일은 등록 안 함
    - 오류 샘플 F02: 2·3·4·5·7줄 기대 코드 일치, 정상 6 + 중복 1 + 오류 9 = 16, 원장=잔량
- 테스트가 실제로 잡는지 로직을 망가뜨려 확인(CONVENTIONS §3.6): 잔량 UPSERT 제거 → 4개 실패, chunk 안 합산 틀리게 → 4개 실패, 중복 수 안 세기 → 1개 실패. 원복 후 통과

### 미해결
- ⑩(예원)에게 넘길 것: 오류 샘플의 나머지 줄은 지금 이렇게 동작한다. 6·9·10·12줄은 LOT가 없어 `UNKNOWN_CODE`(기대: 각 `INVALID_SITE_FOR_TYPE`·`MISSING_FIELD`·`INVALID_FORMAT`·`INVALID_QTY`). 8·11·13·14·16줄은 적재됨(16줄로 M0200 잔량 -30). 17줄은 중복으로 셈(기대 `TXN_CONFLICT`)
- 사업장 간 파일 순서: 처리 순서가 `site_id, file_seq`라 D01 파일이 F01보다 먼저 오면 D01 이동 입고가 없는 LOT(`UNKNOWN_CODE`)가 된다. 지연 도착 규칙과 함께 ⑩
- `.done`을 읽을 수 없을 때 맞는 코드가 명세에 없어 `HASH_MISMATCH`로 거부했다. `.done`의 `file` 값은 검사하지 않는다
- 인용부호 안에 줄바꿈이 있는 CSV는 스캔 행 수(줄 수)와 `.done` rows(파이썬 csv 레코드 수)가 달라진다. 지금 생성기는 그런 값을 만들지 않는다
- ⑪(찬솔): 거부된 파일을 고쳐서 같은 이름으로 다시 보내면 `DUPLICATE_FILE`/`FILE_CONFLICT`가 된다(재처리 규칙 필요). 재시작 시 ExecutionContext 건수가 실제로 이어지는지 검증 필요
- ⑫: 원장 INSERT 한 문장에 행당 파라미터 11개라 chunk를 크게 키우면 PostgreSQL JDBC의 한 문장 바인드 파라미터 한도(32,767로 알려져 있음, 드라이버 버전별로 ⑫에서 확인)를 넘을 수 있다(32,767 기준 chunk 2,979부터). chunk를 키울 때 INSERT를 나눠 보내야 한다
- 테스트(`IngestTestDb`)가 로컬 Docker DB의 업무 테이블과 Batch 이력을 비운다(CONVENTIONS §3.4)
- 명세 §10.3 문구(scanStep이 적재 Job 실행) 수정 제안 PR

### 다음
- #16 merge 후 `dev`로 rebase, ⑨ PR (검수 예원·찬솔). merge 커밋에 `baseline-3-1` 태그
- 대량 생성기 → 기준선 측정 → ⑫

## 2026-12-19 · ⑨ 리뷰 반영 (PR #17)

### 구현
- 예원 리뷰: `QtyValidator`(`INVALID_QTY`: 0 이하, EA 소수), `UnitValidator`(`UNIT_MISMATCH`) 추가. ⑩으로 넘기려던 검증이지만, 음수 수량은 출고가 재고를 늘리므로 ⑨에서 막는다
- 예원 리뷰: 파일 처리 순서를 `site_id, file_seq`에서 파일명의 생성 시각 → `site_id` → `file_seq`로 변경
- `dev`로 rebase

### 결정과 이유
- **`received_at`이 아니라 파일명의 생성 시각**: `received_at`은 스캔 트랜잭션의 시각이라 한 번에 스캔한 파일이 모두 같다.
- **시각이 같으면 `site_id` 순**: 시뮬레이터는 하루치 F01·D01 파일에 같은 시각을 쓴다. `file_id`로 가르면 폴더 이름순이라 D01이 먼저 처리된다.

### 검증
- `./gradlew test` 전체 134개 통과(별도 임시 DB). 두 수정을 되돌리면 관련 테스트 3개가 실패하는 것을 확인
- 오류 샘플 F02: 11·12줄 `INVALID_QTY`, 13줄 `UNIT_MISMATCH`. 전체 16 = 정상 4 + 중복 1 + 오류 11

### 미해결
- 위 12-17 항목의 "⑩에게 넘길 것" 중 11·12·13줄과 "사업장 간 파일 순서"는 해결. 다음 스캔에야 도착하는 파일(지연 도착)은 여전히 ⑩
- ⑪(찬솔): `FAILED` 파일이 inbox에 남은 채 다시 스캔되면 `DUPLICATE_FILE`로 `rejected/`에 옮겨져 재시작할 수 없다. 스캔 직후 앱이 종료돼 `RECEIVED`로 남은 파일도 같다
- `.env`의 `SAFEOO_AI_ENABLED`가 비어 있으면 기본값 `true`가 적용되지 않아 앱이 뜨지 않는다(찬솔에게 공유)

## 2026-12-19 · 데이터 폴더 기본 경로 시작 실패 수정

### 문제
- #17 merge 후 `dev`에서 기본 설정으로 `bootRun`하면 `safeoo.ingest.data-dir`(`../data`) 바인딩에서 시작이 실패했다. `Path` 타입은 웹 리소스 경로로 먼저 해석되고, 내장 Tomcat이 `/../data`를 거부한다
- ⑨에서 놓친 이유: 통합 테스트가 절대 경로(임시 폴더)를 쓰고, 앱을 기본 설정으로 띄워 보지 않았다

### 결정과 이유
- `dataDir`을 문자열로 받고 `inboxDir()` 등에서 `Path`로 바꾼다. #25의 `I0490Properties`와 같은 방식
- 테스트는 내장 Tomcat을 띄운다. 모의 서블릿 환경(`MockServletContext`)에서는 고치기 전 코드도 통과해 버그를 잡지 못했다

### 검증
- 고치기 전 `IngestPropertiesTest` 2개 실패 → 고친 뒤 전체 136개 통과(별도 임시 DB)
- 실제 앱을 기본 데이터 경로로 시작해 health `UP` 확인. `I0490Properties`의 같은 문제는 #25 전이라 fixture 경로를 절대 경로로 줘서 우회

## 2026-12-19 · ⑫ 3-4 처리 안정성·대량 적재

### 구현
- `simulator/generate_bulk.py`: 1년치 100만 행(사업장별 파일 25개) 생성. 잔량 ≥ 0과 이동 짝을 쓰기 전에 검사
- `IngestScheduler`: `safeoo.ingest.cron`(기본 10분, `INGEST_CRON`으로 변경, `-`면 끔)마다 `IngestService.runOnce()`
- `IngestLock`: 적재가 이미 돌고 있으면 건너뛴다. 수동 실행 API(F07-03)는 `IngestAlreadyRunningException`을 409로 바꾸면 된다
- 스케줄러 스레드 2개: 긴 적재가 다른 주기 작업을 막지 않게

### 결정과 이유
- 동시 실행 방지는 실행 이력의 상태가 아니라 PostgreSQL advisory lock으로 한다. 앱이 강제 종료되면 이력에는 "실행 중"이 남아 적재가 영영 막히지만, advisory lock은 DB 연결이 끊기면 풀린다
- chunk는 1000을 유지한다. 5000이 5% 빨랐지만 각 1회 측정이라 오차일 수 있고, chunk가 크면 실패할 때 다시 할 양이 는다

### 처리량 Baseline (NFR-PERF-01: 100만 행 ≤ 30분)

| chunk | 적재 Job 합계 | 처리량 | 가장 긴 파일 |
|---|---|---|---|
| 1000 | 251.7초 | 3,974행/초 | 23.9초 |
| 5000 | 238.2초 | 4,198행/초 | 24.6초 |

- 조건: 실제 앱의 스케줄러로 적재(파일 25개 순차), 1,000,001행, 새 DB, 각 1회. 개발 PC(8코어), Docker PostgreSQL 18 기본 설정(메모리 4GB), 앱 힙 1GB
- 두 측정 모두 오류 행 0, 음수 재고 0, 원장 합계 ≠ 잔량 0. 파일이 뒤로 갈수록 느려지지 않았다

### 검증
- `./gradlew test` 138개 통과. 잠금을 끄면 동시 실행 방지 테스트가 실패하는 것을 확인

### 미해결
- ⑩(음수 재고·충돌 판정)과 ⑪(재시작)이 Writer에 들어오면 처리량이 달라진다. merge 후 같은 파일로 다시 잰다
- 배치 실행 중 조회 API 응답(NFR-PERF-03)은 ⑭에서 측정

## 2026-12-19 · F07-02 배치 실행 이력·오류 화면

### 구현
- API(관리자): `GET /api/ops/jobs`·`/jobs/{executionId}`·`/files`·`/files/{fileId}`·`/errors`. Batch 메타 테이블과 `ingest_file`·`ingest_error`를 읽기만 한다
- 화면 SCR-10(`OpsView.vue`): Job 이력 → 파일 상태 → 오류 행. 탭·필터·페이지는 주소에 둔다
- 처리량(rows/s) = 읽은 행 수 ÷ Job 실행 시간(NFR-PERF-01과 같은 기준). 실행 중이면 비운다

### 결정과 이유
- `FailureCauseListener`: 실패한 Job의 종료 메시지를 가장 안쪽 원인으로 바꿔 저장한다. Batch는 스택 트레이스를 2,500자까지만 저장해 DB 오류가 잘리고 "Unable to process chunk"만 남았다
- 실행과 파일은 Job 파라미터 `fileId`로 잇는다. `ingest_file.job_execution_id`에는 마지막 실행만 남아 재시작 전 실패 실행에서 파일을 찾을 수 없다
- 실행의 오류 수는 파일의 `error_rows`를 쓴다. Writer가 격리한 행(미등록 LOT)은 Batch skip 수에 들어가지 않는다
- `ApiAccessRulesTest`는 컨트롤러를 띄우지 않는다. 전부 띄우면 새 컨트롤러가 생길 때마다 서비스 빈이 없어 깨진다

### 검증
- `./gradlew test` 전체 307개(별도 임시 DB), `npm test` 26개 통과
- 실제 앱에 관리자로 로그인해 Job 이력·단계·파일·오류 행 화면 확인, 로그인하지 않으면 401

### 미해결
- 수동 실행·재처리 버튼은 F07-03. 공고 수집 Job(`recallNoticeJob`, 찬솔)에는 `FailureCauseListener`를 붙이지 않았다

## 2026-12-21 · F07-02 리뷰 반영 (PR #31)

### 구현
- 예원 리뷰: 실행 목록의 "오류" 한 열(`errorCount`)을 둘로 나눴다
  - `skipCount`(건너뜀, 이 실행): 그 실행의 Step skip 합계. 실행별 값
  - `fileErrorRows`(파일 오류, 누적): `ingest_file.error_rows`. 같은 파일의 실행은 모두 같은 값
- 화면 SCR-10 실행 목록 열도 "건너뜀(이 실행)"·"파일 오류(누적)"로 나눴다

### 결정과 이유
- 전에는 파일의 마지막 실행만 `error_rows`(누적), 그 전 실행은 skip 수(실행별)를 써서 기준이 섞였다. 재시작하면 첫 실행의 오류가 두 번 세어졌다(예: 3 + 5 = 8로 보이지만 실제 5)
- 실행별로 정확한 오류 수(Writer 격리 행 포함)는 `ingest_error`에 실행 번호가 있어야 한다. 공통 DB 변경이라 이번에는 하지 않고, 기준을 나눠 보여 주는 것으로 끝낸다

### 검증
- 테스트 추가·수정: `OpsHistoryApiTest`
  - 재시작: chunk 3, F02의 5번째 chunk에서 원장 INSERT를 실패시킨 뒤 같은 파라미터로 재시작. 두 실행의 `fileErrorRows`는 같고(파일 전체), skip 합은 Writer 격리 행을 뺀 오류 수와 같다(중복 없음)
  - 단독 적재: `skipCount` = 11 − Writer 격리 행, `fileErrorRows` = 11
  - `OpsView.test.js`: 두 열이 따로 보이고, 파일이 없는 실행은 "—"
- `./gradlew test` 전체 310개, `npm test` 27개 통과(로컬 Docker DB)
- 테스트가 실제로 잡는지 확인: 실행 목록 SQL을 예전 방식(마지막 실행만 `error_rows`)으로 되돌리면 `OpsHistoryApiTest` 2개(재시작, 단독 적재)가 실패. 원복 후 통과
- `.env`의 `SAFEOO_AI_ENABLED=false`로 돌리면 `RecallNoticeJobTest` 5개가 실패한다(AI 단계가 꺼짐). 테스트는 `true`(기본값)로 돌려야 한다

### 미해결
- Writer가 격리한 행(미등록 LOT)은 실행별 skip 수에 잡히지 않는다. 실행별 오류 수가 필요하면 `ingest_error`에 실행 번호를 두는 안을 ⑪·F07-03과 함께 제안한다

## 2026-12-21 · F07-01 운영 대시보드

### 구현
- `GET /api/ops/dashboard`(`OpsDashboardController` → `OpsDashboardService`): 역할에 허용된 카드만 돌려준다(§3.2 F07 행, §9.1)
  - 재고관리: 재고 요약·임박·불일치 / 품질관리: 재고 요약·신규 공고·검토 대기 / 관리자: 5개. 순서는 §10.1 기본 정렬
  - 카드마다 `count`, `dataAsOf`, `filter`(연결 목록의 쿼리 파라미터 그대로), `feedWarning`. 임박 카드는 `expiredCount`(만료 LOT, 임박에서 제외)
  - `freshness`: 미수신·지연·순번 누락 사업장 수와 `warning`
- 화면 SCR-02(`DashboardView.vue`): "준비 중"을 실제 건수로. 기준 시각(KST), 최신성 경고 배지·안내, 로딩 스켈레톤, 0건, 오류 후 다시 조회. 카드를 누르면 `filter`를 쿼리로 넘긴다
- `roles.js` 카드에 API 카드 `key`를 붙였다

### 결정과 이유
- **재고 카드 3개는 상세 목록과 같은 조회(`InventoryQueryService`)를 같은 초기 필터로 부른다**: 인수 조건이 "카드 수치 = 상세 화면 건수"다. 같은 SQL을 따로 쓰면 목록 쪽이 바뀔 때 어긋난다. total·dataAsOf를 그대로 쓴다(size 1로 불러 행은 버린다)
- **임박 카드는 기준일(오늘 KST)을 filter에 명시한다**: 카드를 본 뒤 자정이 지나 목록을 열어도 같은 기준일로 센다(§9.1 "카드와 같은 기준일")
- **신규 공고 기간**: 6일 전 00:00 KST ~ 조회 시각, `first_seen_at` 기준(수정은 제외). 계산한 시작·종료를 `firstSeenFrom`·`firstSeenTo`로 넘긴다(§10.2 `/api/notices` 파라미터 이름)
- **공고 카드 기준 시각**: 공고 최초 수집·변경 시각과 마지막 `recallNoticeJob` 완료 시각 중 늦은 것. 검토 대기는 후보 검토 시각(`reviewed_at`)까지 포함(§10.1)
- **최신성 경고는 재고 카드에만**: 재고 카드의 원천은 사업장 파일이고, 공고 카드의 원천은 식약처 수집이라 사업장 수신 상태와 무관하다
- 카드 건수와 기준 시각이 같은 시점을 보도록 REPEATABLE READ 한 트랜잭션에서 읽는다

### 검증
- `OpsDashboardApiTest` 6개(실제 PostgreSQL, Clock 2027-05-15 10:00 KST 고정). 기대값은 §9.1 정의와 샘플에서 계산
  - 샘플 F01·D01 적재 후: 재고 요약 2(F01, D01), 임박 3(M0412 05-19, P0123×2 06-12), 만료 1(M0101 03-01), 불일치 2(MISMATCH·OVERDUE, RECEIVED 제외)
  - 신규 공고 2(경계: 05-09 00:00 포함, 05-08 23:59:59와 10:00:01 제외, 기간 밖에서 수정된 공고 제외), 검토 대기 2(PENDING 후보 2개인 공고도 1건, REJECTED만 있는 공고 제외)
  - 재고 카드 3개를 카드 filter로 연 목록 API의 total·dataAsOf와 비교, 역할별 카드, 빈 DB 0건, 최신성 경고가 `/api/freshness`와 일치
- 로직을 망가뜨려 확인: 검토 대기를 후보 수로 → 실패, 신규 공고를 수정 시각으로 → 실패, 만료를 임박 조건으로 → 처음엔 통과(임박·만료가 우연히 둘 다 2). 기준일을 옮겨 임박 3·만료 1이 되게 테스트를 보강한 뒤 실패 확인. 프론트는 카드 링크에서 filter를 빼면 실패
- `./gradlew test` 316개, `npm test` 47개 통과, `npm run build` 성공

### 미해결
- 공고 목록 API(F05-02, 찬솔)가 아직 없다. 목록을 만들 때 신규 공고·검토 대기를 이 카드(`OpsDashboardMapper`)와 같은 조건으로 세야 카드 = 목록 total이 된다. 쿼리 이름은 §10.2대로 `firstSeenFrom`·`firstSeenTo`(ISO-8601, +09:00)와 `candidateStatus=PENDING`
- `match_candidate`에 생성 시각이 없어, 수동 추가 후보(F06-05)가 생긴 시각은 검토 대기 기준 시각에 반영되지 않는다. 필요하면 `created_at` 추가를 공통 DB 변경으로 제안
- 재고 요약 카드는 행 수만 보여 준다. §9.1의 "재고 수량 합계"(EA·KG) 별도 지표는 넣지 않았다

## 2026-12-21 · 거부 파일 사유 로그

### 구현
- `FileScanTasklet`: 파일을 거부할 때마다 WARN 한 줄에 사유(기대값·실제값), 조치, 옮긴 폴더(절대 경로)를 남긴다
  - 형식: `파일 거부|파일 미등록 {코드} {파일명} | 사유: … | 조치: … | 파일 위치: …`
  - 중복·충돌: 기존 `file_id`와 상태(충돌이면 두 해시 앞 12자). 행 수: `.done`과 실제. 해시: 두 해시 앞 12자. 헤더: 실제 첫 줄(160자까지). 사업장: 등록된 사업장 수
- `RejectionAction`: 거부 원인별 조치 문장. 시연 준비에서 나온 원인으로 나눈다
  - DUPLICATE_FILE: 이미 적재 완료 → DB 초기화 후 넣기 / 적재가 끝나지 않음(RECEIVED·PROCESSING·FAILED) → Job 이력에서 앞선 실패 확인
  - 미등록 사업장: 사업장 0곳 → 마스터 먼저 등록 / 있으면 → 폴더 이름 확인
  - 헤더: UTF-8 BOM이면 엑셀 등으로 저장한 것 / 아니면 컬럼 순서
  - 행 수·해시·`.done` 형식: 생성 뒤 파일이 바뀜 → 시뮬레이터로 다시 생성

### 결정과 이유
- 팀원 PC에서 같은 순서로 해도 파일이 계속 `rejected/`로 가는데, 로그가 `파일 거부 HASH_MISMATCH x.csv: .done sha256과 실제 해시가 다름`뿐이라 원인을 찾지 못했다. 특히 DUPLICATE_FILE·FILE_CONFLICT는 `ingest_file`에 행을 만들지 않아 운영 화면에도 남지 않고 로그가 유일한 기록이다
- 조치 문장은 로그에만 둔다. `ingest_file.message`(운영 화면, VARCHAR(500))에는 기존 `코드: 사유` 형식을 유지하고 사유만 자세히 했다. 화면에서는 사유를 보고, 할 일은 터미널 로그에서 본다
- `rejected/`에 사유 파일(`.reason`)을 함께 두는 안은 하지 않았다. 폴더 계약(§7.1)에 없는 파일이 생긴다. 필요하면 별도로 제안

### 검증
- `RejectionActionTest` 8개(Spring 없음), `TransactionIngestJobTest`에 2개 추가하고 1개 보강(로그를 `OutputCaptureExtension`으로 확인)
  - 중복: `상태=COMPLETED`와 DB 초기화 안내 / 계약 위반: `.done rows=7, 실제 8`, 해시 앞 12자, BOM, 옮긴 폴더 / 마스터 없음: `등록된 사업장 0곳`과 마스터 등록 안내
- 로그에서 조치를 빼면 로그 테스트 3개가 실패하는 것을 확인하고 되돌림
- `./gradlew test` 326개 통과. 로컬 시연 데이터를 지우지 않도록 같은 컨테이너에 `safeoo_test` DB를 만들고 `DB_NAME=safeoo_test`로 실행

### 미해결
- ⑪(`feat/chansol-ingest-recovery`)이 merge되면 적재를 기다리는 파일(RECEIVED·PROCESSING·FAILED)은 DUPLICATE_FILE로 옮기지 않는다. 그때 `RejectionAction.duplicate`의 해당 분기는 쓰이지 않게 되니 함께 정리한다
- 테스트가 로컬 Docker DB의 업무 테이블을 비운다(`IngestTestDb`). 시연 데이터가 있을 때는 `DB_NAME=safeoo_test`로 돌린다. AGENTS.md §7에 적을지는 팀과 정한다

## 2026-12-22 · ⑮ 부하 테스트 계획과 AWS 인프라 설계

### 구현
- `docs/infra/LOADTEST_PLAN.md`: 부하 테스트 목적·설정·시나리오·지표·판단 기준·재측정 조건·해석 시 한계
- `docs/infra/ARCHITECTURE.md`: AWS 배포·부하 테스트 인프라(사양, 네트워크, 비밀값, 모니터링, 비용, 생략한 것, 구조 개선 후보)
- `docs/infra/diagrams/`: draw.io 구성도 두 장(설명용, 제출용). AWS 공식 아이콘, PNG 포함

### 결정과 이유
- 부하 방식: VU 기반(`ramping-vus`) + think time 1초. 사람이 화면에서 조회하는 서비스라 "응답을 보고 다음 행동"에 가깝다. 병목 신호는 VU가 늘어도 TPS가 오르지 않는 정체 지점. 10분 연속 증가 + 2분 유지. 처음엔 요청률 기반(`ramping-arrival-rate`)으로 썼다가 바꿨다
- 로컬은 스크립트 검증만 하고, 기준값·개선·재측정은 AWS에서 같은 조건으로 한다(로컬 DB와 RDS는 CPU가 달라 비교 불가)
- 목표: 30 TPS(TPS = 초당 정상 처리 건수), 평균 ≤ 200ms, p95 ≤ 1초(NFR-PERF-03). 200ms는 Little 법칙(30 × 0.2 = 처리 중 요청 6개)과 p95 1초 대비 여유로 잡았다. 커넥션 풀 사용률로 해석하지 않는다
- 사양: 앱 c6i.large, RDS db.m7g.large, 부하 발생기 c6i.large. 측정 대상과 발생기 모두 비버스트형(CPU 크레딧 변수 제거). 테스트할 때만 apply, 끝나면 destroy. 30시간 약 $13.80(추정)
- 프론트: S3 + CloudFront. 한 도메인 아래 `/api/*`는 Internal ALB(VPC origin, 캐시 안 함, 쿠키·헤더 전달), 나머지는 S3(OAC). 세션 쿠키 + CSRF 쿠키 방식이라 같은 출처를 유지해야 코드 변경이 없다
- SPA 경로: 라우터가 history 모드라 CloudFront Function으로 처리. 배포 전체에 걸리는 "오류 응답 → index.html"은 API 403·404까지 HTML로 바꾸므로 쓰지 않는다
- k6도 CloudFront를 거친다(실사용 경로). 보조로 ALB 직접 측정을 한 번씩 해 CloudFront 구간을 분리한다
- 세션: 수평 확장 실험은 ALB 스티키 세션으로 충분하다(서버에 묶인 상태는 로그인 세션뿐, CSRF는 쿠키). Redis 세션은 Auto Scaling·무중단 배포·장애 전환이 목표가 되면 검토하는 후보로 남겼다
- 배치 중복: `IngestLock`(PostgreSQL advisory lock)과 `safeoo.ingest.cron=-`로 이미 막혀 있다. 확장 시 배치는 1번 EC2에서만(적재 파일이 로컬 폴더)
- 비밀값은 Terraform state 밖에: RDS 마스터는 RDS 관리(Secrets Manager), 앱 계정은 CLI로 Parameter Store에 생성

### 검증
- 구성도는 draw.io CLI로 PNG를 내보내 겹침을 확인하고 고쳤다
- 외부 리뷰 피드백을 항목별로 검토해 반영(k6 쿠키 유지, 발생기 사양, 보조 측정, 지표 확대, 해석 한계)하고, 이미 해결된 것(배치 중복, 앱 전용 계정)과 범위 밖(운영 이중화, WAF)을 구분했다

### 미해결
- 명세와 다른 점: 클라우드 배포(§1 제외 범위), AWS에서 프론트 분리(§11 배포 단위). 명세 반영은 별도 PR로 제안
- 앱 내부 지표(Hikari·Tomcat·GC)를 CloudWatch로 보내려면 백엔드에 Micrometer 의존성 추가가 필요하다. 팀 공유 후 별도 브랜치
- RDS PostgreSQL 18 지원 여부, Terraform의 CloudFront VPC origin 지원 버전 확인 필요

## 2026-12-22 · ⑮ k6 부하 테스트 스크립트와 로컬 스크립트 검증

### 구현
- `loadtest/`: k6 스크립트. `smoke.js`(동작 확인), `load.js`(VU 0 → `MAX_VUS`, 10분 증가 + 2분 유지, think time 1초), `batch-concurrent.js`(배치 실행 중 일정 VU), `tools/timeline.py`(CSV를 30초 구간 표로 바꾸고 저하 지점 표시)
- `docs/evidence/perf/01-local-script-check.md`: 로컬 스크립트 검증 결과

### 결정과 이유
- **로컬은 스크립트 검증만 한다.** 로컬 DB는 CPU 16스레드, RDS는 2 vCPU라 수치를 비교할 수 없다. 기준값·개선·재측정은 모두 AWS에서 같은 조건으로 한다
- **부하 방식은 VU 기반(`ramping-vus`) + think time 1초.** 사람이 화면에서 조회하는 서비스라 "응답을 보고 다음 행동"에 가깝다. 병목 신호는 VU가 늘어도 TPS가 오르지 않는 정체 지점이다. 처음에 요청률 기반(`ramping-arrival-rate`)으로 썼다가 바꿨다
- VU마다 한 번 로그인(CSRF 쿠키 → JSON 로그인)하고 `noCookiesReset: true`로 세션을 유지한다. 반복 1회 = 조회 1건 + think time. 로그인 요청은 `kind=auth`로 태그해 TPS에서 뺀다
- LOT 추적(25%)은 `setup()`에서 실제 LOT(납품된 제품 LOT과 그 원료 LOT)을 모아 쓴다. 없는 LOT을 조회하면 빈 결과가 바로 나와 부하가 작게 잡히기 때문이다. 회수·공고(5%)는 품질 담당 권한이고 데이터가 없어 재고에 합쳤다
- 비밀번호는 `LOADTEST_PASSWORD` 환경 변수로만 받는다. 실행할 때 `.env`의 `DEMO_USER_PASSWORD`를 넘긴다
- 로컬 데이터는 별도 DB `safeoo_load`와 폴더 `data/load/`에 둔다(백엔드 테스트가 로컬 DB를 비우므로)

### 검증
- smoke: API 8종 × 3회, 조회 24건 200, 로그인은 처음 한 번만. `noCookiesReset`을 끄면 401
- `load.js` 짧게(`MAX_VUS=20`, 1분 증가): 반복 1회 평균 1.11초(조회 약 0.1초 + think 1초), 오류 0. `timeline.py` 판정 동작 확인
- 100만 건 적재 9분 20초(약 1,790행/초), 불일치·음수 재고 0

### 미해결
- 로컬 참고: 약 30 TPS 근처에서 DB CPU 포화, 무거운 쿼리 `countSummary`·`findLots`·`findDataAsOf`(`InventoryMapper`, 재고 화면 담당 영역). AWS에서 같은 병목이 보이면 협의 후 개선
- 로컬 Docker `/dev/shm` 64MB 부족으로 병렬 쿼리 500 오류. `docker-compose.yml`에 `shm_size` 추가를 별도 제안
- AWS 본 측정 전에 3분 탐색 측정으로 `MAX_VUS`를 조정한다

### 리뷰 반영: 로그인 실패를 따로 판정 (PR #43)
- 리뷰: 로그인 실패 시 `fail()`은 그 반복만 끝내고, 로그인은 `kind=auth`라 조회 오류율에서 빠진다. 실패한 VU는 조회를 보내지 않아 실제 부하가 줄어도 결과에 드러나지 않는다
- 추가로 발견: 실패하면 `sleep(THINK)`에 닿지 못해 다음 반복이 바로 다시 로그인했다. 로그인은 비밀번호 해시 검증으로 비싸서 재시도 자체가 부하가 된다
- 반영
  - 로그인 실패율: 판단 기준 1% 미만, 5% 초과 시 자동 중단(시작 1분 유예)
  - 요약에 `loginCount`(정상이면 최대 VU 수 + setup 1과 비슷), `loginFailRate` 추가
  - 실패하면 think time만큼 쉬고 `fail()`
- 검증(로컬, `safeoo_load`): smoke 통과(로그인 2회 = setup + VU 1), 짧은 load(VU 10)에서 로그인 11회·실패율 0, 틀린 비밀번호로 VU 5개를 돌리면 재시도가 VU당 초당 약 1회이고 62초에 로그인 기준 초과로 자동 중단

## 2026-12-22 · ⑮ AWS 배포 인프라(Terraform)와 배포 스크립트

### 구현
- `infra/terraform/`: VPC(AZ a·c, public·private), Internal ALB, 앱 EC2(c6i.large), 부하 발생기 EC2(c6i.large), RDS PostgreSQL 18(db.m7g.large, Single-AZ, AZ a 고정), S3 2개(프론트, 산출물), CloudFront(VPC origin, OAC, SPA Function), CloudWatch 대시보드, Budgets(이메일 넣을 때만). 설계는 `docs/infra/ARCHITECTURE.md`(PR #42)
- `infra/scripts/`: `deploy-backend.sh`, `deploy-frontend.sh`, `load-data.sh start|status|finish`, `run-loadtest.sh`. SSH 없이 SSM으로 원격 실행
- `infra/cloudwatch/agent-config.json`: EC2 메모리 지표

### 결정과 이유
- 비밀값은 Terraform state 밖에 둔다. RDS 마스터는 RDS가 Secrets Manager에서 관리, 앱 비밀값 두 개(`/safeoo/app/db-password`, `/safeoo/app/demo-user-password`)는 CLI로 Parameter Store에 직접 만든다. 이 값은 destroy해도 남는다
- AWS에서 I0490은 `http` 모드(키 없음). 공고 수집 자동 스케줄이 없어 측정 중 외부 호출이 없다. `fixture` 모드는 저장소의 `fixtures/` 폴더가 필요해 쓰지 않는다
- RDS는 메이저 버전 `18`만 지정 → AWS 기본 마이너 18.3이 생성됨

### 검증 (2026-12-22, 실제 AWS)
- `terraform apply` 55개 생성, 앱 DB 계정 생성, 백엔드·프론트 배포, ALB 헬스 통과
- CloudFront 경유: 화면 경로 새로고침 200(`index.html`), 로그인 전·없는 API는 401 JSON, CSRF 204 → 로그인 200, 재고·대시보드·최신성·추적 API 200(0.05~0.15초), `JSESSIONID`·`AWSALB` 쿠키 유지
- 실제 배포에서 잡은 문제: terraform에 Git Bash 경로가 넘어감, SSM 결과 대기 무한 루프, S3에 JS가 `text/plain`으로 올라감, I0490 fixture 파일 없음 → 모두 수정
- 같은 날 `terraform destroy`로 전부 삭제(데이터 적재 전이라 스냅샷 없음)

### 다음 작업 (다른 PC에서 이어서)
1. 준비: JDK 17, Node 22, Python, Git Bash, Terraform 1.9+, AWS CLI v2, Session Manager 플러그인, (로컬 검증용) k6·Docker. `aws configure`(서울 `ap-northeast-2`). AWS CLI·terraform이 PATH에 없으면 스크립트 실행 전에 `export TERRAFORM=<terraform.exe 경로>`와 PATH에 AWS CLI 폴더 추가
2. `infra/terraform`: `cp terraform.tfvars.example terraform.tfvars`(Budgets 이메일), `terraform init` → `plan` → `apply`(약 15분, 이후 시간당 약 $0.46)
3. 앱 DB 계정 생성(`infra/terraform/README.md` §3) → `infra/scripts/deploy-backend.sh` → `deploy-frontend.sh` → CloudFront 주소로 로그인 확인
4. 데이터: `python simulator/generate_bulk.py --rows 1000000 --out data/load/staging` → `infra/scripts/load-data.sh start` → `status`로 진행 확인 → `finish`(정합성) → RDS 스냅샷(`safeoo-load-1m`)
5. 측정: PR #43(k6)이 merge된 뒤 rebase. `run-loadtest.sh smoke` → `run-loadtest.sh load cloudfront MAX_VUS=150 RAMP=3m HOLD=0s`(탐색) → 본 측정 → `docs/evidence/perf/02-aws-baseline.md`
6. 끝나면 `terraform destroy`. 다음에는 `db_snapshot_identifier = "safeoo-load-1m"`로 복원

### 미해결
- PR #42(설계), #43(k6) 리뷰 중. 이 브랜치는 둘이 merge된 뒤 rebase해서 PR
- `load-data.sh`, `run-loadtest.sh`는 실제 AWS에서 아직 실행하지 않았다(가짜 명령으로 원격 스크립트 문법만 확인)
- 앱 내부 지표(Micrometer → CloudWatch)는 백엔드 변경이라 팀 공유 후 별도 브랜치

### 리뷰 반영: 지표 노출, k6 종료 코드, 적재 마무리 검증 (PR #46)
- 지표 노출: 앱 EC2 환경 변수 `MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE=health,metrics`가 `application.yml`보다 우선해 #49의 `/actuator/prometheus`를 닫고 있었다(Prometheus 지표가 없던 때 `/actuator/metrics`로 보려고 넣은 줄). 지우고 노출 범위는 `application.yml`에서만 정한다
- `run-loadtest.sh`: 원격이 k6 종료 코드를 출력만 하고 성공으로 끝나 실패가 호출자에게 전달되지 않았다. 원격은 결과를 S3에 올린 뒤 k6 코드로 끝내고, 로컬은 실패해도 결과를 먼저 내려받은 다음 같은 코드로 끝낸다(원격에서 바로 실패하면 `set -e`로 내려받기 전에 멈추기 때문). 나중에 Jenkins CD가 이 코드로 성공·실패를 판단한다
- `load-data.sh finish`: 적재가 끝났는지 확인하지 않아, 적재 중에 실행하면 앱을 재시작하고 덜 적재된 상태로 스냅샷을 남길 수 있었다
  - 재시작 전: inbox가 비었는지, 실행 중인 `transactionIngestJob`이 없는지(매분 도는 파일 확인 Job은 제외), 기록된 파일 수 ≥ 올린 CSV 수, 모두 `COMPLETED`·`COMPLETED_WITH_ERRORS`인지. 하나라도 아니면 아무것도 바꾸지 않고 실패
  - 재시작 후: 거래 합계 = 잔량, 음수 재고 0이 아니면 실패. 성공했을 때만 스냅샷 명령 안내
- 검증(가짜 aws와 로컬 `safeoo_load`): 원격 `finish` 스크립트를 로컬 DB에 실행해 정상(거래 1,000,001, 불일치 0, 음수 0), inbox에 CSV 남음, 올린 CSV가 기록보다 많음, 정합성 어긋남(조건을 뒤집어 시험)을 확인. `run-loadtest.sh`는 k6 코드 0·99·107과 원격 실행 실패(코드 파일 없음 → 1)가 그대로 전달됨
- 실제 AWS 실행은 다음 apply 때 확인

## 2026-12-23 · ⑮ 로컬 Prometheus·Grafana 지표 수집과 대시보드

### 구현
- `infra/monitoring/`: Prometheus(5초 수집)·Grafana를 Docker로 구성. 루트 `docker-compose.yml`(공통 환경)과 분리, 127.0.0.1에만 열고 로컬 전용으로 로그인 없음
- 대시보드 2개: "Safeoo 앱 성능"(Prometheus: TPS·평균·p95·오류율, API별, Hikari, Tomcat, JVM, 배치), "Safeoo 인프라 (CloudWatch)"(CloudFront·ALB·앱 EC2·RDS·부하 발생기)
- CloudWatch 데이터 소스는 AWS SDK 기본 자격 증명(EC2는 IAM 역할, 로컬은 `docker-compose.aws.yml`로 `~/.aws` 읽기 전용 연결)

### 결정
- 역할 분담(예원): 앱이 지표를 내보내는 설정(Prometheus 레지스트리, `/actuator/prometheus` 노출, 응답 시간 히스토그램, Tomcat MBean)은 예원, 수집·화면·AWS 구성은 윤수. 접점은 `/actuator/prometheus` 하나
- 기준값 측정 전에 지표 수집을 갖춘다. 개선 전후를 같은 도구로 비교하기 위해
- TPS·응답 시간은 `/api/auth/**`를 빼고 계산(k6 `kind:query`와 같은 기준). 5xx가 없을 때 오류율이 비지 않게 `or vector(0)`
- (PR #45 리뷰 반영) 성공·실패 기준을 k6와 통일: 성공 2xx·3xx, 실패 4xx·5xx(`outcome` 라벨), 평균·p95는 성공 응답만. 처음에는 5xx만 실패로 세어 401 같은 4xx가 TPS에 들어가고 지연이 낮게 보일 수 있었다
- (PR #45 리뷰 반영) p95 기준이 배치 여부로 다르므로(1초/2초) 배치 상태 카드, "p95 ÷ 적용 기준" 판정, 1초·2초 기준선, 배치 구간 음영을 추가

### 검증
- 앱 쪽 설정을 로컬에서만 임시 적용(커밋 안 함) 후 k6 `load.js`(VU 20, 3분): 수집 대상 up, 배치 패널을 뺀 19개 패널 값 표시를 캡처로 확인
- CloudWatch: 데이터 소스 상태 OK, 변수 조회·패널 쿼리 형식 확인. 값 확인은 AWS 배포 때
- 최신 dev 백엔드 테스트 422개 통과(`DB_NAME=safeoo_test`)

### 미해결
- 예원 PR(지표 내보내기) merge 전에는 dev 앱에서 수집 대상이 down
- (해결) 배치 지표 이름은 실제로 `spring_batch_job_active_seconds_count`였다. 추정한 이름이 틀려서, 테스트 DB에 적재를 돌려 확인하고 고쳤다
- AWS 모니터링 EC2와 배포 스크립트는 `feat/yunsu-aws-deploy`에서 추가

## 2026-12-23 · ⑮ AWS 모니터링 EC2(Prometheus·Grafana)

### 구현
- Terraform: 모니터링 EC2(t3.small, public 서브넷 a), 보안 그룹(들어오는 규칙 없음, 앱 8080으로만 수집), IAM(SSM, CloudWatch 읽기, EC2 태그 조회, 산출물 버킷 `monitoring/*` 읽기). `monitoring_enabled`로 끌 수 있음
- `infra/scripts/deploy-monitoring.sh`: `infra/monitoring`을 S3로 올리고, 앱 EC2 사설 IP로 AWS용 `prometheus.yml`을 만들어 모니터링 EC2에서 `docker compose up`. Grafana는 Session Manager 포트 포워딩으로만 봄

### 결정
- 모니터링을 앱·부하 발생기와 다른 EC2에 둠: 측정 대상과 자원을 나누기 위해. 측정 대상이 아니라 버스트형(t3.small) 허용. Jenkins를 함께 올리면 t3.medium 이상
- IMDSv2 홉 제한 2: 컨테이너 안 Grafana가 IAM 역할로 CloudWatch를 읽기 위해

### 검증
- `terraform validate`, `plan` 통과(64개 생성, 모니터링 관련 8개 추가). 생성되는 AWS용 Prometheus 설정은 `promtool check config` 통과
- 실제 apply·배포는 다음 AWS 측정 때(Docker 설치 user data, 포트 포워딩, CloudWatch 값 표시 확인 필요)

### 미해결
- `infra/monitoring`은 PR #45에 있어 이 브랜치에는 아직 없음. #45가 dev에 merge된 뒤 이 브랜치에 dev를 반영해야 `deploy-monitoring.sh`가 동작
- 구성도(`docs/infra/diagrams`)에 모니터링 EC2 반영 필요(PR #42 쪽)

## 2026-12-23 · ⑮ 로컬 Jenkins CI

### 구현
- `infra/jenkins/`: Jenkins를 내 PC Docker로 실행(127.0.0.1:8081). JDK 17(Gradle 툴체인)·Node 22 포함 이미지, Configuration as Code로 관리자·자격 증명·작업을 코드로 관리
- 멀티브랜치 파이프라인 `Safeoo CI`: dev와 PR만, 2분마다 저장소 확인(webhook 없음). PR은 dev와 합친 결과로 빌드하고 결과를 PR 체크로 남김
- `Jenkinsfile`: 백엔드 테스트(실제 PostgreSQL, CI 전용 DB `safeoo_ci`) → 프론트 테스트 → 프론트 포함 jar 빌드·보관

### 결정
- 로컬 Docker(A안): 추가 비용 없음, 들어오는 연결이 없어 방화벽·webhook 설정이 필요 없음. 대신 PC가 켜져 있을 때만 동작
- CI 전용 DB 분리: 테스트가 DB를 비우므로 개발용 `safeoo`·`safeoo_test`와 나눔. 실행기 1개로 빌드끼리도 겹치지 않게
- 비밀값은 Docker secrets(`/run/secrets`)로만 전달: 컨테이너 환경 변수에 없어 빌드 로그·환경에서 보이지 않음. GitHub 토큰은 `infra/jenkins/.env`(Git 제외)
- CI는 AI 설정을 덮어쓰지 않음: `SAFEOO_AI_ENABLED=false`를 넣었더니 기본값(AI 구현)을 전제로 한 테스트 18개가 실패했다. 테스트는 가짜 서버를 써서 외부 호출이 없다

### 검증
- 검증 전용 설정(로컬 저장소를 읽기 전용으로 붙임, 커밋 안 함)으로 이 브랜치의 `Jenkinsfile` 실행: 백엔드 422개 통과, 프론트 13개 파일 통과, jar 보관, 2분 12초
- 설정 적용 확인: 작업 생성, 자격 증명 2개, 익명 접근 403, 비밀값이 환경 변수에 없음, 저장소 확인 동작(dev는 `Jenkinsfile`이 없어 대상 아님)
- 실제 GitHub 토큰으로 PR 체크 표시는 사용자가 토큰을 넣은 뒤 확인

### 미해결
- dev에 `infra/jenkins/Jenkinsfile`이 들어가야 dev·PR 빌드가 시작됨
- 저장소가 현재 공개(PUBLIC)라 읽기는 토큰 없이도 됨. 토큰은 PR 체크 표시에 필요
- CD(AWS 배포)는 배포 스크립트가 dev에 들어간 뒤 추가

### 리뷰 반영: 빌드 에이전트와 CI 전용 DB 컨테이너 (PR #48)
- 리뷰: 모든 PR이 같은 `safeoo_ci`를 쓰는 점, 컨트롤러가 자격 증명을 가진 채 직접 빌드하는 점, CI DB 계정이 개발 계정과 같은 점
- 구조 변경: 컨테이너 3개로 분리
  - 컨트롤러: 실행기 0개(빌드 안 함), 비밀값은 여기만
  - 빌드 에이전트: SSH로 연결, 비밀값 없음. CI DB 비밀번호는 백엔드 테스트 단계에서만 받음
  - CI 전용 DB: 에이전트만 닿는 내부 네트워크, 계정 `safeoo_ci`(DB 소유자, 관리자 아님), 메모리(tmpfs)
- 결정
  - 계정만 나누지 않고 DB 컨테이너를 분리: Jenkins가 개발 DB에 접근할 경로 자체를 없앰. 개발 DB가 꺼져 있어도 CI가 돎
  - 빌드별 DB는 만들지 않음: 에이전트 실행기가 1개라 빌드가 동시에 돌지 않는다. 실행기를 늘릴 때 검토
  - 에이전트 연결은 SSH: 인바운드 에이전트는 접속 비밀값을 미리 알 수 없어 에이전트에 관리자 권한을 주거나 수동 복사가 필요함
  - SSH 키와 CI DB 비밀번호는 `init-secrets.sh`가 `secrets/`(Git 제외)에 무작위로 생성
- 문제 해결
  - 에이전트가 SSH 키를 거부: `jenkins/ssh-agent` 이미지가 `/run`을 볼륨으로 잡아, 그 아래 마운트한 공개 키 파일이 가려졌다. `/etc/jenkins-agent/`로 옮김
  - 백엔드 테스트 2개 실패(`IngestSchedulerTest`, 컨텍스트 로드 실패): 원인은 "remaining connection slots are reserved". dev 반영으로 테스트가 435개가 되면서, 캐시된 Spring 컨텍스트들의 커넥션 풀 합이 기본 한도 100을 넘었다. CI DB의 `max_connections`를 300으로 올림
- 검증: PR-48 빌드 #3이 `build-agent`에서 통과(백엔드 435개, 프론트 14개 파일·74개, jar 보관). GitHub 체크 pass. 컨트롤러·에이전트 컨테이너 환경 변수에 비밀값 0, CI DB는 PC 포트 노출 없음
- 정리: 개발 DB 컨테이너에 만들었던 `safeoo_ci` DB 삭제
- 남은 것: 테스트가 늘면 로컬 개발 DB(한도 100)에서도 같은 연결 부족이 날 수 있음. 팀에 공유 필요

## 2026-12-23 · ⑮ AWS 기준값 측정(개선 전)

- 결과 문서: `docs/evidence/perf/02-aws-baseline.md` (그림 8장, 표 A·B·C)
- 흐름: apply(64개) → 앱 DB 계정 → 백엔드·프론트·모니터링 배포 → 100만 건 적재·정합성 확인 → 스냅샷 `safeoo-load-1m` → smoke → 탐색 → 본 측정(VU 0→60) → P6(CloudFront/ALB, VU 10) → P5(배치 중, VU 10)
- 결과: 최고 12.1 TPS(VU 26), VU 14에서 p95 1초 초과, 본 측정은 6분에 자동 중단. 오류 0
- 병목 후보: RDS CPU(정체 구간 98~100%). 앱 CPU 3%, 부하 발생기 1%. Hikari 10개 포화·대기는 쿼리가 느린 결과
- 원인 쿼리: `InventoryMapper` 재고 조회가 DB 시간의 94%. `findLots`가 사업장 조건을 마지막에 적용해 호출당 약 55만 블록을 읽음(부하 없을 때 358ms)

### 결정
- 본 측정 최대 VU를 150 → 60: 탐색에서 VU 24 부근 정체. 10분 증가 구간에 정체 지점을 넓게 담기 위함
- P5·P6을 VU 36 → 10: VU 36은 배치 없이도 한계를 넘어 비교가 안 됨
- Grafana 인프라 대시보드 대신 CloudWatch를 직접 조회해 그림 작성(변수 치환 문제)
- 개선은 쿼리 우선. 앱 서버 수평 확장은 DB 병목에서 효과 없음. `InventoryMapper`는 F03 담당 영역이라 협의 후 수정

### 문제 해결
- 모니터링 배포 실패: Git Bash `/tmp`를 Windows AWS CLI가 못 찾음 → 임시 파일을 `data/` 아래로(`3e26c70`)
- `pg_stat_statements` 확장이 DB에 없음: 측정 환경에서 마스터로 생성. 재측정 절차에 넣어야 함
- AWS CLI가 k6 로그의 ✓ 문자를 cp949로 출력하다 오류: `PYTHONIOENCODING=utf-8`로 실행

### 미해결
- P5 배치가 실제 적재가 아님: 추가 데이터의 `txn_id` 형식을 잘못 바꿔 전부 `INVALID_FORMAT`. 재측정 때 생성기로 유효한 추가 데이터를 만들어 다시 잰다
- Grafana 인프라 대시보드 변수 미치환, CloudFront 변수 기본값이 다른 배포를 가리킴
- 재측정은 스냅샷 `safeoo-load-1m`에서 복원해 시작(배치 실험이 남긴 오류 행 제외)

## 2026-12-23 · ⑮ Jenkins 배포(CD)

- 수동 배포 작업 `Safeoo 배포 (AWS)`(`safeoo-deploy`, `infra/jenkins/Jenkinsfile.deploy`): 테스트 → 백엔드 빌드 → `deploy-backend.sh`·`deploy-frontend.sh` → CloudFront로 화면 200·API 401 확인
- 매개변수: `BRANCH`(기본 dev, merge 전 확인용), `TARGET`(both/backend/frontend), `RUN_TESTS`

### 결정
- 자동 배포는 하지 않음: AWS는 측정할 때만 띄우므로 버튼으로 실행
- AWS 자격 증명은 기존 것을 그대로 사용(사용자 결정). `sync-aws.sh`가 `~/.aws/credentials` 사본을 `secrets/`에 넣고, 컨트롤러에 Docker secret → Jenkins 파일 자격 증명으로 등록. 에이전트는 배포 단계에서만 받음(`withCredentials`)
- 에이전트에는 Terraform 상태가 없어, `common.sh`가 `TF_OUTPUTS_FILE`(`terraform output -json`)을 읽을 수 있게 함. 로컬 실행은 그대로 `terraform output`

### 문제 해결
- 처음 만든 배포 작업이 목록에 안 보임: JCasC의 Job DSL이 설정 파일을 만든 시점이 Jenkins의 작업 목록 로드와 겹침. JCasC 다시 읽기로 해결, README에 적음
- 백엔드 배포가 재시작 1초 만에 끝남: ALB가 아직 이전 상태를 healthy로 보고 있어 `wait target-in-service`가 바로 통과. 앱 EC2 안에서 새 프로세스 health UP을 기다리게 수정

### 검증
- 빌드 #1(both, 테스트 켬): 백엔드 테스트 통과, 프론트 83개 통과, 배포 후 화면 200·API 401. 앱 EC2에서 새 jar로 재시작된 것 확인(jar 06:28:18, 서비스 시작 06:28:20)
- 빌드 #2(backend, 테스트 끔): 새 프로세스 health UP 20초 이내 → ALB 확인 → 화면 200·API 401
- 에이전트 컨테이너 환경 변수에 AWS 값 0

## 2026-12-23 · ⑮ 성능 개선 1: 재고 LOT 조회(`findLots`) 사업장 먼저 거르기

- 대상: AWS 기준값에서 DB 시간 35%였던 `InventoryMapper.findLots`(F03 담당자와 협의 후 수정)
- 변경: `FROM_BALANCES`의 사업장 조건 `s.site_code = ?` → `b.site_id = (SELECT site_id FROM site WHERE site_code = ?)`. 결과는 같고 실행 계획만 바뀜
- `InventoryMapperTest` 추가(F03-01·02·03): 사업장 필터, 다른 사업장의 같은 LOT, 잔량 0 숨김·표시, 정렬·페이지, 건수, 없는 사업장, 최신 시각, 소비기한 임박. 변경 전 코드에서 먼저 통과시킨 뒤 쿼리를 바꿈

### 원인
- 기존 계획: 정렬 순서(품목 코드)대로 품목 → LOT → 잔량을 훑고 사업장은 맨 끝에 거름. 앞쪽 품목에 잔량이 많은 공장(F)은 금방 50건이 차지만, 잔량이 적은 DC(D)는 LOT 11만 개를 다 훑음(로컬 D05: 버퍼 55만, 977ms)
- 데이터 편차: 사업장당 잔량이 F 약 2.6만, D 약 2,600건인데 플래너는 1/25로 균등하다고 봄

### 결과 (로컬 `safeoo_load` 100만 건, 사업장 25곳 각 3회 중앙값)
| | 기존 | 변경 |
|---|---|---|
| `findLots` 평균(k6처럼 사업장 균등) | 177.4ms | 13.1ms |
| `findLots` 최대 | 304.9ms(D02) | 29.7ms(F02) |
| 공장 F01~F05 | 1.8~3.6ms | 25~30ms |
| DC D01~D20 | 188~305ms | 8.6~11.8ms |
| 버퍼(D05) | 554,083 | 1,439 |

- 같은 조건을 쓰는 `countLots`·`findDataAsOf`·`findByExpiry`·`countByExpiry`: 공장 26~33ms → 14~23ms, DC 4~9ms → 7~10ms. 요청당 합계는 줄어듦
- 바인딩 변수 일반 계획(`force_generic_plan`)에서도 잔량 PK로 사업장을 먼저 고름
- 공장은 오히려 느려짐: 해당 사업장 잔량 2.6만 건을 모두 조인·정렬하기 때문. 대신 사업장과 관계없이 30ms 안으로 예측 가능해짐

### 문제 해결
- 전체 테스트 중 10개가 DB 연결 한도(100) 초과로 실패: 로컬 시연 백엔드가 같은 DB 서버에 연결을 잡고 있어서. 실패한 세 클래스만 다시 돌려 통과(코드와 무관)

## 2026-12-23 · ⑮ 성능 개선 2: 요약 건수(`countSummary`)·최신 시각(`findDataAsOf`)

- 대상: 기준값 DB 시간 2~4위(합계 46%). `/api/inventory/summary` 한 번에 전체 잔량 18만 건을 조인·집계하는 쿼리가 세 번(목록·건수·최신 시각) 돌았음
- `countSummary`: 조인 후 `COUNT(DISTINCT)` → 사업장(25)·품목(1,000) 테이블에서 출발해 보이는 잔량이 있는지 `EXISTS`로 첫 행만 찾음
- `findDataAsOf`: 품목·LOT 조건이 없으면 잔량 테이블만 봄(사업장은 잔량 PK로). 조건이 있으면 기존처럼 조인
- 테스트 5개 추가: 그룹 수(잔량 0만 있는 그룹, 필터 조합, 없는 사업장), 필터 없을 때 그룹 수 = 요약 목록 전체 행 수(F07-01 카드 = 상세 건수), 최신 시각 범위. 변경 전 쿼리에서 먼저 통과시킴

### 결정
- `findDataAsOf`에서 조인을 빼도 결과가 같다고 봄: 외래 키는 없지만 잔량 행은 적재가 사업장·LOT을 확정한 뒤에만 만든다(`upsertBalances`). 필터 없는 경우의 기대값은 조인한 정의 SQL로 계산해 비교
- `updated_at` 인덱스는 넣지 않음: 적재 UPSERT가 매번 `updated_at`을 바꿔 HOT 갱신이 막히고 적재가 느려짐. DB 변경이라 팀 합의도 필요
- 캐시는 아직 넣지 않음: 쿼리만으로 수 ms가 되었고, 캐시는 대시보드 카드와 상세 건수가 잠깐 어긋날 수 있음. 재측정 결과를 보고 다시 판단(Redis 포함)

### 결과 (로컬 `safeoo_load`, 5회 중앙값)
| 쿼리 | 기존 | 변경 |
|---|---|---|
| `countSummary` 사업장 | 91ms | 1.5ms |
| `countSummary` 품목 | 180ms | 5.2ms |
| `findDataAsOf` 필터 없음 | 42ms | 9.4ms |
| `findDataAsOf` 사업장 | 7.5ms | 0.9ms |

- 남은 집계: `findSummary`(29~72ms)는 화면에 보일 합계 자체라 매 요청 집계가 남음(기준값 5위, 4.9%)
- 전체 테스트 450개: 같은 DB 연결 한도 문제로 세 클래스가 실패해 다시 돌려 통과

## 2026-12-23 · ⑮ AWS 재측정(개선 후)

- 결과: `docs/evidence/perf/03-aws-after.md`. 기준값과 같은 조건(스냅샷 `safeoo-load-1m` 복원, 같은 사양·시나리오·매개변수)
- 목표 달성: 목표 부하(VU 35, 31.3 TPS)에서 평균 82ms, p95 277ms. 최고 TPS 12.1 → 45.1, 정체 시작 VU 23 → 59. 오류 0
- 배치 중(VU 36, 실제 적재 초당 약 3,100행): 30.1 TPS, 평균 161ms, p95 564ms
- 병목은 여전히 RDS CPU(VU 150까지 TPS 43에서 평평, RDS 99.7%, 앱 4% 미만). 다음 후보는 운영 대시보드의 전체 집계 3개(DB 시간 55%)

### 결정
- 본 측정을 두 번: (a) 기준값과 같은 VU 0→60으로 직접 비교, (b) VU 0→150으로 새 한계 확인
- P5를 VU 36으로 추가: 계획의 P5는 목표 부하에서 재는데, 기준값 때는 VU 36이 한계 밖이라 VU 10으로 대신했었음
- P5 추가 데이터는 `MATERIAL_RECEIPT`·`RETURN`만 골라 거래 ID 앞자리를 바꾼 사본(`loadtest/tools/extra_txns.py`). 수량이 늘기만 하고 짝 검증이 없어 형식·정합성이 그대로 맞음. 두 번 모두 finish로 불일치 0, 음수 재고 0 확인
- 배포는 로컬 `deploy-backend.sh`: 브랜치 push 전이라 Jenkins가 받을 수 없음. 과정은 같음
- P5 뒤 `load-data.sh finish`가 안내하는 스냅샷은 만들지 않음(기준 스냅샷을 덮어쓰게 됨)

### 문제 해결
- 스냅샷 복원 apply가 앱 EC2도 다시 만듦(시작 스크립트가 DB 주소 참조). 첫 배포가 시작 스크립트 실행 중이라 서비스가 없어 실패 → `cloud-init status: done`을 기다린 뒤 다시 배포. 모니터링도 새 IP로 다시 배포
- 첫 P5 데이터(51만 행)가 110초 만에 적재돼 5분 측정 중 96초만 겹침 → 배치 구간과 그 뒤를 나눠 계산하고, VU 36 측정은 103만 행으로 늘림
- 분석 스크립트가 끝의 정리 구간(TPS 0.8)을 P4(최대 부하 유지)에 넣음 → 최고 TPS의 20% 미만인 끝 구간을 뺌
- `pg_stat_statements` 조회 SQL에서 `round(double, int)` 오류 → numeric으로 변환

### 남은 것
- Jenkins의 Terraform 출력값이 옛 앱 EC2를 가리킴: Jenkins로 배포하려면 `sync-aws.sh`부터
- 다음 개선 후보(대시보드 재고 카드의 합계 쿼리 제거, 임박 건수, 캐시)는 대시보드 담당과 협의
