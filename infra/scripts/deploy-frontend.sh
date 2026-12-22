#!/usr/bin/env bash
# 프론트 배포: Vue 빌드 → S3 업로드(캐시 헤더) → /index.html 무효화(ARCHITECTURE.md §3).
# 공통 설정(vite.config.js)은 바꾸지 않고 출력 폴더만 따로 지정한다. data/는 Git 제외 폴더.
# 사용: infra/scripts/deploy-frontend.sh
source "$(dirname "$0")/common.sh"

OUT="$ROOT/data/frontend-dist"
BUCKET="$(tf_out frontend_bucket)"
DIST_ID="$(tf_out cloudfront_distribution_id)"

log "빌드 → $OUT"
(cd "$ROOT/frontend" && npm run build -- --outDir "$OUT" --emptyOutDir)

# 파일명에 해시가 붙은 assets는 1년 캐시, 그 밖의 파일은 매번 확인
log "업로드: s3://$BUCKET"
aws s3 sync --only-show-errors --delete "$OUT/assets" "s3://$BUCKET/assets" \
  --cache-control "public, max-age=31536000, immutable"
aws s3 sync --only-show-errors --delete "$OUT" "s3://$BUCKET" --exclude "assets/*" \
  --cache-control "no-cache"

log "무효화: /index.html"
aws cloudfront create-invalidation --distribution-id "$DIST_ID" --paths "/index.html" \
  --query Invalidation.Id --output text
log "배포 완료: $(tf_out cloudfront_url)"
