# I0490 fixture

식약처 식품안전나라 Open API `I0490`(회수·판매중지 정보)의 **실제 응답**을 저장한 파일이다. 수집 배치(F05-01)와 변환 클래스 테스트에서 쓴다. 실제 API를 테스트에서 호출하지 않는다(`AGENTS.md` §5).

- 수집: 2026-12-11 17:40경, 공개 샘플 키(`sample`)와 잘못된 키로 호출 (C, 작업 ③)
- 인증키 값은 어떤 파일에도 없다. 응답 본문만 저장했다.
- 응답 데이터는 식약처 공공데이터다. 화면·PDF에서 가상 사업장 이력과 연결할 때는 "가상 데이터(시연용)"로 표기한다(`PROJECT_SPEC.md` §7.4, DEC-015).

| 파일 | 요청 | 결과 코드 | 비고 |
|---|---|---|---|
| `page_ok_sample.json` | `sample/I0490/json/1/5` | INFO-000 | 정상 5건 |
| `incremental_chng_dt_sample.json` | `.../1/5/CHNG_DT=20261209` | INFO-000 | 증분 조회 정상 5건 (`total_count` 10) |
| `info_200_no_data.json` | `.../1/5/PRDLST_REPORT_NO=0000000000000` | INFO-200 | 데이터 없음 → 정상 종료로 처리 |
| `info_100_invalid_key.json` | `INVALIDKEY0000/I0490/json/1/5` | INFO-100 | `total_count`가 빈 문자열 |
| `info_700_today_before_19.json` | `.../1/5/CHNG_DT=20261211` (당일, 19시 전) | INFO-700 | |
| `error_302_bad_date_format.json` | `.../1/5/CHNG_DT=2026-12-09` | ERROR-302 | 날짜는 `YYYYMMDD`만 |
| `error_303_incremental_over_7days.json` | `.../1/5/CHNG_DT=20261101` | ERROR-303 | 7일 초과 증분 |
| `realkey_page_1_5.json` | `{인증키}/I0490/json/1/5` | INFO-000 | 실제 키 정상 5건 |
| `realkey_error_334_start_gt_end.json` | `{인증키}/.../5/1` | ERROR-334 | 시작 > 종료 |
| `realkey_info_200_beyond_total.json` | `{인증키}/.../399/403` | INFO-200 | 마지막 행 뒤 범위 → 페이지 루프 종료 조건 |

## 확인된 응답 구조

```json
{"I0490": {
  "total_count": "398",
  "row": [ { "RTRVLDSUSE_SEQ": "3000238597", "PRDTNM": "...", ... } ],
  "RESULT": { "MSG": "정상처리되었습니다.", "CODE": "INFO-000" }
}}
```

- 최상위 키는 서비스 ID(`I0490`) 하나. 그 안에 `total_count`, `row`, `RESULT`가 있다.
- `total_count`는 **문자열**이다. 오류 시 `""`(INFO-100) 또는 `"0"`이 온다.
- **오류·데이터 없음 응답에는 `row` 키 자체가 없다.** 빈 배열이 아니다.
- HTTP 상태는 오류여도 200이다. 성공 여부는 `RESULT.CODE`로만 판단한다.
- 빈 값은 `null`이 아니라 `""`다 (예: `BRCDNO`, `PRDLST_REPORT_NO`, `TELNO`, `LCNS_NO`).
- `CRET_DTM` 형식: `2026-12-11 17:21:34.447763` (마이크로초 6자리).
- `IMG_FILE_PATH`: URL 여러 개를 `", "`로 이어 붙인 문자열.
- `MNFDT`·`DISTBTMLMT`는 형식이 제각각이다: `데이터없음`, `(제조일자) 2025.12.12. ~ 2026.12.09.`, `(제조일자)2026-03-12~2026-09-22`, `소비기한 2027. 5. 21.`, `(소비기한) 2027-11-18`, `(소비기한) 제조일로부터 1년`.

## 샘플 키와 실제 키의 차이

- 샘플 키는 `startIdx/endIdx`를 무시하고 항상 앞 5건만 준다(`5/1`도 정상 응답). 페이지 관련 테스트에는 `realkey_*` 파일을 쓴다.

## 실제 키로 확인한 것 (2026-12-11)

- 전체 약 400건. `total_count`(398)가 **실제 행 수(399)보다 1 작다**. 페이지 루프는 받은 행 수 < 페이지 크기이거나 INFO-200이면 끝낸다.
- 행 순서는 정렬되어 있지 않다.

## 미검증

- ERROR-336(1,000건 초과): 전체가 1,000건보다 적어 `1/1001`도 INFO-000이 왔다.
- 메타 정보의 "호출제한 2000"의 단위(일·월·누적).
