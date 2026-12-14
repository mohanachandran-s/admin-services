# pms-partner (alias chart)

Partner management (the partner APIs `/v1/partnermanager` and the policy APIs `/v1/policymanager`) runs inside
`admin-service` in namespace `admin`. This chart deploys no pod. It keeps the old in-cluster names and gateway routes
working by installing, in its release namespace (`pms`):

| Object | Name | What it does |
|---|---|---|
| `Service`, type `ExternalName` | `pms-partner` (the release name) | `http://pms-partner.pms` resolves to `alias.externalName` (default `admin-service.admin.svc.cluster.local`), port 80 |
| `Service`, type `ExternalName` | `pms-policy` (`policyAlias.name`) | `http://pms-policy.pms` resolves to the same host and port. `application-default.properties` in `mosip-config` still sets `mosip.pms.policymanager.url=http://pms-policy.pms`; this Service keeps that URL working with no configuration change. Off with `policyAlias.enabled=false` |
| `VirtualService` | `pms-partner` | Unchanged routes for every prefix in `istio.prefixes` (`/v1/partnermanager`, `/v1/policymanager`) on the public and internal gateways, with the PMP UI CORS policy |
| `ServiceAccount` | `pms-partner` | Kept for release compatibility; no pod uses it |

There is no Deployment, ServiceMonitor, probe or resource setting here. Sizing (`resources`, `javaOpts`) and metrics
are in the `admin-service` chart, which must run one replica. Operator steps for the whole change:
[`docs/pms/upgrade-pms-into-admin-service.md`](../../docs/pms/upgrade-pms-into-admin-service.md).

## Install

Install `admin-service` first and wait until it is ready. Then:

```console
helm repo add mosip https://mosip.github.io
helm -n pms install pms-partner mosip/pms-partner --version <version> \
  --set istio.corsPolicy.allowOrigins[0].prefix=https://<pmp-ui-host>
```

[`deploy/pms/install.sh`](../../deploy/pms/install.sh) does this for a new installation: it waits for
`deploy/admin-service` in namespace `admin`, stops if a `pms-policy` release exists, and runs `helm install`.

## Values

| Value | Default | Meaning |
|---|---|---|
| `alias.externalName` | `admin-service.admin.svc.cluster.local` | Host both Services resolve to. Rendering fails when it is empty |
| `service.port` | `80` | Port of both Services; must match the `admin-service` Service port |
| `policyAlias.enabled` | `true` | Create the `pms-policy` Service |
| `policyAlias.name` | `pms-policy` | Its name |
| `istio.prefixes` | `/v1/partnermanager`, `/v1/policymanager` | Routed prefixes. An old single `istio.prefix` value is still routed too, without duplicates |
| `istio.gateways`, `istio.corsPolicy` | public and internal gateway, PMP UI origin | As before |

Set `policyAlias.enabled=false` only where another release still owns a Service named `pms-policy` in `pms` (Helm
refuses to install over it), or where no caller uses `http://pms-policy.pms`.

## Upgrade from the chart with the pms-partner Deployment

The API server does not change an existing `ClusterIP` Service into an `ExternalName` one in place, and Helm does not
take over a Service that another release owns. So:

1. Deploy the new `admin-service` and wait until in-cluster `/v1/partnermanager/actuator/health` on it returns 200.
2. If a `pms-policy` release (from before the partner/policy merge) is still installed, uninstall it. Its Service has
   the name this chart now creates, and its VirtualService also claims `/v1/policymanager`:
   ```console
   helm -n pms delete pms-policy
   ```
3. Delete the old Service, then at once upgrade the chart. Callers of `http://pms-partner.pms` fail between the two
   commands:
   ```console
   kubectl -n pms delete svc pms-partner
   helm -n pms upgrade pms-partner mosip/pms-partner --version <version> \
     --set istio.corsPolicy.allowOrigins[0].prefix=https://<pmp-ui-host>
   ```
   The upgrade removes the old Deployment and ServiceMonitor, and creates both alias Services.
4. Check: `kubectl -n pms get svc pms-partner pms-policy` shows two `ExternalName` Services; a partner API, a policy
   API and the partner portal login answer through the gateway.

## Rollback

No database change is involved.

1. Roll admin-service and its `mosip-config` label back first (see the upgrade guide).
2. Delete the alias Services, then go back to the previous chart revision with the previous
   `partner-management-service` image, and wait for its pod:
   ```console
   kubectl -n pms delete svc pms-partner pms-policy
   helm -n pms rollback pms-partner <revision>
   kubectl -n pms rollout status deploy/pms-partner
   ```
3. The previous chart has no `pms-policy` Service. Callers of `http://pms-policy.pms` then need
   `mosip.pms.policymanager.url=http://pms-partner.pms`, as that chart's release note required, or a reinstalled
   `pms-policy` release.
4. Check `/v1/partnermanager/actuator/health` through `pms-partner`.
