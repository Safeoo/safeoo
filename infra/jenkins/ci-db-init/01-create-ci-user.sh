#!/bin/sh
# CI 전용 계정을 만들고 safeoo_ci DB의 소유자로 지정한다. 개발 DB의 앱 계정과 같은 권한 범위(DB 소유자, 관리자 아님).
# 비밀번호는 /run/secrets/CI_DB_PASSWORD 파일에서 읽는다. 데이터가 메모리(tmpfs)라 컨테이너를 새로 띄울 때마다 실행된다.
set -e

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
  -v ci_user="$CI_DB_USER" -v ci_password="$(cat /run/secrets/CI_DB_PASSWORD)" -v db_name="$POSTGRES_DB" <<'SQL'
CREATE ROLE :"ci_user" LOGIN PASSWORD :'ci_password';
ALTER DATABASE :"db_name" OWNER TO :"ci_user";
ALTER SCHEMA public OWNER TO :"ci_user";
SQL
