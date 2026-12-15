# MOSIP Admin Services

[![Maven Package upon a push](https://github.com/mosip/admin-services/actions/workflows/push-trigger.yml/badge.svg?branch=release-1.3.x)](https://github.com/mosip/admin-services/actions/workflows/push-trigger.yml)
[![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=mosip_admin-services&id=mosip_admin-services&metric=alert_status)](https://sonarcloud.io/dashboard?id=mosip_admin-services)

## Overview

The **Admin module** provides a secure and configurable system for:

- Managing master data including zones, registration centers, devices, and machines.
- Resource creation.
- Bulk upload of packets.
- Packet status tracking.
- RID recovery.
- Resuming paused registrations.
- Partner management (PMS): partners, devices, OAuth/OIDC clients, MISP licences and policies.
- Hotlisting IDs (documents, VIDs, machines, partners and others): block, unblock and status.

It exposes a set of APIs that enable administrators to manage operational data efficiently. A reference front-end implementation is available in the **[Admin UI repository](https://github.com/mosip/admin-ui/)**.

For a complete functional overview and capabilities, refer to the **[official documentation](https://docs.mosip.io/1.2.0/modules/administration)**.
## Services

The Admin module contains the following services:

1. **[Admin Service](admin/admin-service)** - One application with four modules:
   - admin: core administrative functionality, under `/v1/admin`;
   - masterdata: master data management, under `/v1/masterdata` (see [README-masterdata.md](admin/admin-service/README-masterdata.md));
   - partner management (PMS, formerly `partner-management-service`): under `/v1/partnermanager` and `/v1/policymanager`, with its own database `mosip_pms`;
   - hotlist (formerly `hotlist-service`): under `/v1/hotlist`, with its own database `mosip_hotlist`.
2. **[Sync Data Service](https://github.com/mosip/admin-services/tree/release-1.3.x/admin/kernel-syncdata-service)** - Data synchronization

## Database

Before starting the local setup, execute the required SQL scripts to initialize the database.

All database SQL scripts are available in the [db_scripts](db_scripts) directory (`mosip_master`, `mosip_hotlist`, `mosip_pms`).

## Local Setup

The project can be set up in two ways:

1. [Local Setup (for Development or Contribution)](#local-setup-for-development-or-contribution)
2. [Local Setup with Docker (Easy Setup for Demos)](#local-setup-with-docker-easy-setup-for-demos)

### Prerequisites

Before you begin, ensure you have the following installed:

- **JDK**: 21.0.3
- **Maven**: 3.9.6
- **Docker**: Latest stable version
- **PostgreSQL**: 10.2
- **Keycloak**: [Check here](https://github.com/mosip/keycloak)

### Runtime Dependencies

- `kernel-auth-adapter` is packaged in the admin-service jar. Sync Data Service loads `kernel-auth-adapter.jar` at runtime (its Dockerfile downloads it) — [Download](https://oss.sonatype.org/#nexus-search;gav~~kernel-auth-adapter~1.3.0-SNAPSHOT~~)

### Configuration

- Admin module uses the following configuration files that are accessible in this [repository](https://github.com/mosip/mosip-config/tree/master).
Please refer to the required released tagged version for configuration.
[Configuration-Admin](https://github.com/mosip/mosip-config/blob/master/admin-default.properties) and
[Configuration-Application](https://github.com/mosip/mosip-config/blob/master/application-default.properties) are defined here. You need to run the config-server along with the files mentioned above.
- Admin Service has one configuration for all its modules (the config server's `application`, `kernel` and `admin` files). The partner management settings are in `admin-default.properties`; `partner-management-default.properties` is not read. A setting whose partner management value must differ from admin's is named `pms.<key>`: partner management reads `pms.<key>` first, then `<key>`; admin and masterdata read only `<key>`. Admin Service does not start when a required `pms.` setting is missing. See the [upgrade guide](docs/pms/upgrade-pms-into-admin-service.md) and [docs/pms/configuration.md](docs/pms/configuration.md).
- The hotlist settings are in `admin-default.properties` too, under their own names (`mosip.hotlist.*`, `mosip.role.admin.hotlist.*`); `hotlist-default.properties` is not read. Admin Service does not start when a required hotlist setting is missing and the hotlist module is on (`mosip.admin.module.hotlist.enabled`, default `true`). See the [hotlist upgrade guide](docs/hotlist/upgrade-hotlist-into-admin-service.md).
- For generating clients, refer to MOSIP’s documentation here: [Client Generation Guide](https://docs.mosip.io/1.2.0/interoperability/integrations/mosip-crvs/approach/technical-details#id-1.-create-client-id-role-for-the-crvs)
- To authenticate a client, use the Auth Manager API as described here: [Auth API Documentation](https://docs.mosip.io/1.2.0/interoperability/integrations/mosip-crvs/approach/technical-details#id-2.-fetch-access-token-to-call-the-apis)

#### Required Configuration Properties

The following properties must be configured with your environment-specific values before deployment:

**Database Configuration:**
- `mosip.kernel.database.hostname` - Database hostname (default: postgres-postgresql.postgres)
- `mosip.kernel.database.port` - Database port (default: 5432)
- `db.dbuser.password` - Database user password (passed as environment variable)

**IAM/Keycloak Configuration:**
- `keycloak.internal.url` - Internal Keycloak URL (passed as environment variable)
- `keycloak.external.url` - External Keycloak URL (passed as environment variable)
- `mosip.admin.client.secret` - Admin client secret for Keycloak (passed as environment variable)
- `mosip.regproc.client.secret` - Registration processor client secret (passed as environment variable)
- `mosip.pms.client.secret` - Partner management client secret for Keycloak (passed as environment variable)
- `keycloak.admin.password` - Keycloak admin password, used by partner management (passed as environment variable)

**Service URLs:**
- `mosip.kernel.authmanager.url` - Auth manager service URL
- `mosip.kernel.keymanager.url` - Key manager service URL
- `mosip.kernel.masterdata.url` - Masterdata service URL
- `mosip.kernel.notification.url` - Notification service URL
- `mosip.regproc.status.service.url` - Registration processor status service URL
- `mosip.idrepo.identity.url` - ID repository identity service URL
- `mosip.api.internal.url` - Internal API base URL

**Security Configuration:**
- `mosip.security.origins` - Allowed CORS origins (default: localhost:8080)
- `mosip.security.secure-cookie` - Enable secure cookies (default: false)
- `mosip.admin-services.cookie.security` - Cookie security flag (default: true)

**Note**:
- **If using config-server**: Properties marked as environment variables (e.g., `db.dbuser.password`, `keycloak.internal.url`, `keycloak.external.url`, `mosip.admin.client.secret`, `mosip.regproc.client.secret`, `mosip.pms.client.secret`, `keycloak.admin.password`) must be passed through the config-server's 'overrides' environment variables and should NOT be defined in property files. Refer to the config-server helm chart for more details.
- **If using application properties directly**: Update these properties directly in your `application.properties` or `admin-default.properties` file with your environment-specific values.

## Installation

### Local Setup (for Development or Contribution)

For Admin Service, [`admin/local-dev-setup`](admin/local-dev-setup/README.md) starts everything it needs in Docker (PostgreSQL, a config server, keymanager, WireMock in place of Keycloak and the other MOSIP services) with `run-local-stack.sh` or `run-local-stack.bat`, checks it with `smoke`, and runs both API test rigs against it. The steps below are the manual alternative.

1. Make sure the config server is running. For detailed instructions on setting up and running the config server, refer to the [MOSIP Config Server Setup Guide](https://docs.mosip.io/1.2.0/modules/registration-processor/registration-processor-developers-guide#environment-setup).

**Note**: Refer to the MOSIP Config Server Setup Guide for setup, and ensure the properties mentioned above in the configuration section are taken care of. Replace the properties with your own configurations (e.g., DB credentials, IAM credentials, URL).

2. Clone the repository:

```text
git clone <repo-url>
cd admin-services
```

3. Build the project:

```text
mvn clean install -Dmaven.javadoc.skip=true -Dgpg.skip=true
```

4. Start the application:
    - Click the Run button in your IDE, or
    - Run via command: `java -jar admin/admin-service/target/admin-service-<version>.jar`

5. Verify Swagger is accessible at: `http://localhost:8086/v1/admin/swagger-ui/index.html` (Admin Service's local port; one page with a group per module)

### Local Setup with Docker (Easy Setup for Demos)

#### Option 1: Pull from Docker Hub

Recommended for users who want a quick, ready-to-use setup — testers, students, and external users.

Pull the pre-built images of a release from Docker Hub:

```text
docker pull mosipid/admin-service:<version>
docker pull mosipid/kernel-syncdata-service:<version>
```

From this version on, `admin-service` contains masterdata, partner management and hotlist. The
`kernel-masterdata-service`, `partner-management-service` and `hotlist-service` images are no longer built; an older
tag of them belongs to an older release.

#### Option 2: Build Docker Images Locally

Recommended for contributors or developers who want to modify or build the services from source.

1. Clone and build the project:

```text
git clone <repo-url>
cd admin-services
mvn clean install -Dmaven.javadoc.skip=true -Dgpg.skip=true
```

2. Navigate to each service directory and build the Docker image:

```text
cd admin/<service-directory>
docker build -t <service-name> .
```

#### Running the Services

Start each service using Docker:

```text
docker run -d -p <port>:<port> --name <service-name> <service-name>
```

#### Verify Installation

Check that all containers are running:

```text
docker ps
```

Access the services at `http://localhost:<port>` using the port mappings listed above.

## Deployment

### Kubernetes

To deploy Admin services on a Kubernetes cluster, refer to the [Sandbox Deployment Guide](https://docs.mosip.io/1.2.0/deploymentnew/v3-installation).

Helm charts are in [`helm/`](helm), installers in [`deploy/`](deploy). Partner management is served by `admin-service`
(namespace `admin`), which must run one replica. The [`pms-partner`](helm/pms-partner/README.md) chart in namespace
`pms` deploys no pod: its ExternalName Services `pms-partner` and `pms-policy` keep `http://pms-partner.pms` and
`http://pms-policy.pms` working for callers in the cluster, and its VirtualService keeps the gateway routes. Upgrading an
existing installation: [`docs/pms/upgrade-pms-into-admin-service.md`](docs/pms/upgrade-pms-into-admin-service.md).

Hotlist is served by `admin-service` too. The `admin-hotlist` chart in namespace `admin` deploys no pod: its
ExternalName Service `admin-hotlist` keeps `http://admin-hotlist.admin` working for callers in the cluster, and its
VirtualService keeps the `/v1/hotlist` gateway route. Upgrading an existing installation:
[`docs/hotlist/upgrade-hotlist-into-admin-service.md`](docs/hotlist/upgrade-hotlist-into-admin-service.md).

## Usage

### Admin UI

For the complete Admin UI implementation and usage instructions, refer to the [Admin UI GitHub repository](https://github.com/mosip/admin-ui/).

## Documentation

For more detailed documents for repositories, you can [check here](https://github.com/mosip/documentation/tree/1.2.0/docs).

### API Documentation

API endpoints, base URL, and mock server details are available via Stoplight and Swagger documentation: [MOSIP Admin Service API Documentation](https://mosip.github.io/documentation/1.2.0/admin-service.html).

### Product Documentation

To learn more about admin services from a functional perspective and use case scenarios, refer to our main documentation: [Click here](https://docs.mosip.io/1.2.0/id-lifecycle-management/support-systems/administration).

## Testing

Automated functional tests (API test rigs): [api-test](api-test) for admin, masterdata and hotlist, [api-test-pms](api-test-pms)
for partner management. Both run against the local stack in [`admin/local-dev-setup`](admin/local-dev-setup/README.md)
or a MOSIP environment.

## Contribution & Community

• To learn how you can contribute code to this application, [click here](https://docs.mosip.io/1.2.0/community/code-contributions).

• If you have questions or encounter issues, visit the [MOSIP Community](https://community.mosip.io/) for support.

• For any GitHub issues: [Report here](https://github.com/mosip/admin-services/issues)

## License

This project is licensed under the [Mozilla Public License 2.0](LICENSE).