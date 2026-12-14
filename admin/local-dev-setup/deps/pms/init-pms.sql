-- admin-services local-dev-setup: mosip_pms for the partner-management module embedded in admin-service.
-- Run by ../init.sql on an empty volume. On an existing volume (database created before PMS was merged),
-- run it once by hand:
--   docker compose -f deps/docker-compose.yml exec -T postgres psql -U postgres -f /pms-init/init-pms.sql
-- Built from the repo's db_scripts/mosip_pms (mounted read-only at /pms_db_scripts/mosip_pms) in
-- deploy.sh order, as the former standalone PMS local stack's deps/db/init.sh did: role_dbuser, db, ddl, grants, dml.

\set ON_ERROR_STOP on

-- A checkout with core.autocrlf=true has CRLF in db_scripts; quoted multi-line CSV fields would then carry
-- a CR into the seeded data. Work on an LF-normalised copy (the mount stays read-only).
\! rm -rf /tmp/pms-db && cp -r /pms_db_scripts/mosip_pms /tmp/pms-db && find /tmp/pms-db -type f \( -name '*.sql' -o -name '*.csv' \) -exec sed -i 's/\r$//' {} +

\set mosipdbname mosip_pms
\set dbuname pmsuser
\set dbuserpwd '''mosip123'''

-- ddl.sql uses \ir (relative to the file); dml.sql uses \COPY './dml/...' (relative to the cwd).
\cd /tmp/pms-db
\c postgres
\echo '--- mosip_pms: role, database, schema'
\i role_dbuser.sql
\i db.sql
\echo '--- mosip_pms: ddl'
\i ddl.sql
\echo '--- mosip_pms: grants'
\i grants.sql
\echo '--- mosip_pms: seed data'
\i dml.sql
