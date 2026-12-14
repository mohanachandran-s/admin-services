# Partner Management Configuration Guide

## Property files
Partner management runs in `admin-service` and uses its configuration. There is no
`partner-management-default.properties` any more. The settings are in these files:
* `admin-default.properties`
* `kernel-default.properties`
* `application-default.properties`
* `admin/admin-service/src/main/resources/application.properties` in this repository: defaults in the jar, such as roles and API ids

A setting whose partner management value differs from admin's has the prefix `pms.`. Partner management reads `pms.<key>` first, then `<key>`; admin and masterdata read only `<key>`. admin-service does not start when a required prefixed setting is missing.

To move an environment from the separate service, follow the [upgrade guide](upgrade-pms-into-admin-service.md). It lists all prefixed settings.

See [Module Configuration](https://docs.mosip.io/1.2.0/modules/module-configuration) for location of these files.

## Important configurations
|Property|Description|
|---|---|
|`mosip.kernel.idgenerator.misp.license-key-length`|misp license key length|
|`pmp.partner.partnerId.max.length`|partnerId max length|

## Spring Boot 4 changes (MOSIP-45835)
* `spring.http.converters.preferred-json-mapper=jackson2` ships in admin-service's `application.properties`; PMS keeps Jackson 2 for server and outbound JSON.
* In mosip-config: inline `server.max-http-request-header-size=10000000` and remove `server.max-http-header-size`; use `management.endpoint.{metrics,prometheus}.access=unrestricted` instead of `.enabled`; remove `management.metrics.export.prometheus.enabled`. Keep `spring.mvc.pathmatch.matching-strategy=ANT_PATH_MATCHER`.
