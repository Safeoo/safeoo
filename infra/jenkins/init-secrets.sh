#!/usr/bin/env bash
# 처음 한 번(또는 새 PC에서) 실행한다. 이미 있는 파일은 건드리지 않는다. 결과는 secrets/(Git 제외)에만 남고 화면에 출력하지 않는다.
#   agent_ssh_key(.pub): 컨트롤러가 빌드 에이전트에 SSH로 붙는 키. 개인 키는 컨트롤러만, 공개 키는 에이전트만 받는다
#   ci_db_password / ci_db_admin_password: CI 전용 DB의 테스트 계정·관리자 비밀번호(무작위)
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p secrets

random_secret() { head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n'; }

if [ ! -f secrets/agent_ssh_key ]; then
  ssh-keygen -q -t ed25519 -N "" -C "safeoo-jenkins-agent" -f secrets/agent_ssh_key
  echo "만듦: secrets/agent_ssh_key, secrets/agent_ssh_key.pub"
fi
for name in ci_db_password ci_db_admin_password; do
  if [ ! -f "secrets/$name" ]; then
    random_secret > "secrets/$name"
    echo "만듦: secrets/$name"
  fi
done
# 배포 작업용 자리. 실제 값은 apply 후 sync-aws.sh가 채운다(비어 있으면 배포 작업만 실패하고 CI는 돈다)
[ -f secrets/aws_credentials ] || { : > secrets/aws_credentials; echo "만듦(빈 파일): secrets/aws_credentials"; }
[ -f secrets/tf_outputs.json ] || { echo '{}' > secrets/tf_outputs.json; echo "만듦(빈 값): secrets/tf_outputs.json"; }
echo "완료. 비밀번호를 바꾸려면 secrets/의 해당 파일을 지우고 다시 실행한 뒤 docker compose up -d"
