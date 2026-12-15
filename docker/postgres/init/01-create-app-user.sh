#!/bin/sh
# 앱 계정을 만들고 safeoo DB의 소유자로 지정한다.
# 소유자라서 이 DB 안에서만 테이블 생성(Flyway)과 신뢰 확장(pg_trgm) 설치가 가능하고, 다른 DB나 서버 설정 권한은 없다.
# 데이터 볼륨이 비어 있을 때 한 번만 실행된다. 비밀번호를 바꾸려면: docker compose down -v 후 다시 up
set -e

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
  -v app_user="$APP_DB_USER" -v app_password="$APP_DB_PASSWORD" -v db_name="$POSTGRES_DB" <<'SQL'
CREATE ROLE :"app_user" LOGIN PASSWORD :'app_password';
ALTER DATABASE :"db_name" OWNER TO :"app_user";
ALTER SCHEMA public OWNER TO :"app_user";
SQL
