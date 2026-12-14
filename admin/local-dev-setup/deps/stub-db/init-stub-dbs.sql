-- mosip_ida and mosip_audit for the local stubs (local only, never used by any environment deployment).
-- Called by ../init.sql on a fresh volume (mounted at /stub-db). Idempotent, so it can also be applied to a running
-- postgres without a wipe:
--   docker exec admin_local_postgres psql -U postgres -v ON_ERROR_STOP=1 -f /stub-db/init-stub-dbs.sql
-- Only the tables the stubs write and the API test rigs read or clean up (minimal schemas, not the IDA / audit DDL):
--   mosip_ida   ida.*                    written by websub-stub (../websub-stub/hub.js) on a PMS publish
--   mosip_audit audit.app_audit_log      written by audit-stub  (../audit-stub/server.js)
-- The stubs connect as postgres; there are no ida / audit database roles.

\set ON_ERROR_STOP on

\c postgres
SELECT 'CREATE DATABASE mosip_ida ENCODING = ''UTF8'' TABLESPACE = pg_default OWNER = postgres'
  WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'mosip_ida') \gexec
\echo '--- mosip_ida: tables'
\c mosip_ida
\i /stub-db/ida.sql

\c postgres
SELECT 'CREATE DATABASE mosip_audit ENCODING = ''UTF8'' TABLESPACE = pg_default OWNER = postgres'
  WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'mosip_audit') \gexec
\echo '--- mosip_audit: tables'
\c mosip_audit
\i /stub-db/audit.sql

\c postgres
