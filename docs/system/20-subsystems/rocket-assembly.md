---
id: rocket-assembly
owns: [tile/TileRocketAssemblingMachine.java, tile/TileUnmannedVehicleAssembler.java, util/StorageChunk.java, util/RocketEngineTally.java, ship/assembly/, ship/ShipAssembly.java]
entrypoints: [TileRocketAssemblingMachine#performFunction, TileRocketAssemblingMachine#scanRocket, TileRocketAssemblingMachine#assembleRocket, StorageChunk#cutWorldBB, StorageChunk#readFromNetwork]
depends-on: [rocket-entity, dimension-planets, api-public, network-wire, infrastructure-tiles, util-core]
depended-by: [rocket-entity, client-render, multiblock-machines]
contracts: [C1, C2, C3, C4, C5]
confidence: high
---

## Purpose

Turns a player-built block structure sitting on a launch/landing pad into a flyable rocket
entity, and provides the reusable "blob" container (`StorageChunk`) that captures the
structure's blocks/tiles, ships them over the wire, persists them, rebuilds them into a
dummy world for rendering/logic, and pastes them back when the rocket lands. Also runs the
GUI validation loop that tells the player why a structure is not yet a valid rocket.

## Responsibility boundary

Physical driver wiring follows C9 and [Ship drivers](ship-drivers.md): the scan distinguishes a
pilot seat from an inert AI core, and the assembly links every `FlightComputerLinked` component
to the hull's own computer. An already seated physical crew member is queued by UUID for seat
rebinding, just as the player is retained. This is hardware and passenger transport, not behaviour
selection `[V]` (`TileRocketAssemblingMachine.java:656`, `ShipAssembly.java:34`). The inert-core/seat native
Build-button path and NPC assembly handoff are exercised by `ShipDriversGroupTest` `[T]`.

`ShipAssembly.build` is the common operation for already built structures: all blocks in the
inclusive region must be observed, with exactly one flight computer and at most one pilot seat.
It checks substrate admission before linking each navigation computer and `FlightComputerLinked`
component by offset, records hull extent, hands the structure to the substrate, then queues its
seated player/NPC bodies against the returned ship identity. A substrate refusal returns absence
with a diagnostic; invalid or unobserved hardware throws before any component handover. `[V]`
(`ShipAssembly.java:34`). This operation assembles physical hardware; it supplies no doctrine,
energy, ammunition or equipment.

Complete satellite/packed-structure cargo enters every mass pass through
`WeightEngine#getTEWeight` and the satellite hatch's content provider
(util-core INV-WGT-11). Neither the pad scan nor packed mass recalculation adds
that payload a second time; packed stat recalculation reads the same provider.

Owns: pad-bounds detection, the block scan → `StatsRocket` computation, error-code gating,
the scan/build progress machine, world-cut/paste of the rocket blob, blob NBT + wire
serialization, blob-side wear/breakage/weight helpers, and the unmanned (station-deployed)
assembler variant.

Does NOT own: the `EntityRocket` / `EntityStationDeployedRocket` flight, orbit and
land logic (→ rocket-entity); the `StatsRocket` model and its own NBT keys (→ api-public);
`WeightEngine` mass tables (→ util-core); `TileGuidanceComputer` destination selection
(→ rocket-entity); `TileRocketMonitoringStation` / service-station infra (→
infrastructure-tiles); the packet transport layer (→ network-wire).

## Key types

| class | role |
|-------|------|
| `TileRocketAssemblingMachine` | Pad-based rocket builder tile: RF consumer, GUI, scan/build state machine, infra linking, `RocketLandedEvent` listener |
| `TileRocketAssemblingMachine.ErrorCodes` | Enum of scan verdicts; each maps to a localized GUI message. **Persisted by ordinal.** |
| `TileUnmannedVehicleAssembler` | Subclass building a station-deployed (descending) rocket from a vertical `blockStructureTower` cage; overrides bounds, scan, assemble; requires intake+fluid tank, no guidance |
| `StorageChunk` | `IBlockAccess`+`IStorageChunk`+`IWeighted`+`IBreakable` blob: block/meta arrays + tile list in a `WorldDummy`; capture, NBT, wire, paste, stat/wear helpers |
| `StorageChunk.WornTank` | Value struct (fuel type + worn fraction) for GUI damage view |

## Mechanics

**MECH-RASM-01 — Pad bounds detection.** `getRocketPadBounds` walks continuous
launch/landing-pad blocks in the tile's facing to size the pad, then scans the perimeter
for `blockStructureTower` columns to get height; returns `null` unless
`xSize/zSize ≥ MIN_SIZE(3)` and tower `≥ MIN_SIZE_Y(4)`. Caps at `MAX_SIZE(16)` /
`MAX_SIZE_Y(128)`. UV override uses a vertical tower cage and caps at `17`/`17`.
Trigger: GUI scan/build press, load, land. `TileRocketAssemblingMachine.java:735`,
`TileUnmannedVehicleAssembler.java:43`.

**MECH-RASM-02 — Block scan → StatsRocket.** `scanRocket` first tightens the pad AABB to
non-air, calls `verifyScan` (every column floor is a viable pad block), then per non-air
block accumulates engines and cores into one `RocketEngineTally` (MECH-RASM-10), fuel capacity per
fuel family, engine & seat locations, drilling power, mass in kg (via `WeightEngine` or `+1` when
`advancedWeightSystem` off), and detects guidance/satellite tiles. Blacklisted non-replaceable blocks set
`invalidBlock` and fire `PacketInvalidLocationNotify`. `TileRocketAssemblingMachine.java:365`.

- **MECH-RASM-03 — Error-code gating.** After accumulation, a single if/else ladder picks the
verdict: `INVALIDBLOCK` → `FLUIDINFUELTANKS` (a rocket's fuel tank holds fluid, INV-RASM-15; the UV
variant checks it in the same place) → `COMBINEDTHRUST` (engines of more than one tank role) → `NOGUIDANCE` →
`NOENGINES` (no thrust at all, or the launch gate says no — below) → `NOFUEL` (biprop needs both
tanks; a rocket whose engines have no tank of their role at all — INV-RASM-13) → `UNKNOWNPROPELLANTPAIR`
(a bipropellant craft while the configured fuels and oxidizers contain a pair with no row, C10 STAT-32;
the pair is named in the server log) → `SUCCESS`, a rocket's carrying the ascent forecast (C10 STAT-34)
that the screen shows as "short of orbit: climbs to Y … of …" when it would not reach the line. UV
variant replaces the guidance check with `NOINTAKE` and `NOTANK` gates and keeps its own fixed-climb
`NOFUEL` (128 blocks at 0.005 blocks/tick², the SD flight's), counted by the drain law; the budget
itself is pure (`api/propulsion/StationDeployedFuelBudget#reachesSwitchDistance`, in the pure module
root — `TileUnmannedVehicleAssembler#hasEnoughFuelUnmanned` computes the drain rate and asks it),
pinned by `StationDeployedFuelBudgetTest`.
`TileRocketAssemblingMachine#scanRocket`, `TileUnmannedVehicleAssembler#scanRocket` `[V]`.
**`NOENGINES` asks the launch gate (C10 STAT-29)**: `getThrust() <= 0 ||
!canLaunchFullFromHere()` (`TileRocketAssemblingMachine.java:685`, `TileUnmannedVehicleAssembler.java:388`),
where `canLaunchFullFromHere()` (`:276-278`) is `StatsRocket#canLaunch` on the scanned craft with its
tanks FULL (`StatsRocket#withTanksFull`) at the gravity of the world the assembler stands in
(`getGravityMultiplier` `:310`). It is not `getNeededThrust()` (`weight × minLaunchTWR`, strict, dry
weight), which would be a second copy of the gate and build crafts the launch then refuses full. The TWR readout
(`getThrustToWeightRatio` `:281-283`) shows the same full-tank, local-gravity ratio.

The range question is separate from that full-mass lift gate, and it is a forecast,
not a gate: whether full tanks can carry the craft to the line is computed by
`forecastFullFromHere`, the flight's own law over the scanned craft with its tanks
full (`StatsRocket#forecastAscent`; rocket-entity INV-RKT-27/28), and told to the
builder, so a craft too short of propellant still builds and the forecast says so
(INV-RASM-13). `NOFUEL` refuses presence alone: bipropellant thrust with no
bipropellant or no oxidizer capacity, or engines whose feed role no tank serves.
A propellant pair the table has no row for has no exhaust velocity and is refused
by name (`UNKNOWNPROPELLANTPAIR`, C10 STAT-32). None of this selects the player's
eventual fuel.

**MECH-RASM-04 — Scan/build progress machine.** `useNetworkData` id 0 (scan) / id 1 (build)
sets `totalProgress = buildSpeedMultiplier * volume/10`; `performFunction` (an RF op costing
`ENERGYFOROP`) ticks `progress` up to `totalProgress*MAXSCANDELAY`, then runs `scanRocket`
or `assembleRocket` on the server and resets. Energy-starved server pushes a `PacketMachine`
id 2 sync. `TileRocketAssemblingMachine.java:318`, `:1001`.

**MECH-RASM-05 — Assemble (world → entity).** `assembleRocket` re-scans, requires
`status==SUCCESS`, normalizes/guards the AABB (`FAIL_CUT` on degenerate), removes
replaceable blacklisted blocks, `StorageChunk.cutWorldBB` to lift the blob, spawns an
`EntityRocket` centred on the tight AABB, syncs via `PacketEntity`, links infrastructure,
sets `FINISHED`, and rescans. UV override spawns `EntityStationDeployedRocket`, sets
`forwardDirection`/`launchDirection=DOWN`, and rotates engine blocks to face forward.
`TileRocketAssemblingMachine.java:669`, `TileUnmannedVehicleAssembler.java:104`.

**MECH-RASM-06 — Blob capture / cut.** `StorageChunk.copyWorldBB` shrinks the box to
non-air, copies block+meta into 3-D arrays, deep-copies each tile via NBT (coords rebased
to blob origin, chisels-and-bits id remapped) into a fresh `WorldDummy`, classifying each as
inventory / fluid tile. `cutWorldBB` = copy + clear source inventories (dupe guard) + set
source to air + kill dropped items in a grown box. `StorageChunk.java:349`, `:441`.

**MECH-RASM-07 — Blob paste (land).** `pasteInWorld` writes every non-air block back at the
target origin, then re-applies each tile's NBT (coords re-offset) to the freshly created
tiles. `StorageChunk.java:754`.

**MECH-RASM-08 — Blob stat recompute.** `StorageChunk.recalculateStats` re-derives the same
thrust/fuel/weight/seat/drill/intake stats as the tile scan, but from inside the blob's own
`WorldDummy`, adds `liquidCapacity` (saturating at `Integer.MAX_VALUE`), applies per-motor
wear thrust penalty, and flags `hasServiceMonitor`. Used by the flying entity, not the tile.
`StorageChunk.java:169`.

**MECH-RASM-10 — One engine tally (shared).** All three scan paths feed `util/RocketEngineTally`:
per tank role it sums the motors' rated thrust (in `long`, after the blob's wear factor) and their
thrust over cycle fraction, so the role with the most thrust becomes the craft's engine feed with the
cluster's harmonic cycle fraction; it sums the thermal power of the nuclear cores whose column ends,
below, on a nuclear nozzle (C10 STAT-36; the SD rocket counts every core) and their mean temperature.
`StatsRocket` holds the rated thrust and the cores' power; the power cap `2ηP/v_e` is applied live by
`StatsRocket#getThrust`, because `v_e` follows the working fluid loaded (C10 STAT-30, STAT-32) `[V]`.

**MECH-RASM-09 — Wear / breakage (parts-wear system).** `damageParts` advances every part's
`IPartWear` stage (gated off entirely by `partsWearSystem`); `getBreakingProbability`,
`getWornTanks`, `hasCriticallyWornSeat`, `getWornPartDisplayStacks`, `getBrokenBlocks`
surface wear state for the flight/GUI. `StorageChunk.java:796`, `:909`, `:954`.

**MECH-RASM-14 — Infrastructure linking.** `onLinkComplete` registers an `IInfrastructure`
within 15 blocks into `blockPos` and links any rocket on the pad; `onLoad`, `update`
(retry loop, ≤15 tries), and `onRocketLand` (`@SubscribeEvent`) re-link and mark rockets to
monitoring stations. `TileRocketAssemblingMachine.java:1285`, `:1356`, `:1505`.

**MECH-RASM-11 — Blob rotation.** `rotateBy` remaps block/meta arrays and tile positions for
a facing (used when the SD assembler orients its descending rocket / entity load).
`StorageChunk.java:538`.

**MECH-RASM-12 — Blob wire transport.** `writeToNetwork`/`readFromNetwork` stream
size bytes + per-cell block-id(int)+meta(short) + per-tile compound tags + `hasServiceMonitor`
boolean; `writetiles`/`readtiles` do a tile-only delta update (positions matched, not
list-mutated, to avoid render-thread `ConcurrentModificationException`).
`StorageChunk.java:1133`, `:1178`, `:1061`.

**MECH-RASM-13 — a ship is not gated like a rocket.** A build with an
Advanced Flight Computer skips the tier-1 biprop-tank, COMBINEDTHRUST, NOENGINES and NOFUEL checks
(`TileRocketAssemblingMachine.java:730,754`) `[V]`; its scan surveys the blocks on the pad into a ship
readout (`ship-flight-model`) and sends it to whoever pressed Scan/Build (`:773`) `[V]`. If its
holdable upward thrust is below its weight in the local field, the first assemble WARNS (chat + GUI
line) and remembers the TWR; a press on the same build (same TWR) assembles it (`:865`) `[V]`. A
rocket keeps its hard refusal. e2e owed.

**MECH-RASM-15 — Block damage travels with the blob.** `copyWorldBB` harvests the box's damage
stages out of the world's `BlockDamageSavedData` into the blob's `DamageLayer`; `cutWorldBB` then
clears that box in the source world, so a stage is never in both places; the layer is saved under
`damageLayer`; `pasteInWorld` clears the destination's stage per placed block and then applies the
layer. A lifted rocket keeps its battle damage, and landing it on a damaged pad does not inherit the
pad's. `StorageChunk#copyWorldBB` / `#cutWorldBB` / `#readFromNBT` / `#pasteInWorld`;
`damage/DamageLayer.java` `[V]`.

**MECH-RASM-16 — A ship is assembled by a function of code, which the assembler only calls.**
`ship/assembly/ShipAssembly#build` turns the blocks standing in a region (corners inclusive) into one
tier-2 craft where they stand, with no pad and no assembler: it refuses a region the physics substrate
would drop (`VSIntegration.builtTier2ShipRefusal`), changing nothing in the world when it refuses;
otherwise it binds every `FlightComputerLinked` component and navigation computer in the region to the
computer by offset, records the hull's extent there (MECH-HYP-08), hands the region to
`VSIntegration.assembleBuiltTier2Ship`, and retains the seated player and NPC bodies against the
returned identity. The component rule — no flight computer, two of them, or two pilot seats
(`componentRefusal`, which the assembler's Scan asks too) — is asked by the caller before the hand-over.
The assembler keeps what is the pad's — its scan box, the rocket checks, the low-thrust warning, the
clean-up of replaceable blocks — and asks `ship/ShipAssembly#refusalOf` (the component rule plus the
substrate's limits, changing nothing) so its status names the reason before anything is handed over.
Code that builds a craft itself splits the same way: the archetypes (`CraftConstruction`) call `build`,
and the `ship-1` fixture command calls the older `ship/ShipAssembly#assemble`, which wraps the same
refusal door around its own hand-over. `ship/assembly/ShipAssembly.java`, `ship/ShipAssembly.java`,
`TileRocketAssemblingMachine#assembleRocket` `[V]`.

**MECH-RASM-17 — the torch carries the containment's gates.** A scanned build holding a plasma
torch motor is refused `PLASMATORCHNEEDSFLIGHTCOMPUTER` when it has no flight computer — the torch
is a power-limited divertor with a containment-capped flow, a drive only the ship flight model can
price — and, in the pad builder, `NOCONTAINMENT` when the chamber the torch's tile reads does not
close its coverage shortfall, the log naming the shortfall in units a player can place. The
station-deployed assembler refuses any torch outright: it flies the classic model. Both verdicts
are appended at the enum's tail, so no saved ordinal moves (State & persistence).
`TileRocketAssemblingMachine.java:764-774`, `TileUnmannedVehicleAssembler.java:353-357` `[V]`. The
chamber's geometry and coverage law is C32's, not this subsystem's.

- **MECH-RASM-18 — the screen's design bill and tank lines.** Beside the four build stats, the pad
builder's screen carries a half-scale column of its own: the tank lines — one per fuel type the
build has capacity for, `label: held/capacity mB` off the scan's own stats, hidden for a type with
no capacity — and the Δv line, the design bill's total for the craft standing on the pad, marked
`project` because the craft is not a ship yet and the figure is what its propellant would buy, not
what any flight has spent. The bill is the flight law's own composition over the scan's survey
(C10 STAT-50), never re-derived by the screen; the four states a scan can leave the line in are
NO_SHIP (a tier-1 build — the ascent forecast answers its question, MECH-RASM-03), UNMETERED,
NO_REGIMES and TOTAL, and a pass in flight shows `???` beside each line as it does beside the build
stats. The figures ride the screen's sync slots to every viewer of the open screen (slot 15 the
total, slot 16 the state), not only to the player who asked for the scan.
`TileRocketAssemblingMachine.java:904-921` (the bill), `:1421-1439` (tank lines), `:1446-1469` (the
Δv line), `:1512-1516` (the column), `:1634-1639` and `:1717-1721` (the sync slots) `[V]`. Pinned
by `RocketAssemblySmokeTest#theDeltaVTheScreenShowsIsTheFlightLawsDesignBillOfTheSameCraft` (the
figure is the law's, held against an independent composition over the same scan) and
`MachineGuiClientGroupTest#clickingScanPutsTheDesignBillAndTankFiguresOnTheRealScreen` (the lines
the player reads, through the client's half of the sync).

## State & persistence

Assembler-tile keys (`TileRocketAssemblingMachine.writeToNBT` / `readFromNBT`, `:845` / `:927`) and `StorageChunk` blob keys
(`:673` / `:718`, embedded in the `EntityRocket` NBT): see `C1-nbt-persistence` (rocket-assembly). Notes: `status` is
`ErrorCodes.ordinal()` — there is no migration, so reordering the enum silently reassigns saved verdicts, and a missing key
reads 0 = SUCCESS; `pwr`, `tik` and `id` are network-only (id 2/3 sync), never persisted; `scanTotalBlocks` ≤ 0 means idle.
`StorageChunk.mass` is the cached blob mass in kg, re-computed on scan but persisted as a `float` `[A]`; block data is indexed
`z + zSize*y + zSize*ySize*x`, and each entry of `tiles` carries vanilla `x`/`y`/`z` rebased to the blob origin; `damageLayer`
holds the blob's block-damage stages (MECH-RASM-15), absent ⇒ an undamaged blob.

## Invariants

- **INV-RASM-01 [T][BEH]** `getRocketPadBounds` returns `null` unless both horizontal sizes
  `≥ MIN_SIZE` and the tower `≥ MIN_SIZE_Y`. A missing cached pad cancels pending work when
  Scan/Build is accepted, when the tile loads, and before a work pass or build callback proceeds.
  A valid pad preserves pending work across a chunk reload. `TileRocketAssemblingMachine#getRocketPadBounds`,
  `#cancelWorkWithoutPad`, `#onLoad`, `#performFunction`, `#assembleRocket`, `#useAcceptedNetworkData`.
  The bounds rule is pinned by
  `RocketAssemblySmokeTest#aPadBelowEitherFloorIsNotTakenAndOneAtTheFloorsIs` (each floor one short is not
  taken, exactly at the floors is, through the screen's Scan). Downstream refusal and cancellation are
  exercised by `RocketAssemblySmokeTest#anAbsentPadStopsScanBuildAndTheBuildCallback`,
  `#aRejectedScanCancelsWorkThatLostItsPad` and `#loadingAnAssemblerKeepsWorkOnlyWithAValidPad`.
- **INV-RASM-02 [T][BEH]** A valid pad structure assembles to a spawned entity with a positive-axis
  storage chunk whose `storageChunkSize == sx*sy*sz`. `RocketAssemblySmokeTest.java:56`. Pinned by `RocketAssemblySmokeTest#fixtureRocketAssemblesToLiveEntity`, `RocketAssemblySmokeTest#rocketStorageChunkMatchesScanFootprint`.
- **INV-RASM-03 [T][BEH]** `scanRocket` gives a structure with no engine the `NOENGINES` verdict
  (`TileRocketAssemblingMachine.java:755`), and such a structure is not assembled. That
  `assembleRocket` itself also refuses any verdict other than `SUCCESS` is `[V]`
  (`TileRocketAssemblingMachine.java:675`): the test's assemble path refuses on the scan verdict
  before `assembleRocket` runs. Pinned by `RocketAssemblySmokeTest#invalidRocketMissingEngineFailsAssemblyWithReason`.
- **INV-RASM-04 [T][BEH]** The pad assembler spawns `EntityRocket` (never
  `EntityStationDeployedRocket`); the UV assembler spawns `EntityStationDeployedRocket`.
  `UvAssemblerOutputEntityClassTest.java:81,106`. Pinned by `UvAssemblerOutputEntityClassTest#rocketAssemblerProducesEntityRocketNotStationDeployed`, `UvAssemblerOutputEntityClassTest#uvAssemblerProducesEntityStationDeployedRocket`.
- **INV-RASM-05** — retired.
- **INV-RASM-06 [T][BEH]** With `rocketRequireFuel=false` no fuel check runs at assembly (no tank
  check, no pair check, no forecast) so a valid structure still assembles (never collapses to `NOFUEL`).
  `TileRocketAssemblingMachine#scanRocket`, `#forecastFullFromHere`. Pinned by
  `RocketRequireFuelDisableAssemblesTest#validRocketAssemblesWhenFuelNotRequired` and
  `RocketAssemblySmokeTest#bipropellantAssemblyNeedsBothTanksOnlyWhenFuelIsRequired` (the disabled-fuel
  scans: every tank combination, none included, assembles with the flag off, and that admission's
  witness breaks the early gate's own consultation of `rocketRequireFuel`).
- **INV-RASM-07 [T][BEH]** Wear accrual is single-gated by `partsWearSystem`: system on ⇒
  `damageParts` raises breaking probability > 0; system off ⇒ probability stays 0.
  `StorageChunk.java:796`; `WearAccrualDisableTest.java:76,81`. Pinned by `WearAccrualDisableTest#wearAccruesOnlyWhenSystemEnabled`.
- **INV-RASM-08 [V][SYS]** Blob NBT read reallocates `blocks`/`metas` from `xSize·ySize·zSize`
  using index `z + zSize*y + zSize*ySize*x`; write uses the identical formula ⇒ round-trip
  stable for a well-formed tag. `StorageChunk.java:666`, `:704`. FOR: save format: a built rocket reloads whole.
- **INV-RASM-09** — retired.
- **INV-RASM-10 [T][BEH]** `cutWorldBB` empties source inventories and kills dropped items before
  clearing blocks, preventing item duplication on capture. `StorageChunk.java:503`, `:525`. Two
  defences, each enough alone for an inventory: emptying stops a captured chest's own drop, and the kill
  of the item entities around the cut catches what a block that is no inventory ejects (a jukebox's
  record), where it is the only defence. Pinned by
  `RocketAssemblySmokeTest#aCargoChestCapturedByAssemblyLeavesNoCopyOnThePad` (witnessed by one record
  breaking both, each alone measured green) and
  `RocketAssemblySmokeTest#aRecordInACapturedJukeboxLeavesNoCopyOnThePad` (the kill alone).
- **INV-RASM-11 [T][BEH]** Biprop engines gate assembly on BOTH bipropellant and oxidizer capacity
  (`NOFUEL` otherwise), but only when `rocketRequireFuel` is on.
  `TileRocketAssemblingMachine#scanRocket` (`:759`, `:764`). The physical-reactant capacity gate is
  separate from the rocket's climb-range requirement. Pinned regions are the complete tank combination
  in `RocketAssemblySmokeTest#aBipropellantCraftCarryingOxidizerTooPassesTheFuelGate` and all four
  propellant/oxidizer tank combinations with the flag on and off in
  `#bipropellantAssemblyNeedsBothTanksOnlyWhenFuelIsRequired`.
- **INV-RASM-12 [A][BEH]** A structure flies with the stats its assembler showed: the scan on the pad
  tile, on the UV tile and `StorageChunk.recalculateStats` on the assembled craft agree for the same
  blocks. They are three implementations with nothing shared, so only a test holds them together.
  `StorageChunk.java:207`, `TileRocketAssemblingMachine.java:611`, `TileUnmannedVehicleAssembler.java:298`.
  The pad tile against `recalculateStats` is pinned by
  `RocketAssemblySmokeTest#theRocketAssemblersShownStatsAreTheStatsTheBuiltRocketComputes` (one structure).
  The UV tile disagrees on seats [V]: its scan reads the WORLD block above a seat, which under the UV
  builder's own gantry is a tower block, while the craft reads its own storage — the unmanned fixture shows
  0 seats before the build and 1 after it (measured 2026-10-26).
- **INV-RASM-13 [T][BEH]** The fuel checks at assembly are a ROCKET's only — a build with no Advanced
  Flight Computer: a rocket whose engines have no tank of their role is refused `NOFUEL`, and whether
  its tanks carry it to the line is a FORECAST it is told, never a refusal (C10 STAT-34). A ship is
  flown, and is a legitimate craft for flights that never leave the planet (maintainer 2026-10-05;
  the climb is the body's own line: 100 000 blocks on Earth). The biprop-tanks
  check (INV-RASM-11) still applies to both. `TileRocketAssemblingMachine#scanRocket`;
  `RocketRequireFuelDisableAssemblesTest#aShipIsNotHeldToTheClimbToOrbitThatARocketIs`.
- **INV-RASM-14 [T][BEH]** A figure the assembler's screen shows arrives WHOLE on the client. A window
  property carries 16 bits (`writeShort`, sign-extended on receipt), so each figure is sent as
  `ShortWireParts.PARTS` parts on ids `slot + part * SYNC_SLOTS` and folded back into a long, whatever
  order the parts arrive in; a thrust in newtons or a mass in kilograms wider than a short reads as the
  server computed it. `util/ShortWireParts`, `TileRocketAssemblingMachine` (the sync slots);
  `ShortWirePartsTest#aValueArrivesWholeThroughASixteenBitWireInAnyOrder`.
- **INV-RASM-15 [T][BEH]** A ROCKET whose fuel tanks hold fluid is refused `FLUIDINFUELTANKS` ("Empty the
  fuel tanks"), by both assemblers, whatever `rocketRequireFuel` says. A rocket fuel tank is a real holder
  (C10 STAT-44) because a SHIP burns from it, but a rocket burns its stats' propellant, loaded at the
  fuelling station; fluid left in a tank block would ride as weight no engine draws and come back when the
  rocket is taken apart. Refused rather than moved into the stats: the stats hold one fluid per role and a
  move would need a rule for tanks holding different ones; nothing poured is lost or weighed twice. For the
  same reason a rocket's fuel tanks are not its cargo tanks — a gas harvest never fills them and the
  unmanned assembler's `NOTANK` check does not count them (`StorageChunk#isLiquidContainerBlock`,
  `TileUnmannedVehicleAssembler#scanRocket`). A ship is not refused. `TileRocketAssemblingMachine#scanRocket`;
  `RocketRequireFuelDisableAssemblesTest#aRocketWhoseFuelTanksHoldFluidIsRefused`.

## Failure modes & edge cases

- `scanRocket` returning `null` on the ALREADY_ASSEMBLED fast path (`:381`) or UV incomplete
  path (`TileUnmannedVehicleAssembler.java:187`) — callers must null-check before build.
- Degenerate/inverted AABB ⇒ `FAIL_CUT`; `cutWorldBB` wrapped in `try/catch(Throwable)` to
  survive `NegativeArraySizeException` (`:658`). UV's catch silently `return`s without a
  status.
- `StorageChunk.isAirBlock` guards only the upper array bound, not negative coordinates
  — a vanilla `IBlockAccess` caller with a negative pos throws.
- Blob tile that throws during write is dropped and its cell zeroed (`:658`, `:1126`) —
  self-healing but silently lossy.
- `getBlockState`/`recalculateStats` loop uses `<= sizeX/Y/Z` (one past the array); bounds are
  masked by `getBlockState` returning AIR out of range (`:190`, `:516`).

- Rocket-stat accumulation (thrust/fuel/mass/seat/drill) is
  triplicated across `TileRocketAssemblingMachine.scanRocket:336`,
  `TileUnmannedVehicleAssembler.scanRocket:182`, and `StorageChunk.recalculateStats:169`;
  they already diverge (UV adds intake/fluid gates; blob adds wear penalty & liquidCapacity),
  so a balance change to one silently desyncs the others.
  **Partly resolved**: the engine and core leg is one `RocketEngineTally` (MECH-RASM-10); tanks,
  seats, drills and mass are still accumulated three times.
- `status` is persisted by `ErrorCodes.ordinal()`
  (`TileRocketAssemblingMachine.java:858`/`:935`) with no migration; reordering/inserting an
  enum constant reassigns every saved verdict, and a missing `status` key reads back as
  ordinal 0 = `SUCCESS` instead of `UNSCANNED`.
- `TileUnmannedVehicleAssembler.assembleRocket` catches a
  cut failure and `return`s without setting `ErrorCodes.FAIL_CUT`
  (`TileUnmannedVehicleAssembler.java:119`), unlike the parent (`:692`), so the GUI shows a
  stale status after a failed UV build.
- `StorageChunk.isAirBlock` (`:817`) checks only
  the upper array bound; a negative `BlockPos` from any `IBlockAccess` consumer throws
  `ArrayIndexOutOfBoundsException`.
- Service-monitor detection uses two different predicates:
  `state.getBlock()==blockServiceMonitor` in `copyWorldBB:399` vs
  `getUnlocalizedName().contains("servicemonitor")` in `recalculateStats:278`.
- `writeToNetwork` gates a debug `println` on
  `DimensionManager.getWorld(0).isRemote` (`:1135`), a hardcoded dim-0 assumption that NPEs
  if the overworld is unloaded.
- Blob `mass` persists as `float` NBT (`:647`); it is a
  derived stat recomputed on scan, so low risk, but it is a `float` in a persisted physics
  field per the wear/free-flight watch-list.

## Integration seams

- **Packets (C2):** sends `PacketInvalidLocationNotify` (own, registered) on blacklisted
  blocks; uses libVulpes `PacketMachine` (ids 0=scan,1=build,2=power/tick sync,3=rocket-id
  link) and `PacketEntity` for entity spawn sync. Tile update via vanilla
  `SPacketUpdateTileEntity` carrying full `writeToNBT`.
- **Events (C5):** `@SubscribeEvent onRocketLand(RocketLandedEvent)` — registered/unregistered
  on the Forge event bus in `onLoad`/`invalidate`/`onChunkUnload`.
- **Capabilities (C5):** consumes `CapabilityWear`/`IPartWear`, `CapabilityItemHandler`,
  `CapabilityFluidHandler` (to classify blob tiles and drive wear).
- **libVulpes seams:** extends `TileEntityRFConsumer`; implements `INetworkMachine`,
  `IModularInventory`, `IProgressBar`, `ILinkableTile`, `IButtonInventory`, `IDataSync`.
- **Registry (C3):** references blocks `blockLaunchpad`, `blockLandingPad`,
  `blockStructureTower`, `blockServiceMonitor`, and the fuel-tank / rocket-motor block
  families for stat classification.

## Config surface

Config: see `C4-config-surface`. The ascent forecast has no `orbit` key: its distance is the
assembler's world's transfer line, `DimensionManager.transferLineOf` (`metric-boundary` MECH-MET-02).

## Test coverage

| invariant | test:line |
|-----------|-----------|
| INV-RASM-02 | `RocketAssemblySmokeTest.java:56` |
| INV-RASM-03 | `RocketAssemblySmokeTest.java:33` |
| INV-RASM-04 | `UvAssemblerOutputEntityClassTest.java:59,81` |
| INV-RASM-06 | `RocketRequireFuelDisableAssemblesTest#validRocketAssemblesWhenFuelNotRequired`; `RocketAssemblySmokeTest#bipropellantAssemblyNeedsBothTanksOnlyWhenFuelIsRequired` (the disabled-fuel scans) |
| INV-RASM-07 | `WearAccrualDisableTest.java:76,81` |
| (stat/nbt) | `NuclearEngineRocketAssemblyTest`, `RocketAssemblerMiningDrillStatTest`, `ItemPackedStructureNbtRoundTripTest`, `RocketInfrastructureSmokeTest`, `ServiceStationFullRepairCycleTest` |

## Open questions

- `readtiles` (`:1061`) is a delta update whose commented-out list-clears leave a documented
  render-thread CME hazard — no test pins the concurrent path; is any caller still live?
- `lastRocketID` is written to NBT via `writeDataToNetwork` id 3 but never persisted nor read
  back on the tile side beyond the transient sync — intended lifetime unclear.
