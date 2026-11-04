# Session revocation policy

## Behavior and API

- Access JWTs keep the configured lifetime (`JWT_EXPIRATION_MS`, default 60 minutes),
  with new `jti` and `tokenVersion` claims. The access cookie lifetime follows this
  configuration. Login and user-management response JSON remains unchanged.
- Auth reads the current user and durable denylist. Other services use the shared
  filter and a local cache keyed by a SHA-256 digest of the signed token, bounded
  to approximately 10,000 entries. Cache age is measured from the start of the
  authoritative read with a monotonic clock, including network/DB latency.
- Cache entries expire after 30 seconds without sliding renewal. Role/status
  changes increment the JPA optimistic `token_version` in the same transaction.
  Deleted users are invalid. Unlocking never restores previously issued tokens.
  Changes take effect within 30 seconds after commit for subsequent authentication
  checks. Already authenticated in-flight requests are not cancelled.
  Conflicting concurrent user updates use the existing 409 optimistic-lock error
  contract rather than losing a version increment.
- `POST /api/auth/logout` durably revokes the presented Bearer and access cookie
  tokens, clears the cookie, and keeps its existing response JSON. It is idempotent
  for revoked, expired or absent tokens. Expired denylist rows are removed on logout
  through the expiry index. Other sessions remain active.
- Frontend logout calls this endpoint before clearing its persisted login state.
  A server failure still clears browser state and displays an explicit warning that
  server revocation has not been confirmed. Axios sends credentials so the server
  can clear its HttpOnly cookie as well as revoke the Bearer token.
- Internal `POST /internal/auth/session-check` accepts `{ "token": "..." }` and
  returns `{ "active": true|false }`. It requires a signed, 10-second service proof
  in Authorization with the distinct `syncstock-session-check` audience and
  `session-check` purpose. User access tokens cannot authorize this endpoint;
  service proofs cannot authorize user endpoints. The gateway has no route for it.
- A failed authoritative lookup after cache expiry returns 503, never stale
  authorization. Revoked or legacy access tokens return 401 with the existing
  authentication error JSON. Services never connect to the auth database.

## Configuration and rollout

- Set `AUTH_SERVICE_URL` (or `services.auth.url`) on inventory, supplier, report and
  ai services to the reachable **internal** auth origin. Local default:
  `http://localhost:5001`. The four resource-service Dockerfiles set the runtime
  default to `http://auth-service:8080`; deployment environment overrides still
  take precedence. No `.env` or Compose changes are required for that default.
- All validators must share the existing JWT signing, issuer and audience
  configuration. The internal client uses its own HTTP builder and 2-second
  connect/read timeouts; it does not forward user credentials as service proof.
- Flyway V3 adds `users.token_version BIGINT NOT NULL DEFAULT 0` and an indexed
  `revoked_tokens` table (expiry as epoch milliseconds, independent of DB/JVM
  timezones) without rewriting users or password hashes. Existing
  schemas at V1/baseline or V2 receive the migration normally.
- Coordinate the upgrade of all auth and resource-service replicas. The policy
  applies once all replicas use the new filter; mixed old/new validators do not
  provide this guarantee. Existing JWTs lack the new revocation claims and require
  a fresh login. Existing accounts remain usable with their stored password.
- Resource-service cache misses cost one internal HTTP request and auth performs
  indexed user/denylist lookups. Cache hits require only local JWT/cache validation.
  Auth availability is required on cold/expired entries. No new dependency or
  external cache infrastructure is introduced.

## Password policy

- Registration and managed-user creation hash the exact input, including leading
  and trailing spaces. Login compares the exact input; no trim fallback, Unicode
  normalization or opportunistic hash rewrite is performed.
- New passwords retain the existing 8–100 UTF-16-unit length and upper/lower/digit
  requirements, with a maximum of 72 UTF-8 bytes to avoid BCrypt truncation.
  Frontend managed-user validation follows the same constraints. Login does not
  apply new-account complexity/length rules to legacy accounts.
- Accounts previously created through trimming continue to authenticate with the
  effective password that was originally hashed. Changing that password requires
  an explicit future password-change/reset operation.

## Specification updates and verification

- Update both duplicated copies of SPEC.md sections 2.1 and 2.3: revocation claims,
  30-second deadline, 401/503 behavior, internal proof endpoint, logout scope,
  cookie lifetime, password rules and legacy rollout. Document frontend credential
  sending and the distinction between browser logout and confirmed revocation.
- Regression tests cover HTTP auth with two independent caches, role/lock/delete/
  logout, unlock, service proof separation, expired cache failure/recovery,
  registration with surrounding spaces, legacy hashes and UTF-8 limits. MySQL
  tests cover the migration, atomic version updates and durable idempotent logout.
- Run module-scoped Maven `clean test`, then `clean verify -B` with Docker available.
  Run frontend Node regression tests, `npm ci`, and `npm run build`.
