# Upgrade guide: hotlist runs in admin-service

Hotlist (block, unblock and status of hotlisted IDs) is now a module of `admin-service`. There is one jar, one image
and one configuration. The `hotlist-service` image is no longer built, and `hotlist-default.properties` is no longer
read.

## What stays the same

- The API paths under `/v1/hotlist` (`POST /block`, `POST /unblock`, `GET /status/{idType}/{id}`), their requests,
  responses, error codes, HTTP statuses and roles. A caller without the role still gets `KER-ATH-403` with HTTP 403;
  an `idType` that is not allowed still gets `ADM-HTL-003` with HTTP 200.
- The database. No script has to be run for this change; hotlist keeps `mosip_hotlist` and its user.
- The WebSub topic (`mosip.hotlist.topic-to-publish`) and the events published on it.
- `http://admin-hotlist.admin` for callers in the cluster, and the gateway route `/v1/hotlist`.

## What changes

| Area | Change |
|---|---|
| Configuration | The hotlist settings move to `admin-default.properties` in `mosip-config`, under their own names. admin-service does not start when one of 23 required settings is missing and the hotlist module is on; a blank `mosip.hotlist.auth.allowed-audiences` (empty, spaces or commas only) also stops the start |
| Audiences | `/v1/hotlist` accepts only the audiences in the new setting `mosip.hotlist.auth.allowed-audiences`. The other admin-service paths keep admin's list |
| Helm chart `admin-hotlist` | Deploys no pod. It holds a Service of type `ExternalName`, `admin-hotlist`, that points at admin-service, and the same `/v1/hotlist` gateway route as before. The deployment, the ServiceMonitor and the image are gone |
| Replicas | admin-service runs as one replica, as before: the hotlist cleanup job, like the PMS jobs, has no cluster lock |
| Database connections | admin-service opens a third connection pool, to `mosip_hotlist`. Admin's `hikari.*` settings size it |
| Metrics | Scraped once, through admin-service |
| Switch | `mosip.admin.module.hotlist.enabled` (default `true`). `false` runs admin-service without hotlist: the hotlist paths are not served, there is no connection to `mosip_hotlist`, and the startup check is off |

## Before you start

- Note the current chart versions and image tags of admin-service and `admin-hotlist`, and the `mosip-config` label.
  You need them to roll back.
- Read the dialect of your environment: the value behind `mosip.hotlist.datasource.dialect` (in the MOSIP defaults,
  `mosip.hotlist.db.dialect`). See "The dialect" below.

## Step 1: move the settings

Work on a new `mosip-config` label. Keep `hotlist-default.properties` until step 3: the previous release still reads
it.

1. Copy the hotlist settings of `hotlist-default.properties` into `admin-default.properties`, with their names
   unchanged. No setting gets a prefix. The block "Hotlist" at the end of
   [`admin-default.properties` of the local setup](../../admin/local-dev-setup/deps/mosip-config/admin-default.properties)
   shows the required ones with local values.
   - Copy: every `mosip.hotlist.*` setting (also `mosip.hotlist.db.*`, which the datasource URL refers to, and the
     `*.rest.timeout` settings), `mosip.role.admin.hotlist.*`, and `kernel.retry.*`. Only hotlist uses the kernel
     retry in admin-service; without these the library defaults apply.
   - Keep the secret references as they are (the datasource password comes from an environment variable through the
     config server). Never write a password into the file.
2. Add `mosip.hotlist.auth.allowed-audiences`: the value of `auth.server.admin.allowed.audience` in your
   `hotlist-default.properties` (MOSIP default: `mosip-hotlist-client,mosip-regproc-client,mosip-ida-client,mosip-idrepo-client`).
   See "Audiences" below. A blank value (empty, spaces or commas only) stops admin-service at start while the hotlist
   module is on.
3. Do not copy these settings of `hotlist-default.properties`. admin-service has its own value, and a copy would
   change admin, masterdata and PMS too:
   - `auth.server.admin.allowed.audience` (admin's own list; its hotlist value goes into step 2);
   - `spring.application.name`;
   - `mosip.iam.adapter.*`, `mosip.admin.hotlist.auth.*`, `mosip.authmanager.client-token-endpoint`,
     `mosip.auth.filter_disable`. Hotlist's outgoing calls (keymanager, audit) now use admin-service's own token.
4. Optional:
   - `mosip.hotlist.auth.audience-claim-validate` (default `true`): `false` turns the audience check off on
     `/v1/hotlist` only.
   - `mosip.hotlist.application-name` (default `hotlist`): the application name hotlist writes into its audit
     records and events. Standalone hotlist took it from `spring.application.name` (`hotlist` in its jar, `HOTLIST` in
     the MOSIP `hotlist-default.properties`). Set it to the value your consumers expect.
   - `mosip.hotlist.datasource.dialect`: see "The dialect".

### The required settings (23)

admin-service stops at startup and names the missing ones
(`Hotlist settings are missing from admin-default.properties: ...`). It prints no values.

- `mosip.hotlist.datasource.url`
- `mosip.hotlist.datasource.username`
- `mosip.hotlist.datasource.password`
- `mosip.hotlist.datasource.driverClassName`
- `mosip.hotlist.topic-to-publish`
- `mosip.hotlist.crypto.app-id`
- `mosip.hotlist.crypto.ref-id`
- `mosip.hotlist.allowedIdTypes`
- `mosip.hotlist.cleanup-schedule.init-delay`
- `mosip.hotlist.cleanup-schedule.fixed-rate`
- `mosip.hotlist.audit.rest.uri`
- `mosip.hotlist.audit.rest.httpMethod`
- `mosip.hotlist.audit.rest.headers.mediaType`
- `mosip.hotlist.encryptor.rest.uri`
- `mosip.hotlist.encryptor.rest.httpMethod`
- `mosip.hotlist.encryptor.rest.headers.mediaType`
- `mosip.hotlist.decryptor.rest.uri`
- `mosip.hotlist.decryptor.rest.httpMethod`
- `mosip.hotlist.decryptor.rest.headers.mediaType`
- `mosip.role.admin.hotlist.postHotlistBlock`
- `mosip.role.admin.hotlist.getHotlistStatus`
- `mosip.role.admin.hotlist.postHotlistUnblock`
- `mosip.hotlist.auth.allowed-audiences` (new; step 2)

The list is `HotlistConfigEnvironmentPostProcessor.REQUIRED_KEYS` in admin-service.

### The dialect

admin-service uses Hibernate 7. Hibernate 7 has no `PostgreSQL92Dialect` or `PostgreSQL95Dialect`: a value naming one
of them stops the start. Either leave `mosip.hotlist.datasource.dialect` empty or absent (Hibernate then detects the
dialect from the connection), or set `org.hibernate.dialect.PostgreSQLDialect`, the MOSIP default.

### Audiences

The auth adapter of admin-service has one list of allowed audiences. admin-service adds
`mosip.hotlist.auth.allowed-audiences` to it at startup, and an audience guard then lets each path accept only its own
module's audiences:

| Path | Accepted audiences | Otherwise |
|---|---|---|
| `/v1/hotlist/**` | `mosip.hotlist.auth.allowed-audiences` | `KER-ATH-401`, HTTP 401 |
| `/v1/partnermanager/**`, `/v1/policymanager/**` (PMS on) | PMS's list, as before | `KER-ATH-401`, HTTP 401 |
| every other path | admin's own `auth.server.admin.allowed.audience`, as before | `KER-ATH-401`, HTTP 401 |

- A token whose audience is only in admin's list (for example the admin client's) gets 401 on `/v1/hotlist`, as it
  did on standalone hotlist when its audience was not in hotlist's list.
- The MOSIP default `auth.server.admin.allowed.audience` of admin already contains `mosip-hotlist-client` and the
  regproc, IDA and idrepo clients, so these callers keep reaching admin and masterdata as before. Taking
  `mosip-hotlist-client` out of admin's list is a separate decision.
- `/v1/hotlist/actuator/**`, `/v1/hotlist/v3/api-docs[/**]` and `/v1/hotlist/swagger-ui.html` need no token, as
  before.

## Step 2: deploy

Order: settings first, then admin-service, then the alias.

1. Deploy admin-service with the new chart, image and `mosip-config` label. Wait until it is ready. If it stops with
   `Hotlist settings are missing from admin-default.properties: ...`, add the named settings. An unreachable config
   server gives the same message.
2. Check hotlist inside the cluster, before any traffic moves: `/v1/hotlist/actuator/health` on admin-service answers
   200. The old hotlist pod is still serving `admin-hotlist` at this point; both pods run the cleanup job until the
   next step (Inferred: the job deletes expired rows and is safe to run twice).
3. Delete the old Service. Kubernetes does not change a `ClusterIP` Service to an `ExternalName` one in place:
   ```console
   kubectl -n admin delete svc admin-hotlist
   ```
   Callers of `http://admin-hotlist.admin` fail from here until the next step is done, so do both together.
4. Upgrade the `admin-hotlist` chart to the alias version, with your own values:
   ```console
   helm -n admin upgrade admin-hotlist mosip/admin-hotlist --version <version>
   ```
   This removes the hotlist deployment and its ServiceMonitor.
5. Check that `kubectl -n admin get svc admin-hotlist` shows an `ExternalName` Service pointing at admin-service, then
   call `/v1/hotlist/status/...` through the gateway with a hotlist token.

## Step 3: clean up

When you no longer need to return to the old release on this label, delete `hotlist-default.properties` from it.

## Differences to expect

| What | Before | Now |
|---|---|---|
| A hotlist setting given as an environment variable or `-D` option | On the hotlist pod | On the admin-service pod |
| `/v1/hotlist/actuator` (the index) | List of the hotlist actuator endpoints | 404. Only `health`, `info` and `prometheus` are served under this path; the others are on `/v1/admin/actuator` |
| `/v1/hotlist/actuator/health` and `info` | Hotlist only | All of admin-service; info names `admin-service` |
| `/v1/hotlist/swagger-ui.html` | Hotlist's own page | Redirects to `/v1/admin/swagger-ui/index.html` with the group `hotlist`. The page opens only where `/v1/admin` is reachable |
| Application name in audit records and events | `spring.application.name` of the hotlist pod | `mosip.hotlist.application-name`, default `hotlist` (step 1.4) |
| `hikari.*` connection pool settings | Hotlist's own | admin-service's, also for the `mosip_hotlist` pool |
| Hibernate interceptor `HotlistEntityInterceptor` | Not active (its key was not read by Hibernate 6) | Still not active; a follow-up decides whether to activate it |
| Logging | Hotlist's `logback.xml` | admin-service's logging configuration |
| `mosip.admin.module.hotlist.enabled=false` | - | admin-service runs without hotlist: the hotlist paths are not served and the startup check is off |

## Rollback

No database change has to be undone.

1. Fastest: set `mosip.admin.module.hotlist.enabled=false` and restart admin-service. No hotlist code runs, there is
   no connection to `mosip_hotlist`, and no hotlist audience is added. This only switches hotlist off in
   admin-service; continue with step 2 to serve hotlist again.
2. Delete the alias Service (`kubectl -n admin delete svc admin-hotlist`), then roll the `admin-hotlist` release back
   to its previous revision, which brings back the hotlist pod and its `ClusterIP` Service:
   ```console
   helm -n admin rollback admin-hotlist <previous revision>
   ```
   or `helm upgrade` to the previous chart version with the previous `hotlist-service` image. Wait until the pod is
   ready. `hotlist-default.properties` must still be on the label it reads (step 3 not done yet).
3. Check that `kubectl -n admin get svc admin-hotlist -o yaml` shows `type: ClusterIP` and no `externalName`, that
   its endpoints are the hotlist pod, and that `/v1/hotlist/actuator/health` answers 200 through it.
4. To go back to the previous admin-service as well, deploy its previous chart version, image and `mosip-config`
   label.

If Kubernetes refuses the type change, or leaves a stale `externalName` field, delete the Service and roll back
again, or use `helm rollback --force`.

### Rollback dry run (N4)

Before the release, the rollback is rehearsed once on a dev cluster:

1. Install the previous `admin-hotlist` chart.
2. Upgrade to the alias chart (step 2 above).
3. `helm -n admin rollback admin-hotlist <rev> --dry-run`, then a real rollback.
4. Check the Service as in rollback step 3, and the same forward (ClusterIP to ExternalName).
5. With the alias chart in place, note the mTLS mode that applies to the `admin` namespace (Istio): the
   `PeerAuthentication` in `admin` (`kubectl -n admin get peerauthentication -o yaml`) or, when there is none, the
   mesh-wide one (`kubectl -n istio-system get peerauthentication -o yaml`): `STRICT`, `PERMISSIVE` or none.
6. Call hotlist through the internal gateway with a hotlist token (client `mosip-hotlist-client`):
   ```console
   curl -s -w '\n%{http_code}\n' -H "Cookie: Authorization=<hotlist token>" \
     https://<internal API host>/v1/hotlist/status/PARTNER_ID/<id>
   ```
   Expected: HTTP 200 with the response envelope (`response.status`), not a 503 or a connection reset.
7. Call the alias from inside the mesh, from a pod with an Istio sidecar in another namespace:
   ```console
   kubectl -n <namespace> exec <pod> -c <application container> -- \
     curl -s -o /dev/null -w '%{http_code}\n' http://admin-hotlist.admin/v1/hotlist/actuator/health
   ```
   Expected: `200`.

Steps 6 and 7 matter most under `STRICT`. The gateway route and in-mesh callers now reach an `ExternalName` Service.
Istio treats it as a DNS host, and it may not start mTLS to `admin-service.admin.svc` (Inferred; `helm lint` and
`helm template` cannot show this). When step 6 or 7 gives a 503 or a reset, record it and stop the release. A likely
remedy, still to be confirmed on the cluster, is a `DestinationRule` for the alias host
(`admin-hotlist.admin.svc.cluster.local`) with `trafficPolicy.tls.mode: ISTIO_MUTUAL`. The `pms-partner` and
`pms-policy` aliases have the same shape, so the same two calls apply to them.

Result: pending (to be recorded by operations before the release: steps 1 to 7, with the mTLS mode of step 5).
