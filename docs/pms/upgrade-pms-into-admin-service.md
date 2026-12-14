# Upgrade guide: partner management runs in admin-service

Partner management (PMS: the partner and the policy APIs) is now part of `admin-service`. There is one jar, one
image and one configuration. The `partner-management-service` image is no longer built, and
`partner-management-default.properties` is no longer read.

## What stays the same

- The API paths `/v1/partnermanager` and `/v1/policymanager`, their requests, responses, error codes and roles.
- The databases. No script has to be run for this change; PMS keeps `mosip_pms`.
- The Keycloak clients and the secret names: `mosip.pms.client.secret`, `db.dbuser.password`,
  `keycloak.admin.password`.
- `http://pms-partner.pms` and `http://pms-policy.pms` for callers in the cluster. `mosip.pms.policymanager.url` in
  `application-default.properties` can stay `http://pms-policy.pms`.

## What changes

| Area | Change |
|---|---|
| Configuration | All PMS settings move to `admin-default.properties` in `mosip-config`; 31 of them get the prefix `pms.`. admin-service does not start when a required one is missing |
| Helm chart `admin-service` (`0.0.2-develop`) | Sized for both services: memory limit 5000Mi and request 2700Mi (was 2700Mi and 1620Mi), CPU 1200m and 350m (was 500m and 250m), heap `-Xms2560M -Xmx3584M`, up to 300 Tomcat threads. The startup probe allows 320 seconds (was 300) |
| Replicas | admin-service must run as one replica: PMS's scheduled jobs have no cluster lock. The chart refuses more than one replica, and autoscaling |
| Helm chart `pms-partner` (`0.0.2-develop`) | Deploys no pod. It holds two Services of type `ExternalName`, `pms-partner` and `pms-policy`, that point at admin-service, and the same gateway routes as before. `policyAlias.enabled=false` leaves out `pms-policy` |
| Metrics | Scraped once, through admin-service |

If your own values files set the resources or `javaOpts` of admin-service, raise them.

## Before you start

- Note the current chart versions, image tags and `mosip-config` label of admin-service and `pms-partner`. You need
  them to roll back.
- Check for a `pms-policy` release (from before the partner/policy merge): `helm -n pms status pms-policy`. The
  `pms-partner` chart now creates a Service named `pms-policy`, so that release is removed in step 2. Do not change
  `mosip.pms.policymanager.url`: `http://pms-policy.pms` resolves to admin-service after step 2.

## Step 1: move the settings

Work on a new `mosip-config` label. Keep `partner-management-default.properties` until step 3.

1. Copy the settings of `partner-management-default.properties` into `admin-default.properties`. The block
   "partner management" at the end of
   [`admin-default.properties` of the local setup](../../admin/local-dev-setup/deps/mosip-config/admin-default.properties)
   shows the result for the MOSIP defaults. Each setting is one of three kinds:
   - **prefixed**: add it as `pms.<key>` (list below);
   - **shared**: admin-service already has it with the same value; do not add it (list below);
   - **plain**: everything else; copy it with its name unchanged.
2. Compare the shared settings with your own values. If the PMS value of one differs in your environment, add it as
   `pms.<key>`.
3. Look for `hikari.*`, `hibernate.*`, `auth.*` and `mosip.iam.*` settings in your admin, kernel and application files
   that PMS's configuration did not have. PMS did not see them before; now it does. Where PMS needs another value, add
   `pms.<key>` with it.
4. If you changed `mosip.kernel.xsdstorage-uri` in `application-default.properties`, set
   `pms.mosip.kernel.xsdstorage-uri` to the same value. Do this also when you change it later.
5. Keep the secret names. Check that the config server also gives admin-service the secrets that only PMS used:
   `mosip.pms.client.secret` and `keycloak.admin.password`.

Never add a prefixed setting under its plain name instead. A plain `javax.persistence.jdbc.schema`, for example, would
move admin's connections to the PMS schema.

### The prefixed settings

PMS reads `pms.<key>` first, then `<key>`. This also holds for each `${...}` inside a value. Admin and masterdata read
only `<key>`.

**Required in `admin-default.properties` (25).** admin-service stops at startup and names the missing ones:

- `pms.javax.persistence.jdbc.url`
- `pms.javax.persistence.jdbc.user`
- `pms.javax.persistence.jdbc.password`
- `pms.hibernate.show_sql`
- `pms.hibernate.format_sql`
- `pms.auth.allowed.urls`
- `pms.auth.server.admin.allowed.audience`
- `pms.auth.server.admin.audience.claim.validate` (new for admin-service: standalone PMS used the default `true`).
  Admin's own `auth.server.admin.audience.claim.validate` still decides whether the auth adapter checks the
  audience at all; the PMS value applies on top of it on the PMS paths. With admin's `true` and PMS's `false`, a
  PMS token must still carry an audience from admin's or PMS's list.
- `pms.mosip.security.csrf-enable`
- `pms.mosip.iam.adapter.clientid`
- `pms.mosip.iam.adapter.clientsecret`
- `pms.mosip.iam.adapter.appid`
- `pms.mosip.iam.adapter.validate-expiry-check-rate`
- `pms.mosip.iam.adapter.renewal-before-expiry-interval`
- `pms.mosip.iam.module.clientID`
- `pms.mosip.iam.module.clientsecret`
- `pms.mosip.iam.module.redirecturi`
- `pms.mosip.iam.authorization_endpoint`
- `pms.mosip.iam.token_endpoint`
- `pms.mosip.iam.admin-url`
- `pms.mosip.iam.open-id-url`
- `pms.mosip.iam.realm.operations.base-url`
- `pms.masterdata.registerdevice.timestamp.validate`
- `pms.mosip.kernel.sign-url`
- `pms.mosip.kernel.xsdstorage-uri` (new: a copy of the value in `application-default.properties`)

**Also in `admin-default.properties`, not checked at startup (6):**

- `pms.javax.persistence.jdbc.schema`
- `pms.javax.persistence.jdbc.driverClassName`
- `pms.javax.persistence.jdbc.username`
- `pms.javax.persistence.jdbc.uinHashTable`
- `pms.javax.persistence.jdbc.uinEncryptTable`
- `pms.spring.datasource.initialization-mode`

**Already in the jar, nothing to do (2):** `pms.spring.application.name`, `pms.auth.jwt.expiry`.

These six have names that start with `pms.` but are plain settings. Copy them unchanged:
`pms.cert.service.token.request.clientId`, `pms.cert.service.token.request.issuerUrl`, `pms.certs.datashare.policyId`,
`pms.certs.datashare.subscriberId`, `pms.notifications-schedule.init-delay`, `pms.notifications-schedule.fixed-rate`.

### The shared settings (35)

In the MOSIP defaults these have the same value for PMS and for admin-service (in the admin, kernel or application
file). Compare them with yours:

- `javax.persistence.jdbc.driver`
- `hibernate.`: `dialect`, `jdbc.lob.non_contextual_creation`, `hbm2ddl.auto`, `connection.charSet`,
  `cache.use_second_level_cache`, `cache.use_query_cache`, `cache.use_structured_entries`, `generate_statistics`
- `auth.`: `server.validate.url`, `server.admin.validate.url`, `jwt.secret`, `jwt.base`
- `mosip.iam.`: `admin-realm-id`, `roles-extn-url`, `users-extn-url`, `role-user-mapping-url`, `master.realm-id`,
  `default.realm-id`, `certs_endpoint`, `post-logout-uri-param-key`, `end-session-endpoint-path`,
  `adapter.issuerURL`, `adapter.self-token-renewal-enable`, `module.login_flow.name`, `module.login_flow.scope`,
  `module.login_flow.response_type`, `module.admin_realm_id`
- `mosip.keycloak.admin.`: `client.id`, `user.id`, `secret.key`
- `mosip.authmanager.client-token-endpoint`, `mosip.auth.filter_disable`, `mosip.security.secure-cookie`,
  `mosip.kernel.masterdata.audit-url`

## Step 2: deploy

1. Deploy admin-service with the new chart, image and `mosip-config` label. Wait until it is ready. If it stops with
   `Partner management settings are missing from admin-default.properties: ...`, add the named settings. An unreachable
   config server gives the same message.
2. Check PMS inside the cluster, before any traffic moves: `/v1/partnermanager/actuator/health` on admin-service
   answers 200.
3. If a `pms-policy` release exists, uninstall it: its Service has the name the new chart creates, and its
   VirtualService also claims `/v1/policymanager`. Callers of `http://pms-policy.pms` fail until the next two steps
   are done.
   ```console
   helm -n pms delete pms-policy
   ```
   Then delete the old Service. Kubernetes does not change it to the new type in place:
   ```console
   kubectl -n pms delete svc pms-partner
   ```
   Callers of `http://pms-partner.pms` fail from here until the next step is done, so do both together.
4. Upgrade the `pms-partner` chart, with your own values:
   ```console
   helm -n pms upgrade pms-partner mosip/pms-partner --version <version> \
     --set istio.corsPolicy.allowOrigins[0].prefix=https://<pmp-ui-host>
   ```
   `deploy/pms/install.sh` is for a new installation: it runs `helm install`, and stops if a `pms-policy` release
   exists.
5. Check that `kubectl -n pms get svc pms-partner pms-policy` shows two `ExternalName` Services, then a partner API,
   a policy API and the partner portal login through the gateway.

## Step 3: clean up

When you no longer need to return to the old release on this label, delete `partner-management-default.properties`
from it.

## Differences to expect

| What | Before | Now |
|---|---|---|
| A PMS setting also given as an environment variable or `-D` option | The config server's value won | The variable or option wins, as for admin. Check the environment variables of your admin-service deployment for names of PMS settings |
| A `-D` option for a prefixed setting | `-D<key>` | `-Dpms.<key>`; `-D<key>` changes only admin |
| `hikari.*` and similar settings in admin's own configuration | Not seen by PMS | Also used by PMS, unless `pms.<key>` exists (step 1.3) |
| A PMS setting with a `${...}` that cannot be resolved | Startup failed | Startup fails; admin's value is never used in its place |
| `/v1/partnermanager/actuator` (the index) | List of all actuator endpoints | 404. Only `health`, `info` and `prometheus` are served under this path. The others are on `/v1/admin/actuator` |
| `/v1/partnermanager/actuator/health` and `info` | PMS only | All of admin-service; health covers both databases, info names `admin-service` |
| `/v1/masterdata/actuator/health`, `info`, `prometheus` | 500 `KER-MSD-500` | Served |
| `/v1/partnermanager/swagger-ui.html` | PMS's own page | Redirects to `/v1/admin/swagger-ui/index.html` with the group `partner`. The page opens only where `/v1/admin` is reachable; the MOSIP charts route that to the internal gateway only |
| `XSRF-TOKEN` cookie on PMS's actuator, API-docs and Swagger URLs | Set | Not set. The PMS APIs still set it |
| API documentation of admin and masterdata | springdoc 3.0.1 | springdoc 3.1.1: some `deprecated` marks are gone, time fields have `format: time-local`, some required texts have `minLength: 1`. The APIs themselves are unchanged |
| `Cache-Control` of admin's Swagger page (`/v1/admin/swagger-ui/index.html`) | `no-cache, no-store, max-age=0, must-revalidate` | `no-store`. The API responses keep the old value |
| PMS-only CSRF exemptions (`mosip.kernel.csrf_ignore.url` in `partner-management-default.properties`) | Exempt from the CSRF check | Not supported: `pms.mosip.kernel.csrf_ignore.url` is not read. The CSRF check uses admin's `mosip.kernel.csrf_ignore.url`, so add the PMS paths to it in `admin-default.properties` (not in `application-default.properties` or `kernel-default.properties`, which other services read too). The MOSIP defaults set no exemptions for PMS |
| `mosip.admin.module.pms.enabled=false` | - | admin-service runs without PMS: the PMS paths are not served and the startup check is off |

## Rollback

No database change has to be undone.

1. Set the `mosip-config` label back to the previous one. `partner-management-default.properties` must still be there.
2. Deploy the previous chart version and image of admin-service.
3. Delete the alias Services (`kubectl -n pms delete svc pms-partner pms-policy`), then reinstall the previous
   `pms-partner` chart version with the previous `partner-management-service` image, and wait until its pod is ready.
   It brings back the normal Service and the pod, and no `pms-policy` Service.
4. Callers of `http://pms-policy.pms` then need `mosip.pms.policymanager.url=http://pms-partner.pms`, as the previous
   chart required, or the old `pms-policy` release reinstalled, if you removed one in step 2.
5. Check `/v1/partnermanager/actuator/health` through `pms-partner`.

`mosip.admin.module.pms.enabled=false` is not a rollback: it only switches PMS off in admin-service.
