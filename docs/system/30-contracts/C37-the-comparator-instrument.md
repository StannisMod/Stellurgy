---
id: C37
covers: the built differential comparator instrument — parametric build and measured geometry, carrier docking and item hatch ports, one integration window for manual and plan control, dwell and target-uncertainty windows, systematic and random floors, dynamic range and refusal without writing, reload and clock-continuity rules, carrier handoff and series retention, and the readout signal states
confidence: BUILT — the pure measurement model is pinned by fast tests (`ComparatorModelTest`); the built machine's mechanics joints are pinned by the booted server mechanics group `ComparatorGroupTest`; radio copy over a station comms network and the Tier-1 station deployment/console path are not built here and are marked PLANNED below
owner-subsystem: multiblock-machines — controller tile `TileComparatorController` in `tile/multiblock/machine/` and block `BlockComparatorController` in `block/`; pure measurement model `ComparatorModel` in `src/pure/java/dev/stannismod/stellurgy/environment/`
see-also: [C33 (DIFF-1, DIFF-4, DIFF-6, DIFF-7: the response law, its calibration, the apparatus systematic and the controls), C16 (CLOCK-1, CLOCK-5: the one space clock a window integrates against), held-measurements (record format, condition semantics and series retention on a carrier)]
---

# C37 — The comparator instrument, clauses CMP-1..CMP-25

Owning subsystem page: [comparator](../20-subsystems/multiblock-machines/comparator.md)
(`multiblock-machines`).

C33 states what one differential reading IS and what controls it has; C16 states which clock time
passes on; held-measurements states how a carrier keeps records. This contract states what the
BUILT instrument does between a standing multiblock and a record on a carrier: how its geometry is
measured, when a window integrates, when it refuses, and what it never does. **The code is a
snapshot; this document is the authority** (methodology §7b).

## Terms

- **The controller** — a `TileComparatorController` standing at block `C` with horizontal front `F`
  (`FACING`); its measurement axis runs along `F`.
- **The reference arm and the measurement arm** — two `comparatorarm` blocks, the reference at
  `C + F` and the measurement at `C − d·F` for an integer `d ≥ 2`, with libVulpes structure blocks
  (`libvulpes:structuremachine`) in every beam cell `C − k·F` for `1 ≤ k < d` and no other block
  type between them.
- **Baseline `L`** — the measured world separation of the two arm blocks in metres: the straight-line
  distance of their positions, `√(ref.distanceSq(meas))`, `d + 1` m for a straight build.
- **Isolation units and range modules** — the count of `comparatorisolation` blocks on the reference
  arm's six face neighbours and of `comparatorrange` blocks on the measurement arm's six face
  neighbours (the controller and the beam occupy one face each and are different blocks, so at most
  five of each fit on a straight build).
- **The carrier** — one slotted `IMeasurementCarrier` item stack (`stellurgy:dataunit` or
  `stellurgy:memorycrystal`, lowercased registry paths, one per controller slot) holding records
  under `heldMeasurements`.
- **The integration window** — a run of consecutive environment-clock ticks in which the machine
  stays formed, enabled and powered, with a carrier docked and a supported control, evaluated once
  at completion through `ComparatorModel.read`.
- **Signal state** — the readout's verdict on a recorded reading: `MEASURED_VALUE`,
  `BEYOND_INSTRUMENT_RESOLUTION`, or `NO_APPLICABLE_SIGNAL`; `NO_READING` stands when no valid
  reading backs the ask.

## Clauses

- **CMP-1 [BEH][T] Formation is parametric, measured on real blocks, and swaps nothing** The machine is
  formed iff the reference arm stands at `C + F`, a measurement arm stands at the smallest `d` in
  `2..maxBaseline` along `−F` whose every intervening cell `C − k·F` (`1 ≤ k < d`) is a structure
  block, and all checked cells lie in loaded chunks; an unloaded chunk leaves the previous formation standing
  rather than declaring the build broken. The build is measured, never re-templated: `baselineM` is
  the arm-to-arm distance, `isolationUnits` and `rangeModules` are counted on the arms' faces, and
  formation checks never place, replace or move a structure block. Breaking any beam block or either
  arm unforms the machine on its next check. `ComparatorGroupTest#formationIsParametricMeasuredAndNeverSwapsBlocks`
- **CMP-2 [BEH][T] Player right-click docks or retrieves a carrier without copying it** A server
  right-click on `BlockComparatorController` reaches `handlePlayerUse`: with an `IMeasurementCarrier`
  in hand and an empty dock it places one item into the dock and shrinks the hand by one outside
  creative mode; with a non-carrier in hand or a non-empty dock it refuses (`false`) and changes
  nothing; with a non-empty dock and sneak or an empty hand it moves the docked stack into the
  player's inventory (spawning it at the controller only if the inventory is full) and empties the
  dock. Nothing is opened as a GUI and no record is copied. `ComparatorGroupTest#playerClicksInsertAndRetrieveCarrierWithoutCopying`
- **CMP-3 [BEH][T] Item hatch ports intake into an empty dock and discharge only on stop** While
  formed and enabled with an empty dock, the controller pulls one carrier item from a linked libVulpes
  input hatch on its face neighbours; a docked stick is never pulled and never discharged while the
  controller is formed and enabled, so consecutive windows accumulate on the same stick. Once the
  controller is disabled or unformed, a docked carrier holding at least one `gravityGradient` record
  is moved into the first empty slot of a linked libVulpes output hatch with its stack NBT untouched;
  a carrier holding no `gravityGradient` record is not discharged by this rule. A disabled or
  unformed controller never pulls from an input hatch. `ComparatorGroupTest#itemPortsIntakeAndDischargeOnDisableOnly`
- **CMP-4 [BEH][T] Manual and plan run one window step; only plan advances, only on RECORDED** Both
  `MANUAL` and `PLAN` modes integrate through the same window path and call `ComparatorModel.read`
  once per completed window under one `control`: in `MANUAL` the control is `manualControl` and
  `planStep` never changes on its own; in `PLAN` the control is
  `planControls[floorMod(planStep, planControls.size())]` and `planStep` advances modulo
  `planControls.size()` if and only if that window's outcome is `RECORDED`. A refused window leaves
  its plan control standing for a later retry, so a refused pass never desynchronises the cycle's
  controls from the stick's recorded series. `ComparatorGroupTest#planAndManualRunOneWindowStepAndAdvanceOnlyOnRecords`
- **CMP-5 [BEH][T] Fixed dwell and target uncertainty choose window length, and below floor refuses** With
  `targetUncertaintyS2 == 0` a window integrates `max(1, dwellTicks)` environment-clock ticks and its
  record states `dwell = windowTicks · 3.6 s` with exact (`0`) uncertainty. With
  `targetUncertaintyS2 > 0` the window length is the shortest whole-tick window whose stated
  uncertainty reaches the target (`CMP-16`'s law), and when no such window exists because the target
  is at or below the systematic floor the machine refuses with operating status
  `TARGET_UNATTAINABLE`, resets window progress to zero, and neither integrates, charges power nor
  writes a record until the target or the build changes. `ComparatorGroupTest#fixedDwellAndTargetUncertaintyChooseWindowLengthAndRefuseBelowFloor`
- **CMP-6 [BEH][T] Power loss and disable mid-window credit no offline ticks** Losing power below
  one tick's draw or disabling the machine resets in-progress integration (`windowElapsedTicks` to
  zero and the environment-clock anchor cleared); while power stays below one tick's draw the status
  is `NO_POWER` and neither `integrationTicksTotal` nor `storedFe` advances; while disabled the status
  is `DISABLED` and progress stays zero. The next window after power or enablement returns integrates
  its full planned dwell from scratch and draws one tick's power per integrated environment tick,
  never for the interrupted interval. `ComparatorGroupTest#powerLossAndDisableMidWindowDoNotCreditOfflineDwell`
- **CMP-7 [BEH][T] Over range refuses and writes nothing; more range modules let the same site
  record** Dynamic range limit is `baseRange + perModuleRange · rangeModules`; when a window's residual
  magnitude exceeds that limit the outcome is `OVER_RANGE`: no record is handed to the carrier, the
  stick and the last recorded readout keep their previous values, `lastWindowOverrange` is true and
  `overrangeRefusals` increments. The refusal is not a clamp. Adding range modules to the measurement
  arm raises the installed range limit by `perModuleRange` per module, and once the limit covers the
  site's residual the same build and carrier record normally. `ComparatorGroupTest#overRangeRefusesThenAddedRangeModulesRecordSameSite`
- **CMP-8 [BEH][T] Unsupported controls refuse live windows before sampling or charging** In `PLAN`
  or `MANUAL` mode, when the current window's control is `REVERSED_CURRENT` or `DUMMY_LOAD`, a formed,
  enabled controller with a carrier and power sets status `UNSUPPORTED_CONTROL`, resets window
  progress and never enters integration: it draws no power, adds no `integrationTicksTotal`, finishes
  no window and writes no record while leaving an already docked stick untouched. `ComparatorGroupTest#unsupportedControlRefusesLiveWindowWithoutCharging`
- **CMP-9 [BEH][T] A world with no bound gravity environment refuses NO_ENVIRONMENT without charging**
  When the controller's world is not a bound space cell (or its cell has no primary body with
  properties, an environment provider, or gravity along the discretisation span), a formed, enabled
  controller with a carrier and power reports `NO_ENVIRONMENT`, resets window progress and neither
  integrates, draws power nor finishes a window. It never falls back to another world's body or to
  the star's position. `ComparatorGroupTest#unboundSlotWorldRefusesNoEnvironmentWithoutCharging`
- **CMP-10 [BEH][T] One carrier holds the whole recorded series, matching what was handed to it**
  Every `RECORDED` window hands `outcome.record()` to the docked carrier through
  `IMeasurementCarrier.recordMeasurement`. Because `gravityGradient` is STOCHASTIC and consecutive
  completed windows have distinct `observedTick` end space ticks, the stick retains the series:
  every record handed to a previously empty stick is present on it with the same value, stated
  uncertainty, observation tick, origin (`comparator`), kind (`RAW_READING`), quantity
  (`gravityGradient`) and `dwell` duration as the window that produced it, and none is silently
  overwritten by a later moment. `ComparatorGroupTest#windowHandoffMatchesStickSeries`
- **CMP-11 [BEH][T] Real unload/reload keeps stick and settings and never credits the gap** On a
  real chunk unload and reload from disk, `comparatorCarrier` (with its `heldMeasurements` list),
  plan mode, dwell, target, controls, stored energy and completed counters round-trip through NBT;
  window progress in flight is discarded and restarts from zero at load, so the first window after
  reload integrates exactly the configured dwell, ends at a space tick later than every pre-reload
  record, and never credits the interval spent unloaded. `ComparatorGroupTest#chunkReloadKeepsStickRecordsAndNeverCreditsUnloadedDwell`
- **CMP-12 [BEH][T] The readout carries the record's signal state and refuses never overwrite it**
  Before any window records, the controller readout reports `NO_READING` and no last value. On a
  `RECORDED` window `lastRecordedValue`, `lastRecordedUncertainty` and `lastRecordedTick` become that
  record's value, uncertainty and observation tick and `lastRecordedSignal` becomes the record's
  signal state (`MEASURED_VALUE` when `|value| ≥ uncertainty` with a nonzero regressor,
  `BEYOND_INSTRUMENT_RESOLUTION` when `|value| < uncertainty` with a nonzero regressor,
  `NO_APPLICABLE_SIGNAL` when both `X_g` and `X_e` are zero). A refused window or a pre-window status
  (`UNSUPPORTED_CONTROL`, `NO_ENVIRONMENT`, `NO_POWER`, `NO_CARRIER`, `DISABLED`, `UNFORMED`,
  `TARGET_UNATTAINABLE`) leaves all four last-recorded fields untouched. Site preview flags
  (`environmentAvailable`, `saddleQualifies`, `magneticFieldPresent`, `tailPresent`) are reported
  alongside and never gate `ComparatorModel.read`. `ComparatorGroupTest#readoutSignalFollowsRecordAndSurvivesRefusals`
- **CMP-13 [SYS][T] Gradient ASD scales inversely with baseline** `gradientAsdS2PerSqrtHz(L)` is
  `ASD_ref · L_ref / L` with `ASD_ref = 20e-12 s⁻²/√Hz` (20 mE/√Hz) and `L_ref = 0.5 m`; at `L = L_ref`
  it equals the benchmark gradiometer envelope `GradiometerNoise` exactly and doubling `L` halves
  the ASD. Non-positive `L` throws `IllegalArgumentException`. `ComparatorModelTest#gradientAsdScalesInverselyWithBaseline`.
  FOR: the benchmark noise envelope MECH-ENV-19 read at the baseline C33's DIFF-1 discretisation law serves. Baseline is the arm separation measured on the build, never the law's 10 km numerical step.
- **CMP-14 [SYS][T] Random noise floor falls as 1/√window** `randomFloorS2(L, T)` is
  `gradientAsdS2PerSqrtHz(L) / √T` for integration time `T` in seconds; non-positive `T` throws
  `IllegalArgumentException`. Four times the integration window halves the random floor.
  `ComparatorModelTest#randomFloorFallsAsInverseSquareRootOfWindow`.
  FOR: C33's DIFF-4 reference constants over the window time scale. Window seconds are `max(1, windowTicks)` times the environment tick's physical seconds (3.6 s).
- **CMP-15 [SYS][T] Systematic floor is scaled by isolation and never falls with dwell, and
  uncertainty combines in quadrature** `systematicFloorS2(iso, tAxial, leak)` is
  `(leak / (1 + iso)) · |tAxial|` and is independent of `windowTicks`; `uncertaintyS2` combines the
  random and systematic floors in quadrature `√(random² + systematic²)`, never adding them linearly
  and never subtracting one from the other. `ComparatorModelTest#systematicFloorScalesWithIsolationAndCombinesInQuadrature`.
  FOR: C33's DIFF-6 systematic budget distinguished from residual. Leakage multiplies the unsubtracted background before subtraction, which is why baseline calibration and gain leakage leave a dwell-independent floor that only reference-arm isolation suppresses.
- **CMP-16 [SYS][T] Target window solver gives shortest whole-tick window and refuses at or below
  floor** For `target > systematicFloor` (and positive baseline and seconds per tick, with no NaN),
  `windowTicksForTargetUncertainty` returns present `N = max(1, ceil(T_exact / secondsPerTick))`
  where `T_exact = (ASD(L) / √(target² − floor²))²`: the stated uncertainty at `N` ticks is at most
  `target` (up to the anchor-tick floor clamp) and for `N > 1` the uncertainty at `N − 1` ticks
  exceeds `target`. For `target ≤ floor` (including exact equality), non-positive or NaN target it
  returns empty `OptionalLong` rather than a token window. `ComparatorModelTest#targetWindowSolverFindsShortestWindowAndRefusesBelowFloor`.
  FOR: C33's DIFF-4 window and floor relation. Patience buys down only the random term; no finite dwell can reach a target at or below the systematic floor.
- **CMP-17 [SYS][T] Installed dynamic range is linear in range modules** `rangeLimitS2(modules,
  base, perModule)` is `base + perModule · modules`; every added module raises the limit by exactly
  one `perModule` and zero modules gives `base`. Negative `modules` or non-positive `base` throws
  `IllegalArgumentException`. `ComparatorModelTest#rangeLimitScalesLinearlyWithModules`.
  FOR: C33's DIFF-1 response whose magnitude the suspension and readout must span. Range belongs to the build's modules, not to a site label.
- **CMP-18 [SYS][T] Over-range refusal in the law produces no record and never clamps the value**
  `ComparatorModel.read` compares `|yPhi|` against `rangeLimitS2` strictly: `|yPhi| > rangeLimitS2`
  returns `OVER_RANGE` with `record() == null`, `resolved() == false`, `signalState() == NO_READING`
  and `residualS2()` equal to the computed residual (for readout diagnosis); `|yPhi| ≤ rangeLimitS2`
  records the unmodified `yPhi` even when `|yPhi|` is close to the limit. `ComparatorModelTest#overRangeRefusalProducesNoRecordAndKeepsResidual`.
  FOR: C33's DIFF-1 reading whose value a saturated suspension has not measured. Writing a clamped value would put a number that is not `yPhi` into the carrier as evidence.
- **CMP-19 [SYS][T] A comparator record's value is C33's `yPhi` and its self-tide is budgeted,
  never folded into value** Given a gravity-present sampler, `ComparatorModel.read` under
  `NOMINAL` or `FIELD_OFF` records `value = yPhi = A_g X_g + A_e X_e` (with `X_e = 0` under
  `FIELD_OFF`), computed from three samples at `p − s·n̂`, `p` and `p + s·n̂` with step `s = 10 km`
  along normalised `axis` and `y` evaluated by C33's `DifferentialResponse` under
  `VacuumCalibration.UNIVERSE`. The record's `quantity` is `gravityGradient` (unit `s^-2`, STOCHASTIC),
  `kind` is `RAW_READING`, `observedTick` is the end tick passed in, and `origin` is `origin` or
  `comparator` when origin is null or empty. Apparatus masses of `armMassKg` at `±n̂·L/2` give
  `matterSystematic` but never enter `record.value()`. `ComparatorModelTest#readingMatchesAnalyticLawAndOmitsMatterFromValue`.
  FOR: C33's DIFF-1 law and DIFF-4 amplitudes with DIFF-6's matter budget. The reduction subtracts the classical tidal projection of the apparatus; folding it into `y` would double-count it downstream.
- **CMP-20 [SYS][T] Record conditions state regressors, build and window with exact vs unquantified
  uncertainty** Every recorded comparator record carries exactly six conditions: `X_g` (unit
  `s^-4 m^-2`), `X_e` (`T^2 m^-2`), `matterSystematic` (`s^-2`) and `classicalAxialTidal` (`s^-2`)
  with their computed values and ABSENT uncertainty (model-derived, error unstated — never zero);
  `baseline` (`m`) with the measured arm separation and `dwell` (`s`) with the window length in
  seconds, both with uncertainty present and equal to `0` (exact build/command settings). `ComparatorModelTest#recordConditionsCarryExactAndUnquantifiedSemantics`.
  FOR: C33's DIFF-6 budget terms alongside DIFF-1's regressors. Unquantified and exact are distinct facts to a reduction (`C33`/held-measurements condition semantics), so an unstated uncertainty must never be written as zero.
- **CMP-21 [SYS][T] Engineered-source controls refuse before any environment query**
  `ComparatorModel.read` under `REVERSED_CURRENT` or `DUMMY_LOAD` returns `UNSUPPORTED_CONTROL` with
  `record() == null`, a non-empty reason, `signalState() == NO_READING` and NaN residual, without
  querying the sampler even once. `ComparatorModelTest#unsupportedControlRefusesBeforeAnySample`.
  FOR: C33's DIFF-7 controls at a natural placement, which have no current to reverse and no load to dummy. Refusing before sampling also keeps a control the natural law rejects from ever reaching `DifferentialResponse`'s throwing guard.
- **CMP-22 [SYS][T] Missing gravity along the span or a null sample refuses NO_ENVIRONMENT**
  `ComparatorModel.read` returns `NO_ENVIRONMENT` with `record() == null`, a non-empty reason,
  `signalState() == NO_READING` and NaN residual whenever any of the three discretisation samples is
  null or lacks its `gravity` member — never throwing from the response law and never returning a
  zero-field stand-in. `ComparatorModelTest#missingGravityOrNullSampleRefusesNoEnvironment`.
  FOR: C33's DIFF-1 law, which requires gravity at its three samples (DIFF-10's bounded point query). A place whose gravity chain names no mass offers no gradient to integrate.
- **CMP-23 [SYS][T] Signal state partitions outcomes into measured, unresolved, null-signal and
  no-reading** `Outcome.signalState()` returns `NO_READING` for every refusal; for `RECORDED` it
  returns `NO_APPLICABLE_SIGNAL` iff `xG == 0` and `xE == 0`, else `MEASURED_VALUE` iff `resolved()`
  (`|residualS2()| ≥ uncertaintyS2()`), else `BEYOND_INSTRUMENT_RESOLUTION`. `resolved()` is never
  true on a refusal. A below-uncertainty reading is still recorded. `ComparatorModelTest#signalStateDistinguishesMeasuredUnresolvedNullAndNoReading`.
  FOR: C33's DIFF-4 response amplitudes and DIFF-8's verdicts that name why a series cannot tell. Hiding an unresolved reading from the carrier would bias a later regression toward apparent detections; naming it on readout and keeping it on the stick lets the reduction decide.
- **CMP-24 [BEH][PLANNED] Radio copy over a station comms carrier is additive and never moves
  evidence out of reach of its carrier's rule** Copying a comparator's series to a station receiver
  over a communications network (once a station comms carrier carries measurement logs) adds
  records by the holder merge law (`copyFrom`: add-only, better precision wins for identical meaning)
  and never removes or overwrites them on the source stick. Physical hatch and player-carried
  retrieval is the only delivery path until that network carrier exists.
- **CMP-25 [BEH][PLANNED] Tier-1 station deployment, console GUI and player-path e2e** The player
  obtains and places the controller and components from a Tier-1 station build context, watches
  live status and series progress in a station console screen (relative layout from the screen, no
  absolute screen coordinates stored), and retrieves a recorded carrier into personal inventory
  and then into a reduction consumer's reach — a path pinned end to end through the client's input
  pipeline by its own e2e.

## Where the boundary runs

- **Never a site-predicate gate.** `SaddlePredicate.qualifies` and `MagnetotailPredicate.qualifies`
  are preview flags on the readout and probe; `ComparatorModel.read` and the window path never call
  them to decide whether to measure. The instrument can measure away from a saddle or outside a tail,
  and reports the reading's own uncertainty and signal state instead.
- **E2e deferral, stated.** The comparator's player path begins with deploying and powering it in a
  Tier-1 station context and operating it from a station console screen. Neither the station console
  screen for this instrument nor its station deployment path is built in this delivery, so a client
  e2e acting only through the input pipeline has no player entry point to start from. This is a
  scope boundary of the delivery, not a claim that a booted test cannot observe the instrument: every
  `[BEH]` clause above is pinned by a booted server mechanics method, and CMP-2 pins the real
  `Block#onBlockActivated` dispatch with a player and an item. The e2e is owed by CMP-25's path, not
  waived.
- **Radio deferral, stated.** The station comms carrier that would carry measurement logs over a
  network is not part of the build half of this instrument; this contract does not simulate radio
  with teleporting item NBT or direct cross-inventory writes. CMP-3's standard item hatches and
  CMP-2's player right-click are the complete retrieval paths now, and CMP-24 remains `PLANNED`
  until the network carrier exists.

## Status

| Clause | State | Pinned by / owed |
|---|---|---|
| CMP-1..CMP-12 | `[BEH][T]` | `ComparatorGroupTest` methods named in each clause (booted server mechanics) |
| CMP-13..CMP-23 | `[SYS][T]` | `ComparatorModelTest` methods named in each clause (unit, pure law and record oracle) |
| CMP-24 | `[PLANNED]` | Radio copy over a station comms carrier — owed with the network carrier |
| CMP-25 | `[PLANNED]` | Tier-1 deployment, console GUI and client-input e2e — owed with the station path |

## Open questions

- Which station console surface hosts the live comparator readout beside the network's other
  instrument readouts (CMP-25's screen placement is relative to that surface once chosen)?
