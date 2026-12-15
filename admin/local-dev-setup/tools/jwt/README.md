# Local JWT generator

Static RS256 tokens for the local WireMock IAM. There is no Keycloak in the local stack. The app validates tokens offline against the JWKS that WireMock serves.

## Run

From `local-dev-setup/`, JDK 21, no build step:

```bash
java tools/jwt/GenerateTokens.java              # reuse keys/jwt-signing-key.pem (created if missing)
java tools/jwt/GenerateTokens.java --new-key    # rotate the signing key first
```

`./run-local-stack.sh tokens` runs the first command and reloads WireMock.

| Input / output | Purpose |
|---|---|
| `tools/jwt/tokens.properties` | Token list: type, clientId, username, match (`exact` / `runcontext`), roles. Also issuer, kid and validity (100 years). |
| `keys/jwt-signing-key.pem` | RSA private key (PKCS#8). Created on the first run on each machine. For local use only; gitignored, never committed. |
| `deps/wiremock/mappings/keycloak-authmanager.json` | Generated WireMock stubs: the JWKS (public key) and the signed tokens. Committed. Do not edit by hand. Hand-written stubs go in other mapping files. |
| `deps/token-stub/users.json`, `clients.json`, `roles.json` | Generated data for token-stub: issuer, kid, public key; `type=user` entries (`match=exact` by name, `match=runcontext` as suffix rules) and `type=client` entries with roles and pre-signed token; `keycloak.realm.roles`. Committed. Do not edit by hand. |

## What is committed

Only `keycloak-authmanager.json` is committed; the signing key is not. The stack needs only the JSON: WireMock serves the public key and the tokens from it, so a fresh clone works without the key. The key is needed only to sign tokens again.

On a machine without the key, the first run creates a new key and re-signs every token, so the whole `keycloak-authmanager.json` changes, including the JWKS. That is expected.

## When to run `tokens`

| Situation | Run `tokens`? | Then |
|---|---|---|
| Fresh clone, `up`, `down`, `wipe`, IDE restart | No | The committed `keycloak-authmanager.json` already holds the tokens |
| You added or changed a user, client or role in `tokens.properties` | Yes | Restart admin-service if the run created a new key. Commit `tokens.properties` and `keycloak-authmanager.json`, never the key |
| You changed `issuer`, `kid` or `validity.years` in `tokens.properties` | Yes | As above |
| WireMock login returns 404 for a user or client | Only after adding it to `tokens.properties` | As above |
| You pulled a changed `keycloak-authmanager.json` | No | Reload WireMock (`curl -X POST http://localhost:8083/__admin/mappings/reset`) and restart admin-service, which keeps the old JWKS until restarted |
| You ran it without changing `tokens.properties` | (already done) | Nothing to commit: `git checkout -- deps/wiremock/mappings/keycloak-authmanager.json`, then reload WireMock |

## What the stubs serve

| Endpoint | Matched on | Returns |
|---|---|---|
| `GET /auth/realms/*/protocol/openid-connect/certs` | | JWKS (public key, `kid` from the properties) |
| `POST /v1/authmanager/authenticate/clientidsecretkey` | `clientId` in the body equals the client id | client token (header, cookie, body) |
| `POST /auth/realms/*/protocol/openid-connect/token` | form `username` is the user (password grant), priority 1 | user token (`access_token`) |
| `POST /auth/realms/*/protocol/openid-connect/token` | form `client_id` equals the client id, priority 3 | client token (`access_token`) |
| `POST /auth/realms/*/protocol/openid-connect/token` | HTTP Basic `Authorization` header for the client (Keycloak admin client), priority 4 | client token (`access_token`) |
| `POST /v1/authmanager/authenticate/internal/useridPwd`, `.../useridPwd` | `request.userName` | user token (header, cookie, body) |

A user with `match=runcontext` is also matched with the API test rig's per-run prefix (see "API test rig users"). An unknown user on authmanager, or an unknown client, gets WireMock's 404, so a missing token shows up straight away. A password grant for an unknown user with a known `client_id` gets the client's token.

## Add a role or user

1. Add a `token.<name>.*` block to `tokens.properties` (`type`, `clientId`, `username`, `roles`; for an API test rig user also `match=runcontext`).
2. Run `./run-local-stack.sh tokens`. It regenerates `keycloak-authmanager.json` and reloads WireMock.
3. Restart admin-service if the run created a new key.
4. Commit `tokens.properties` and `keycloak-authmanager.json`.

Rerunning re-signs every token with a new `iat`/`exp`. Old tokens stay valid while the signing key is unchanged. After a new key (`--new-key`, or the first run on a machine without the key), old tokens never validate again. New tokens validate only after admin-service is restarted, because it keeps the old JWKS (the `kid` does not change).

## Get a token

The tokens live only in the generated mapping. Get one from the running WireMock, the same way the API test rig does:

```bash
curl -s -X POST localhost:8083/v1/authmanager/authenticate/internal/useridPwd \
  -H 'Content-Type: application/json' -d '{"request":{"userName":"globaladmin"}}'
```

Send it as `Cookie: Authorization=<jwt>`.

## Expiry

The `exp` claim is set to `validity.years` (100). That claim is what the app checks. The `expires_in` / `expiryTime` fields in the stub responses are capped at 2147483647 s (about 68 years) so that clients reading them as an `int` don't overflow.

## Permission errors on the signing key

The generator writes `keys/jwt-signing-key.pem` on the host as your user. Errors come from the `keys/` folder or the file not being writable by you.

| Symptom | Cause | Steps to fix |
|---|---|---|
| `tokens` fails with `java.nio.file.AccessDeniedException: keys` or `keys/jwt-signing-key.pem` | Linux / macOS: `keys/` or the file belongs to another user (for example created with `sudo`). Windows: the file is read-only or open in another program | 1. Linux / macOS: `ls -ld keys keys/jwt-signing-key.pem` to see the owner.<br>2. Linux / macOS: `sudo chown "$(id -u):$(id -g)" keys` (and `keys/jwt-signing-key.pem` if it exists).<br>3. Windows: close any program that has the file open, then `attrib -r keys\jwt-signing-key.pem`.<br>4. Run `./run-local-stack.sh tokens` again |
| `rm keys/jwt-signing-key.pem`: `Permission denied` | Same as above: `keys/` is not writable by you | 1. Do not delete the key to rotate it; run `java tools/jwt/GenerateTokens.java --new-key`, which overwrites it.<br>2. If that also fails: fix the owner as in the row above, then retry |

The key is local only. Losing or deleting it breaks nothing: the next `tokens` run creates a new one (see "What is committed").

## Current tokens

| Name | Type | Used by |
|---|---|---|
| `admin-client` | client `mosip-admin-client` | the app's self-token for keymanager, audit, WebSub and other outbound calls |
| `masterdata-220005` | user | api-test role `admin` (`<module>-<admin_userName>`) |
| `globaladmin` | user | api-test role `globalAdmin` (`admin_zone_userName`) |
| `testrig-client` | client `mosip-testrig-client` | API test rig's Keycloak admin client (user search / create, stubbed in `api-test-rig.json`) |
| `pms-client` | client `mosip-pms-client` | the partner-management module's self-token; also any password grant on `mosip-pms-client` for a user not listed here |
| `pms-testrig-client`, `partner-client` | client `mosip_testrig_client` (underscore, not admin's `mosip-testrig-client`), `mosip-partner-client` | the former standalone PMS token stub's other two clients (`clients.json`), kept for parity: roles `PARTNER_ADMIN` / `PARTNER` exactly as there |
| `keycloak-admin-cli` | client `admin-cli` | the partner-management module's Keycloak admin API client |
| `resident-client`, `regproc-client` | client `mosip-resident-client`, `mosip-regproc-client` | partner-management API test rig roles `resident` / `regproc` (client_credentials); roles as the former standalone PMS token stub's `clients.json` |
| `partner-admin`, `ftm-provider` | user | partner-management golden replay (allowed / 403 token) |
| `rig-pms-<id>` | user `pms-<id>`, `match=runcontext` | partner-management API test rig (`api-test-pms`), one per rig user, roles from the rig's `roles.<id>` |
| `hotlist-client` | client `mosip-hotlist-client` | the hotlist module (`/v1/hotlist`): role `HOTLIST_ADMIN`, aud/azp `mosip-hotlist-client`, the one value of `mosip.hotlist.auth.allowed-audiences` in `deps/mosip-config/admin-default.properties`. Masterdata rig role `hotlist` (client credentials; the stubs match the client id only) |
| `hotlist-norole` | user `111998` (exact name), client `mosip-pms-client` | masterdata rig role `policytest` (`policytest_userName`), used only by the hotlist cases `TC_Hotlist_NoRole_01..04`. apitest-commons 1.6.0 `getAuthForPolicytest` logs in with the PMS client id, so a real cluster gives this user a `mosip-pms-client` token; the stub matches that. `mosip-pms-client` is not in `mosip.hotlist.auth.allowed-audiences`, so the audience guard answers `KER-ATH-401` with HTTP 401 before any role check (no `HOTLIST_ADMIN` either). Not the partner-management rig's run-prefixed `pms-111998` |

## API test rig users

The rigs build their login names with a random per-run prefix (`runContext`, apitest-commons `GlobalMethods.getRunContext()`: 3 lowercase hex characters and `_`, new on every run, cannot be pinned):

| Rig | Login | Rig role -> user |
|---|---|---|
| masterdata (`api-test`, commons 1.6.0) | authmanager `internal/useridPwd`, `userName` = `<runContext>masterdata-220005` (`MosipTestRunner.java:151`, `KernelAuthentication.getAuthForAdmin`) | `admin` -> `masterdata-220005`; `globalAdmin` -> `globaladmin` (exact); `hotlist` -> client `mosip-hotlist-client` (client credentials); `policytest` -> `111998` (exact, authmanager `internal/useridPwd`) |
| partner-management (`api-test-pms`, commons 1.8.0) | Keycloak password grant, form `username` = `<runContext>pms-<id>` (`KernelAuthentication.getAuthTokenFromKeyCloakPassword`) | `partneradmin` -> `pms-111777`, `partner` -> `pms-111997`, `partnerauth` -> `pms-111999`, `partnerauthexternal` -> `pms-111666`, `partnerdevice` / `withoutpartner` -> `pms-111998`, `partnerdevicenew` -> `pms-111994`, `partnerftm` -> `pms-111888`, `withoutpolicymanager` -> `pms-111887`, `admin` -> `pms-220005` (client `mosip-admin-client`), `globaladmin` -> `globaladmin` (exact) |

Roles: `roles.<id>` in the rig's module properties (`api-test-pms` `config/pms.properties`), else in apitest-commons `config/Kernel.properties`, plus the realm's default roles.

Logins of `match=runcontext` users are not answered from a pre-signed token: their stubs (`iam-oidc-password-<name>`, `iam-user[-internal]-<name>`) proxy to token-stub (`deps/token-stub`, the former standalone PMS local stack's token stub), which matches the login by suffix and signs a token per login with the same key, issuer and kid, the user's roles from this file, and `preferred_username` = the exact login name, run prefix included (`2e1_pms-111999`), as a real Keycloak. token-stub reads `deps/token-stub/users.json`, `clients.json` and `roles.json`, generated by this tool, so this file stays the only list of users, clients and roles. Without a key that matches the JWKS (fresh clone) token-stub returns the pre-signed token (name without the prefix) and its `/health` shows `"mode":"static"`; run `tokens` once to fix that. Partner users the rig creates at run time (new partner ids) are not listed and get the `mosip-pms-client` token.
