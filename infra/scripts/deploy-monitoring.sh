#!/usr/bin/env bash
# 모니터링 배포: infra/monitoring 구성을 S3에 올리고 모니터링 EC2에서 Prometheus·Grafana를 띄운다.
# 수집 대상은 앱 EC2 사설 IP로 AWS용 prometheus.yml을 새로 만든다(로컬용 host.docker.internal 대신).
# 앱을 늘리거나 다시 만들어 IP가 바뀌면 다시 실행한다.
# Grafana는 운영 화면 > 모니터링 탭과 https://<CloudFront 주소>/grafana/ 로 열린다(로그인 필요, docker-compose.ec2.yml).
# 비밀번호는 Parameter Store /safeoo/grafana/{admin,viewer}-password. 없으면 처음 실행 때 만든다.
# 사용: infra/scripts/deploy-monitoring.sh   (Jenkins 배포 작업 TARGET=monitoring도 이 스크립트를 쓴다)
source "$(dirname "$0")/common.sh"

SRC="$ROOT/infra/monitoring"
[ -f "$SRC/docker-compose.yml" ] || { log "infra/monitoring이 없습니다. 모니터링 구성이 dev에 merge된 뒤 이 브랜치에 반영하세요"; exit 1; }

MON="$(tf_out monitoring_instance_id)"
[ -n "$MON" ] || { log "모니터링 EC2가 없습니다(monitoring_enabled=false)"; exit 1; }
ARTIFACTS="$(tf_out artifacts_bucket)"
CLOUDFRONT_URL="$(tf_out cloudfront_url)"
read -r -a IPS <<< "$(tf_out app_private_ips_text)"

# 임시 파일은 저장소의 data/(Git 제외) 아래에 둔다. Git Bash의 /tmp는 Windows용 AWS CLI가 찾지 못할 수 있다
TMP="$ROOT/data/tmp-monitoring"
rm -rf "$TMP" && mkdir -p "$TMP"
trap 'rm -rf "$TMP"' EXIT
{
  cat <<'YAML'
# deploy-monitoring.sh가 만든 AWS용 설정. 앱 EC2 사설 IP를 직접 수집한다.
global:
  scrape_interval: 5s
  evaluation_interval: 5s

scrape_configs:
  - job_name: safeoo-app
    metrics_path: /actuator/prometheus
    static_configs:
      - labels:
          env: aws
        targets:
YAML
  for ip in "${IPS[@]}"; do echo "          - \"$ip:8080\""; done
  cat <<'YAML'

  - job_name: prometheus
    static_configs:
      - targets: ["localhost:9090"]
YAML
} > "$TMP/prometheus.yml"

# Grafana 비밀번호: 없을 때만 만든다(영문·숫자 24자). 값은 화면에 출력하지 않는다
ensure_param() {
  if aws ssm get-parameter --name "$1" --query Parameter.Name --output text >/dev/null 2>&1; then return; fi
  local pw
  pw="$(head -c 64 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | cut -c1-24)"
  aws ssm put-parameter --name "$1" --type SecureString --value "$pw" --description "Safeoo Grafana" >/dev/null
  log "비밀번호 만듦: $1"
}
ensure_param /safeoo/grafana/admin-password
ensure_param /safeoo/grafana/viewer-password

log "구성 업로드 → s3://$ARTIFACTS/monitoring/ (수집 대상: ${IPS[*]})"
# 로컬에서 ~/.aws를 연결하는 덧붙임 파일은 올리지 않는다(EC2는 IAM 역할을 쓴다)
aws s3 sync --only-show-errors --delete "$SRC" "s3://$ARTIFACTS/monitoring/" --exclude "docker-compose.aws.yml"
aws s3 cp --only-show-errors "$TMP/prometheus.yml" "s3://$ARTIFACTS/monitoring/prometheus/prometheus.yml"

log "모니터링 EC2에서 실행: $MON"
{
  printf 'ARTIFACTS=%q\nREGION=%q\nROOT_URL=%q\n' "$ARTIFACTS" "$AWS_REGION" "$CLOUDFRONT_URL/grafana/"
  cat <<'REMOTE'
set -euo pipefail
until command -v docker >/dev/null && docker compose version >/dev/null 2>&1; do
  echo "초기 설정(Docker 설치) 대기"; sleep 10
done
aws s3 sync --only-show-errors --delete "s3://$ARTIFACTS/monitoring/" /opt/monitoring/

fetch() { aws ssm get-parameter --region "$REGION" --with-decryption --name "$1" --query Parameter.Value --output text; }
SECRETS=/opt/monitoring-secrets
install -d -m 700 "$SECRETS"
umask 077
fetch /safeoo/grafana/admin-password > "$SECRETS/grafana-admin-password"
chown 472:0 "$SECRETS/grafana-admin-password" # Grafana 컨테이너 사용자
chmod 400 "$SECRETS/grafana-admin-password"
printf 'GRAFANA_ROOT_URL=%s\n' "$ROOT_URL" > /opt/monitoring/.env

cd /opt/monitoring
compose() { docker compose -f docker-compose.yml -f docker-compose.ec2.yml "$@"; }
compose up -d --remove-orphans
# 구성 파일이 바뀌었을 수 있으므로 다시 읽게 한다
compose restart prometheus grafana
G=http://localhost:3000/grafana
for i in $(seq 1 30); do curl -fs "$G/api/health" >/dev/null && break; sleep 2; done
curl -fs "$G/api/health" >/dev/null && echo "Grafana 정상"

# admin 비밀번호를 Parameter Store 값과 맞춘다(Grafana는 처음 뜰 때만 __FILE 값을 쓴다)
compose exec -T grafana grafana cli admin reset-admin-password --password-from-stdin < "$SECRETS/grafana-admin-password" >/dev/null
# 읽기 전용 계정 viewer: 없으면 만들고, 있으면 비밀번호를 맞춘다(새 사용자는 기본 Viewer 역할)
AUTH="$SECRETS/curl-admin"
printf 'user = "admin:%s"\n' "$(cat "$SECRETS/grafana-admin-password")" > "$AUTH"
VIEWER_PW="$(fetch /safeoo/grafana/viewer-password)"
gapi() { curl -s -K "$AUTH" -H 'Content-Type: application/json' "$@"; }
id="$(gapi "$G/api/users/lookup?loginOrEmail=viewer" | grep -o '"id":[0-9]*' | head -1 | cut -d: -f2 || true)"
if [ -z "$id" ]; then
  printf '{"name":"Safeoo monitoring viewer","login":"viewer","password":"%s"}' "$VIEWER_PW" | gapi -f -X POST "$G/api/admin/users" -d @- >/dev/null
  echo "Grafana viewer 계정 만듦"
else
  printf '{"password":"%s"}' "$VIEWER_PW" | gapi -f -X PUT "$G/api/admin/users/$id/password" -d @- >/dev/null
  echo "Grafana viewer 비밀번호 맞춤"
fi
rm -f "$AUTH"
curl -fs 'localhost:9090/api/v1/targets?state=active' | grep -o '"health":"[a-z]*"' || true
REMOTE
} | run_remote "$MON" 600

log "Grafana: $CLOUDFRONT_URL/grafana/ (운영 > 모니터링 탭). 로그인 viewer, 비밀번호 확인:"
echo "aws ssm get-parameter --with-decryption --name /safeoo/grafana/viewer-password --query Parameter.Value --output text"
log "Prometheus 보기(포트 포워딩 후 http://localhost:19090):"
echo "aws ssm start-session --target $MON --document-name AWS-StartPortForwardingSession --parameters portNumber=9090,localPortNumber=19090"
