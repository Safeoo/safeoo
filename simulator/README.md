# 가상 데이터 시뮬레이터 (F01)

가상 식품 기업의 마스터와 사업장 거래 데이터를 만든다. 모든 이름·코드는 가상이다(DEC-015).
Python 3.9 이상, 표준 라이브러리만 사용한다. 저장소 루트에서 실행한다.

## 마스터 생성 (F01-01, ⑦)

```bash
python simulator/generate_master.py                  # data/generated/master_seed.sql (전체, Git 제외)
python simulator/generate_master.py --profile test   # backend/src/test/resources/seed/master_test.sql (커밋)
```

| 대상 | 수 | 코드 | 비고 |
|---|---|---|---|
| 사업장 | 25 | 공장 `F01`~`F05`, 물류센터 `D01`~`D20` | |
| 공급사 | 80 | `S001`~`S080` | 모두 `is_virtual = TRUE` |
| 납품처 | 500 | `C0001`~`C0500` | 지역 17개 시도 |
| 완제품 | 400 | `P0001`~`P0400` | EA, 소비기한 7~540일 |
| 원재료(원료) | 500 | `M0001`~`M0500` | KG, 소비기한 30~365일 |
| 원재료(포장재) | 100 | `M0501`~`M0600` | EA |
| BOM | 완제품마다 | | 원료 2~5종 + 포장재 1~2종 |

- **재현**: 같은 `--seed`(기본 42)면 결과 파일이 바이트까지 같다.
- **바코드**: GS1 `20` 접두(매장 내부용 번호대)라 실제 유통 상품 바코드와 겹치지 않는다. **품목보고번호**는 `V` 접두라 실제 번호(숫자뿐)와 겹치지 않는다.
- **샘플 고정값**: `docs/samples` CSV와 맞도록 `M0412`(공급사 S017, 180일), `M0101`(S003, 90일), `P0123`(180일, BOM M0412 0.5·M0101 0.2)은 값을 고정한다.
- **test 프로필**: 사업장 전체와 `docs/samples` CSV가 쓰는 코드, 그 BOM 원재료만 남긴다. ⑨ 적재 테스트용이다.
- 넣는 법: 빈 마스터 테이블(⑥ Flyway 적용 후)에 `docker compose exec -T db psql -U safeoo_app -d safeoo < data/generated/master_seed.sql`
- 공고 연결 품목(F01-06)과 거래 생성(F01-02~05)은 3-2(예원)에서 이 마스터 위에 추가한다.

## 대량 거래 생성 (F01-02, ⑫)

```bash
python simulator/generate_bulk.py --rows 1000000 --out data/bulk/inbox   # 약 30초, 114MB, Git 제외
```

- 2025-12-01부터 1년치, 사업장마다 파일 1개(25개). 입고 → 투입 → 생산 → 이동 → 납품·반품·폐기가 이어지고, 상위 20% 품목이 생산의 70%를 차지한다.
- 쓰기 전에 검사한다: 순서대로 합산한 잔량 ≥ 0, 모든 이동의 출고와 입고가 짝이 맞음.
- 같은 `--rows`·`--seed`면 결과 파일이 같다. `--seed`는 마스터와 같은 값을 쓴다.
- 거래 ID가 `generate_transactions.py`와 겹친다. 전체 마스터(`master_seed.sql`)만 넣은 빈 DB에 적재한다.
- 넣는 법: 앱을 띄우고 만든 `inbox` 폴더를 `data/inbox`로 옮긴다. 다음 주기에 적재된다.
