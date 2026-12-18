# CSV 계약 샘플

`PROJECT_SPEC.md` §7.1·§8.2 계약을 보여 주는 작은 예시 파일과 검증 스크립트입니다. 대량 데이터는 시뮬레이터(`simulator/`)가 만들고, 여기 있는 파일은 계약 이해와 테스트 fixture용입니다.

```bash
python docs/samples/check_samples.py   # 저장소 루트에서, 표준 라이브러리만 사용
```

## 정상 샘플 (`inbox/`): 오류 0건

하루 동안 한 제품이 공장에서 생산되어 물류센터를 거쳐 납품되는 흐름입니다.

| 파일 | 내용 |
|---|---|
| `F01/F01_20261214090000_000001.csv` | 원재료 2종 입고(공급사 S017·S003) → 생산 투입 → 완제품 `P0123-20261214-01` 500 EA 생산 → D01로 300 EA 출고 → 50 EA 공장 직납 → 원재료 일부 폐기. 단위 소문자(`kg`) 표준화 사례 포함 |
| `D01/D01_20261214100000_000001.csv` | F01에서 300 EA 이동 입고 → 납품처 2곳에 납품 → 5 EA 반품(원 납품 거래 ID 참조) |

검증 결과: 음수 잔량 0건, 이동 `SH-F01-20261214-0001` OUT 300 = IN 300, 생산 `PR-F01-20261214-001`의 계보(완제품 LOT ← 원재료 LOT 2개) 확인.
최종 잔량: F01 `M0412` 750 KG, `M0101` 397.5 KG, `P0123` 150 EA / D01 `P0123` 105 EA.

## 오류 샘플 (`invalid/F02/F02_20261214110000_000001.csv`)

한 줄에 오류 하나씩 넣었습니다. 줄 번호는 헤더가 1입니다.

| 줄 | 넣은 오류 | 기대 코드 |
|---|---|---|
| 2 | `occurred_at` 비어 있음 | `MISSING_FIELD` |
| 3 | 시각에 `T`와 `+09:00` 없음 | `INVALID_FORMAT` |
| 4 | 8종 외 유형 `STOCK_ADJUST` | `UNSUPPORTED_TYPE` |
| 5 | F02 파일에 `site_code` F03 | `SITE_MISMATCH` |
| 6 | 공장에서 RETURN(물류센터만 가능) | `INVALID_SITE_FOR_TYPE` |
| 7 | 미등록 품목 `M9999` | `UNKNOWN_CODE` |
| 8 | 원재료 `M0412`를 PRODUCT로 기재 | `ITEM_TYPE_MISMATCH` |
| 9 | TRANSFER_OUT에 출고 번호 없음 | `MISSING_FIELD` |
| 10 | DELIVERY의 거래 상대가 SITE | `INVALID_FORMAT` |
| 11 | 수량 0 | `INVALID_QTY` |
| 12 | `EA`인데 1.5 | `INVALID_QTY` |
| 13 | KG 품목을 `EA`로 기재 | `UNIT_MISMATCH` |
| 14 | 소비기한이 제조일보다 앞섬 | `LOT_DATE_MISMATCH` |
| 15 | (정상) 원재료 50 KG 입고 | - |
| 16 | 50 KG만 있는데 80 KG 투입 | `NEGATIVE_STOCK` |
| 17 | 15줄과 같은 거래 ID, 수량만 다름 | `TXN_CONFLICT` |

오류가 있어도 나머지 행은 계속 처리됩니다(15줄이 반영되고 16줄이 그 잔량으로 판정됨).

## 마스터

스크립트는 `simulator/generate_master.py`가 seed 42로 만드는 마스터를 씁니다(⑦): `P0001`~`P0400` 완제품(EA), `M0001`~`M0500` 원재료(KG), `M0501`~`M0600` 원재료(EA), 사업장·납품처·공급사는 §8.2 식별자 범위. 샘플에 쓰인 `M0412`·`M0101`·`P0123`의 공급사·소비기한·BOM은 샘플과 맞게 고정돼 있습니다([simulator/README.md](../../simulator/README.md)).
