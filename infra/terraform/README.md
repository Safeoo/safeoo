# AWS 배포·부하 테스트 인프라 (Terraform)

설계와 근거는 `docs/infra/ARCHITECTURE.md`, 측정 방법은 `docs/infra/LOADTEST_PLAN.md`를 따른다. 이 문서는 만드는 방법과 지우는 방법만 다룬다.

```
CloudFront ─┬─ /api/* → Internal ALB → 앱 EC2 (c6i.large) → RDS PostgreSQL (db.m7g.large)
            └─ 그 외  → S3 (Vue 빌드 결과)
k6 부하 발생기 EC2 (c6i.large) → CloudFront (기본) / ALB (보조 측정)
모니터링 EC2 (t3.small): Prometheus → 앱 :8080/actuator/prometheus, Grafana → CloudWatch
```

| 파일 | 내용 |
|---|---|
| `network.tf` | VPC, 서브넷(public·private × AZ a·c), 인터넷 게이트웨이. NAT 없음 |
| `security.tf` | 보안 그룹. ALB ← CloudFront·k6, 앱 ← ALB·모니터링(8080), RDS ← 앱. 들어오는 SSH·Grafana 포트 없음 |
| `rds.tf` | RDS, 파라미터 그룹(`pg_stat_statements`, 느린 쿼리 로그 200ms, KST) |
| `compute.tf` | 앱 EC2(1~2대), 부하 발생기 EC2, 모니터링 EC2. 초기 설정은 `templates/` |
| `alb.tf` | Internal ALB, 대상 그룹(헬스체크 `/actuator/health`, 스티키 세션) |
| `s3.tf` | 프론트 버킷(CloudFront OAC만 읽기), 산출물 버킷(jar, k6 스크립트·결과) |
| `cloudfront.tf` | 배포, VPC origin, SPA 경로 Function(`templates/spa-rewrite.js`) |
| `iam.tf` | EC2 역할(SSM 접속, CloudWatch Agent, 필요한 S3·Parameter Store만). 모니터링은 CloudWatch 읽기 |
| `monitoring.tf` | CloudWatch 대시보드 1개, AWS Budgets 알림 |
| `../cloudwatch/agent-config.json` | EC2 메모리 지표(CloudWatch Agent) |

## 준비

- Terraform 1.9 이상, AWS CLI v2, Session Manager 플러그인
- AWS 자격 증명(`aws configure` 또는 `AWS_PROFILE`). 키를 이 폴더나 tfvars에 쓰지 않는다
- 적용 전 확인 목록: `ARCHITECTURE.md` §12 (RDS PostgreSQL 18 지원 여부, 단가 등)

```bash
cd infra/terraform
cp terraform.tfvars.example terraform.tfvars   # budget_email 등. Git 제외
terraform init
```

## 1. 비밀값 만들기 (Terraform 밖, 한 번)

state에 남지 않도록 AWS CLI로 Parameter Store에 직접 만든다(ARCHITECTURE.md §5). 화면에 출력하지 않는다.

```bash
read -rs -p "앱 DB 비밀번호: " P && echo && aws ssm put-parameter --name /safeoo/app/db-password --type SecureString --value "$P" --overwrite && unset P
read -rs -p "시연 계정 비밀번호: " P && echo && aws ssm put-parameter --name /safeoo/app/demo-user-password --type SecureString --value "$P" --overwrite && unset P
```

## 2. 만들기

```bash
terraform plan -out=tfplan
terraform apply tfplan
terraform output
```

CloudFront 배포 생성에 수 분이 걸린다. 앱 EC2는 Java와 Agent만 설치된 상태로 뜨고, 앱은 아직 시작하지 않는다.

## 3. 앱 DB 계정 만들기 (빈 DB일 때 한 번)

로컬 Docker의 `docker/postgres/init/01-create-app-user.sh`가 하던 일이다. RDS에서는 자동으로 되지 않는다. 앱 EC2에 접속해서 마스터 계정으로 실행한다.

```bash
terraform output app_instance_ids          # 첫 번째 ID
aws ssm start-session --target <앱 EC2 ID>
```

```bash
# 앱 EC2 안에서
export REGION=ap-northeast-2 DB_HOST=<rds_endpoint> SECRET_ARN=<rds_master_secret_arn>
export PGPASSWORD="$(aws secretsmanager get-secret-value --region $REGION --secret-id "$SECRET_ARN" --query SecretString --output text | jq -r .password)"
APP_PW="$(aws ssm get-parameter --region $REGION --with-decryption --name /safeoo/app/db-password --query Parameter.Value --output text)"
psql "host=$DB_HOST dbname=safeoo user=safeoo_admin sslmode=require" -v ON_ERROR_STOP=1 -v app_password="$APP_PW" <<'SQL'
CREATE ROLE safeoo_app LOGIN PASSWORD :'app_password';
ALTER DATABASE safeoo OWNER TO safeoo_app;
ALTER SCHEMA public OWNER TO safeoo_app;
SQL
unset PGPASSWORD APP_PW
```

스냅샷에서 복원했다면 계정과 데이터가 이미 있으므로 건너뛴다.

## 4. 배포

백엔드 jar를 `s3://<artifacts_bucket>/app/safeoo.jar`에 올리고 앱 EC2에서 `systemctl restart safeoo`를 실행하면, `start.sh`가 jar를 내려받고 Parameter Store에서 비밀값을 읽어 시작한다. Flyway가 테이블을 만든다. 프론트는 `npm run build -- --outDir dist` 결과를 프론트 버킷에 올리고 `/index.html`을 무효화한다.

스크립트: `infra/scripts/deploy-backend.sh`, `deploy-frontend.sh`. 더미 데이터 적재는 `load-data.sh`, 부하 테스트 실행은 `run-loadtest.sh`(`infra/scripts/README.md`).

모니터링(Prometheus·Grafana)은 `deploy-monitoring.sh`로 띄운다. Grafana는 CloudFront `/grafana/*` → ALB 경로 규칙 → 모니터링 EC2:3000 으로 열리고, 로그인이 필요하다(운영 > 모니터링 탭). Prometheus는 Session Manager 포트 포워딩으로만 본다. 컨테이너 안 Grafana가 IAM 역할로 CloudWatch를 읽도록 모니터링 EC2의 IMDSv2 홉 제한을 2로 둔다.

## 5. 측정 조건 바꾸기

`terraform.tfvars`에서 바꾸고 다시 `apply`한다.

| 목적 | 변수 |
|---|---|
| 배포·적재 중 비용 줄이기 | `loadgen_enabled = false` |
| 모니터링 EC2 빼기(시간당 약 $0.03 절약) | `monitoring_enabled = false` |
| 배치 실행 중 측정 | `ingest_cron = "0 * * * * *"` (1번 EC2만 켜짐) |
| 수평 확장 실험 | `app_instance_count = 2` |
| 원래 설계 검증 | `db_multi_az = true` |

`ingest_cron`을 바꾸면 앱 EC2 초기 설정이 달라져 인스턴스가 다시 만들어진다(`user_data_replace_on_change`). 다시 배포해야 한다.

## 6. 지우기

```bash
# 100만 건을 다시 적재하지 않으려면 지우기 전에 스냅샷을 남긴다
aws rds create-db-snapshot --db-instance-identifier safeoo-db --db-snapshot-identifier safeoo-load-1m
aws rds wait db-snapshot-available --db-snapshot-identifier safeoo-load-1m

terraform destroy
```

- 다음에는 `db_snapshot_identifier = "safeoo-load-1m"`으로 복원한다. 스냅샷 보관 요금이 소액 붙는다.
- S3 버킷은 내용째 지워진다(`force_destroy`). 받아 둘 k6 결과가 있으면 먼저 내려받는다.
- CloudFront 배포와 VPC origin 삭제에 수 분이 걸린다. VPC origin이 지워져야 CloudFront가 VPC에 만든 보안 그룹이 사라지고 VPC가 지워진다.
- Budgets는 알림일 뿐이다. 끝나면 반드시 destroy하고, 콘솔에서 남은 리소스가 없는지 확인한다.
