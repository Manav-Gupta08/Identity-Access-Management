#!/bin/sh
# Creates the two database roles the backend uses:
#   owner role - owns the schema and runs migrations
#   app role   - used at runtime; cannot bypass row-level security or change the schema
set -eu

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
  -v owner_password="$IAM_DB_OWNER_PASSWORD" \
  -v app_password="$IAM_DB_APP_PASSWORD" \
  -v db="$POSTGRES_DB" <<'SQL'
CREATE ROLE iam_owner LOGIN PASSWORD :'owner_password' NOSUPERUSER NOCREATEDB NOCREATEROLE;
CREATE ROLE iam_app LOGIN PASSWORD :'app_password' NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS;
REVOKE ALL ON DATABASE :"db" FROM PUBLIC;
GRANT CONNECT, CREATE, TEMPORARY ON DATABASE :"db" TO iam_owner;
GRANT CONNECT ON DATABASE :"db" TO iam_app;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO iam_owner;
GRANT USAGE ON SCHEMA public TO iam_app;
SQL
