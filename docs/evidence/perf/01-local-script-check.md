# 01. 로컬 스크립트 검증

> 확인: 2026-12-22 · 윤수 · 계획: `docs/infra/LOADTEST_PLAN.md` · 스크립트: `loadtest/`
> 로컬에서는 **k6 스크립트가 의도대로 동작하는지만** 확인한다. 성능 기준값은 AWS에서 잰다(`02-aws-baseline.md`).
> 앱·DB·k6가 한 PC에서 돌고 DB가 CPU 16스레드를 쓰므로(RDS는 2 vCPU), 로컬 수치는 성능 근거로 쓰지 않는다.

## 1. 환경

| 항목 | 값 |
|---|---|
| PC | Intel i7-11700 (8코어 16스레드), 메모리 32GB, Windows 11 |
| 앱 | Spring Boot jar 직접 실행, JVM 힙 2GB, 배치 끔(`INGEST_CRON=-`) |
| DB | Docker `postgres:18`, 별도 DB `safeoo_load` |
| 부하 발생기 | k6 v2.4.0, 같은 PC |
| 데이터 | 시뮬레이터 거래 1,000,001건, 잔량 200,986행, LOT 133,546개, LOT 관계 111,066건, DB 483MB |

**데이터 적재**: 1,000,001건을 9분 20초에 적재했다(약 1,790행/초, 오류·중복 0). 정합성 SQL: 거래 합계와 잔량 불일치 0, 음수 재고 0. AWS에서도 같은 생성기·같은 규모로 적재한다(`infra/scripts/load-data.sh`).

## 2. 검증 결과

| 확인 | 방법 | 결과 |
|---|---|---|
| 로그인과 세션 유지 | smoke: VU 1개가 API 8종을 3회 반복 | 조회 24건 모두 200. 로그인 요청은 처음 한 번(CSRF 1 + 로그인 1)만 나감 |
| `noCookiesReset: true`가 필요한가 | 옵션을 끈 사본으로 smoke | 2번째 반복부터 401, 재로그인 발생. 옵션이 필요함을 확인 |
| LOT 추적 대상 수집 | `setup()`의 `loadPools()` | 납품된 제품 LOT 865개, 그 원료 LOT 203개를 모음. setup 요청은 `kind=setup`이라 집계에서 빠짐 |
| VU 증가와 think time | `load.js`를 짧게(`MAX_VUS=20`, `RAMP=1m`, `HOLD=30s`) | VU가 0 → 20으로 늘고, 반복 1회 평균 1.11초(조회 약 0.1초 + think time 1초). 오류 0 |
| 구간 분석 도구 | `tools/timeline.py`로 위 결과 분석 | 구간별 VU·TPS·지연 표와 저하 판정이 나옴. 시간 0을 setup 종료 시각으로 맞춤 |
| 자동 중단 | 포화까지 올린 측정 | 누적 p95가 3초를 넘자 k6가 멈춤(종료 코드 99) |

## 3. 참고: 로컬에서 본 부하 경향

수치는 비교에 쓰지 않는다. AWS 탐색 측정의 시작값을 정하고, 볼 지표를 미리 정하는 데만 참고한다.

- 조회 약 30 TPS 근처에서 지연이 급격히 늘었다. 그때 DB 컨테이너 CPU가 16스레드 중 12~13개를 썼고, 앱 CPU는 2% 미만이었다. Hikari 커넥션 10개가 모두 사용 중이고 대기가 쌓였다(쿼리가 오래 걸려 커넥션이 늦게 반납된 결과)
- 단독으로 무거운 쿼리(`EXPLAIN ANALYZE`, 부하 없을 때): `InventoryMapper`의 `countSummary` 약 250ms, `findLots` 약 120ms, `findDataAsOf` 약 80ms. AWS에서 같은 병목이 보이면 개선 후보로 검토한다. 재고 화면(F03) 담당 영역이라 수정 전에 담당자와 협의한다
- 로컬 500 오류 몇 건은 Docker `/dev/shm` 기본값(64MB)이 병렬 쿼리에 모자라 생겼다(`could not resize shared memory segment`). 로컬 환경 문제이고 RDS와 무관하다. `docker-compose.yml`의 `shm_size`는 공통 환경 파일이라 별도로 제안한다

## 4. AWS 측정으로 넘기는 것

- 기본 측정 `load.js`: VU 0 → `MAX_VUS` 10분 증가 + 2분 유지, think time 1초
- `MAX_VUS` 기본 150(목표 30 TPS ≈ VU 36의 약 4배). 본 측정 전에 3분 탐색 측정(`RAMP=3m HOLD=0s`)으로 정체 지점을 보고, 10분 증가 구간 안에 정체 지점이 충분히 담기도록 조정한다
