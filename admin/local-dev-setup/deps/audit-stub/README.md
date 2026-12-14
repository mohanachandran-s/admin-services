# audit-stub

kernel-auditmanager stand-in (compose service `audit-stub`, image `node:22.24.0-alpine3.25`, host port
`127.0.0.1:8085`). Local only; never deploy. `server.js` is the former standalone PMS local stack's audit stub,
unchanged (git `2b8d1ad`, `pms/local-dev-setup/deps/audit-stub/server.js`).

WireMock forwards `POST /v1/auditmanager/audits` here (`../wiremock/mappings/admin-services.json`,
`auditmanager-audits`); admin-service and the embedded PMS module both send their audits to WireMock.

| Request | Response |
|---|---|
| Valid `AuditRequestDto` | `200`, `response.status: true`; one row in `mosip_audit.audit.app_audit_log` (`log_id` random UUID, `cr_by` = `createdBy`) |
| A field missing or too long | `200`, `errors` `KER-AUD-001` per field (as auditmanager's bean validation); nothing written |
| Not JSON, or `actionTimeStamp` not `yyyy-MM-dd'T'HH:mm:ss.SSS'Z'` | `200`, `errors` `KER-AUD-002` |
| Insert fails | `200`, `status: true` (auditmanager swallows the DB error too); logged |

Database: `mosip_audit`, built by `../stub-db/init-stub-dbs.sql`. Connects as `postgres` (`PG_*` in
`../docker-compose.yml`) with `../pg-lite/pg.js`.
