# infrastructure-tiles / fueling & loaders

The transfer stations that move fuel, items and fluids between world storage and a linked
rocket. All are `IInfrastructure` with `disconnectOnLiftOff()==true`.

## Key types

| class | role |
|-------|------|
| TileFuelingStation | RF+tank consumer; fills rocket fuel/oxidizer/working-fluid tanks; locks rocket fluids |
| TileRocketLoader | pushes items from own inventory → rocket cargo tiles |
| TileRocketUnloader | subclass; pulls items rocket → own inventory (insert/extract flipped) |
| TileRocketFluidLoader | pushes fluid own tank → rocket fluid tiles |
| TileRocketFluidUnloader | subclass; pulls fluid rocket → own tank (`setOutputOnly`) |

## Mechanics

- **MECH-INFRA-12 — Fuel transfer & fluid lock-in.** `TileFuelingStation.performFunction`
  (throttled `OP_THROTTLE_TICKS`, tunable) picks the first matching rocket tank
  (oxidizer → bipropellant → monopropellant → nuclear-working) with room and transfers up
  to one pour step — `fuelPointsPer10Mb` fuel points (the config's historic unit, 10 mB
  each) per tick, gathered over the throttle width (C4; default 25 = 250 mB/tick,
  ruling 2026-12-13) — draining exactly the delta the rocket accepted. If the rocket's
  fuel/oxidizer/working fluid is still `"null"`, the first compatible station fluid
  *locks* the rocket's `stats.set*Fluid`.
  [V TileFuelingStation.java:201-348, 354-358]
- **MECH-INFRA-13 — Fueling redstone semantics.** Emits redstone (via
  `BlockTileRedstoneEmitter`, duplicate-suppressed by `lastRs`) when the tank fluid is
  *relevant* to the rocket but the rocket is *full*; `fuelingActive` arms only while there
  is room and is deliberately **not persisted** (re-derived in `onLoad`).
  [V TileFuelingStation.java:91-106, 205-219, 662-683, 736-754]
- **MECH-INFRA-14 — Bucket intake.** A 10-tick poll and `setInventorySlotContents` drain
  fluid containers from input slot 0 into the internal tank via
  `FluidUtils.attemptDrainContainerIInv`; `getSlotsForFace(DOWN)` exposes output slot 1.
  [V TileFuelingStation.java:177-187, 499-518, 621-627]
- **MECH-INFRA-15 — Item loader transfer.** `TileRocketLoader.update` (throttled
  `TRANSFER_INTERVAL_TICKS`, `MAX_TRANSFER_PER_OPERATION` per op, both tunable) does a
  simulate-then-commit `ItemHandlerHelper` insert into rocket inventory tiles (skipping
  guidance/satellite hatches), one transfer per operation. It uses its **own**
  `InvWrapper(inventory)` handler, explicitly bypassing the libVulpes capability which
  "returns the EmbeddedInventory". [V TileRocketLoader.java:59-120, 172-268]
- **MECH-INFRA-16 — Loader redstone + input gate.** `redstoneState` reflects "rocket has
  no empty slot" (loader) / "rocket empty" (unloader); an independent `inputRedstoneState`
  + per-side `ModuleBlockSideSelector` gate *whether* transfer is allowed. Loader default
  `inputstate=OFF` means always-allowed; when a redstone-input side is chosen, transfer
  needs strong power on that side. [V TileRocketLoader.java:164-268, 383-390]
- **MECH-INFRA-17 — Fluid loader/unloader transfer.** `TileRocketFluidLoader.update`
  drains own tank → best-fill rocket fluid handler (any side), one accepted transfer per
  `TRANSFER_INTERVAL_TICKS`; the unloader flips direction (rocket → own tank) via
  `setOutputOnly(true)`. Both probe a 1-mB sample to set the redstone "full/empty" signal
  and notify the rocket with `PacketEntity(rocket, 9987)`. [V TileRocketFluidLoader.java:180-235; TileRocketFluidUnloader.java:59-115]
- **MECH-INFRA-18 — Depot pull.** Rulings 2026-12-13, 2026-12-14: while a rocket is linked and the
  station's own buffer cannot cover one pour step, `TileFuelingStation.update` (same
  throttle cadence as the pour, ahead of the RF gate) tops the buffer from liquidtank
  columns orthogonally adjacent to the station — so fuelling is bounded by the depot, not
  by the buffer's 5,000 mB. Only fluid the linked rocket accepts and still has room for
  moves, only into an empty or same-fluid buffer, only the shortfall — and the shortfall
  itself is capped at the craft's remaining room for that fluid (`rocketRoomForFluid`), so
  the depot loses exactly the craft's fill: a craft whose fills run off the step grid (a
  column member's tail leaves a boundary pour short) strands nothing in the buffer. The
  adjacent tank is the column's mouth (columns drain top-down), and excess the buffer
  refuses is handed back. Free by pipe parity — the RF-priced operation is the
  rocket-facing pour, not this move. [V TileFuelingStation.java:189-195, 360-411, 454-495]

## State & persistence

NBT keys: see `C1-nbt-persistence` (fueling-and-loaders). Notes: `masterPos` only if `hasMaster()`; `state`, `inputstate` and `bytes`
are wire-only (loader `readDataFromNetwork`); item/fluid loaders also persist the `ModuleBlockSideSelector` per-side states through
`sideSelectorModule.write/readToNBT`; the fueling tank/inventory persist via the libVulpes parent (`TileInventoriedRFConsumerTank`).
[V TileRocketLoader.java:370-390; TileFuelingStation.java:662-683]

## Invariants

- **INV-INFRA-11 [T][BEH]** With `state=ON`, `setRedstoneState(true)` emits and
  `setRedstoneState(false)` does not; `INVERTED` flips it. [T RocketLoaderRedstonePolarityTest.java:84-98] Pinned by `RocketLoaderRedstonePolarityTest#onStateEmitsRedstoneWhenConditionTrue`, `RocketLoaderRedstonePolarityTest#onStateStaysOffWhenConditionFalse`, `RocketLoaderRedstonePolarityTest#invertedStateFlipsTruthOutput`, `RocketLoaderRedstonePolarityTest#invertedStateFlipsFalseOutput`.
- **INV-INFRA-12 [T][BEH]** A powered fueling station adjacent to a rocket transfers fuel: the
  station tank drops and the rocket's fuel rises.
  [T RocketInfrastructureSmokeTest.java:31] Pinned by `RocketInfrastructureSmokeTest#stationDrainsTankAndRocketFuelRisesAfterLinkAndTick`.
- **INV-INFRA-13 [T][BEH]** The fluid loader actively transfers fluid into a rocket fluid tile
  when allowed. [T FluidLoaderActiveTransferTest.java] Pinned by `FluidLoaderActiveTransferTest#loaderTransfersOxygenIntoRocketStorageLiquidTanks`.
- **INV-INFRA-14 [T][BEH]** The item unloader actively pulls items out of a rocket.
  [T RocketItemUnloaderActiveTransferTest.java] Pinned by `RocketItemUnloaderActiveTransferTest#unloaderPullsItemsFromRocketStorage`.
- **INV-INFRA-15 [T][BEH]** Item transfer is simulate-then-commit and clamped to `accepted`,
  with a put-back fallback, so items cannot duplicate under a well-behaved handler.
  [V TileRocketLoader.java:233-257] Pinned by
  `RocketLoaderPartialAcceptanceTest#simulationPrecedesCommitAndOnlyAcceptedItemsAreOffered` and
  `RocketLoaderPartialAcceptanceTest#fullPartialAndRefusedAcceptanceConserveEveryItem`: actual cargo
  accepts the full offer, only part of it, or nothing; the observed simulation precedes any commit,
  the committed offer is limited to acceptance, and the receiver gains exactly what the loader loses.
  Independent over-extraction and missing put-back controls establish the conservation safeguard.
- **INV-INFRA-16 [T][BEH]** Fueling drains exactly the accepted delta
  (`max(0, ret-before)`, falling back to `min(toOffer, ret)`), never more than the tank
  holds. [V TileFuelingStation.java:318-348] Pinned by
  `NuclearEngineRocketAssemblyTest#aNormallyFuelledNuclearCraftReachesTheNativeOrbitLine`:
  the craft's tanks read exactly their capacity after the depot pour — an over-drain or an
  under-drain both show as amount ≠ capacity — and `EconomicProbeExpeditionE2ETest` walks
  the player's own depot-fuelled path to the same full-tank state.
- **INV-INFRA-17 [T][BEH]** The depot pull never destroys or mis-files depot fluid: it
  moves at most the pour-step shortfall — itself capped at the craft's remaining room past
  the buffer, so the depot loses exactly the craft's fill (ruling 2026-12-14) — refuses
  fluids the linked rocket cannot accept or cannot fit, and hands back any excess the
  buffer refused. [V TileFuelingStation.java:372-411, 454-495] Pinned by
  `NuclearEngineRocketAssemblyTest#aNormallyFuelledNuclearCraftReachesTheNativeOrbitLine`:
  the depot's mouth holds the column's exact remainder, the pull having taken exactly the
  craft's fill and no drop more.

## Failure modes & edge cases

- Loaders cast the linked base to `EntityRocket`; safe because the only station-deployed
  variant `EntityStationDeployedRocket extends EntityRocket`.
  [V TileRocketLoader.java:342; EntityStationDeployedRocket.java:54]
- `TileRocketFluidUnloader` imports the optional GalactiCraft
  `PacketEntityUpdate` (unused) — harmless (no classload) but an accidental soft-dep
  smell. [V TileRocketFluidUnloader.java:3] (unconfirmed).
- Fueling `fuelingActive` not persisted: after reload the station idles until `onLoad`
  re-arms from tank contents — matches original continuous behaviour by design.
  [V TileFuelingStation.java:651]

## Integration seams

Blocks: `StellurgyBlocks.blockLoader` (BlockStellurgyHatch) and `blockFuelingStation`
(BlockTileRedstoneEmitter) drive redstone output (C3). Packets: `PacketMachine`,
`PacketEntity` id 9987, `PacketHandler` (C2). Caps: `ITEM_HANDLER`, `FLUID_HANDLER` (C5).

## Config surface

`fuelPointsPer10Mb` (int, C4) is the pour rate in the config's historic fuel points —
10 mB each — per tick (default 25 = 250 mB/tick, one pour step per throttle pass; it
loads from the config file in the ROCKET family, beside `canBeFueledByHand`, so the
entry appears in every generated config — C4 holds the row); setting it to 0 stops fuel
accrual while the redstone "relevant/full" signalling still runs. Throttle/interval
constants are `tunable`.

## Test coverage

INV-INFRA-11 → RocketLoaderRedstonePolarityTest:84-98 · INV-INFRA-12 →
RocketInfrastructureSmokeTest · INV-INFRA-13/14 → FluidLoaderActiveTransferTest,
RocketItemUnloaderActiveTransferTest · INV-INFRA-15 → RocketLoaderPartialAcceptanceTest ·
INV-INFRA-16/17 → NuclearEngineRocketAssemblyTest#aNormallyFuelledNuclearCraftReachesTheNativeOrbitLine
(the craft full to its exact capacity and the depot's mouth holding the column's exact
remainder), EconomicProbeExpeditionE2ETest (the player's own depot-fuelled flight).
