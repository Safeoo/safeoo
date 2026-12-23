# 로컬 지표 수집 (Prometheus + Grafana)

부하 테스트 중 앱 내부(응답 시간, DB 커넥션 풀, 스레드, JVM)와 AWS 자원(EC2·RDS·ALB·CloudFront)을 Grafana에서 본다. 측정 기준은 `docs/infra/LOADTEST_PLAN.md`의 지표 표를 따른다.
AWS에서는 같은 구성을 모니터링 EC2에 올린다(배포 브랜치 `infra/terraform`, `infra/scripts/deploy-monitoring.sh`).

## 구성

| 파일 | 내용 |
|---|---|
| `docker-compose.yml` | Prometheus(127.0.0.1:9090), Grafana(127.0.0.1:3000). 루트 `docker-compose.yml`(공통 환경)과 분리 |
| `prometheus/prometheus.yml` | 앱 `host.docker.internal:8080/actuator/prometheus`를 5초마다 수집 |
| `docker-compose.aws.yml` | 로컬에서 CloudWatch를 볼 때만 덧붙임. 내 PC의 `~/.aws`를 읽기 전용으로 연결 |
| `grafana/provisioning/` | Prometheus·CloudWatch 데이터 소스와 대시보드 자동 등록 |
| `grafana/dashboards/safeoo-app.json` | 대시보드 "Safeoo 앱 성능"(Prometheus, Grafana 시작 화면) |
| `grafana/dashboards/safeoo-infra.json` | 대시보드 "Safeoo 인프라 (CloudWatch)" |

Grafana는 로그인 없이 쓰는 **로컬 전용** 설정이다(127.0.0.1에만 열림). 외부에 열 때는 이 설정을 그대로 쓰지 않는다.

## 실행

1. 앱을 띄운다: `backend/`에서 `./gradlew bootRun`
2. `infra/monitoring/`에서 `docker compose up -d`
3. http://localhost:3000 → 대시보드 "Safeoo 앱 성능"
4. 부하를 넣는다: `loadtest/README.md`

끄기: `docker compose down` (수집 데이터까지 지우려면 `down -v`)

AWS 리소스가 떠 있을 때 로컬에서 CloudWatch까지 보려면:
`docker compose -f docker-compose.yml -f docker-compose.aws.yml up -d`
(AWS 모니터링 EC2에서는 IAM 역할로 읽으므로 이 파일이 필요 없다)

## 앱 쪽 전제 (지표 내보내기, 별도 작업)

대시보드가 동작하려면 앱이 아래를 갖춰야 한다. 지금 `dev`의 앱은 `/actuator/health`만 열려 있어 수집 대상이 `down`으로 보인다.

| 항목 | 설정 | 쓰는 패널 |
|---|---|---|
| Prometheus 레지스트리 | `io.micrometer:micrometer-registry-prometheus` 의존성 | 전체 |
| 엔드포인트 노출 | `management.endpoints.web.exposure.include: health,prometheus` | 전체 |
| 응답 시간 히스토그램 | `management.metrics.distribution.percentiles-histogram.http.server.requests: true` | p95·p99 |
| Tomcat 스레드 지표 | `server.tomcat.mbeanregistry.enabled: true` | Tomcat 스레드 |

`/actuator/prometheus`는 로그인 없이 열려도 외부에서는 닿지 않는다. AWS에서 CloudFront는 `/api/*`만 ALB로 보내고, Prometheus는 VPC 안에서 앱 EC2의 8080으로 직접 수집한다.

## 대시보드

| 구역 | 패널 | 보는 것 |
|---|---|---|
| 요약 | TPS, 평균, p95, 오류율 | 목표(30 TPS, 평균 200ms, p95 1초, 오류율 1%) 충족 여부 |
| 처리량과 응답 시간 | TPS, 응답 시간(평균·p95·p99), API별 TPS, API별 p95 | 포화 시점, 느려지는 API |
| DB 커넥션 풀 | 사용·대기·최대, 대기 요청, 획득·사용 시간 | 풀 부족인지 DB 지연인지 |
| Tomcat·JVM | 스레드, 힙, GC 정지, CPU | 앱 서버 자원 한계 |
| 배치 | 실행 중인 배치 | 배치 중 조회 성능 측정 구간 표시 |

**Safeoo 인프라 (CloudWatch)** 는 요청 경로 순서로 본다.

| 구역 | 패널 | 보는 것 |
|---|---|---|
| 요청 경로 | CloudFront 요청·원본 지연·오류율, ALB 응답 시간(평균·p95)·요청·5xx | k6 지연과 비교해 지연 구간을 나눔(CloudFront·네트워크 vs 앱) |
| 앱 EC2 | CPU, 메모리 | 앱 서버 자원 한계 |
| RDS | CPU, 여유 메모리, 연결 수, IOPS, 디스크 지연·대기열 | DB 병목 |
| 부하 발생기 | CPU, 메모리 | 발생기가 먼저 포화되지 않았는지 |

대상(앱 EC2, 부하 발생기, RDS, ALB, CloudFront)은 화면 위 변수로 자동 선택된다. 앱 EC2와 부하 발생기는 Name 태그(`safeoo-app-*`, `safeoo-loadgen`)로 찾는다.
지표 주기는 1분이다(EC2 세부 모니터링, CloudWatch Agent 60초). 메모리는 CloudWatch Agent가 보내는 `CWAgent/mem_used_percent`다.

TPS·응답 시간은 로그인(`/api/auth/**`)을 빼고 계산한다(k6의 `kind:query`와 같은 기준). 앱에서 잰 값이므로 k6 값과 차이가 나면 앱 바깥 구간(CloudFront·ALB·네트워크)을 의심한다.
DB 서버 CPU는 이 대시보드에 없다. 로컬은 `docker stats`, AWS는 CloudWatch(RDS `CPUUtilization`)로 본다.

## 로컬 확인 결과 (2026-12-23)

앱 쪽 전제를 로컬에서만 임시로 적용하고(커밋하지 않음) k6 `load.js`(VU 20, 3분)로 확인했다.

- 수집 대상 `up`, 지표 이름이 대시보드 쿼리와 일치
- 배치 패널을 뺀 19개 패널 모두 값 표시(배치 패널은 배치 실행 때 값이 생김)
- CloudWatch: 데이터 소스 상태 OK, 변수 조회와 패널 쿼리 형식 확인(우리 리소스가 없어 값 확인은 AWS 배포 때)
