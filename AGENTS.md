# AGENTS.md

This file provides guidance to AI agents when working with code in this repository.

## What This Repo Is

MOSIP Admin Services is the backend for the MOSIP identity platform's administrative layer. It manages the operational data (zones, registration centers, devices, machines, documents) that registration clients sync to operate offline, and controls hotlisted IDs. The front-end counterpart lives in the [admin-ui](https://github.com/mosip/admin-ui/) repo.

The Maven reactor `admin/pom.xml` builds two services:
- **admin-service** (`admin/admin-service`; port 8098 in the container and the Helm chart, 8086 for a local run) — one Spring Boot application with four modules, each with its own package and URL prefix:
  - admin (`/v1/admin`, `io.mosip.admin`) — bulk upload, packet status tracking, RID recovery, resume paused registrations;
  - masterdata (`/v1/masterdata`, `io.mosip.masterdata`) — CRUD for all reference/master data (formerly `kernel-masterdata-service`);
  - partner management, PMS (`/v1/partnermanager`, `/v1/policymanager`, `io.mosip.pms`) — partners, devices, OAuth/OIDC clients, policies; own database `mosip_pms` (formerly `partner-management-service`). `mosip.admin.module.pms.enabled=false` leaves it out;
  - hotlist (`/v1/hotlist`, `io.mosip.hotlist`) — block/unblock IDs (documents, VIDs, etc.) in real time; own database `mosip_hotlist` (formerly `hotlist-service`). `mosip.admin.module.hotlist.enabled=false` leaves it out.

  Module guide: [`admin/admin-service/AGENTS.md`](admin/admin-service/AGENTS.md).
- **kernel-syncdata-service** (port 8089) — Serves delta-sync payloads to registration clients. Reads from masterdata DB.

## Prerequisites

- JDK 21.0.3
- Maven 3.9.6
- PostgreSQL 10.2
- Keycloak (for IAM/token validation)
- `kernel-auth-adapter`: packaged in the admin-service jar; kernel-syncdata-service loads it at runtime (see README)
- A running Spring Cloud Config Server pointing to [mosip-config](https://github.com/mosip/mosip-config)

## Build & Run

```bash
# Build all modules (from repo root or admin/ directory)
cd admin
mvn clean install -Dmaven.javadoc.skip=true -Dgpg.skip=true

# Build a single module
cd admin/admin-service
mvn clean install -Dmaven.javadoc.skip=true -Dgpg.skip=true

# Run admin-service (after build; needs the config server)
java -jar admin/admin-service/target/admin-service-*.jar

# Swagger UI (one UI, one group per module)
http://localhost:8086/v1/admin/swagger-ui.html
```

Local stack for admin-service (Docker dependencies, WireMock for IAM and the other MOSIP services, `smoke`, both API
test rigs): [`admin/local-dev-setup`](admin/local-dev-setup/README.md) (`run-local-stack.sh` / `.bat`).

## Tests

```bash
# Run unit tests for all modules
cd admin
mvn test

# Run unit tests for a single module (admin, masterdata, PMS and hotlist tests run together here)
cd admin/admin-service
mvn test

# Run a single test class
mvn test -Dtest=ApplicantTypeControllerTest

# Run a single test method
mvn test -Dtest=ApplicantTypeControllerTest#getApplicantTypeTest

# Build the API integration test suites (separate Maven projects, TestNG + REST Assured)
cd api-test && mvn clean package -DskipTests        # masterdata / admin / hotlist (hotlistSuite)
cd api-test-pms && mvn clean package -DskipTests    # partner management
```

Unit tests use an H2 in-memory DB; no external services are needed. admin-service has one test configuration,
`src/test/resources/application.properties`.

API integration tests (`api-test/`, `api-test-pms/`) need a running environment: a MOSIP cluster (test-rig
containers in CI) or the local stack in `admin/local-dev-setup`.

## Architecture

### Request/Response Contract

All APIs wrap inputs and outputs in standard envelopes:
```java
RequestWrapper<T>   // inbound: { id, version, requesttime, request: T }
ResponseWrapper<T>  // outbound: { id, version, responsetime, response: T, errors: [...] }
```
Every controller method takes `@RequestBody RequestWrapper<SomeDto>` and returns `ResponseWrapper<SomeResponseDto>`. Never bypass these wrappers.

### Layering

```
Controller → Service (interface) → ServiceImpl → Repository (extends BaseRepository<E, ID>)
```

- `BaseRepository` is a MOSIP custom interface extending Spring Data JPA. Use it — don't extend `JpaRepository` directly.
- Service interfaces live in `service/`, implementations in `service/impl/`.
- DTOs are in `dto/`, entities in `entity/`, custom exceptions in `exception/`.

### Authentication

All services are stateless and validate tokens via `kernel-auth-adapter` (OpenID/OAuth2 against Keycloak). admin-service packages the adapter in its jar (kept the last dependency in `admin/admin-service/pom.xml`); kernel-syncdata-service downloads it at container start into `${loader_path_env}`. Role-based access is enforced at the controller level. In admin-service, the PMS and hotlist paths accept only their own module's token audiences (`io.mosip.mergedadmin.security`; see the module guide).

### Configuration

All properties are externalized to a Spring Cloud Config Server. Local development also reads from the config server (admin-service: `application.properties` imports it via `spring.config.import=optional:configserver:` and sets the config server URI, label and `spring.profiles.active`). Secrets (DB passwords, Keycloak client secrets) must come via environment variables, never in property files:

| Property | Purpose |
|---|---|
| `mosip.kernel.database.hostname` | PostgreSQL host |
| `db.dbuser.password` | DB password (env var) |
| `keycloak.internal.url` / `keycloak.external.url` | IAM endpoints |
| `mosip.admin.client.secret` | Keycloak client secret (env var) |
| `mosip.pms.client.secret`, `keycloak.admin.password` | PMS Keycloak client secret and Keycloak admin password (env var) |

admin-service has one configuration for all its modules: the config server's `application`, `kernel` and `admin`
files. `partner-management-default.properties` is not read. A setting whose PMS value must differ from admin's is
named `pms.<key>` in `admin-default.properties`; PMS reads `pms.<key>` first, then `<key>`, while admin and
masterdata read only `<key>`. admin-service does not start when one of the required `pms.` settings is missing.
Never add a PMS-only value under its plain name. Details: [`admin/admin-service/AGENTS.md`](admin/admin-service/AGENTS.md);
operator steps: [`docs/pms/upgrade-pms-into-admin-service.md`](docs/pms/upgrade-pms-into-admin-service.md).

The hotlist settings are in `admin-default.properties` too, under their own names (`mosip.hotlist.*`,
`mosip.role.admin.hotlist.*`); `hotlist-default.properties` is not read. admin-service does not start when one of the
23 required hotlist settings is missing and the hotlist module is on. Operator steps:
[`docs/hotlist/upgrade-hotlist-into-admin-service.md`](docs/hotlist/upgrade-hotlist-into-admin-service.md).

### Database

- Production: PostgreSQL. Schema/data scripts are in `db_scripts/mosip_master/`, `db_scripts/mosip_hotlist/` and `db_scripts/mosip_pms/`.
- Tests: H2 in-memory, bootstrapped from `schema.sql` in test resources (admin-service also `pmpTestschema.sql` for PMS, and `hotlist-schema.sql` for the hotlist context tests).
- ORM: Hibernate via `kernel-dataaccess-hibernate`. Entities use `@Table`, `@Entity`, composite PKs with `@IdClass`.
- Upgrade scripts between versions: `db_upgrade_scripts/`.

### Sync Data Flow

`kernel-syncdata-service` does NOT have its own write APIs — it reads from the same `mosip_master` PostgreSQL database that masterdata writes to. Registration clients call syncdata to pull down changes since their last sync timestamp. Any schema change to masterdata entities can affect the sync payload structure.

### Hotlist Integration

The hotlist module of admin-service (formerly `hotlist-service`) stores hotlisted IDs in the `mosip_hotlist` DB and publishes events via WebSub so other services (registration processor, auth) can subscribe and react in real time. Callers in the cluster keep using `http://admin-hotlist.admin`: the `admin-hotlist` chart is now an alias to admin-service.

## Key Dependencies

| Library | admin-service | kernel-syncdata-service | Why |
|---|---|---|---|
| Spring Boot | 4.1.2 (`spring-boot-starter-parent`) | 3.2.3 (via `kernel-bom`) | Core framework |
| Spring Cloud | 2025.1.3 | 2023.0.x (via `kernel-bom`) | Config client |
| springdoc-openapi | 3.1.1 | 2.5.0 | OpenAPI 3 / Swagger UI |
| PostgreSQL driver | 42.7.2 | 42.6.1 | Production DB |
| H2 | managed by Spring Boot | — | Test DB only |
| Mockito | managed by Spring Boot (no PowerMock) | 3.11.2 | Unit test mocking |

## CI/CD

Workflow: `.github/workflows/push-trigger.yml` (uses reusable workflows from `mosip/kattu`).

Triggers on push to: `release-1*`, `master`, `1.*`, `develop*`, `MOSIP*`, `issue*` branches, and on PRs.

Jobs: build `admin` → publish to Nexus (non-master) → Docker builds of `admin-service` and
`kernel-syncdata-service` → Sonar analysis; `api-test` (image `apitest-masterdata`) and `api-test-pms` (image
`apitest-pms`) are built and published the same way. PMS and hotlist have no image of their own: they ship in
`admin-service`.

Deployment: Helm charts in `helm/` (`admin-service`, `masterdata`, `syncdata`; `admin-hotlist`, which holds only the
`admin-hotlist` ExternalName Service pointing at admin-service plus the `/v1/hotlist` gateway route; and `pms-partner`,
which holds only the `pms-partner` and `pms-policy` ExternalName Services pointing at admin-service plus the PMS
gateway routes; see [`helm/pms-partner/README.md`](helm/pms-partner/README.md)). Installers: `deploy/`.

## Sonar Coverage

Files excluded from coverage (do not add tests for these): repositories, constants, config classes, DTOs, entities, exceptions, `*Util.java`, boot application entry points, enums. Coverage-required files are service implementations and controllers.
