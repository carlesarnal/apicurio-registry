---
name: storage-variant-guide
description: How a storage change reaches every Apicurio Registry storage variant - SQL (PostgreSQL/MySQL/SQL Server/H2), KafkaSQL journal + replay, GitOps and KubernetesOps polling (read-only, in-memory H2), plus decorators, search index and export/import - and how to prove it on each. Use whenever a change adds or alters a RegistryStorage method, a storage DTO, a Sql*Repository, a KafkaSQL message, a decorator, polling/gitops/kubernetesops code, or fixes a bug that appears on only one storage kind ("works on postgres, fails on kafkasql"). For DDL/schema/upgrade-script work, also load sql-schema-change.
allowed-tools: Read, Grep, Glob
---

# Storage variants

Registry has one storage API and four ways to back it. A feature that works on the
default H2/PostgreSQL test profile can still lose writes on KafkaSQL, crash on GitOps, or
vanish from exports. The table shows why: each variant reaches SQL differently.

| Variant | Code (`app/.../storage/impl/`) | How it works | Typical way to break it |
| --- | --- | --- | --- |
| SQL | `sql/` (`AbstractSqlRegistryStorage`, `Sql*Repository`, `*SqlStatements`) | Canonical implementation; dialects differ in `H2/PostgreSQL/MySQL/SQLServerSqlStatements` | Dialect-specific SQL, non-ASCII text on MySQL/SQL Server, schema drift |
| KafkaSQL | `kafkasql/` | Writes are journaled as messages to Kafka and **replayed** into a local SQL store by `KafkaSqlSink`; reads go to that store | New write not journaled (works on one node, lost on restart/other nodes); non-deterministic values (timestamps, IDs, random) generated at replay time; changed message signature breaking old journals |
| GitOps | `gitops/` + `polling/` | Read-only; YAML from git loaded into in-memory H2 (blue/green swap) | New write method not rejected; data model not loadable from YAML; `h2.ddl` wrong |
| KubernetesOps | `kubernetesops/` + `polling/` | Same as GitOps, source is ConfigMaps | Same as GitOps |

Cross-cutting layers in `storage/decorator/` wrap every variant: read-only
(`ReadOnlyRegistryStorageDecorator`, `ReadOnlyDelegatingStorage`), metrics, content cache,
search indexing (`SearchIndexEventDecorator`, `ElasticsearchSearchDecorator`), feature
labels. Storage events (`StorageEvent`) fire on writes.

## Adding or changing an operation

1. **Interface + DTO** — `RegistryStorage` method; DTO in `storage/dto/` that Jackson can
   serialize (no-arg constructor/Lombok builder like its neighbours).
2. **SQL** — implement in the SQL storage/repository; if the schema changes, follow the
   `sql-schema-change` skill.
3. **KafkaSQL** (writes) — message class `kafkasql/messages/<Op><argCount>Message`,
   registered in `kafkasql/serde/KafkaSqlMessageIndex`, overridden in
   `KafkaSqlRegistryStorage` to submit + `coordinator.waitForResponse(...)`. Compute
   timestamps/IDs **before** submitting so every replica replays the same value. Never
   change an existing message's fields — add `<Op><n+1>Message` and keep the old one.
4. **Read-only paths** — reject new writes in `polling/sql/AbstractReadOnlyRegistryStorage`
   and the read-only decorators. If GitOps/KubernetesOps users should be able to declare
   the data, extend `polling/model/v0/*` and the import in `AbstractPollingDataSourceManager`
   (format versioning: ADR-0029).
5. **Decorators** — anything that must happen for every variant (metrics, cache
   invalidation, search reindex, events) goes in a decorator, not in one implementation.
   Check whether existing caches/indexes need invalidating on your new write.
   When you add a field to a DTO, grep `storage/decorator/` for that DTO's `builder()`:
   decorators such as `FeatureLabelPreservingDecorator` copy DTOs field by field and drop
   anything they don't name.
6. **Export/import** — if the data should survive backup/restore or migration, it needs an
   `*Entity` in `utils/importexport`, export/import SQL and the importers (details in
   `sql-schema-change` §4.6).

## Proving it per variant

A pass on one variant says nothing about the others; report coverage per variant.

| Variant | Where tests go / what runs them |
| --- | --- |
| Shared behavior | Add to `AbstractRegistryStorageTest` (runs under each storage profile) or a REST test in `noprofile/` |
| PostgreSQL / MySQL / SQL Server | `*PostgresqlTest`, `*MysqlTest`, `*MssqlTest` (Testcontainers; MSSQL skipped on macOS) |
| KafkaSQL | `*KafkaSqlTest` classes, a `KafkaSql*JournalTest` that replays your new messages, CI `app-kafkasql` shard |
| GitOps / KubernetesOps | `GitOpsSmokeTest`, `KubernetesOpsSmokeTest`, `ReadOnlyRegistryStorageTest`, YAML fixtures under test resources |

Assert persisted state (read it back, ideally through a fresh store or after replay), and
failure behavior (rejected write leaves state unchanged, conflicting write gets the right
exception) — not just a non-null return. For KafkaSQL, eventual consistency means waiting
on the condition (Awaitility), not `Thread.sleep`.

Supported test commands and profiles are in `DEVELOPING.md` (storage table near the top).

## When a workflow stage loads this skill

Report-only stages map each criterion to the variants it affects and list, per variant,
the exact command and result — or "not run" with the reason. Storage semantics and
migrations need **Focused** review under `AGENT-VERIFICATION.md`; flag journal
compatibility, replay determinism, transaction and ordering decisions for a human.
