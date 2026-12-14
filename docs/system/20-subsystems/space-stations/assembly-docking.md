# space-stations · assembly, docking, landing pads, orbital registry

How a station is built (`TileStationAssembler`), how modules join an existing station
(`SpaceStationObject.onModuleUnpack` + `TileDockingPort`), how rockets attach to it
(`TileLandingPad`), and how players enumerate/program orbital objects (`TileOrbitalRegistry`).

## Mechanics

### MECH-STN-16 — Station assembly
`TileStationAssembler extends TileRocketAssemblingMachine`. `canScan` requires a station-loader
block in slot 0, an `itemSpaceStationChip` in slot 1, and empty outputs (`TileStationAssembler.java:39-60`).
`scanRocket` shrinks the pad bounding box to the tight non-air AABB and sets status
`SUCCESS_STATION`/`EMPTY` (`:62-103`). `assembleRocket` re-scans, cuts the region into a
`StorageChunk` (`StorageChunk.cutWorldBB`, owned by rocket-assembly), and then branches on
`storedId` (`:107-159`):
- **new station** (`storedId == null`): create a `SpaceStationObject`, register it at
  `INVALID_PLANET`, emit an `itemSpaceStation` packed item stamped with the station id, **and** a
  fresh `itemSpaceStationChip` (slot 3) also carrying the id;
- **existing station** (a stored id from a re-inserted chip): emit only the packed item bound to
  the stored id.
`useNetworkData` captures `storedId` from the inserted chip's UUID on scan (0 ⇒ null,
`:219-231`). The packed structure is written via `ItemPackedStructure.setStructure`.

### MECH-STN-17 — Module unpack & docking alignment
`SpaceStationObject.onModuleUnpack(chunk)` pastes a module into the space world
(`SpaceStationObject.java:626-698`). On **first** unpack (`!created`) it pastes centred on the
station's spawn and flips `created`. On a **later** unpack it treats the chunk as a docking module:
it collects the chunk's `TileDockingPort`s, finds the first station-side dock whose stored id
matches a module dock's `targetId`, then rotates the chunk so the two ports face-align (using
`BlockFullyRotatable.FACING`), pastes it offset one block past the station port, and clears the two
mating port blocks so the modules merge. This is the only non-trivial geometry in the subsystem.

### MECH-STN-18 — Docking-port id pairing
`TileDockingPort` holds two strings: `myId` (this port's name) and `targetId` (the port it wants
to mate with). Placement calls registration through `BlockStationModuleDockingPort#onBlockPlacedBy`,
and tile `onLoad` also registers `(pos → myId)` through the same `addDockingPosition` writer;
`invalidate` unregisters (`BlockStationModuleDockingPort.java:56-62`, `TileDockingPort.java:130-165`). Both strings
are editable in-GUI (`ModuleTextBox`), synced with `PacketMachine` ids 0/1, and persisted as NBT
`myId`/`targetId` (omitted when empty). MECH-STN-17 consumes these ids to align modules.

### MECH-STN-19 — Landing-pad tile ↔ station registration & rocket link
`TileLandingPad extends TileInventoryHatch implements ILinkableTile`. Its 1-slot inventory holds a
libVulpes `itemLinker` targeting an infrastructure tile; setting/clearing the linker pushes
overridden landing coords (`orbit` altitude) onto any rocket in a ±1×2×1 box and toggles the pad's
auto-land flag (`TileLandingPad.java:242-274`). It subscribes three rocket events (C5) while it
stands in a world, and answers only rockets in THAT world (`isInMyWorld`, `:94`): on
`RocketLanded` it links connected infrastructure and, if a linker is present, overrides the
rocket's target coords; on `RocketPreLaunch` it re-applies the override; on `RocketDismantle`
(space dim only) it frees the pad (`setPadStatus(pos,false)`) (`:144-205`). `registerTileWithStation`
adds the pad to the station and marks it occupied if a rocket already sits on it; the `name`
textbox renames the pad or creates it (`:208-222,339-358`).

### MECH-STN-20 — Orbital-registry scan & chip write
`TileOrbitalRegistry` is a `TileMultiPowerConsumer` with two tabs (satellites / stations), a
scrollable list, a detail pane, and a chip in/out slot pair. **Scan** (network `NET_BUTTON_SCAN=13`)
rebuilds a server-authoritative cache: satellites from the effective dim's `DimensionProperties`
(`:245-321`), stations from `SpaceObjectManager.getSpaceObjects()`
(`:323-390`); it bumps `scanNonce` so the client knows the cache changed and can reopen the GUI
(`:1238-1250,1270-1283`). The satellite list itself is one rule, held in the mod's pure root
(`OrbitalRegistryList`): rows ordered by satellite id whatever order the scan visited them in, the
mining-mission entries (`asteroidMiner`/`gasMining`) never listed, and a rescan keeping the
selection only while the satellite it names is still listed, at its new place
(`satellite/OrbitalRegistryList.java:76-105`); the tile's scan resolves each row's figures (type-key
fallback chain, power, data) and stamps the GUI offset on the kept index — INV-STN-29.
**Write** (`NET_BUTTON_WRITE_CHIP=12`) enters `writeChipForCurrentTab`, which owns
both server-side admission and `checkWrite()` validation. A refusal returns without changing either
inventory slot. Station validation resolves the selected cached id against the current manager and
reads that station's current orbiting body: a scan is not authority for a deleted or unlaunched target
(`:460-546,583-592`). On the satellite
tab, programs an ID chip / ore-scanner for the selected satellite and stamps planet info; on the
station tab, stamps the selected station's id onto an `ItemStationChip` (`:548-577,597-607`). Selection is
click-driven with offsets `SAT_LIST_OFFSET=100` / `STATION_LIST_OFFSET=200`.

## State & persistence (NBT / wire — C1/C2)

- `TileStationAssembler`: `storedID` (long, omitted when null) + its 4-slot inventory.
- `TileDockingPort`: `myId`, `targetId` (strings). Sync via `SPacketUpdateTileEntity`
  (`writeToNBT`) and `PacketMachine` (ids 0/1, nbt key `id`).
- `TileLandingPad`: `infrastructureLocations` (int[3n]), `name`; `PacketMachine` id 0 renames.
- `TileOrbitalRegistry`: `satDimId`, `lastSatButton`, `selectedSatId` (long), `lastStationButton`,
  `selectedStationId`, `scanNonce`, plus list caches `satCache`
  (`id`,`dimId`,`registryKey`,`powerGen`,`powerStorage`,`maxData`,`generatesData`; rows are pure
  `OrbitalRegistryList.SatelliteRow`) and `stationCache`
  (`id`,`dimId`,`orbitingBodyId`,`anchored`,`mobile`,`freePads`); network nbt keys `tab`,
  `buttonSat`, `buttonStation` (`:1301-1380`). The cache is written into both the save NBT and the
  client-sync network NBT.

## Config surface

Config: see `C4-config-surface`.

## Invariants

- **INV-STN-22 [T][BEH]** A new station assembly registers a `SpaceStationObject` and emits a chip
  carrying its id; the id is unique and appears in the manager list
  (SpaceStationDepthTest; SpaceStationDepthTest:44-58). Pinned by `SpaceStationDepthTest#multipleStationsCoexistWithDistinctIds`.
- **INV-STN-23 [T][BEH]** A pad added to a station starts `occupied=false` and `allowAutoLand=false`,
  carries its supplied name `[V]` (`StationLandingLocation.java:7-13`, two unset booleans and the
  constructor's name; `SpaceStationObject.java:449-452`), and de-dups on `(x,z)` (SpaceStationDockUndockTest:185-196). Pinned by `SpaceStationDockUndockTest#addPadIsIdempotentForSamePosition`.
- **INV-STN-24 [T][BEH]** Dock claims the pad returned by `getNextLandingPad` and marks it occupied; a
  second dock with no other free auto-land pad fails; undock frees the pad and it can be reclaimed
  (SpaceStationDockUndockTest:110-159; SpaceStationPadPersistenceTest:116-124). Pinned by `SpaceStationDockUndockTest#dockClaimsAutoLandPadAndMarksOccupied`, `SpaceStationDockUndockTest#undockReturnsPadToFreePool`.
- **INV-STN-25 [T][BEH]** Pad ownership is per-station: station A never reports station B's pad —
  each station owns its own `spawnLocations` list (`SpaceStationObject.java:50,68`); a placed pad
  registers with the station whose cell holds it (`TileLandingPad.java:253-258`). Pinned by
  `SpaceStationDockUndockTest#aPadBelongsToTheStationItWasBuiltOn`.
- **INV-STN-26 [V][BEH]** Assembly refuses unless loader block + station chip present and outputs empty;
  a `NegativeArraySizeException` on cut sets `FAIL_CUT` rather than crashing
  (`TileStationAssembler.java:40-60,118-125`).
- **INV-STN-27 [T][BEH]** `TileOrbitalRegistry` chip writes only execute server-side and only when
  `checkWrite()` passes: output empty, exactly one compatible input chip, a currently existing selected
  target, and — for stations — a launched target. Refused writes return normally and preserve both
  slots. Accepted writes consume one chip and place a chip bound to the selected target in the output
  (`TileOrbitalRegistry.java:460-607`).
  Pinned by `OrbitalRegistryWriteGroupTest#eachRegistryWriteRequiresOneCompatibleChipAnEmptyOutputAndAValidTarget`
  and `MachineGuiClientGroupTest#aClientRegistryCannotProgramEvenACompatibleSelectedChip`.
- **INV-STN-28 [T][BEH]** Module docking (`onModuleUnpack`, not first unpack) mates two ports only when
  a station port's stored id equals a module port's `targetId`, then clears both port blocks
  (`SpaceStationObject.java:646-696`).
  Pinned by `SpaceStationDockUndockTest#stationModulesMateOnlyMatchingPortIdsAndRemoveBothPorts`.
- **INV-STN-29 [T][BEH]** The satellite list is one rule, not each registry's own: rows ordered by
  satellite id whatever order the scan visited them in, the mining-mission entries
  (`asteroidMiner`/`gasMining`) never listed, and a rescan keeps the selection only while the
  satellite it names is still listed, at its new place. The rule lives in the mod's pure root
  (`satellite/OrbitalRegistryList.java:76-105`); the tile's scan resolves each row's figures and
  stamps the GUI offset on the kept index (`TileOrbitalRegistry.java:245-321`). Pinned by
  `OrbitalRegistryListTest#theListIsOrderedByIdWhateverOrderTheScanVisitedIn`,
  `OrbitalRegistryListTest#miningMissionsAreNeverListed`,
  `OrbitalRegistryListTest#aRescanKeepsTheSelectionOnlyWhileItsSatelliteIsStillListed`.

## Failure modes & edge cases

- `onModuleUnpack` docking path assumes `srcTile`/`destTile` block states expose
  `BlockFullyRotatable.FACING`; a mismatched dock block would throw on `getValue` (`:668-669`).
  Not filed — the dock blocks are fixed by MECH-STN-18 registration.
- `TileOrbitalRegistry` persists a possibly-large `satCache`/`stationCache` into the tile's save
  NBT and into every client-sync packet; caches are cleared on `invalidate`
  (`:1485-1495`) but grow unbounded with world satellite/station count between scans. Bounded by object counts, not per tick.

## Test coverage (this cluster)

The clauses above name their exact verdict owners. Related persistence and landing-location tests
are routed through [the suite map](../test-suite-map.md); probe inputs are documented in
[the probe catalog](../stellurgytest-probe-catalog.md#station-module-and-registry-mechanics-inputs).
