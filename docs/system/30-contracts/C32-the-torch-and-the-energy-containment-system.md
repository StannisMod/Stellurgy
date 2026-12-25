---
id: C32
covers: the plasma torch and the energy-containment system — what a plasma chamber is, how its wall's coverage and loading capacity are priced, the density cap that fixes the torch's flow, the draw the wall costs, the failure ladder from warning to collapse, the wall's heat accounting while held and after collapse, and the torch's construction as a drive
confidence: BUILT — the pure laws are pinned by fast tests; booted-tier observation and a flight e2e are owed (the tap's producer side does not exist yet, so the stand-ins below are named)
owner-subsystem: ship-flight-model — the estimate and draw live in `api/propulsion/` (pure), the world side in `block/PlasmaChamber`, `block/BlockPlasmaTorchMotor`, `tile/TilePlasmaTorchPart`, `affs/` (the unit), `tile/heat/TilePlasmaChamber`
see-also: [C10 (STAT-30..32: a power-limited family's parameter set, the tap, the structural dividend), C12 (heat as energy, the loop the wall's load lands in), C28 (the shield program — the wall-mode field this system's units run), C27 (where a shield field exists at all)]
---

# C32 — The torch and the energy-containment system, clauses C32-1..C32-7

C10 says a divertor is power-limited and names its structural dividend; C28 says how a shield program
answers a load. Neither says what fixes a plasma torch's MASS FLOW, what holding its chamber costs, or
what happens when the wall fails. This contract is that. **The code is a snapshot; this document is the
authority** (methodology §7b).

## Terms

- **Chamber** — the enclosed interior a torch motor's throat opens into; read by a bounded flood fill
  from the motor's chamber-facing side (`PlasmaChamber.scan`, `block/PlasmaChamber.java:78`).
- **Wall** — the three blocks that carry the plasma-facing identity: the chamber block, the containment
  unit, and the torch motor itself (`PlasmaChamber.isWallMember`, `block/PlasmaChamber.java:127`). Any
  enclosing GEOMETRY of them is legal; the estimate prices surface and volume, never a shape.
- **Field surface** `A_field` — interior-to-wall face contacts, m². **Volume** `V` — interior blocks,
  m³, cores standing inside included: a core piercing the wall breaks enclosure.
- **Unit** — a containment unit standing IN the wall (`affs/block/BlockContainmentUnit`): emitters,
  generator and accumulator of the shield line folded into one machine. A component, not a station: it
  never joins a shield network and reads no access code.
- **Loading** — the share of the plasma's radiation the wall takes, as a fraction of the wall's
  capacity; the ABSORBED share while the wall holds, the whole INCIDENT share once it does not.

## Clauses

- **C32-1 (a chamber is enclosed, and has exactly one throat)** The scan starts one block past the
  motor, on the side opposite its drawn nozzle, and walks non-wall blocks until the wall closes; it
  walks at most 4096 interior blocks and answers "not enclosed" past that
  (`PlasmaChamber.SCAN_INTERIOR_LIMIT`, `block/PlasmaChamber.java:38`) — the bound exists so an open
  build terminates, never to forbid a large one. A second torch motor in one wall makes the chamber
  invalid (`motorsInWall() != 1`, `block/PlasmaChamber.java:153`): two throats share one plasma volume,
  and the estimate cannot price that. `[V]`

- **C32-2 (coverage is a count a player can place, and the weakest unit prices the wall)** The wall
  covers the chamber when its units' reach sums to the field surface, `⌈A_field / C_cov⌉ ≤ units`
  (`ContainmentEstimate.coverageShortfallUnits` / `isCovered`,
  `api/propulsion/ContainmentEstimate.java:97,105`); a smaller chamber needs fewer units, and the
  shortfall is named in UNITS — an assembly is refused naming how many units short
  (`TileRocketAssemblingMachine.torchContainmentRefusal`, `tile/TileRocketAssemblingMachine.java:394`;
  the chain at `:737`). The wall's loading capacity is its WEAKEST unit's,
  `w_cap · min(tier factors)` (`ContainmentEstimate.wallCapacityWattsPerSquareMetre`,
  `api/propulsion/ContainmentEstimate.java:114`) — a wall is a chain, and one weak section is where it
  yields. The tier factor is the emitter tier law's own step, `1 + step·tier`
  (`PlasmaChamber.estimate`, `block/PlasmaChamber.java:162`), so the unit scales with every other
  emitter in the shield family. `[T]`

- **C32-3 (the density cap, not the structure, fixes the torch's flow)** The densest hydrogenic plasma
  the chamber holds at working point `T` is `n_max = √(w_cap·A_field / (a·c_b·√T·V))` — free-free loss
  `P_rad/V = c_b·Z²·n_e·n_i·√(T[eV])` at the density whose absorbed share exactly loads the wall to
  capacity (`ContainmentEstimate.maxDensityPerCubicMetre`,
  `api/propulsion/ContainmentEstimate.java:133`). The cap FALLS as the working point rises at fixed
  `w_cap`: no plasma gets cheaper to hold by being hotter. `[T]`

  The torch's mass flow is that density through its throat, `ṁ_max = n_max·m_p·A_t·v_e`
  (`ContainmentEstimate.throatMassFlowCap`, `api/propulsion/ContainmentEstimate.java:151`), stated per
  regime through `EngineDesign.containmentCappedDivertor` (`api/propulsion/EngineDesign.java:107`) and
  read by `builtRegimes()` (`api/propulsion/EngineDesign.java:157`). The structural identity
  `ṁ_max = F_max / v_e` (C10 STAT-30) does NOT hold for this family: `F_max` is a ceiling the flow leg
  may never reach — the containment's structural dividend, inert while the power leg binds. `[T]`

- **C32-4 (the draw: two legs, both sustained, priced in the machine's own knobs)** Wall maintenance is
  a flat SE/tick per m² of field surface, split between the units
  (`ContainmentDraw.maintenancePerTickPerUnit`, `api/propulsion/ContainmentDraw.java:36`) — the sphere
  law's own per-surface cost at the same coefficient, and tier-BLIND, because the emitter family's
  maintenance coefficient never is. Absorption recovery is linear in the loading fraction of `w_cap`,
  tier-scaled (`recoveryPerTickPerUnit`, `:50`). The unit's own conversion yields
  `conversion·tier` SE/tick (`:59`), its store holds `store·tier` (`:67`), and the wall raises at
  `activation` of the store (`:75`). Loading whose draw the conversion covers is indefinitely
  sustainable (`sustainableLoadingFraction`, `:84`); loading past it is a burst the store buys
  `headroom` ticks of (`ticksOfHeadroom`, `:113`). `[T]`

- **C32-5 (the ladder reads the store and the loading, and argues — never refuses)** The WARNING rung
  is loading past `warningLoadingFraction` of `w_cap`, or the store below `warningStoreFraction` and
  falling (`ContainmentDraw.isWarning`, `api/propulsion/ContainmentDraw.java:138`); it reports at the
  crew on a sustained interval (`TileEntityContainmentUnit.warnIfNeeded`,
  `affs/te/TileEntityContainmentUnit.java:147`) and on the GUI's one answer, `isOnWarningRung()`
  (`:270`). The pilot can keep pushing; the wall answers. The wall itself runs the corpus's field
  hysteresis: raised, it holds until the store is EMPTY; fallen, it re-raises only at the activation
  energy (`ContainmentDraw.shouldHoldWall`, `api/propulsion/ContainmentDraw.java:128`) — so the wall
  never flickers at a threshold, and re-raising is a real refill the plasma must be re-lit after, at
  the survey's cadence and not the unit's to hurry. One failed unit breaches the chamber's wall: the
  throat aggregates every unit's up-state (`TilePlasmaTorchPart.isChamberWallUp`,
  `tile/TilePlasmaTorchPart.java:147`; `BlockPlasmaTorchMotor.containmentHolds`,
  `block/BlockPlasmaTorchMotor.java:155`). `[V]`

- **C32-6 (the wall's heat accounting: absorbed while held, incident once collapsed)** The torch's tile
  is the chamber's heat source. With the wall up the driven resonator intercepts the ABSORBED share
  `a·(1−η)·P`; with it down the whole INCIDENT share `(1−η)·P` loads the solid wall — the collapse's
  own cost, and the reason the earlier rungs exist (`TilePlasmaTorchPart.accrueRadiationLoad`,
  `tile/TilePlasmaTorchPart.java:127`). The load accrues as pending heat a coolant loop picks up from
  beside the wall through the heat-emitter capability — C12's own collection path, no new
  heat-connection kind. The wall block itself is a coolant-loop member like a pipe: titanium aluminide
  (`ThermalMaterials`, `subsystem/heat/ThermalMaterials.java:481`), thermal mass
  `shipHeatPlasmaChamberCapacity` heat/K (`api/StellurgyConfiguration.java:1060`), so a loop that reaches
  the wall anywhere holds the whole wall's temperature and the melting rung reaches the wall through
  the loop it is already a member of. `[V]`

- **C32-7 (the torch as a drive: two regimes, one tap, one gate)** The build fixes two exhaust
  velocities — cruise at the working point, boost at a quarter of it (15 parts cold hydrogen to one
  part plasma by mass throws the same plasma slower with tank hydrogen riding it:
  `BOOST_DILUTION_PARTS`, `block/BlockPlasmaTorchMotor.java:60`) — and each regime's flow is the
  chamber's cap through that regime's velocity (`chamberDesign`,
  `block/BlockPlasmaTorchMotor.java:137`). The actuator pair is the cruise column and its boost twin
  (`ChemicalMotorActuators.addPlasmaTorch`, `block/ChemicalMotorActuators.java:115`) — the STAT-42
  shape, `u_cruise + u_boost ≤ 1`.

  Power is the tap stand-in: the contiguous core column behind the throat, the same walk a nuclear
  nozzle makes (`tapColumnPower`, `block/BlockPlasmaTorchMotor.java:174`), read per tick by the motor's
  tile (`TilePlasmaTorchPart.update`, `tile/TilePlasmaTorchPart.java:75`). `[A]` — the true tap (fed
  plasma drawn from the column's output) does not exist yet; the stand-in is named here and in the
  code, not hidden.

  The gate is the wall: `addActuators` emits nothing while the chamber's containment does not hold
  (`block/BlockPlasmaTorchMotor.java:113`) — no wall, no plasma, and the burn never continues on
  material tolerance. A collapsed wall cuts the torch's actuator at the next survey, the same latency
  class every worn-out device aboard dies in. The "burning" read is a named approximation: the
  radiation load runs whenever the throat has a chamber and a hot column behind it, because no
  world-side signal expresses "the torch is firing" today. `[A]`

  A torch on a build with no flight computer is refused assembly — the classic rocket model cannot
  price a power-limited two-regime drive, and flying it on numbers nobody derived is a wrong answer
  wearing a thrust readout (`tile/TileRocketAssemblingMachine.java:731`, the unmanned assembler
  likewise); a torch whose chamber's containment does not hold as a BUILD is refused with the shortfall
  named (`tile/TileRocketAssemblingMachine.java:737`). `[V]`

## Configuration

The system's knobs live in the affs config's `containment` category
(`affs/config/ModConfig.java:14,402-…`): coverage per unit, wall capacity per m², maintenance per m²,
recovery, conversion, store, FE buffer, activation fraction, warning thresholds and interval — each
with its calibration reason in the comment beside it. The wall block's thermal mass lives with the
other HEAT knobs (`api/StellurgyConfiguration.java:1060`).
