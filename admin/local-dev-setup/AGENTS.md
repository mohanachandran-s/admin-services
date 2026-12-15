# AGENTS.md

This file provides guidance to AI agents when working with code in `admin/local-dev-setup`.

## What This Setup Is

Runs, debugs and tests admin-service on a developer machine without a MOSIP cluster. admin-service runs on the host (IDE or jar), or, only through the optional compose profile `app`, in a container on 8098; its dependencies run in Docker (compose project `admin-local`).

- Real: PostgreSQL (`mosip_master`, `mosip_keymgr`, `mosip_pms`, `mosip_hotlist`), config server, keymanager.
- Mocked: WireMock for the IAM (Keycloak / authmanager) and the other MOSIP services; it is also the API test rig's gateway. Behind it, three Node stubs ported from the former standalone PMS local stack (git `2b8d1ad`, `pms/local-dev-setup/deps`): token-stub (rig logins), audit-stub (auditmanager), websub-stub (WebSub hub, writes `mosip_ida`).
- Fresh database from the repo's `db_scripts` plus sample test data; tokens pre-generated.
- Checked by `smoke` and the API test rigs (masterdata `api-test`, which also runs the hotlist cases, `hotlistSuite`; partner-management `api-test-pms`).

How-to for humans: `README.md`. Per-folder rules and refresh steps: the `README.md` in each folder under `deps/` and `tools/jwt/`.

## Ports

| Port | Component | Notes |
|---|---|---|
| 8086 | admin-service | On the host (IDE or jar). Run with `-Dspring.profiles.active=default,local`. A second instance uses 8096 (`run 8096`) |
| 8098 | admin-service (container) | Optional, compose profile `app` only (`up --app`): service `admin-service`, container `admin_local_admin_service`, image `admin-service:local` built from `../admin-service/Dockerfile` and the last `build`'s jar. Reaches the stack by service name (`postgres:5432`, `wiremock:8080`, `keymanager:8088`, `config-server:51000`); the rig gateway reaches it as `admin-service:8098` (`gateway app`) |
| 51200 | config-server | `http://localhost:51200/config` (51000 inside the container) |
| 5456 | PostgreSQL | `mosip_master` (`masteruser`), `mosip_keymgr` (`keymgruser`), `mosip_pms` (`pmsuser`), `mosip_hotlist` (`hotlistuser`); password `mosip123`. `mosip_ida`, `mosip_audit` (stubs; `postgres` only) |
| 8083 | WireMock | IAM and other-service stubs; API test rig gateway |
| 8089 | keymanager | Real, PKCS12 keystore, no token check |
| 8084 | token-stub | Keycloak / authmanager stand-in for the API test rig users' logins (forwarded by WireMock): signs per login, `preferred_username` = exact login name incl. the run prefix; `GET /health` shows `mode` |
| 8085 | audit-stub | auditmanager stand-in (WireMock forwards `POST /v1/auditmanager/audits`): validates, inserts into `mosip_audit.audit.app_audit_log` |
| 9191 | websub-stub | WebSub hub stand-in (WireMock forwards `/hub`): 202; a PMS publish is written into `mosip_ida` (`partner_data`, `policy_data`, `api_key_data`, `partner_mapping`, `misp_license_data`, `oidc_client_data`) |

## Local configuration

**admin-service** (in the app, `local` profile only)

| File | Purpose | Edit? |
|---|---|---|
| `../admin-service/src/main/resources/application-local.properties` | All local admin-service values, those of partner management (PMS) included; wins over the config server (`spring.cloud.config.override-none=true`) | Yes |

PMS reads `pms.<key>` before `<key>`, in this file and on the command line. To change a PMS value that has a `pms.` entry in `deps/mosip-config/admin-default.properties`, use that name (`pms.<key>` here, or `-Dpms.<key>`); the plain name then changes only admin. There are no separate PMS config files.

Hotlist has no prefix and no config file of its own either: its settings (`mosip.hotlist.*`, `mosip.role.admin.hotlist.*`) are the hotlist block at the end of `deps/mosip-config/admin-default.properties`. `-Dmosip.admin.module.hotlist.enabled=false` runs the app without hotlist.

**Config served by the config server**

| File | Purpose | Edit? |
|---|---|---|
| `deps/keymanager/keymanager-local.properties` | keymanager overlay | Yes |
| `deps/mosip-config/*-default.properties`, `*.json`, `applicanttype.mvel` | Verbatim `mosip-config` copies; `admin-default` is the upstream text plus the partner management block and the hotlist block (see `deps/mosip-config/README.md`). The PMS schema/mapping JSON: `develop` @ `1a773e26`, see `deps/pms/README.md`) | No |

**Stack and database**

| File | Purpose | Edit? |
|---|---|---|
| `deps/docker-compose.yml` | Containers, ports, pinned images, volumes; profile `app` (admin-service container: its `JAVA_TOOL_OPTIONS` swap the host addresses of `application-local.properties` for service names) | Yes |
| `deps/init.sql` | Builds `mosip_master` from `../../db_scripts`, then `mosip_keymgr` from `keymanager/db_scripts`, then `mosip_pms` from `../../db_scripts/mosip_pms` (`deps/pms/init-pms.sql`), then `mosip_hotlist` from `../../db_scripts/mosip_hotlist` (no seed data), then `mosip_ida` and `mosip_audit` (`deps/stub-db/init-stub-dbs.sql`) | Yes |
| `deps/stub-db/init-stub-dbs.sql`, `ida.sql`, `audit.sql` | Minimal `mosip_ida` / `mosip_audit` for the stubs; idempotent, can be applied to a running postgres (see `deps/stub-db/README.md`) | Yes |
| `deps/keymanager/db_scripts/mosip_keymgr/` | Verbatim keymanager `db_scripts`, tag `v1.4.1` (same as the image) | No |
| `deps/keymanager/bootstrap.sh` | keymanager entrypoint; creates `ROOT`, `KERNEL`, `KERNEL:SIGN`, and `PMS` when missing | Yes |
| `deps/mosip-data/xlsx/` | Sample test data, verbatim `mosip-data` copy | No |
| Docker volumes `admin-local_postgres-data`, `admin-local_keymanager-keys` | Database and keystore (not in the tree) | Reset with `wipe` only |

**WireMock and tokens**

| File | Purpose | Edit? |
|---|---|---|
| `deps/wiremock/mappings/admin-services.json` | Stubs for the services admin-service calls; forwards audits to audit-stub and `/hub` to websub-stub | Yes |
| `deps/wiremock/mappings/pms-services.json` | Stubs for the services the embedded PMS module calls (notifier, datashare, esignet, Keycloak admin) | Yes |
| `deps/wiremock/mappings/api-test-rig.json` | `/v1/masterdata`, `/v1/admin`, `/v1/hotlist` (stub `gateway-admin`), `/v1/partnermanager` and `/v1/policymanager` proxied to the host app; Keycloak admin and regproc actuator stubs | Yes |
| `deps/wiremock/mappings/keycloak-authmanager.json` | IAM stubs, generated by `tools/jwt`; committed. Logins of `match=runcontext` users are proxied to token-stub | No: run `tokens` |
| `deps/token-stub/users.json`, `clients.json`, `roles.json` | Issuer, kid, public key, users (suffix rules for `match=runcontext`), clients, realm roles for token-stub, generated by `tools/jwt`; committed | No: run `tokens` |
| `deps/token-stub/server.js` | token-stub (Node, no dependencies); see `deps/token-stub/README.md` | Yes |
| `deps/audit-stub/server.js`, `deps/websub-stub/hub.js`, `deps/pg-lite/pg.js` | audit-stub, websub-stub and their PostgreSQL client (Node, no dependencies); see each folder's `README.md` | Yes |
| `tools/jwt/tokens.properties` | Users, clients, roles, issuer, kid, validity | Yes |
| `keys/jwt-signing-key.pem` | JWT signing key, created by the first `tokens` run; gitignored | No |

## Script (`run-local-stack.sh` / `.bat`)

```text
up (default)   start the 7 containers (after the one-off keymanager-keys-init), wait healthy; load sample test data if master.zone is empty
up --app       build image admin-service:local from the last build's jar, then up plus the app container (profile app, 8098), wait healthy (40-100 s, depends on host load; gives up after ~5 min)
app up|down|build  up --app | stop and remove only the app container | build the image only
gateway [app|port] point the 4 rig gateway stubs at the app container (admin-service:8098) or a host port (default 8086), reload WireMock
down           remove the containers (app container included); DB and keystore volumes kept
wipe           down -v (both volumes), then up (fresh DB, new keys, sample test data)
status         container status
logs [svc]     follow logs (default keymanager)
tokens         regenerate the WireMock IAM tokens and token-stub's users/clients/roles.json, reload WireMock, restart token-stub
build          mvn -pl admin-service -am package -DskipTests -Dgpg.skip=true
run [port]     run the jar against the stack (default 8086)
smoke [port]   10 dependency checks (incl. token-stub mode, a rig login, audit and /hub through WireMock), the globaladmin login (a line only when it fails), 6 app checks (health, auth on/off, admin API, sample test data, keymanager proxy)
help           list commands
```

## Verifying a change (agent flow)

| Instance | Port | Owner | Rule |
|---|---|---|---|
| IDE run | 8086 | the user | Never stop or restart it. IDE setup and VM options: `README.md`, "Run" |
| Agent run | 8096 | the agent | Start it for the check, stop it when done |
| App container | 8098 | the agent, when asked for a container run | `up --app`, check with `smoke 8098`, `app down` when done (the dependencies keep running) |

All commands run from `admin/local-dev-setup/`.

### 1. Check the stack

```bash
./run-local-stack.sh status
```

- All seven containers `healthy`: go on (eight with the app container, if it was started with `up --app`).
- A container missing or not `healthy`: `./run-local-stack.sh up`.
- Never run `down` or `wipe` unless the user asks. `wipe` deletes the database and the keys.

### 2. Build and test

```bash
./run-local-stack.sh build                      # must end with BUILD SUCCESS
(cd ../admin-service && mvn test)               # for code changes
```

For a change to `application-local.properties` only, `build` is enough (the file is packaged in the jar). Skip this step for a `keymanager-local.properties` change.

### 3. Start the agent instance

```bash
./run-local-stack.sh run 8096 > <log> 2>&1 &
```

Watch `<log>`, not a fixed sleep (start-up takes about a minute):

| Log line | Meaning |
|---|---|
| `Started AdminBootApplication` | Ready, go to step 4 |
| `APPLICATION FAILED TO START` | Start-up failed; read the log above it |
| `Could not resolve placeholder` | A value is missing from `application-local.properties` |
| `Partner management settings are missing from admin-default.properties: pms...` | The config server was not reached, or the partner management block is incomplete: `deps/mosip-config/README.md` |
| `Hotlist settings are missing from admin-default.properties: ...` | The config server was not reached, or the hotlist block is incomplete: `deps/mosip-config/README.md` |
| `Port 8096 was already in use` | An earlier agent instance is still running; stop it first |

### 4. Check the instance

```bash
./run-local-stack.sh smoke 8096                 # every line [ OK ], then "All smoke checks passed"
```

Then call the endpoints the change touches on `http://localhost:8096`, with a token (see "Get a token" in `tools/jwt/README.md`).

### 5. API test rig

Run the rig that covers the APIs the change touches. The settings for humans (IDE run configuration) are in `README.md`, "API test rig".

| Rig | Covers | Runner class | `-Dmodules` | DB password file (in the rig folder) |
|---|---|---|---|---|
| masterdata (`api-test`) | `/v1/masterdata/**`, `/v1/admin/**`, `/v1/hotlist/**` (`hotlistSuite`; `MosipTestRunner` copies the `hotlist` resources) | `io.mosip.testrig.apirig.masterdata.testrunner.MosipTestRunner` | `masterdata` | `target/classes/config/masterdata.properties` |
| partner-management (`api-test-pms`) | `/v1/partnermanager/**`, `/v1/policymanager/**` | `io.mosip.testrig.apirig.partner.testrunner.MosipTestRunner` | `partner` | `target/classes/config/pms.properties` |

How a rig reaches the app:

```text
rig ──► WireMock :8083 (env.endpoint) ──► gateway stubs (deps/wiremock/mappings/api-test-rig.json) ──► admin-service :8086
```

1. **Point the gateway at your instance** (all four gateway stubs; WireMock is reloaded): `./run-local-stack.sh gateway 8096` for the agent run, `./run-local-stack.sh gateway app` for the app container (`deps/wiremock/README.md`, "Changing the admin-service port").
2. **Build the rig once**, in the rig's folder (`api-test` or `api-test-pms`):
   ```bash
   mvn -q package -DskipTests
   mvn -q dependency:build-classpath -Dmdep.outputFile=target/cp.txt
   ```
3. **Set the database password in the rig's config file, never on the command line.** Key `postgres-password` in the file of the table above (the build copy under `target/classes`, which the run reads; the committed `src/main/resources/config/*.properties` stays empty; `mvn package` resets it). Under Crewline: `crewline creds merge --from <values file> --into <rig>/target/classes/config/<file>` (values file outside the repository, one line: the key, `=`, the local password from `README.md`, "Database"); after the run `crewline creds restore --into <same file>`.
4. **Run the rig in the background** from the same folder, in bash (macOS, Linux, or Git Bash on Windows). Both rigs take the classpath from a Java `@argfile` (`target/cp.args`): each classpath (about 68,000 characters) is longer than the Windows command line allows (`Argument list too long` in Git Bash). Forward slashes only in the argfile: a backslash is an escape character there.
   - `env` passes the rig settings, because names such as `keycloak-external-url` cannot be set with normal shell syntax. Under Crewline pass each one as `crewline run ... --env <name>=<value>` instead (the record keeps the names only).
   - The first line picks the classpath separator: `:` on macOS and Linux, `;` on Windows.
   - Replace `<log>` with a log file path.

   Masterdata rig, from `api-test`:
   ```bash
   SEP=':'; [[ "$OS" == "Windows_NT" ]] && SEP=';'
   printf -- '-cp\n"%s"\n' "$(printf '%s' "target/classes${SEP}$(cat target/cp.txt)" | tr '\\' '/')" > target/cp.args
   MSYS2_ENV_CONV_EXCL='actuatorMasterDataEndpoint' \
   env 'keycloak-external-url=http://localhost:8083' 'db-server=localhost' 'db-port=5456' \
       'mosip_components_base_urls=' 'actuatorMasterDataEndpoint=/v1/admin/actuator/env' \
     java -Dmodules=masterdata -Denv.user=api-internal.local -Denv.endpoint=http://localhost:8083 \
       -Denv.testLevel=smokeAndRegression @target/cp.args \
       io.mosip.testrig.apirig.masterdata.testrunner.MosipTestRunner > <log> 2>&1 &
   ```
   Partner-management rig, from `api-test-pms`:
   ```bash
   SEP=':'; [[ "$OS" == "Windows_NT" ]] && SEP=';'
   printf -- '-cp\n"%s"\n' "$(printf '%s' "target/classes${SEP}$(cat target/cp.txt)" | tr '\\' '/')" > target/cp.args
   env 'keycloak-external-url=http://localhost:8083' 'db-server=localhost' 'db-port=5456' \
       'mosip_components_base_urls=' \
       'audit_url=jdbc:postgresql://localhost:5456/mosip_audit' \
       'partner_url=jdbc:postgresql://localhost:5456/mosip_ida' \
     java -Dmodules=partner -Denv.user=api-internal.local -Denv.endpoint=http://localhost:8083 \
       -Denv.testLevel=smokeAndRegression @target/cp.args \
       io.mosip.testrig.apirig.partner.testrunner.MosipTestRunner > <log> 2>&1 &
   ```
   Git Bash on Windows: with the plain `env … java` form keep `MSYS2_ENV_CONV_EXCL='actuatorMasterDataEndpoint'` in front (`env` hands the value to `java` as an environment variable; `MSYS2_ARG_CONV_EXCL` does not stop that rewrite). Under Crewline, where the value is a `crewline run --env actuatorMasterDataEndpoint=…` argument, put `MSYS2_ARG_CONV_EXCL='actuatorMasterDataEndpoint='` in front of `crewline run`. Without it Git Bash rewrites `/v1/admin/actuator/env` into a Windows path and the rig ends with 0 test cases.
   Wait for the process to exit (a full run takes a few minutes).
5. **Read the results:** the newest `testng-report/*-<lang>-*-full-report_T-…_P-…_S-…_F-…_I-…_KI-….html` per language; the counts are in the file name. Report a T/P/S/F/I/KI table per language and analyse only failed and skipped tests. Expected: 0 failures for both rigs (see "Do").
6. **Set the gateway back:** `./run-local-stack.sh gateway 8086`; restore the rig config file (`crewline creds restore`, or set `postgres-password` empty again).

### 6. Clean up

- Stop only the process you started (8096), or the app container you started (`app down`).
- Restore anything you changed temporarily: the gateway (`gateway 8086`), the rig config file (`crewline creds restore`).
- Leave the containers and the user's 8086 app running.

### Config-only changes

| Changed file | What to restart |
|---|---|
| `../admin-service/src/main/resources/application-local.properties` | `build`, your 8096 instance (step 3), then step 4 |
| `deps/keymanager/keymanager-local.properties` | `docker compose -f deps/docker-compose.yml restart keymanager`, wait for `healthy`, then step 4 |

## Do

- Read the folder's `README.md` before changing or refreshing it (`deps/mosip-config`, `deps/mosip-data`, `deps/keymanager`, `deps/wiremock`, `tools/jwt`): contents, rules, refresh steps, versions in use. Update the versions there after a refresh.
- Edit only this tree and admin-service's `application-local.properties`. Put local config in the service's own local file: `application-local.properties` (admin-service) or `keymanager-local.properties`.
- Change a value the config server serves in `application-local.properties`. Order for admin-service, highest first: `-D` and environment, `application-local.properties`, the config server's `*-default` files, `application.properties`. PMS applies this order to `pms.<key>` first, then to `<key>`.
- Users, clients and roles: edit `tools/jwt/tokens.properties`, then run `tokens`. Commit `keycloak-authmanager.json` only together with that change. A run that created a new key re-signs every token: restart admin-service.
- Keep the JWT issuer `http://localhost:8083/auth/realms/mosip`.
- WireMock stubs: put a stub in the file of the caller that sends the request; check priorities across all three mapping files first (catch-alls stay at 10); reload with POST `/__admin/mappings/reset`.
- Reset the database and the keystore only with `wipe` (both volumes in one step). Keep `keymanager-keys-init` as keymanager's dependency: it hands the keystore volume to uid 1001.
- Pin every image to a version. Keep the keymanager image tag and its `db_scripts` tag the same. The app image `admin-service:local` is built locally (`pull_policy: never`), never pulled; rebuild it with `up --app` or `app build` after `build`.
- Keep `run-local-stack.sh` and `run-local-stack.bat` in step: same commands, ports and checks. `.sh` stays LF, `.bat` CRLF (`.gitattributes`).
- The IDE keeps port 8086; a second instance uses 8096 (`run 8096`, `smoke 8096`); the app container uses 8098 (`up --app`, `smoke 8098`). Switch the rig gateway only with `gateway <port>|app` (all four stubs), and set it back with `gateway 8086` before committing.
- Keep the rig's database password in its config file (step 5.3), never on a command line or in a committed file.
- API test rigs: expect 0 failures for both (latest runs: masterdata eng 945/945, ara and fra 930 passed + 15 ignored by the rig's `MasterDataUtil` design; PMS 1955/1955). If `Admin_GetMachineHistory_allValid_smoke` or `MasterData_GetUserDetailsByIdAndEffDate_allValid_smoke` fails on a freshly wiped DB, it is a known effective-date timing race: investigate it; see `README.md`, "API test rig".

## Don't

- Edit the verbatim copies: `*-default` files (the partner management block in `admin-default` too, except to refresh it), `identity-mapping.json`, `applicanttype.mvel`, `deps/mosip-data/xlsx`, `deps/keymanager/db_scripts`. Refresh them by copying from the source repo.
- Add `-local` files to `deps/mosip-config/` (verbatim copies only): admin-service's and PMS's local values live in the app, keymanager's in `deps/keymanager/`, and `kernel-local` / `application-local` would apply to every service.
- Change `admin-services/db_scripts` to make the local stack work: they are the real DB scripts for every environment.
- Hand-edit `keycloak-authmanager.json`, or commit `keys/jwt-signing-key.pem`.
- Run `tokens` after a clone, `up`, `down` or `wipe`: the committed JSON already has the tokens.
- Remove one of the two volumes alone (`docker volume rm`), or run `down -v` unless you want a full reset.
- Use `latest` or `develop` image tags.
- Seed data or add stubs to make `Admin_GetMachineHistory_allValid_smoke` or `MasterData_GetUserDetailsByIdAndEffDate_allValid_smoke` pass on a fresh DB (known effective-date timing race): investigate instead.
- Run the app in Compose other than through the `app` profile (`up --app`), or add it to the default `up`.
- Change `application-local.properties` for the container: the container's addresses belong in its `JAVA_TOOL_OPTIONS` in `deps/docker-compose.yml`.
- Use `{cipher}` values, copy tokens or secrets from a real environment, or add the auth adapter to the keymanager container.

## Troubleshooting

Full steps for each row: `README.md`, "Troubleshooting". `wipe` deletes the database and the keys, so an agent asks the user before running it.

| Symptom | Cause | Fix |
|---|---|---|
| App: `Connection refused` on `localhost:51000` | `-Dspring.cloud.config.uri` missing | Add `-Dspring.cloud.config.uri=http://localhost:51200/config`, restart the app |
| App: `Could not resolve placeholder 'x'` | `x` missing from the local config | Add it to `application-local.properties`, restart the app (jar: `build` first) |
| App: `Partner management settings are missing from admin-default.properties: pms...` | Config server not reached, or the partner management block is missing keys | Check the config server and `-Dspring.cloud.config.uri`, then the block (`deps/mosip-config/README.md`), restart the app |
| App: `Hotlist settings are missing from admin-default.properties: ...` | Config server not reached, or the hotlist block is missing keys | As the row above, for the hotlist block; or run without hotlist (`-Dmosip.admin.module.hotlist.enabled=false`) |
| Rig: hotlist case 401 (other than `TC_Hotlist_NoRole_*` and `TC_Hotlist_AdminTokenOnHotlist_*`, which expect it) | The token's audience is not `mosip-hotlist-client` (`/v1/hotlist` accepts only `mosip.hotlist.auth.allowed-audiences`), or WireMock was not reloaded after `tokens` | Check the rig role (`hotlist`) and `tools/jwt/README.md`; reload WireMock |
| App: `No servers available for service: localhost` | `local` profile not active, so `spring.cloud.loadbalancer.enabled=false` is missing | Use `-Dspring.profiles.active=default,local`, restart the app |
| App: `Port 8086 was already in use` | Another instance is running | Stop it, or use `run 8096` |
| API returns 401 with a token | The app holds an old JWKS | Reload WireMock (`mappings/reset`), restart the app, get a new token |
| `tokens`: `AccessDeniedException: keys` | `keys/` not writable by you | `chown` `keys/` to your user, run `tokens` again |
| WireMock returns 404 | No stub for the call | Add one: `admin-services.json` (app calls) or `api-test-rig.json` (rig calls) |
| wiremock `exited`, `MappingFileException` | A mapping file is not valid JSON | Fix the file, `up` |
| `port is already allocated` | 5456, 51200, 8083, 8084, 8085, 8089 or 9191 (8098 with `--app`) used by another process or stack | Stop that process or container, `up` |
| `up --app`: `admin-service jar not found` | No jar built | `build`, then `up --app` |
| `up --app`: `admin_local_admin_service is unhealthy` | The app failed to start in the container | `logs admin-service`: first `Caused by`; a refused connection: check `status` and the `JAVA_TOOL_OPTIONS` addresses in `deps/docker-compose.yml` |
| Rig: 502 / connection errors on `/v1/...` from WireMock | Gateway points at an instance that is not running | `gateway 8086` (or `gateway app` with the container up) |
| Rig: `Argument list too long` (Git Bash) | Classpath passed inline with `-cp` | Use the `@target/cp.args` argfile (step 5.4) for both rigs |
| token-stub `/health` shows `"mode":"static"` | No `keys/jwt-signing-key.pem`, or not the key of the committed JWKS (fresh clone) | `tokens` (creates or reuses the key, re-signs), restart admin-service |
| audit-stub / websub-stub log `postgres error ... does not exist` | `mosip_audit` / `mosip_ida` missing (volume created before the stubs) | Apply `deps/stub-db/init-stub-dbs.sql` once (`deps/stub-db/README.md`), no wipe needed |
| postgres `exited` on the first `up` | `init.sql` or a `db_scripts` file failed | `logs postgres`, fix the file, then `wipe` (ask the user first) |
| config-server `unhealthy` | Slow start (Docker short of CPU or memory) | `up` again |
| `keymanager-bootstrap: ERROR: keymanager exited` | Value missing from `keymanager-local.properties`, or `mosip_keymgr` unreachable | Add the value or check postgres, restart keymanager |
| `keymanager-bootstrap: ERROR: {...KER-KMA...}` | Keystore and database out of step | `wipe` (ask the user first) |
| `keymanager-keys-init` did not complete, or keystore `Permission denied` | Keystore volume not owned by uid 1001 | Run `keymanager-keys-init`, restart keymanager |
| `keymanager-bootstrap: ERROR: KERNEL:SIGN certificate not available` | Keys created but cannot be read back | `wipe` (ask the user first) |
| `keymanager-bootstrap: ERROR: health timeout` | Docker short of CPU or memory, or config-server down | Check config-server and `docker stats`, restart keymanager |
| `smoke`: sample test data `[FAIL]` | The loader failed or did not run | Run the loader again (`docker compose -f deps/docker-compose.yml --profile seed run --rm masterdata-loader`); still failing: `wipe` (ask the user first) |
