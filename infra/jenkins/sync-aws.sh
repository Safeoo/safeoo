#!/usr/bin/env bash
# terraform apply 후 한 번 실행한다(Git Bash, infra/jenkins에서). 배포 작업(safeoo-deploy)이 쓸 값을 secrets/(Git 제외)에 넣고
# 컨트롤러를 다시 만들어 Jenkins 자격 증명에 반영한다. 값은 화면에 출력하지 않는다.
#   aws_credentials: ~/.aws/credentials 사본(기존 자격 증명을 그대로 쓴다)
#   tf_outputs.json: terraform output -json 결과(버킷·인스턴스·대상 그룹 등. 민감한 출력값 없음)
# 사용: ./sync-aws.sh [--no-restart]
#   TF_DIR: Terraform 상태가 있는 폴더(기본 ../terraform). Jenkins를 다른 작업 폴더(git worktree)에서 띄웠다면 원래 폴더를 준다
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p secrets

CRED="${AWS_SHARED_CREDENTIALS_FILE:-$HOME/.aws/credentials}"
[ -s "$CRED" ] || { echo "AWS 자격 증명 파일이 없다: $CRED (aws configure 먼저)"; exit 1; }
cp "$CRED" secrets/aws_credentials
chmod 600 secrets/aws_credentials
echo "복사: AWS 자격 증명 → secrets/aws_credentials"

TF_DIR="${TF_DIR:-../terraform}"
terraform -chdir="$TF_DIR" output -json > secrets/tf_outputs.json.tmp
if [ "$(tr -d ' \n\r' < secrets/tf_outputs.json.tmp)" = "{}" ]; then
  rm -f secrets/tf_outputs.json.tmp
  echo "terraform 출력값이 비어 있다. apply한 뒤 다시 실행한다"; exit 1
fi
mv secrets/tf_outputs.json.tmp secrets/tf_outputs.json
echo "저장: terraform 출력값 → secrets/tf_outputs.json"

if [ "${1:-}" != "--no-restart" ]; then
  # Docker secrets와 JCasC는 컨테이너를 새로 만들 때 읽는다. 빌드 에이전트와 CI DB는 그대로 둔다
  docker compose up -d --force-recreate --no-deps jenkins
  echo "컨트롤러 재시작. 1분쯤 뒤 http://localhost:8081 에서 safeoo-deploy를 실행할 수 있다"
fi
