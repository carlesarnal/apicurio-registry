---
name: sdk-update
description: How to change the Registry REST API contract and keep the server, Java/Go/Python/TypeScript SDKs, CLI and UI in step. The API is design-first - openapi.json is hand-edited and code is generated from it. Use whenever a change adds, removes or renames an endpoint, parameter, request/response field, enum value or status code under /apis/registry/v2 or v3, edits common/src/main/resources/META-INF/openapi*.json, touches rest/v3/impl, or a CI "Go SDK Freshness" or Spectral/OpenAPI check fails - even if the user only says "add a field to the response".
---

# Changing the REST API contract

Apicurio Registry's v2/v3 APIs are **design-first**. The OpenAPI document is the
source of truth; Java interfaces, beans and every SDK are generated from it. Editing
generated Java (or adding a field only to `*ResourceImpl`) without editing the spec
compiles nowhere or silently diverges from the SDKs, so always start at the spec.

## Where things live

| Piece | Path | How it is produced |
| --- | --- | --- |
| v3 spec (source of truth) | `common/src/main/resources/META-INF/openapi.json` | Hand-edited |
| v2 spec (legacy, frozen-ish) | `common/src/main/resources/META-INF/openapi-v2.json` | Hand-edited; avoid changes unless fixing v2 |
| Server interfaces + beans | `io.apicurio.registry.rest.v3` / `.v2` in `common/target/generated-sources` | `apicurio-codegen-maven-plugin` in `common/pom.xml`, at build time |
| Server implementation | `app/src/main/java/io/apicurio/registry/rest/v3/impl/*ResourceImpl.java` | Hand-written; implements the generated interfaces |
| Java SDK | `java-sdk/client` (v3), `java-sdk/client-v2` | `kiota-maven-plugin`, at build time — not committed |
| Go SDK | `go-sdk/pkg/registryclient-v2`, `registryclient-v3` | `cd go-sdk && make generate format` — **committed**, checked by CI |
| Python SDK | `python-sdk/apicurioregistrysdk/client` | `cd python-sdk && make generate` (Kiota) — gitignored |
| TypeScript SDK | `typescript-sdk/lib/generated-client` | `npm run generate-sources` — gitignored; the UI consumes this package |
| Served copy of v2 spec | `app/src/main/resources-unfiltered/META-INF/resources/api-specifications/...` | Copied by the `update-openapi.yaml` workflow after merge; do not hand-sync |

## Procedure

1. **Edit the spec.** Change `openapi.json` (paths, `components/schemas`,
   parameters, responses). Reuse existing schemas rather than near-duplicates; give
   new properties a `description`. Declare every status code the operation can
   really return — including `401`/`403` from auth and error codes mapped by
   `HttpStatusCodeMap` — with the `ProblemDetails`/`Error` schema the server
   actually produces (see `.claude/rules/api-conventions.md`).
2. **Regenerate the server side.** `./mvnw install -pl common -DskipTests` then
   compile `app`; the compiler now tells you which `*ResourceImpl` methods changed
   signature. Implement them; map storage DTOs → API beans in the existing
   converter/util classes (`V3ApiUtil` and friends) rather than inline.
3. **Regenerate the Go SDK and commit it.** `cd go-sdk && make generate format`
   (needs Go ≥ 1.25; on macOS `generate.sh` uses `gsed`). CI job *Go SDK Freshness*
   runs the same command and fails the PR on any diff in `go-sdk/pkg/`, so a spec
   change without this commit is a guaranteed red build.
4. **Build the other SDKs** to catch generation errors:
   `./mvnw install -pl java-sdk/client -am -DskipTests` for Java;
   `cd typescript-sdk && npm ci && npm run generate-sources && npm run build`;
   `cd python-sdk && make install` (optional unless Python is in scope).
5. **Update hand-written consumers** that break or need the new capability:
   `cli/`, `ui/` (via the TypeScript SDK), `mcp/`, `serdes`/`schema-resolver`
   clients, `examples/sdk`, and integration tests in `integration-tests/`.
6. **Lint the spec** like CI does (`validate-openapi.yaml`):
   ```bash
   echo 'extends: "@rhoas/spectral-ruleset"' > .spectral.yaml && npm i --no-save @rhoas/spectral-ruleset \
     && npx rhoasapi lint common/src/main/resources/META-INF/openapi.json; rm -f .spectral.yaml
   ```
7. **Test through the API**, not only the impl: add/extend a REST test in
   `app/src/test/java/io/apicurio/registry/noprofile/rest/v3/` (or the closest
   existing `*Test` for that resource) that asserts the new field/status **and the
   error body shape**, and, where clients matter, an SDK-level assertion.

## Compatibility rules

Existing clients are pinned to old SDK versions, so the wire contract must stay
backward compatible within a major version:

- New request fields: optional, with server-side defaults. New response fields: fine
  (clients ignore unknown fields) — but check Go/TS enum handling for new enum values.
- Never rename or remove a field, parameter, path or enum value in v3; deprecate
  (`deprecated: true` + description) and keep serving it.
- Changing a status code or error shape is a breaking change for clients that branch
  on it — treat it like a removal.
- v2 (`/apis/registry/v2`) and `ccompat` are compatibility surfaces; a v3 behavior
  change often needs a matching decision there (see how #11319 aligned v2 with v3).

## When a workflow stage loads this skill

During `plan-change`, `verify-change` or `challenge-change`, stay report-only: inspect
whether the steps above were done, without regenerating SDKs or editing files.
Public API compatibility changes need **Focused** review under `AGENT-VERIFICATION.md`.
Report, with exact commands and results:

- spec diff vs. impl diff (is every changed operation in both?);
- Go SDK freshness (`make generate format` then `git diff --exit-code go-sdk/pkg/`, in a
  scratch worktree if you must not touch the working tree);
- request/response **and error** assertions that exercise the change;
- which SDKs/consumers were actually built or run, and which were not.

Generation or compilation alone does not prove runtime compatibility — mark such
checks as "compiled only".
