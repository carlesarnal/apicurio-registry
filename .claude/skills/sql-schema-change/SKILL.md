---
name: sql-schema-change
description: Step-by-step recipe for changing the Apicurio Registry database schema or persisted data - new table, column, index or constraint, backfill/data migration, or a new persisted field that must flow through SQL, KafkaSQL, GitOps/KubernetesOps and export/import. Covers the four DDL dialects (H2, PostgreSQL, MySQL, SQL Server), numbered upgrades/ scripts, db-version, IDbUpgrader classes, and the tests that guard them. Use whenever a change touches *.ddl, db-version, upgrades/, upgrader/, SqlStatements, or adds a field to a storage DTO or *Entity - including "store X on the artifact", "add a column", "persist this new setting", MySQL non-ASCII/collation bugs, or a failing SqlSchemaConsistencyTest or db-upgrade PR validation.
---

# Changing the database schema

A schema change is the most expensive mistake to undo in this project: once a user's
database has run upgrade `N`, that script never runs again for them. So the bar is
"correct on all four dialects, idempotent, additive, and tested on an upgrade path" —
not "works on H2 in my test".

Read `.claude/rules/storage.md` (numbering rules) and `docs/dev/compatibility.md` §4
(additive-only policy) before starting. Paths below use
`R = app/src/main/resources/io/apicurio/registry/storage/impl/sql` and
`J = app/src/main/java/io/apicurio/registry/storage/impl/sql`.

## 1. Pick the version number

`R/db-version` holds the current version (a bare integer, e.g. `115`). Your change is
`N = current + 1`. If another merged PR already took `N`, rebase and move to the next
free number — **never** edit an upgrade script that is on `main`. Maintenance branches
(`3.x.y`) never get schema changes.

## 2. Edit five places for the schema itself

| File | What to do |
| --- | --- |
| `R/db-version` | Set to `N` |
| `R/h2.ddl`, `R/postgresql.ddl`, `R/mysql.ddl`, `R/mssql.ddl` | Apply the change to the **fresh-install** schema and change `INSERT INTO apicurio ... ('db_version', N)` |
| `R/upgrades/N/{h2,postgresql,mysql,mssql}.upgrade.ddl` | Bring an `N-1` database to `N`; end with `UPDATE apicurio SET propValue = N WHERE propName = 'db_version';` |

Fresh installs run only the base DDL; existing installs run only the upgrade scripts.
Both paths must end in the same schema — that is what the tests below compare.

Upgrade-script format (parsed by `J/DdlParser.java`): `--` comment lines, statements end
with `;`, a line ending in `(` or `'` continues the statement. Start with the header
`-- Upgrade Script from N-1 to N`. Copy the syntax of a recent script for the same kind
of change rather than inventing it — e.g. upgrade 109 added a column:
`ALTER TABLE versions ADD COLUMN versionSortKey VARCHAR(512);` on PostgreSQL/MySQL/H2,
`ALTER TABLE versions ADD versionSortKey NVARCHAR(512);` on SQL Server (no `COLUMN`).
Where existing scripts guard creation (`CREATE SEQUENCE IF NOT EXISTS`, SQL Server
`IF OBJECT_ID(N'x', N'SO') IS NULL ...`), do the same.

### Dialect differences that bite

| Concern | H2 / PostgreSQL | MySQL | SQL Server |
| --- | --- | --- | --- |
| Free text (names, labels, descriptions, principals) | `VARCHAR(n)` / `TEXT` | Table default is `ascii`; text columns need `CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci` (copy a neighbour). Missing it broke non-ASCII data (#11224, upgrade 114) | `NVARCHAR(n)` — `VARCHAR` loses non-ASCII |
| Booleans | `BOOLEAN` | `BOOLEAN` | `BIT NOT NULL DEFAULT 1` style |
| Primary keys | `ALTER TABLE ... ADD PRIMARY KEY` after create | In `mysql.ddl`, inline `PRIMARY KEY` in `CREATE TABLE` (servers with `sql_require_primary_key` reject a keyless table — error 3750) | follow the file |
| Upsert SQL | `ON CONFLICT ... DO UPDATE` (PG) | `ON DUPLICATE KEY UPDATE` | `MERGE INTO ... WHEN MATCHED ...` |
| Index key length | — | utf8mb4 indexes have a byte limit — keep indexed text columns short | 900-byte index key limit |

Keep changes **additive**: new columns nullable or with a default; no drops or renames
of columns older code reads; no "down" scripts.

## 3. Data migrations — `IDbUpgrader`

If existing rows need computing (backfill, re-hash, re-ordering), write a Java upgrader
rather than dialect-specific SQL gymnastics:

- Implement `J/IDbUpgrader` (`void upgrade(Handle dbHandle) throws Exception`) in `J/upgrader/`
  — model it on `VersionSortKeyUpgrader` or `AvroCanonicalHashUpgrader`.
- Invoke it from each dialect's script with a line `UPGRADER:io.apicurio.registry.storage.impl.sql.upgrader.MyUpgrader;`
  placed after the DDL that creates the column it fills. There is no registry; it is
  loaded reflectively, so it needs a public no-arg constructor.
- Page through large tables; never load everything into memory.

## 4. Make the data flow through every layer

A column nobody reads or writes is half a feature. For a new persisted field or entity:

1. **SQL statements** — add/alter queries in `J/SqlStatements.java` +
   `J/CommonSqlStatements.java`; override in `H2/PostgreSQL/MySQL/SQLServerSqlStatements`
   only where syntax differs. Execute them in the matching `J/repositories/Sql*Repository`,
   map rows in `J/mappers/*Mapper`.
2. **Storage API** — DTO in `storage/dto/` (Jackson-serializable: KafkaSQL journals it);
   new operations in `RegistryStorage`.
   Decorators that rebuild DTOs field by field with a builder (e.g.
   `FeatureLabelPreservingDecorator`, `CompatibilityGroupDecorator`) silently drop a new
   field unless you add it there too — grep `storage/decorator/` for the DTO's `builder()`.
3. **KafkaSQL** (writes only) — new `kafkasql/messages/<Op><argCount>Message` (Lombok,
   `dispatchTo(storage)`), register it in `kafkasql/serde/KafkaSqlMessageIndex`, override
   the write in `KafkaSqlRegistryStorage` (`submitter.submitMessage(...)` +
   `coordinator.waitForResponse(uuid)`). If an existing operation's arguments change, add a
   **new** numbered message class and keep the old one — journals on disk still contain it.
4. **Read-only paths** — new write methods must be rejected in
   `polling/sql/AbstractReadOnlyRegistryStorage`, `decorator/ReadOnlyRegistryStorageDecorator`
   and `decorator/ReadOnlyDelegatingStorage`.
5. **GitOps / KubernetesOps** — they load YAML into in-memory H2 (`polling/sql/BlueSqlStorage`),
   so `h2.ddl` must be right. If the data is user-declared, extend `polling/model/v0/*` and
   the import in `AbstractPollingDataSourceManager`; format changes follow ADR-0029.
6. **Export / import** — field on `utils/importexport/.../impexp/v3/*Entity`, the
   `export*`/`import*` SQL, the `*EntityMapper`, `SqlExportRepository`, and
   `storage/importing/v3/{AbstractDataImporter,SqlDataImporter}`. A new entity type also
   needs `EntityType`, `EntityReader`/`EntityWriter` switches, and the GitOps export
   (`GitOpsEntityCollector`, `GitOpsZipWriter`). Old export files must still import.

## 5. Tests that must exist and pass

| Test | Proves |
| --- | --- |
| `SqlSchemaConsistencyTest` | `db-version`, four `upgrades/N/` scripts and four base DDLs agree |
| An upgrade test like `PeersDdlUpgradeTest` | A real `N-1` H2 database (fixture DDL under test resources, e.g. `pre-peers-schema/h2.ddl`) upgrades to `N` and the data is usable |
| `AbstractRegistryStorageTest` additions | The behavior, run by every storage profile |
| `MysqlUnicodeTextTest` style | Non-ASCII values round-trip, if you added text columns |
| `*KafkaSqlTest` / a `KafkaSql*JournalTest` | New messages replay into the same state |
| `GitOpsSmokeTest`, `KubernetesOpsSmokeTest`, `ReadOnlyRegistryStorageTest` | Polling variants and read-only rejection |
| Upgrader test (like `AvroCanonicalHashUpgraderTest`) | The backfill computes correct values on existing rows |

Run per dialect (see `DEVELOPING.md`): `*PostgresqlTest`, `*MysqlTest` and `*MssqlTest`
classes use Testcontainers (`mysql:8`, etc.); `*MssqlTest` is skipped on macOS — say so
in your report rather than claiming SQL Server coverage.

```bash
./mvnw test -pl app -Dtest='SqlSchemaConsistencyTest,*DdlUpgradeTest' -Dlocal
./mvnw test -pl app -Dtest='MysqlStorageTest,PostgresqlStorageTest' -Dlocal
```

## 6. Docs and PR

- If upgrading users will notice (new behavior, long-running migration, changed data),
  add an entry to `docs/modules/ROOT/pages/getting-started/assembly-upgrading-to-<major>-<minor>.adoc`
  (see `.claude/rules/upgrade-impact.md`).
- PR validation (`.github/scripts/pr-validation.js`) blocks edits to existing upgrade
  scripts and schema changes on maintenance branches; only a maintainer can override
  with the `db-upgrade/change-approved` label.

## When a workflow stage loads this skill

Report-only stages check the five schema files agree, the upgrade is additive and
idempotent, each dialect's types handle non-ASCII, every layer in §4 that the change
needs was updated, and which dialects were actually exercised (with commands and
results). Schema and migration changes need **Focused** review under
`AGENT-VERIFICATION.md`; name the migration and ordering decisions a human should inspect.
