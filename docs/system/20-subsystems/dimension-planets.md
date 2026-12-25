---
id: dimension-planets
owns: [dimension/, api/dimension/, client/ServerView.java]
entrypoints: [DimensionManager#createAndLoadDimensions, DimensionManager#saveDimensions, DimensionManager#loadDimensions, DimensionProperties#readFromNBT, DimensionProperties#writeToNBT, DimensionManager#generateRandom]
depends-on: [api-public, util-core, world-gen, space-stations, network-wire, atmosphere-oxygen, satellite]
depended-by: [world-gen, client-render, rocket-entity, space-stations, satellite, atmosphere-oxygen, commands-gameplay, mission]
contracts: [C1, C2, C3, C4, C29]
confidence: high
---

## Purpose

Owns the **planet/star model**: every Stellurgy celestial body is a `DimensionProperties`
(identity, hierarchy, satellites, biome palette, ores) keyed by Minecraft dimension id, holding
one `BodyPassport` — the body's law half (bulk, atmosphere, orbit, climate and weather state with
the derivation laws over them). `DimensionManager` is the galaxy registry — ONE PER SIDE AND LIFETIME (MECH-DIM-23):
the running server's, and each client connection's — that creates, registers, ticks, and persists
all bodies plus the stat/version bookkeeping. This subsystem is the single
source of truth other subsystems query for "what is dimension N like".

## Responsibility boundary

**Owns**: the `DimensionProperties` value type (identity, structure, NBT codecs) with its law
half `BodyPassport`; the `DimensionManager`
registry, planet/star generation, `temp.dat` + `planetDefs.xml` save/load, dimension
registration with Forge, the satellite-tick pump, and the `hasReachedMoon`/`hasReachedWarp`
progression flags. Owns three Forge `DimensionType`s (planet/space/asteroid). Owns the
`PlanetIcons` enum, the `Temps`/`AtmosphereTypes` band enums (nested on `BodyPassport`) and the
`PropLookup` reflection helper used by
the `/planet` commands.

**Does NOT own**: `StellarBody` and the solar/orbital math (→ api-public
`api/dimension/solar`, `util/AstronomicalBodyHelper`); the XML parse/serialize
(→ util-core `XMLPlanetLoader`); the `WorldProvider*`/terrain generation (→ world-gen); the
terraforming progress (`TerraformingRecord`, a `WorldSavedData` of the planet's own world, and the
`TerraformingHelper` runtime part) (→ util-core terraforming — this subsystem does not persist it); `SatelliteBase`
implementations (→ satellite); space-station objects (→ space-stations); the wire encoding of
`PacketDimInfo`/`PacketSatellite*` (→ network-wire, only invoked here).

## Key types

| type | role |
|------|------|
| `DimensionManager` | One side's galaxy (`IGalaxy`); dim/star registry, gen, tick, persistence. Not a singleton: `getInstance()` answers the caller's side (MECH-DIM-23) |
| `TerraformingRecord` | `WorldSavedData` of one planet world: terraformed / biome-changed chunks, protecting blocks (util-core terraforming) |
| `DimensionProperties` | Per-body value type: identity, hierarchy, satellites, biome palette, NBT codecs; holds one `BodyPassport` |
| `BodyPassport` | The law half a body holds: bulk/atmosphere/orbit/climate/weather state + the derivation laws (same package) |
| `BodyPassport.Temps` | Kelvin band enum (TOOHOT…SNOWBALL); `getTempFromValue` |
| `BodyPassport.AtmosphereTypes` | Pressure band enum (SUPERHIGHPRESSURE…NONE) |
| `DimensionProperties.PlanetIcons` | Enum of orbit-view icon `ResourceLocation`s (+ LEO variant) |
| `DimensionProperties.PropLookup` | Reflection get/set of non-static/non-final fields of both halves, for commands |
| `watersourcelocked` | Tiny holder: a `HashedBlockPosition` + countdown timer (terraforming water lock) |

## Mechanics

- **MECH-DIM-01 — Body persistence round-trip.** `writeToNBT` serialises every planet stat;
  `readFromNBT` restores it, `createFromNBT` wraps construct+read. Colors are float lists;
  ints/doubles/booleans by key. `DimensionProperties.java:1889`, `:1582`, `:342`.
- **MECH-DIM-02 — Galaxy save.** `saveDimensions` writes `starSystems`, `nextSatelliteId`,
  per-dim `dimList` (each = `writeToNBT`), `stat`, `spaceObjects`
  to a gzipped `temp.dat` via **tmp-file + atomic move** (fsync, `ATOMIC_MOVE` with non-atomic
  fallback), and the human-editable `planetDefs.xml` the same way. `DimensionManager.java:590`.
- **MECH-DIM-03 — Galaxy load.** `loadDimensions` reads `temp.dat`: stars, `nextSatelliteId`,
  `stat`, each dim via `createFromNBT`, `spaceObjects`; empty/EOF file → empty map (silent).
  `DimensionManager.java:1059`.
- **MECH-DIM-04 — World bootstrap.** `createAndLoadDimensions` locates `planetDefs.xml`
  (world dir first, else `config/` copy), parses via `XMLPlanetLoader`, then either loads
  `temp.dat` or, if none, generates the default galaxy (Sol + Moon + random planets + 6 extra
  named stars). Merges XML ore/star overrides onto loaded dims. `DimensionManager.java:795`.
  The overworld joins the registry on the planetDefs.xml path too — a pack that states no
  `DIMID 0` still has an Earth (INV-DIM-22); a pack that states one keeps its authored body.
- **MECH-DIM-05 — Random planet generation.** `generateRandom(…)` clamps atmosphere/distance/
  gravity around a base ± factor, walks orbital distance to avoid collisions (min gap 4),
  derives temperature via `AstronomicalBodyHelper`, seeds sky color/rings/rotation, adds viable
  biomes, `initDefaultAttributes`, registers. A gas giant skips Forge dim registration; what
  can be harvested from it is read off its air (`getHarvestableGases`, CON-C21-02), not rolled. `DimensionManager.java:276`, `:353`.
- **MECH-DIM-06 — Dimension registration.** `registerDim`→`registerDimNoUpdate` inserts into
  `dimensionList`; registers with Forge **only** when body `hasSurface()` (not gas giants/stars)
  and not already registered, choosing `AsteroidDimensionType` vs `PlanetDimensionType`;
  `registerDim` additionally broadcasts `PacketDimInfo`. `DimensionManager.java:443`, `:429`.
  It REFUSES (answers `false`) an id `dimensionList` already holds (`:446`). On the fresh-world
  planetDefs.xml load a refused body is bound to no star, skipped by the merge loop, and logged at
  WARN naming the id and both bodies (`DimensionManager.java:940`, `:1117`) — C29 DIMID-4. [V]
  A refused body is never bound to its star (the star's id-keyed map would put it over the holder).
  A refused NESTED body is also detached from the parent the XML parse linked it to
  (`DimensionManager#detachFromParseParent`, after the registration loop): its id leaves the parent's
  moon set unless the body that holds that id is itself that parent's moon — the moon set's own
  invariant (`PlanetDefsAuthoringTest#aRefusedMoonIsNoLongerItsParentsChild`). [T]
- **MECH-DIM-07 — Effective-dim resolution.** `getEffectiveDimId(world/id, pos)` maps the space
  dim id to the station's parent body (via `SpaceObjectManager`) or the default-space props,
  else the normal props. Star ids (`≥STAR_ID_OFFSET`) yield a throwaway props naming the star.
  `DimensionManager.java:116`, `:527`. A world that is no registered body (the Nether) resolves to the
  OVERWORLD's props on this path; `getEffectiveBodyOrNull(world, pos)` resolves it the same way except
  that such a world answers `null` — the reader for a check that must say "this place is in no planetary
  system" (the satellite terminal's range gate, `satellite` INV-SAT-39). `DimensionManager.java`,
  `getEffectiveBodyOrNull`. [T]
- **MECH-DIM-08 — Planet hierarchy.** `setParentPlanet`/`addChildPlanet`/`removeChild` maintain
  a bidirectional parent↔`childPlanets` graph and inherit the star; `isMoon` = has a valid
  non-warp parent; moons recurse to a parent's solar distance/theta. `DimensionProperties.java:773`,
  `:1018`, `:1033`.
- **MECH-DIM-09 — The planet's air is a COMPOSITION, and the label is read off it** .
  One field, `air` (an `AirState`), is the authority; `getAtmosphereDensity` (its
  total, ROUNDED to centi-atm) and `hasOxygen()` (any free O2) are readouts, nothing stores either
  beside it. `getAtmosphere()`: vacuum below the NONE band; then the planet's own rungs —
  ≥900 K, TOOHOT, SUPERHIGH/HIGH pressure — each in its O2/NoO2 variant by `hasOxygen()`; then no O2
  ⇒ `NOO2`; else `AirState.oxygenRung(AIR)`, the SAME band a zone is judged by (`lowO2` / `air` /
  `highO2`). Consequences: an oxygen world at density 143..200 reads `highO2`, at 76
  `lowO2`. `BodyPassport.java:431-451`, `:414`; `AirState.java:549`. `[T]`
  `ATraceOfOxygenOutdoorsReadsAsTooLittleTest` (the `lowO2` side). The `highO2` side is unpinned (a pin
  has to set the band in the configuration).
- **MECH-DIM-10 — The air is realized ONCE, then changed only by exchanges.**
  `realizeAtmosphere(oxygenated, statedDensity)` is the one creation door — called LAST, after
  mass, radius, temperature and giant-ness, by every creator (`PlanetRealizer:360`, the XML loader
  `:1795`, Earth `DimensionManager:262`, Luna/space/stations with density 0); a positive density
  routes through `BodyAtmosphere.derive` (C21-11), zero is vacuum and needs no bulk. In play:
  `addToAtmosphere(portion)` adds real gas (the terraformer's step-up), and
  `setAtmosphereDensity(int)` rescales the whole mix proportionally — REFUSING
  (`IllegalStateException`) to thicken an empty mix, since scaling cannot create a gas. Both end in
  `atmosphereChanged()`: temperature recompute, `climateChanges++` (NBT `climateChanges`), then
  `load_terraforming_helper(true)` only for a body WITH a surface whose world is LOADED — one without a
  surface never has a world — then `PacketDimInfo`. The world's `TerraformingRecord`
  stores the count its progress was made under (NBT `climate`); `load_terraforming_helper` retires that
  progress whenever the counts disagree, so an air change made while nobody is on the planet retires it
  on the next load instead of throwing [T]
  `TerraformerPoweredCycleOnStellurgyPlanetTest#airChangedWhileThePlanetIsUnloadedRetiresItsTerraformingOnTheNextLoad`.
  `setAtmosphereDensityDirect` is GONE. An AUTHORED body enters by the second door,
  `authorAtmosphere(stated)` — the planet file's `<atmosphere>` gases, or a `copyOf` resolved by the
  loader's second pass (`PlanetFileFormat#resolveAtmosphereCopies`) — which consults nothing about the
  body (CON-C21-11: authoring overrides derivation). The creation and exchange doors are
  `BodyPassport.java:493-521`; the in-play orchestration around them is
  `DimensionProperties.java:916-955`; the authored door itself sits at `DimensionProperties.java:1110-1122`
  (delegating to `BodyPassport#authorAtmosphere`, `BodyPassport.java:505`).
- **MECH-DIM-11 — Orbit tick.** `DimensionManager.tickDimensions` calls `prop.tick()` per loaded
  dim (server) and pushes `PacketSatellitesUpdate` every 100 ticks; `prop.tick()` ticks
  satellites, `updateOrbit()` (θ from orbital dist + gravity, retrograde sign), expires
  water-source locks, and drains up to 5 terraforming-decoration blocks. Client uses
  `tickDimensionsClient` (orbit only). `DimensionManager.java:393`, `DimensionProperties.java:1144`, `:1215`.
- **MECH-DIM-12 — Satellite bag.** `addSatellite`/`removeSatellite`/`getSatellite` keep
  `satellites` + `tickingSatellites` maps; server adds broadcast `PacketSatellite`. Persisted
  under `satallites` [sic]. `DimensionProperties.java:1092`, `:1122`, `:1871`.
- **MECH-DIM-13 — Viable-biome selection.** `getViableBiomes(notTerraforming)` picks biomes by
  temperature band + atmosphere, honoring `BiomeDictionary` types, the Stellurgy blacklist, the
  `allowNonStellurgyBiomesInTerraforming` gate, and a `maxBiomesPerPlanet` cap; may random-pick a single
  biome. `DimensionProperties.java:1272`. Biome lists are stored as Forge `BiomeEntry` weights
  (`allowedBiomes`, `craterBiomeWeights`). `DimensionProperties.java:106-107`, `:1362`.
- **MECH-DIM-14 — Feature-frequency floor.** Crater/geode/volcano multipliers are floored at `0.01` on
  every set (INV-DIM-13). `BodyPassport.java:59`, `:779`, `:795`, `:811`.
- **MECH-DIM-15 — Custom weather.** Rain/thunder start+prolongation lengths and −1/0/1 markers
  plus `acidicRain`; `updateCustomWorldInfo` flags a body as non-default; markers clamped to
  `[-1,1]` and lengths sanity-clamped to defaults on load. `BodyPassport.java:106-112`, `:849-910`;
  `DimensionProperties.java:1802` (load clamp), `:2557`.
- **MECH-DIM-16 — Dimension deletion.** `deleteDimension` detaches from star/parent, recursively
  deletes children (broadcasting `PacketDimInfo(child,null)`), unloads+unregisters the Forge dim
  (native only), removes from list, and deletes the `DIM<n>` world folder.
  `DimensionManager.java:460`. A CLIENT receiving the deletion runs `forgetDimension` instead — drops
  the body and its moons from the connection's galaxy and touches no world, registration or file
  (`DimensionManager.java:433`, `PacketDimInfo.executeClient`). `[V]` A REMOTE client (`ServerView.current().remote()`) runs `withdrawDimension` instead, which also
  unregisters the Forge dimension of the body and its moons under `unregisterAllDimensions`' own
  condition — otherwise the registration outlived the body and a later body on the id kept the old
  dimension type. Single-player is untouched: the integrated server owns that registration.
  `WorldCommandClientGroupTest#aDeletedPlanetLeavesNoForgeDimensionOnARemoteClient` (the harness
  client is always remote, so the single-player branch is unpinned). `[T]`
- **MECH-DIM-17 — Beacon registry.** `addBeaconLocation`/`removeBeaconLocation` maintain
  `beaconLocations` and toggle `knownPlanets`; on removal the planet stays known if it is in
  the manager's `getInitiallyKnownPlanets()` (filled by the planet load; was a config field). Broadcasts `PacketDimInfo` (server). `DimensionProperties.java:590`, `:657`.
- **MECH-DIM-18 — Command reflection surface.** `PropLookup` exposes get/set `MethodHandle`s over
  non-static non-final fields (set restricted to primitives/Strings/arrays), driving `/planet`
  get/set commands. `DimensionProperties.java:2708`.

- **MECH-DIM-19 — Bulk properties: mass and radius are PRIMARY, gravity is derived.** `setBulk(m, r)`
  states a body's mass (Earth masses) and radius (Earth radii) and writes
  `gravitationalMultiplier = derivedGravity(m, r) = clamp(M/R², 0.05, MAX_GRAVITY/100)` —
  `BodyPassport.java` `setBulk`/`derivedGravity`. `[T]` `PlanetDerivationTest`.
  **The derivation only fills in a gravity nobody stated**: `gravityAuthored` is set by the
  `<gravitationalMultiplier>` XML element and by `setGravitationalMultiplier`, and while it is set
  `setBulk` leaves the gravity alone. That is what makes the whole mechanic additive — an authored
  planet that gains a mass keeps exactly the gravity its author wrote.
  **The stated or derived gravity is the body's SURFACE value**: above the surface a position-aware
  read falls off as the point-mass law — `DimensionProperties#gravityMultiplierAtAltitude:448`,
  from the stated multiplier and the bulk `radiusEarths` — the descriptor-side half of the one law
  of a body's gravity (C24 BODY-19; [environment](./environment.md) MECH-ENV-20).
  **Who calls it.** The writers are
  `PlanetRealizer.realize` (procedural bodies), `PlanetGenerateCommand` (admin) and `XMLPlanetLoader`
  (reading a `<radius>` that must already be in the file). **The two bodies Stellurgy ships built itself —
  the overworld-as-Earth and Luna — pass through none of them**, so both are seeded where the bodies are
  BUILT (`DimensionManager`), with their gravity marked authored: Earth `(1.0, 1.0)` by definition, Luna
  `(0.0123, 0.2727)` measured. A body left at `BULK_UNSET = 0` would make `DescentShell.radiusAround`
  take its no-radius branch (the flat 512-block proximity sphere meant for belts, 1/50 of an Earth) and
  put `radiusBlocks = 0` on the render channel, and the cell sky draws no sphere for a world with no
  radius — only its label (C14 CON-C14-16). Their orbits are stated: Earth at one AU (`DimensionManager.java:142-143`), Luna at the Moon's real distance (`:1083-1087`).
  **There is no teardown of Earth's state:**
  each server lifetime builds a new manager, seeded by `seedEarthDefaults` in the constructor
  (`DimensionManager.java:99`). `[T]` `ServerLifetimeStartsFreshTest`.
  A repair exists for saved worlds: the writer emits bulk only
  for a body that has it (INV-DIM-19), so a world saved in that state records an Earth with no
  radius. `repairOverworldBulk` gives dim 0 the unit bulk when its SAVED state holds none, and WARNs
  (`DimensionManager.java:128`, called at the end of `createAndLoadDimensions`). **The planet-file
  route does not reach it**: every `<planet>` must state `<mass>` and `<radius>` or the applier
  throws (`XMLPlanetLoader.java:1020`) and the per-planet guard skips it (`:1265`). `[V]` What still
  puts dim 0 into the registry after that refusal is in Failure modes below.
- **MECH-DIM-22 — A star's RETINUE SIZE is the only thing that says a system has unauthored content,
  and it crosses the save boundary.** `StellarBody.setMaxRetinueBodies` bounds what
  `UniverseRegistry.withDerivedRetinue` may derive for an authored system; at zero it returns the
  authored list untouched. The stock galaxy authors **two** planets (Earth, Luna) and states the rest
  as counts on seven hard-coded stars — Sol 10, Wolf 12 5, Epsilon ire 7, Proxima Centaurs 3, Magnis
  Vulpes 2, Ma-Roo 6, Alykitt 4 — so 37 of 39 bodies exist ONLY because of this number.
  It is persisted in `planetDefs.xml` as `numPlanets` (the `numGasGiants` attribute is a legacy
  sibling; both readers sum the pair and neither asks for one alone, so the total is written into the
  first) and carried onto the star on EVERY load, not only on the first. `[V]` Both the fresh XML branch
  (`DimensionManager.java:1068`) and the every-load pass (`:1282`) call `setMaxRetinueBodies` on the star.
  The writer stores the real count, never a literal `"0"`: a stored zero is indistinguishable from a
  real one and every reloaded galaxy would come back with only its authored bodies.
  **Ratified as C15 ADDR-24 (rulings 2026-10-03)**: the count IS the pack's declaration, a
  star with neither bodies nor a count holds its star alone (not even the outer belt), and the stock
  counts above stay. `[T]` `PlanetDefsAuthoringTest.anAuthoredStarHoldsWhatItsPackDeclaresAndNothingElse`
  (a count of 3 derives 2 planets, 1 giant, 2 moons, 2 belts in that file's world).
- **MECH-DIM-23 — `rotationalPeriod` is the solar day.** The length of a body's day as its sky shows it; the
  turn against the stars is derived from it and the orbit that carries the body round its star
  (`DimensionProperties#solarDay`, `environment` MECH-ENV-07). Luna, which keeps one face to Earth, is given
  the solar day its orbit and Earth's year make — the model's synodic month, about 63 days with the model's
  48-day year (`DimensionManager`, the default galaxy) — so its derived turn equals its orbit and Earth stands
  still in its sky. FOR: C16 CLOCK-6; maintainer 2026-10-24, *"ок"* to the solar day. `[V]`
- **MECH-DIM-20 — Tidal locking is an explicit flag, not a rotational period.**
  `isTidallyLocked()`/`setTidallyLocked`. `WorldProviderPlanet.calculateCelestialAngle` returns a
  constant for a locked world, so it has **no day/night cycle at all** rather than a long day.
  `rotationalPeriod = 0` deliberately does NOT express this: `StellurgyDimensionWorldInfo` maps `<= 0` back to
  a full day, so zero silently means "an ordinary planet". `[V]`
  **Bounded on purpose:** one sky serves a whole dimension, so the permanently-dark hemisphere and the
  temperate terminator strip — which are properties of WHERE you stand — are not expressible through a
  celestial angle and are left to the terrain/biome layer.
- **MECH-DIM-21 — Metallicity scales the METAL fraction of a world's ore palette.**
  `getOreGenProperties` falls back to the shared climate table
  (`OreGenProperties.getOresForPressure(atmosphere, temperature)`) as before, then — when
  `metallicity != 1` — returns `climate.withMetalsScaled(metallicity)`, a **copy** (the climate table
  is one shared static object per `(pressure, temperature)` cell, so scaling it in place would give one
  star's metal poverty to every world in that climate). Metallic entries are classified through the ore
  dictionary; coal/redstone/lapis/diamond/emerald/quartz and anything unrecognised pass through
  untouched. Climate answers *which kinds* of deposit; the star answers *how much metal is in them*.
  `[V]` `DimensionProperties.java` `getOreGenProperties`, `OreGenProperties.withMetalsScaled`.
- **MECH-DIM-23 — One galaxy per side and per lifetime .** The SERVER's galaxy and
  station manager live in its `ServerState` (with the space clock, the hyperspace world and the
  space-slot pool), built by `Stellurgy.beginServerLifetime` at `serverAboutToStart` and released by
  `endServerLifetime` at `serverStopped`, which first withdraws the Forge dimension registrations —
  planets, space slots and hyperspace alike; the slot and hyperspace `DimensionType`s are the only
  part registered once per process, in pre-init
  (`Stellurgy.java:331`, `:339`, `:1500`, `:1634`); nothing is cleared for reuse. A CLIENT's copy
  belongs to the client's VIEW of the server it is connected to: `ServerView`, held by the
  `ClientProxy` field `serverView`, built on `ClientConnectedToServerEvent` and released on the game
  thread when the client unloads a world with that connection already closed — the moment it stops
  showing that server; a REMOTE server's Forge dimension registrations are withdrawn there
  (`ClientProxy.java:333`, `:348`, `:368`, `:384`) `[V]`.
  `getInstance()` / `getSpaceManager()` decide by the CALLER: `CommonProxy` answers the server's;
  `ClientProxy` answers the server's on a thread of Forge's server group and the connection's
  otherwise (`CommonProxy.java:146`, `ClientProxy.java:593`); with none to answer they THROW, never
  hand back an empty galaxy. So in single player the integrated server and the client do not
  share one object: the client sees only what the server syncs, exactly as on a dedicated server,
  and the login sync now also sends the asteroid kinds and the globally known planets
  (`PacketAsteroidInfo`, `PacketKnownPlanets`, `PlanetEventHandler.java:437-441`). `[V]`;
  `[T]` `ServerLifetimeStartsFreshTest` (server side), `PlanetWorldOnTheClientGroupTest`
  (a client that left holds no galaxy).

## State & persistence

All keys below live in the gzipped `temp.dat` (`DimensionManager.workingPath`+`tempFile`), except
`starSystems`/`spaceObjects` whose bodies are owned by other subsystems. **C1 / C3.**

**DimensionManager top-level** (`saveDimensions`/`loadDimensions`): `starSystems` (compound of
`StellarBody`), `nextSatelliteId` (long, instance field), `dimList` (compound of per-dim
NBT), `stat`{`hasReachedMoon`,`hasReachedWarp`} (instance booleans), `spaceObjects` (SpaceObjectManager),
`prevVersion` (string; nothing reads it, the upgrade path is commented out). Registry ids: `DimensionType` `planet`(2)/`space`(3)/`asteroid`(4),
`GASGIANT_DIMID_OFFSET`=0x100. **C3**: `DimensionManager.java:55`.

**Local knowledge is a property of the BODY** `[V]`. `BodyPassport.locallyKnownPlanets` is the
set of planets a tier-1 launch pad standing on THAT body may be aimed at, beyond the global floor.
`discoverPlanet(int)` teaches it, `isPlanetKnownHere(int)` asks it, and it is persisted as an int
array under `locallyKnownPlanets` only when non-empty. `readFromNBT` CLEARS before reading: these
objects are reused across loads, and a merge would make a body remember what a previous save taught
it (`DimensionProperties.java`, pinned by `LocalKnowledgeBelongsToABodyTest` for the empty write and
`LocalKnowledgeSurvivesARestartTest` for the teach→save→load round trip). On a reload of an authored
pack the object that goes live is the XML-parsed one, so the set crosses that handoff only because
`copyData` carries it from the binary state onto the registered object — the set has no
planetDefs.xml carrier, unlike biome names (INV-DIM-12).

**The observatory is the writer, and WHERE it stands is what it teaches** `[V]`. A survey batch
reports every body it actually made out (`TelescopeScan.characterise` takes an optional `IntConsumer`
and fires it only for a body whose `dimId` is real), and `TileObservatory` teaches those to the
properties of its own world, syncing through `PacketDimInfo` exactly as a beacon does. The coupling
is deliberate and pinned: a look that only REGISTERED a system, one the dust obscured, and one the
operator set to positions-only all teach nothing — the aperture and the operator's own choice now
bound what tier-1 can be aimed at, not just what a crystal holds
(`TelescopeConeSurveyTest`, three cases).

**The gate is local-OR-global, and the global half is a FLOOR** `[V]`.
`EntityRocket.isPlanetKnown` answers `true` when `planetsMustBeDiscovered` is off, then when
`DimensionManager.isPlanetKnown` holds (what the pack authored as `<isKnown>`, plus dim 0), and only
then asks the properties of the world the rocket is standing in. So a pack authors exactly as it did,
a body adds to what it was given, and a neighbouring body learns nothing from it - a pad on a moon
offers a different list than the pad on the planet below. The shape is `SpaceStationObject`'s
(`:860`), generalised from stations to every body.

**DimensionProperties per-dim keys**: listed in `C1-nbt-persistence` (dimension-planets). Behaviour that is not obvious from the list:

- `air` is the planet's composition (`AirState.writeToNBT`: `gases` by substance name + `airK`); the density and the oxygen flag are readouts of it.
- `avgTemperature`: what is persisted is what is read. The field is reachable only through its getter and setter, `getAverageTemp` is a pure read, and the recompute happens in `recalculateTemperature()` off `setAtmosphereDensity` — the one input that changes while a world is in play. It is never reassigned on an accessor call, so the restored value survives the first read after a load.
- `orbitalDist` is a `long` (100 km units); `getLong` also reads an int tag. `originalAtmosphereDensity` is the total at realization, which the climate ore table and rivers read.
- `ring*` colours are written only if `hasRings`. `peakInsolationMultiplier*` are persisted but recomputed on read.
- `mass` / `radius` (Earth units) are **written only when stated** — a planet that never declared one writes no key, so existing catalogues round-trip byte-identically. `gravityAuthored` is written only when true (the bit that keeps an XML-stated `gravitationalMultiplier` an OVERRIDE, MECH-DIM-19); `tidallyLocked` only when true (MECH-DIM-20); `metallicity` only when ≠ 1.0 (the star's metal content, scaling the metal fraction of this world's ore, MECH-DIM-21).
- Biomes: `biomeNames` + `weights` and `craterBiomeNames` are the persisted lists, by registry name only (INV-DIM-12).
- `sealevel` is clamped 0-255; the crater/geode/volcano frequency multipliers are floored at 0.01 on set; the key is `canGenerateVolcanos` (no 'e'); `satallites` is the satellite bag (spelling is contractual); `target_sea_level` is dead (read and write both commented out); `beaconLocations` goes through `writeTechnicalNBT` and sets `knownPlanets` on read.

## Invariants

- **INV-DIM-01** — retired.
- **INV-DIM-02 [T][SYS]** Core identity (id, name, starId, gravity, dist, period, atmosphere) survives
  the NBT round-trip. Pinned by `PlanetPropertiesClientGroupTest#coreIdentitySurvivesTheActualNbtRoundTrip`:
  the real server's input object and independent client reader across four authored planets and two stars.
  FOR: save format: a dimension survives a world reload.
- **INV-DIM-03 [T][SYS]** Weather config (start/prolongation lengths, markers, acidicRain) survives the
  round-trip. Pinned by `PlanetPropertiesClientGroupTest#weatherConfigurationSurvivesTheActualNbtRoundTrip`,
  including all valid markers and independent acidity/visibility channels. FOR: save format: a dimension survives a world reload.
- **INV-DIM-04 [T][SYS]** Generation flags + crater/volcano multipliers survive the round-trip.
  Pinned by `PlanetPropertiesClientGroupTest#generationConfigurationSurvivesTheActualNbtRoundTrip`.
  `getGeodeMultiplier` returns the geode field, independently of the other feature frequencies:
  `DimensionPropertiesTest#eachFeatureMultiplierReadsTheValueItsOwnSetterWasGiven`.
  FOR: save format: a dimension survives a world reload.
- **INV-DIM-05 [T][SYS]** Ring angle/color and sky/fog/sunrise colors survive the round-trip, including
  configured ring properties while rings are hidden. Pinned by
  `PlanetPropertiesClientGroupTest#palettesSurviveTheActualNbtRoundTrip` (non-default sunrise colors and
  distinct component values). FOR: save format: a dimension survives a world reload.
- **INV-DIM-06 [T][SYS]** `realizeAtmosphere(oxygenated, d)` derives an air whose density reads `d`
  (`BodyPassport.java:493-503`). `DimensionPropertiesTest#realizingTheAtmosphereYieldsTheStatedDensity`. FOR: save format: a dimension survives a world reload.
- **INV-DIM-07 [T][BEH]** Parent↔child links are bidirectional (`DimensionProperties.java:1018-1026`,
  `addChildPlanet` sets both ends); a moon inherits its parent's solar distance (`:825-848`). Pinned by
  `PlanetDefsAuthoringTest#aNestedPlanetIsMadeAChildOfTheBodyItIsWrittenInside` (a moon written inside a
  planet in `planetDefs.xml`: both ends of the link, and the moon's distance from the star read as the
  parent's stated distance, not its own).
- **INV-DIM-08 [V][SYS]** Empty-NBT round-trip yields post-constructor defaults (no NPE / partial state):
  `readFromNBT` guards every optional key with `hasKey` (`DimensionProperties.java:1582-1888`). FOR: save format: a dimension survives a world reload.
- **INV-DIM-09 [T][BEH]** A dimension is registered with Forge **iff** `hasSurface()` (gas giants and
  stars never get a Forge dim). `DimensionManager.java:446`. A star is never a body of the dimension list
  at all — its id is answered with a proxy kept nowhere (`DimensionManager.java:645-651`) — so the gate
  decides for gas giants and surface bodies. Pinned by
  `PlanetDefsAuthoringTest#aGasGiantIsAWorldOfTheModButNeverAForgeDimension` (an authored gas giant is in
  the mod's registry and not Forge's; a surface planet of the same file is in both).
- **INV-DIM-10** — retired.
- **INV-DIM-11** — retired.
- **INV-DIM-12 [T][BEH]** A planet's biome lists persist as registry names only (`biomeNames`, `craterBiomeNames`); a name that no longer resolves is skipped, never carried as a null biome. The writer emits the name lists for native surface dims. Pinned by `PlanetCatalogueRestartTest#savedBiomeNamesReachAnotherBootAndUnavailableReferencesNeverBecomeBiomes` and `PlanetCatalogueRestartTest#nativeSavesDoNotCarryNumericBiomeIdentityAlongsideTheirNames`: actual saved NBT, live palettes after restart, native binary-load results with mixed/all-unavailable names, and absence of legacy numeric identity fields. The binary-load observation is distinct from the live catalogue palette; one cannot substitute for the other.
- **INV-DIM-13 [T][SYS]** A feature-frequency multiplier (crater, geode, volcano) is always greater than zero: it is floored at `0.01` on every set. World generation divides a base chance by it, `max(1, round(base / multiplier))` in `ChunkProviderPlanet#frequencyMultiplierToChance`, so zero divides by zero and a negative inverts the chance. A large multiplier needs no ceiling, because the chance already floors at one in every chunk; an upper cap on the multiplier is a defect. `BodyPassport.java:55-64`, `ChunkProviderPlanet.java:203-205`. Pinned by
  `DimensionPlanetsLawsTest#aFeatureFrequencyIsKeptHoweverLargeAndNeverAtOrBelowZero`. FOR: MECH-DIM-14 (a
  planet's craters, geodes and volcanoes generate at the frequency it states).
- **INV-DIM-14 [V][SYS]** `temp.dat`/`planetDefs.xml` writes are crash-atomic: fsync'd tmp file then
  `ATOMIC_MOVE` (fallback non-atomic). `DimensionManager.java:655`, `:687`. FOR: save format: a crash never loses the galaxy.
- **INV-DIM-15 [T][SYS]** `saveDimensions` refuses to write when there are no stars or no dims (throws),
  guarding against clobbering a good file with an empty galaxy. `DimensionManager.java:788`. Pinned by `DimensionPlanetsLawsTest#anEmptyGalaxyIsNeverWrittenAndAFullOneIsNotRefused`. FOR: save format: a crash never loses the galaxy.
- **INV-DIM-16 [T][BEH]** Activating a Forge-registered native surface planet
  outside the overworld uses `WorldProviderPlanet`:
  `PlanetDimensionLoadTest#providerClassIsWorldProviderPlanet`. Asteroids use their
  separate provider; registration alone does not promise eager world loading.
- **INV-DIM-18 [T][BEH]** An authored gravity always wins (`BodyPassport.java:306-312`): with `gravityAuthored` set, `setBulk` may change
  `mass`/`radius` but never `gravitationalMultiplier`. This is the compatibility guarantee of MECH-DIM-19
  — no planet in an existing catalogue changes when bulk properties arrive. Pinned by
  `PlanetDefsAuthoringTest#aStatedGravityOutlivesTheMassAndRadiusStatedAfterIt` (a file stating a gravity
  and then a mass and radius that derive another).
- **INV-DIM-19 [T][SYS]** `mass`, `radius`, `gravityAuthored`, `tidallyLocked` and `metallicity` are written
  **only when non-default**, so a planet that states none of them produces byte-identical NBT to the
  one it produced before these keys existed (the `terrainSource` / `originalAtmosphereDensity` idiom;
  `DimensionProperties.java:2030-2054`). Pinned by `DimensionPlanetsLawsTest#aPlanetWritesTheOptionalKeysItStatesAndNoneItDoesNot`. FOR: maintainer ruling 2026-09-30 (0.1.0 clean break): no marker, byte-identical NBT when nothing is stated.
- **INV-DIM-20 [V][SYS]** A per-planet ore table is never the shared climate object: `getOreGenProperties`
  returns either the planet's own `oreProperties`, the shared table unchanged (metallicity 1), or a
  **copy** with metals scaled. Nothing mutates a table another world is reading. FOR: INV-WGEN-07.
- **INV-DIM-21 [T][SYS]** What one body has learned (`discoverPlanet` into its own
  `locallyKnownPlanets`) is still known to THAT body — and to no global set — after the galaxy save
  written by one server is read back by another. The set crosses the reload on `copyData`, which
  carries it from the binary state onto the XML-parsed object that goes live. Pinned by
  `LocalKnowledgeSurvivesARestartTest#whatOneBodyLearnedIsStillKnownToItOnTheNextServer`: a first
  server teaches an authored body its neighbour, native shutdown writes the save, and a second server
  over the same world directory answers the local half and only it.
  FOR: save format: a dimension survives a world reload.
- **INV-DIM-22 [T][SYS]** The overworld is a registered body of an authored galaxy: a pack that
  states no `DIMID 0` still has an Earth — dim 0 sits in the registry the save writes
  (`createAndLoadDimensions` registers it alongside the file's bodies on a fresh world; on a reload
  the reconcile loop registers the SAVED dim 0) — and what Earth learned is still known to IT, and
  to no global set, after the restart. Pinned by
  `LocalKnowledgeSurvivesARestartTest#whatTheOverworldLearnedIsStillKnownToItOnTheNextServer`.
  FOR: save format: a dimension survives a world reload.
- **INV-DIM-17 [V][BEH]** `orbitTheta` is deterministic for a fixed world time (celestial angle stable) —
  asserted at world level by `celestialAngleProgressesAcrossDifferentWorldTimes` (`PlanetDimensionLoadTest.java:58-75`, a soft assertion that three world times do not collapse to one angle — not a determinism check; no test pins stability across the same world time). `BodyPassport.java:686-696` (entered through `DimensionProperties.java:2248-2258`), `AstronomicalBodyHelper.java:382-389,410-419`: a pure function of the tick and the body's own fields.

## Failure modes & edge cases

- **Fresh XML boot leaves dim 0 off the registered star's planet map, and a refused `DIMID 0` is re-seeded**
  `[V]`: with `temp.dat` empty, `loadedFromXML = true` (`DimensionManager.java:1072`) skips
  `overworldProperties.setStar` (`:1090`), so dim 0 stays bound to the constructor's throwaway star
  (`:244-271`) — `dimsNamingThisStar` still counts it (`CelestialVerbs.java:1027`), while
  `star.getPlanets()` omits it until reload runs `:1090`. And a `<planet>` at `DIMID 0` refused by
  `XMLPlanetLoader.java:1020` is skipped (`:1265`), leaving id 0 unheld so `:1060` registers the seeded
  unit-bulk `overworldProperties` (`:260`) through `registerDimNoUpdate`'s `dimensionList` check (`:475`).
- `orbitThetaAt` guards a null star (`DimensionProperties.java:2253-2257`): a body with a missing
  `starId` keeps its base angle instead of failing inside the tick loop — `updateOrbit` routes
  through it (`:1217`).
- `getViableBiomes` seeds `new Random(System.nanoTime())` and can short-circuit to a single random
  biome — biome sets are **non-deterministic** across regenerations. `DimensionProperties.java:1279`.
- `loadDimensions` swallows `EOFException` and returns an empty galaxy silently (deliberate, to
  dodge early-JEI loads) — a truncated `temp.dat` looks like "no planets". `DimensionManager.java:1006`.
- `getDimensionProperties` for a star id allocates a fresh `DimensionProperties` every call; this is
  on the `getEffectiveDimId` path. `DimensionManager.java:534`.
- `deleteDimension` refuses while the world is still loaded (logs + returns). `DimensionManager.java:462`.

## Integration seams

- **Packets (C2, network-wire)** broadcast from here: `PacketDimInfo` (register/mutate/delete/beacon
  — `DimensionManager.java:461`, `DimensionProperties.java:596,598,665,933`), `PacketSatellite`
  (`DimensionProperties.java:1060,1084`), `PacketSatellitesUpdate` (`DimensionManager.java:401`). All guarded
  by `!world.isRemote`/`!isRemote` except `setAtmosphereDensity`.
- **Forge (C3)**: registers `DimensionType`s and forwards to `net.minecraftforge.common.DimensionManager`
  for register/unregister/unload and save-dir resolution. `DimensionManager.java:55`, `:431`.
- **Terraforming (util-core terraforming)**: `TerraformingRecord.of(world)` (persisted with the planet
  world) and `TerraformingHelper.of(world)` (a `WorldRuntime` part); this subsystem builds the helper
  in `load_terraforming_helper` and pumps decoration in `tick()`. `DimensionProperties.java:209`, `:1178`.
- **Consumers**: `SpaceObjectManager` (effective-dim + space objects), `AstronomicalBodyHelper`
  (temperature/orbit), `XMLPlanetLoader` (XML ↔ props coupling), `SatelliteRegistry` (satellite NBT).

## Config surface

Config: see `C4-config-surface`. Galaxy regeneration is driven by the presence/`resetFromXml` of `planetDefs.xml`, not a boolean flag.
`MoonId`, `initiallyKnownPlanets` and `asteroidTypes` are not config: they are per-galaxy state
(`getMoonId`, `getInitiallyKnownPlanets`, `getAsteroidTypes`, `DimensionManager.java:142-152`), and
`minDimension` is a config field read once at pre-init and handed to each new manager.

## Test coverage

INV-DIM-06 → `test/integration/DimensionPropertiesTest.java`. INV-DIM-15, 19 → `test/unit/DimensionPlanetsLawsTest.java`
(the refusal, and the writer's optional keys; the reader is not entered — it resolves the star through the
side's galaxy). INV-DIM-02..05 use the actual `PacketDimInfo` writer and independent client reader,
observed by `PlanetPropertiesClientGroupTest`. This pins the populated format, not filesystem I/O;
INV-DIM-08's empty-input defaults remain unpinned. INV-DIM-07, 09 and 18 →
`test/server/PlanetDefsAuthoringTest.java` (read off an authored `planetDefs.xml`). INV-DIM-16 → `test/server/PlanetDimensionLoadTest.java` (provider
class only). INV-DIM-17 → same (celestial angle, soft). INV-DIM-21, 22 →
`test/server/LocalKnowledgeSurvivesARestartTest.java` (an authored body's and the overworld's
teaching: teach on a first server, native shutdown, read on a second over the same world
directory).
Additional oracles: `XMLPlanetLoaderTest`, `PacketSerializationTest`, `PlanetaryTravelHelperTest`,
`AsteroidDimensionContainsAsteroidsTest`, `TerraformerMultiblockTest`, `BeaconEnableCycleTest`.
The invariant tags and named methods above own current coverage; `checkTestBindings`
checks the compiled pins against those clauses.

## Open questions

- Does any live code still consume `prevBuild`/`prevVersion`? The upgrade path is commented out..
- `getViableBiomes` non-determinism: intended flavor, or a reproducibility hazard for terraforming?
