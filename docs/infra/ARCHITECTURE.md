# AWS 인프라 설계 (배포 + 부하 테스트)

> 담당: 윤수 · 작성: 2026-12-22 · 관련: ⑮ 인프라 확장, DEC-006
> 부하 테스트 방법과 판단 기준은 `docs/infra/LOADTEST_PLAN.md`를 따른다.
> 구성도: `docs/infra/diagrams/aws-architecture.drawio` (설명용), `aws-architecture-submit.drawio` (제출용, 설명 문구 없이 구성만). draw.io, AWS 공식 아이콘. 수정 후 PNG 다시 만들기: `draw.io.exe --export --format png --scale 1.3 --border 20 --output aws-architecture.png aws-architecture.drawio`

## 1. 목적과 범위

프론트(Vue)와 백엔드(Spring Boot)를 실제 사용자가 접속하는 구조로 배포하고, **그 구조 그대로** 부하 테스트를 한다. 부하 발생기도 사용자와 같은 경로(CloudFront)로 요청을 보내서, 측정 결과가 실제 사용 환경을 반영하게 한다.

다만 상용 서비스에 필요한 인프라를 모두 갖추지는 않는다. 다음 두 가지에 맞춰 구성한다.

- 부하 테스트 결과가 사양과 구조 외의 변수에 흔들리지 않게 한다.
- 비용을 테스트 시간에만 쓴다.

리소스는 전부 Terraform으로 만들고, 테스트할 때만 `apply`하고 끝나면 `destroy`한다. 처음 고른 사양이 최적이라고 가정하지 않는다. 측정 결과를 보고 사양과 구조를 조정한다.

## 2. 구성

![AWS 인프라 구성도](diagrams/aws-architecture.png)

```
[사용자 브라우저] ─┐
                   ├─HTTPS─▶ [CloudFront] ─┬─ /api/* ──────▶ [Internal ALB] ─:8080─▶ [앱 EC2] ─:5432─▶ [RDS]
[k6 부하 발생기] ──┘                        ├─ /grafana/* ──▶ [Internal ALB] ─:3000─▶ [모니터링 EC2 Grafana]
                                            └─ 그 외 ───────▶ [S3 (Vue 빌드 결과)]
CloudWatch: CloudFront·ALB·EC2·RDS 지표 → 대시보드 1개
```

| 구성 요소 | 사양 | 위치 | 역할 |
|---|---|---|---|
| CloudFront | 배포 1개, 기본 도메인(`*.cloudfront.net`) | 엣지 (글로벌) | 단일 진입점. 화면은 S3, `/api/*`·`/grafana/*`는 ALB로 전달 |
| S3 | 버킷 2개 (모두 비공개) | 서울 리전 | 프론트: 정적 파일(Vue 빌드 결과, CloudFront OAC만 읽음). 산출물: 앱 jar, k6 스크립트·결과, 적재 데이터(EC2가 IAM 역할로 내려받음) |
| Internal ALB | 1개 | private 서브넷 (AZ a·c) | CloudFront VPC origin으로 연결. 수평 확장 실험 때 부하 분산 |
| 앱 EC2 | **c6i.large** (2 vCPU, 4GB), gp3 20GB | public 서브넷 (AZ a) | Spring Boot 실행(API + Batch 한 앱, DEC-006). JVM 힙 2GB |
| RDS PostgreSQL | **db.m7g.large** (2 vCPU, 8GB), gp3 50GB, Single-AZ | private 서브넷 AZ a (앱 EC2와 같은 AZ. DB 서브넷 그룹은 AZ a·c) | PostgreSQL 실행. 100만 건 데이터와 인덱스 |
| 부하 발생기 EC2 | **c6i.large** (2 vCPU, 4GB) | public 서브넷 (AZ c) | k6 실행. 기본은 CloudFront 도메인으로, 보조 측정은 ALB로 직접 요청 |
| 모니터링 EC2 | **t3.small** (2 vCPU, 2GB) | public 서브넷 (AZ a) | Prometheus(앱 지표 5초 수집)·Grafana(Prometheus + CloudWatch). ALB에서 오는 Grafana(3000)만 받음. Prometheus는 Session Manager 포트 포워딩으로 접속 |

### 앱과 DB에 t계열을 쓰지 않는 이유

| 구분 | t3 계열 | c6i·m7g 계열 |
|---|---|---|
| CPU 성능 방식 | 버스트형 | 비버스트형 |
| CPU 크레딧 | 사용 | 사용하지 않음 |
| 적합한 환경 | 평소 부하가 낮고 일시적으로 증가하는 서비스 | 지속적인 연산이 필요한 서비스 |
| 성능 측정 | 크레딧 모드와 잔량을 고려해야 함 | 비교적 일관된 CPU 성능 |

t3는 Standard 모드에서 크레딧이 소진되면 기준 성능으로 제한되고, Unlimited 모드에서는 추가 요금을 내고 높은 사용률을 유지한다. 어느 쪽이든 "크레딧 상태"라는 변수가 측정에 끼어든다. 성능 측정에서 불필요한 변수를 줄이려고 측정 대상(앱·DB)은 비버스트형으로 고른다.

부하 발생기도 비버스트형을 쓴다. 부하 발생기가 먼저 한계에 닿으면 측정 결과 전체가 무의미해지기 때문이다.

### 사양을 고른 근거

- **앱 c6i.large**: 2 vCPU라 CPU 병목이 드러나기 쉽다. 4GB면 JVM 힙 2GB와 OS·CloudWatch Agent 여유가 있다.
- **RDS db.m7g.large**: 8GB 메모리로 100만 건 거래 테이블과 인덱스 대부분이 공유 버퍼·OS 캐시에 올라간다. 디스크 I/O보다 쿼리 자체의 비용을 보게 된다.
- **모니터링 t3.small**: 측정 대상이 아니라서 버스트형도 된다. 앱·부하 발생기와 따로 두어 수집·화면이 측정 자원을 쓰지 않게 한다. Jenkins를 함께 올리면 t3.medium 이상으로 올린다.
- **부하 발생기 c6i.large**: 최대 VU 150 안팎을 12분 동안 계속 돌린다(LOADTEST_PLAN §3). 측정에 따라 최대 VU를 수백 개로 올릴 수 있다. t3.small(2GB, 버스트형)로는 메모리와 CPU 크레딧이 먼저 바닥날 수 있다. CPU·메모리를 대시보드에서 함께 보고, 포화되면 그 측정은 버린다.

### 배치 실행 위치

API와 배치(거래 적재)는 한 앱에서 돈다(DEC-006). 부하 테스트와 수평 확장 실험에서 배치는 다음처럼 다룬다.

| 상황 | 처리 | 근거 |
|---|---|---|
| 기본 측정 | 배치 끔 (`safeoo.ingest.cron=-`) | 2 vCPU를 배치와 나눠 쓰면 조회 결과가 왜곡됨. 배치 영향은 LOADTEST_PLAN §7 ②에서 따로 측정 |
| EC2 2대로 확장 | **배치는 1번 EC2에서만** 켜고, 2번은 `-` | 적재할 CSV가 각 EC2의 로컬 폴더(`data/inbox`)에 있으므로 한 대에서만 처리하는 것이 자연스럽다(DEC-007) |
| 두 대에서 동시에 돌 경우 | 이미 막혀 있음 | 적재는 PostgreSQL advisory lock으로 한 번에 하나만 돈다(`IngestLock`, DB 락이라 앱이 여러 대여도 지켜짐). 같은 파일·거래는 sha256과 `(site, txn_id)` `ON CONFLICT`로 중복 반영되지 않는다 |

다른 주기 작업(공고 수집 등)이 추가되면 같은 원칙을 따른다. 1번 EC2에서만 켜고, 중복 실행 방지를 확인한다.

## 3. 프론트 배포 (S3 + CloudFront)

로컬과 명세(PROJECT_SPEC §11)에서는 Vue 빌드 결과를 Spring Boot 정적 리소스로 넣어 앱 하나로 띄운다. AWS에서는 **프론트를 S3 + CloudFront로 분리한다.** 정적 파일은 CloudFront 캐시가 처리하므로 앱 EC2는 API 처리만 맡는다. 운영 서비스의 일반적인 구성이기도 하다.

### CloudFront 동작

| 경로 | 원본 | 캐시 | 전달하는 값 | 비고 |
|---|---|---|---|---|
| `/api/*` | Internal ALB (VPC origin) | 안 함 (`CachingDisabled`) | 쿠키, 쿼리 문자열, 헤더 전체(`AllViewer`) | 세션 쿠키와 CSRF 헤더(`X-XSRF-TOKEN`)가 그대로 넘어가야 함. GET 외 메서드 허용 |
| `/grafana/*` | Internal ALB (VPC origin) → 모니터링 EC2 | 안 함 (`CachingDisabled`) | `AllViewer` | 운영 화면 > 모니터링 탭이 같은 출처로 Grafana를 화면 안에 넣는다. Grafana 로그인 쿠키 전달 |
| 그 외 (기본) | S3 (OAC) | 함 (`CachingOptimized`) | 없음 | SPA 경로는 CloudFront Function으로 처리 |

**같은 도메인으로 묶는 이유**: 프론트는 `/api`를 같은 출처로 부르고, 로그인은 세션 쿠키(SameSite=Lax)와 CSRF 토큰으로 처리한다(`frontend/src/api/client.js`). CloudFront 도메인 하나 아래에 화면과 API를 함께 두면 지금 코드를 바꾸지 않고 그대로 동작한다. 도메인을 나누면 CORS, 쿠키, CSRF 설정을 고쳐야 한다.

**SPA 경로 처리**: 라우터가 history 모드(`createWebHistory`)라서 `/inventory` 같은 화면 경로를 직접 열면 S3에 그 파일이 없다.

- CloudFront의 "오류 응답 → index.html" 설정은 쓰지 않는다. 이 설정은 배포 전체에 적용되어, API가 돌려준 403·404까지 HTML로 바뀐다(프론트의 오류 처리가 깨짐).
- 대신 기본 동작(S3)에만 **CloudFront Function**을 붙인다. 확장자가 없는 경로를 `/index.html`로 바꾼다. `/api/*`에는 붙이지 않는다.

**캐시 설정**

| 파일 | Cache-Control | 이유 |
|---|---|---|
| `index.html` | `no-cache` | 새로 배포하면 바로 반영 |
| `assets/*` (파일명에 해시 포함) | `max-age=31536000, immutable` | 내용이 바뀌면 파일명이 바뀌므로 오래 캐시해도 됨 |

배포 후에는 `/index.html`만 무효화(invalidation)한다.

**빌드**: `vite.config.js`의 출력 경로는 `backend/src/main/resources/static`이다. 공통 설정을 바꾸지 않고, AWS 배포 때는 `npm run build -- --outDir dist`로 별도 폴더에 빌드해서 S3에 올린다.

## 4. 네트워크

| 항목 | 설정 | 이유 |
|---|---|---|
| 리전 | 서울 (ap-northeast-2) 단일 | 사용자가 국내. 재해 복구는 이번 목적이 아님 |
| VPC | 10.0.0.0/16, AZ 2개(a·c) | ALB는 서로 다른 AZ의 서브넷 2개가 필수 |
| public 서브넷 | AZ a: 앱 EC2 / AZ c: 부하 발생기 | NAT Gateway 없이 패키지 설치·SSM 접속을 하려고 public에 둠 |
| private 서브넷 | AZ a·c: Internal ALB, RDS | 외부에서 직접 닿지 않음 |
| CloudFront → ALB | **VPC origin** | ALB를 인터넷에 공개하지 않고 CloudFront만 접근. 원본을 우회하는 직접 접근이 없음 |
| HTTPS | CloudFront 기본 인증서(`*.cloudfront.net`) | 사용자 도메인·ACM 인증서 없이 HTTPS. CloudFront → ALB 구간은 AWS 내부 HTTP |

**보안 그룹**

| 대상 | 인바운드 허용 |
|---|---|
| ALB (리스너 HTTP :80) | CloudFront VPC origin → 80, 부하 발생기 보안 그룹 → 80 (보조 측정용). 경로 규칙: `/grafana/*` → Grafana 대상 그룹, 그 외 → 앱 |
| 앱 EC2 | ALB 보안 그룹 → 8080 |
| RDS | 앱 EC2 보안 그룹 → 5432 |
| 부하 발생기 | 없음 (아웃바운드로 CloudFront·ALB에 요청) |
| 모니터링 EC2 | ALB 보안 그룹 → 3000 (Grafana) |

SSH 포트는 열지 않는다. 접속은 SSM Session Manager로 하고, DB 작업(앱 계정 생성, 데이터 적재)은 앱 EC2에 접속해서 한다.

## 5. 비밀값

| 비밀값 | 저장 위치 | Terraform state에 남는가 |
|---|---|---|
| RDS 마스터 비밀번호 | Secrets Manager (RDS가 생성·관리, `manage_master_user_password`) | 남지 않음 |
| 앱 DB 계정(`safeoo_app`) 비밀번호 | SSM Parameter Store SecureString. 배포 단계에서 AWS CLI로 직접 만든다(Terraform 밖) | 남지 않음 |
| `DEMO_USER_PASSWORD` | 위와 같음 | 남지 않음 |
| Grafana `admin`·`viewer` 비밀번호 | Parameter Store `/safeoo/grafana/*`. `deploy-monitoring.sh`가 없을 때만 만든다 | 남지 않음 |

- 앱 EC2는 시작할 때 IAM 역할로 Parameter Store에서 값을 읽어 환경 변수로 넘긴다.
- Terraform state(`*.tfstate`)는 리소스 ID 등을 담으므로 GitHub에 올리지 않는다. 비밀번호를 위처럼 state 밖에 두더라도 마찬가지다. `infra/terraform/.gitignore`에 등록한다.
- 로컬 Docker의 `01-create-app-user.sh`가 하던 앱 계정 생성(DB 소유자 지정)은 RDS에서는 자동으로 되지 않는다. 배포 절차에서 마스터 계정으로 한 번 실행한다.

## 6. 모니터링

AWS 지표는 CloudWatch 대시보드에 모으고, 앱 내부 지표는 모니터링 EC2의 Prometheus가 수집한다. 두 가지를 모니터링 EC2의 Grafana에서 함께 본다(대시보드 "Safeoo 앱 성능", "Safeoo 인프라 (CloudWatch)", `infra/monitoring`). 판단 기준은 LOADTEST_PLAN §6이다.

| 대상 | 지표 | 비고 |
|---|---|---|
| CloudFront | Requests, 4xxErrorRate, 5xxErrorRate, OriginLatency | 지표가 **us-east-1**에 쌓인다(대시보드에서 리전 지정). OriginLatency는 추가 지표를 켜야 나옴(소액) |
| ALB | RequestCount, TargetResponseTime, HTTPCode_Target_5XX_Count | 백엔드 구간 응답 시간 |
| 앱 EC2 | CPUUtilization, mem_used_percent | 메모리는 CloudWatch Agent 필요. 테스트 중 세부 모니터링(1분) |
| RDS | CPUUtilization, FreeableMemory, DatabaseConnections | 기본 1분 단위 |
| RDS 내부 | 대기 이벤트, 쿼리별 실행 시간 | Database Insights(기본 등급), `pg_stat_statements`, 느린 쿼리 로그(`log_min_duration_statement`, 파라미터 그룹) |
| 앱 내부 | TPS·응답 시간(API별), Hikari 활성·대기 커넥션, Tomcat 사용 중 스레드, JVM 힙, GC 시간, 배치 실행 | Micrometer Prometheus 레지스트리(`/actuator/prometheus`) → 모니터링 EC2의 Prometheus가 VPC 안에서 수집 |
| 부하 발생기 | CPUUtilization, mem_used_percent | 부하 발생기가 한계가 아닌지 확인 (Agent) |

**구간별 지연 분리**: k6가 재는 지연은 CloudFront를 거친 전체 시간이다. 두 가지로 나눠 본다.
- ALB의 TargetResponseTime(백엔드 처리 시간)과 비교한다.
- 같은 스크립트로 ALB에 직접 요청하는 보조 측정(LOADTEST_PLAN §5.1)과 비교한다.

**앱 내부 지표는 백엔드 변경이 필요하다.** Prometheus 레지스트리 의존성과 엔드포인트 노출 설정을 백엔드에 추가한다(예원 담당, 별도 PR). CloudWatch 레지스트리 대신 Prometheus를 쓰는 이유: 5초 단위로 수집할 수 있고, 로컬과 AWS에서 같은 대시보드를 쓸 수 있으며, CloudWatch 사용자 지표 요금이 들지 않는다. `/actuator/prometheus`는 외부에서 닿지 않는다(CloudFront는 `/api/*`·`/grafana/*`만 ALB로 보내고, ALB는 `/grafana/*`만 모니터링 EC2로 보냄).

**화면에서 보기(운영 > 모니터링 탭, 시스템 관리자만)**: Grafana 앱 대시보드를 운영 화면 안에 넣는다(iframe, kiosk 모드).
- 경로: CloudFront `/grafana/*` → ALB 경로 규칙 → 모니터링 EC2:3000. Grafana는 `/grafana/` 하위 경로로 서빙한다.
- 인증: AWS Grafana는 익명 접근을 끄고 로그인을 켠다(`infra/monitoring/docker-compose.ec2.yml`). 처음 열 때 읽기 전용 계정 `viewer`로 한 번 로그인한다. 앱 로그인과 따로라서 두 번 로그인하지만, 앱이 Grafana 요청을 대신 넘기면 그 요청이 앱 지표(TPS·지연)에 섞여 측정을 흐린다.
- 로컬: Vite가 `/grafana`를 로컬 Grafana(3000)로 넘긴다. 로컬 Grafana는 로그인 없이 쓴다.

## 7. 비용

| 구성 요소 | 시간당 (추정) |
|---|---|
| RDS db.m7g.large | ~$0.20 |
| 앱 EC2 c6i.large | ~$0.10 |
| ALB (기본 시간 요금) | ~$0.03 |
| 부하 발생기 c6i.large | ~$0.10 |
| 모니터링 t3.small | ~$0.03 |
| 기타 (공인 IPv4, EBS, 세부 모니터링, Agent·앱 지표) | ~$0.03 |
| CloudFront, S3 | 사용량 기준. 이번 규모에서는 거의 0 |
| **합계** | **약 $0.49/시간** |

**30시간 사용 시 약 $14.70.** 부하 발생기는 테스트하지 않는 시간(배포·적재 작업 중)에는 중지해 두면 그만큼 줄어든다. 배포·적재·테스트·개선 반복을 합친 예상 사용 시간이다. 단가는 추정값이며, 서울 리전의 실제 청구 금액으로 검증하지 않았다. `apply` 전에 AWS 요금 페이지로 다시 확인한다.

- **CloudFront**: 요청 수와 전송량으로 과금되며 월 무료 사용량이 있다. 최대 VU 150(think time 1초, 최대 약 125 TPS)으로 12분 테스트하면 약 5만 건이다. 정확한 무료 한도는 적용 전에 확인한다.
- **S3**: Vue 빌드 결과는 수 MB라 보관·요청 요금이 거의 없다.

**주의**

- **ALB는 시간 요금 외에 LCU 요금이 따로 붙는다.** LCU는 요청량·연결 수·처리 데이터량으로 정해지며, 부하 테스트 중에는 평소보다 커진다.
- **AWS Budgets는 비용 상한이 아니라 알림이다.** $10·$20에서 알림을 받도록 설정하지만, $20을 넘어도 리소스가 자동으로 종료되지 않는다. 테스트가 끝나면 반드시 `destroy`한다.
- **`terraform destroy`는 RDS와 데이터까지 지운다.** 다음 테스트 때 100만 건을 다시 적재해야 한다. 적재 시간이 길면 최종 스냅샷을 남기고 다음에 스냅샷에서 복원하는 방식을 쓴다. 스냅샷 보관 요금이 소액 발생한다.
- **CloudFront 배포는 생성·삭제에 수 분이 걸린다.** `apply`·`destroy` 시간이 그만큼 늘어난다.
- **세부 모니터링은 테스트하는 동안만 켠다.**

## 8. 비용 때문에 생략하거나 줄인 것

| 기술 | 원래 설계 | 이번 선택 | 생략한 이유 |
|---|---|---|---|
| Multi-Region | 서울 + 재해 복구 리전 | 서울 단일 | 재해 복구가 현재 목적이 아님 |
| Multi-AZ DB | RDS Multi-AZ (대기 인스턴스) | Single-AZ | 고가용성보다 성능 측정에 집중. Multi-AZ는 RDS 비용이 약 2배 |
| Auto Scaling | Auto Scaling Group | EC2 대수 고정 (1대 → 필요하면 2대) | 서버 대수를 고정해야 개선 전후를 비교할 수 있음 |
| NAT Gateway | 앱을 private 서브넷에 두고 NAT로 외부 접근 | 앱을 public 서브넷에 두고 보안 그룹으로 ALB만 허용 | NAT Gateway는 시간 요금과 데이터 처리 요금이 추가로 붙음 |
| 배치 전용 서버 | API와 배치를 별도 인스턴스로 분리 | 한 앱에서 실행 (DEC-006) | 초기 인프라 구성을 단순하게 유지 |
| 사용자 도메인 | Route 53 도메인 + ACM 인증서 | CloudFront 기본 도메인 | 도메인 구입·관리가 성능 측정과 무관 |
| WAF | CloudFront에 AWS WAF 연결 | 연결하지 않음 | 요청당 요금이 붙고, 부하 테스트 요청이 차단 규칙에 걸릴 수 있음 |

배치 전용 서버를 두지 않는 대신, 배치 실행 중 조회 성능을 따로 검증한다. 배치를 끈 상태에서 기본 병목을 분석한 뒤, 배치 실행 중 p95 ≤ 2초(NFR-PERF-03)를 확인한다(LOADTEST_PLAN §7). 넘으면 DEC-006의 재검토 조건(배치 분리)에 해당한다.

## 9. 구조 개선 후보

측정 결과를 보고 병목에 맞는 것만 적용한다. 순서는 정하지 않는다.

| 병목 | 개선 후보 | 구조 변화 |
|---|---|---|
| 앱 EC2 CPU | **수평 확장: 앱 EC2 2대** (AZ c의 public 서브넷에 추가) | ALB 대상 그룹에 1대 추가. 부하 대상 주소는 그대로 |
| 앱 EC2 CPU | 수직 확장: c6i.xlarge | 인스턴스 유형만 변경 |
| RDS CPU | 쿼리·인덱스 개선, 또는 db.m7g.xlarge | 코드·DB 변경, 또는 인스턴스 유형만 변경 |
| 커넥션 대기 | Hikari 풀 크기 조정 | 앱 설정만 변경 |
| 배치 중 조회 저하 | 배치를 별도 EC2로 분리 (같은 jar, `batch` 프로파일) | EC2 1대 추가 |
| 세션 고정으로 부하 쏠림·세션 유실 | Redis 세션 (아래 참고) | ElastiCache 추가, 백엔드에 Spring Session 적용 |

### 수평 확장과 세션

서버 메모리에 묶인 상태는 **로그인 세션 하나뿐**이다. CSRF 토큰은 쿠키에 저장되므로(`CookieCsrfTokenRepository`) 어느 서버로 가도 검증된다. 로그인 세션은 Tomcat 메모리에 있어서, EC2가 2대가 되면 같은 사용자의 요청이 같은 서버로 가야 한다.

**이번 범위에서는 ALB 스티키 세션(쿠키 기반)으로 해결한다.**

| 확인할 점 | 판단 |
|---|---|
| CloudFront를 거쳐도 동작하나 | `/api/*`는 쿠키를 모두 전달하고 캐시하지 않으므로 ALB 스티키 쿠키(`AWSALB`)가 유지된다 |
| 부하가 쏠리지 않나 | VU마다 쿠키가 따로 있어 VU 하나가 서버 하나에 붙는다. VU가 수십 개 이상이면 대체로 고르게 나뉜다. ALB 대상별 요청 수로 실제 비율을 확인한다 |
| 수평 확장 효과를 제대로 재나 | 바꾸는 변수가 EC2 대수 하나뿐이다. Redis를 함께 넣으면 요청마다 세션 조회가 추가되고 Redis가 새 병목 후보가 되어, 확장 효과와 섞인다 |
| 설정 | 스티키 유지 시간은 앱 세션 만료(8시간) 이상. k6는 `noCookiesReset: true`. 테스트 직전에 두 서버를 모두 띄우고 각 VU가 새로 로그인 |

**Redis 세션이 필요해지는 조건**: 아래 중 하나가 목표가 되면 스티키 세션으로는 부족하다. 그때 Redis(ElastiCache + Spring Session) 도입을 개선 실험 하나로 진행한다.

| 조건 | 스티키 세션으로 안 되는 이유 |
|---|---|
| Auto Scaling (서버가 자주 늘고 줄어듦) | 빠지는 서버에 붙은 사용자가 모두 로그아웃된다 |
| 무중단 배포 (서버를 하나씩 교체) | 교체되는 서버의 세션이 사라진다. 지금은 서버 1대에 새 jar를 배포해도 모든 사용자가 다시 로그인해야 한다 |
| 장애 전환 (서버 하나가 죽어도 서비스 유지) | 죽은 서버의 세션은 복구할 수 없다 |
| 고른 분산이 필수 (사용자·VU가 적어 쏠림이 측정을 흐림) | 사용자 단위로 고정되므로 쏠림을 피할 수 없다 |

## 10. 원래 설계 검증 (선택)

쓸 때만 `apply`하므로, 비용 때문에 생략한 것도 **켜 둔 시간만큼만** 과금된다. 시간이 남으면 마지막에 2~3시간 동안 아래를 켜고 같은 스크립트로 측정한다(LOADTEST_PLAN §10의 5).

| 항목 | 변경 | 확인할 것 |
|---|---|---|
| NAT Gateway + 앱 private 배치 | 앱 EC2를 private 서브넷으로 옮기고 NAT로 외부 접근 | 동작에 문제가 없는지, 지연 변화 |
| RDS Multi-AZ | 대기 인스턴스 추가 | 배치 실행 중(쓰기) 성능 변화 |

구조가 바뀌므로 기준값과 직접 비교하지 않는다. 운영 설계에서 무엇이 달라지는지 확인하는 용도다. 데이터는 스냅샷에서 복원한다.

## 11. 명세와 다른 점

| 항목 | 명세 | 이 설계 | 처리 |
|---|---|---|---|
| 클라우드 배포 | 제외 범위(§1) | AWS 배포 | ⑮ 인프라 확장으로 진행. 팀 공유 완료 |
| 배포 단위 | 프론트 빌드를 백엔드에 넣어 앱 하나로 배포(§11, DEC-006) | AWS에서는 프론트를 S3 + CloudFront로 분리 | 로컬 실행 방식은 그대로. 명세 반영은 별도 PR로 제안 |

## 12. 적용 전 확인할 것

- [ ] RDS에서 PostgreSQL 18을 지원하는지 확인. 지원하지 않으면 17로 하고, 로컬(18)과 버전이 다르다는 점을 결과에 적는다
- [ ] Terraform AWS provider에서 CloudFront VPC origin(`aws_cloudfront_vpc_origin`)을 쓸 수 있는 버전 확인
- [ ] CloudFront 대상 부하 테스트에 대한 AWS 안내 확인 (이번 규모는 작지만 조건 확인)
- [ ] 서울 리전 단가 재확인 (EC2, RDS, ALB LCU, CloudFront)
- [ ] RDS Database Insights 기본 등급(무료)이 db.m7g.large·PostgreSQL 버전에서 되는지 확인
- [ ] Micrometer CloudWatch 레지스트리 적용을 팀에 공유 (백엔드 의존성 추가)
- [ ] AWS Budgets 알림 수신 주소
