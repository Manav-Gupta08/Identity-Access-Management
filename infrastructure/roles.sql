-- Creates the two database roles the platform uses. Run it once with psql, as a superuser connected to
-- the platform's database, with both passwords in the environment:
--   iam_owner  owns the schema and runs migrations
--   iam_app    used at runtime; cannot bypass row-level security or change the schema
\set ON_ERROR_STOP on
\getenv owner_password IAM_DB_OWNER_PASSWORD
\getenv app_password IAM_DB_APP_PASSWORD

CREATE ROLE iam_owner LOGIN PASSWORD :'owner_password' NOSUPERUSER NOCREATEDB NOCREATEROLE;
CREATE ROLE iam_app LOGIN PASSWORD :'app_password' NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS;
REVOKE ALL ON DATABASE :"DBNAME" FROM PUBLIC;
GRANT CONNECT, CREATE, TEMPORARY ON DATABASE :"DBNAME" TO iam_owner;
GRANT CONNECT ON DATABASE :"DBNAME" TO iam_app;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO iam_owner;
GRANT USAGE ON SCHEMA public TO iam_app;
