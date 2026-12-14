# AGENTS.md

This file provides guidance to AI agents when working with code in `admin/admin-service`.

## What This Module Is

`admin-service` is one Spring Boot application made of several service modules. Each module has its own
package, URL prefix, error format and Swagger group, and they share one web layer and one configuration. admin
and masterdata use the `mosip_master` datasource; partner management (PMS) has its own, `mosip_pms`.

| Module | URL prefix | Package | Role |
|---|---|---|---|
| admin | `/v1/admin` | `io.mosip.admin` | Bulk upload, packet status tracking, RID recovery, applicant details, admin UI login |
| masterdata | `/v1/masterdata` (also served under `/v1/admin/masterdata`) | `io.mosip.masterdata` | CRUD for all reference/master data |
| partner management (PMS) | `/v1/partnermanager`, `/v1/policymanager` | `io.mosip.pms` (policy APIs: `io.mosip.pms.policy`) | Partners, devices, OAuth/OIDC clients, MISP licences, policies, notifications; own database and Keycloak client |

## Build & Run

```bash
cd admin/admin-service
mvn clean install -Dmaven.javadoc.skip=true -Dgpg.skip=true
java -jar target/admin-service-*.jar
```

- Main class: `io.mosip.mergedadmin.AdminBootApplication`.
- Configuration comes from the config server (`application.properties`:
  `spring.config.import=optional:configserver:...`, `spring.cloud.config.name=application,kernel,admin`), for all
  modules: see "Configuration". There is no
  Spring Cloud bootstrap context; keep `spring-cloud-starter-bootstrap` off the classpath (a dependency that
  brings it, like `kernel-keymanager-service`, must exclude it).
- Swagger UI: `/v1/admin/swagger-ui.html` (one UI, one group per module); masterdata's group directly:
  `/v1/masterdata/swagger-ui.html`; PMS's `partner` group: `/v1/partnermanager/swagger-ui.html`.
- Actuator: `/v1/admin/actuator`. `health`, `info` and `prometheus` also answer under `/v1/masterdata/actuator` and
  `/v1/partnermanager/actuator`; nothing else does, the index included (`ModuleActuatorAliasFilter`).
- Local run: `../local-dev-setup` (its `README.md` and `AGENTS.md`).

## Configuration

One configuration for all modules: the config server's `application`, `kernel` and `admin` files, then
`src/main/resources/application.properties` in the jar (`application-local.properties` is for developer machines
only, profile `local`). `partner-management-default.properties` is not read.

- **The `pms.` prefix**: a setting whose PMS value must differ from admin's, or that admin must not see, is named
  `pms.<key>`. PMS code reads `pms.<key>` first, then `<key>`, also for every placeholder inside a value. Admin,
  masterdata, Spring Boot and the libraries read only `<key>`. There are 33 such keys: 31 in
  `admin-default.properties`, 2 in `application.properties`.
- Six PMS keys have names that start with `pms.` anyway (`pms.cert.service.token.request.*`,
  `pms.certs.datashare.*`, `pms.notifications-schedule.*`); they are not prefixed keys.
- **Startup check**: `PmsConfigEnvironmentPostProcessor` stops the start and names the missing keys when one of 25
  prefixed keys is absent (`REQUIRED_KEYS`). Without it PMS could connect to admin's database. It prints no values.
- A PMS setting that only PMS has keeps its plain name. Keys that Spring itself resolves (`@Scheduled`,
  `@ConditionalOnProperty`, `@ComponentScan`) must be plain.
- Never add a PMS-only value under a plain name that admin reads: a plain `javax.persistence.jdbc.schema` would
  move admin's connection pool to PMS's schema.
- A new prefixed key goes into `admin-default.properties` in the `mosip-config` repo. Operator notes:
  `../../docs/pms/upgrade-pms-into-admin-service.md`.

## Tests

```bash
mvn test                                        # all unit tests (H2, no external services)
mvn test -Dtest=FullApplicationContextTest      # the whole application assembled
mvn test -Dtest=FullApplicationContextWithPmsTest   # the same with PMS
mvn test -Dtest=ApplicantTypeControllerTest     # a single test class
```

- All tests (admin, masterdata, PMS) run in one surefire execution and one JVM, with one
  `src/test/resources/application.properties`. `-Dtest=` works for any class.
- Tests mirror the main packages; each test sits in the package of the class it tests.
- Each module has its own test application: `io.mosip.admin.TestBootApplication`,
  `io.mosip.masterdata.TestBootApplication`, and for PMS `io.mosip.pms.test.PartnerManagementServiceTest` and
  `io.mosip.pms.policy.test.PolicyServiceTest`.
- `io.mosip.mergedadmin.FullApplicationContextTest` starts admin and masterdata together and checks how they fit
  (URL prefixes, error shapes, Swagger groups, shared beans). The tests in `io.mosip.mergedtest.pms`, such as
  `FullApplicationContextWithPmsTest`, do the same with PMS.
- PMS is off in the test configuration (`mosip.admin.module.pms.enabled=false`); a test of the whole application
  with PMS sets it to `true`.
- A context that runs PMS without admin is marked `@PmsTestEnvironment`
  (`io.mosip.pms.test.support`): it gives Spring Boot the values of a PMS-only application.
- The test `application.properties` hides the main one, so it repeats PMS's jar defaults. Change both;
  `PmsConfigKeyDiffGateTest` compares them.
- `kernel-auth-adapter` is on the test classpath, last, as in production, but its beans are not in the test
  contexts: they would clash with the test `restTemplate` beans and security. A test application that scans
  `io.mosip.commons` excludes `PacketManagerConfig` (it scans `io.mosip.kernel.auth`) and imports
  `io.mosip.mergedtest.support.PacketManagerTestConfig` instead.

## Packages — what goes where

| Package | Holds |
|---|---|
| `io.mosip.admin` | admin module code: controllers, services, entities, DTOs, error codes, exception handler, response advice, filters and audit specific to admin. Its module declarations: `config.AdminServiceModuleConfig`, `config.AdminSwaggerConfig` |
| `io.mosip.masterdata` | masterdata module code, same split. Its module declarations: `config.MasterdataServiceModuleConfig`, `config.MasterDataSwaggerConfig`. Also `config.MasterDataSourceConfig`: the `mosip_master` datasource, entity manager and transaction manager used by admin and masterdata |
| `io.mosip.pms` | PMS module code, same split (`policy`, `partner`, `device`, `oauth`, `user`, `common`, ...). Its wiring is in `config`: `PmsModuleImportConfig` (entry point), `PmsModuleConfiguration` (the PMS component scan), `PmsServiceModuleConfig` (URL prefixes), `PartnerManagerDataSourceConfig` (the `mosip_pms` datasource) |
| `io.mosip.mergedadmin` | Module-neutral code shared by two or more modules, with no module-specific values (URL, package name, error code, table name): |
| `  (root)` | `AdminBootApplication` (component scan of admin and masterdata; `@Import` of PMS) |
| `  .module` | `ServiceModule` — how a module declares its URL prefix, controller packages and unmapped-request handling |
| `  .web` | `ApiPathPrefixConfig` (URL prefix per controller package), `UnmappedPathExceptionHandler` (unmapped request → owning module's error handler), `ModuleActuatorAliasFilter` (a module's actuator and API-docs URLs), `AntPathMatcherConfig` |
| `  .openapi` | `SwaggerConfig` (the application's OpenAPI description and Swagger UI), `OpenApiProperties` |
| `  .httpfilter` | `HttpFilterConfig`, `ReqResFilter` (request filters), `HttpFilterExclusions` (a module's prefixes that they skip) |
| `  .config` | `LocalDateLocalTimeConfig` (the `@Primary ObjectMapper`), `LoggerConfiguration` |
| `  .common` | Classes identical in every module that uses them, with no module behaviour and no FQCN that can reach a client (e.g. in an error message): `.search` (`FilterColumn`, `FilterColumnEnum`, `FilterTypeEnum`, `OrderEnum`, `ColumnCodeValue`), `.audit` (`AuditRequestDto`, `AuditResponseDto`), `.role` (`RoleExtnDto`) |

Within a module, the layering of the repository-level `AGENTS.md` applies (controller → service →
repository, `dto/`, `entity/`, `exception/`, `RequestWrapper`/`ResponseWrapper`).

## How the application is wired

- **PMS**: `AdminBootApplication` imports `PmsModuleImportConfig`; `io.mosip.pms` is never in its component scan.
  `mosip.admin.module.pms.enabled` (default `true`) switches the whole module. `PmsModuleConfiguration` scans
  `io.mosip.pms.*`; `PmsModuleScanFilter` keeps out the classes that are loaded by `@Import` or `spring.factories`
  (`MERGED_WIRING`) and the ones admin-service replaces (`EMBEDDED_EXCLUDES`). PMS's own beans have `pms*` names.
- **URL prefixes**: there is no `server.servlet.context-path`. `ApiPathPrefixConfig` adds each module's prefix to
  the controllers in its packages, as declared by the module's `ServiceModule` bean. Controller
  `@RequestMapping`s are relative (e.g. `/machines`, not `/v1/masterdata/machines`).
- **Unmapped requests**: `UnmappedPathExceptionHandler` sends a request that no controller maps to the error
  handler of the module owning its URL prefix (longest prefix wins), e.g. `KER-MSD-500` under
  `/v1/masterdata` and `/v1/admin/masterdata`. Under the PMS prefixes the answer is a 404 problem detail. Anything
  else gets Spring's 404.
- **Error handler order**: the auth library's `AuthAdapterExceptionHandler` and `AuthCodeProxyExceptionHandler` are
  unscoped and have the same `@Order` as PMS's policy `ApiExceptionHandler`, so registration order decides which
  answers. `PmsPolicyAdviceOrderPostProcessor` registers every other advice after the policy one, keeping their
  order, so the policy APIs answer with their own errors as in standalone PMS (`PmsPolicyAdviceOrderTest`,
  `FullApplicationContextWithPmsTest`). An advice made by a `@Bean` method or a scoped proxy is not moved.
- **Swagger**: `SwaggerConfig` provides the one OpenAPI description and UI; each module adds its own
  `GroupedOpenApi` bean in its own package (springdoc collects them); PMS has two, `partner` and `policy`. The
  ungrouped `/v1/admin/v3/api-docs` leaves out the PMS paths.
- **Security**: the auth adapter has one configuration per application. `PmsSecurityEnvironmentPostProcessor` gives
  it admin's and PMS's audiences and no-auth paths (admin's `auth.allowed.urls` and audience check switch stay
  admin's), and limits PMS's CSRF handling to the PMS paths, following PMS's own switch;
  `PmsAudienceGuardFilter` lets each path accept only its own module's audiences. The PMS login has its own child
  context (`PmsLoginContextConfig`), its outgoing calls their own token (`PmsSelfTokenConfig`).
- **Request filters** (`HttpFilterConfig`): `logFilter` and `ReqResFilter` run for every request except under the PMS
  prefixes, where PMS has its own `ReqResFilter` (`PmsReqResFilterConfig`). The response advices of admin and
  masterdata read the request body that `ReqResFilter` caches.
- **JSON**: one `@Primary ObjectMapper` (`LocalDateLocalTimeConfig`) for admin and masterdata — `LocalDate`
  `yyyy-MM-dd`, `LocalTime` `HH:mm:ss`, `LocalDateTime` `yyyy-MM-dd'T'HH:mm:ss.SSS'Z'`, unknown JSON fields
  ignored. PMS uses its own `pmsObjectMapper` (`PmsJacksonConfig`).
- **URL matching**: `spring.mvc.pathmatch.matching-strategy=ANT_PATH_MATCHER` (config server,
  `application-default`). The `AntPathMatcher` bean in `AntPathMatcherConfig` is used only by
  `kernel-authcodeflowproxy-api`'s `LoginController` to check login redirect URLs.
- **Databases**: two, each with its own datasource, entity manager and transaction manager.
  - `MasterDataSourceConfig` (`mosip_master`): lists the repository and entity packages of the modules that use this
    database, and the paths that use open-session-in-view (`/v1/admin/**`, `/v1/masterdata/**`).
  - `PartnerManagerDataSourceConfig` (`mosip_pms`, persistence unit `pms`): everything under `io.mosip.pms`. Its
    settings are the `pms.javax.persistence.jdbc.*` and `pms.hibernate.*` keys.

  Kernel's `HibernateDaoConfig` and Spring Boot's datasource auto-configuration are deliberately not used.
- **Scheduled jobs**: run without a cluster lock, so admin-service runs as one replica (the Helm chart refuses more).

## Do's and Don'ts

**Do**
- Keep module code in its module's package; put something in `io.mosip.mergedadmin` only if it is module-neutral,
  shared by two or more modules unchanged, and holds no module-specific value (URL, package name, error code,
  table name). A class whose fully qualified name can appear in a client-visible message stays in its module.
- Keep a module's error handling, response advices and filters scoped to that module: advices with
  `basePackages`, filters with `FilterRegistrationBean.addUrlPatterns("/v1/<module>/*")`, interceptors with
  `addPathPatterns("/v1/<module>/**")`.
- Keep database configuration with the module that owns the database.
- When renaming or moving a package, update the package names that are written as strings (the compiler does
  not check them), then `grep` for the old name:
  - `@ComponentScan` lists: `AdminBootApplication`, both `TestBootApplication`s, `FullApplicationContextTest`
  - `ServiceModule` controller packages
  - `MasterDataSourceConfig` repository and entity packages
  - advice `basePackages`
  - AOP pointcuts: `DefaultSort`
  - JPQL `SELECT new <class>`: `DynamicFieldRepository`, `RegWorkingNonWorkingRepo`
  - PMS: `PmsModuleConfiguration` (scan), `PmsModuleScanFilter`, `PartnerManagerDataSourceConfig`, `PmsApiPathConfig`,
    `PmsServiceModuleConfig`, `META-INF/spring.factories`
  - test scan filters in `FullApplicationContextTest`
  - configuration values naming a class: `hibernate.empty.interceptor`
- Move files with `git mv` so their history follows them.
- Keep the line endings of the file you edit: some files use CRLF (e.g. `src/main/resources/application.properties`).
  Check `git diff --numstat` for unexpected whole-file changes before committing.
- Add tests for module wiring to `FullApplicationContextTest`, for PMS to `FullApplicationContextWithPmsTest`.
- Give a PMS bean that has a counterpart in admin or masterdata an explicit `pms*` name, and name it where it is
  injected.
- Keep `kernel-auth-adapter` the last dependency in `pom.xml`: it bundles older Spring classes. The build checks the
  order in the packaged jar.

**Don't**
- Don't name a package so that it starts with a module's package name (e.g. `io.mosip.admin.commons`): URL
  prefixes and advices are matched by plain string prefix, so it would get that module's prefix and error
  handling. Don't put application code under `io.mosip.commons` or `io.mosip.kernel` (MOSIP libraries).
- Don't hard-code module prefixes or packages in `ApiPathPrefixConfig`, `UnmappedPathExceptionHandler` or
  `SwaggerConfig`; a module declares them in its own `ServiceModule` and Swagger group beans.
- Don't register a filter as a plain `@Component`/`@Bean` `Filter` (it runs for every URL) or an interceptor
  for `/**` unless it really applies to every module.
- Don't change the shared `ObjectMapper` for one module's needs; give that module its own mapper for its own
  code, as PMS has.
- Don't add `io.mosip.pms` to `AdminBootApplication`'s component scan.
- Don't add another `AntPathMatcher` bean, another `@Primary ObjectMapper`, or another datasource for
  `mosip_master`.
- Don't set `server.servlet.context-path`; prefixes come from `ApiPathPrefixConfig`.
- Don't add `kernel-openid-bridge-api` as a dependency; it is retired and `kernel-auth-adapter` carries its
  classes. Don't let a test context scan `io.mosip.kernel.auth`: the adapter's `BeanConfig` clashes with the test
  `restTemplate` beans.

## Adding a service module

*Applies while further services are being brought into this application (syncdata, hotlist,
registration-processor status and sync services). Partner management is done and is the example of a service with
its own database. Remove this section when all are in.*

1. Keep the service's own package root (`io.mosip.syncdata`, `io.mosip.hotlist`,
   `io.mosip.registration.processor.*`). For syncdata, rename `io.mosip.kernel.syncdata` to
   `io.mosip.syncdata` with `git mv`, updating every string-written package name listed above.
2. In the service's own package, add:
   - a `ServiceModule` bean: URL prefix, controller packages, the URL prefixes whose unmapped requests it
     answers, and its handler for them (syncdata `KER-SNC-500`; hotlist `ADM-HTL-015` with HTTP 200). Model
     it on `MasterdataServiceModuleConfig`.
   - a Swagger `GroupedOpenApi` bean, plus a `/v1/<service>/swagger-ui.html` redirect so the old URL keeps
     working. Model it on `MasterDataSwaggerConfig`.
3. In `io.mosip.mergedadmin`: add the service's packages to `AdminBootApplication`'s `@ComponentScan`, and its
   checks to `FullApplicationContextTest`.
4. Database:
   - a service on `mosip_master` (syncdata) adds only its repository package to `MasterDataSourceConfig`;
   - a service with its own database (hotlist, regproc) brings its own datasource, entity manager and
     transaction manager in its own package, as `PartnerManagerDataSourceConfig` does, and narrows any broad
     `io.mosip.*` scan to its own packages.
5. Decide whether `HttpFilterConfig`'s filters should run for the new service; if not, declare its prefixes in an
   `HttpFilterExclusions` bean, as `PmsServiceModuleConfig` does. Compare its JSON date formats and unknown-field handling with the
   shared `ObjectMapper`.
6. Scope its own filters, interceptors and advices as described under Do's and Don'ts; check its configuration
   values that hold class or package names.
7. Unit tests, then the API test rig. Update this file.
