---
id: dh-integration
owns: [integration/dh/]
entrypoints: [DhServerIdentity#snapshot, LodWorldIdentity#server / #captureClient / #existing, OwnedMigration#run / #close]
depends-on: [world-gen (WorldRuntime per-world state, WorldProviderPlanet planet levels)]
depended-by: [space (cell-store identity, level retirement), network-wire (PacketSlotDimSync), client-render (ServerView, ClientProxy), mixins-asm-coremod (the five Distant Horizons mixins)]
contracts: [C2, C6]
confidence: high
---

## Purpose

Stellurgy's port onto Distant Horizons (DH), the optional LOD mod: what a Stellurgy world is
CALLED inside DH's level wrappers, so a client's LOD cache follows the world that owns the data
rather than the dimension slot it happens to load on — and how DH's own V1→V2 data migration
retires its repository when a level retires. DH is a soft dependency (`compileOnly`,
`gradle/scripts/dependencies.gradle:125`); no class in this package links DH unless the mod is
loaded.

## Responsibility boundary

Owns: the identity value types and their saved data (`LodIdentity`, `LodSaveIdentity`,
`LodWorldIdentity`, `DhServerIdentity`) and the migration runner (`OwnedMigration`) — all of
`integration/dh/`. `LodIdentity` and `OwnedMigration` need neither registration nor bootstrap and
live in the mod's pure root (`src/pure/java`), same packages.

Does NOT own: the wire shape that carries the identity pair before JoinGame (C2 packet 21,
`network/PacketSlotDimSync`); the client's identity map and its atomic replacement
(`client/ServerView`); the persistence policy — which identity survives slot reuse, store deletion
and level retirement ([space](space/hyperspace-and-persistence.md), INV-SPC-25 / INV-SPC-27); the
mixin classes themselves (`mixin/MixinDh*`, C6's seam table rows).

## Key types

| class | role |
|-------|------|
| `LodIdentity` | immutable pair — logical key, native DH cache key, `dhServer` flag; `withoutDhServer` uses the logical key as the cache key |
| `LodSaveIdentity` | `WorldSavedData` holding one UUID per save and one per chunk-store incarnation; owns their NBT round-trip |
| `LodWorldIdentity` | the identity the actual `World` owns, captured once into `WorldRuntime`; derives the server logical key; refuses misuse loudly |
| `DhServerIdentity` | server-side snapshot: DH's native cache key when the mod is loaded, logical key only when not |
| `OwnedMigration` | a queued migration and its resource retire together, exactly once, however unloading races the executor |

## Mechanics

- **MECH-DH-01 — the identity pair.** Logical ownership and the native cache namespace travel as
  one immutable fact: `withoutDhServer(logicalKey)` sets cache key = logical key and `dhServer =
  false`; `withDhServer(logicalKey, nativeCacheKey)` keeps DH's key verbatim and flags the pair.
  No field is writable after construction. `LodIdentity.java:9-21`
- **MECH-DH-02 — save and incarnation UUIDs.** `LodSaveIdentity#getOrCreate` loads or mints a
  random UUID in the OVERWORLD's `MapStorage` under `stellurgy_lod_identity` (one per save);
  `#getOrCreateStore` does the same in the world's own per-world storage under
  `stellurgy_lod_store_identity` (one per chunk store, dying with the deleted store directory).
  Minting marks the data dirty; the UUID round-trips through the `identity` NBT string.
  `LodSaveIdentity.java:18-39`, NBT `:42-50`
- **MECH-DH-03 — the server logical key.** `LodWorldIdentity#server` resolves the world's save
  directory and chunk-save location, REFUSES a chunk store outside its own world save
  (`IllegalStateException`), and derives the key from the store path relative to the save plus the
  two UUIDs: `stellurgy_` + base64url(SHA-256 of `save/incarnation/relativeStore`) — a
  fixed-length, filename-portable string. `LodWorldIdentity.java:49-69`
- **MECH-DH-04 — world-owned capture.** The identity is captured ONCE into the actual World's
  `WorldRuntime` slot (`WorldRuntime.of`, `world/WorldRuntime.java:52`): `capture` stores the
  logical key, `captureClient` stores the pair and answers the cache key, `existing` reads back or
  refuses. Rebinding a dimension slot to another cell cannot retarget an already-loaded world —
  a new `World` gets a new capture. `LodWorldIdentity.java:28-47`
- **MECH-DH-05 — the native key under the soft dependency.** `DhServerIdentity#snapshot` asks DH's
  `ServerLevelWrapper#getKeyedLevelDimensionName` for the native cache key iff
  `Loader.isModLoaded("distanthorizons")`, else answers `withoutDhServer(logicalKey)`. The
  DH-touching call sits in the nested `Present` class, so nothing else in the package links DH.
  `DhServerIdentity.java:9-19`
- **MECH-DH-06 — migration ownership.** `OwnedMigration(migration, resource)` wraps both in a
  `FutureTask` whose body closes the resource in `finally`; `run()` executes it at most once
  (queued or already run); `close()` drains a queued job, waits out a running one, and rethrows a
  failed migration's cause as `IllegalStateException`. `OwnedMigration.java:10-47`

## State & persistence

| key / location | owner | notes |
|---|---|---|
| `stellurgy_lod_identity` (overworld `MapStorage`): `identity` UUID string | `LodSaveIdentity` | one per save; minted once, then read |
| `stellurgy_lod_store_identity` (per-world storage of each chunk store): `identity` UUID string | `LodSaveIdentity` | one per store incarnation; dies with the store directory |

The identity pair itself never persists: it is recomputed on load and carried on the wire (C2
packet 21). Which identity survives what is the space subsystem's law (INV-SPC-25).

## Invariants

- **INV-DH-01 [V][SYS]** A world's logical key is derived only from a chunk store that lies inside
  its own world save: a store outside it is refused with `IllegalStateException`, never
  relativized against a foreign root. `LodWorldIdentity.java:51-55`
  FOR: INV-SPC-25 — cache files must not become evidence of region data from another save.
- **INV-DH-02 [V][SYS]** A client world never answers a server-only identity, and a world with no
  captured identity never answers at all: both are `IllegalStateException`, never a default.
  `LodWorldIdentity.java:31-33`, `:43-45`
  FOR: INV-SPC-25 — no guessed identity replaces missing metadata.
- **INV-DH-03 [V][SYS]** No class in this package links a Distant Horizons class unless the mod is
  loaded: the only DH-touching call is inside `DhServerIdentity.Present`, reached behind
  `Loader.isModLoaded("distanthorizons")`. `DhServerIdentity.java:10-11`, `:14-19`
  FOR: the mod must load and run with DH absent — the dependency is `compileOnly`
  (`gradle/scripts/dependencies.gradle:125`).

The identity law (distinct cells never share a cache key; the native namespace is preserved) is
INV-SPC-25 and the retirement law (a migration and its repository retire together, exactly once,
failure reported) is INV-SPC-27, both in the space subsystem and pinned from this package's
classes — cited here, not restated.

## Failure modes & edge cases

- `close()` on a migration whose executor thread is mid-run waits for completion; an interrupted
  waiter is re-interrupted after the resource is released — retirement is not abandonable.
  `OwnedMigration.java:30-46`
- SHA-256 unavailability aborts key derivation loudly (`IllegalStateException`); the algorithm is
  a JVM-mandated presence. `LodWorldIdentity.java:63-68`
- DH's constructor can reach `close` without ever queueing a migration (its missing-executor
  branch still constructs the repository); the seam then retires the V1 provider directly
  (`mixin/MixinDhDataMigrator.java:31-39`).
- The five mixins are `@Pseudo` with `remap = false`: when DH is absent the whole mixin is
  skipped, so `require = 1` bites only a DH-present run whose DH reshaped the target
  (`mixins.stellurgy.json:12-14`, `:56-57`).

## Integration seams

- **Mixins (C6).** Five `@Pseudo` mixins weave this port into DH's own classes; the seam table
  rows in [C6](../30-contracts/C6-mixin-asm-at.md) name each target and injector.
- **Wire (C2 packet 21).** `PacketSlotDimSync#addLodIdentity` snapshots the pair server-side
  (`DhServerIdentity#snapshot` over `LodWorldIdentity#server`,
  `network/PacketSlotDimSync.java:80-84`); the client adopts the whole identity map atomically
  (`ServerView#adoptLodIdentities`, `network/PacketSlotDimSync.java:159`).
- **Client capture.** `ClientProxy#captureLodWorld` (WorldEvent.Load, LOWEST priority, client
  planet worlds) captures the pair from `ServerView` before DH's client wrappers answer
  (`client/ClientProxy.java:372-379`).
- **Probe.** `stellurgytest space load` replies with the loaded store's `lodIdentity`
  (`command/test/SpaceVerbs.java:3614-3617`).

## Config surface

None. No flag gates this subsystem: DH's own presence on the classpath is the only switch, and
absence degrades to the logical-key-only identity (MECH-DH-05), never to a refusal.

## Test coverage

| law | test |
|---|---|
| INV-SPC-25 (identity law) | `test/unit/LodWorldIdentityTest` — `#nativeNamespaceIsPreservedAndClientOnlyModeIsExplicit`, `#differentSavesAndLogicalStoresNeverShareAKey`, `#theSaveIdentityRoundTripsWithoutChanging` |
| INV-SPC-27 (retirement law) | `test/unit/OwnedMigrationTest` — `#queuedAndCompletedWorkRetireExactlyOnce`, `#failedWorkReleasesItsResourceAndReportsFailure` |
| real client handoff | `test/client/PlanetWorldOnTheClientGroupTest#lodCacheIdentityFollowsTheCellAcrossAReusedSlot` — the DH-key and database assertions run only when DH is on the harness classpath, declared by `stellurgy.test.dh.expected` (`build.gradle:881-882`); the harness classpath carries DH client runtime only for `enableClient` runs (`build.gradle:866`) |

INV-DH-01..03 are `[V]` from code read; no test pins them.

## Open questions

- Do the two migration mixins (`MixinDhDataMigrator`, `MixinDhFullDataProvider`) execute in any
  committed test run? No `src/test` file references DH's migrator classes, the retirement law is
  pinned at the `OwnedMigration` level only, and the DH-present client environment is not part of
  the baseline harness classpath.
