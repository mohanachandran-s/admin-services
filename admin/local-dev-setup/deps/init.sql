-- admin-services local-dev-setup: databases for the host-run admin-service.
-- Postgres runs this once, on an empty volume (/docker-entrypoint-initdb.d).
-- Each database is built from its db_scripts, in deploy.sh order:
-- mosip_master from the repo's own db_scripts (mounted at /db_scripts), so a DDL or seed change
-- there is picked up on the next wipe; mosip_keymgr from the keymanager copy in
-- keymanager/db_scripts (mounted at /keymanager); mosip_pms from ../../db_scripts/mosip_pms (pms/init-pms.sql);
-- mosip_hotlist from ../../db_scripts/mosip_hotlist (mounted at /db_scripts); then mosip_ida and mosip_audit, the minimal databases the local stubs write (stub-db/init-stub-dbs.sql, mounted at /stub-db).

\set ON_ERROR_STOP on

-- ===================== mosip_master =====================
\set mosipdbname mosip_master
\set dbuname masteruser
\set dbuserpwd '''mosip123'''

-- ddl.sql uses \ir (relative to the file); dml.sql uses \COPY './dml/...' (relative to the cwd).
\cd /db_scripts/mosip_master
\echo '--- mosip_master: role, database, schema'
\i role_dbuser.sql
\i db.sql
\echo '--- mosip_master: ddl'
\i ddl.sql
\echo '--- mosip_master: grants'
\i grants.sql
\echo '--- mosip_master: seed data'
\i dml.sql

-- ===================== mosip_keymgr =====================
-- Tables and key policies only; keymanager/bootstrap.sh creates the keys on the first start.
\set dbuserpwd '''mosip123'''

\cd /keymanager/db_scripts/mosip_keymgr
\echo '--- mosip_keymgr: role, database, schema'
\i role_dbuser.sql
\i db.sql
\echo '--- mosip_keymgr: ddl'
\i ddl.sql
\echo '--- mosip_keymgr: grants'
\i grants.sql
\echo '--- mosip_keymgr: key policies'
\i dml.sql

-- ===================== mosip_pms =====================
-- partner-management (embedded in admin-service): role pmsuser, tables and seed data from db_scripts/mosip_pms.
\i /pms-init/init-pms.sql

-- ===================== mosip_hotlist =====================
-- hotlist (embedded in admin-service): role hotlistuser, schema hotlist, tables from the repo's db_scripts/mosip_hotlist
-- (mounted at /db_scripts), in deploy.sh order: role_dbuser, db, ddl, grants. No seed data.
-- On an existing volume (database created before hotlist was merged), run these lines once by hand with
-- psql -U postgres in the postgres container, or wipe (deletes the database and the keys).
\set mosipdbname mosip_hotlist
\set dbuname hotlistuser
\set dbuserpwd '''mosip123'''

-- ddl.sql uses \ir (relative to the file).
\cd /db_scripts/mosip_hotlist
\c postgres
\echo '--- mosip_hotlist: role, database, schema'
\i role_dbuser.sql
\i db.sql
\echo '--- mosip_hotlist: ddl'
\i ddl.sql
\echo '--- mosip_hotlist: grants'
\i grants.sql

-- ===================== mosip_ida, mosip_audit =====================
-- Written by the local stubs: websub-stub (ida.* on a PMS publish) and audit-stub (audit.app_audit_log).
-- Built last: the postgres healthcheck waits for audit.app_audit_log.
\i /stub-db/init-stub-dbs.sql
