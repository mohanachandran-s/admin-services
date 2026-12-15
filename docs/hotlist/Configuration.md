# Hotlist service Configuration Guide
## Overview
The guide here lists down some of the important properties that may be customized for a given installation. Note that the listing here is not exhaustive, but a checklist to review properties that are likely to be different from default.  If you would like to see all the properties, then refer to the files listed below.

## Configuration files
Hotlist is a module of admin-service (URL prefix `/v1/hotlist`). It reads admin-service's configuration:
```
application-default.properties
kernel-default.properties
admin-default.properties
```
The above files are located in [mosip-config](https://github.com/mosip/mosip-config/blob/develop2-v2/) repo. The hotlist settings are in `admin-default.properties`, under the names below; `hotlist-default.properties` is no longer read. admin-service does not start when one of the 23 required hotlist settings is missing, unless `mosip.admin.module.hotlist.enabled=false`. Moving the settings: [upgrade-hotlist-into-admin-service.md](upgrade-hotlist-into-admin-service.md).

## DB
* `mosip.hotlist.datasource.url`
* `mosip.hotlist.datasource.username`
* `mosip.hotlist.datasource.password`
* `mosip.hotlist.datasource.driverClassName`
* `mosip.hotlist.datasource.dialect` (optional; empty: Hibernate detects the dialect. `PostgreSQL92Dialect` and `PostgreSQL95Dialect` do not exist in Hibernate 7)

Point the above to your DB .  Default is set to point to in-cluster Postgres installed with sandbox.

## Audiences
* `mosip.hotlist.auth.allowed-audiences`: the token audiences `/v1/hotlist` accepts (standalone hotlist's `auth.server.admin.allowed.audience`)
* `mosip.hotlist.auth.audience-claim-validate`: `false` turns the audience check off on `/v1/hotlist` (default `true`)

## Data Validation
* `mosip.hotlist.allowedIdTypes`
Above property is used to specify ID type.Example:

* `mosip.hotlist.allowedIdTypes= UIN,VID,MACHINE_ID,PARTNER_ID,OPERATOR_ID,CENTER_ID,DEVICE,DEVICE_MODEL,FTM_PUBLIC_KEY`
## Websub topic configuration
* `mosip.hotlist.topic-to-publish: specify websub topic name`

## Encryption/decyrption configuration
* `mosip.hotlist.crypto.app-id:specify application id`
* `mosip.hotlist.crypto.ref-id:specify reference id` 

## Cleanup schedule
* `mosip.hotlist.cleanup-schedule.init-delay:specify initial delay in Hours`
* `mosip.hotlist.cleanup-schedule.fixed-rat:specify fixed delay in which cleanup will be done in Hours` 

Above properties are used to specify initial and fixed delay for a clean up job

## REST services
* `mosip.hotlist.encryptor.rest.uri: specify keymanager encrypt url`
* `mosip.hotlist.encryptor.rest.httpMethod: specify method type`
* `mosip.hotlist.encryptor.rest.headers.mediaType: specify media type`
* `mosip.hotlist.encryptor.rest.timeout: specify time out for encrypt response`

* `mosip.hotlist.decryptor.rest.uri=specify keymanager decrypt url`
* `mosip.hotlist.decryptor.rest.httpMethod: specify method type`
* `mosip.hotlist.decryptor.rest.headers.mediaType: specify media type`
* `mosip.hotlist.decryptor.rest.timeout: specify time out for decrypt response`

* `mosip.hotlist.audit.rest.uri=specify audit url`
* `mosip.hotlist.audit.rest.httpMethod: specify method type`
* `mosip.hotlist.audit.rest.headers.mediaType: specify media type`

## Roles for the API
All the API's of hotlist service is associated with roles , only authorized person can access concerned API.
Example:
*`mosip.role.admin.hotlist.postHotlistUnblock=HOTLIST_ADMIN`
In the above example only zonal admin can access postHotlistUnblock API, similarly authorization is given for all the API's


