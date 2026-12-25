---
id: ship-flight-model
owns: [ship/, api/IShipActuatorBlock.java, block/BlockReactionWheel.java, block/BlockOmniThruster.java, block/ChemicalMotorActuators.java, integration/vs/FlightBillSurvey.java, integration/vs/HullSurvey.java, integration/vs/PhysicsUnits.java, integration/vs/ShipHullMass.java, integration/vs/ShipInertiaWriter.java, integration/vs/ShipMassTrigger.java, integration/vs/ShipPropellant.java, integration/vs/StellurgyBlockMass.java, integration/vs/StellurgyWorldGravity.java, tile/TileReactionWheel.java]
entrypoints: [TileAdvancedFlightComputer#update→tickFlightModel, TileAdvancedFlightComputer#onPhysicsTick, ShipMassTrigger.Hooks#onShipNamed, TileRocketAssemblingMachine#scanRocket (tier-2 readout)]
depends-on: [util-core (WeightEngine), dimension-planets, network-wire, rocket-assembly]
depended-by: [hyperdrive, client-render (HUD lines)]
contracts: [C1, C2, C3, C5, C7, C9, C10, C22]
confidence: high for the kernel (unit-pinned), medium for the in-world wiring (e2e owed)
---
## Purpose

Turns what a tier-2 hull IS — its blocks, what they hold, who rides it, which devices aboard can push
or turn it — into what it can DO, and makes the flight controller fly by that. One mass model for
every physics object; one actuator abstraction; one readout every surface draws from.

## Responsibility boundary

Owns: the mass frame and its write into the physics record; the per-world gravity port; the actuator
abstraction and the two devices that implement it; the clean-authority solve, recipes and command
composition; the derived flight model on the flight computer, its rebuild triggers and readout
channels; the controller's allocation step. Does NOT own: the flight LAW (velocity/attitude targets —
`FreeFlightPhysics`, rocket-entity), pilot input and seat binding (C9), the assembler's scan walk
(rocket-assembly), the drive/shield readouts (hyperdrive, shields), crossing (C18/C22), and flying an
order with nobody at the stick (`ship/guidance/`, ship-guidance), which publishes the same
`FlightCommand` the pilot's input does and reads the live capability to plan a stop.

## Key types

| type | role |
|---|---|
| `ShipMassFrame` / `ShipMassFrameBuilder` / `MassContributor` | structural/content/reaction/crew kg, CoM, body-frame inertia about CoM; order-independent, regularised tensor |
| `ShipHullMass` | authoritative pass over a ship (structure+content+crew) or a pad box (no crew), subspace frame |
| `ShipMassSource` / `FlightComputerMassSource` | the port every mass reader asks, by durable id; today's implementation answers only for a craft that carries a flight computer |
| `ShipInertiaWriter` / `ShipMassTrigger` | write mass+CoM+tensor together; recompute on `ShipNamed`, background round |
| `StellurgyBlockMass` / `StellurgyWorldGravity` / `PhysicsUnits` | block mass for the engine's delta path; per-world gravity; SI↔engine factor |
| `IShipActuatorBlock` | block contributes actuators (design) and says whether it works (live) |
| `Actuator` / `ActuatorId` | a bounded linear wrench contribution: point force `[0,1]` or pure torque `[-1,1]` + momentum capacity |
| `ReactionWheel` / `ChemicalMotor` | what each device IS to the physics system, with no world: a wheel's three torques and figures, a motor's force at its block centre away from a given nozzle |
| `ControlFrame.HELM` | the helm frame every flight model is solved in (the flight law's body basis at identity) |
| `ShipCapability` / `BoundedSimplex` / `Recipe` | 12 directions × {sustained, burst} clean authority by LP, cached recipes |
| `ControlScheme` / `CleanAxisScheme` / `ActuatorCommand` / `MomentumStore` | wanted accel → throttles → wrench; stored-momentum bookkeeping |
| `Propellant` / `PropellantDemand` | what feeds one regime of a drive (a fluid, or a pair split by O/F) and what it takes and pushes at full throttle |
| `PropellantBudget` / `PropellantLedger` / `StepConditions` | what a step may eject; the account between the step that ejects and the tick that drains; the step's budget, pressure and boost switch |
| `FlightComputerCadence` | the computer's periodic rounds' phase law: a ship's own id, never the shared clock |
| `ShipPropellant` | the pool's holders aboard: measured every tick, drained in whole millibuckets, the physics record moved by the drain |
| `ShipFlightModel` / `ShipReadout` | immutable DESIGN+LIVE capability at a revision; the primitives + arithmetic all surfaces use |
| `FlightBill` / `FlightBillSurvey` | Δv aboard per regime and the ascent, landing and climb-back legs, the flight law run forward; the body below as the law sees it |
| `HullSurvey` | one visit: mass frame + design/live actuators + construction count |
| `BlockReactionWheel` / `TileReactionWheel` | three pure-torque actuators; stored momentum in tile NBT |

## Mechanics

- **MECH-SFM-01 — mass frame.** One accumulating pass shifted to the CoM by the parallel-axis theorem;
  a block is smeared over its extent so a single cube or a mast stays invertible
  (`ship/mass/ShipMassFrameBuilder.java`) `[T]` (`ShipMassFrameTest`). Frame is the ship's SUBSPACE.
  `MassContributor` — what the pass accumulates — lives in the pure module root; the frame and its
  builder stay in the main
  tree, as does the `ShipMassSource` port that returns the frame.
  The crew walk takes a copy of the world's entity population: its carried-state queries can load
  chunks through `Entity.isInLava`, whose block reads bring persisted entities into that same world
  list (`integration/vs/ShipHullMass.java:197-215`). A newly loaded body can enter the next round.
- **MECH-SFM-02 — the write seam.** `ShipNamed` ASSEMBLED/PASTED compares then writes; LOADED writes
  without comparing; the AFC's round writes content+crew every `MASS_ROUND_TICKS` (`tunable`, phased
  by ship id) (`integration/vs/ShipMassTrigger.java`, `tile/TileAdvancedFlightComputer.java:1373`,
  `ship/control/FlightComputerCadence.java`) `[T]`.
  Every frame it writes, and the one `HullSurvey` builds the flight model on, comes through the port
  `ShipMassSource` (`integration/vs/FlightComputerMassSource.java`): a craft WITHOUT a flight computer
  is answered `null` and keeps the physics engine's own mass (ruled 2026-08-17) `[A]` — no test
  weighs a computer-less hull, because every tier-2 fixture carries a computer.
- **MECH-SFM-03 — gravity field.** A space cell: the framing body's captured law, felt radially
  about the cell's origin where the body sits — the surface value at and below the body's radius,
  the inverse square above it, one g the engine's own in the world's own blocks, so a craft's
  thrust-to-weight reads the same in a cell as on the body itself (C24 BODY-19;
  `integration/vs/StellurgyWorldGravity.java:93-115`); a registered Stellurgy world: the configured
  vector × that body's law at the asked position, its stated surface multiplier at a null position
  falling off with altitude (`:120-133`); anything else — a null world, vanilla, foreign — the
  configured vector unchanged (`:89-91,122-124`) `[T]`.
- **MECH-SFM-04 — actuators.** A chemical motor is one force at its block centre pushing AWAY from its
  nozzle (`ship/control/ChemicalMotor.java`) `[T]`; the nozzle is where the motor is DRAWN pointing — the
  ACTUAL-state facing (which follows the feeding tank) for up and down, its opposite sideways (blocks
  MECH-BLK-29), so a sideways motor pushes toward its tank — and it works unless worn to its last stage:
  the two things the world tells it (`block/ChemicalMotorActuators.java`) `[T]` sideways
  (`TierTwoCraftFlightModelGroupTest#aSidewaysMotorPushesTowardTheTankOrCoreThatFeedsIt`), `[V]` the wear. Its force is the engine law at the world's pressure, the
  least over the regimes the registry and the weight table give it, and it declares each regime's
  full-throttle mass flow and power (`ChemicalMotor#fromRegimes`, `PropellantDemand`; C10 STAT-30, 31,
  37); a nuclear nozzle is fed the power of the core column behind it (STAT-36) `[V]`. A reaction wheel is three pure torques (`TORQUE`,
  `MOMENTUM_CAPACITY`, `tunable`) (`ship/control/ReactionWheel.java`) `[T]`; its block only places it
  (`block/BlockReactionWheel.java`). An omnidirectional thruster is up to five forces at its block
  centre, one per free nozzle, each pushing away from its nozzle at `THRUST_PER_NOZZLE_N` (`tunable`);
  the face it is mounted on is never a nozzle (`ship/control/OmniThruster.java`) `[T]`. Which nozzles
  are free is the world's: the face it was placed against is its support, and every other face whose
  neighbour cell is air is free (`block/BlockOmniThruster.java`) `[V]`. The device definitions live in
  the physics system, so the kernel is tested with production's own devices and no world.
  A plasma torch is a containment-capped divertor: its cruise column and boost twin
  (`Actuator.reactionDrive` + `Actuator.boostOf`, the STAT-42 shape) are emitted only while its
  chamber's containment wall holds, and each regime's mass flow is the chamber's density cap through
  the throat — the one engine family whose flow the containment fixes rather than the structure
  (C32-3, C32-7; `block/ChemicalMotorActuators#addPlasmaTorch`, `block/BlockPlasmaTorchMotor#addActuators`)
  `[V]` — the pure laws `[T ContainmentLawsTest]`.
- **MECH-SFM-05 — clean authority.** Per signed direction and endurance: maximise `s` subject to
  `W u = s t` (t = unit force, or `I·axis` for a rotation), each throttle in range; sustained solves
  over sustained devices only; burst over all, and IS the sustained recipe when no better
  (`ship/control/ShipCapability.java:75-95,190-338`) `[T]` (`ShipMotionLawsTest`).
- **MECH-SFM-06 — composition.** Per axis `p = want/authority`, sustained recipe if it suffices else
  burst, clipped at 1; one global λ over the summed throttles; then each stored-momentum device
  clipped to what its capacity still allows (`ship/control/CleanAxisScheme.java`) `[T]`. The burst is
  taken only if every wheel it leans on can take THIS step's share of it on top of what the axes
  already composed took from the same wheel; otherwise the sustained recipe (`burstIfItCanDeliver`)
  — so the final clip never bites a balanced recipe and a spent wheel stops
  short of full by up to one step's share.
- **MECH-SFM-07 — rebuild.** The AFC re-surveys when the physics record's construction count moved
  (coalesced to `SURVEY_MIN_TICKS`, `tunable`), on the load round, or when it has no model; posts
  `FlightModelChangedEvent`; seeds wheel momentum from wheel tiles once and writes it back every tick
  (`tile/TileAdvancedFlightComputer.java:1474-1503`, the load round phased by
  `ship/control/FlightComputerCadence.java`, `ShipDataMethods.java:39`) `[V]`.
- **MECH-SFM-08 — the controller.** With Flight Assist off and a throttle held, the command carries a
  body-frame thrust instead of a velocity, and the wanted linear accel is the hull's own authority in the
  held directions (INV-SFM-19, `ship/control/ShipThrust.java`) `[T]`; otherwise it is a velocity, and
  wanted linear accel (deadbeat + gravity feed-forward, uncapped)
  and angular accel (attitude law, rate capped at `min(old cap, max(sqrt(2·α·angle), |ff|))`) →
  SI ÷ `PhysicsUnits.ACCELERATION` → ship frame → `scheme.allocate(live, …)` → wrench ×
  factor → world → applied (`tile/TileAdvancedFlightComputer.java:2142-2291`) `[V]`. No model ⇒ no
  force, saturated. A craft the world carried in the last step (`WorldPhysicsCollider#takeSupportingContacts`),
  moving no faster than two steps of free fall, under its own flight law's idle command (no velocity, no
  push and no turn — a push carries no velocity, so idleness asks the thrust too) is asked for NOTHING — no
  force, no torque, no propellant — and that is touchdown, which
  disarms the unmanned hold (C9 SHIPCTL-21) `[T]` (`TileAdvancedFlightComputer#onPhysicsTick`, `#isIdle`).
- **MECH-SFM-09 — readout channels.** Pilot-seat occupant and open-console viewers get
  `PacketShipReadout` on a new revision, and the live slice at most every `READOUT_PUSH_TICKS`
  (`tile/TileAdvancedFlightComputer.java:1701`) `[V]`; the assembler sends its scan readout to whoever pressed Scan/Build
  (`TileRocketAssemblingMachine.java:740`) `[V]`.
- **MECH-SFM-11 — consumption** (C10 STAT-38..44). Metered (`rocketRequireFuel`), the survey measures the
  pool in the holders aboard — the rocket fuel tanks it was built with among them (`TileFuelTank`, STAT-44)
  — and puts each working drive into LIVE at the one regime it is fed (the least-force regime while several
  are fed, an interim rule until a per-engine console setting exists), or
  leaves it out and names what it waits for (`integration/vs/HullSurvey.java`, `Actuator#fedBy`). Each
  physics step allocates under a `StepConditions` — the ledger's budget, the pressure the game tick read,
  the cruise columns — and books what the command ejected (`TileAdvancedFlightComputer#onPhysicsTick`,
  `PropellantLedger`). Each game tick drains what was booked as whole millibuckets, moves the physics
  record by the drained mass at its holders, settles the pool, and rebuilds the model when the set of
  fluids aboard, the switch, or the pressure band changed (`#tickPropellant`, `ShipPropellant`,
  `ShipInertiaWriter#removeFrom`) `[T]` (`PropulsionLawsTest`; in-world
  `TierTwoCraftFlightModelGroupTest#aBurnDrainsWhatItEjectsAndAnEmptyTankIdlesTheDrive`,
  `#withConsumptionSwitchedOffABurnTakesNothing`, `#propellantWeighsItsRealMassWhateverTheContentScale`).
  The frame's `reaction` term is the pool's fluids at their real mass (`ShipHullMass#addHeld`). Not built:
  power budgets, the boost switch's key.
- **MECH-SFM-12 — the bill** (C10 STAT-25, STAT-45..49). When the computer solves a model it takes the
  bill on the game thread, where the ship stands then: the Δv aboard per regime of the LIVE drives over the
  surveyed pool, and — for a world with a field and an orbit line — the ascent from the pose to
  `#entryCeiling`, the landing to the highest ground under the hull's footprint
  (`TerrainHeightFinder#terrainTopOfFootprint`, offset by the pose's height above the hull's lowest point),
  and the climb back from there, each stepped on the physics step through the drag factor, the velocity law
  with its feed-forward, the LIVE heave recipe and its flow, and the field (`integration/vs/FlightBillSurvey`,
  `ship/control/FlightBill`). At most `FlightBill.MAX_STEPS` steps a bill; it rides the readout
  (`ShipReadout#withBill`, the console's `ShipReadoutText#console`) and the `FlightModelChangedEvent`; the
  HUD does not carry it. Nothing decides on it `[T]` (`PropulsionLawsTest`, `ShipMotionJointsTest`,
  `ShipReadoutTest`, in-world `TierTwoCraftFlightModelGroupTest#aCraftCarryingItsAscentBillCrossesTheLineAndOneShortOfItDoesNot`).
- **MECH-SFM-10 — tier-2 assembly gate.** A build with an AFC skips the rocket thrust/fuel checks
  (`TileRocketAssemblingMachine#scanRocket`); its scan readout is solved on the pad's mass frame with every
  rocket fuel tank FULL (`HullSurvey#padMassWithTanksFull`), and under a DESIGN TWR of 1 in the local field
  the first press warns and remembers the TWR, a press on the same build assembles
  (`#assembleRocket`) — so empty tanks and an unfed LIVE set never decide a build (C10 STAT-12) `[T]`
  (`TierTwoCraftFlightModelGroupTest#theAssemblerJudgesAShipFullAndAsBuilt`).

## State & persistence

| key | owner | note |
|---|---|---|
| `storedMomentumX/Y/Z` | `TileReactionWheel` | N·m·s given to the hull per ship axis; rides tile NBT through crossings |
| — | flight model, recipes, readout | derived, never saved (STAT-2) |
| `constructionRevision` | `ShipData` (vendored VS) | transient; only CHANGE is meaningful |

## Invariants

- **INV-SFM-01** `[T][SYS]` Every recipe keeps each throttle in its device's range and leaves off-axis
  force/torque ≤ `AllocationTolerances` (1e-6 of the largest column; measured worst 1.9e-15)
  (`ShipMotionLawsTest#everyRecipeStaysInRangeAndDoesOnlyWhatItNames`). FOR: INV-SFM-10.
- **INV-SFM-02** `[T][SYS]` A sign is not a symmetry: 2 aft + 1 fore engines give surge 2T : T. Pinned by `ShipMotionLawsTest#aSignIsNotASymmetry`. FOR: INV-SFM-10.
- **INV-SFM-03** `[T][SYS]` A bad build is weak, never spinny: an off-centre engine is not clean thrust. Pinned by `ShipMotionLawsTest#anOffCentreEngineIsNotCleanThrust`. FOR: INV-SFM-10.
- **INV-SFM-04** `[T][SYS]` A wheel turns, never pushes, and only for `capacity/torque` seconds; a full
  wheel turns no more in that sense and can unwind. Pinned by `ShipMotionLawsTest#aWheelTurnsButDoesNotPush`, `ShipMotionLawsTest#aFullWheelTurnsNothingMore`. FOR: INV-SFM-10.
- **INV-SFM-05** `[T][SYS]` Recipes are bit-identical under any listing order (`ActuatorId` sort + Bland). Pinned by `ShipMotionLawsTest#theAnswerDoesNotDependOnListingOrder`. FOR: INV-SFM-10.
- **INV-SFM-06** `[T][SYS]` A combined command never drives a device past full and keeps the requested
  proportions (λ); the live momentum clip is a SECOND defence of the range, not of the proportions. Pinned by `ShipMotionLawsTest#aCombinedCommandIsScaledNotClipped`. FOR: INV-SFM-10.
- **INV-SFM-07** `[T][BEH]` Cargo lowers acceleration, never force; TWR is about the local field and is
  infinite where there is none (`ShipReadoutTest`). Pinned by `ShipReadoutTest#cargoLowersAccelerationNotForce`, `ShipReadoutTest#thrustToWeightIsAboutTheLocalField`.
- **INV-SFM-08** `[V][BEH]` Mass is planet-independent; gravity enters only the field and TWR.
- **INV-SFM-09** `[V][BEH]` A hull with no actuators does not move under command — no e2e pins this yet. `tile/TileAdvancedFlightComputer.java:2255-2284` (force and torque stay zero unless `scheme.allocate` returns them), `CleanAxisScheme.java:53-56,95`.
- **INV-SFM-10** `[A][BEH]` A built ship accelerates as its readout predicts — no e2e pins this yet.
- **INV-SFM-11** `[T][V][SYS]` A wheel the command leaves idle is given back its momentum: run
  toward empty, never past, while the sustained rotation recipes cancel its moment, in the room the
  command left (one common factor, the command never scaled for it); a wheel the command uses is not
  touched, and one whose moment nothing sustained can cancel keeps what it holds
  (`CleanAxisScheme#desaturate`; `ShipMotionLawsTest#anIdleWheelIsGivenBackByTheThrustersWithoutTurningTheHull`,
  `…#aWheelInUseIsNotUnloadedUnderTheCommand`; in-world `TierTwoCraftFlightModelGroupTest#anIdleCraftGivesItsWheelBack`,
  a wound fixture wheel 0.0588 → 0 of capacity in 20 ticks). On a metered craft the
  thrusters' share of it is propellant like any other (C10 STAT-39). FOR: INV-SFM-10.
- **INV-SFM-12** `[T][SYS]` A command is delivered exactly, or less and flagged saturated — never on an
  axis not asked for, never the wrong sign, never more; every throttle in range and every wheel inside
  its capacity, on every step of a held command from any wheel state, a wheel inside its last step
  included; and a command the hull can hold is delivered exactly, never flagged. REGIONS:
  `delivered whole`, `saturated`, `an empty wheel`, `a full wheel`, `a wheel inside its last step`,
  `two axes sharing a wheel`. FOR: a pilot's
  command does what it names and nothing else (C9 ship control) — the craft does not turn under a
  straight push. (`test/unit/ShipMotionLawsTest#everyCommandIsDeliveredCleanlyOrLessAndSaidSo`:
  300 generated hulls × 12 commands × 90 steps, arrival counted at the call;
  `…#whatTheHullCanHoldIsDeliveredExactlyFromAnyWheelState`, judged by the symmetric hull's geometry;
  in-world
  `TierTwoCraftFlightModelGroupTest#aCraftWhoseWheelIsSpentDoesNotTurnUnderAStraightCommand`, max
  |ω| 3e-13 rad/s against 7.4 with the burst taken unconditionally).
- **INV-SFM-13** `[T][SYS]` What the readout states for a LIVE direction and endurance is what the
  scheme delivers: a command in that direction at the readout's figure is delivered whole — for a
  translation the figure is the force over the hull's whole mass, for a rotation the angular
  acceleration itself — and a direction the readout calls `NO_AUTHORITY` is delivered nothing. FOR:
  INV-SFM-10 (a built ship accelerates as its readout predicts). The joint readout ↔ scheme; each side's
  own law is INV-SFM-07 and INV-SFM-12. Pinned at the handoff, each witnessed by breaking the handover
  in `ShipReadout#of` (`test/integration/ShipMotionJointsTest#aReadoutFigureIsDeliveredWhole`,
  `…#aDirectionTheReadoutCallsUnavailableIsDeliveredNothing`); the cargo joint MECH-SFM-01 ↔ INV-SFM-07
  by `…#cargoTheFrameWeighsIsTheMassTheReadoutDividesBy`.
- **INV-SFM-14** `[T][BEH]` A motor worn to its last stage puts no force into the craft: it stays in
  DESIGN, so the readout shows what was lost, and is absent from LIVE, the only set the flight computer
  allocates over. The kernel knows no wear — it takes each device as a force interval from zero to its
  maximum — so the decision is the world side's, in three places: the wear threshold
  (`block/ChemicalMotorActuators.java`, `working`), the routing into LIVE (`integration/vs/HullSurvey.java`,
  `collect`) and the controller allocating over `model.live()` (`TileAdvancedFlightComputer.java:2278`).
  Wear is not a hull change, so a motor worn in flight is dropped at the next load round of the survey
  (`MASS_ROUND_TICKS`, 100 ticks, `TileAdvancedFlightComputer.java:1373`) and pushes until then `[V]` —
  a divergence from this clause, open: either the latency becomes part of it, or a wear change marks the
  model stale.
  Pinned by `test/server/TierTwoCraftFlightModelGroupTest#aMotorWornToItsLastStagePutsNoForceIntoTheCraft`,
  witnessed at each of the three places (maintainer 2026-10-07: *"Ядро не знает про износы, в том числе про
  полностью сломанное. Оно оперирует силами, точнее, промежутками от нуля до максимума силы. Переход из
  мотора в силу делает Minecraft"*).
- **INV-SFM-15** `[T][V][SYS]` A physics step flies ONE command whole — never the velocity of one with the
  attitude or rate of another. The flight computer's command is written on the server game thread and
  flown on the physics thread on every step until the next, so its parts (velocity to hold, angular
  velocity, attitude target) cross as one value: an immutable `ship/control/FlightCommand`, published
  through one `volatile` reference per channel (`TileAdvancedFlightComputer#flightCommand`, and
  `#probeCommand`, which outranks it while set), and read once per step at the top of
  `TileAdvancedFlightComputer#onPhysicsTick`, which flies that object alone. The flight model crosses the
  same way (`#flightModel`). FOR: a pilot's command does what it names and nothing else (C9 ship
  control) — a half-updated command is one nobody gave. **Pinned half — the value**: the value cannot
  change after it is published — nothing its publisher still holds and nothing a reader is handed
  reaches inside it (`test/unit/ShipMotionLawsTest#aPublishedCommandCannotChangeUnderItsReader`).
  **Pinned half — the read** `[T]`: the step flies the one object it captured at its top, not what the
  reference holds at each use — pinned through the seam a test mixin built between the capture and
  the first use, which stages one mid-step publication of a hover command over the computer's own
  reference while the window reads the velocity change across the staged step
  (`test/server/TierTwoCraftFlightModelGroupTest#aPhysicsStepFliesTheCommandItReadAtItsTop`, witnessed
  by the controller re-reading its reference at the velocity use — the staged step then flies the
  velocity of one command with the attitude of another).
- **INV-SFM-16** `[T][V][SYS]` No physics step books a wheel while its momentum is being seeded. The physics
  step books what each wheel gives (`MomentumStore#absorb`, a read-modify-write) on the physics thread,
  and the game thread seeds a newly surveyed wheel from its tile (`MomentumStore#restore`); the map is
  concurrent, which makes each read and write safe but not the pair. The two never meet on one wheel
  because of an ORDER: the survey seeds every new wheel BEFORE it publishes the model that lists it
  (`TileAdvancedFlightComputer#rebuildFlightModel`: the seeding loop, then `ShipFlightModel.solve`, then
  `flightModel = model`), and a step books only the wheels of the model it read. A change that seeds
  after publishing, or books a wheel absent from its model, breaks it. FOR: INV-SFM-11 (a wheel's
  momentum is conserved — given back, never invented or lost). Pinned through the seam a test mixin
  built at the publication itself — the write of the solved model into the published reference, after
  the seeding stretch — reading the published model's listed wheels against the seeded set
  (`test/server/TierTwoCraftFlightModelGroupTest#aWheelIsSeededBeforeTheModelListingItIsPublished`,
  witnessed by the survey's seeding call dropped: the publication then lists a wheel with no seed
  landed under it).
- **INV-SFM-17** `[T][SYS]` An omnidirectional thruster pushes away from each free nozzle it is given and
  from nothing else: one force per free nozzle, at its block's centre, against that nozzle's direction, of
  `THRUST_PER_NOZZLE_N`; its mounting face never pushes, even when it is listed free; and no two of its
  forces share an identity.
  REGIONS: `no free nozzle`, `every face free`, `the mounting face listed free`. FOR: maintainer 2026-10-26, *"Он ставится одной стороной на блок корабля и даёт доступную тягу
  по всем направлениям, кроме опорного, где сопло не заслонено блоком."* (it is mounted by one side on a
  ship block and gives thrust in every direction but the supporting one, where the nozzle is not covered
  by a block). Pinned by `test/unit/ShipMotionLawsTest#anOmniThrusterPushesAwayFromEachFreeNozzleOnly`.
- **INV-SFM-18** `[T][BEH]` On an assembled craft, a thruster's nozzle covered by a block of the hull puts
  no force into the craft, and each nozzle in open air puts its rated push: the live authority in the
  direction the covered nozzle would push carries none of that thruster's thrust, while the direction of
  every free nozzle carries `THRUST_PER_NOZZLE_N` of it. The decision is the world's
  (`block/BlockOmniThruster.java`, `addActuators`: free is an air neighbour); the kernel only takes what
  it is handed. Pinned by
  `test/server/TierTwoCraftFlightModelGroupTest#aCoveredNozzlePutsNoForceIntoTheCraft`.
- **INV-SFM-19** `[T][SYS]` With Flight Assist off, a held throttle asks the hull for its live SUSTAINED
  authority in each held signed direction of the ship's own frame, scaled by the deflection — surge by
  the forward throttle, sway by the strafe, heave by the vertical — and for nothing on an axis not held;
  no velocity is held, gravity is not fed forward, and no speed bounds it: the craft accelerates for as
  long as the throttle is held. A direction with no sustained authority is asked for nothing.
  FOR: maintainer 2026-08-15, *"полет без flight assist должен не иметь предела абсолютной скорости — мы
  имеем только максимальное ускорение, которое может выдать корабль"* (flight without flight assist must
  have no limit on absolute speed — we only have the maximum acceleration the ship can deliver).
  Pinned by `test/unit/ShipMotionLawsTest#aHeldThrottleAsksForTheHullsAuthorityAndNoSpeed` (the law), and
  in a running world by
  `test/server/TierTwoCraftFlightModelGroupTest#withTheAssistOffAHeldThrottleAcceleratesAtItsAuthorityPastEveryFormerSpeedBound`
  (the seat's full heave, held: the craft accelerates at the readout's sustained figure from 28 to 507
  blocks per engine second, through the assist's ceiling and the substrate's former freeze; at zero
  gravity, in vacuum, heave only).

- **INV-SFM-20 [T][SYS]** A full mass read of a loaded hull returns its frame and loads nothing:
  the crew pass is a pure lookup over bodies already in the loaded list — carried-ness is a stored
  fact (a seat or a deck episode), never a per-read deduction from the world — so a saved entity
  chunk at the hull's border stays on disk through the read. FOR:
  MECH-SFM-02's authoritative mass recompute must finish rather than leave the old physics mass in
  place after a failed read, and must not spend its round pulling disk chunks in. [V]
  `integration/vs/ShipHullMass.java:228-268`.
  Pinned by `TierTwoCraftFlightModelGroupTest#aCrewMassReadLeavesASavedEntityChunkOnDisk`.

- **INV-SFM-21** `[T][SYS]` A round the flight computer runs on a period is phased by the ship's own
  identity and never by the shared clock: over any window of one period each ship's round fires on
  exactly one tick — the one where `now + floorMod(seed, period) == 0 (mod period)`, `seed` the
  durable id's low bits — so two ships fire together only when their seeds are congruent modulo the
  period, and a ship's consecutive rounds are exactly one period apart, never jittered
  (`ship/control/FlightComputerCadence#identityRoundDue`, called by `TileAdvancedFlightComputer#tickMassRound`
  and `#tickFlightModel`'s load round). REGIONS: `a seed congruent to 0`, `a seed congruent to 1`,
  `a seed congruent to period - 1`, `a negative seed`, `period 1`, `the mass round's period`.
  FOR: MECH-SFM-02's mass round — a
  fleet of loaded hulls must not stack every hull walk onto the one tick a shared-clock phase would
  pick. Pinned by `ShipMotionLawsTest#aShipsRoundFiresOnItsOwnPhaseNotTheSharedClock`.
- **INV-SFM-22** `[T][SYS]` The Tier-1 flight actuators are craftable: the omni thruster and the
  reaction wheel each have a registered crafting recipe with a positive output count, so a Tier-1
  ship's drive hardware is survivable-obtainable and never creative-only. Pinned by
  `MachineDomainSmokeTest#tierOneFlightActuatorsAreCraftableFromRegisteredRecipes`.
  FOR: maintainer recipe delegation, 2026-12-21: «Всё, что требует рецептов, заполни по своей
  интуиции - считай это рулингом. Пусть оно будет хотя бы достижимо в выживании, претензии к
  рецептам будут потом» (everything that needs recipes, fill by your own judgement — count that
  as a ruling; let it at least be obtainable in survival; recipe complaints come later).

## Failure modes & edge cases

A non-converging or residual-breaking solve gives that direction ZERO authority and logs it
(announced, never silent). A massless or unsurveyable hull has no model: the controller applies no
force. The first few ticks after naming, before the first survey, the ship is un-driven. A stored
momentum restored from a wheel tile is seeded once per AFC instance.

## Integration seams

Events: `ShipLifecycleEvent.ShipNamed` (consumed), `ShipEvent.FlightModelChangedEvent` (posted).
Packet: `PacketShipReadout` (S→C, addressed to a tile). Vendored VS edits: `BlockPhysicsDetails`
(block mass), `PhysicsCalculations.applyGravity` (field), `ShipDataMethods`/`ShipData`
(construction count). Probe: `vs flight-model`.

## Config surface

None of its own. `rocketRequireFuel` meters consumption (MECH-SFM-11; off, nothing is drained and
every working drive is live). `contentMassScale` scales content mass and never the reaction term
(util-core; C10 STAT-41); `VSConfig.doGravity`
gates the field.

## Test coverage

INV-SFM-20 is pinned server-side by
`TierTwoCraftFlightModelGroupTest#aCrewMassReadLeavesASavedEntityChunkOnDisk`: a saved entity
chunk waits at the hull's border through the mass source's full read, with an already-loaded
control. It checks the world-dependent source law, not client presentation or the trigger's
physics write.

`ShipMassFrameTest`, `ShipInertiaWriterTest`, `ShipReadoutTest`; **`ShipMotionLawsTest`** (unit — the
owner's LAWS, one class: the capability solve's, each red-witnessed, and the scheme's over time on
production-built hulls — INV-SFM-12 and its liveness twin, burst endurance and buy-back, hulls without
the means); **`ShipMotionJointsTest`** (integration — the owner's JOINTS, each witnessed at the handoff:
readout ↔ delivery INV-SFM-13, mass frame ↔ readout MECH-SFM-01 / INV-SFM-07, a bill's step ↔ the
scheme's C10 STAT-47); `PropulsionLawsTest` carries the bill's laws (C10 STAT-45, STAT-46);
`ShipMotionLawsTest#aShipsRoundFiresOnItsOwnPhaseNotTheSharedClock` carries the round-phase law
(INV-SFM-21); `MachineDomainSmokeTest#tierOneFlightActuatorsAreCraftableFromRegisteredRecipes`
carries the Tier-1 actuator recipes (INV-SFM-22); shared instruments `test/ShipMotionCases`, `test/CleanCommandLaw`; e2e for the mass round and gravity. No in-world e2e pins
MECH-SFM-07..10 yet.

## Open questions

- There is no live `shipId → AFC` index of our own, because the physics engine already keeps it: the
  flight computer is an `IPhysicsBlockController`, and `PhysicsObject.getPhysicsControllersInShip()` is
  the live, replaced-on-reload set of a loaded ship's controllers. `VSBridge.flightComputerOfLoadedShip`
  reads it; `VSIntegration.flightComputerOf` and `FlightComputerMassSource` both go through
  it. An UNLOADED ship answers `null` rather than force-loading the yard. The positional
  `flightComputerAt` still scans.
- The magnetic-moment form of wheel desaturation near a magnetised planet is not built (no planet
  carries a field); the thruster form is INV-SFM-11.
- Budgeted POWER is a seam only; the propellant budget is MECH-SFM-11.
- What the ledger owes when the flight computer unloads (under one tick's ejection and a millibucket
  per fluid) is not saved; C10 STAT-40 states the bound.
