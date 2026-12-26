---
id: C37
covers: the built differential comparator instrument — parametric build and measured geometry, carrier docking and item hatch ports, one integration window for manual and plan control, dwell and target-uncertainty windows, systematic and random floors, dynamic range and refusal without writing, reload and clock-continuity rules, carrier handoff and series retention, the readout signal states, the TRIGGERED recording mode and its trigger law, radio copy of a recorded series over a transceiver's carrier slot, the survival holds a deployed controller keeps, and the read-only console screen the controller's pure-read clicks open
confidence: BUILT — the pure measurement model and trigger law are pinned by fast tests (`ComparatorModelTest`); the built machine's mechanics joints are pinned by the booted server mechanics group `ComparatorGroupTest`; radio copy over the transceiver record slot is pinned by `WirelessTransceiverContractTest`, and the Tier-1 ship deployment/retrieval path by the client-input e2e `E2ComparatorExpeditionE2ETest`; the console screen (CMP-26) is pinned by the client mechanics group `MachineGuiClientGroupTest`
owner-subsystem: multiblock-machines — controller tile `TileComparatorController` in `tile/multiblock/machine/` and block `BlockComparatorController` in `block/`; pure measurement model `ComparatorModel` and trigger law `EventTriggerLaw` in `src/pure/java/dev/stannismod/stellurgy/environment/`
see-also: [C33 (DIFF-1, DIFF-4, DIFF-6, DIFF-7: the response law, its calibration, the apparatus systematic and the controls), C16 (CLOCK-1, CLOCK-5: the one space clock a window integrates against), C24 (BODY-20..22: the tail's event schedule the trigger watches the local field OF), held-measurements (record format, condition semantics and series retention on a carrier)]
---

# C37 — The comparator instrument, clauses CMP-1..CMP-30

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
- **Trigger ring** — the transient ring of consecutive space-tick local field magnitudes a
  `TRIGGERED` controller maintains while watching; never persisted, refilled from live samples
  after a reload or a clock jump.

## Clauses

- **CMP-1 [BEH][T] Formation is parametric, measured on real blocks, and swaps nothing** The machine is
  formed iff the reference arm stands at `C + F`, a measurement arm stands at the smallest `d` in
  `2..maxBaseline` along `−F` whose every intervening cell `C − k·F` (`1 ≤ k < d`) is a structure
  block, and all checked cells lie in loaded chunks; an unloaded chunk leaves the previous formation standing
  rather than declaring the build broken. The build is measured, never re-templated: `baselineM` is
  the arm-to-arm distance, `isolationUnits` and `rangeModules` are counted on the arms' faces, and
  formation checks never place, replace or move a structure block. Breaking any beam block or either
  arm unforms the machine on its next check. `ComparatorGroupTest#formationIsParametricMeasuredAndNeverSwapsBlocks`
- **CMP-2 [BEH][T] Player right-click docks or retrieves a carrier, cycles the plan mode, toggles
  power and asks for the console screen — never copying a record** A server right-click on
  `BlockComparatorController` reaches `handlePlayerUse`: with an `IMeasurementCarrier` in hand and
  an empty dock it places one item into the dock and shrinks the hand by one outside creative mode;
  with a carrier in hand on an occupied dock it refuses (`false`) and changes nothing; with an
  occupied dock and sneak or an empty hand it moves the docked stack into the player's inventory
  (spawning it at the controller only if the inventory is full) and empties the dock; with an empty
  hand on an empty dock it sends the chat readout, additionally cycling the plan mode
  `MANUAL → PLAN → TRIGGERED → MANUAL` when sneaking, and not sneaking it asks for the console
  screen (CMP-26), answering `true` either way; with a non-carrier item in hand on an empty dock it
  toggles `machineEnabled`, sends the chat readout and answers `true`, and on an occupied dock it
  sends the readout, asks for the console screen and answers `true`, leaving the docked carrier
  untouched. The only GUI any click opens is the read-only console screen (CMP-26), and no record is
  copied.
  `ComparatorGroupTest#playerClicksInsertAndRetrieveCarrierWithoutCopying`,
  `ComparatorGroupTest#emptyDockClicksReadOutCycleModeAndTogglePower`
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
  controls from the stick's recorded series. A `TRIGGERED` window's opening, closing and refractory
  are CMP-27's law, and a `TRIGGERED` window never advances `planStep`.
  `ComparatorGroupTest#planAndManualRunOneWindowStepAndAdvanceOnlyOnRecords`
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
  plan mode — each of `MANUAL`, `PLAN` and `TRIGGERED` — dwell, target, controls, stored energy, completed counters and the last recorded
  readout round-trip through NBT; window progress in flight is discarded and restarts from zero at
  load, and the trigger's transient state is never written at all: the ring reloads empty, no
  window is running, the trigger's start tick is unset and the refractory clock restarts with no
  closed window. So the first window after reload integrates exactly the configured dwell, ends at
  a space tick later than every pre-reload record, and never credits the interval spent unloaded.
  `ComparatorGroupTest#chunkReloadKeepsStickRecordsAndNeverCreditsUnloadedDwell`,
  `ComparatorGroupTest#triggeredModeAndPlanModeRoundTripThroughNbt`
- **CMP-12 [BEH][T] The readout carries the record's signal state and refuses never overwrite it**
  Before any window records, the controller readout reports `NO_READING` and no last value. On a
  `RECORDED` window `lastRecordedValue`, `lastRecordedUncertainty` and `lastRecordedTick` become that
  record's value, uncertainty and observation tick and `lastRecordedSignal` becomes the record's
  signal state (`MEASURED_VALUE` when `|value| ≥ uncertainty` with a nonzero regressor,
  `BEYOND_INSTRUMENT_RESOLUTION` when `|value| < uncertainty` with a nonzero regressor,
  `NO_APPLICABLE_SIGNAL` when both `X_g` and `X_e` are zero). A refused window or a pre-window status
  (`UNSUPPORTED_CONTROL`, `NO_ENVIRONMENT`, `NO_POWER`, `NO_CARRIER`, `DISABLED`, `UNFORMED`,
  `TARGET_UNATTAINABLE`) leaves all four last-recorded fields untouched, and so does a `TRIGGERED`
  controller that is only watching: while its ring fills and no window runs, the last recorded
  window's four fields stand unchanged. Site preview flags
  (`environmentAvailable`, `saddleQualifies`, `magneticFieldPresent`, `tailPresent`, `tailQualifies`)
  are reported alongside and never gate `ComparatorModel.read` or the TRIGGERED window's opening —
  a machine whose site reports `tailQualifies` false still records from its own local field.
  `ComparatorGroupTest#readoutSignalFollowsRecordAndSurvivesRefusals`,
  `ComparatorGroupTest#triggeredWatchingNeverOverwritesTheLastRecord`,
  `ComparatorGroupTest#triggeredModeRecordsFromLocalFieldAndReloadsCleanly`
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
  uncertainty** Every recorded comparator record carries exactly seven conditions: `X_g` (unit
  `s^-4 m^-2`), `X_e` (`T^2 m^-2`), `matterSystematic` (`s^-2`), `classicalAxialTidal` (`s^-2`) and
  `systematicFloor` (`s^-2`, the leak fraction's dwell-independent floor
  `leakFraction/(1+isolationUnits)·|classicalAxialTidal|`, `ComparatorModel.java:269,301-302`) with
  their computed values and ABSENT uncertainty (model-derived, error unstated — never zero);
  `baseline` (`m`) with the measured arm separation and `dwell` (`s`) with the window length in
  seconds, both with uncertainty present and equal to `0` (exact build/command settings). `ComparatorModelTest#recordConditionsCarryExactAndUnquantifiedSemantics`.
  FOR: C33's DIFF-6 budget terms alongside DIFF-1's regressors. Unquantified and exact are distinct facts to a reduction (`C33`/held-measurements condition semantics), so an unstated uncertainty must never be written as zero; the floor condition is what lets the reduction split a row's stated uncertainty into its random and systematic parts (CMP-31) without re-deriving the build it was taken on.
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
- **CMP-24 [BEH][T] Radio copy over a transceiver's carrier slot is additive, source-keeping and
  idempotent** A wireless transceiver carries one measurement-carrier slot — index 0,
  `IMeasurementCarrier` items only, one stack of at most one item, persisted under `recordCarrier`
  and round-tripping its records through a real save and load — beside its data-buffer role. On a
  live data network, every 20 scheduler ticks, each enabled, linked, extract-mode endpoint holding
  a docked carrier hands its series to every enabled, linked, inject-mode endpoint holding a
  carrier, through the holder merge law (`copyFrom`: add-only, better precision wins for identical
  meaning): a receiving stick gains exactly the records it lacked, the source stick keeps both its
  series and its slot, a second pass over an already-caught-up pair writes nothing, the network's
  `DataType` buffer is neither read nor written by the copy, and endpoints that are disabled,
  unlinked, without a carrier or refused by the slot's admission take part in neither side.
  `WirelessTransceiverContractTest#radioRecordCopyFansOutKeepsSourceAndIsIdempotent`,
  `WirelessTransceiverContractTest#radioRecordCopyExcludesDisabledUnlinkedAndNonCarrierEndpoints`,
  `WirelessTransceiverContractTest#recordCarrierSlotRoundTripsThroughNbtAndAdmitsOnlyCarriers`
- **CMP-25 [BEH][T] Survival deployment keeps its ground, its slot and its ship, runs on generator
  power, and is craftable** While a controller stands formed with both arms measured in a bound
  slot world and `machineEnabled` is on, it holds its own operation: a Forge chunk ticket over the
  chunks its build spans, a `SpaceManager` occupant reference on its bound cell — so LRU slot
  eviction cannot take the cell out from under it — and, when it stands on a VS ship hull, a load
  hold on that ship; disabling the machine or unforming the build releases every hold, and
  re-enabling re-acquires them. A coal generator placed against a running controller feeds its
  battery through the energy capability with no other source present, and the machine records
  windows on that power alone. Every comparator component — controller, arm, isolation, range —
  is a registered crafting recipe with a positive output count. The player path — build the
  machine, take it aboard a ship, power it, dock a carrier, record a window, retrieve the carrier
  into personal inventory — is pinned end to end through the client's input pipeline by its own
  e2e. `ComparatorGroupTest#enabledComparatorHoldsChunksAndSlotRefAndReleasesOnDisableOrUnform`,
  `ComparatorGroupTest#survivalComparatorRecipesAndCoalGeneratorPowerWork`,
  `E2ComparatorExpeditionE2ETest#playerFliesHisComparatorIntoTheMagnetotailAndRecordsThere`
- **CMP-26 [BEH][T] The controller's console screen shows live status and series progress** The
  controller's pure-read clicks (CMP-2) open a read-only console screen on the controller itself —
  libVulpes' no-inventory modular screen — whose lines carry the instrument's own live figures: the
  operating status, the plan mode with power, stored against maximum FE, the window's elapsed
  against planned ticks, the records written, the last record's value with its uncertainty (or
  `none` before the first record) and the baseline in metres; the figures reach the client through
  the tile's network data, and the screen's lines are held against the server's own answers for the
  same machine. The screen's layout is computed by its drawing code each frame as an anchor plus
  offsets from it — never an absolute screen coordinate stored in config or NBT — and the screen
  only reads: it never writes a record, docks a carrier or changes a setting, and it closes once
  its player leaves arm's reach.
  `MachineGuiClientGroupTest#theComparatorConsoleScreenShowsTheInstrumentsLiveFigures`
- **CMP-27 [BEH][T] TRIGGERED records a window on the local field's own rise and release** In
  `TRIGGERED` mode a formed, enabled, powered controller with a docked carrier samples its site's
  local magnetic field magnitude every environment tick — nothing else: no schedule, no event id,
  no site predicate — into a ring of the last `comparatorTriggerRingTicks` consecutive samples.
  While the ring is short, its samples are not consecutive (a clock jump or a reload breaks
  continuity and empties the ring), or the refractory `comparatorTriggerRefractoryTicks` has not
  elapsed since the last close, the machine only watches (`WATCHING`, no window, no integration
  charge). When a full ring's pre-trigger mean is positive and the newest sample deviates from it
  by at least the trigger fraction (CMP-28's law — a fall triggers as surely as a rise) a window
  opens at that tick, integrates consecutive ticks charging one tick's draw each exactly as a
  manual window, and closes on the earlier of the local release — the field returning to within
  the release threshold of the trigger-time baseline, recording only the ticks actually observed —
  or the planned cap (`max(1, dwellTicks)`, or the target-uncertainty window through CMP-16's
  solver when a target is set), recording at the cap with `windowElapsedTicks` exactly the cap.
  Each close re-arms the refractory and clears the ring; an unreachable target refuses
  `TARGET_UNATTAINABLE` (CMP-5) and resets the trigger state with it; a `TRIGGERED` window reaches
  the carrier exactly as a manual one (CMP-10) and never advances `planStep`; and none of the
  trigger's transient state is persisted (CMP-11).
  `ComparatorGroupTest#triggeredModeRecordsFromLocalFieldAndReloadsCleanly`,
  `ComparatorGroupTest#triggeredWindowClosesAtTargetCapAndHonorsRefractory`,
  `ComparatorGroupTest#triggeredModeAndPlanModeRoundTripThroughNbt`,
  `E2ComparatorExpeditionE2ETest#playerFliesHisComparatorIntoTheMagnetotailAndRecordsThere`
- **CMP-28 [SYS][T] The trigger law is a Schmitt trigger over the instrument's own samples with a
  refractory** `EventTriggerLaw` is pure over doubles: `releaseThresholdFor(f)` answers
  `RELEASE_FRACTION · f` with `RELEASE_FRACTION = 0.5`, refusing non-finite or negative `f`;
  `referenceMean` answers the arithmetic mean of a non-empty list of finite non-negative
  magnitudes and throws on anything else; `shouldTrigger(samples, minSamples, current, f)` throws
  on `minSamples < 1`, an invalid current or an invalid threshold, answers false while the list is
  shorter than `minSamples` or its mean is not positive, and otherwise answers
  `|current − mean| / mean ≥ f`; `released(current, reference, threshold)` answers the strict
  `|current − reference| / reference < threshold` and throws on a non-positive reference; and
  `refractoryElapsed(now, lastClosed, refractory)` throws on a negative refractory, answers true
  when no window has closed (`lastClosed < 0`), false while `now` is before `lastClosed`, and
  otherwise `now − lastClosed ≥ refractory`. The strict `<` on release against the `≥` on trigger
  is the dead band that keeps a closing window from chattering.
  `ComparatorModelTest#eventTriggerLawFollowsSchmittAndRefractoryBoundaries`
  FOR: CMP-14's and CMP-15's floors decide what a window can resolve; this law decides when one
  window ends and the next may begin, so the recording boundary is as pure and boundary-exact as
  the floors it serves.
- **CMP-29 [SYS][T] A record's dwell is its whole-tick window length, its observation tick is the
  end tick, and its stated uncertainty is the quadrature the floors compose** Through
  `ComparatorModel.read`, a record's `dwell` condition is `max(1, windowTicks) · secondsPerTick`
  seconds and its `observedTick` is the end tick passed in; its stated uncertainty is
  `√(random² + systematic²)` with CMP-14's random floor `ASD(L)/√(windowS)` falling as the inverse
  square root of the window and CMP-15's dwell-independent systematic floor, so the total falls
  toward the systematic floor as the window grows and never below it; and an `OVER_RANGE` refusal
  through `read` keeps the residual for diagnosis and writes no record (CMP-18).
  `ComparatorModelTest#windowDwellAndUncertaintyFollowSquareRootRelation`
  FOR: CMP-14's inverse-square-root random floor and CMP-15's quadrature with the systematic floor
  become one stated number on the record — the composition through `read` is what a reduction
  reads, so it is pinned through `read` and not only through the floor functions.

- **CMP-30 [SYS][T] `Outcome` regressor getters expose measured `X_g` and `X_e` on `RECORDED` and `OVER_RANGE`, and NaN on a pure refusal**
  `ComparatorModel.Outcome.xGS4PerM2()` and `xET2PerM2()` (`ComparatorModel.java:417-419`,
  `ComparatorModel.java:422-424`) on a `RECORDED` outcome with a non-null `record()` are finite (not
  `NaN`) and equal bit-for-bit to the `CONDITION_X_G` and `CONDITION_X_E` values present in the record's
  conditions (`ComparatorModel.java:282-285`). On `OVER_RANGE` through `read` (`record() == null`,
  `signalState() == NO_READING`) both getters are not `NaN` and are bit-identical to the `RECORDED`
  getters measured over the same window, position and axis (the overload branch passes the reading's
  measured regressors to `Outcome.refusedWithReading`, `ComparatorModel.java:276-279`,
  `ComparatorModel.java:379-383`). On a refusal with no reading (`NO_ENVIRONMENT`) both getters are
  `NaN` (`ComparatorModel.java:374-377`). Complements CMP-18, which withholds the measurement record on
  overload.
  FOR: maintainer direction of 2026-11-26 «Вторая экспедиция - разделение в записях данных, полученных
  из первой экспедиции.» (gloss: the second expedition separates the contributions in the data obtained
  in the first expedition), on keeping measured regressors available on overload for contribution
  separation
  Pinned by `ComparatorModelTest#outcomeExposesRegressorsOnRecordedAndOverRangeButNotRefusal`.

- **CMP-31 [SYS][T] The reduction is a weighted least-squares fit over the random variance, with the
  systematic span projected out and the estimate's own propagation stated**
  `ResponseCoefficientReduction.reduce` (`ResponseCoefficientReduction.java:294`) fits
  `y = A_g X_g + A_e X_e` (C33's DIFF-1) over the raw `gravityGradient` records in the evidence: one
  row per record whose four condition values (`X_g`, `X_e`, `classicalAxialTidal`,
  `systematicFloor`) are present — rows of another kind or quantity, rows missing a condition and
  rows with no random variance below the systematic floor are skipped, each cause counted and
  announced (`ResponseCoefficientReduction.java:322-353`). Weights are `1/rVar` with
  `rVar = uncertainty² − systematicFloor²` — Gauss–Markov on the random part alone, the systematic
  being modelled rather than averaged away — and the nuisance span
  `{1, sign(tAxial)·systematicFloor}` (`ResponseCoefficientReduction.java:401`), the translation the
  classical tidal background imposes on any build, is projected out of the regressors and the data
  together with the held couplings' contribution (`ResponseCoefficientReduction.java:428`). The
  stated sigma is the propagated uncertainty of the estimate actually made: each row's estimator
  weight — measured by perturbing that row's value alone and reading the estimate's response —
  enters as `weight²·rVar`. Repetition, the same placement measured in more windows, leaves the
  estimate unchanged and divides the random part of sigma by the square root of the window count.
  A campaign the ruled instrument supports — placements around a derived magnetotail, the
  controller's own window length, the PLAN control alternation — meets
  `DriveEvidenceRequirement.requiredFractionalUncertainty()` on every seed, and recovers
  `VacuumCalibration.UNIVERSE`'s own constants because the rows were produced by
  `ComparatorModel.read` under that calibration. REGIONS: `recovery`,
  `weights on the random variance`, `the systematic span`, `repetition`,
  `the first drive's requirement`. Pinned by
  `ResponseCoefficientReductionTest#weightedFitAbsorbsTheSystematicSpanAndPropagatesItsOwnSigma`,
  `ResponseCoefficientReductionTest#repeatedWindowsAverageTheRandomPartAsOneOverSqrtWindows`,
  `ResponseCoefficientReductionTest#aRuledTailCampaignMeetsTheFirstDriveRequirement`.
  FOR: C33's DIFF-1 law, whose couplings the chain exists to separate, on the maintainer direction of
  2026-11-26 «Вторая экспедиция - разделение в записях данных, полученных из первой экспедиции.»
  (gloss: the second expedition separates the contributions in the data obtained in the first
  expedition).
- **CMP-32 [SYS][T] A refusal partitions by cause, announces the rows it would not use, and never
  writes a half-answer** `reduce` answers `ESTIMATED` only when at least one coupling earned its
  estimate; every other verdict refuses with a non-empty reason, writes no record, and leaves no
  coupling claiming a state it did not earn. The partition: `UNRESOLVED_INSUFFICIENT_VARIATION`
  when a coupling's regressor shows no variation the span has not absorbed — both regressors
  constant, or the two collinear at `|ρ| ≥ 1 − 1e-9` (`ResponseCoefficientReduction.java:483-503`) —
  with the missing variation named and the couplings `NOT_SEPARATED`;
  `NOTHING_TO_ESTIMATE` when both couplings were supplied held and no row is fit
  (`ResponseCoefficientReduction.java:363`); `NO_USABLE_EVIDENCE` when no row entered, every skip
  cause named with its count (`ResponseCoefficientReduction.java:369`); and `CONTRADICTED_MODEL`
  when the weighted residuals exceed `CONTRADICTION_CHI2_PER_DOF = 4` per degree of freedom
  (`ResponseCoefficientReduction.java:84,571`) — the real chi-square and dof are carried on the
  refusal as the diagnosis, and no derived record is written, because a contradiction is not fixed
  by lower noise or more copies. A usable majority with unusable rows still estimates, with the
  skips announced beside the estimate. REGIONS: `estimated with announced skips`,
  `insufficient variation`, `collinear regressors`, `nothing to estimate`, `no usable evidence`,
  `contradicted`. Pinned by
  `ResponseCoefficientReductionTest#refusalsPartitionByCauseAndAnnounceUnusableRows`,
  `ResponseCoefficientReductionTest#contaminatedValuesContradictTheLawAndWriteNothing`.
  FOR: HYPER-14's real-and-unreducible rule (C25) — a measurement taken before the constant that
  would free it is refused with the cause named, never silently folded into a wrong estimate.
- **CMP-33 [SYS][T] A supplied derived coupling is subtracted and HELD, never re-derived, and its
  own uncertainty propagates through the fit's sensitivity** A `DERIVED_COEFFICIENT` record for one
  of the two coupling quantities in the evidence is a supplied held constant: the best-precision
  record per coupling is the one held, its value times each row's regressor is subtracted from the
  data (`ResponseCoefficientReduction.java:428`), the coupling is reported `HELD` with the supplied
  value and sigma and hands no record, and the freed coupling's sigma is
  `√(randomPart² + sensitivity²·sigmaHeld²)`, where the sensitivity is the estimate's response per
  unit change in the supplied value. A held value wrong by more than the evidence can absorb is a
  named `CONTRADICTED_MODEL` refusal, never a silent wrong estimate; a small error moves the freed
  estimate by exactly that sensitivity. Reducing never consumes the evidence: the input records are
  unchanged. Pinned by
  `ResponseCoefficientReductionTest#heldCouplingsAreSubtractedAndTheirUncertaintyPropagates`.
  FOR: HYPER-14 (C25) — each experiment yields the constant the next needs to subtract a term it
  cannot otherwise isolate; the holder's precision-merge law (held-measurements INV-MSR-01) is what
  makes supplying the same constant twice harmless.

## Where the boundary runs

- **Never a site-predicate gate.** `SaddlePredicate.qualifies` and `MagnetotailPredicate.qualifies`
  are preview flags on the readout and probe; `ComparatorModel.read` and the window path never call
  them to decide whether to measure, and the TRIGGERED window's opening is no exception — it reads
  only the local field magnitude (CMP-27), so a site the predicate rejects can still record.
- **The e2e walks deployment and flight into the tail, not the close law's finer branches.** The
  client-input e2e (CMP-25, CMP-27) walks build, survival generator power, click grammar (mode,
  power, dock), piloting out of the planet into a space cell, a raw-thrust transfer to a magnetotail
  nose site, a `TRIGGERED` window recorded on the local field there, and hand retrieval on the deck.
  The window-close law's finer branches — early release versus planned cap, target-uncertainty
  solving and refusal, refractory timing, continuity breaks and non-persistence — are pinned by the
  booted server mechanics group at sites it can reach by arrangement.
- **The console screen is the controller's own, and it only reads.** The readout reaches the player
  as chat on every answered click and as the console screen on the pure-read clicks (CMP-26); CMP-2's
  click grammar remains the whole player control surface — the screen carries no control that
  writes, and its layout law binds it to the screen it is drawn on.

## Status

| Clause | State | Pinned by / owed |
|---|---|---|
| CMP-1..CMP-12 | `[BEH][T]` | `ComparatorGroupTest` methods named in each clause (booted server mechanics) |
| CMP-13..CMP-23 | `[SYS][T]` | `ComparatorModelTest` methods named in each clause (unit, pure law and record oracle) |
| CMP-24 | `[BEH][T]` | `WirelessTransceiverContractTest` methods named in the clause (booted server mechanics) |
| CMP-25 | `[BEH][T]` | `ComparatorGroupTest` methods named in the clause plus `E2ComparatorExpeditionE2ETest` (client-input e2e) |
| CMP-26 | `[BEH][T]` | `MachineGuiClientGroupTest#theComparatorConsoleScreenShowsTheInstrumentsLiveFigures` (client-input mechanics) |
| CMP-27 | `[BEH][T]` | `ComparatorGroupTest` methods named in the clause plus `E2ComparatorExpeditionE2ETest` (client-input e2e) |
| CMP-28..CMP-29 | `[SYS][T]` | `ComparatorModelTest` methods named in each clause (unit, pure law) |
| CMP-30 | `[SYS][T]` | `ComparatorModelTest#outcomeExposesRegressorsOnRecordedAndOverRangeButNotRefusal` (unit, pure law) |
| CMP-31..CMP-33 | `[SYS][T]` | `ResponseCoefficientReductionTest` methods named in each clause (unit, pure law) |
