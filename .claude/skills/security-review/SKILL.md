---
name: security-review
description: Security review and implementation guide for Apicurio Registry - authentication (OIDC, basic, proxy-header, Kubernetes), role/owner/per-resource authorization (@Authorized, grants), secrets, TLS, and request-handling hazards (path normalization, path traversal, outbound URLs/SSRF, error leakage, caching that skips authz). Use whenever a change touches auth/, authz/, @Authorized, roles, grants, search or list endpoints that filter by permission, ETag/304 or caching, disabled-API matching, file paths or URLs taken from users or config, MCP/import fetching, secrets or TLS config - and for any review where "could this leak or bypass access?" is a fair question, even if the user never says "security".
allowed-tools: Read, Grep, Glob
---

# Security review

Most real security bugs in this codebase were **not** in the login flow. They were a
read path that forgot to apply authorization, a path matched before normalization,
or an error that leaked internals. Recent examples worth knowing:

| Fix | What went wrong |
| --- | --- |
| #11330 `DisabledApisMatcherService` | Disabled APIs matched the raw path, so `//apis/..` or `%2e` forms bypassed the block |
| #11251 `SqlAuthorizationFilter`, `GroupsResourceImpl`, `IdsResourceImpl` | A `304 Not Modified` was answered before checking access to referenced artifacts; non-ASCII rule names mis-matched on MySQL |
| #11282 `RegistryClientFacadeFactory` | Over-eager `..` rejection broke legitimate TLS store paths — validation must normalize, not string-match |
| #11323 MCP `ClientCredentialsStartupCheck` | Bad client credentials were only discovered at first call; fail fast at startup |

## The model you are protecting

- **Authentication** — strategies in `app/src/main/java/io/apicurio/registry/auth/`:
  `OidcAuthenticationStrategy`, basic/client-credentials, `ProxyHeaderAuthenticationMechanism`,
  `KubernetesAuthenticationStrategy`, all behind `AppAuthenticationMechanism`.
- **Authorization** — every REST operation carries `@Authorized(style=..., level=Read|Write|Admin)`,
  enforced by `AuthorizedInterceptor`. Layers: role-based (`RoleBasedAccessController`,
  roles `sr-admin` / `sr-developer` / `sr-readonly`, possibly mapped from tokens or
  storage), owner-based (`OwnerBasedAccessController`), admin override (`AdminOverride`),
  and per-resource grants (`authz/` module, ADR `adr/0005-per-resource-authorization.md`).
- **Paths that bypass the interceptor** must re-implement the same decision:
  `ReadAccessChecker` (kept equal to the interceptor by `AuthorizedInterceptorReadParityTest`),
  `ISearchAuthorizer` / `SqlAuthorizationFilter` for search and list results, and
  reference dereferencing.

## Checklist

Work through what the change touches; skip the rest.

1. **Every new endpoint has `@Authorized`** with the right style and level. Compare with a
   sibling operation on the same resource. Write operations need Write, not Read.
2. **Every read path filters.** Lists, searches, counts, `references`, `/ids/*` lookups,
   exports and MCP tools must not return what the caller cannot read — check totals and
   counts too, they leak existence. If you add logic to the interceptor, mirror it in
   `ReadAccessChecker` (the parity test will fail otherwise — good).
3. **Caching and conditional responses** (`ETag`, `If-None-Match`, `304`, cache headers,
   in-memory caches) decide access *before* answering. Never let a cache keyed only on
   resource identity serve one user's answer to another; `/.well-known` discovery must
   not be cached by intermediaries (#11254).
4. **Normalize before matching.** Paths, group/artifact IDs and URLs are compared after
   decoding and normalization (`//`, `/./`, `%2e`, case, trailing `/`). A deny-list
   matched against the raw string is a bypass.
5. **User- or config-supplied file paths** are resolved and normalized, then checked to be
   within the expected directory — do not reject on the substring `..`. Path parameters
   must not reach the filesystem unchecked.
6. **Outbound requests** (import from URL, MCP server import, webhooks, `ccompat`
   proxies, schema-resolver fetches) are restricted to the expected scheme/host, have
   connect and read timeouts, and do not forward the caller's credentials to third
   parties.
7. **No leakage in errors and logs.** API errors return the `ProblemDetails` shape with no
   stack trace, class name, SQL, username of another principal, or file path. Logs never
   contain tokens, passwords, `Authorization` headers or client secrets (check `toString()`
   of config/DTO classes and debug logging).
8. **Request size and input limits** on endpoints accepting user content (artifact
   bodies, labels, search terms) — and regexes that cannot be driven to catastrophic
   backtracking.
9. **Configuration defaults are safe and agree.** `@ConfigProperty(defaultValue=)`,
   `orElse()` activation logic and `@Info` text say the same thing; a security feature
   that is "enabled" in docs but off by default is a bug. Secrets come from config
   (env vars, or a mounted file via the `<property>.file` convention handled by
   `FileBasedSecretsInterceptor`) — never hard-coded or committed. TLS uses Quarkus
   properties (see `HttpSslConfigInterceptor`), not custom code.
10. **Dependencies** adding crypto, auth, parsing (XML/YAML) or deserialization get a
    second look (XXE, unsafe YAML, polymorphic Jackson typing).

## Tests that prove it

Auth tests live in `app/src/test/java/io/apicurio/registry/auth/` (e.g. `AuthTestLocalRoles`,
`AuthTestNoRoles`, `AuthTestAnonymousCredentials`, `CCompatAuthTest`) using Keycloak
testcontainers or local roles profiles. For every permission boundary changed, cover:

- the authorized caller succeeds and gets the expected body;
- the unauthorized caller gets **403** (or 401 when unauthenticated) — and a rejected
  mutation leaves stored state unchanged (read it back);
- list/search as a restricted caller returns only permitted items, with a matching count;
- edge cases the change makes relevant: anonymous, no roles, expired/invalid token,
  admin override, owner vs. non-owner, non-ASCII names, encoded/double-slash paths.

A test that only asserts "status is not 500" or that a call "does not throw" proves nothing
about access control.

## When a workflow stage loads this skill

Inside `plan-change`, `verify-change` or `challenge-change`, stay report-only. Permission
boundaries and security-sensitive configuration need **Focused** review under
`AGENT-VERIFICATION.md`. Report the checklist items that apply, the tests that actually
exercise each boundary (with commands and results), unverified paths, and the specific
access-control or default-value decisions a human should inspect. Never paste secrets or
tokens into the report.
