# 찬솔 작업

> 담당자가 수시로 갱신한다. 현재 작업과 다음 작업만 둔다. · 갱신: 2026-12-18
> 안정성 축: **장애 복구** (멈추거나 실패했을 때 정상 상태로 돌아오는가)

## 현재 작업
F06-02 AI 후보 매칭(Tool Calling)과 aiMatchStep (12-18)

## 참고할 명세
- `PROJECT_SPEC.md` §10.4 AI-MATCH, §7.4 회수·AI 정책, F06-02·F06-06
- `docs/RECOVERY_SCENARIOS.md` RC-24

## 선행 조건
- #21(recallNoticeJob DB 연결) 위에 쌓아서 작업한다. #21 merge 후 base를 dev로 바꾼다.

## 구현 범위
- Tool: `ItemSearchTool`(`searchProducts`, `searchMaterials`), `PurchaseHistoryTool`(`getPurchaseHistory`) → `ItemSearchService` → `ItemDao`
- `NoticeMatcher` → `SpringAiNoticeMatcher` / `DisabledNoticeMatcher`, 응답 검증 `AiMatchMapper`(환각 itemCode 거부, 1번 재요청)
- aiMatchStep: `AI_CANDIDATES` / `NO_MATCH` / `AI_FAILED` → 3번째면 `MANUAL_REQUIRED`

## 완료 기준
- 응답의 모든 itemCode가 그 호출의 Tool 결과에 있다(환각 0)
- 후보는 `PENDING`으로만 저장한다
- 가짜 OpenAI 서버로 Tool 실행까지 포함한 전체 경로 테스트, 실제 GMS 1회 확인

## 다음 작업
- ⑨ merge 후: ⑪ 3-3 거래 적재 장애 복구 RC-01~09
- 12-21: F05-02 공고 목록·상세, F06-04/05 후보 검토·수동 검색 화면
