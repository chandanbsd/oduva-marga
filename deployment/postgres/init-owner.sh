#!/usr/bin/env bash
set -euo pipefail

psql --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" -X -v ON_ERROR_STOP=1 \
    -v database="$POSTGRES_DB" -v owner="$MARGA_DB_OWNER" -v password="$MARGA_DB_OWNER_PASSWORD" <<'SQL'
create role :"owner" login password :'password';
alter database :"database" owner to :"owner";
SQL
