#!/usr/bin/env bash
# AWS 부하 테스트 실행: k6 스크립트를 S3로 올리고 부하 발생기 EC2에서 실행, 결과를 내려받는다.
# 비밀번호는 부하 발생기가 Parameter Store에서 직접 읽는다(로컬·명령 기록에 남지 않음).
#
# 사용: infra/scripts/run-loadtest.sh <scenario> [cloudfront|alb] [k6 -e 인자...]
#   infra/scripts/run-loadtest.sh smoke
#   infra/scripts/run-loadtest.sh load cloudfront MAX_VUS=150 RAMP=3m HOLD=0s   # 탐색
#   infra/scripts/run-loadtest.sh load cloudfront MAX_VUS=150                   # 기본 측정
#   infra/scripts/run-loadtest.sh load alb MAX_VUS=150                          # 보조 측정(LOADTEST_PLAN §5.1)
# 결과: data/loadtest/aws/<시각>-<scenario>-<target>/ (Git 제외)
# 종료 코드: k6 종료 코드를 그대로 돌려준다(0 통과, 99 임계값 실패·자동 중단, 그 밖은 실행 오류). 실패해도 결과는 내려받는다
source "$(dirname "$0")/common.sh"

SCENARIO="${1:?scenario 이름(smoke|load|batch-concurrent)}"
TARGET="${2:-cloudfront}"
shift $(( $# >= 2 ? 2 : 1 ))

[ -f "$ROOT/loadtest/scenarios/$SCENARIO.js" ] || { log "시나리오 없음: loadtest/scenarios/$SCENARIO.js"; exit 1; }
case "$TARGET" in
  cloudfront) BASE_URL="$(tf_out cloudfront_url)" ;;
  alb)        BASE_URL="$(tf_out alb_url)" ;;
  *) log "대상은 cloudfront 또는 alb"; exit 1 ;;
esac

LOADGEN="$(tf_out loadgen_instance_id 2>/dev/null || true)"
[ -n "$LOADGEN" ] && [ "$LOADGEN" != "null" ] || { log "부하 발생기가 없음: loadgen_enabled = true로 apply"; exit 1; }
ARTIFACTS="$(tf_out artifacts_bucket)"
RUN_ID="$(date +%Y%m%d-%H%M%S)-$SCENARIO-$TARGET"

ENV_ARGS="-e BASE_URL=$BASE_URL"
for kv in "$@"; do
  [[ "$kv" =~ ^[A-Z_]+=[A-Za-z0-9._:/-]+$ ]] || { log "k6 인자는 KEY=VALUE 형식: $kv"; exit 1; }
  ENV_ARGS="$ENV_ARGS -e $kv"
done

log "스크립트 업로드 → s3://$ARTIFACTS/loadtest/"
aws s3 sync --only-show-errors --delete "$ROOT/loadtest" "s3://$ARTIFACTS/loadtest" --exclude "*__pycache__*"

log "실행: $SCENARIO → $BASE_URL ($RUN_ID)"
set +e
run_remote "$LOADGEN" 3600 <<REMOTE
set -euo pipefail
source /etc/profile.d/loadtest.sh
ulimit -n 65536
WORK=/opt/loadtest-runs/$RUN_ID
mkdir -p \$WORK/data/loadtest && cd \$WORK
aws s3 sync --only-show-errors s3://$ARTIFACTS/loadtest loadtest
export LOADTEST_PASSWORD="\$(aws ssm get-parameter --region \$AWS_REGION --with-decryption --name /safeoo/app/demo-user-password --query Parameter.Value --output text)"
set +e
k6 run --quiet --no-color $ENV_ARGS --out csv=data/loadtest/raw.csv.gz loadtest/scenarios/$SCENARIO.js > data/loadtest/k6.log 2>&1
code=\$?
set -e
unset LOADTEST_PASSWORD
echo "\$code" > data/loadtest/exit-code
aws s3 sync --only-show-errors data/loadtest s3://$ARTIFACTS/results/$RUN_ID
tail -n 40 data/loadtest/k6.log
echo "k6 exit code: \$code"
# 결과를 올린 뒤 k6 종료 코드로 끝낸다(호출자에게 실패를 넘김)
exit \$code
REMOTE
remote_status=$?
set -e

# 원격이 실패해도 결과는 먼저 내려받는다
OUT="$ROOT/data/loadtest/aws/$RUN_ID"
mkdir -p "$OUT"
aws s3 sync --only-show-errors "s3://$ARTIFACTS/results/$RUN_ID" "$OUT" || log "결과 내려받기 실패: s3://$ARTIFACTS/results/$RUN_ID"
log "결과: $OUT"
if [ "$SCENARIO" = "load" ] && [ -f "$OUT/raw.csv.gz" ]; then
  log "구간 분석: python loadtest/tools/timeline.py \"$OUT/raw.csv.gz\""
fi

# 종료 코드: k6가 남긴 값을 우선 쓴다. 없으면(원격 실행 자체가 실패) 원격 결과를 쓴다
if [ -f "$OUT/exit-code" ]; then
  code="$(tr -d '[:space:]' < "$OUT/exit-code")"
else
  code=$(( remote_status == 0 ? 0 : 1 ))
fi
case "$code" in
  0)  log "k6 통과" ;;
  99) log "k6 임계값 실패 또는 자동 중단(99). 결과는 저장됨. 탐색 측정에서 한계를 넘긴 경우라면 예상된 결과" ;;
  *)  log "k6 실행 오류($code). $OUT/k6.log 확인" ;;
esac
exit "$code"
