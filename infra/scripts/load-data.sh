#!/usr/bin/env bash
# 더미 데이터 적재(RDS). 로컬에서 만든 시뮬레이터 파일을 1번 앱 EC2로 옮겨 앱의 적재 배치로 넣는다.
# 적재가 끝나면 RDS 스냅샷을 남겨 다음부터는 복원한다(infra/terraform/README.md §6).
#
#   start  : 마스터 seed 적재, CSV를 inbox에 넣고 적재 주기를 1분으로 켜서 재시작
#   status : 적재 진행 상황(파일 상태, 거래 건수)
#   finish : 적재 주기를 원래대로 되돌리고 재시작, 정합성 SQL 실행
#
# 준비: deploy-backend.sh로 한 번 배포해서 Flyway가 테이블을 만든 상태.
# 데이터 만들기(로컬): python simulator/generate_bulk.py --rows 1000000 --out data/load/staging
# 사용: infra/scripts/load-data.sh start|status|finish
source "$(dirname "$0")/common.sh"

DATA_DIR="${DATA_DIR:-$ROOT/data/load/staging}"
SEED="${SEED:-$ROOT/data/generated/master_seed.sql}"
ARTIFACTS="$(tf_out artifacts_bucket)"
read -r -a INSTANCES <<< "$(tf_out app_instance_ids_text)"
APP1="${INSTANCES[0]}"

# 원격 공통: 앱 계정으로 psql
REMOTE_PSQL='
set -euo pipefail
source /opt/safeoo/app.env
REGION="$(curl -s -H "X-aws-ec2-metadata-token: $(curl -s -X PUT http://169.254.169.254/latest/api/token -H "X-aws-ec2-metadata-token-ttl-seconds: 60")" http://169.254.169.254/latest/meta-data/placement/region)"
export PGPASSWORD="$(aws ssm get-parameter --region "$REGION" --with-decryption --name /safeoo/app/db-password --query Parameter.Value --output text)"
q() { psql "host=$DB_HOST dbname=$DB_NAME user=$DB_USERNAME sslmode=require" -v ON_ERROR_STOP=1 -At "$@"; }
'

case "${1:-}" in
  start)
    [ -f "$SEED" ] || { log "마스터 seed 없음: $SEED"; exit 1; }
    # 생성기 출력 구조 그대로: <사업장>/<파일>.csv + 완료 표시 .done
    n="$(find "$DATA_DIR" -name '*.csv' | wc -l)"
    [ "$n" -gt 0 ] || { log "CSV 없음: $DATA_DIR"; exit 1; }
    log "업로드: seed, CSV ${n}개 → s3://$ARTIFACTS/data/"
    aws s3 cp --only-show-errors "$SEED" "s3://$ARTIFACTS/data/master_seed.sql"
    aws s3 sync --only-show-errors --delete "$DATA_DIR" "s3://$ARTIFACTS/data/inbox" --exclude "*" --include "*.csv" --include "*.done"

    log "원격: seed 적재 → CSV 배치 → 적재 주기 1분으로 재시작 ($APP1)"
    run_remote "$APP1" 1800 <<REMOTE
$REMOTE_PSQL
if [ "\$(q -c 'SELECT count(*) FROM site')" = "0" ]; then
  aws s3 cp --only-show-errors s3://$ARTIFACTS/data/master_seed.sql /tmp/master_seed.sql
  q -q -f /tmp/master_seed.sql
  echo "seed 적재: 사업장 \$(q -c 'SELECT count(*) FROM site'), 품목 \$(q -c 'SELECT count(*) FROM item')"
else
  echo "마스터가 이미 있어 seed는 건너뜀"
fi
aws s3 sync --only-show-errors s3://$ARTIFACTS/data/inbox /opt/safeoo/data/inbox
chown -R safeoo:safeoo /opt/safeoo/data
echo "inbox CSV: \$(find /opt/safeoo/data/inbox -name '*.csv' | wc -l)개"
echo 'INGEST_CRON="0 * * * * *"' > /opt/safeoo/ingest-override.env
mkdir -p /etc/systemd/system/safeoo.service.d
printf '[Service]\nEnvironmentFile=/opt/safeoo/ingest-override.env\n' > /etc/systemd/system/safeoo.service.d/ingest.conf
systemctl daemon-reload
systemctl restart safeoo
echo "재시작. 다음 정각 분부터 적재 시작"
REMOTE
    log "진행 확인: infra/scripts/load-data.sh status (100만 건 로컬 기준 약 10분)"
    ;;

  status)
    run_remote "$APP1" 120 <<REMOTE
$REMOTE_PSQL
echo "inbox 남은 CSV: \$(find /opt/safeoo/data/inbox -name '*.csv' | wc -l)"
q -c "SELECT status, count(*) FROM ingest_file GROUP BY status ORDER BY status"
echo "거래: \$(q -c 'SELECT count(*) FROM inventory_txn')"
REMOTE
    ;;

  finish)
    log "원격: 적재 주기 되돌리고 재시작, 정합성 확인 ($APP1)"
    run_remote "$APP1" 600 <<REMOTE
$REMOTE_PSQL
rm -f /etc/systemd/system/safeoo.service.d/ingest.conf /opt/safeoo/ingest-override.env
systemctl daemon-reload
systemctl restart safeoo
echo "거래: \$(q -c 'SELECT count(*) FROM inventory_txn'), 잔량: \$(q -c 'SELECT count(*) FROM inventory_balance'), LOT: \$(q -c 'SELECT count(*) FROM lot'), 계보: \$(q -c 'SELECT count(*) FROM lot_genealogy')"
# 불변식(PROJECT_SPEC 정합성 SQL): 거래 합계 = 잔량, 음수 재고 0
echo "거래 합계와 잔량 불일치: \$(q -c "WITH t AS (SELECT site_id, lot_id, SUM(qty_delta) qty FROM inventory_txn GROUP BY site_id, lot_id)
  SELECT count(*) FROM t FULL JOIN inventory_balance b USING (site_id, lot_id) WHERE b.lot_id IS NULL OR t.lot_id IS NULL OR t.qty <> b.qty")"
echo "음수 재고: \$(q -c 'SELECT count(*) FROM inventory_balance WHERE qty < 0')"
q -c "ANALYZE"
echo "DB 크기: \$(q -c 'SELECT pg_size_pretty(pg_database_size(current_database()))')"
REMOTE
    log "스냅샷 남기기: aws rds create-db-snapshot --db-instance-identifier safeoo-db --db-snapshot-identifier safeoo-load-1m"
    ;;

  *)
    echo "사용: $0 start|status|finish" >&2
    exit 2
    ;;
esac
