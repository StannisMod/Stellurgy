# util-core / XML config loaders

Parent: [00-overview.md](./00-overview.md) · Files: `XMLPlanetLoader.java` (1315),
`PlanetFileFormat.java` (1139), `PlanetDeclaration.java` (193), `XMLOreLoader.java` (328),
`XMLAsteroidLoader.java` (235), `OreGenProperties.java` (94, in the
boot-independent root — it is the ore half a `PlanetTypePreset` holds, so it lives where the
type table does), `Asteroid.java` (141), `SpawnListEntryNBT.java` (50)

Boot-time parsers that turn the mod's XML/DOM config files into in-memory data objects:
the galaxy/planet tree, per-atmosphere ore tables, and asteroid-field definitions. All
three loaders share a `loadFile(File)→boolean` + DOM-walk + `loadPropertyFile()`/
`readAllPlanets()` shape; each attribute is parsed defensively (bad number ⇒ warn + skip
node, never abort the whole file).

## Key types

| type | role |
|------|------|
| `XMLPlanetLoader` | reads `planetDefs.xml` — `PlanetFileFormat` parses, it applies — → `DimensionPropertyCoupling{stars,dims}`; also `writeXML` for round-tripping |
| `PlanetFileFormat` | the planetDefs.xml format law: element vocabulary, every reader, every writer; its parse resolves no registry |
| `PlanetDeclaration` | one `<planet>` as the file states it — values, raw-text refusal points, moons — parse's answer to the loader's applier |
| `XMLOreLoader` | parses ore config → ordered `List<SingleEntry<HashedBlockPosition(pressure,temp,0), OreGenProperties>>` |
| `XMLAsteroidLoader` | parses asteroid config → `List<Asteroid>` |
| `OreGenProperties` | list of `OreEntry(state,minH,maxH,clumpSize,chancePerChunk)` + static `[pressure][temp]` lookup grid |
| `Asteroid` | one asteroid-field def; `getHarvest(seed,uncertainty)` seeds RNG → weighted ore yield |
| `SpawnListEntryNBT` | vanilla `SpawnListEntry` + optional NBT applied on `newInstance` |

## Mechanics

- **MECH-XML-01 — planet load entrypoint.** `loadPlanetsOrThrow(File, DimensionManager into)` =
  `loadFile` then `readAllPlanets(into)`; a structural failure (unparseable XML, missing `<galaxy>`
  root) throws `RuntimeException` (→ Forge crash report) rather than killing the JVM.
  `XMLPlanetLoader.java:1301-1312, 1200-1203`. `into` is the galaxy the file is read FOR — it allocates unstated ids
  and keeps the `isKnown` bodies; the loader reaches no running server's galaxy, and production passes
  the server's own manager (`DimensionManager.java:1013`). [V] The read path asks
  `DimensionManager.getInstance()` at one point: linking a moon to its parent resolves the parent's
  star through the side's manager (`DimensionProperties.java:532-533` via `:834`), so a moon-carrying
  file needs that side's manager to exist — without one the link throws and the per-planet guard
  skips the whole parent as malformed. Every other step of a read needs no running server.
- **MECH-XML-02 — per-planet fault isolation.** `readAllPlanets` walks `<galaxy>`→
  `<star>`→(`<planet>`|nested `<star>` substar); each planet's parse and apply are wrapped in
  try/catch so one malformed `<planet>` (e.g. an ore from an uninstalled mod) is
  logged-and-skipped, not fatal. `XMLPlanetLoader.java:1263-1269`.
- **MECH-XML-03 — dim-id allocation** (contract: [C29](../../30-contracts/C29-dimension-ids.md)
  DIMID-2/3). Before any body is read, `readAllPlanets` collects every `DIMID` a `<planet>`
  states, at any depth (`claimStatedDims`, `XMLPlanetLoader.java:565`, called `:1211`). A body
  that states an id takes it; only a body that states none is allocated one
  (`XMLPlanetLoader.java:621`), by `allocateUnstatedDim` (`:588`): `getNextFreeDim(offset)`,
  stepped past every stated id and every id this parse already gave out. `offset` is still seeded
  from the `dimOffset` of the galaxy read into (`XMLPlanetLoader.java:1209`) and advanced per body, so ids stay contiguous where nothing is
  stated in between. [V] No body is allocated at parse time before the
  file's later `DIMID`s are known.
- **MECH-XML-04 — ore-table keying.** `XMLOreLoader.loadPropertyFile` requires root
  `<oreconfig>`; each `<oreGen>` must declare at least one of `pressure`/`temp` (clamped
  to `AtmosphereTypes`/`Temps` ranges); emits a `SingleEntry` keyed by
  `(pressure, temp)` with `-1` meaning wildcard. Order MUST be preserved (LinkedList).
  `XMLOreLoader.java:247-327`.
- **MECH-XML-05 — ore entry parse.** `loadOre` reads `block`(required)/`meta`/`minHeight`
  /`maxHeight`/`clumpSize`/`chancePerChunk`; heights clamped (`minHeight` into [1,255], `maxHeight`
  into [min,255], clump/chance into [1,255]); unknown block name ⇒ warn+skip; returns
  null if no valid entries. `XMLOreLoader.java:33-148`.
- **MECH-XML-06 — asteroid harvest RNG.** `Asteroid.getHarvest(seed,uncertainty)` builds a
  `Random` of its own from `seed` (`Asteroid.java:68`), rolls mass (± `massVariability`), ore count
  (`richness`± `richnessVariability`), then distributes `numOres` across `itemStacks` by
  normalised `stackProbabilities`; deterministic for a given seed. `Asteroid.java:61-132`.
- **MECH-XML-07 — spawn-entry NBT overlay.** `SpawnListEntryNBT.newInstance` builds the
  vanilla entity, merges the parsed NBT tag over its written NBT, re-reads, and preserves
  the original UUID. `SpawnListEntryNBT.java:38-49`; NBT string parsed lazily via
  `JsonToNBT` in `setNbt`. `SpawnListEntryNBT.java:25-32`.
- **MECH-XML-08 — the planet read is two halves.** `PlanetFileFormat#parsePlanet` walks one
  `<planet>`, moons included, into a `PlanetDeclaration`: names, clamped numbers, and raw text
  wherever a malformed value's refusal must name a claimed id. It resolves no registry, allocates
  no id and reads no configuration; it refuses only what the element's shape refuses (a
  planet-level `<gas>`, `<atmosphere>` twice, a `copyOf` that is empty or states gases of its
  own). `XMLPlanetLoader#applyPlanet` builds the bodies the declaration names: ids out of `into`,
  blocks, biomes and entities against the live registries, the greenhouse ceiling from the
  configuration in force, and the unguarded weather / mass / radius / orbitHeight parses that
  refuse a body past its claimed id. `PlanetFileFormat.java:772`, `XMLPlanetLoader.java:616`. The
  whole subtree parses before the applier claims anything (`XMLPlanetLoader.java:1264` — the parse
  is the applier's argument), so a shape refusal fires with nothing of that subtree written: no id
  claimed, no body registered, nothing marked known. A value refusal is the other way round on
  purpose: it fires past the claim, and the ids its subtree already took stay taken — but the
  initially-known marks that subtree wrote are released by the guard that skips it
  (`XMLPlanetLoader.java:1266`), so a refused body leaves no mark answering "known" for an id
  with no body behind it. The applier
  walks a declaration in one fixed order — air locals, the sky, ring and weather facts, gravity,
  bulk, the tidal, metallicity, orbit and terrain facts, the blocks, biomes, ore, spawn and
  artifact lists, the isKnown mark, the moons, the air-total conflict, sizelessness, `setStar`,
  the air's realization, the biome default — whatever order the file states its elements in; the
  only thing that order decides is which refusal or warning is named first, never which bodies
  load or what they hold. [V]

## State & persistence

These build persisted `DimensionProperties` (owned by `dimension-planets`) but hold no
world NBT themselves. `OreGenProperties` keeps a process-wide static
`[AtmosphereTypes][Temps]` grid populated by the integration data-loaders.
`Asteroid.rand` is a **shared static** `Random` (reseeded per `getHarvest` call).

## Invariants

- **INV-XML-01 [T][BEH]** A malformed planet definition is skipped, not fatal; the rest of the
  galaxy still loads. `test/server/PlanetDefsFaultToleranceTest.java`,
  `test/integration/XMLPlanetLoaderTest.java`, `test/unit/XMLPlanetLoaderTest.java`. Pinned by `PlanetDefsFaultToleranceTest#serverBootsWithMalformedPlanetSkipped`.
- **INV-XML-02 [T][SYS]** `readAllPlanets` throws if `<galaxy>` is absent.
  `XMLPlanetLoader.java:1200-1203`. FOR: public API: planetDefs.xml schema read by pack authors.
  Pinned by `XMLLoadersTest#aPlanetFileWithoutAGalaxyIsRefusedByName` (the refusal names the element).
- **INV-XML-03 [T][SYS]** Ore `<oreGen>` with neither `pressure` nor `temp` is skipped.
  `XMLOreLoader.java:303-307`. FOR: public API: planetDefs.xml schema read by pack authors.
  Pinned by `XMLLoadersTest#anOreGenStatingNeitherPressureNorTempIsSkipped`.
- **INV-XML-04 [T][SYS]** Whatever heights an `<ore>` states, the `OreEntry` parsed from it has both
  heights inside the world's block range [1, 255] and `minHeight ≤ maxHeight`, so no out-of-range or
  inverted entry reaches world-gen; an entry stated in range and in order loads as written.
  `XMLOreLoader.java:73,89`. Pinned by `XMLLoadersTest#anOreEntrysHeightsAreInsideTheWorldAndOrdered`.
  FOR: public API: planetDefs.xml schema read by pack authors.
- **INV-XML-05 [T][BEH]** An asteroid dimension's chunk generator lays its fill block, so the
  dimension actually contains asteroids (`ChunkProviderAsteroids.java:136`;
  `test/server/AsteroidDimensionContainsAsteroidsTest.java`, which creates the dimension through a
  probe — the XML load path is not exercised). Pinned by `AsteroidDimensionContainsAsteroidsTest#asteroidDimGeneratesFillBlocks`.
- **INV-XML-06 [T][SYS]** `XMLAsteroidLoader.getStack` accepts both `;`-delimited (new) and
  space-delimited (legacy) `name;meta` forms. `XMLAsteroidLoader.java:31-56`. FOR: public API: asteroid definition forms read by pack authors.
  Pinned by `XMLLoadersTest#anAsteroidStackReadsTheSameInEitherForm`.
- **INV-XML-07 [V][SYS]** `Asteroid.getHarvest(seed, uncertainty)` returns the same mass, ore count and
  ore split for the same seed, whatever else is rolling at the same time: its generator is local to the call
  (`Asteroid.java:68`), so no other caller's draws can interleave, and `uncertainty` moves only the spread
  around each entry, never the draws before it. The returned stone entry is the asteroid's own base stack,
  not a copy (`Asteroid.java:74-75`), so a later call rewrites the count an earlier caller is still holding.
  FOR: MECH-MBM-19 (the chip the observatory prints carries the seed its mission rolls).
- **INV-XML-08 [T][SYS]** A body the parse half refuses (MECH-XML-08's shape faults) consumes no
  dimension id: the id a later body of the same file receives is the id it would receive with the
  refused body absent from the file — the refusal releases what it never took.
  `XMLPlanetLoader.java:1264`. FOR: public API: planetDefs.xml schema read by pack authors.
  Pinned by `integration/XMLPlanetLoaderTest#aBodyRefusedByItsShapeConsumesNoDimensionId`.
- **INV-XML-09 [T][SYS]** A parent's shape fault refuses its whole subtree before any body in it —
  a moon written ahead of the fault included — claims an id or marks itself known: no id the
  subtree would have taken is taken, and the galaxy's initially-known set gains nothing from it.
  `XMLPlanetLoader.java:1264`. FOR: public API: planetDefs.xml schema read by pack authors.
  Pinned by `integration/XMLPlanetLoaderTest#aShapeFaultAfterTheMoonRefusesTheMoonBeforeItClaims`.
- **INV-XML-10 [T][SYS]** A definition the per-planet guard refuses releases every initially-known
  mark its subtree introduced — its own and its already-applied children's — so no id is left
  answering "known" with no body behind it: the marks are recorded as they are written
  (`XMLPlanetLoader.java:996-998`) and cleared by the guard (`:1266`). A mark the definition
  merely RESTATED (an id the galaxy already knew, the overworld's 0) is not its to release and
  stands. FOR: public API: planetDefs.xml schema read by pack authors.
  Pinned by `integration/XMLPlanetLoaderTest#aRefusedDefinitionReleasesTheKnownMarksItWrote`.

## Failure modes & edge cases

- A body that restates an id the galaxy already knows (the overworld's 0) and is then refused
  strips nothing: the refusal's clearing releases only marks the refused definition INTRODUCED
  (`XMLPlanetLoader.java:996-998` records a mark only when the write changes the set), so a
  pre-existing mark outlives the refusal that discards its restater.
- `XMLAsteroidLoader.loadPropertyFile` does `doc.getFirstChild().getFirstChild()`
  with no null guard (unlike `XMLOreLoader`/`XMLPlanetLoader` which check the root) —
  NPE on an empty/rootless asteroid file. `XMLAsteroidLoader.java:82`.
- `XMLAsteroidLoader.getStack` declares `size` but never parses the third
  (`size`) field, so item/block stacks from `name;meta;size` always get count 1
  (`XMLPlanetLoader.getStack` *does* parse size). `XMLAsteroidLoader.java:34-53` vs
  `XMLPlanetLoader.java:491-519`.
- Shared static `Asteroid.rand` is not thread-safe; concurrent `getHarvest` calls could
  interleave seeds (single-threaded in practice).

## Integration seams

Registry name `stellurgy:asteroidChip` referenced from `Stellurgy.java`
(C3). No packets/events. Reads `DimensionManager` (dimension-planets).

## Config surface

The asteroid loader feeds the server galaxy's `getAsteroidTypes()` (not config);
`asteroidMiningTimeMult` consumed downstream (mission). No per-mechanic disable flag —
these run unconditionally at boot.

## Test coverage

`XMLLoadersTest` (unit: INV-XML-02, -03, -04, -06), `XMLPlanetLoaderTest` (unit+integration; the
integration class also pins INV-XML-08/-09, the refusal-before-the-claim law, and INV-XML-10, the
refusal's release of the known marks it wrote),
`PlanetDefsFaultToleranceTest`,
`AsteroidDimensionContainsAsteroidsTest`, and mission tests exercising asteroid harvest.

## Open questions

- Determinism of the asteroid harvest (INV-XML-07) is read from the source, not pinned by a dedicated test.
