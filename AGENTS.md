# Safeoo: AI 개발 공통 지침

> AI 코딩 도구가 매 세션 자동으로 읽는 파일이다(Codex 등은 `AGENTS.md`를 바로, Claude Code는 `CLAUDE.md`의 `@AGENTS.md`를 거쳐). 자동으로 읽지 못하는 도구(웹 채팅 등)는 세션 시작 때 이 파일과 작업 파일을 붙여 넣는다. 짧게 유지한다. 변경은 PR로 팀 합의(초안: 윤수).
> 상태: ⓪ 초안(2026-12-11), 팀 합의 중. 무엇을 만드는지는 `PROJECT_SPEC.md`, 이 파일은 **어떻게** 만드는지를 정한다.

## 1. 세션 시작

1. 사용자가 누구인지(윤수/예원/찬솔) 알려준다. **모르면 작업 전에 먼저 묻는다.**
   - 파일·브랜치에는 영문 이름을 쓴다: 윤수 `yunsu`, 예원 `yewon`, 찬솔 `chansol`.
2. 아래 순서로 읽는다.

| 문서 | 용도 | 읽는 법 |
|---|---|---|
| `docs/tasks/{영문 이름}.md` | 지금 할 작업, 참고할 명세 절, 완료 기준 | 먼저 전부 |
| `docs/logs/{영문 이름}.md` | 이전 결정·미해결 문제 | 최근 항목. STEP 3 인계 때는 앞 담당자의 로그도 |
| `PROJECT_SPEC.md` | 무엇을 만드는가 (단일 원본) | **통째로 읽지 않는다.** tasks 파일에 적힌 절만 |
| `docs/CONVENTIONS.md` | 코드·설계·테스트 규칙 | **코드를 쓰기 전에** 읽는다 |
| `docs/TEAM_PLAN.md` §2 | 작업 순서·선행 조건·담당 | 필요할 때 |

## 2. 작업 원칙

- `PROJECT_SPEC.md`를 개발 기준으로 삼는다. 이전 로그의 결정을 이후 작업에 반영한다.
- 다른 담당자의 패키지·영역을 임의로 수정하지 않는다.
- 공통 데이터 계약(DB, CSV, 공통 API) 변경이 필요하면 직접 바꾸지 않고 제안한다.
- 구현 후 테스트를 실행하고 결과를 검증한다.
- 의미 있는 기술 결정과 문제 해결 과정을 `docs/logs/{영문 이름}.md`에 기록한다.
- API 키·비밀번호를 코드·문서·로그에 남기지 않는다.
- 사람의 개입은 중요한 설계 결정과 결과 검증으로 최소화한다.

## 3. Git 규칙

**브랜치**
- 장기 브랜치는 `main`과 `dev` 두 개.
  - `dev`: 작업 브랜치의 분기·merge 대상. 항상 최신 `dev`에서 분기하고, PR도 `dev`로 올린다.
  - `main`: 보존용. 최초 커밋(⓪) 한 번만 직접 push했고, 이후에는 제출 전에 `dev` → `main` PR로 한 번 합친다. 그 전까지 `main`은 갱신하지 않는다.
  - `main`·`dev` 모두 직접 커밋·push하지 않는다(브랜치 보호를 걸지 않으므로 사람이 지킨다).
- 이름: `{타입}/{영문 이름}-{작업}`. 작업은 영어 소문자 kebab-case 2~4단어.
  예: `docs/yunsu-csv-contract`, `docs/yewon-erd`, `feat/yunsu-basic-ingest`, `feat/chansol-notice-job`, `fix/yewon-negative-stock`
- 브랜치 하나 = 작업 하나. merge 후 삭제.
- PR 직전 `git fetch && git rebase origin/dev` 후 테스트를 다시 실행한다. 충돌은 작성자가 해결한다.

**Flyway**
- 파일 이름: `V{번호}__{설명}.sql`. 번호는 1부터 1씩 올리는 정수(앞에 0을 붙이지 않음), 설명은 영어 소문자 snake_case, 밑줄은 두 개(`__`).
  예: `V1__create_master_tables.sql`, `V2__create_inventory_tables.sql`, `V3__add_ix_txn_occurred_at.sql`
- 위치: Flyway 기본 경로 `db/migration` (`backend/src/main/resources/db/migration/`)
- `dev`의 마지막 번호 다음 번호를 쓴다. 겹치면 내 파일 번호를 올린다.
- 날짜·시각 형식(`V202612111400__...`)은 쓰지 않는다. 이름은 안 겹쳐도, 먼저 만든 파일이 늦게 merge되면 순서가 꼬여 Flyway 검증이 실패한다. 번호 형식에서는 겹치면 Flyway가 바로 오류를 내므로 rebase 때 번호만 올리면 된다. `outOfOrder`는 켜지 않는다.
- merge된 마이그레이션은 **절대 수정하지 않는다.** 새 버전으로 추가한다.

**커밋**
- 형식: `{타입}({범위}): {요약}`. 요약은 한국어 50자 이내, 마침표 없음. 본문은 필요할 때만 "왜"를 쓴다.
- 타입: `feat` `fix` `refactor` `perf` `test` `docs` `chore`
- 범위: `sim` `ingest` `recon` `db` `inventory` `trace` `recall` `notice` `ai` `report` `ops` `auth` `ui` `spec` `team` `infra` (애매하면 생략)
  - `spec`: `PROJECT_SPEC.md`와 그 파생 문서(`USE_CASE_DIAGRAM.md` 등)
  - `team`: 협업 문서(`AGENTS.md`·`CLAUDE.md`, `docs/CONVENTIONS.md`, `docs/TEAM_PLAN.md`, PR 템플릿, `docs/tasks/`, `docs/logs/`)
  - 예: `docs(spec): CSV 계약 컬럼과 필수 여부 확정` / `docs(team): Flyway 파일 이름 규칙 추가`
- 예: `feat(ingest): 거래 적재 Writer에 ON CONFLICT 멱등 INSERT와 잔량 UPSERT 적용`
  / `perf(ingest): chunk 1000→5000 조정, 100만 건 적재 412s→188s`
- 커밋 하나 = 변경 하나. 컴파일이 깨진 커밋 금지.
- 비밀값(`.env`, 키, 비밀번호)과 생성물(대량 CSV, PDF, 로그) 커밋 금지.
- 커밋 메시지·PR 본문에 AI 도구의 공동 작성자(`Co-Authored-By`)나 생성 표기를 넣지 않는다. 작성자는 담당자다.
- 작업 단위가 끝나면 `docs/logs/{영문 이름}.md`를 갱신한다.

## 4. PR 규칙

- PR 하나 = 작업 하나(①~⑮ 또는 F-ID). 제목은 커밋 형식 + 작업 번호. 예: `feat(ingest): 3-1 기본 Batch 적재 (⑨)`
- 본문은 `.github/pull_request_template.md`를 쓴다. AI가 초안을 쓰고 주담당자가 실제 검증 결과와 맞는지 확인한다.
  - 형식보다 가독성: 리뷰어가 무엇이 바뀌었고 어떻게 확인했는지 바로 알 수 있게 짧게 쓴다. 해당 없는 칸과 절은 지우고, 같은 내용을 여러 절에 반복하지 않는다.
- 승인: 작성자가 아닌 팀원이면 누구든 승인할 수 있다. 특정 담당자의 승인을 요구하지 않는다.
  - 공통 영역(CSV 계약, ERD·DB, 공통 Batch, 공통 환경, 공통 문서): 나머지 2명
  - 개인 기능: 1명 이상
- 안정성 축 검수자(해당하면 반드시 지정)
  - 처리 흐름(스케줄·처리량·동시 실행·조회 성능) → 윤수
  - 데이터 반영(검증·멱등·잔량·LOT 관계) → 예원
  - 실패 처리(재시작·재처리·외부 API·AI 실패) → 찬솔
- 코멘트 머리표: `[필수]` `[제안]` `[질문]`. `[필수]`가 남아 있으면 merge하지 않는다.
- 모든 PR은 Merge commit으로 합친다. 승인 후 작성자가 직접 merge한다.
  - 작업 브랜치의 커밋이 `dev`에 그대로 남으므로 §3 커밋 규칙(커밋 하나 = 변경 하나, 컴파일이 깨진 커밋 금지)을 지킨다.
  - `dev` → `main`은 특히 squash하면 안 된다. `main`과 `dev`의 기록이 갈라져 다음 갱신 때 충돌한다.
- CI가 없는 동안 작성자가 로컬 테스트 결과를 PR에 남긴다.
- 800줄·30파일 이상이면 나눌 수 있는지 검토한다.

## 5. 코드·테스트 핵심 (자세한 내용과 예시: `docs/CONVENTIONS.md`)

- 패키지는 `PROJECT_SPEC.md` §11의 계층형(`config`, `scheduler`, `batch`, `pdf`, `ai`, `domain`, `dao`, `service`, `controller`). 명세와 같은 용어를 쓴다.
- 거래 적재는 SQL 중심(`ON CONFLICT`, `RETURNING`), LOT 추적·대시보드·재고 조회는 SQL → DTO.
- 거래 8종은 enum `TxnType`에 부호·규칙. 상태는 enum의 허용 전이 표 + `transitTo(next)`, 불가능한 전이는 예외, API에서는 409.
- 새 API는 `config/ApiAccessRules`에 역할과 함께 등록한다(등록하지 않은 `/api/**`는 관리자도 403). 권한은 `PROJECT_SPEC.md` §10.2 표를 따르고 `ApiAccessRulesTest`에 같은 행을 추가한다.
- 화면은 `frontend/`(Vue 3). API는 `src/api/client.js`의 `api()`로만 부르고(fetch 직접 호출 금지), 메뉴·화면 권한은 `src/auth/roles.js`, 화면 컴포넌트 등록은 `src/router.js`의 `screens`.
- 외부 데이터(I0490, LLM 응답)는 변환 클래스 한 곳에서만 바꾼다. AI 기능은 인터페이스 + AI 구현 / AI 꺼짐 구현 / 테스트 가짜.
- 금지: 구현이 하나뿐인 인터페이스(외부 API·LLM·시간·파일 경계와 MyBatis 매퍼는 예외), `BaseService`·제네릭 `BaseDao`, 이유를 한 줄로 설명 못 하는 패턴.
- 테스트: 단위는 Spring 없는 JUnit 5, DB 테스트는 실제 PostgreSQL(H2 등 메모리 DB 금지), 실제 외부 API 호출 금지, 시간은 `Clock` 주입.
- 규칙마다 테스트한다. 배치 테스트는 불변식 SQL(거래 합계 = 잔량, 음수 재고 0)로 끝낸다.
- 통과시키려고 테스트를 고치지 않는다. 기대값은 구현이 아니라 명세에서 계산한다.
- 버그 수정은 재현 테스트부터. 실패 테스트나 `@Disabled`가 있으면 merge 금지.

## 6. AI 도구 제한

- `main`·`dev`에 직접 커밋·push하지 않는다.
- force push, `reset --hard`, 기록 재작성은 사용자 확인을 받는다. 내 브랜치를 rebase한 뒤에는 `--force-with-lease`만 쓴다.
- PR을 merge하지 않는다. PR 생성까지만 한다.
- push와 PR 생성은 사용자가 요청할 때만 한다.
- 커밋 전에 `git status`와 `git diff --staged`로 비밀값·생성물이 없는지 확인한다.
- 다른 담당 영역의 파일은 수정하기 전에 사용자에게 알린다.
- 공통 문서(`PROJECT_SPEC.md`, `AGENTS.md`, `docs/CONVENTIONS.md`, `docs/TEAM_PLAN.md`) 변경은 별도 PR로 제안한다.

## 7. 실행·빌드·테스트

필요한 것: JDK 17, Docker Desktop, Node.js 22 이상. 버전: Spring Boot 4.1, Spring Batch 6, PostgreSQL 18. Spring Batch 5 예제 코드를 그대로 쓰지 않는다(API가 일부 다르다).

**처음 한 번**
1. 루트에서 `.env.example`을 `.env`로 복사하고 `DB_PASSWORD`, `DB_ADMIN_PASSWORD`를 채운다. 화면 로그인이 필요하면 `DEMO_USER_PASSWORD`도 채운다(앱 시작 때 `inventory`·`quality`·`admin` 계정을 이 비밀번호로 만든다). 나머지는 기본값 그대로 쓴다.
2. 루트에서 `docker compose up -d`. `docker compose ps`에서 `healthy`가 되면 준비된 것이다.

**실행** (`backend/`에서, Windows PowerShell은 `.\gradlew.bat`)
- 앱 실행: `./gradlew bootRun` → http://localhost:8080/actuator/health 가 `UP`
- 빌드(테스트 포함): `./gradlew build`
- 테스트만: `./gradlew test`. 테스트는 떠 있는 Docker DB를 쓴다(H2 금지). DB가 꺼져 있으면 연결 거부로 실패한다.

**화면** (`frontend/`에서, 처음 한 번 `npm install`)
- 개발: 백엔드를 띄운 채 `npm run dev` → http://localhost:5173 (`/api`는 8080으로 넘긴다)
- 테스트: `npm test`
- 빌드: `npm run build` → `backend/src/main/resources/static/`에 생성(커밋하지 않음). 이후 http://localhost:8080 에서 화면이 열린다.

**DB**
- 접속: `docker compose exec db psql -U safeoo_app -d safeoo`
- 전부 지우고 처음부터: `docker compose down -v` 후 `up -d`. 비밀번호를 바꿀 때도 이렇게 한다(앱 계정은 데이터 볼륨이 비어 있을 때만 만들어진다).
- 테이블은 Flyway가 앱 시작 때 만든다: `backend/src/main/resources/db/migration/` (§3 파일 이름 규칙). Spring Batch 메타 테이블(`batch_*`)은 Spring이 따로 만든다.

---

## 부록: GitHub 저장소 설정 (⓪에서 윤수가 적용)

| 항목 | 설정 |
|---|---|
| 공개 범위 | Private |
| 브랜치 | 최초 커밋을 `main`에 push한 뒤 `dev` 생성 |
| 기본 브랜치 | `dev` (PR 대상이 자동으로 `dev`가 되고, 기본 브랜치는 삭제되지 않음) |
| 브랜치 보호 | 걸지 않음 |
| Merge 방식 | Merge commit (squash·rebase merge는 쓰지 않음) |
| 브랜치 정리 | merge 후 head 브랜치 자동 삭제 (`dev`는 기본 브랜치라 삭제되지 않음) |
