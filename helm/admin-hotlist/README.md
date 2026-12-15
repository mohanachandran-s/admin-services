# admin-hotlist (alias chart)

The hotlist APIs (`/v1/hotlist`) run inside `admin-service` in namespace `admin`. This chart deploys no pod. It keeps
the old in-cluster name and gateway route working by installing, in its release namespace (`admin`):

| Object | Name | What it does |
|---|---|---|
| `Service`, type `ExternalName` | `admin-hotlist` (the release name) | `http://admin-hotlist.admin` (the value of `mosip.admin.hotlist.url`) resolves to `alias.externalName` (default `admin-service.admin.svc.cluster.local`), port 80 |
| `VirtualService` | `admin-hotlist` | Unchanged route for `istio.prefix` (`/v1/hotlist`) on the internal gateway |

There is no Deployment, ServiceMonitor, ServiceAccount, image, probe or resource setting here. Sizing (`resources`, `javaOpts`) and
metrics are in the `admin-service` chart, which must run one replica. Operator steps for the whole change:
[`docs/hotlist/upgrade-hotlist-into-admin-service.md`](../../docs/hotlist/upgrade-hotlist-into-admin-service.md).

## Install

Install `admin-service` first and wait until it is ready. Then:

```console
helm repo add mosip https://mosip.github.io
helm -n admin install admin-hotlist mosip/admin-hotlist --version <version> \
  --set alias.externalName=admin-service.admin.svc.cluster.local
```

[`deploy/admin/install.sh`](../../deploy/admin/install.sh) does this for a new installation, after `admin-service`.

## Values

| Value | Default | Meaning |
|---|---|---|
| `alias.externalName` | `admin-service.admin.svc.cluster.local` | Host the Service resolves to. Rendering fails when it is empty |
| `service.port` | `80` | Port of the Service; must match the `admin-service` Service port |
| `istio.prefix` | `/v1/hotlist` | Routed prefix |
| `istio.gateways` | `istio-system/internal` | As before: hotlist has internal access only |

## Upgrade from the chart with the hotlist Deployment

The API server does not change an existing `ClusterIP` Service into an `ExternalName` one in place. So:

1. Deploy the new `admin-service` (with the hotlist settings in `admin-default.properties`) and wait until in-cluster
   `/v1/hotlist/actuator/health` on it returns 200.
2. Delete the old Service, then at once upgrade the chart. Callers of `http://admin-hotlist.admin` fail between the two
   commands:
   ```console
   kubectl -n admin delete svc admin-hotlist
   helm -n admin upgrade admin-hotlist mosip/admin-hotlist --version <version>
   ```
   The upgrade removes the old Deployment, ServiceMonitor and ServiceAccount (`admin-hotlist-foo`, used only by the
   old pod), and creates the alias Service.
3. Check: `kubectl -n admin get svc admin-hotlist` shows an `ExternalName` Service pointing at admin-service; a hotlist
   API answers through the gateway.

## Rollback

No database change is involved.

1. Fastest: set `mosip.admin.module.hotlist.enabled=false` and restart admin-service (this only switches hotlist off).
2. Delete the alias Service, then go back to the previous chart revision with the previous `hotlist-service` image,
   and wait for its pod (the rollback also recreates its ServiceAccount):
   ```console
   kubectl -n admin delete svc admin-hotlist
   helm -n admin rollback admin-hotlist <revision>
   kubectl -n admin rollout status deploy/admin-hotlist
   ```
   `hotlist-default.properties` must still be on the `mosip-config` label the old pod reads.
3. Check that `kubectl -n admin get svc admin-hotlist -o yaml` shows `type: ClusterIP` and no `externalName`, and that
   `/v1/hotlist/actuator/health` answers 200 through it. If Kubernetes refuses the type change or leaves a stale
   `externalName` field, delete the Service and roll back again, or use `helm rollback --force`.
