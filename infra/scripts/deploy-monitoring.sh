#!/usr/bin/env bash
# 모니터링 배포: infra/monitoring 구성을 S3에 올리고 모니터링 EC2에서 Prometheus·Grafana를 띄운다.
# 수집 대상은 앱 EC2 사설 IP로 AWS용 prometheus.yml을 새로 만든다(로컬용 host.docker.internal 대신).
# 앱을 늘리거나 다시 만들어 IP가 바뀌면 다시 실행한다.
# 사용: infra/scripts/deploy-monitoring.sh
# Grafana 보기: 마지막에 출력되는 포트 포워딩 명령을 실행하고 http://localhost:3000
source "$(dirname "$0")/common.sh"

SRC="$ROOT/infra/monitoring"
[ -f "$SRC/docker-compose.yml" ] || { log "infra/monitoring이 없습니다. 모니터링 구성이 dev에 merge된 뒤 이 브랜치에 반영하세요"; exit 1; }

MON="$(tf_out monitoring_instance_id)"
[ -n "$MON" ] || { log "모니터링 EC2가 없습니다(monitoring_enabled=false)"; exit 1; }
ARTIFACTS="$(tf_out artifacts_bucket)"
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

log "구성 업로드 → s3://$ARTIFACTS/monitoring/ (수집 대상: ${IPS[*]})"
# 로컬에서 ~/.aws를 연결하는 덧붙임 파일은 올리지 않는다(EC2는 IAM 역할을 쓴다)
aws s3 sync --only-show-errors --delete "$SRC" "s3://$ARTIFACTS/monitoring/" --exclude "docker-compose.aws.yml"
aws s3 cp --only-show-errors "$TMP/prometheus.yml" "s3://$ARTIFACTS/monitoring/prometheus/prometheus.yml"

log "모니터링 EC2에서 실행: $MON"
run_remote "$MON" 600 <<REMOTE
set -euo pipefail
until command -v docker >/dev/null && docker compose version >/dev/null 2>&1; do
  echo "초기 설정(Docker 설치) 대기"; sleep 10
done
aws s3 sync --only-show-errors --delete s3://$ARTIFACTS/monitoring/ /opt/monitoring/
cd /opt/monitoring
docker compose up -d --remove-orphans
# 구성 파일이 바뀌었을 수 있으므로 다시 읽게 한다
docker compose restart prometheus grafana
for i in \$(seq 1 30); do curl -fs localhost:3000/api/health >/dev/null && break; sleep 2; done
curl -fs localhost:3000/api/health
curl -fs 'localhost:9090/api/v1/targets?state=active' | grep -o '"health":"[a-z]*"' || true
REMOTE

log "Grafana 보기(내 PC에서 실행해 둔 채로 http://localhost:3000):"
echo "aws ssm start-session --target $MON --document-name AWS-StartPortForwardingSession --parameters portNumber=3000,localPortNumber=3000"
