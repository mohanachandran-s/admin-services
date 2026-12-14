# pg-lite

`pg.js`: a minimal PostgreSQL client (wire protocol v3, trust / cleartext / md5 / SCRAM-SHA-256, extended query with
text parameters) for `../audit-stub` and `../websub-stub`, which run on plain `node:alpine` with no npm packages.
Mounted read-only at `/pglib`. Local only; never deploy. The former standalone PMS local stack's
`deps/pg-lite/pg.js` (git `2b8d1ad`), unchanged.
