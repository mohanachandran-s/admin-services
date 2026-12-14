# partner-management (PMS) in the local stack

admin-service embeds the partner-management module (`/v1/partnermanager`, `/v1/policymanager`). Local only: nothing
here is read by any environment deployment.

| File | Purpose |
|---|---|
| `init-pms.sql` | Builds `mosip_pms` (role `pmsuser`) from `../../../../db_scripts/mosip_pms` in `deploy.sh` order (role, db, ddl, grants, dml), on an LF-normalised copy, as the former standalone PMS local stack did (`deps/db/init.sh`). Called by `../init.sql` on an empty volume |

PMS settings: there are no PMS config files. The shared values are in the partner management block of
`../mosip-config/admin-default.properties`. To change one locally, set it in admin-service's
`application-local.properties`, as `pms.<key>` if the block has that name, else as `<key>` (on the command line
`-Dpms.<key>` or `-D<key>`); see `../mosip-config/README.md`, "Override order". The four PMS JSON files in `../mosip-config` are verbatim copies of
`mosip-config` `develop` @ `1a773e26` (same commit as the former standalone PMS local stack, with the
`# upstream:` values restored). PMS stubs: `../wiremock/mappings/pms-services.json`; PMS tokens (`pms-client`,
`keycloak-admin-cli`, `partner-admin`, `ftm-provider`): `../../tools/jwt/tokens.properties`. keymanager creates the
`PMS` master key on start (`../keymanager/bootstrap.sh`).

Local mocks ported from the former standalone PMS local stack (git `2b8d1ad`, `pms/local-dev-setup`):

| Former stack | Here |
|---|---|
| `deps/token-stub` | `../token-stub` (rig logins; users and roles from `tools/jwt/tokens.properties`) |
| `deps/audit-stub` | `../audit-stub` (WireMock `POST /v1/auditmanager/audits`) |
| `deps/websub-stub` | `../websub-stub` (`pms.mosip.websub.url` in admin-service's `application-local.properties` points straight at it) |
| `deps/db/ida.sql`, `audit.sql` | `../stub-db` |
| WireMock notifier, datashare, eSignet | `../wiremock/mappings/pms-services.json` (same requests and responses, port 8083) |
| WireMock masterdata templates, devices search | not ported: the real masterdata module in admin-service answers (`mosip.kernel.masterdata.url`); the PMS email templates are in the `mosip_master` seed |
| WireMock actuator health / info | `actuator-health`, `actuator-info` in `../wiremock/mappings/admin-services.json` |
| Key Manager static seed (`keymgr-static-seed.sql` + `TEST-ONLY-pms-keymanager-ks.p12`) | not ported: this stack's keymanager creates `ROOT` and `PMS` itself (`PMS/PII-DATA` on first use); a committed keystore would not pair with the `keymanager-keys` volume |
| `--low-mem` WireMock keymanager stub | not ported: the real keymanager always runs |

## A database created before PMS was merged

`init.sql` runs only on an empty volume, and postgres stays unhealthy until `mosip_pms` exists. Either `wipe`
(resets the database and the keystore together), or keep the data and build `mosip_pms` once:

```bash
docker compose -f deps/docker-compose.yml up -d postgres
docker compose -f deps/docker-compose.yml exec -T postgres psql -U postgres -f /pms-init/init-pms.sql
```

Upgrade scripts for `mosip_pms` are in `../../../../db_upgrade_scripts/mosip_pms` (not run by the local stack).
