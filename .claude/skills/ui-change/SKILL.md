---
name: ui-change
description: How to fix or extend the Apicurio Registry web console (ui/ - React 19 + PatternFly 6 ui-app, Angular ui-editors, Redoc ui-docs, Playwright e2e in ui/tests) - running it against a local registry, where code lives, which test to add, and the lint/test/build commands CI runs. Use for any change under ui/, any fix(ui)/feat(ui) issue, a UI bug report or screenshot, a console page/modal/drawer/form that misbehaves, feature flags or auth-gated buttons in the console, a "Build UI" or "ui-e2e-tests" CI failure, or when a REST API change must show up in the console.
---

# Changing the web console

The UI is a separate npm project — it is **not** part of the Maven reactor. A green
`./mvnw` build says nothing about it; you have to run the npm checks yourself.

## Map

| Path | What | Stack |
| --- | --- | --- |
| `ui/ui-app` | The console SPA — almost every fix lands here | React 19, PatternFly 6 (`@patternfly/react-core`), Vite, TypeScript, Vitest + Testing Library |
| `ui/ui-app/src/app/pages/` | Routed pages | |
| `ui/ui-app/src/app/components/` | Reusable components, modals, drawers | |
| `ui/ui-app/src/services/use*Service.ts` | API access + config, as hooks | |
| `ui/ui-app/src/utils/*.utils.ts` | Pure logic (put testable logic here) | |
| `ui/ui-editors` | Visual API editors | **Angular 18**, PatternFly 3 — different framework, no lint |
| `ui/ui-docs` | API docs viewer | React + Redoc, no tests |
| `ui/tests/specs/*.spec.ts` | End-to-end tests | Playwright (chromium) |
| `typescript-sdk/` | Kiota client the UI calls | Generated from `common/src/main/resources/META-INF/openapi.json` |

Path aliases in `ui-app`: `@app/*`, `@services/*`, `@utils/*`, `@models/*`. API models come
from `@apicurio/apicurio-registry-sdk/dist/generated-client/models`; the client is created by
`getRegistryClient(...)` in `src/utils/rest.utils.ts`.

## Run it locally

```bash
cd ui && npm install                 # also installs + builds the typescript-sdk
cd ui-app && ./init-dev.sh local     # writes config.js -> http://localhost:8080/apis/registry/v3
npm run dev                          # http://localhost:8888
```

Backend: `./mvnw quarkus:dev -pl app` or
`docker run -p 8080:8080 apicurio/apicurio-registry:latest-snapshot`. The app merges
`config.js` with `/system/uiConfig` from the backend (`SystemResourceImpl`), so feature
flags and auth settings can come from **either** place — check both when a button
"doesn't show up".

## Rules of the road

- **PatternFly 6 components first.** Use PF layout, `Modal`, `Drawer`, `Toolbar`,
  `EmptyState` etc. before custom CSS; match the props style of neighbouring components.
- **Monaco only through the wrappers** in `src/app/components/codeEditor/RegistryEditors.tsx`;
  ESLint blocks direct `monaco-editor` / `@patternfly/react-code-editor` imports elsewhere.
- **Feature flags** go through `FeaturesConfig` in `services/useConfigService.ts`
  (`featureReadOnly()`, `deleteArtifact`, `agents`, `mcpImport`, …). A new flag also needs
  its `REGISTRY_FEATURE_*` / env mapping in `ui/.docker-scripts/create-config.sh` and,
  if server-driven, the field in `/system/uiConfig`. Respect read-only mode.
- **Auth-gated UI** uses `IfAuth` (`components/auth/IfAuth.tsx`) and
  `utils/permissions.utils.ts`. Hiding a button is convenience, not security — the server
  must still reject the call (see the `security-review` skill).
- **API shape changes** start in `openapi.json` (see the `sdk-update` skill); then
  `cd ui && npm run build-sdk` and fix the TypeScript errors that appear.
- No i18n framework exists — plain strings are fine; keep wording consistent with nearby UI.

## Which test to add

Fixes almost always ship with a test, colocated with the code:

- **Logic / rendering / state bug** → Vitest test next to the file:
  `Foo.tsx` → `Foo.test.tsx`, `foo.utils.ts` → `foo.utils.test.ts`. If the logic is tangled
  in a component, extract it to a `*.utils.ts` and test that.
- **Layout, responsive, CSS, navigation, real-backend flows** → Playwright spec in
  `ui/tests/specs/` (see `overviewDrawer.spec.ts`, `masthead.spec.ts` for style). It runs
  against a registry on :8080 and the UI on :8888 (`REGISTRY_UI_URL`).

Assert what the user sees (text, enabled/disabled, the request payload sent), not that a
component "renders without crashing".

## Checks (what CI runs)

```bash
cd ui && npm run lint && npm run test && npm run build    # Build UI jobs; build also typechecks (tsc)
cd ui/tests && npm run lint                               # e2e lint
cd ui/tests && npx playwright install chromium && npm run test   # needs registry :8080 + UI :8888
```

`ui-app` has no separate typecheck script — `npm run build` (which runs `tsc`) is the
typecheck. The CI e2e job starts the backend with artifact/group deletion enabled; mirror
that if your spec deletes things.

## When a workflow stage loads this skill

During planning or report-only verification, name the test layer each criterion needs
(Vitest vs Playwright), check that flags/auth gates were handled in both config sources,
and report which npm checks actually ran. A screenshot or "looks right in dev" is weak
evidence on its own — say so if that is all there is.
