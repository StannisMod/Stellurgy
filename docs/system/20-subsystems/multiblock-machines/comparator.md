# Differential Comparator Instrument

Part of [multiblock-machines](./00-overview.md). Controller tile
`src/main/java/dev/stannismod/stellurgy/tile/multiblock/machine/TileComparatorController.java`,
controller block `src/main/java/dev/stannismod/stellurgy/block/BlockComparatorController.java`, pure
measurement model `src/pure/java/dev/stannismod/stellurgy/environment/ComparatorModel.java` and
trigger law `src/pure/java/dev/stannismod/stellurgy/environment/EventTriggerLaw.java` (owned
by [environment](../environment.md)). Behavioural and system clauses, confidence tags and test
bindings are stated once by [C37](../../30-contracts/C37-the-comparator-instrument.md) (`CMP-1`…`CMP-30`);
this page describes the machine's structure and seams and cites those clauses rather than repeating
their thresholds.

## Purpose

A parametric gradiometer multiblock that integrates a differential gravity-gradient reading on the
space clock and writes `gravityGradient` (`RAW_READING`, `STOCHASTIC`) records onto a slotted
measurement carrier (`stellurgy:dataunit` or `stellurgy:memorycrystal`). Unlike the template
multiblocks in `00-overview.md`, it never swaps parts for hidden blocks: it measures the real blocks
standing on its arms and accepts a range of arm separations. Besides the manual and plan window
modes it can record `TRIGGERED`: windows open and close on the site's own local magnetic field,
with no schedule, event id or site predicate consulted. A deployed controller holds its own chunks,
slot and ship alive while it works (`CMP-25`).

## Key types

| class | role |
|-------|------|
| `TileComparatorController` | controller tile: parametric formation check, 1-slot carrier `IInventory`, FE `IUniversalEnergy` buffer, power/space-clock window integration, manual/plan/triggered state, hatch port exchange, survival holds, NBT |
| `BlockComparatorController` | `BlockTile` (`FACING` horizontal `meta & 3`, `STATE` bit 8); server `onBlockActivated` forwards to `handlePlayerUse` and opens no GUI (`BlockComparatorController.java:40-52`) |
| `ComparatorModel` | pure stateless reading model (`ComparatorModel.java:127-295,435-443`): noise floors, target-window solver, dynamic range check, `read` producing an `Outcome` (`record`, residual, uncertainty, `xGS4PerM2`/`xET2PerM2` regressors, signal state) |
| `EventTriggerLaw` | pure trigger/release/refractory law over the instrument's own observed field magnitudes (`EventTriggerLaw.java:15-117`; `CMP-28`) |

Supporting plain blocks (`Stellurgy.java:1162-1164`, registry ids in C3): `comparatorarm` (reference
and measurement arm heads), `comparatorisolation` (reference-arm isolation units),
`comparatorrange` (measurement-arm dynamic-range modules on the arm's faces); the beam is libVulpes
`libvulpes:structuremachine`, and ports are libVulpes `libvulpes:hatch` (meta 0 input, meta 1 output).
As an item, `comparatorrange` also registers in `SatelliteRegistry` with `Property.RANGE` (`Stellurgy.java:916`): installed inside a satellite chassis slot 1..6 it widens that satellite's orbital differential range, a role separate from this machine's neighbour count (satellite `MECH-SAT-35`, C4 `satelliteDifferentialRangePerModuleS2`).

## Mechanics

### MECH-MBM-31 — Parametric formation and measured geometry

`attemptCompleteStructure` walks `front = getFrontDirection(state)` (`RotatableBlock` `FACING`), expects
an `comparatorarm` at `C + front`, and scans `d = 1 … max(2, comparatorMaxBaselineBlocks)` along
`-front` for the first `comparatorarm` at `d ≥ 2` with every cell `k = 1 … d-1` a
`libvulpes:structuremachine`; any other block (or an arm at `d = 1`) breaks the scan without forming.
If any checked cell's chunk is not loaded (`!world.isBlockLoaded(pos, false)`), `partChunkAbsent` is
set and the previous `isComplete()` is returned unchanged — an unloaded chunk never declares the
build broken and never forms an unseen build (`TileComparatorController.java:260-303`). Otherwise the
tile counts `comparatorisolation` on all six face neighbours of the reference arm and `comparatorrange`
on all six face neighbours of the measurement arm (`countComponentNeighbours`,
`TileComparatorController.java:327-328,419-428`), sets `baselineM = Math.sqrt(ref.distanceSq(meas))`
(`TileComparatorController.java:326`, metres — one block is one metre here, distinct from `METRES_PER_CHART_BLOCK`), and updates only
the controller's own `STATE` bit (`wantState = isComplete() && machineEnabled`, `TileComparatorController.java:342-345`). Any change
in formation, baseline, isolation, range or arm positions resets window progress AND trigger state
(`TileComparatorController.java:334-340`). Background
re-checks run on `onAdjacentBlockUpdated`, `onLoad` (flagged for next tick) and every
`STRUCTURE_RECHECK_INTERVAL` (20 game ticks) ticks (`TileComparatorController.java:130-131,192-197,200-204,472-477`). Formation changes only
on this tile's check; clicking `machine try-complete` invokes the same method. Clauses `CMP-1`.

### MECH-MBM-32 — Carrier slot, player clicks and hatch ports

One carrier slot (`getSizeInventory() == 1`, `getInventoryStackLimit() == 1`,
`isItemValidForSlot` accepts `IMeasurementCarrier` stacks only,
`TileComparatorController.java:1643-1645,1688-1700,1745-1748`; exposed as
`CapabilityItemHandler.ITEM_HANDLER_CAPABILITY` via `InvWrapper` (`itemHandler` at `TileComparatorController.java:156`, capability in `TileComparatorController.java:1623-1640`)). Right-clicking
`BlockComparatorController` on the server calls `handlePlayerUse` and returns its boolean; there is no
GUI (`BlockComparatorController.java:40-52`; clause `CMP-2`). The full click grammar — carrier
dock/retrieve, sneak mode cycling `MANUAL → PLAN → TRIGGERED → MANUAL`, non-carrier power toggle,
chat readout on every other click — is `handlePlayerUse` (`TileComparatorController.java:1500-1544`),
and each click that is not a pure refusal sends the chat readout `sendReadout`
(`TileComparatorController.java:1558-1593`).

`pumpPorts` runs at the end of every server `update()` after status selection
(`TileComparatorController.java:516-517,829-866`; clause `CMP-3`):

- **Intake** — only when `carrier` is empty AND `machineEnabled && isComplete()`: scans `getItemInPorts()`
  (libVulpes input hatches linked on adjacent faces by `linkHatches`/`integrateTile`,
  `TileComparatorController.java:430-442` and `TileMultiBlock.java:79-88,559-566`) and pulls one item from the first stack valid for
  slot 0 via `decrStackSize(i, 1)` into `setInventorySlotContents(0, pulled)`.
- **Hold while running** — a non-empty dock returns early when `machineEnabled && isComplete()` (`TileComparatorController.java:847-849`),
  so the same stick accumulates consecutive windows' records.
- **Discharge on stop/unformed** — when not running, only a carrier that already holds at least one
  `gravityGradient` sample (`carrierHasRaw`, `TileComparatorController.java:868-875`) is moved into the first empty slot of an
  `itemOutPorts` hatch, moving the stack itself and setting `carrier = ItemStack.EMPTY` (`TileComparatorController.java:853-865`).
  A stick with no `gravityGradient` record stays docked. Disconnected hatches are unlinked and
  `resetCache()` clears port lists on every formation check (`TileComparatorController.java:312-313,444-458`, `TileMultiBlock.java:340-345`).

### MECH-MBM-33 — Window integration on the space clock, controls and standing statuses

Status precedence in `update()` (`TileComparatorController.java:463-519`) is evaluated every server
tick after the structure check: `UNFORMED` (incomplete or `partChunkAbsent`) → `DISABLED`
(`!machineEnabled`) → `UNSUPPORTED_CONTROL` (current window control `REVERSED_CURRENT` or `DUMMY_LOAD`)
→ `NO_CARRIER` (dock empty) → `NO_POWER` (`batteries.getUniversalEnergyStored() < power`, where
`power = max(1, comparatorPowerPerTickRF)`). Past all five, `TRIGGERED` mode dispatches to
`triggeredPoweredTick` and `MANUAL`/`PLAN` to `integratePoweredTick`
(`TileComparatorController.java:508-512`). Every pre-window branch calls `resetWindowProgress()` — and
the unformed/disabled/no-carrier/no-power branches additionally `resetTriggerState()` — which sets
`lastIntegratedSpaceTick = Long.MIN_VALUE` (unanchored) and zeroes `windowElapsedTicks` and
`plannedWindowTicks` (`TileComparatorController.java:651-655`). `setOperatingStatus` is also observed
on change by a test-only hook.

Inside `integratePoweredTick` (`TileComparatorController.java:538-594`; clauses `CMP-4`, `CMP-5`, `CMP-6`, `CMP-8`, `CMP-9`):

1. `siteContext(nowSpaceTick)` is resolved per call (positions and arm axis are recomputed every
   call; the immutable `PlanetEnvironment` query is cached per controller while its derivation
   inputs stand — see MECH-MBM-35) — null means `NO_ENVIRONMENT` and immediate return without
   drawing power or crediting time.
2. `tAxial` is sampled from the site's tidal tensor along the arm axis; `lastSystematicFloorS2` is
   recomputed for preview/diagnostics (`TileComparatorController.java:548-550`).
3. Planned length `targetPlanned` is `byTarget.getAsLong()` from
   `ComparatorModel.windowTicksForTargetUncertainty` when `targetUncertaintyS2 > 0` (empty solver
   answer → `TARGET_UNATTAINABLE`, `resetWindowProgress()`, return before anchor or charge,
   `TileComparatorController.java:551-559`), else `max(1, dwellTicks)` (`TileComparatorController.java:562-563`).
4. First powered tick after (re)anchoring sets `lastIntegratedSpaceTick = nowSpaceTick` and returns
   with `windowElapsedTicks = 0` — anchoring charges nothing (`TileComparatorController.java:566-572`).
5. `delta = nowSpaceTick - lastIntegratedSpaceTick`: only `delta == 1` draws `power` FE once from
   `batteries`, increments `integrationTicksTotal` and `windowElapsedTicks` (`TileComparatorController.java:584-587`); `delta == 0`
   (standing clock) credits and charges nothing; `delta != 0 && delta != 1` (jump or reversal)
   re-anchors to `nowSpaceTick` and zeroes `windowElapsedTicks` (`TileComparatorController.java:573-582`).
6. When `windowElapsedTicks >= targetPlanned` the tile calls `finishWindow(site, windowElapsedTicks,
   nowSpaceTick, control, cfg)` (`TileComparatorController.java:589-594,600-638`). Both `MANUAL` and `PLAN` modes reach this one
   method under `currentWindowControl()` (`manualControl` in `MANUAL`; `planControls[floorMod(planStep,
   size)]` in `PLAN`, `TileComparatorController.java:807-815`). `finishWindow` calls `ComparatorModel.read` once; on `RECORDED` in
   `PLAN` mode only, `planStep = Math.floorMod(planStep + 1, planControls.size())` (`TileComparatorController.java:627-631`). A
   refused window leaves `planStep` standing. `setPlanControls` resets `planStep` to 0 (`TileComparatorController.java:1374-1382`);
   `setPlanMode` resets window progress and trigger state on mode change (`TileComparatorController.java:1320-1330`); `setMachineEnabled(false)` resets
   both immediately (`TileComparatorController.java:1298-1314`).

`triggeredPoweredTick` (`TileComparatorController.java:689-804`; clause `CMP-27`) is the `TRIGGERED`
mode's powered step. It reads only the site's own local field magnitude through the environment
sampler — never a schedule, an event id or a predicate — and resolves the same `siteContext` /
`TARGET_UNATTAINABLE` / `targetPlanned` prefix as the manual path (an unreachable target also
resets the trigger state, `TileComparatorController.java:703-717`). While watching it maintains a
finite ring of consecutive space-tick samples (`comparatorTriggerRingTicks` cap), breaks ring
continuity on a clock jump or reload by clearing it (`TileComparatorController.java:774-786`), and arms
a window only on a full ring, an elapsed refractory and `EventTriggerLaw.shouldTrigger`
(`TileComparatorController.java:789-803`). An open window uses the same single-tick continuity and
per-integrated-tick charge as manual/plan, and closes at the planned cap or early on local release
(`EventTriggerLaw.released`), recording only the ticks actually observed
(`TileComparatorController.java:722-770`); each close re-arms the refractory, clears the ring and
returns to `WATCHING`. The whole trigger state is transient — `resetTriggerState`
(`TileComparatorController.java:663-669`) — and is reset by every pre-window guard, a mode change, a
formation change and reload.

### MECH-MBM-34 — Dynamic range and handoff to the carrier

Installed limit is `installedRangeLimitS2 = ComparatorModel.rangeLimitS2(rangeModules,
comparatorBaseRangeS2, comparatorRangePerModuleS2)` (`TileComparatorController.java:817-820`;
`ComparatorModel.java:155-160`). `ComparatorModel.read` refuses `OVER_RANGE` when `|yPhi| > rangeLimitS2`
strictly, returning `record() == null` and `residualS2() == yPhi` for diagnosis
(`ComparatorModel.java:275-280`). In `finishWindow` (`TileComparatorController.java:600-638`):

- `lastWindowStatus`, `lastWindowReason`, `lastWindowOverrange`, `lastWindowEndTick` and
  `lastWindowResidualS2` are written on every completed window.
- Only `RECORDED` calls `holder.recordMeasurement(stack, outcome.record())` on the docked
  `IMeasurementCarrier`, increments `recordsWritten` when the outcome is not `NO_IMPROVEMENT`
  (each `STOCHASTIC` record's meaning includes its `observedTick`, so distinct window end ticks are
  distinct retained samples — `MeasurementLog.java:173-181`), and updates the four `lastRecorded*`
  fields including `lastRecordedSignal = outcome.signalState().name()` (`TileComparatorController.java:613-626`).
- `overrangeRefusals` increments on `OVER_RANGE` only (`TileComparatorController.java:632-634`). Refusals never write to the
  carrier and never overwrite `lastRecorded*` (`CMP-7`, `CMP-10`).

### MECH-MBM-35 — Site environment mapping, readout signal and preview flags

`siteContext(tick)` (`TileComparatorController.java:887-934`) maps block geometry into the primary
body's `PlanetEnvironment` sampler frame (body-centred, z along spin axis, fixed to non-rotating axes):

- `cell` is `SpaceSlotPool.cellCoordFor(world.provider.getDimension())`; null (unbound slot or scratch
  store) returns null — no fallback to dimension 0 or a star (`CMP-9`).
- `primary` is `primaryBodyOf(reg, cell)`: highest-`massEarths` body with `definesFrame()`, else
  highest-`massEarths` non-`STAR` body (`TileComparatorController.java:1012`). Null `primary`, missing `DimensionProperties`,
  empty `SatelliteLife.bodyEnvironment(...)` all return null. `SatelliteLife.bodyEnvironment` is
  called through `planetEnvironmentOf` (`TileComparatorController.java:992`), which caches the derived `PlanetEnvironment` in two `transient` instance fields keyed on body
  name and properties id, mass, radius, sidereal period and initial rotation angle, gas-giant and
  atmosphere flags, orbital distance and world seed. That is sound because `PlanetEnvironment.sample`
  (`PlanetEnvironment.java:72-100,123-125`) evaluates rotation and gravity at the `tick` passed to it (and `bodyEnvironment` itself takes no
  tick argument), whereas deriving the dipole tabulates 256 cutoff shells on every call.
- Arm blocks are read through `armWorldPoint` (`TileComparatorController.java:943`): a block standing on a
  VS ship maps its SUBSPACE position through that ship's current transform (registry read, no
  physics object), an ordinary block is its block centre, and an unresolvable ship mapping returns
  null rather than raw subspace coordinates masquerading as world coordinates. The baseline midpoint
  is the mean of the two arm world points; displacement from `primary` in chart blocks
  `apart = reg.absoluteOf(coord, tick) - primary.absoluteAt(tick)` becomes
  `positionM = (apart.dx, -apart.dz, apart.dy) · METRES_PER_CHART_BLOCK` (`TileComparatorController.java:913-924`).
- Arm direction `ref → meas` in world becomes `axisEnv = (wx, -wz, wy)` in environment axes (`TileComparatorController.java:926-929`);
  zero axis returns null.

`ComparatorModel.read` then samples at `positionM - s·n̂`, `positionM`, `positionM + s·n̂` with `s =
10 km` (`ComparatorModel.java:253-256`) and computes `value = yPhi` from `DifferentialResponse` under
`VacuumCalibration.UNIVERSE`, adding seven conditions (`X_g`, `X_e`, `matterSystematic`,
`classicalAxialTidal`, `systematicFloor` unquantified; `baseline` and `dwell` exact,
`ComparatorModel.java:291-302`).

The readout's four `lastRecorded*` fields and `lastRecordedSignal` (`MEASURED_VALUE`,
`BEYOND_INSTRUMENT_RESOLUTION`, `NO_APPLICABLE_SIGNAL`, `NO_READING`, `ComparatorModel.java:435-443`)
change only on `RECORDED` and survive refusals, watching and reloads (`CMP-12`). `sitePreview()` (`TileComparatorController.java:1078-1098`)
samples once live and reports `environmentAvailable`, `saddleQualifies` (`SaddlePredicate`),
`tailPresent`, `tailQualifies` (`MagnetotailPredicate`), `magneticFieldPresent`, the local field
magnitude in tesla, `tAxialS2`, `tidalMagnitudeS2`, `pullMagnitudeMS2` for display, probes and the
chat readout — **none** of `saddleQualifies`/`tailPresent`/`tailQualifies` gates integration,
`ComparatorModel.read` or the TRIGGERED window's opening.

### MECH-MBM-36 — Survival holds: chunks, slot reference, ship load

While a controller stands formed with both arms measured in a bound slot world and
`machineEnabled` is on, `updateHold` — the tail of every server `update()`
(`TileComparatorController.java:516,1138-1206`) — keeps three holds alive (`CMP-25`):

- a Forge `Type.NORMAL` chunk ticket forcing the chunks of the controller and both arms
  (`forceHoldChunks`, `TileComparatorController.java:1209-1250`), persisted through the ticket's
  `ModData` (`comparatorHold`, `dim`, `x`, `y`, `z`, `minCx`/`maxCx`/`minCz`/`maxCz` — see C1) and
  restored across a restart by `WorldEvents#ticketsLoaded` re-forcing the box and parking the ticket
  in `ServerState` for `updateHold` to adopt (`TileComparatorController.java:1150-1157`, `WorldEvents.java:18-52`);
- one `SpaceManager.materialize(cell)` occupant refcount on the cell, so LRU slot eviction cannot
  evict the cell the instrument is working in (`TileComparatorController.java:1178-1194`);
- a VS ship load hold when the controller stands on a ship hull, so VS never unloads the hull for
  lack of nearby players (`TileComparatorController.java:1196-1205`).

`releaseHold` (`TileComparatorController.java:1260-1288`) drops all three idempotently and runs from
`setMachineEnabled(false)` (`:1303`), `deconstructMultiBlock` (`:387`), `invalidate` (`:408`) and
`onChunkUnload` (`:415`). Failure to obtain a ticket or slot refcount (quota or pool exhausted) is
announced in the log and reflected in the hold booleans — never silently reported as held
(`TileComparatorController.java:1162-1168,1185-1192`).

## State & persistence

All tile keys are root-compound keys of the tile NBT (`writeToNBT` / `readFromNBT`,
`TileComparatorController.java:1825-1910`; full table in
[C1](../../30-contracts/C1-nbt-persistence.md), `CMP-11`):

- Carrier stack under `comparatorCarrier` (omitted when dock is empty), with its records inside its own
  `heldMeasurements` (`held-measurements` owns record NBT).
- Settings and counters: `comparatorEnabled`, `comparatorPlanMode` (each of `MANUAL`, `PLAN`,
  `TRIGGERED`; unknown falls back to `MANUAL`), `comparatorDwellTicks`,
  `comparatorTargetUncertainty`, `comparatorManualControl`, `comparatorPlanControls`,
  `comparatorPlanStep`, `comparatorStoredFe`, and the last-window / last-recorded / totals keys listed
  in C1.
- `readFromNBT` rebuilds the single `UniversalBattery` at `comparatorBatteryCapacityRF` and restores
  `comparatorStoredFe` into it (`TileComparatorController.java:1886-1889`), leaves missing `comparatorDwellTicks` at configured
  default and missing `comparatorPlanControls` at `[NOMINAL, FIELD_OFF]`, then calls
  `resetWindowProgress()` and `resetTriggerState()` and sets `ticksSinceStructureCheck = 0` (`TileComparatorController.java:1906-1909`). Window progress,
  `lastIntegratedSpaceTick` and the whole TRIGGERED trigger state are **never** written to NBT: a
  reloaded or re-logged machine always anchors afresh and integrates a full planned dwell from zero,
  with an empty ring and no running window, while `machineEnabled` itself does
  round-trip (a reloaded enabled machine resumes integration on its next tick, from a fresh anchor).

## Invariants

- **INV-MBM-27 [V]** Formation checks write no structure block: `attemptCompleteStructure` only reads
  world block states and writes the controller's own `STATE` property; arms, beam and modules stay the
  blocks placed in the world (`TileComparatorController.java:260-348`, C37 `CMP-1`).
- **INV-MBM-28 [V]** The carrier is never duplicated by click, intake, discharge or window write:
  insert shrinks the held stack by one outside creative after setting one item in the dock
  (`TileComparatorController.java:1511-1517`); intake decrements the hatch stack by one (`TileComparatorController.java:834-844`); discharge moves the `carrier`
  reference itself and empties the dock (`TileComparatorController.java:856-862`); take-back clears the dock before adding one copy
  to the inventory (`TileComparatorController.java:1522-1528`); `finishWindow` writes back to slot 0 only the stack already in the dock
  (`TileComparatorController.java:614-621`). C37 `CMP-2`, `CMP-3`, `CMP-10`.
- **INV-MBM-29 [V]** Unpowered, disabled, unformed, unsupported-control and no-environment ticks never
  increase `integrationTicksTotal`, `windowElapsedTicks` or drain the battery: all of them sit inside
  the `delta == 1` branch reached only after every pre-window guard has returned
  (`TileComparatorController.java:484-507,538-587`), and every guard calls
  `resetWindowProgress()` (`TileComparatorController.java:651-655`). C37 `CMP-5`, `CMP-6`, `CMP-8`, `CMP-9`.
- **INV-MBM-30 [V]** A refused window never writes to the carrier and never changes
  `lastRecordedValue`, `lastRecordedUncertainty`, `lastRecordedSignal` or `lastRecordedTick`: all five
  writes sit inside `outcome.status() == RECORDED` (`TileComparatorController.java:613-626`), and `ComparatorModel.read` returns no
  record on `UNSUPPORTED_CONTROL`, `NO_ENVIRONMENT` or `OVER_RANGE`
  (`ComparatorModel.java:239-242,251-256,276-280`). C37 `CMP-7`, `CMP-8`, `CMP-9`, `CMP-12`.
- **INV-MBM-31 [V]** In `MANUAL` mode `planStep` never changes inside `finishWindow`; in `PLAN` mode it
  advances modulo `planControls.size()` only inside the `RECORDED` branch, and the plan control a
  window runs is `planControls[floorMod(planStep, size)]` (`TileComparatorController.java:807-815,627-631`). C37 `CMP-4`.
- **INV-MBM-32 [V]** An unbound or scratch slot world never borrows another world's environment:
  `siteContext` returns null when `SpaceSlotPool.cellCoordFor(dim)` is null or the cell's own
  `bodiesAt(cell)` primary has no usable environment (`TileComparatorController.java:891-911`), and both powered paths map null
  straight to `NO_ENVIRONMENT` before anchoring or charging (`TileComparatorController.java:540-545,691-697`). C37 `CMP-9`.
- **INV-MBM-33 [V]** Every hold this controller takes is matched by a release on the same tile:
  `updateHold` acquires only while `machineEnabled && isComplete()` with both arms measured in a bound
  cell (`TileComparatorController.java:1142-1148`), and `releaseHold` runs from disable, teardown,
  invalidate and chunk-unload (`:387,408,415,1303`); the chunk ticket's `ModData` box is idempotently
  re-forced to the current arm positions each tick (`:1209-1250`). C37 `CMP-25`.
- **INV-MBM-34 [V]** A controller tile acts, writes its `STATE` bit or holds chunks only while its own
  block stands at `pos`: `update()` returns after `releaseHold()` when `world.getBlockState(pos)` is
  not `blockComparatorController` (`TileComparatorController.java:467-471`), and
  `attemptCompleteStructure` unforms and returns `false` on any state whose block is not
  `blockComparatorController` (`TileComparatorController.java:264-268`). A still-valid tile stays in
  `tickableTileEntities` on an `air` cell when `air` is written while removal is held back (a cut
  that skips removal); without the guard ticks read `BlockTile.STATE` off `air`. `vs destroy-ship`
  chunk deletion removes and invalidates tiles (`World.removeTileEntity`) `[V]`. C37 `CMP-25`.

## Failure modes & edge cases

- **Chunk unloaded behind the arms** — formation stands as it was (`partChunkAbsent` flag on the live
  instance; `isComplete()` unchanged), status reports `UNFORMED` only if `isComplete()` or arm fields
  say so — `update()` checks `partChunkAbsent` in its `UNFORMED` branch (`TileComparatorController.java:484-487`) and resets progress,
  without clearing measured baseline until a loaded-chunk check unforms the build.
- **More than five components requested on an arm** — impossible on a straight build without placing
  over the controller or beam; `countComponentNeighbours` simply counts what stands on all six faces
  (a non-straight build that crowds faces is counted as found, never clamped to five).
- **Plan list emptied or corrupted in NBT** — `readFromNBT` drops unknown control names and refills an
  empty list with `[NOMINAL, FIELD_OFF]` (`TileComparatorController.java:1875-1884`); `setPlanControls` rejects an empty list with
  `IllegalArgumentException` (`TileComparatorController.java:1374-1382`). `currentWindowControl` falls back to `manualControl` only if
  an empty list somehow stood (`TileComparatorController.java:808-811`).
- **Battery capacity re-read on reload** — `readFromNBT` rebuilds the battery at the CURRENT config's
  `comparatorBatteryCapacityRF` (`TileComparatorController.java:1886-1889`): a config capacity lowered between save and load clamps
  stored energy to the new capacity (battery's own setter).
- **Ticket quota or slot pool exhausted** — the chunk hold or slot-eviction protection is NOT active,
  a warning names the controller position and cell once, and the hold booleans answer false; the
  machine keeps measuring on loaded chunks rather than failing (`TileComparatorController.java:1162-1168,1185-1192`).

## Integration seams

- **Block & TE registration:** `Stellurgy.java:709` (`StellurgyComparatorController`), `Stellurgy.java:1408-1411`
  (four blocks); holders in `StellurgyBlocks.java:19-25`. Recipes are four survival-obtainable JEI-visible
  JSON recipes (`assets/stellurgy/recipes/comparator*.json`), always registered (not config-gated).
- **Energy:** `IUniversalEnergy` (`canReceive`/`canExtract` both true, `TileComparatorController.java:1812-1820`);
  internal buffer is a `MultiBattery` of one `UniversalBattery` (`TileComparatorController.java:155,186`), drained via
  `batteries.extractEnergy` inside the powered paths only (`TileComparatorController.java:584,755`). The tile advertises
  `CapabilityEnergy.ENERGY` (`TileComparatorController.java:1623-1629`), so an adjacent generator — e.g. a
  coal generator pushing 40 FE/t — charges the battery with no other source present (`CMP-25`).
- **Multiblock base (`libVulpes`):** extends `TileMultiBlock` (`isComplete()`, `setComplete`,
  `resetCache`, `getItemInPorts`/`getItemOutPorts`, `integrateTile`); overrides
  `attemptCompleteStructure`, `constructionRequirements` (`TileComparatorController.java:354-383`, blueprint for current arm
  separation or minimum `d = 2` when unformed), `deconstructMultiBlock` (`TileComparatorController.java:386-404`, releases holds
  first), `getStructure` returns no fixed template (parametric build).
- **Capability / network:** `IItemHandler` capability via `InvWrapper`; `notifyBlockUpdate` on
  `operatingStatus`/`lastWindowStatus`/`lastWindowOverrange`/`windowElapsedTicks` change
  (`TileComparatorController.java:523-532`) and standard `TileMultiBlock` update tag. No Stellurgy packet is registered for it and
  it has no GUI or console block yet (C37 `CMP-26` is `[PLANNED]`); the readout seam a player sees is
  the chat line from `sendReadout` (`TileComparatorController.java:1558-1593`).
- **Space clock & universe:** `SpaceSubsystem.spaceClock()` read once per tick (`TileComparatorController.java:479`), physical
  seconds per environment tick `AstronomicalBodyHelper.SECONDS_PER_TICK` (3.6 s), passed into
  `ComparatorModel.read` (`TileComparatorController.java:602-605`); `SpaceSlotPool.cellCoordFor`, `UniverseRegistry`,
  `DimensionManager`, `SatelliteLife.bodyEnvironment` (`TileComparatorController.java:891-911`).
- **Holds:** ForgeChunkManager `Type.NORMAL` ticket (restored via `WorldEvents#ticketsLoaded`, the
  `ForgeChunkManager.LoadingCallback` in `event/WorldEvents.java:13-52`), `SpaceManager.materialize`
  occupant refcount, and `VSIntegration.setShipLoadHeld` for a hull (MECH-MBM-36; `CMP-25`).
- **Radio copy (built, `wirelessdata`):** a recorded series leaves the machine by hand, hatch, or the
  transceiver record slot — `CMP-24` owns the network side; this machine's dock and discharge rules
  are unchanged by it.

## Config surface

Category `"Comparator Instrument"` (`StellurgyConfiguration.java:56`, fields `StellurgyConfiguration.java:324-392`, disk reads
`StellurgyConfiguration.java:1304-1314`; all `needsSync=false` by default — server reads its own values; rows and neutral
values in [C4](../../30-contracts/C4-config-surface.md)):
`comparatorLeakFractionBase`, `comparatorBaseRangeS2`, `comparatorRangePerModuleS2`,
`comparatorDefaultDwellTicks` (applied when a tile is constructed or its NBT lacks the key),
`comparatorPowerPerTickRF`, `comparatorTriggerRingTicks`,
`comparatorTriggerRelativeThreshold`, `comparatorTriggerRefractoryTicks` (the TRIGGERED mode's
baseline length, sensitivity fraction and quiet gap — `CMP-27`, `CMP-28`; never persisted state),
`comparatorBatteryCapacityRF` (applied at construction and on
`readFromNBT` battery rebuild), `comparatorMaxBaselineBlocks` (read on every structure check),
`comparatorArmMassKg` (read on every window's `ComparatorModel.read`).

## Test coverage

Clauses and methods are owned by [C37](../../30-contracts/C37-the-comparator-instrument.md) and checked by
`checkTestBindings`: `CMP-1`…`CMP-12` by the server mechanics group `ComparatorGroupTest` (one boot
group on a shared server, each scenario on its own slot world unloaded (`space unload`) and its
persisted slot store deleted (`space delete-store`) in `finally`),
`CMP-27` by `ComparatorGroupTest` plus the client-input e2e,
`CMP-13`…`CMP-23` and `CMP-28`…`CMP-30` by `ComparatorModelTest` (pure unit tier with an analytic first-principles oracle),
`CMP-24` by `WirelessTransceiverContractTest` (server, with the transceiver record slot),
`CMP-25` by `ComparatorGroupTest` plus the client-input e2e
`E2ComparatorExpeditionE2ETest#playerFliesHisComparatorIntoTheMagnetotailAndRecordsThere`
(`testMilestone`, CMP-25 and CMP-27 on the flight into the magnetotail and a `TRIGGERED` record there),
`CMP-26` `[PLANNED]`. Invariants `INV-MBM-27`…`INV-MBM-34` are code-verified (`[V]`) statements
of the same mechanics pinned by those clause tests; `Test-suite-map` indexes the test classes.
