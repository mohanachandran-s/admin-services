# websub-stub

WebSub hub stand-in (compose service `websub-stub`, image `node:22.24.0-alpine3.25`, host port `127.0.0.1:9191`).
Local only; never deploy. `hub.js` is the former standalone PMS local stack's WebSub stub, unchanged (git `2b8d1ad`,
`pms/local-dev-setup/deps/websub-stub/hub.js`).

| Request on `/hub` | Response |
|---|---|
| `hub.mode` `register`, `unregister`, `subscribe`, `unsubscribe`, `publish` (form, JSON or query string) | `202` |
| Other `hub.mode` | `400` |

On `publish` it also plays IDA, the subscriber: for the PMS topics (`PARTNER_UPDATED`, `APIKEY_APPROVED`,
`APIKEY_UPDATED`, `APIKEY_STATUS_UPDATED`, `APIKEY_EXPIRED`, `POLICY_UPDATED`, `MISP_LICENSE_GENERATED`,
`MISP_LICENSE_UPDATED`, `OIDC_CLIENT_CREATED`, `OIDC_CLIENT_UPDATED`) it upserts `event.data` into `mosip_ida`
(`partner_data`, `policy_data`, `api_key_data`, `partner_mapping`, `misp_license_data`, `oidc_client_data`) before the
`202`, so the PMS API test rig's DB checks find the data. Other topics (admin's masterdata events) are only logged.
A failed write is logged and never fails the publish.

How the app reaches it:

| Who | URL | Path |
|---|---|---|
| admin-service (admin, masterdata) | `mosip.websub.url=http://localhost:8083` (admin-service `application-local.properties`) | WireMock `/hub` (`websub-hub` in `../wiremock/mappings/admin-services.json`) forwards here |
| the embedded PMS module | `pms.mosip.websub.url=http://localhost:9191` (same file; PMS reads the `pms.` name first) | direct |

Database: `mosip_ida`, built by `../stub-db/init-stub-dbs.sql`. Connects as `postgres` (`PG_*` in
`../docker-compose.yml`) with `../pg-lite/pg.js`.
