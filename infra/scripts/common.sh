#!/usr/bin/env bash
# 배포 스크립트 공통: Terraform 출력 읽기, SSM 원격 실행.
# 저장소 루트에서 Git Bash로 실행한다. AWS CLI v2와 자격 증명, terraform이 필요하다.
# TF_OUTPUTS_FILE(terraform output -json 결과)을 주면 terraform 대신 그 파일에서 읽는다(Jenkins 배포, jq 필요).
set -euo pipefail

# Git Bash가 /index.html 같은 인자를 Windows 경로로 바꾸지 않게 한다(aws.exe는 Windows 프로그램)
export MSYS_NO_PATHCONV=1

# Windows 프로그램(terraform.exe, aws.exe)도 읽을 수 있게 C:/... 형식 경로를 쓴다
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && (pwd -W 2>/dev/null || pwd))"
TF_DIR="$ROOT/infra/terraform"
TERRAFORM="${TERRAFORM:-terraform}"

tf_out() {
  if [ -n "${TF_OUTPUTS_FILE:-}" ]; then
    jq -er --arg k "$1" '.[$k].value' "$TF_OUTPUTS_FILE" \
      || { echo "출력값 없음: $1 ($TF_OUTPUTS_FILE). apply 후 infra/jenkins/sync-aws.sh를 실행했는지 확인한다" >&2; return 1; }
  else
    "$TERRAFORM" -chdir="$TF_DIR" output -raw "$1"
  fi
}

export AWS_REGION="${AWS_REGION:-$(tf_out region)}"

log() { printf '[%s] %s\n' "$(date +%H:%M:%S)" "$*"; }

# 원격 셸 스크립트 실행. 스크립트는 base64로 감싸 보내서 따옴표 문제를 피한다.
# 사용: run_remote <instance-id> <timeout-sec> < script.sh
run_remote() {
  local instance="$1" timeout="$2" b64 cmd_id status
  b64="$(base64 -w0)"
  cmd_id="$(aws ssm send-command \
    --instance-ids "$instance" \
    --document-name AWS-RunShellScript \
    --timeout-seconds 60 \
    --parameters "{\"commands\":[\"echo $b64 | base64 -d > /tmp/safeoo-remote.sh && bash /tmp/safeoo-remote.sh\"],\"executionTimeout\":[\"$timeout\"]}" \
    --query Command.CommandId --output text)" || { log "명령 전송 실패: $instance"; return 1; }
  [ -n "$cmd_id" ] || { log "명령 전송 실패: $instance"; return 1; }

  local waited=0
  while :; do
    status="$(aws ssm get-command-invocation --command-id "$cmd_id" --instance-id "$instance" \
      --query Status --output text 2>/dev/null || echo Pending)"
    case "$status" in
      Pending|InProgress|Delayed)
        sleep 5; waited=$((waited + 5))
        [ "$waited" -le "$((timeout + 120))" ] || { log "결과 대기 시간 초과: $instance"; return 1; } ;;
      *) break ;;
    esac
  done

  aws ssm get-command-invocation --command-id "$cmd_id" --instance-id "$instance" \
    --query '[StandardOutputContent, StandardErrorContent]' --output text
  [ "$status" = "Success" ] || { log "원격 실행 실패: $instance ($status)"; return 1; }
}
