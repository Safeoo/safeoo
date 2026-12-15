# 찬솔 작업

> 담당자가 수시로 갱신한다. 현재 작업과 다음 작업만 둔다. · 갱신: 2026-12-15
> 안정성 축: **장애 복구** (멈추거나 실패했을 때 정상 상태로 돌아오는가)

## 현재 작업
F05-01·F05-03 공고 수집·규칙 매칭: DB 없는 부분 (12-15)

## 참고할 명세
- `PROJECT_SPEC.md`
  - §8.5 I0490 외부 데이터 계약 (값 품질, 페이지 루프 종료 조건)
  - §10.7 외부 연동 설정 (PR #8)
  - §7.4 회수·AI 정책 (매칭 우선순위)
  - §8.3 `recall_notice`, `match_candidate`
  - F05-01, F05-03
- `docs/CONVENTIONS.md` §2.4 외부 데이터 변환, §2.6 금지(외부 경계 예외), §3.2 외부 API

## 선행 조건
- ⑤ 환경 구축 merge (완료, PR #9)
- ⑥ DDL(예원)은 아직 → 오늘은 DB를 쓰지 않는 부분만 한다

## 구현 범위
- `I0490Client` → `HttpI0490Client`(RestClient) / `FixtureI0490Client`(`fixtures/i0490/responses.json`), 설정 `safeoo.i0490.*`
- `I0490NoticeMapper`: 빈 값 정리, 바코드 분리, 제조일자·소비기한 날짜 범위, `CRET_DTM`, 내용 해시
- `NoticeFetcher`: 페이지 루프(받은 행 수 < 페이지 크기 또는 INFO-200이면 종료), 결과 코드별 실패, 자연키 중복 제거
- `NoticeRuleMatcher`: 바코드 → 품목제조보고번호 정확 일치. 품목 조회는 `ItemFinder`(⑥ 후 MyBatis 매퍼가 구현)
- `backend/settings.gradle` JDK 17 toolchain 자동 설치

## 완료 기준
- 단위 테스트 통과(실제 I0490 호출 없음, fixture 사용)
- 인증키가 예외 메시지·스택에 남지 않는다
- 검수: 윤수(페이지 루프·타임아웃), 예원(내용 해시 대상, 자연키)

## 안정성 축 관련
- 장애 복구(찬솔): I0490 실패는 재시도 없이 Step 실패 → 같은 runDate로 재시작(RC-11·RC-12). INFO-700도 실패로 본다.
- 처리 안정성(윤수): 페이지 크기 1~1000, 무한 루프 방지(50페이지), 연결 5s·읽기 30s
- 데이터 정합성(예원): 내용 해시는 원문 19개 필드 고정 순서. 순서를 바꾸면 모든 공고가 "변경"으로 잡힌다

## 다음 작업
- ⑥ merge 후: `recallNoticeJob` fetchStep·upsertStep(`ON CONFLICT (rtrvldsuse_seq)` + 해시 비교로 `last_changed_at`), ruleMatchStep(`match_candidate` 저장), `ItemFinder` MyBatis 구현
- F06-01 공고 AI 요약 Step (12-16), Spring AI 2.0.x
- ⑪ 3-3 장애 복구: RC-01~09를 배치 통합 테스트로 (12-17)
