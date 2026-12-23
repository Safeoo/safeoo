#!/bin/bash
# 모니터링 EC2 초기 설정. Docker와 Compose 플러그인 설치까지만 한다.
# Prometheus·Grafana 구성과 실행은 infra/scripts/deploy-monitoring.sh가 S3에서 받아서 한다.
set -euo pipefail

dnf install -y docker
systemctl enable --now docker

mkdir -p /usr/local/lib/docker/cli-plugins
curl -fsSL -o /usr/local/lib/docker/cli-plugins/docker-compose \
  https://github.com/docker/compose/releases/latest/download/docker-compose-linux-x86_64
chmod +x /usr/local/lib/docker/cli-plugins/docker-compose
docker compose version

mkdir -p /opt/monitoring
