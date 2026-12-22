# 부하 테스트 (k6)

계획과 판단 기준은 `docs/infra/LOADTEST_PLAN.md`, 인프라는 `docs/infra/ARCHITECTURE.md`를 따른다. 결과 요약은 `docs/evidence/perf/`에 남긴다.

## 구성

| 파일 | 내용 |
|---|---|
| `lib/config.js` | 대상 주소·계정(환경 변수), 판단 기준·자동 중단 임계값 |
| `lib/session.js` | VU마다 한 번 로그인(CSRF 쿠키 → JSON 로그인). 세션 쿠키 유지 |
| `lib/mix.js` | 조회 API 비율. 반복 1회 = 조회 요청 1건 |
| `lib/summary.js` | 끝나면 핵심 수치(TPS·평균·p95·오류율·dropped)를 출력하고 `data/loadtest/`에 JSON 저장 |
| `scenarios/smoke.js` | 동작 확인. VU 1개가 API를 모두 한 번씩 3회 반복 |
| `scenarios/load.js` | 기본 측정. 요청률 0 → `MAX_RATE` 10분 증가 + 2분 유지 (`ramping-arrival-rate`) |
| `scenarios/batch-concurrent.js` | 배치 실행 중 검증. 일정 요청률(기본 30 req/s), 기준 p95 ≤ 2초 |
| `tools/timeline.py` | k6 CSV 결과를 30초 구간 표로 바꾸고 성능 저하 지점을 표시 |

- 모든 시나리오는 `noCookiesReset: true`를 쓴다. k6는 기본으로 반복마다 쿠키를 지우므로, 이 옵션이 없으면 세션이 끊겨 조회가 401이 된다(옵션을 끄면 실패하는 것을 확인함).
- 조회 요청은 `kind=query`, 로그인 요청은 `kind=auth`로 태그한다. TPS·지연·오류율은 `kind=query`만 센다.
- 현재 비율: 재고 80%(목록 30, 요약 25, 임박 25), 대시보드·최신성 20%. LOT 추적·회수·공고 API가 merge되면 `lib/mix.js`에 추가한다.

## 실행

준비: k6 설치(Windows `winget install GrafanaLabs.k6`), 대상 백엔드가 떠 있고 시연 계정이 있어야 한다.

비밀번호는 코드·명령 기록에 남기지 않는다. 루트 `.env`의 `DEMO_USER_PASSWORD`를 환경 변수로 넘긴다(Git Bash, 저장소 루트에서).

```bash
export LOADTEST_PASSWORD="$(grep '^DEMO_USER_PASSWORD=' .env | cut -d= -f2- | tr -d '\r' | sed -e 's/^"//' -e 's/"$//')"

# 1) 동작 확인
k6 run loadtest/scenarios/smoke.js

# 2) 기본 측정 (결과 CSV를 남겨 구간 분석)
k6 run -e MAX_RATE=100 --out csv=data/loadtest/load-100.csv.gz loadtest/scenarios/load.js
python loadtest/tools/timeline.py data/loadtest/load-100.csv.gz --max-rate 100

# 3) 배치 실행 중 검증 (적재 Job 시작 직후)
k6 run -e RATE=30 -e DURATION=10m loadtest/scenarios/batch-concurrent.js
```

| 환경 변수 | 기본값 | 설명 |
|---|---|---|
| `BASE_URL` | `http://localhost:8080` | AWS 기본 측정은 CloudFront 도메인, 보조 측정은 Internal ALB 주소 |
| `LOADTEST_USER` | `inventory` | 재고 담당 계정(재고·대시보드·최신성 API 권한) |
| `LOADTEST_PASSWORD` | 없음 | 필수 |
| `MAX_RATE` | 100 | `load.js` 최대 요청률(req/s) |
| `RAMP` / `HOLD` | `10m` / `2m` | `load.js` 증가·유지 시간 |
| `PRE_VUS` / `MAX_VUS` | 50 / 500 | 미리 만들 VU / 최대 VU. 모자라면 k6 쪽에서 dropped가 생긴다 |
| `RATE` / `DURATION` | 30 / `10m` | `batch-concurrent.js` |

결과 파일(`data/loadtest/`)은 Git에 올리지 않는다(`/data/` 제외 규칙).

## 로컬 측정용 DB

백엔드 테스트(`./gradlew test`)는 로컬 DB의 업무 테이블을 비운다. 부하 테스트 데이터는 별도 DB `safeoo_load`에 둔다.

```bash
# 1) DB 만들기 (한 번)
docker compose exec db sh -c 'psql -U "$POSTGRES_USER" -d postgres -c "CREATE DATABASE safeoo_load OWNER \"$APP_DB_USER\""'
docker compose exec db sh -c 'psql -U "$POSTGRES_USER" -d safeoo_load -c "ALTER SCHEMA public OWNER TO \"$APP_DB_USER\""'

# 2) 100만 건 생성 (약 30초, 114MB). 마스터를 넣기 전에 적재되지 않게 staging에 만든다
python simulator/generate_bulk.py --rows 1000000 --out data/load/staging

# 3) 백엔드를 safeoo_load에 붙여 실행 (Flyway가 테이블 생성). 적재 주기 1분
cd backend && DB_NAME=safeoo_load INGEST_DATA_DIR=../data/load INGEST_CRON="0 */1 * * * *" SAFEOO_AI_ENABLED=false I0490_MODE=fixture ./gradlew bootRun

# 4) 마스터 넣고 파일을 inbox로 옮긴다 (다음 주기에 적재 시작)
docker compose exec -T db sh -c 'psql -q -U "$APP_DB_USER" -d safeoo_load' < data/generated/master_seed.sql
mkdir -p data/load/inbox && mv data/load/staging/* data/load/inbox/
```

측정할 때는 적재가 끝난 뒤 배치를 끄고(`INGEST_CRON=-`) 백엔드를 다시 띄운다.
