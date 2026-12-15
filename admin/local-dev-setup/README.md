# Local development setup for admin-service

Run, debug and test admin-service on your own machine, without a MOSIP cluster.

- **admin-service** runs on the host, from your IDE or as a jar: set breakpoints and restart it in seconds.
- **Its dependencies** run in Docker and start with one command.
- **Optionally, admin-service in a container** too (compose profile `app`, port 8098), built from the CI `Dockerfile`: see "Running admin-service in a container".
- **No Kubernetes or Keycloak** needed.

## What you get

| | Details |
|---|---|
| **Real services** | PostgreSQL (`mosip_master`, `mosip_keymgr`, `mosip_pms`, `mosip_hotlist`), config server, keymanager |
| **Mocked services** | WireMock stands in for the IAM (Keycloak / authmanager) and the other MOSIP services admin-service calls; three small Node stubs behind it (token-stub, audit-stub, websub-stub, ported from the former standalone PMS local stack) sign the API test rig logins and write audit and IDA rows |
| **Ready-to-use data** | A fresh database built from the repo's `db_scripts`, filled with sample test data; tokens for test users and clients already generated |
| **Built-in checks** | `smoke` checks the whole stack; the masterdata (`api-test`, with the hotlist cases) and partner-management (`api-test-pms`) API test rigs run against it through WireMock |

## Where to start

| Step | Where to look |
|---|---|
| 1. Install the tools | "Prerequisites" |
| 2. Start the dependencies | "Run", step 1 |
| 3. Start admin-service | "Run", step 2 (or in a container: "Running admin-service in a container") |
| 4. Check the stack | "Verify the stack" |
| 5. Call the APIs | "Authentication" |
| 6. Run the API test rig | "API test rig" |
| 7. Change config, data, stubs or tokens | `README.md` in that folder |
| 8. Stop | "Run", step 5 |

Something fails: "Troubleshooting".

## What runs where

admin-service runs on your machine. Everything it calls runs in Docker.

```text
  YOUR MACHINE                          DOCKER  (deps/docker-compose.yml)
 ┌───────────────────────┐             ┌──────────────────────────────────────┐
 │                       │── config ──►│  config-server   :51200              │
 │  admin-service :8086  │── data ────►│  postgres        :5456               │
 │  (IDE or jar)         │── login ───►│  wiremock        :8083  (mocks)      │
 │                       │  audit, hub │    ├─► token-stub   :8084  (rig logins)
 │                       │             │    ├─► audit-stub   :8085           │
 │                       │             │    └─► websub-stub  :9191           │
 │                       │── keys ────►│  keymanager      :8089               │
 └───────────────────────┘             │                                      │
                                       │  run once at start:                  │
                                       │    keymanager-keys-init              │
                                       │    masterdata-loader                 │
                                       └──────────────────────────────────────┘
```

| Component | Host port | Real / mock | Notes |
|---|---|---|---|
| admin-service | 8086 | real | runs on the host (IDE or jar) |
| admin-service (optional) | 8098 | real | container `admin_local_admin_service`, compose profile `app` only (`up --app`); see "Running admin-service in a container" |
| PostgreSQL | 5456 | real | `postgres` / `mosip123`; `masteruser`, `keymgruser`, `pmsuser`, `hotlistuser` / `mosip123`; also `mosip_ida`, `mosip_audit` for the stubs |
| Config server | 51200 | real | native mode over `deps/mosip-config` and `deps/keymanager/keymanager-local.properties` (port 51000 inside the container) |
| WireMock | 8083 | mock | IAM, authmanager userdetails, regproc, idrepo, digitalcard, PMS services; forwards rig logins to token-stub, `POST /v1/auditmanager/audits` to audit-stub, `/hub` to websub-stub |
| Keymanager | 8089 | real | no token check; keys created on first start |
| token-stub | 8084 | mock | Keycloak / authmanager stand-in for the API test rig users' logins forwarded by WireMock: signs a token per login, `preferred_username` = exact login name with the run prefix (`deps/token-stub/README.md`) |
| audit-stub | 8085 | mock | auditmanager stand-in: validates the audit request, inserts into `mosip_audit.audit.app_audit_log` (`deps/audit-stub/README.md`) |
| websub-stub | 9191 | mock | WebSub hub stand-in: 202 on register / subscribe / publish; a PMS publish is written into the `mosip_ida` tables, as IDA would (`deps/websub-stub/README.md`) |
| keymanager-keys-init | – | – | runs `chown` on the keystore volume before keymanager starts, then exits |
| masterdata-loader | – | real | `mosipid/masterdata-loader:1.3.1`, runs once and exits |

## Prerequisites

- Docker Desktop (Compose v2)
- JDK 21 and Maven 3.9 (for the IDE, `build`, `run`, `tokens`)
- curl

## Run

1. Start the dependencies:
   ```bash
   ./run-local-stack.sh up        # Windows: run-local-stack.bat up
   ```
   The first `up` creates `mosip_master` from `../../db_scripts`, loads the sample test data and creates the keymanager keys. Later runs reuse them.
2. Start admin-service, from the IDE or as a jar.

   **From the IDE.** Create a run configuration (IntelliJ: Run → Edit Configurations → Add → Application; other IDEs: a Java application run configuration):

   | Field | Value |
   |---|---|
   | JDK | 21 |
   | Module / classpath | `admin-service` |
   | Main class | `io.mosip.mergedadmin.AdminBootApplication` |
   | VM options | see below |
   | Program arguments, environment variables | none |

   ```text
   --add-modules=ALL-SYSTEM --add-opens=java.base/java.lang=ALL-UNNAMED
   -Dspring.profiles.active=default,local
   -Dspring.cloud.config.uri=http://localhost:51200/config
   ```
   Run or debug it. It is ready when the log shows `Started AdminBootApplication`, on port 8086.

   **As a jar.**
   1. Build the jar (from `admin/`, tests skipped):
      ```bash
      ./run-local-stack.sh build        # ends with BUILD SUCCESS
      ```
   2. Start it:
      ```bash
      ./run-local-stack.sh run          # port 8086; run 8096 for a second instance next to the IDE
      ```
      It uses the same VM options as the IDE. It is ready when the log shows `Started AdminBootApplication`.
   3. Leave the terminal open: the app runs in the foreground. Press Ctrl+C to stop it.
   4. After a code change: Ctrl+C, then `build` and `run` again. `run` starts the last built jar; it does not rebuild.
3. Check everything:
   ```bash
   ./run-local-stack.sh smoke
   ```
   Every line should be `[ OK ]`.
4. After a change, restart admin-service, then run `smoke` again. The containers keep running.
   - Local config edit (`admin-service/src/main/resources/application-local.properties`): IDE: stop and run again. Jar: Ctrl+C, `build`, then `run`.
   - Code change: IDE: stop and run again (the IDE recompiles). Jar: Ctrl+C, `build`, then `run`.
5. To stop, stop admin-service, then `./run-local-stack.sh down` (the database and keys are kept), or leave the containers running for next time.

### Running a second instance

You can run a second admin-service next to the one in the IDE, for example to test a built jar while you keep debugging in the IDE. Both use the same containers and the same database; only the port differs.

| Instance | Port | Start | Check |
|---|---|---|---|
| IDE | 8086 | IDE run configuration | `./run-local-stack.sh smoke` |
| Second (jar) | 8096 | `./run-local-stack.sh build`, then `./run-local-stack.sh run 8096` | `./run-local-stack.sh smoke 8096` |

The API test rig tests 8086. To test the second instance with the rig: `./run-local-stack.sh gateway 8096`, and `./run-local-stack.sh gateway 8086` afterwards (see "API test rig").

### Running admin-service in a container

Optional, instead of the host run: compose profile `app` runs admin-service in Docker, from the same `Dockerfile` CI uses (`../admin-service/Dockerfile`) and the jar of your last `build`.

| Step | Command |
|---|---|
| 1. Build the jar | `./run-local-stack.sh build` |
| 2. Build the image `admin-service:local` and start everything | `./run-local-stack.sh up --app` (or `app up`): waits until the app container is `healthy` too: 40 to 100 s after the container starts, depending on host load (measured: 39 s on a quiet host, 86 to 100 s on a busy one); it gives up after about 5 minutes |
| 3. Check it | `./run-local-stack.sh smoke 8098` |
| 4. API test rigs against it | `./run-local-stack.sh gateway app`, run the rig (see "API test rig"), then `./run-local-stack.sh gateway 8086` |
| 5. Stop only the app container | `./run-local-stack.sh app down` (the dependencies keep running) |

- Same local config as the host run: profiles `default,local` (so `application-local.properties` applies) and the config server, here at `http://config-server:51000/config`.
- `localhost:<host port>` means the container itself inside it, so `deps/docker-compose.yml` sets the dependency addresses as system properties (`JAVA_TOOL_OPTIONS`): `postgres:5432`, `wiremock:8080`, `keymanager:8088`, `config-server:51000`. They win over `application-local.properties` and the config server. A setting with a `pms.` entry needs its own option for PMS, as `-Dpms.mosip.websub.url` there. The JWT issuer stays `http://localhost:8083/auth/realms/mosip` (it is the tokens' `iss` value, not an address the app calls).
- After a code or `application-local.properties` change: `build`, then `up --app` again (it rebuilds the image and recreates the container).
- `app build` builds the image only. Its build context is only the `Dockerfile` and the jar: `target/` also holds the `-sources` and `-javadoc` jars, which the `Dockerfile`'s `COPY ./target/admin-service-*.jar` would also match.
- Port 8098 is the port the `Dockerfile` exposes; it does not clash with the host runs on 8086 and 8096.

## Where the local configuration lives

| What | Where | Notes |
|---|---|---|
| admin-service config | `../admin-service/src/main/resources/application-local.properties` | **All local changes go here**: localhost URLs and ports, DB, and the values a cluster injects from secrets. Active only with the `local` profile |
| Keymanager config | `deps/keymanager/keymanager-local.properties` | PKCS12 keystore, DB, placeholder salts, Spring Security off |
| Shared config | `deps/mosip-config/*-default.properties`, `identity-mapping.json`, `applicanttype.mvel`, PMS policy schemas | Copies from the `mosip-config` repo. Do not edit them. `admin-default.properties` is the upstream text plus a block with the partner-management (PMS) settings (see `deps/mosip-config/README.md`) |
| Containers, ports, images | `deps/docker-compose.yml` | |
| Database setup | `deps/init.sql`, `deps/keymanager/db_scripts/mosip_keymgr/` | Run once, on an empty volume. The keymanager scripts are a verbatim copy (see `deps/keymanager/README.md`) |
| Sample test data | `deps/mosip-data/xlsx/` | Verbatim copy from the `mosip-data` repo (see `deps/mosip-data/README.md`) |
| Mocked services | `deps/wiremock/mappings/admin-services.json` | Hand-written stubs (see `deps/wiremock/README.md`) |
| API test rig gateway | `deps/wiremock/mappings/api-test-rig.json` | Hand-written stubs (see `deps/wiremock/README.md`) |
| Users, clients, roles | `tools/jwt/tokens.properties` | Source for the generated `deps/wiremock/mappings/keycloak-authmanager.json` (see `tools/jwt/README.md`) |
| JWT signing key | `keys/jwt-signing-key.pem` | Created by the first `tokens` run, gitignored |
| Database and keystore | Docker volumes `admin-local_postgres-data` and `admin-local_keymanager-keys` | Not in the source tree. Kept by `up`, `down` and restarts; removed together only by `wipe` |

Each folder under `deps/` and `tools/jwt/` has a `README.md` with what it contains, its rules, and how to refresh it from its source: `deps/mosip-config`, `deps/mosip-data`, `deps/keymanager`, `deps/wiremock`, `tools/jwt`.

### How admin-service gets its configuration

admin-service gets the shared configuration from the config server, which serves the `*-default` files in `deps/mosip-config`. Its local values are in its own `admin-service/src/main/resources/application-local.properties`, loaded only with the `local` profile (`-Dspring.profiles.active=default,local`). When the same key is set more than once, the source higher in this list wins:

1. `-D` options and environment variables
2. `application-local.properties`: local values; **put your changes here**
3. `admin-default.properties`
4. `kernel-default.properties`
5. `application-default.properties`
6. `application.properties` in the app

**Partner management (PMS)** has no configuration of its own: it reads the same files. A setting whose PMS value differs from admin's is named `pms.<key>`; PMS reads `pms.<key>` first, then `<key>`. To change a PMS value locally, put it in `application-local.properties`:

| The setting in `admin-default.properties` | Name to use in `application-local.properties` | As an option |
|---|---|---|
| `<key>` only | `<key>` | `-D<key>=<value>` |
| also as `pms.<key>` | `pms.<key>` (a plain `<key>` changes only admin) | `-Dpms.<key>=<value>` |

**Hotlist** has no configuration of its own either: its settings are the hotlist block at the end of `deps/mosip-config/admin-default.properties`, under their own names (`mosip.hotlist.*`, `mosip.role.admin.hotlist.*`), with no prefix. Change one locally in `application-local.properties` under the same name. `-Dmosip.admin.module.hotlist.enabled=false` runs admin-service without hotlist.

`application-local.properties` beats the config server because it sets `spring.cloud.config.override-none=true`. Keep the `-D` options for what differs per run:

| `-D` option | Purpose |
|---|---|
| `-Dspring.profiles.active=default,local` | Turns on the `local` profile, so `application-local.properties` is loaded |
| `-Dspring.cloud.config.uri=http://localhost:51200/config` | Where the config server is |
| `-Dserver.port=8096` | A different port, for example for a second instance |

**After you edit `application-local.properties`:** restart admin-service; for the jar, `build` first (the file is packaged in it). After a `*-default` refresh, restart admin-service; the config server needs no restart. Details and checks: `deps/mosip-config/README.md`.

## Script commands

macOS / Linux / Git Bash: `./run-local-stack.sh <command>`. Windows cmd or PowerShell: `run-local-stack.bat <command>`. Both scripts have the same commands; the Windows one uses the `curl` built into Windows 10 and later.

| Command | What it does |
|---|---|
| `up` (default) | Starts postgres, config-server, WireMock, token-stub, audit-stub, websub-stub and keymanager and waits until all seven are healthy. If `master.zone` is empty (a fresh database), it runs `masterdata-loader` to load the sample test data. Prints the IDE VM options |
| `up --app` | As `up`, and first builds the image `admin-service:local` from the last `build`'s jar, then also starts admin-service in a container (profile `app`, port 8098) and waits until it is healthy |
| `app up` / `app down` / `app build` | `app up` is `up --app`; `app down` stops and removes only the app container; `app build` builds the image only |
| `gateway [app\|port]` | Points the API test rig gateway (the four gateway stubs in `deps/wiremock/mappings/api-test-rig.json`) at the app container (`app`: `admin-service:8098`) or at a host port (default 8086), then reloads WireMock. It rewrites only the four `proxyBaseUrl` values: `gateway 8086` sets them back to the committed value, `http://host.docker.internal:8086`; it does not undo other edits of the file |
| `down` | Stops and removes the containers, the app container included. The database and keystore volumes are kept, so the next `up` continues with the same data and keys |
| `wipe` | Removes the containers and both volumes (database and keystore) in one step, then runs `up`. You get a fresh database, new keys and the sample test data loaded again |
| `status` | Shows container status and health |
| `logs [svc]` | Follows one container's logs. The default is `keymanager`; others are `postgres`, `config-server`, `wiremock`, `token-stub`, `audit-stub`, `websub-stub`, `admin-service` (app container) |
| `tokens` | Regenerates the WireMock IAM tokens and token-stub's `users.json`, `clients.json`, `roles.json` from `tools/jwt/tokens.properties`, reloads WireMock and restarts token-stub. Needed only after changing `tokens.properties` (see the "Authentication" section) |
| `build` | `mvn -pl admin-service -am package -DskipTests -Dgpg.skip=true` |
| `run [port]` | Runs the built jar against the stack with profiles `default,local`. The default port is 8086. Fails if the config server is not up |
| `smoke [port]` | Checks the dependencies and the app (default 8086); see the "Verify the stack" section |
| `help` | Lists the commands |

## Verify the stack

`./run-local-stack.sh smoke` prints one `[ OK ]` or `[FAIL]` line per check; the `globaladmin` login prints a line only when it fails (`[FAIL] login globaladmin on WireMock`). It exits non-zero if any check fails.

| Check | Expected | What a pass proves |
|---|---|---|
| config-server `admin/default,local` | 200 | The config server serves the bundle |
| wiremock health | 200 | WireMock is up |
| keymanager health | 200 | Keymanager is up and connected to `mosip_keymgr` |
| keymanager `KERNEL:SIGN` certificate | 200 | The keys exist |
| token-stub health, `"mode":"signing"` | found | token-stub has the key WireMock's JWKS publishes |
| rig login `000_pms-111999` through WireMock | token returned | WireMock forwards rig logins to token-stub, which signs them |
| audit-stub health | 200 | audit-stub is up |
| audit through WireMock, empty request | `KER-AUD-001` | WireMock forwards audits to audit-stub, which validates them (no row written) |
| websub-stub health | 200 | websub-stub is up |
| WebSub hub through WireMock, `hub.mode=register` | 202 | WireMock forwards `/hub` to websub-stub (nothing written) |
| login `globaladmin` on WireMock (no line when it passes) | token returned | The IAM stubs and the tokens are loaded; the app checks below use this token |
| app health | 200 | admin-service started with the local config |
| masterdata languages, with token | 200 | Token validation and the DB work |
| masterdata languages, no token | 401 | Security is on |
| admin roles, with token | 200 | The admin APIs work |
| sample test data: zone hierarchy contains `MOR` | found | The sample test data is loaded |
| admin keymanager proxy `KERNEL:SIGN`, with token | 200 | The app reaches keymanager |

Checks you can run by hand:

- `./run-local-stack.sh status`: all seven containers `healthy`. `masterdata-loader` is not listed because it runs once and exits.
- App logs: `Started AdminBootApplication`, and no `Could not resolve placeholder` errors.
- A call with a token: see the "Authentication" section.

## Database

PostgreSQL 18 runs in the `postgres` container. Its data is kept in the Docker volume `admin-local_postgres-data`, so it survives `down` and restarts; only `wipe` removes it.

| Database | Schema | User / password | Built from |
|---|---|---|---|
| `mosip_master` | `master` | `masteruser` / `mosip123` | `../../db_scripts/mosip_master`, plus the sample test data from `deps/mosip-data` |
| `mosip_keymgr` | `keymgr` | `keymgruser` / `mosip123` | `deps/keymanager/db_scripts/mosip_keymgr` |
| `mosip_pms` | `pms` | `pmsuser` / `mosip123` | `../../db_scripts/mosip_pms` (`deps/pms/init-pms.sql`, called by `init.sql`) for the embedded partner-management module |
| `mosip_hotlist` | `hotlist` | `hotlistuser` / `mosip123` | `../../db_scripts/mosip_hotlist` (in `init.sql`; no seed data) for the embedded hotlist module |
| `mosip_ida` | `ida` | `postgres` only | `deps/stub-db/ida.sql` (minimal; written by websub-stub, read and cleaned up by the PMS API test rig) |
| `mosip_audit` | `audit` | `postgres` only | `deps/stub-db/audit.sql` (`app_audit_log`; written by audit-stub, read and cleaned up by the API test rigs) |

The admin user for all of them is `postgres` / `mosip123`. The databases are built once, on the first `up` or after `wipe`; a change to the DB scripts is picked up on the next `wipe`.

**Connect**

| Setting | Value |
|---|---|
| Host / port | `localhost` / `5456` |
| Database | `mosip_master`, `mosip_keymgr`, `mosip_pms` or `mosip_hotlist` |
| User / password | `postgres` / `mosip123` |
| JDBC URL | `jdbc:postgresql://localhost:5456/mosip_master` |

From the command line (no local `psql` needed):

```bash
docker exec -it admin_local_postgres psql -U postgres -d mosip_master
```

Or with a local `psql`: `psql -h localhost -p 5456 -U postgres -d mosip_master`. Any SQL client (DBeaver, IntelliJ Database, pgAdmin) works with the settings above.

## Authentication

There is no Keycloak. WireMock acts as the IAM and hands out ready-made tokens (valid for 100 years).

**Where the tokens are**

| File | What it is |
|---|---|
| `tools/jwt/tokens.properties` | The list of users, clients and their roles. Edit this one |
| `deps/wiremock/mappings/keycloak-authmanager.json` | The generated tokens that WireMock serves. Committed; never edit by hand |
| `deps/token-stub/users.json`, `clients.json`, `roles.json` | Users (suffix rules for the rig users), clients, realm roles, issuer and kid for token-stub (API test rig logins). Generated with the tokens; committed; never edit by hand |
| `keys/jwt-signing-key.pem` | The key that signs the tokens. Created locally; not committed |

**When to recreate the tokens**

Only after you change `tools/jwt/tokens.properties` (a new user, client or role):

```bash
./run-local-stack.sh tokens
```

Then restart admin-service and commit `tokens.properties` and `keycloak-authmanager.json`. Not needed after a clone, `up`, `down` or `wipe`.

**How to get a token**

```bash
curl -si -X POST http://localhost:8083/v1/authmanager/authenticate/internal/useridPwd \
  -H 'Content-Type: application/json' -d '{"request":{"userName":"globaladmin"}}' | grep -i '^authorization:'
```

Send it as the cookie `Authorization=<token>`. Other users are listed in `tokens.properties`. More details: `tools/jwt/README.md`.

## API test rig

The API test rigs run their test cases against the local stack. Each rig calls WireMock, which forwards the calls to admin-service:

```text
rig ──► WireMock :8083 ──► gateway stubs (deps/wiremock/mappings/api-test-rig.json) ──► admin-service :8086
```

The gateway forwards to the app on the host, port 8086. To test another instance, switch it first (all four gateway stubs, then WireMock is reloaded), and switch it back afterwards:

| Instance under test | Switch | Back |
|---|---|---|
| host app on 8086 (IDE or `run`) | none | – |
| second host instance (`run 8096`) | `./run-local-stack.sh gateway 8096` | `./run-local-stack.sh gateway 8086` |
| app container (`up --app`, port 8098) | `./run-local-stack.sh gateway app` | `./run-local-stack.sh gateway 8086` |

No rig source files need changing: the settings below override the rig's own properties, and the database password goes into the rig's built config file (see "Database password").

### Database password

The rigs read and clean up test rows in the local PostgreSQL as `postgres`. Put its local password (see "Database") in the rig's config file, not on the command line:

| Rig | File (in the rig folder) | Key |
|---|---|---|
| masterdata (`api-test`) | `target/classes/config/masterdata.properties` | `postgres-password` |
| partner-management (`api-test-pms`) | `target/classes/config/pms.properties` | `postgres-password` |

- Edit the copy under `target/classes`, which the run uses, never `src/main/resources/config/*.properties`: those are committed and stay empty.
- `mvn package` copies the empty value back: set it again after every rig build.
- Under Crewline (agents): `crewline creds merge --from <values file> --into <file above>` before the run (values file outside the repository, one line: the key, `=`, the local password), `crewline creds restore --into <file above>` after it.

### 1. Masterdata rig

Tests the masterdata and admin APIs (`/v1/masterdata/**`, `/v1/admin/**`) in three languages (eng, ara, fra), and the hotlist APIs (`/v1/hotlist/**`): `testNgXmlFiles/hotlistSuite.xml` is a suite file of `masterdataMasterTestSuite.xml`, and `MosipTestRunner` copies the `hotlist` test resources. The hotlist cases log in as rig role `hotlist` (client `mosip-hotlist-client`, role `HOTLIST_ADMIN`), and the cases `TC_Hotlist_NoRole_01..04` as rig role `policytest` (user `111998`, client `mosip-pms-client` as apitest-commons logs it in, no `HOTLIST_ADMIN`; expected `KER-ATH-401`, HTTP 401, from the audience guard). WireMock's `gateway-admin` stub forwards `/v1/hotlist/**` too. See `tools/jwt/README.md`.

**Before you run it:** `./run-local-stack.sh up`, start admin-service on 8086, then `./run-local-stack.sh smoke` (every line `[ OK ]`).

**Run from the IDE.** Create a Java application run configuration:

| Field | Value |
|---|---|
| Main class | `io.mosip.testrig.apirig.masterdata.testrunner.MosipTestRunner` |
| Working directory | `api-test` |
| VM options | `-Dmodules=masterdata -Denv.user=api-internal.local -Denv.endpoint=http://localhost:8083 -Denv.testLevel=smokeAndRegression` |
| Environment variables | `keycloak-external-url=http://localhost:8083`, `db-server=localhost`, `db-port=5456`, `mosip_components_base_urls=` (empty), `actuatorMasterDataEndpoint=/v1/admin/actuator/env` |
| Database password | in `target/classes/config/masterdata.properties` (see "Database password") |

**Run from the command line** (bash: macOS, Linux, or Git Bash on Windows), in the `api-test` folder:

1. Build once and save the classpath, then set the database password (see "Database password"):
   ```bash
   mvn -q package -DskipTests
   mvn -q dependency:build-classpath -Dmdep.outputFile=target/cp.txt
   ```
2. Run it. The classpath goes in a Java `@argfile` (`target/cp.args`): it is longer than the Windows command line allows. The first line picks the classpath separator: `:` on macOS and Linux, `;` on Windows.
   ```bash
   SEP=':'; [[ "$OS" == "Windows_NT" ]] && SEP=';'
   # Java @argfile: -cp, then the quoted classpath; forward slashes (a backslash is an escape character there).
   printf -- '-cp\n"%s"\n' "$(printf '%s' "target/classes${SEP}$(cat target/cp.txt)" | tr '\\' '/')" > target/cp.args
   MSYS2_ENV_CONV_EXCL='actuatorMasterDataEndpoint' \
   env 'keycloak-external-url=http://localhost:8083' 'db-server=localhost' 'db-port=5456' \
       'mosip_components_base_urls=' 'actuatorMasterDataEndpoint=/v1/admin/actuator/env' \
     java -Dmodules=masterdata -Denv.user=api-internal.local -Denv.endpoint=http://localhost:8083 \
       -Denv.testLevel=smokeAndRegression @target/cp.args \
       io.mosip.testrig.apirig.masterdata.testrunner.MosipTestRunner
   ```
   `MSYS2_ENV_CONV_EXCL` matters only in Git Bash (see "Git Bash on Windows"); elsewhere it is ignored. A full run takes a few minutes.

**Results:** one report per language in `api-test/testng-report/`, named `mosip-api-internal.local-masterdata-<lang>-…-full-report_T-…_P-…_S-…_F-…_I-…_KI-….html`; the counts are in the file name.

**Expected result:** 0 failures. Latest run: eng 945/945 passed; ara and fra 930 passed and 15 ignored each (I-15, ignored by the rig's own `MasterDataUtil` design, not by this stack); S-0 everywhere.

### 2. Partner-management rig (`api-test-pms`)

Tests the partner-management APIs (apitest-commons 1.8.0). Same prerequisites as the masterdata rig.

| Field | Value |
|---|---|
| Main class | `io.mosip.testrig.apirig.partner.testrunner.MosipTestRunner` |
| Working directory | `api-test-pms` |
| VM options | `-Dmodules=partner -Denv.user=api-internal.local -Denv.endpoint=http://localhost:8083 -Denv.testLevel=smokeAndRegression` |
| Environment variables | `keycloak-external-url=http://localhost:8083`, `db-server=localhost`, `db-port=5456`, `mosip_components_base_urls=` (empty), `audit_url=jdbc:postgresql://localhost:5456/mosip_audit`, `partner_url=jdbc:postgresql://localhost:5456/mosip_ida` |
| Database password | in `target/classes/config/pms.properties` (see "Database password") |

**Run from the command line**, in the `api-test-pms` folder: build once, save the classpath and set the database password as for the masterdata rig, then:

```bash
SEP=':'; [[ "$OS" == "Windows_NT" ]] && SEP=';'
# Java @argfile: -cp, then the quoted classpath; forward slashes (a backslash is an escape character there).
printf -- '-cp\n"%s"\n' "$(printf '%s' "target/classes${SEP}$(cat target/cp.txt)" | tr '\\' '/')" > target/cp.args
env 'keycloak-external-url=http://localhost:8083' 'db-server=localhost' 'db-port=5456' \
    'mosip_components_base_urls=' \
    'audit_url=jdbc:postgresql://localhost:5456/mosip_audit' \
    'partner_url=jdbc:postgresql://localhost:5456/mosip_ida' \
  java -Dmodules=partner -Denv.user=api-internal.local -Denv.endpoint=http://localhost:8083 \
    -Denv.testLevel=smokeAndRegression @target/cp.args \
    io.mosip.testrig.apirig.partner.testrunner.MosipTestRunner
```

**Results:** `api-test-pms/testng-report/mosip-api-internal.local-pms-…-full-report_T-…_P-…_S-…_F-…_I-…_KI-….html`.

**Expected result:** 0 failures. Latest run: 1955/1955 passed.

### Git Bash on Windows

| Problem | Fix |
|---|---|
| `java` fails with `Argument list too long`, or `-cp` is cut (both rigs: each classpath is about 68,000 characters, the Windows command line takes about 32,000) | Pass the classpath in a Java `@argfile` (`target/cp.args`, as in both commands above): `-cp` on one line, the quoted classpath on the next, forward slashes only |
| The masterdata rig ends at once with 0 test cases, and its log shows `http://localhost:8083C:/Program Files/Git/v1/admin/actuator/env` | `env` hands `actuatorMasterDataEndpoint=/v1/admin/actuator/env` to `java` as an environment variable, and Git Bash rewrites the path in it into a Windows path when it starts `java` (`MSYS2_ARG_CONV_EXCL` does not stop this). Keep `MSYS2_ENV_CONV_EXCL='actuatorMasterDataEndpoint'` in front of the `env …` command, also when a wrapper starts it |
| `java` fails with `NoClassDefFoundError` although every jar exists | `env` is between the wrapper and `java` (`crewline run -- env … java …`). Put `env …` in front of the wrapper instead: `env … crewline run … -- java …` |

### If a test fails

Both rigs are expected to pass with 0 failures, also on a freshly wiped database. If `Admin_GetMachineHistory_allValid_smoke` or `MasterData_GetUserDetailsByIdAndEffDate_allValid_smoke` fails on a freshly wiped database, it is a known effective-date timing race (the tests query history at an effective date a few ms around the row's own timestamp): investigate it as a failure; do not seed data or add stubs to hide it. Any other failure is a real failure.

## Keymanager

admin-service uses keymanager to sign data and to serve its certificates (`/v1/admin/keymanager/**`). Locally it is the real keymanager, release `1.4.1`, with a keystore file instead of a hardware security module.

| Item | Where |
|---|---|
| Container | `keymanager`, host port 8089 (image `mosipid/kernel-keymanager-service:1.4.1`) |
| Keys | Keystore `admin-local-ks.p12` in the Docker volume `admin-local_keymanager-keys` |
| Key records | Database `mosip_keymgr`, built from `deps/keymanager/db_scripts` (keymanager tag `v1.4.1`) |
| Start-up | `deps/keymanager/bootstrap.sh`: creates the `ROOT`, `KERNEL` and `KERNEL:SIGN` keys on the first start and reuses them afterwards |
| Config | `deps/keymanager/keymanager-local.properties` |

**Good to know**

- The keystore and `mosip_keymgr` belong together. `up`, `down` and restarts keep both; `wipe` resets both. Never remove only one of them.
- Its own APIs on 8089 do not check tokens. Calls through admin-service still do.
- Start-up messages start with `keymanager-bootstrap:` (`./run-local-stack.sh logs`); errors are explained under "Troubleshooting".

More details, and how to move to a new keymanager release: `deps/keymanager/README.md`.

## Rules

- Local changes go in admin-service's `application-local.properties` and in `keymanager-local.properties`. Keep the `*-default` files, `identity-mapping.json`, `applicanttype.mvel` and `deps/mosip-data/xlsx` identical to their source repos, and refresh them by copying.
- Change a served config value in `application-local.properties`, which wins over the config server.
- Tokens: edit `tools/jwt/tokens.properties` and run `tokens`. Never edit `keycloak-authmanager.json` by hand. The JWT issuer must stay `http://localhost:8083/auth/realms/mosip`.
- Commit `keycloak-authmanager.json` only together with a `tokens.properties` change. Never commit `keys/jwt-signing-key.pem`.
- After editing a WireMock mapping file, recreate the `wiremock` container or run `curl -X POST http://localhost:8083/__admin/mappings/reset`.
- Reset the database and the keystore only with `wipe`, which removes both volumes together. Never `docker volume rm` one of them.
- Pin every image to a version (`postgres:18.6-bookworm`, `kernel-config-server:1.3.1`, `wiremock:3.13.2`, `node:22.24.0-alpine3.25`, `kernel-keymanager-service:1.4.1`, `masterdata-loader:1.3.1`). Never use `latest` or `develop`. The app image `admin-service:local` is built locally (`pull_policy: never`); its base image comes from `../admin-service/Dockerfile`.
- Keep `run-local-stack.sh` and `run-local-stack.bat` in step: same commands, ports and checks.
- Use port 8096 for a second app instance next to the IDE; the IDE keeps 8086.
- Run the app in Compose only through the `app` profile (`up --app`, port 8098); keep the default `up` to the seven dependencies.
- Never: use `{cipher}` values, copy secrets from a real environment, or add the auth adapter to the keymanager container.

## Troubleshooting

When `up` reports a container as `unhealthy` or `exited`, check `./run-local-stack.sh status`, then read that container's log with `./run-local-stack.sh logs <svc>` (`postgres`, `config-server`, `wiremock`, `keymanager`). Commands below run from `local-dev-setup/`; on Windows use `run-local-stack.bat`.

After any fix, run `./run-local-stack.sh smoke` (add the port if the app is not on 8086); every line should be `[ OK ]`.

### Stack errors

| Symptom | Cause | Steps to fix |
|---|---|---|
| `Docker is not running` / `'docker' not found on PATH` | Docker Desktop is stopped, or its CLI is not on `PATH` | 1. Start Docker Desktop and wait until `docker info` answers.<br>2. If `docker` is not found on macOS, add `$HOME/.docker/bin` to `PATH`.<br>3. `./run-local-stack.sh up` |
| `Bind for 0.0.0.0:<port> failed: port is already allocated` | Another process or stack uses 5456, 51200, 8083, 8084, 8085, 8089 or 9191 (8098 with `up --app`) | 1. `lsof -nP -iTCP:<port> -sTCP:LISTEN` to see what holds the port.<br>2. If it is a container of another stack: `docker ps --filter publish=<port>`, then `docker stop <name>`. Otherwise stop that process.<br>3. `./run-local-stack.sh up`<br>4. `status`: all seven containers `healthy` |
| postgres `exited` on the first `up` or `wipe` | `init.sql` or a `db_scripts` file failed; the init stops at the first error | 1. `./run-local-stack.sh logs postgres` and find `psql:<file>:<line>: ERROR`.<br>2. Fix that file.<br>3. `./run-local-stack.sh wipe`: a failed init leaves a half-built database that a plain `up` does not rebuild.<br>4. `status`: postgres `healthy` |
| config-server `unhealthy` | Usually a slow start (Docker short of CPU or memory). Rarely, an exception at start | 1. `./run-local-stack.sh logs config-server`.<br>2. Still starting (no exception): run `./run-local-stack.sh up` again.<br>3. An exception: check that `deps/mosip-config` exists and is readable, then `up`.<br>4. `curl -s -o /dev/null -w '%{http_code}' http://localhost:51200/config/admin/default,local` returns `200` |
| The app does not see a config change | The profile is wrong, or the app was not restarted (the jar not rebuilt) | 1. The change must be in `admin-service/src/main/resources/application-local.properties`, and the app must run with `-Dspring.profiles.active=default,local`.<br>2. Restart admin-service; for the jar, `build` first.<br>3. Check the value the app uses: `curl -s http://localhost:8086/v1/admin/actuator/env/<key>` |
| wiremock `exited`, log shows `MappingFileException: Error loading file .../<name>.json` | A mapping file is not valid JSON | 1. `python3 -m json.tool deps/wiremock/mappings/<name>.json` to find the line.<br>2. Fix the file (for `keycloak-authmanager.json`, fix `tools/jwt` and run `tokens` instead).<br>3. `./run-local-stack.sh up`<br>4. `status`: wiremock `healthy` |
| WireMock returns 404 for a call | No stub matches the call | 1. `curl -s http://localhost:8083/__admin/requests/unmatched` to see the method, URL and body.<br>2. Add a stub to `deps/wiremock/mappings/admin-services.json`.<br>3. `curl -X POST http://localhost:8083/__admin/mappings/reset` to reload.<br>4. Repeat the call |
| API returns 401 with a token | The token was signed with another key than the JWKS admin-service loaded (a new key was created, or a changed `keycloak-authmanager.json` was pulled), or the user is not in `tokens.properties` | 1. Reload WireMock: `curl -X POST http://localhost:8083/__admin/mappings/reset`.<br>2. Restart admin-service so it reloads the JWKS.<br>3. Get a new token (see the "Authentication" section) and repeat the call.<br>4. Still 401: add the user and roles to `tools/jwt/tokens.properties`, run `./run-local-stack.sh tokens`, then steps 2 and 3 |
| `tokens`: `AccessDeniedException: keys` or `keys/jwt-signing-key.pem` | `keys/` or the key file is not writable by you (for example created by another user or with `sudo`) | 1. `ls -ld keys keys/jwt-signing-key.pem`<br>2. `sudo chown "$(id -u):$(id -g)" keys` (and the key file if it exists); on Windows `attrib -r keys\jwt-signing-key.pem`.<br>3. `./run-local-stack.sh tokens` again. Details: `tools/jwt/README.md` |
| `up` stops after `Loading sample test data`, or the `smoke` sample test data check fails | The loader failed (its error is printed by `up`) or did not run | 1. Read the loader error in the `up` output.<br>2. Run it again: `docker compose -f deps/docker-compose.yml --profile seed run --rm masterdata-loader`<br>3. Still failing, or the database is in doubt: `./run-local-stack.sh wipe`<br>4. `smoke`: sample test data check `[ OK ]` |

### Keymanager errors

Every line from `deps/keymanager/bootstrap.sh` starts with `keymanager-bootstrap:`; read them with `./run-local-stack.sh logs`.

| Symptom | Cause | Steps to fix |
|---|---|---|
| keymanager `unhealthy` | One of the errors below | 1. `./run-local-stack.sh logs`<br>2. Find the `keymanager-bootstrap: ERROR` line and follow its row |
| `keymanager-bootstrap: ERROR: keymanager exited` | Keymanager stopped while starting: usually a value is missing from `keymanager-local.properties` (`Could not resolve placeholder`), or `mosip_keymgr` cannot be reached | 1. In the log, find the first `Caused by` above the error.<br>2. `Could not resolve placeholder 'x'`: add `x` to `deps/keymanager/keymanager-local.properties`. A database error: check that postgres is `healthy`.<br>3. `docker compose -f deps/docker-compose.yml restart keymanager`<br>4. `status`: keymanager `healthy` |
| `keymanager-bootstrap: ERROR: {...}` after `generateMasterKey ...` | Keymanager refused to create a key. With a `KER-KMA-...` code, the keystore and `mosip_keymgr` are out of step | 1. `./run-local-stack.sh wipe` (resets both together).<br>2. Same error again: check that the keystore settings in `keymanager-local.properties` were not changed.<br>3. `status`: keymanager `healthy` |
| `keymanager-bootstrap: ERROR: KERNEL:SIGN certificate not available` | The keys were created but cannot be read back | 1. `./run-local-stack.sh wipe`<br>2. `status`: keymanager `healthy` |
| `keymanager-bootstrap: ERROR: health timeout` | No healthy response within 4 minutes: Docker short of CPU or memory, or config-server not answering | 1. `status`: config-server must be `healthy`; if not, follow its row.<br>2. `docker stats --no-stream`: give Docker Desktop at least 4 GB (the stack uses about 1.8 GB) and stop unrelated containers.<br>3. `docker compose -f deps/docker-compose.yml restart keymanager`<br>4. `status`: keymanager `healthy` |
| `KER-KMA-...` errors from the app's `/v1/admin/keymanager/**` calls | The keystore and `mosip_keymgr` are out of step (one of the two volumes was removed by hand) | 1. `./run-local-stack.sh wipe`<br>2. `smoke`: keymanager checks `[ OK ]` |
| `up`: `service "keymanager-keys-init" didn't complete successfully` | The one-off `chown` on the keystore volume failed, so keymanager is not started | 1. `docker logs admin_local_keymanager_keys_init`<br>2. Check that Docker can run `mosipid/kernel-keymanager-service:1.4.1` (image pulled, enough disk).<br>3. `./run-local-stack.sh up` |
| keymanager log: `AccessDeniedException` or `Permission denied` on `/home/mosip/keys/admin-local-ks.p12` | The keystore volume is not owned by uid 1001 (`keymanager-keys-init` did not run) | 1. `docker compose -f deps/docker-compose.yml run --rm keymanager-keys-init`<br>2. `docker compose -f deps/docker-compose.yml restart keymanager`<br>3. `status`: keymanager `healthy` |

### App and script errors

| Symptom | Cause | Steps to fix |
|---|---|---|
| App: `Could not resolve placeholder 'x'` | A value the cluster injects is missing | 1. Add `x` to `admin-service/src/main/resources/application-local.properties`.<br>2. Restart admin-service |
| App: `Partner management settings are missing from admin-default.properties: pms...` | The config server does not serve these keys: it is down, the address is wrong, or the partner-management block was lost in a refresh | 1. `curl -s -o /dev/null -w '%{http_code}' http://localhost:51200/config/admin/default,local` returns `200`; if not, `./run-local-stack.sh up`.<br>2. Check `-Dspring.cloud.config.uri=http://localhost:51200/config`.<br>3. Check the block in `deps/mosip-config/admin-default.properties` (see `deps/mosip-config/README.md`).<br>4. Restart admin-service |
| App: `Hotlist settings are missing from admin-default.properties: ...` | The same causes, for the hotlist block | Steps 1, 2 and 4 of the row above; 3. check the hotlist block in `deps/mosip-config/admin-default.properties` (see `deps/mosip-config/README.md`, "The hotlist block"). Or run without hotlist: `-Dmosip.admin.module.hotlist.enabled=false` |
| App: `Connection refused: localhost:51000` | The config server address is missing, so the default port is used | 1. Add `-Dspring.cloud.config.uri=http://localhost:51200/config` to the VM options.<br>2. Restart admin-service |
| App: `No servers available for service: localhost` | The `local` profile is not active, so `application-local.properties` (with `spring.cloud.loadbalancer.enabled=false`) is not loaded | 1. Check the VM option `-Dspring.profiles.active=default,local`.<br>2. Restart admin-service |
| `Port 8086 already in use` | Another instance is running | 1. `lsof -nP -iTCP:8086 -sTCP:LISTEN` to find it.<br>2. Stop it, or run the second instance with `run 8096` and check it with `smoke 8096` |
| `up --app` / `app build`: `admin-service jar not found` | No jar built yet | 1. `./run-local-stack.sh build`<br>2. `./run-local-stack.sh up --app` |
| `up --app`: `container admin_local_admin_service is unhealthy` | The app did not start within about 5 minutes | 1. `./run-local-stack.sh logs admin-service` and find `APPLICATION FAILED TO START` or the first `Caused by`.<br>2. `Connection refused` to a dependency: check `status` (all dependencies `healthy`) and the addresses in `deps/docker-compose.yml` (`JAVA_TOOL_OPTIONS`).<br>3. Fix, `build` if the code or `application-local.properties` changed, then `up --app` |
| The rig gets 502 or connection errors from WireMock for `/v1/...` | The gateway points at an instance that is not running (for example `gateway app` after `app down`) | 1. `grep proxyBaseUrl deps/wiremock/mappings/api-test-rig.json`<br>2. `./run-local-stack.sh gateway 8086` (or `gateway app` with the container up) |
| `run`: `admin-service jar not found` | The jar is not built | 1. `./run-local-stack.sh build`<br>2. `./run-local-stack.sh run` |
| `run`: `config server not reachable` | The stack is not up | 1. `./run-local-stack.sh up`<br>2. `./run-local-stack.sh run` |
| `smoke`: a `[FAIL]` line | The check names the part that failed (see the "Verify the stack" section) | 1. A dependency check (config-server, wiremock, keymanager): follow that container's row above.<br>2. `login globaladmin on WireMock`: WireMock is down or the tokens are missing; run `tokens`.<br>3. App `health` returns `000`: admin-service is not running on that port; start it or pass the port to `smoke`.<br>4. `languages (token)` returns 401: see "API returns 401 with a token".<br>5. Sample test data: see the sample test data row.<br>6. Keymanager proxy: see "Keymanager errors" above |

## Layout

```text
local-dev-setup/
├─ run-local-stack.sh / .bat       stack and app commands (bash / Windows)
├─ deps/
│  ├─ docker-compose.yml           postgres, config-server, wiremock, token-stub, audit-stub, websub-stub, keymanager, masterdata-loader; admin-service (profile app)
│  ├─ init.sql                     mosip_master + mosip_keymgr + mosip_pms (deps/pms/init-pms.sql) + mosip_hotlist + mosip_ida, mosip_audit (deps/stub-db)
│  ├─ mosip-config/                mosip-config copies (admin-default also has the PMS settings), served by the config server
│  ├─ mosip-data/xlsx/             sample test data, loaded by masterdata-loader
│  ├─ wiremock/mappings/           keycloak-authmanager.json (generated), admin-services.json, pms-services.json, api-test-rig.json
│  ├─ pms/                         partner-management (PMS module): init-pms.sql
│  ├─ token-stub/                  rig login token stub (Node): server.js; users.json, clients.json, roles.json (generated)
│  ├─ audit-stub/, websub-stub/    auditmanager and WebSub hub stubs (Node), using pg-lite/pg.js
│  ├─ stub-db/                     mosip_ida + mosip_audit (init-stub-dbs.sql, ida.sql, audit.sql)
│  └─ keymanager/                  bootstrap.sh, keymanager-local.properties, db_scripts/mosip_keymgr (keymanager v1.4.1)
├─ keys/
│  └─ jwt-signing-key.pem          signs the WireMock IAM tokens (created by tokens, gitignored)
└─ tools/jwt/                      token generator and token definitions
```
