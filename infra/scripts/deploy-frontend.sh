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
# Content-Type은 확장자로 직접 지정한다. Windows의 AWS CLI는 레지스트리로 추측해 .js를 text/plain으로 올리기도 하는데,
# 그러면 브라우저가 모듈 스크립트 실행을 거부한다
upload() {  # upload <원본> <대상> <cache-control> [sync 추가 인자...]
  local src="$1" dst="$2" cache="$3"; shift 3
  aws s3 sync --only-show-errors "$src" "$dst" --cache-control "$cache" "$@" \
    --exclude "*.js" --exclude "*.css" --exclude "*.html" --exclude "*.svg"
  local ext type
  for ext in js css html svg; do
    case "$ext" in
      js) type="text/javascript; charset=utf-8" ;; css) type="text/css; charset=utf-8" ;;
      html) type="text/html; charset=utf-8" ;; svg) type="image/svg+xml" ;;
    esac
    aws s3 sync --only-show-errors "$src" "$dst" --cache-control "$cache" "$@" \
      --exclude "*" --include "*.$ext" --content-type "$type"
  done
}
upload "$OUT/assets" "s3://$BUCKET/assets" "public, max-age=31536000, immutable" --delete
upload "$OUT" "s3://$BUCKET" "no-cache" --exclude "assets/*"
# 지난 배포의 파일 정리(assets 외)
aws s3 sync --only-show-errors --delete "$OUT" "s3://$BUCKET" --exclude "assets/*" --size-only --cache-control "no-cache" \
  --exclude "*.js" --exclude "*.css" --exclude "*.html" --exclude "*.svg"

log "무효화: /index.html"
aws cloudfront create-invalidation --distribution-id "$DIST_ID" --paths "/index.html" \
  --query Invalidation.Id --output text
log "배포 완료: $(tf_out cloudfront_url)"
