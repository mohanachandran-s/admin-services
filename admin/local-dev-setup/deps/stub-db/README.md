# stub-db

`mosip_ida` and `mosip_audit` for the local stubs. Local only; minimal schemas, not the IDA or auditmanager DDL.
`ida.sql` and `audit.sql` are the former standalone PMS local stack's `deps/db/ida.sql` and `deps/db/audit.sql` (git
`2b8d1ad`), only the header comments changed.

| File | Purpose |
|---|---|
| `init-stub-dbs.sql` | Creates both databases (owner `postgres`, no extra roles) when missing, then runs the two files below. Called by `../init.sql` on an empty volume; idempotent |
| `ida.sql` | `ida.partner_data`, `policy_data`, `api_key_data`, `partner_mapping`, `misp_license_data`, `oidc_client_data`, `ca_cert_store` (written by `../websub-stub`, cleaned up by the PMS API test rig) |
| `audit.sql` | `audit.app_audit_log` (written by `../audit-stub`, read and cleaned up by the API test rigs) |

## A database created before the stubs

`init.sql` runs only on an empty volume. To add the two databases to a running stack without a wipe:

```bash
docker compose -f deps/docker-compose.yml up -d postgres
docker compose -f deps/docker-compose.yml exec -T postgres psql -U postgres -v ON_ERROR_STOP=1 -f /stub-db/init-stub-dbs.sql
```
