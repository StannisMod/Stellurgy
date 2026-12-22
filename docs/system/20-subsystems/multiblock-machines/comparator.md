# Differential Comparator Instrument

Part of [multiblock-machines](./00-overview.md). Controller tile
`src/main/java/dev/stannismod/stellurgy/tile/multiblock/machine/TileComparatorController.java`,
controller block `src/main/java/dev/stannismod/stellurgy/block/BlockComparatorController.java`, pure
measurement model `src/pure/java/dev/stannismod/stellurgy/environment/ComparatorModel.java` (owned
by [environment](../environment.md)). Behavioural and system clauses, confidence tags and test
bindings are stated once by [C37](../../30-contracts/C37-the-comparator-instrument.md) (`CMP-1`…`CMP-25`);
this page describes the machine's structure and seams and cites those clauses rather than repeating
their thresholds.

## Purpose

A parametric gradiometer multiblock that integrates a differential gravity-gradient reading on the
space clock and writes `gravityGradient` (`RAW_READING`, `STOCHASTIC`) records onto a slotted
measurement carrier (`stellurgy:dataunit` or `stellurgy:memorycrystal`). Unlike the template
multiblocks in `00-overview.md`, it never swaps parts for hidden blocks: it measures the real blocks
standing on its arms and accepts a range of arm separations.

## Key types

| class | role |
|-------|------|
| `TileComparatorController` | controller tile: parametric formation check, 1-slot carrier `IInventory`, FE `IUniversalEnergy` buffer, power/space-clock window integration, plan/manual state, hatch port exchange, NBT |
| `BlockComparatorController` | `BlockTile` (`FACING` horizontal `meta & 3`, `STATE` bit 8); server `onBlockActivated` forwards to `handlePlayerUse` and opens no GUI (`BlockComparatorController.java:40-52`) |
| `ComparatorModel` | pure stateless reading model (`ComparatorModel.java:127-295,425-433`): noise floors, target-window solver, dynamic range check, `read` producing an `Outcome` (`record`, residual, uncertainty, signal state) |

Supporting plain blocks (`Stellurgy.java:1160-1163`, registry ids in C3): `comparatorarm` (reference
and measurement arm heads), `comparatorisolation` (reference-arm isolation units),
`comparatorrange` (measurement-arm dynamic-range modules); the beam is libVulpes
`libvulpes:structuremachine`, and ports are libVulpes `libvulpes:hatch` (meta 0 input, meta 1 output).

## Mechanics

### MECH-MBM-31 — Parametric formation and measured geometry

`attemptCompleteStructure` walks `front = getFrontDirection(state)` (`RotatableBlock` `FACING`), expects
an `comparatorarm` at `C + front`, and scans `d = 1 … max(2, comparatorMaxBaselineBlocks)` along
`-front` for the first `comparatorarm` at `d ≥ 2` with every cell `k = 1 … d-1` a
`libvulpes:structuremachine`; any other block (or an arm at `d = 1`) breaks the scan without forming.
If any checked cell's chunk is not loaded (`!world.isBlockLoaded(pos, false)`), `partChunkAbsent` is
set and the previous `isComplete()` is returned unchanged — an unloaded chunk never declares the
build broken and never forms an unseen build (`TileComparatorController.java:216-250`). Otherwise the
tile counts `comparatorisolation` on all six face neighbours of the reference arm and `comparatorrange`
on all six face neighbours of the measurement arm (`countComponentNeighbours`,
`TileComparatorController.java:274-275,350-359`), sets `baselineM = Math.sqrt(ref.distanceSq(meas))`
(`TileComparatorController.java:273`, metres — one block is one metre here, distinct from `METRES_PER_CHART_BLOCK`), and updates only
the controller's own `STATE` bit (`wantState = isComplete() && machineEnabled`, `TileComparatorController.java:288-291`). Any change
in formation, baseline, isolation, range or arm positions resets window progress (`TileComparatorController.java:281-286`).
Background re-checks run on `onAdjacentBlockUpdated`, `onLoad` (flagged for next tick) and every
`STRUCTURE_RECHECK_INTERVAL` (20 game ticks) ticks (`TileComparatorController.java:130-131,192-197,200-204,398-403`). Formation changes only
on this tile's check; clicking `machine try-complete` invokes the same method. Clauses `CMP-1`.

### MECH-MBM-32 — Carrier slot, player clicks and hatch ports

One carrier slot (`getSizeInventory() == 1`, `getInventoryStackLimit() == 1`,
`isItemValidForSlot` accepts `IMeasurementCarrier` stacks only,
`TileComparatorController.java:1042-1044,1118-1120,1144-1147`; exposed as
`CapabilityItemHandler.ITEM_HANDLER_CAPABILITY` via `InvWrapper` (`itemHandler` at `TileComparatorController.java:134`, capability in `TileComparatorController.java:1026-1039`)). Right-clicking
`BlockComparatorController` on the server calls `handlePlayerUse` and returns its boolean; there is no
GUI (`BlockComparatorController.java:40-52`; clause `CMP-2`).

`pumpPorts` runs at the end of every server `update()` after status selection
(`TileComparatorController.java:435,598-635`; clause `CMP-3`):

- **Intake** — only when `carrier` is empty AND `machineEnabled && isComplete()`: scans `getItemInPorts()`
  (libVulpes input hatches linked on adjacent faces by `linkHatches`/`integrateTile`,
  `TileComparatorController.java:361-373` and `TileMultiBlock.java:79-88,559-566`) and pulls one item from the first stack valid for
  slot 0 via `decrStackSize(i, 1)` into `setInventorySlotContents(0, pulled)`.
- **Hold while running** — a non-empty dock returns early when `machineEnabled && isComplete()` (`TileComparatorController.java:616-618`),
  so the same stick accumulates consecutive windows' records.
- **Discharge on stop/unformed** — when not running, only a carrier that already holds at least one
  `gravityGradient` sample (`carrierHasRaw`, `TileComparatorController.java:637-644`) is moved into the first empty slot of an
  `itemOutPorts` hatch, moving the stack itself and setting `carrier = ItemStack.EMPTY` (`TileComparatorController.java:622-634`).
  A stick with no `gravityGradient` record stays docked. Disconnected hatches are unlinked and
  `resetCache()` clears port lists on every formation check (`TileComparatorController.java:259-260`, `TileMultiBlock.java:340-345`).

### MECH-MBM-33 — Window integration on the space clock, controls and standing statuses

Status precedence in `update()` (`TileComparatorController.java:394-437`) is evaluated every server
tick after the structure check: `UNFORMED` (incomplete or `partChunkAbsent`) → `DISABLED`
(`!machineEnabled`) → `UNSUPPORTED_CONTROL` (current window control `REVERSED_CURRENT` or `DUMMY_LOAD`)
→ `NO_CARRIER` (dock empty) → `NO_POWER` (`batteries.getUniversalEnergyStored() < power`, where
`power = max(1, comparatorPowerPerTickRF)`). Only past all five does `integratePoweredTick` run
(`TileComparatorController.java:456-512`). Every pre-window branch calls `resetWindowProgress()` (`TileComparatorController.java:569-573`), which sets
`lastIntegratedSpaceTick = Long.MIN_VALUE` (unanchored) and zeroes `windowElapsedTicks` and
`plannedWindowTicks`. `setOperatingStatus` is also observed on change by a test-only hook.

Inside `integratePoweredTick` (`TileComparatorController.java:456-512`; clauses `CMP-4`, `CMP-5`, `CMP-6`, `CMP-8`, `CMP-9`):

1. `siteContext(nowSpaceTick)` is resolved per call (positions and arm axis are recomputed every
   call; the immutable `PlanetEnvironment` query is cached per controller while its derivation
   inputs stand — see MECH-MBM-35) — null means `NO_ENVIRONMENT` and immediate return without
   drawing power or crediting time.
2. `tAxial` is sampled from the site's tidal tensor along the arm axis; `lastSystematicFloorS2` is
   recomputed for preview/diagnostics (`TileComparatorController.java:467-468`).
3. Planned length `targetPlanned` is `byTarget.getAsLong()` from
   `ComparatorModel.windowTicksForTargetUncertainty` when `targetUncertaintyS2 > 0` (empty solver
   answer → `TARGET_UNATTAINABLE`, `resetWindowProgress()`, return before anchor or charge,
   `TileComparatorController.java:473-477`), else `max(1, dwellTicks)` (`TileComparatorController.java:479-481`).
4. First powered tick after (re)anchoring sets `lastIntegratedSpaceTick = nowSpaceTick` and returns
   with `windowElapsedTicks = 0` — anchoring charges nothing (`TileComparatorController.java:484-490`).
5. `delta = nowSpaceTick - lastIntegratedSpaceTick`: only `delta == 1` draws `power` FE once from
   `batteries`, increments `integrationTicksTotal` and `windowElapsedTicks` (`TileComparatorController.java:502-505`); `delta == 0`
   (standing clock) credits and charges nothing; `delta != 0 && delta != 1` (jump or reversal)
   re-anchors to `nowSpaceTick` and zeroes `windowElapsedTicks` (`TileComparatorController.java:492-501`).
6. When `windowElapsedTicks >= targetPlanned` the tile calls `finishWindow(site, windowElapsedTicks,
   nowSpaceTick, control, cfg)` (`TileComparatorController.java:507-511,518-556`). Both `MANUAL` and `PLAN` modes reach this one
   method under `currentWindowControl()` (`manualControl` in `MANUAL`; `planControls[floorMod(planStep,
   size)]` in `PLAN`, `TileComparatorController.java:576-584`). `finishWindow` calls `ComparatorModel.read` once; on `RECORDED` in
   `PLAN` mode only, `planStep = Math.floorMod(planStep + 1, planControls.size())` (`TileComparatorController.java:545-549`). A
   refused window leaves `planStep` standing. `setPlanControls` resets `planStep` to 0 (`TileComparatorController.java:880-888`);
   `setPlanMode` resets window progress on mode change (`TileComparatorController.java:827-836`); `setMachineEnabled(false)` resets
   window progress immediately (`TileComparatorController.java:809-811`).

### MECH-MBM-34 — Dynamic range and handoff to the carrier

Installed limit is `installedRangeLimitS2 = ComparatorModel.rangeLimitS2(rangeModules,
comparatorBaseRangeS2, comparatorRangePerModuleS2)` (`TileComparatorController.java:587-590`;
`ComparatorModel.java:155-160`). `ComparatorModel.read` refuses `OVER_RANGE` when `|yPhi| > rangeLimitS2`
strictly, returning `record() == null` and `residualS2() == yPhi` for diagnosis
(`ComparatorModel.java:275-280`). In `finishWindow` (`TileComparatorController.java:525-552`):

- `lastWindowStatus`, `lastWindowReason`, `lastWindowOverrange`, `lastWindowEndTick` and
  `lastWindowResidualS2` are written on every completed window.
- Only `RECORDED` calls `holder.recordMeasurement(stack, outcome.record())` on the docked
  `IMeasurementCarrier`, increments `recordsWritten` when the outcome is not `NO_IMPROVEMENT`
  (each `STOCHASTIC` record's meaning includes its `observedTick`, so distinct window end ticks are
  distinct retained samples — `MeasurementLog.java:173-181`), and updates the four `lastRecorded*`
  fields including `lastRecordedSignal = outcome.signalState().name()` (`TileComparatorController.java:531-549`).
- `overrangeRefusals` increments on `OVER_RANGE` only (`TileComparatorController.java:550-552`). Refusals never write to the
  carrier and never overwrite `lastRecorded*` (`CMP-7`, `CMP-10`).

### MECH-MBM-35 — Site environment mapping, readout signal and preview flags

`siteContext(tick)` (`TileComparatorController.java:656-698`) maps block geometry into the primary
body's `PlanetEnvironment` sampler frame (body-centred, z along spin axis, fixed to non-rotating axes):

- `cell` is `SpaceSlotPool.cellCoordFor(world.provider.getDimension())`; null (unbound slot or scratch
  store) returns null — no fallback to dimension 0 or a star (`CMP-9`).
- `primary` is `primaryBodyOf(reg, cell)`: highest-`massEarths` body with `definesFrame()`, else
  highest-`massEarths` non-`STAR` body (`TileComparatorController.java:720-736`). Null `primary`, missing `DimensionProperties`,
  empty `SatelliteLife.bodyEnvironment(...)` all return null. `SatelliteLife.bodyEnvironment` is
  called through `planetEnvironmentOf` (`TileComparatorController.java:700-717`), which caches the derived `PlanetEnvironment` in two `transient` instance fields keyed on body
  name and properties id, mass, radius, sidereal period and initial rotation angle, gas-giant and
  atmosphere flags, orbital distance and world seed. That is sound because `PlanetEnvironment.sample`
  (`PlanetEnvironment.java:72-100,123-125`) evaluates rotation and gravity at the `tick` passed to it (and `bodyEnvironment` itself takes no
  tick argument), whereas deriving the dipole tabulates 256 cutoff shells on every call.
- Midpoint in world blocks: `mx = (refX + measX + 1) / 2`, `my`, `mz` likewise, rounded with
  `Math.round` (`TileComparatorController.java:682-685`). Displacement from `primary` in chart blocks
  `apart = reg.absoluteOf(coord, tick) - primary.absoluteAt(tick)` becomes
  `positionM = (apart.dx, -apart.dz, apart.dy) · METRES_PER_CHART_BLOCK` (`TileComparatorController.java:686-688`).
- Arm direction `ref → meas` in world becomes `axisEnv = (wx, -wz, wy)` in environment axes (`TileComparatorController.java:690-693`);
  zero axis returns null.

`ComparatorModel.read` then samples at `positionM - s·n̂`, `positionM`, `positionM + s·n̂` with `s =
10 km` (`ComparatorModel.java:244-256`) and computes `value = yPhi` from `DifferentialResponse` under
`VacuumCalibration.UNIVERSE`, adding six conditions (`X_g`, `X_e`, `matterSystematic`,
`classicalAxialTidal` unquantified; `baseline` and `dwell` exact, `ComparatorModel.java:281-294`).

The readout's four `lastRecorded*` fields and `lastRecordedSignal` (`MEASURED_VALUE`,
`BEYOND_INSTRUMENT_RESOLUTION`, `NO_APPLICABLE_SIGNAL`, `NO_READING`, `ComparatorModel.java:425-433`)
change only on `RECORDED` and survive refusals and reloads (`CMP-12`). `sitePreview()` (`TileComparatorController.java:780-798`)
samples once live and reports `environmentAvailable`, `saddleQualifies` (`SaddlePredicate`),
`tailPresent`, `magneticFieldPresent`, `tAxialS2`, `tidalMagnitudeS2`, `pullMagnitudeMS2` for display
and probes — **none** of `saddleQualifies`/`tailPresent` gates integration or `ComparatorModel.read`.

## State & persistence

All tile keys are root-compound keys of the tile NBT (`writeToNBT` / `readFromNBT`,
`TileComparatorController.java:1224-1308`; full table in
[C1](../../30-contracts/C1-nbt-persistence.md), `CMP-11`):

- Carrier stack under `comparatorCarrier` (omitted when dock is empty), with its records inside its own
  `heldMeasurements` (`held-measurements` owns record NBT).
- Settings and counters: `comparatorEnabled`, `comparatorPlanMode`, `comparatorDwellTicks`,
  `comparatorTargetUncertainty`, `comparatorManualControl`, `comparatorPlanControls`,
  `comparatorPlanStep`, `comparatorStoredFe`, and the last-window / last-recorded / totals keys listed
  in C1.
- `readFromNBT` rebuilds the single `UniversalBattery` at `comparatorBatteryCapacityRF` and restores
  `comparatorStoredFe` into it (`TileComparatorController.java:1285-1288`), leaves missing `comparatorDwellTicks` at configured
  default and missing `comparatorPlanControls` at `[NOMINAL, FIELD_OFF]`, then calls
  `resetWindowProgress()` and sets `ticksSinceStructureCheck = 0` (`TileComparatorController.java:1306-1307`). Window progress and
  `lastIntegratedSpaceTick` are **never** written to NBT: a reloaded or re-logged machine always
  anchors afresh and integrates a full planned dwell from zero, while `machineEnabled` itself does
  round-trip (a reloaded enabled machine resumes integration on its next tick, from a fresh anchor).

## Invariants

- **INV-MBM-27 [V]** Formation checks write no structure block: `attemptCompleteStructure` only reads
  world block states and writes the controller's own `STATE` property; arms, beam and modules stay the
  blocks placed in the world (`TileComparatorController.java:212-294`, C37 `CMP-1`).
- **INV-MBM-28 [V]** The carrier is never duplicated by click, intake, discharge or window write:
  insert shrinks the held stack by one outside creative after setting one item in the dock
  (`TileComparatorController.java:1003-1008`); intake decrements the hatch stack by one (`TileComparatorController.java:607-610`); discharge moves the `carrier`
  reference itself and empties the dock (`TileComparatorController.java:625-627`); take-back clears the dock before adding one copy
  to the inventory (`TileComparatorController.java:1012-1017`); `finishWindow` writes back to slot 0 only the stack already in the dock
  (`TileComparatorController.java:532-539`). C37 `CMP-2`, `CMP-3`, `CMP-10`.
- **INV-MBM-29 [V]** Unpowered, disabled, unformed, unsupported-control and no-environment ticks never
  increase `integrationTicksTotal`, `windowElapsedTicks` or drain the battery: all of them sit inside
  the `delta == 1` branch reached only after every pre-window guard has returned
  (`TileComparatorController.java:410-433,459-463,473-477,492-501`), and every guard calls
  `resetWindowProgress()` (`TileComparatorController.java:569-573`). C37 `CMP-5`, `CMP-6`, `CMP-8`, `CMP-9`.
- **INV-MBM-30 [V]** A refused window never writes to the carrier and never changes
  `lastRecordedValue`, `lastRecordedUncertainty`, `lastRecordedSignal` or `lastRecordedTick`: all five
  writes sit inside `outcome.status() == RECORDED` (`TileComparatorController.java:531-549`), and `ComparatorModel.read` returns no
  record on `UNSUPPORTED_CONTROL`, `NO_ENVIRONMENT` or `OVER_RANGE`
  (`ComparatorModel.java:239-242,251-256,276-280`). C37 `CMP-7`, `CMP-8`, `CMP-9`, `CMP-12`.
- **INV-MBM-31 [V]** In `MANUAL` mode `planStep` never changes inside `finishWindow`; in `PLAN` mode it
  advances modulo `planControls.size()` only inside the `RECORDED` branch, and the plan control a
  window runs is `planControls[floorMod(planStep, size)]` (`TileComparatorController.java:576-584,545-549`). C37 `CMP-4`.
- **INV-MBM-32 [V]** An unbound or scratch slot world never borrows another world's environment:
  `siteContext` returns null when `SpaceSlotPool.cellCoordFor(dim)` is null or the cell's own
  `bodiesAt(cell)` primary has no usable environment (`TileComparatorController.java:657-680`), and `integratePoweredTick` maps null
  straight to `NO_ENVIRONMENT` before anchoring or charging (`TileComparatorController.java:459-463`). C37 `CMP-9`.

## Failure modes & edge cases

- **Chunk unloaded behind the arms** — formation stands as it was (`partChunkAbsent` flag on the live
  instance; `isComplete()` unchanged), status reports `UNFORMED` only if `isComplete()` or arm fields
  say so — `update()` checks `partChunkAbsent` in its `UNFORMED` branch (`TileComparatorController.java:410`) and resets progress,
  without clearing measured baseline until a loaded-chunk check unforms the build.
- **More than five components requested on an arm** — impossible on a straight build without placing
  over the controller or beam; `countComponentNeighbours` simply counts what stands on all six faces
  (a non-straight build that crowds faces is counted as found, never clamped to five).
- **Plan list emptied or corrupted in NBT** — `readFromNBT` drops unknown control names and refills an
  empty list with `[NOMINAL, FIELD_OFF]` (`TileComparatorController.java:1274-1283`); `setPlanControls` rejects an empty list with
  `IllegalArgumentException` (`TileComparatorController.java:881-883`). `currentWindowControl` falls back to `manualControl` only if
  an empty list somehow stood (`TileComparatorController.java:578-580`).
- **Battery capacity re-read on reload** — `readFromNBT` rebuilds the battery at the CURRENT config's
  `comparatorBatteryCapacityRF` (`TileComparatorController.java:1285-1288`): a config capacity lowered between save and load clamps
  stored energy to the new capacity (battery's own setter).

## Integration seams

- **Block & TE registration:** `Stellurgy.java:709` (`StellurgyComparatorController`), `Stellurgy.java:1407-1410`
  (four blocks); holders in `StellurgyBlocks.java:19-25`. Recipes are four survival-obtainable JEI-visible
  JSON recipes (`assets/stellurgy/recipes/comparator*.json`), always registered (not config-gated).
- **Energy:** `IUniversalEnergy` (`canReceive`/`canExtract` both true, `TileComparatorController.java:1212-1214,1217-1219`);
  internal buffer is a `MultiBattery` of one `UniversalBattery` (`TileComparatorController.java:133,186`), drained via
  `batteries.extractEnergy` inside `integratePoweredTick` only (`TileComparatorController.java:502`).
- **Multiblock base (`libVulpes`):** extends `TileMultiBlock` (`isComplete()`, `setComplete`,
  `resetCache`, `getItemInPorts`/`getItemOutPorts`, `integrateTile`); overrides
  `attemptCompleteStructure`, `constructionRequirements` (`TileComparatorController.java:301-329`, blueprint for current arm
  separation or minimum `d = 2` when unformed), `deconstructMultiBlock` (`TileComparatorController.java:332-348`), `getStructure`
  returns no fixed template (parametric build).
- **Capability / network:** `IItemHandler` capability via `InvWrapper`; `notifyBlockUpdate` on
  `operatingStatus`/`lastWindowStatus`/`lastWindowOverrange`/`windowElapsedTicks` change
  (`TileComparatorController.java:441-450`) and standard `TileMultiBlock` update tag. No Stellurgy packet is registered for it and
  it has no GUI or console block yet (`CMP-25` is `[PLANNED]`).
- **Space clock & universe:** `SpaceSubsystem.spaceClock()` read once per tick (`TileComparatorController.java:405`), physical
  seconds per environment tick `AstronomicalBodyHelper.SECONDS_PER_TICK` (3.6 s), passed into
  `ComparatorModel.read` (`TileComparatorController.java:520-523`); `SpaceSlotPool.cellCoordFor`, `UniverseRegistry`,
  `DimensionManager`, `SatelliteLife.bodyEnvironment` (`TileComparatorController.java:657-680`).
- **Unbuilt in this wave (named by C37 `CMP-24`/`CMP-25` `[PLANNED]`):** radio copy of a stick's series
  over a station communications network (no network carrier is written here — no NBT teleport stands
  in for it), and Tier-1 station deployment plus its console GUI. No client-input-pipeline e2e covers
  this machine in this commit: what is built is server-side build, ports, window, carrier-series and
  persistence mechanics pinned by the booted server mechanics group `ComparatorGroupTest` (server
  `block activate` drives `Block#onBlockActivated` directly with a Forge `FakePlayer`), and the pure
  model by `ComparatorModelTest`; the player path from client mouse/keyboard input through packets to
  a deployed station comparator belongs with the `CMP-25` station deployment/console e2e that C37
  marks `[PLANNED]`.

## Config surface

Category `"Comparator Instrument"` (`StellurgyConfiguration.java:56`, fields `StellurgyConfiguration.java:296-336`, disk reads
`StellurgyConfiguration.java:1244-1251`; all `needsSync=false` by default `StellurgyConfiguration.java:1694` — server reads its own values; rows and neutral
values in [C4](../../30-contracts/C4-config-surface.md)):
`comparatorLeakFractionBase`, `comparatorBaseRangeS2`, `comparatorRangePerModuleS2`,
`comparatorDefaultDwellTicks` (applied when a tile is constructed or its NBT lacks the key),
`comparatorPowerPerTickRF`, `comparatorBatteryCapacityRF` (applied at construction and on
`readFromNBT` battery rebuild), `comparatorMaxBaselineBlocks` (read on every structure check),
`comparatorArmMassKg` (read on every window's `ComparatorModel.read`).

## Test coverage

Clauses and methods are owned by [C37](../../30-contracts/C37-the-comparator-instrument.md) and checked by
`checkTestBindings`: `CMP-1`…`CMP-12` by the server mechanics group `ComparatorGroupTest` (one boot
group on a shared server, each scenario on its own slot world unloaded (`space unload`) and its
persisted slot store deleted (`space delete-store`) in `finally`),
`CMP-13`…`CMP-23` by `ComparatorModelTest` (pure unit tier with an analytic first-principles oracle),
`CMP-24`…`CMP-25` `[PLANNED]`. Invariants `INV-MBM-27`…`INV-MBM-32` are code-verified (`[V]`) statements
of the same mechanics pinned by those clause tests; `Test-suite-map` indexes the two test classes.
