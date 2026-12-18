# 찬솔 작업

> 담당자가 수시로 갱신한다. 현재 작업과 다음 작업만 둔다. · 갱신: 2026-12-16
> 안정성 축: **장애 복구** (멈추거나 실패했을 때 정상 상태로 돌아오는가)

## 현재 작업
F06-01 공고 AI 요약: DB 없는 부분 (12-16)

## 참고할 명세
- `PROJECT_SPEC.md` §10.4 AI 계약(AI-SUM), §10.7 외부 연동 설정, §7.4 회수·AI 정책, F06-01·F06-05·F06-06
- `docs/CONVENTIONS.md` §2.4 외부 데이터 변환, §2.5 인터페이스 + 대체 구현, §3.2 외부 API

## 선행 조건
- F05-01 변환 클래스(PR #10)에 쌓아서 작업한다. #10 merge 후 base가 dev로 바뀐다.
- ⑥ DDL(PR #13)은 아직 → 요약 결과 저장, `ai_call_log`, aiSummaryStep 연결은 ⑥ 후

## 구현 범위
- Spring AI 2.0.3 의존성, LLM 설정(`spring.ai.openai.*`, `safeoo.ai.enabled`)
- `NoticeSummarizer` → `SpringAiNoticeSummarizer`(strict json_schema) / `DisabledNoticeSummarizer`, 결과 `SummaryResult`
- `AiSummaryMapper`: 응답 검증(enum, 필수 값, 모르는 필드, 길이)과 `NoticeSummary` 변환
- 프롬프트 v1·스키마를 `backend/src/main/resources/prompts/`로 이동

## 완료 기준
- 단위 테스트 통과(LLM은 고정 응답 ChatModel, 실제 호출 없음)
- 실제 GMS 1회 수동 확인으로 §10.7 미확인 항목(`/v1`, 재시도 키) 확정
- 실패가 예외로 Step을 멈추지 않고 `FAILED` 결과로 돌아온다. 오류 메시지에 키가 없다

## 안정성 축 관련
- 장애 복구(찬솔): LLM 실패·타임아웃·스키마 위반은 `FAILED` 결과 → Step에서 `AI_FAILED`, 다음 실행 재시도(최대 3회). Spring AI 재시도는 끔
- 처리 안정성(윤수): 타임아웃 30s, SDK 재시도 0회라 공고 1건이 30s를 넘지 않는다
- 데이터 정합성(예원): 스키마를 통과한 요약만 저장. 날짜는 AI 값이 아니라 §8.5 변환 결과를 쓴다

## 다음 작업
- ⑥ merge 후: `recallNoticeJob` fetchStep·upsertStep·ruleMatchStep·aiSummaryStep 연결, `match_candidate`·`ai_summary`·`ai_call_log` 저장, `ItemFinder` MyBatis 구현
- ⑪ 3-3 장애 복구: RC-01~09를 배치 통합 테스트로 (12-17)
