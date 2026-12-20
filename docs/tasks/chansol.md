# 찬솔 작업

> 담당자가 수시로 갱신한다. 현재 작업과 다음 작업만 둔다. · 갱신: 2026-12-17
> 안정성 축: **장애 복구** (멈추거나 실패했을 때 정상 상태로 돌아오는가)

## 현재 작업
F05-01·F06-01 DB 연결: `recallNoticeJob`(수집 → 규칙 매칭 → AI 요약)과 공고·AI 장애 복구 테스트 (12-17)

## 참고할 명세
- `PROJECT_SPEC.md` §7.4 회수·AI 정책, §10.3 `recallNoticeJob`, §10.4 AI-SUM, F05-01·F05-03·F06-01·F06-06
- `docs/RECOVERY_SCENARIOS.md` RC-11~16, RC-21~23, RC-26

## 선행 조건
- ⑥ DDL(#13) merge됨. F06-01 요약(#15) 위에 쌓아서 작업한다.
- ⑪ 3-3(거래 적재 RC-01~09)은 ⑨(#17, 윤수)가 아직 merge 전이라 뒤로 미룸

## 구현 범위
- DAO: `RecallNoticeDao`(자연키 upsert, 상태 갱신), `MatchCandidateDao`, `ItemDao`(`ItemFinder` 구현), `AiCallLogDao`
- `recallNoticeJob(runDate)`: noticeFetchStep(수집·반영 한 트랜잭션) → ruleMatchStep → aiSummaryStep(Chunk 10)
- `RecallNoticeService`: 실패한 날짜는 재시작, 완료된 날짜는 `rerunAt`으로 새 실행
- `ai_status`: `AI_FAILED` 3번째면 `MANUAL_REQUIRED`

## 완료 기준
- 실제 PostgreSQL 통합 테스트로 RC-11~16, 21~23, 26 확인
- 같은 날짜를 다시 돌려도 공고·후보·요약·LLM 호출이 늘지 않는다

## 다음 작업
- 12-18: F06-02 AI 후보 매칭(Tool Calling) → aiMatchStep, `UNPROCESSED` 공고를 `AI_CANDIDATES`/`NO_MATCH`/`AI_FAILED`로
- ⑨ merge 후: ⑪ 3-3 거래 적재 장애 복구 RC-01~09
- 12-21: F05-02 공고 목록·상세, F06-04/05 후보 검토·수동 검색 화면
