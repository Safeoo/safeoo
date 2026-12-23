#!/usr/bin/env bash
# 백엔드 배포: jar 빌드 → S3 업로드 → 앱 EC2에서 서비스 재시작 → ALB 헬스 확인.
# 앱은 시작할 때 S3에서 jar를 받고 Parameter Store에서 비밀값을 읽는다(templates/app-user-data.sh.tftpl).
# 사용: infra/scripts/deploy-backend.sh [--skip-build]
source "$(dirname "$0")/common.sh"

if [ "${1:-}" != "--skip-build" ]; then
  # 테스트는 돌리지 않는다. 백엔드 테스트는 로컬 DB를 비우므로 배포와 분리한다(PR 전에 따로 실행)
  log "jar 빌드"
  (cd "$ROOT/backend" && ./gradlew -q bootJar)
fi

JAR="$(ls "$ROOT"/backend/build/libs/*.jar | grep -v -- '-plain' | head -1)"
ARTIFACTS="$(tf_out artifacts_bucket)"
TG="$(tf_out target_group_arn)"
read -r -a INSTANCES <<< "$(tf_out app_instance_ids_text)"

log "업로드: $(basename "$JAR") → s3://$ARTIFACTS/app/safeoo.jar"
aws s3 cp --only-show-errors "$JAR" "s3://$ARTIFACTS/app/safeoo.jar"

for id in "${INSTANCES[@]}"; do
  log "재시작: $id"
  run_remote "$id" 120 <<'REMOTE'
systemctl restart safeoo
sleep 3
systemctl is-active safeoo
REMOTE
done

log "ALB 대상 헬스 확인(Flyway 포함 최대 수 분)"
targets=()
for id in "${INSTANCES[@]}"; do targets+=("Id=$id,Port=8080"); done
aws elbv2 wait target-in-service --target-group-arn "$TG" --targets "${targets[@]}"
log "배포 완료: $(tf_out cloudfront_url)"
