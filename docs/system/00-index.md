# System Documentation — Index & Boundary Map

**THIS FILE IS THE ROUTER, and it is the only copy.** Every doc under `system/` is reachable from
here — directly, or through the `00-overview.md` of a two-level subsystem, which is how a subsystem is
entered. `tools/check-index.py` checks that and fails on an unreachable doc or a dead link; run it
in the commit that adds, renames, splits or retires a doc.

**Coverage** is computed from the live source tree by `tools/check-coverage.py`, not stored: every
`.java` file under the source roots has exactly one owning subsystem (the `owns:` globs in each
subsystem doc's front matter), and every registry id, packet and config flag is referenced from a
contract. The "owns" column below is a human summary; the checker does not read it, and the file and
line counts it could carry are the checker's output, not this table's. Source roots outside
`src/main/java`: the boot-independent root `src/pure/java` (same packages as main; Minecraft types are legal there, registration and bootstrap are not), the vendored physics tree (`valkyrienskies/`) and the test harness
(`testframework/`).

See [`00-methodology.md`](./00-methodology.md) for how these docs are written.

The unit is the **subsystem** (a responsibility boundary), not the java package. Oversized subsystems
become **two-level docs**: a short overview (boundary + mechanic index) plus mechanic sub-docs, each
sub-doc held at ≤ ~10:1 compression. The `shields` subsystem maps the AFFS code, the package
`src/main/java/dev/stannismod/stellurgy/affs/`.

Legend — **split**: `1` single doc · `2L` two-level (overview + subs) ·
`cat` catalogue-shaped (repetitive defs, higher compression is intentional).

## Tier A — core subsystems

| subsystem | split | owns |
|-----------|:-----:|------|
| [client-render](./20-subsystems/client-render/00-overview.md) | 2L | `client/` — proxy, keybinds, tooltip, all `render/` (planet-sky, machines, entity) |
| [rocket-entity](./20-subsystems/rocket-entity/00-overview.md) | 2L | `entity/`, `api/FreeFlight*`, `api/RocketFlightMode`, `TileGuidanceComputer` |
| [multiblock-machines](./20-subsystems/multiblock-machines/00-overview.md) | 2L | `tile/multiblock/` — drills, terraformer, railgun, observatory, machine bench, energy, differential comparator |
| [world-gen](./20-subsystems/world-gen/00-overview.md) | 2L | `world/` — terrain, decoration, providers, weather, biome |
| [space-stations](./20-subsystems/space-stations/00-overview.md) | 2L | `stations/`, `tile/station/`, `TileOrbitalRegistry`, `TileStationAssembler` |
| [util-core](./20-subsystems/util-core/00-overview.md) | 2L | `util/` — XML loaders, weight engine, world helpers (`StorageChunk` → rocket-assembly) |
| [infrastructure-tiles](./20-subsystems/infrastructure-tiles/00-overview.md) | 2L | `tile/infrastructure/`, `tile/hatch/`, `TilePump`, `TileFluidTank`, `TileSolarPanel`, `TileBrokenPart`, forcefield roots |
| [api-public](./20-subsystems/api-public/00-overview.md) | 2L | `api/` minus free-flight — config, registries, interfaces, capability decls |
| [space](./20-subsystems/space/00-overview.md) | 2L | `space/` — cell addresses and poses, the slot pool and its GC, the ship ledger and space clock, crossings (entry, descent, seam, hyperspace transit), crew carry and login restore, the sky feed. The model it implements is `space-model.md` |
| [dimension-planets](./20-subsystems/dimension-planets.md) | 1 | `dimension/` — `DimensionProperties` |
| [universe](./20-subsystems/universe.md) | 1 | `universe/` — the procedural galaxy as a pure function of (seed, config, schema): lattices, galaxies, territories, systems and retinues, the registry that resolves a cell, body physics and realization, the telescope. The model is `universe-model.md` |
| [navigation](./20-subsystems/navigation.md) | 1 | `navigation/` (but `JumpGate` → hyperdrive) — navigation-crystal entries and their freshness merge, starter seeding, target prediction, nav-info redaction, a ship's navigation answers |
| [held-measurements](./20-subsystems/held-measurements.md) | 1 | `measurement/` (pure root) + `item/IMeasurementCarrier.java`/`MeasurementTooltips.java` — the measurement record and its merge laws (precision contest for constants, per-moment retention for states, never consumed), the crystal/data-stick compartments, the tooltip readout |
| [shields](./20-subsystems/shields.md) | 1 | **AFFS** (`dev.stannismod.stellurgy.affs`) — shield network solve, SDF field, impact absorption, world/ship frame seam, priority-group control |
| [hyperdrive](./20-subsystems/hyperdrive.md) | 1 | `hyperdrive/`, `tile/hyperdrive/`, `JumpGate`, `TileShipComponent` — the machines a jump needs, the window, the capacitor's lazy charge, and the arm→press→spool→commit act |
| [structural-damage](./20-subsystems/structural-damage.md) | 1 | `api/damage/`, `damage/` — the budget-and-spend engine, damage stages and where they live, destruction with provenance, target resolution and the world↔subspace conversion for an impact |
| [projectile-substrate](./20-subsystems/projectile-substrate.md) | 1 | `api/projectile/`, `projectile/` — what a shot IS between muzzle and impact: the record, its per-world registry, swept-segment integration, earliest-crossing resolution across the field and structure layers |
| [weapons](./20-subsystems/weapons.md) | 1 | `api/weapon/`, `weapon/`, `tile/weapon/`, `block/weapon/` — a gun: the spec derived from what was built, the assembly walk, the traverse mechanism and its failure vocabulary, the world/ship frame seam at the muzzle. Works with no network |
| [fire-control-sensor](./20-subsystems/fire-control-sensor.md) | 1 | `api/sensor/`, `sensor/`, `tile/sensor/` — installation-owned measured picture, classification, remembered acts and knowledge, own condition and observation events; passive/active sweeps and source leases |
| [subsystem-network](./20-subsystems/subsystem-network.md) | 1 | `subsystem/network/` — one max-flow solver for every subsystem that distributes something over built blocks; domains, sources, sinks, capacity-limited lines |
| [atmosphere-oxygen](./20-subsystems/atmosphere-oxygen.md) | 1 | `atmosphere/`, `tile/atmosphere/`, `armor/`, suit workstation/wearable |
| [ship-heat](./20-subsystems/ship-heat.md) | 1 | `subsystem/heat/`, `tile/heat/` — the coolant loop: heat as energy, one temperature per loop, the blocks that are its thermal mass |
| [gravity-field](./20-subsystems/gravity-field.md) | 1 | `gravity/` — every artificial gravity source as a field: shapes, coverage and the smooth resultant; which sources stand in a world and in which frame each is read; the field sum at a body on the axes its update runs in |
| [rocket-assembly](./20-subsystems/rocket-assembly.md) | 1 | `TileRocketAssemblingMachine`, `TileUnmannedVehicleAssembler`, `StorageChunk` |
| [ship-flight-model](./20-subsystems/ship-flight-model.md) | 1 | `ship/mass/`, `ship/control/`, the mass/gravity/survey half of `integration/vs/`, `IShipActuatorBlock`, the reaction wheel, the flight computer's flight-model and controller sections — what a tier-2 hull can do, and flying by it |
| [integration-vs](./20-subsystems/integration-vs.md) | 1 | `integration/vs/` minus the mass/gravity/survey half (ship-flight-model) — Stellurgy's port onto the physics substrate: ship identity, frame and velocity reads, writes and the crossing recipe, the registry watch, the deck frame that holds a body aboard and runs its update in the ship's frame, the deck bound. Implements C11 |
| [ship-guidance](./20-subsystems/ship-guidance.md) | 1 | `ship/guidance/`, the flight computer's motion slot — one motion intent (`GO_TO`, `HOLD`) of a ship, a surface point or an orbit, flown to a `FlightCommand` on the hull's strong axis with turnover, arrival, landing, refusal and the refused hover — and, for a target in another world of the system, the legs between (the climb to the entry, the way into a body's descent shell) |
| [ship-drivers](./20-subsystems/ship-drivers.md) | 1 | Shared command words, physical crew and powered AI hosts, restricted intent admission, control-station replacement and capture |
| [ship-decisions](./20-subsystems/ship-decisions.md) | 1 | Ordered predicate ladders over held measurements, derived event waking, bounded decisions and immutable audit |
| [ship-archetypes](./20-subsystems/ship-archetypes.md) | 1 | External generated-craft descriptions, counted roles/mounts and ordinary decision doctrine |
| [valkyrienskies](./20-subsystems/valkyrienskies.md) | 1 | `valkyrienskies/src/main/java/` — the vendored physics substrate as Stellurgy depends on it: ship records and shipyard claims, assembly, the manager tick and physics thread, frames, relocation, collision, persistence, and our edits to it |
| [libvulpes](./20-subsystems/libvulpes.md) | 1 | `libvulpes/` — the vendored machine library: multiblock formation and teardown, machine tick and recipes, energy, hatches, the packet channel, the modular GUI, materials, linker and projector |

## Tier B — periphery

| subsystem | split | owns |
|-----------|:-----:|------|
| [blocks](./20-subsystems/blocks.md) | cat | `block/` |
| [integration-jei](./20-subsystems/integration-jei.md) | cat | `integration/jei/` |
| [items](./20-subsystems/items.md) | cat | `item/` |
| [inventory-containers](./20-subsystems/inventory-containers.md) | cat | `inventory/`, `AffsGuiRouter` (one GUI handler for the mod and its AFFS screens) |
| [satellite](./20-subsystems/satellite.md) | 1 | `satellite/`, `tile/satellite/` |
| [misc-oddities](./20-subsystems/misc-oddities.md) | 1 | `common/`, `unit/`, `enchant/`, ISC-var-sharing-fix, `Stellurgy.java`, root |
| [commands-gameplay](./20-subsystems/commands-gameplay.md) | 1 | `command/sub/`, `command/` root (minus `test/`) |
| [network-wire](./20-subsystems/network-wire.md) | 1 | `network/` |
| [wirelessdata](./20-subsystems/wirelessdata.md) | 1 | `wirelessdata/`, `TileWirelessTransceiver` |
| [event-handlers](./20-subsystems/event-handlers.md) | 1 | `event/` |
| [backward-compat](./20-subsystems/backward-compat.md) | 1 | `backwardCompat/` |
| [mission](./20-subsystems/mission.md) | 1 | `mission/` |
| [environment](./20-subsystems/environment.md) | 1 | `environment/` — what is physically present at a point near a body, as a query: a planet's tilted, offset dipole, its trapped-radiation belts (Earth-calibrated), the dose accrued along a path, the gravity family (body + named companions) and the magnetotail the dipole drags out |
| [first-probe](./20-subsystems/first-probe.md) | 1 | `probe/` — the one scripted find: the probe's orbit and the record the dose law wrote on it, its entry through the air, and (as built) its fall, wreck, radio and record reading |
| [integration-dataloaders](./20-subsystems/integration-dataloaders.md) | 1 | `integration/dataloaders/` |
| [integration-probe-waila](./20-subsystems/integration-probe-waila.md) | 1 | `integration/theoneprobe/`, `integration/waila/` |
| [dh-integration](./20-subsystems/dh-integration.md) | 1 | `integration/dh/` — the Distant Horizons seam: what a Stellurgy world is called in DH's level wrappers (save/incarnation identity, world-owned capture, client cache key) and how DH's own data migration retires with a level |
| [mixins-asm-coremod](./20-subsystems/mixins-asm-coremod.md) | 1 | `mixin/`, `asm/` |
| [advancements](./20-subsystems/advancements.md) | 1 | `advancements/` |
| [recipe](./20-subsystems/recipe.md) | 1 | `recipe/` |
| [capability](./20-subsystems/capability.md) | 1 | `capability/` |
| [integration-modcompat](./20-subsystems/integration-modcompat.md) | 1 | `integration/` root — `CompatibilityMgr`, GalactiCraft, MatterOverdrive |

## Harness

| bucket | split | owns |
|--------|:-----:|------|
| [stellurgytest-probe-catalog](./20-subsystems/stellurgytest-probe-catalog.md) | cat | `command/test/` — `/stellurgytest` verb catalogue (contract, not gameplay) |
| [test-suite-map](./20-subsystems/test-suite-map.md) | 1 | `src/test/` — read as a second contract oracle, documented as one overview |

## Cross-cutting contracts (`30-contracts/`)

C1–C7 consolidate the mod's data surfaces (NBT, wire, registry, config, capabilities/events, mixins,
lang); C8 onward are behavioural or architectural contracts. All of them are cited **by clause
anchor** — `HEAT-7`, `BODY-4`, `CON-C21-11` — from source code, tests and other docs, so the anchor
namespace in the last column is the part you need before citing one. The exhaustive key / id / flag
lists behind C1–C7 are computed from the live tree by `tools/check-coverage.py`, not stored.

**The clause ranges below are each doc's OWN front matter.** This table does not carry counts of
keys, packets or flags: they would be a snapshot that goes stale without any gate noticing.

| id | covers | anchors |
|----|--------|---------|
| [C1](./30-contracts/C1-nbt-persistence.md) | NBT persistence keys | key tables |
| [C2](./30-contracts/C2-network-wire.md) | network packets / wire format | `CON-C2-*`, `INV-NW-*` |
| [C3](./30-contracts/C3-registry-ids.md) | registry names | `R1..R9` |
| [C4](./30-contracts/C4-config-surface.md) | config surface (`StellurgyConfiguration`) | flag tables |
| [C5](./30-contracts/C5-capabilities-events.md) | capabilities & Forge event subscriptions | capability + event tables |
| [C6](./30-contracts/C6-mixin-asm-at.md) | mixin targets / AT | seam table |
| [C7](./30-contracts/C7-lang-assets.md) | lang / asset keys | namespace table |
| [C8](./30-contracts/C8-crew-any-attitude.md) | any-attitude crew behaviour aboard a tier-2 (VS) ship — capture, frames, camera, interaction | `CREW-C1..C17` |
| [C9](./30-contracts/C9-ship-control.md) | tier-2 pilot control - input delivery to the linked computer, seat binding and link lifecycle, FA autopilot, the pilot taking the craft back from its motion slot | `SHIPCTL-1..29` |
| [C10](./30-contracts/C10-ship-stats.md) | the tier-2 stat surface derived from construction — mass, authority, readouts, live recompute; and the tier-1 rocket launch gate (local gravity, inclusive, off with the weight system, one decision for launch and assemblers); the Δv bill (Δv aboard, ascent, landing, climb back, run on the flight's own law) | `STAT-1..25`, `STAT-26..29`, `STAT-30..44`, `STAT-45..49`, `STAT-50` |
| [C11](./30-contracts/C11-physics-substrate-port.md) | the Stellurgy↔physics-substrate boundary — who may name engine types, the port's operation inventory, ONE SHIP ONE IDENTITY, a ship is the blocks that were pasted, and a loaded ship holds its chunks | `PORT-1..15` |
| [C12](./30-contracts/C12-ship-heat.md) | the ship thermal contract — heat as energy, rejection, the environment, the failure ladder, the signature | `HEAT-1..18` |
| [C13](./30-contracts/C13-space-presence.md) | what survives a logout in a space cell — presence vs aboard-ness, which record wins, what a RELEASE lets go, and what survives a DEATH | `PRES-1..11` |
| [C14](./30-contracts/C14-cell-sky-and-bodies.md) | which sky a world draws, and when a cell's bodies feed it | `CON-C14-01..20` |
| [C15](./30-contracts/C15-cell-address-and-frame.md) | what a cell's address MEANS — a durable name vs a position that moves with its body, and what an authored neighbourhood holds | `ADDR-1..25` (ADDR-5 retired) |
| [C16](./30-contracts/C16-space-clock.md) | which clock the space subsystem reads, on either side; a world's time of day and the time skip | `CLOCK-1..9` |
| [C18](./30-contracts/C18-living-through-a-jump.md) | what a jump promises the people ABOARD — where they are, what they may do, what each crossing carries, and that an arrival has no failure path | `JUMP-1..16` (JUMP-7 retired) |
| [C19](./30-contracts/C19-reference-frames.md) | which body a craft's velocity is measured AGAINST, and what a change of frame may not alter | `FRAME-1..11` |
| [C20](./30-contracts/C20-repair.md) | what repairing a structure means — the two outcomes, who pays, how bays share a hull | `REPAIR-1..15` |
| [C21](./30-contracts/C21-atmosphere-model.md) | what an atmosphere IS and what may be derived from it — one model for a compartment and a planet; zones (19-22) and rooms, the air's own thread (23-34, design stage) | `CON-C21-01..34` |
| [C22](./30-contracts/C22-craft-motion.md) | what a craft does with momentum it did not command, manned and not | `MOTION-1..8` (MOTION-3 retired) |
| [C23](./30-contracts/C23-deck-motion-across-the-wire.md) | what a client must be TOLD about a craft's motion, and what the server may accept back | `DECKSYNC-1..7` |
| [C24](./30-contracts/C24-celestial-body-and-its-environment.md) | what a celestial object IS, and what the place around it offers | `BODY-1..22` |
| [C25](./30-contracts/C25-hyperphysics-law-and-axes.md) | the one law under shields and hyperdrive, and the axes a craft is built along | `HYPER-1..33` |
| [C26](./30-contracts/C26-field-energy-and-orbital-actuation.md) | where a harvested joule comes from, and what taking it does | `ENERGY-1..13` |
| [C27](./30-contracts/C27-the-shield-field-where-a-wall-exists.md) | what a shield IS before anything hits it — WHERE the wall exists, who sustains it, what shapes it may take | `FIELD-1..19` |
| [C28](./30-contracts/C28-the-shield-program-how-a-wall-responds.md) | HOW the wall responds to what arrives, and the rule that it may never read intent | `WALL-1..18` |
| [C29](./30-contracts/C29-dimension-ids.md) | what a dimension id MEANS — one body per id in every holder, a stated id honoured, an allocated id never a stated one, a refusal loud, an id outliving the server | `DIMID-1..5` |
| [C30](./30-contracts/C30-an-entity-on-a-deck.md) | what holding ANY entity on a deck means — who is held (by state), one collision per mode, deck-axis kinematics, adopted writes and impulses, foreign pushes in the pusher's frame, one mechanism and one gravity resolution per body, the seat current, environment in both frames, no relative motion into a world block; design-stage, known violated listed | `ENT-1..10` |
| [C31](./30-contracts/C31-the-hold-lifecycle.md) | who owns a body's position each tick (world, deck, mount) and what ends the INTENTS to hold one (dismount window, pending seed, declared hold) — one owner, a foreign teleport voids an intent, no teleport war, one recorded end, the sides converge, holding never disarms the player, a mount ends the rest; design-stage | `HOLD-1..7` |
| [C32](./30-contracts/C32-the-torch-and-the-energy-containment-system.md) | the plasma torch and the energy-containment system — a chamber is enclosed with one throat, coverage is a count a player can place and the weakest unit prices the wall, the density cap (not the structure) fixes the torch's flow, the draw's two sustained legs, the failure ladder argues and never refuses, the wall's heat accounting absorbed-then-incident, the torch as a two-regime drive with one tap and one gate | `C32-1..7` |
| [C33](./30-contracts/C33-the-differential-response.md) | the differential response — ONE law for what a gradiometer reads at any site (algebraic and retarded regimes), the site predicates that name where its arms go, the explicit world-constant calibration, the controls that isolate terms exactly, the engineered coil's reciprocal obligations, and the identifiability verdicts a record series earns with the null direction a degenerate one owes | `DIFF-1..10` |
| [C34](./30-contracts/C34-the-ship-side-satellite-release.md) | the ship-side satellite release — the sixth orbit element (the argument of latitude at the epoch), the orbit computed through where the acting craft stands, the inclinations a latitude admits, the per-type want declaration, and the two acting surfaces (the flight computer's release tab and the bay's own button) | `C34-1..C34-10` |
| [C35](./30-contracts/C35-the-segmented-readout.md) | the segmented readout - each reading held two ways (never-sliding per-region aggregates, config-bounded raw tail), the mode split that keeps calibration and transfer readings out of expectations, the save that carries both halves and the series window that carries one, the knob stated live per contact, and the full-screen page where the picture is the scene and the log, toggle, focus and tooltip are additions to it, plus the differential rows and overload channel with its unit | `SEG-1..6` |
| [C36](./30-contracts/C36-the-evidence-gate.md) | the evidence gate — what admits the making of the first hyperdrive construction: the seven family blocks, the union of evidence an operator and a site can reach, the precision derived from the device's own ratings, the refusal that names the measurement and leaves everything unconsumed, and the boundary that leaves every other recipe alone | `EVID-1..7` |
| [C37](./30-contracts/C37-the-comparator-instrument.md) | the built differential comparator instrument — parametric formation and measured geometry, carrier docking and hatch ports, one integration window for manual, plan and triggered control, dwell and target-uncertainty windows, floors and dynamic range, refusal without writing while keeping measured regressors on the overloaded outcome, reload and clock continuity, carrier series and readout signal states, the trigger law, radio copy over the transceiver record slot, the survival holds of a deployed controller, the reduction of recorded rows into the two response couplings, and the read-only console screen the controller's pure-read clicks open | `CMP-1..33` |

**Taking a contract id.** C17 is unassigned. Scan every reference to a contract id across the whole
repository before taking one; a directory listing of the checked-out tree does not show an id in use
elsewhere.

## End-to-end flows (`40-flows/`)

One player-visible path each, followed end to end across whatever subsystems it crosses.

[F1](./40-flows/F1-build-launch-travel-land.md) build→launch→travel→land ·
[F2](./40-flows/F2-free-flight-loop.md) free-flight control loop ·
[F3](./40-flows/F3-dimension-planet-lifecycle.md) dimension/planet lifecycle ·
[F4](./40-flows/F4-oxygen-sealing-tick.md) oxygen/sealing tick ·
[F5](./40-flows/F5-satellite-deploy-data-terminal.md) satellite deploy→data→terminal ·
[F6](./40-flows/F6-station-assembly-warp.md) station assembly→warp ·
[F7](./40-flows/F7-machine-power-recipe-cycle.md) machine power/recipe cycle ·
[F8](./40-flows/F8-save-load-compat-migration.md) save/load & compat migration.

## Design roots — the model, not the boundary

These describe a MODEL rather than a source root, which is why no subsystem row owns them.

- [space-model](./space-model.md) — the tier-2 space layer: cells, hyperspace, transit, presence. Describes `space/`.
- [universe-model](./universe-model.md) — galaxy generation, systems, bodies, addresses, discovery. Describes `universe/`.
- [metric-boundary](./metric-boundary.md) — CHART vs WORLD: which metric a length is in. Read before any distance, radius or scale constant.
- [00-methodology](./00-methodology.md) — how every doc under `system/` is written: template, anchors, confidence tags, line budgets, coverage.
