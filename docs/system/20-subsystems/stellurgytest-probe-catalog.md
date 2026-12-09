---
id: stellurgytest-probe-catalog
owns: [command/test/]
entrypoints: [TestProbeCommand#execute, TestProbeCommandRegistration#registerIfTestMode]
depends-on: [rocket-entity, rocket-assembly, dimension-planets, space-stations, satellite, atmosphere-oxygen, multiblock-machines, infrastructure-tiles, world-gen, wirelessdata, mission, event-handlers, api-public, util-core, network-wire]
depended-by: [test-suite-map]
contracts: [C1, C2, C3, C4]
confidence: high
---

## Purpose
`/stellurgytest` is a **test-only** server command tree: a flat verb dispatcher that gives scenario tests in
`src/test/` deterministic, side-effect-controlled observability into (and manipulation of) server-side Stellurgy
state. It is not gameplay — it is a **contract surface**. Each verb reads or drives one subsystem and prints
a single-line JSON blob that `TestClient.read/arrange/act(...)` captures via the reusable framework's "say marker"
protocol. Registered only when the JVM carries `-Dstellurgy.tests=true`, `-Dforge.test.server=true` or
`-Dforge.test.client=true`; in normal play the command is never installed — its classes ship in the jar,
its registration is what is gated (`TestProbeCommandRegistration#isTestMode`).

## Responsibility boundary
Owns: the `stellurgytest` verb dispatch (`getName`→`"stellurgytest"`, permission level 4), the JSON envelope helpers, the
per-command (so per-server) `RocketEventRecorder`/`FakePlayerTicker`/chunk-ticket test fixtures, and the in-world structure
builders (`fixture …`). Does NOT own: any gameplay NBT key, packet, registry name, or config flag — every verb
**reads or drives state owned by another subsystem** (rocket-entity, satellite, atmosphere, …). It writes no
persistent state of its own; the NBT keys it touches (§State) are asserted through the owning class, not owned.

## Environment arrangement and reads

`block set-spawner-at-point <dim> <blockX> <blockY> <blockZ> <mob-id> <spawnX> <spawnY> <spawnZ>`
arranges a vanilla spawner with an explicit candidate point; normal spawner ticks perform spawning.
`entity remove <dim> <id>` removes only the named entity and reports whether it was found.
`vs drop-living` accepts explicit `ai` / `no-ai`; omission preserves its no-AI arrangement.
Its reply reports `ok`, `found`, `dead`, `entityId`, not a separate spawn verdict.
`block biome-at` includes positional `biomeTemperature` in Minecraft biome units; `block light-at`
includes `brightness`. `block set-biome-and-sync` is the explicit client-delivery form of `set-biome`:
it sends each changed chunk once to its watchers and reports `chunksSent`. `weather set … now`
sets both server interpolation strengths and sends the ordinary weather states to that dimension's
players, so subsequent weather delivery is observable. These are arrangements, not environment verdicts.

## Named body frames

`vs to-ship <dim> id <shipId> <worldX> <worldY> <worldZ>` is a READ that converts one world point
through one transform of the named craft, returning `subX/subY/subZ` in blocks. It does not find a
craft by proximity. Missing world/craft and malformed or nonfinite coordinates return an explicit
failure, never a stand-in point. Use this when a saved body sample must be compared to a deck;
several `to-world` calls for an origin and three axes would mix independent pose reads.

For a server player, `vs deck-capture` also reports `clientOwnerKnown` and
`clientDeckOwnerShipId`: whether movement has published a declaration and which deck it named.
Known with a null deck means accepted WORLD; unknown is not that declaration. These are read with
the current episode and eligibility gates, so a missing report can be distinguished from refused
admission. A positive first-contact candidate alone does not say a deck actually holds the body.

`vs player-ship-data <dim> <entityId> <shipId> [otherShipId ...]` reads one body's state and its
coordinates in the explicitly named frames in one server-thread snapshot. With several ids, the
additional fields are `shipResolved:<id>` and `bodyShipFrameX/Y/Z:<id>`. An unresolved frame reports
false and omits coordinates. The original first-frame fields remain available. This reader does
not discover crafts or choose an owner.

## Declared holds

`player send-restore-seed <shipId> <subX> <subY> <subZ> [intentSequence]` is a TRIGGER: it sends the ordinary
server-to-client `PacketDeckCapture` through the real packet handler, with restore explicitly true.
It neither installs a server declared hold nor decides the client's pending-seed outcome. Client
lifecycle scenarios use it to deliver a request for an actual assembled craft before the client has
loaded that craft, then observe the client's own wait and terminal decisions.
Without the optional sequence it allocates a new request on the current server body and reports
`intent`; passing that value explicitly delivers another copy of the same request.

`player pin-in-place` arranges the unresolved declared hold used at a crossing departure; it reports
`ok` and `held` without resolving a craft. `player deck-hold` is a read of the server player's live
declared intent (`held`, nullable `heldFor`), teleport count, live/dead state (`alive`), dimension
(`dim`), mount (`ridingEntityId`, -1 when absent) and position in one snapshot. These
complement the arrival's resolved `player hold-on-deck` arrangement.

`player resolved-hold-then-teleport <shipId> <subX> <subY> <subZ> <worldX> <worldY> <worldZ>` is an
ARRANGE for the interval before the first pin. It requires the named ship to resolve, installs the
ordinary arrival hold, then performs a real server connection teleport before returning control to
the next player tick. It reports the live map slot and teleport counts before/after that write;
it does not run the hold's tick, choose its outcome or send its capture seed. Two separate bridge
requests cannot guarantee that no player tick occurred between these two independent operations.

## Shared pattern (read once, applies to every row)

1. **Flat two-level dispatch.** `execute` lower-cases `args[0]` and `switch`es to a `handle*` method
   (`TestProbeCommand.java:81`); each handler dispatches its own **sub-verb** off the *next* token via
   `"x".equalsIgnoreCase(args[0])` / `.equals(sub)` / `case "x":`. `tail(args)` drops the consumed token
   between levels. Unknown verb → `{"error":"unknown subcommand","sub":"…"}`; unknown sub-verb → a
   per-handler `{"error":"unknown … subcommand — try …"}` usage blob.
2. **JSON envelope (contract).** Output is one line via `send`→`sender.sendMessage(TextComponentString)`
   (`:9631`). Success is `{"ok":true, …}` **or** a bespoke field map built by `jsonMap` (`:9644`); failure is
   `{"error":"<msg>"[, context…]}`. Strings pass `escapeJson` (`\`,`"`,`\n`,`\r` only — not a full JSON escaper)
   (`:9683`). `jsonMap` serialises Number/Boolean raw, int[]/List as arrays, **a nested `Map` as a nested
   JSON object**, everything else as a quoted string (a nested map rendered as a quoted `HashMap` string
   would claim to be JSON while being readable only by regex). `[V]`
3. **Uncaught-exception envelope.** `execute` wraps the whole switch in `catch(RuntimeException)` →
   `{"error":"<SimpleName>: <message>"}` (`:226`) so a probe never crashes the server thread.
4. **Arg parsing.** `parseIntOr(s, default)` — dim ids default to `Integer.MIN_VALUE` (the "invalid/absent"
   sentinel, rejected downstream), coordinates default to `0`. Positional, space-separated; no flags.
5. **World / dimension resolution.** Handlers fetch `server.getWorld(dim)` and emit
   `{"error":"world not loaded","dim":n}` on null. Several verbs (`tp`, `event dim-side-effects`,
   `chunk forceload`) actively `keepDimensionLoaded`+`initDimension` to bring a dim up — a deliberate
   chunk/dim load inside a command, acceptable only because this is a test harness.
6. **Reflection for private state.** `reflectInt(obj,field)` (`:9621`) and ad-hoc `getDeclaredField` reach
   `EntityRocket.destinationDimId`, `TileDockingPort.myIdStr`, etc. (The planet handler's tick count and delayed-transition count are read through the public accessors of `ServerState.planetEvents`, not by reflection, since the former statics were removed.) These
   probes are **coupled to private field names** and silently degrade (`Integer.MIN_VALUE` / error blob) if a
   field is renamed — a refactor hazard, not a runtime bug.
7. **Round-trip probes.** The `*-roundtrip` verbs write a real object to a fresh `NBTTagCompound` / `ByteBuf`
   via the production `writeToNBT`/`writeDataToNetwork`, decode into a **peer** instance, and report the
   observed fields + which keys were written — a live oracle for the C1/C2 save-and-wire contracts.

## Key types
| type | role |
|------|------|
| `TestProbeCommand` (`CommandBase`) | the `/stellurgytest` command; ~65 `handle*` methods + JSON helpers |
| `TestProbeCommandRegistration` | conditional install gate keyed on `stellurgy.tests` / `forge.test.server` |
| `TestProbeCommand.RocketEventRecorder` | event-bus listener held by the command instance (`rocketEvents`, `TestProbeCommand.java:27043`) — one per server, registered at most once and unregistered when that server's overworld unloads (`ServerScopedListener`, `:11032`); per-`RocketEvent` counters + last entity/dim payload pins |
| `TestProbeCommand.FakePlayerTicker` | posts one `LivingUpdateEvent`/tick for the headless fake player while budget remains |
| `TestProbeCommand.HatchOverride` / `WildcardConfig` | small structs backing `hatch` fill and `weight set-regex` |

## Verb catalogue
One row per top-level verb. "Sub-verbs" lists the second-token dispatch; "Drives / observes" states the
subsystem and effect. All share the §Shared envelope; only notable per-verb response fields are called out.
Balance/timing numbers in bodies are `tunable`, not pinned.

| verb | sub-verbs | args (after sub) | drives / observes |
|------|-----------|------------------|-------------------|
| `registry` | summary | — | counts of Forge BLOCKS/ITEMS/ENTITIES/BIOMES/ENCHANTMENTS/RECIPES + fluids `:233` |
| `dim` | list, time, info, celestial-angle, load | `<dim>` | Stellurgy vs Forge dim id sets; day-time; `DimensionProperties` fields; forces `initDimension` `:255` |
| `planet` | info, set-temp, moon-generate-catch | `<dim> …` | `DimensionProperties` planet fields (gravity, atmosphere density, parent star, `orbitalDistance` and the live `orbitTheta` in radians; `starIsRegistered` — whether the star OBJECT the body holds is the one registered under its `starId`, which the id alone cannot say; `gases` — the outdoor composition by gas name; `harvestable` — the gas names a harvester here is offered, the planet's own `getHarvestableGases` answer, not one rebuilt from `gases`); `set-temp <dim> <K>` AUTHORS the average temperature that picks a body's atmosphere band, which the generator will not roll on demand. **All three resolve through the LENIENT lookup**, which answers an unregistered id with EARTH's properties — so an id naming no body silently describes, or REWRITES, the overworld. The shipped `/ar planet set <dim> <field> <value>` does not share the hole (it gates on `isDimensionCreated`) and is the right way for a test to set an ordinary planet field: **check it before adding a probe that mutates one** `:5544` |
| `weather` | get, set, clear, rain, thunder, set-marker, tick-provider | `<dim> …` | world weather state + Stellurgy `IWeatherProvider`; set rain/thunder markers `:437`. `set <dim> <mode> <ticks> now` also puts the rain and thunder strength at full (or zero) at once, where vanilla fades it a hundredth a tick and answers "raining" only past a fifth |
| `crafts` | census | — | every registered ship of every loaded world (loaded or not) and every live rocket entity: the shared test bases' check after each scenario that it left no craft behind, and nobody else's — a build check refuses a test source that sends it (`CraftCensusConfinement`). Silent about unloaded worlds and unloaded chunks |
| `rocket` | remove `<entityId>` (a scenario's disposal of its own rocket: riders removed first, then the entity marked dead on the call), info, assemble (its reply names no rocket: the id of the rocket a press made is the assembler's own `rocket_born` record, `MixinRocketBirthEvents`), launch, launch, fuel/fill-fuel/drain-fuel, set-destination/force-dest-dim, force-orbit-reached, dismantle, explode, tick, set-state, orbit, flight, storage-inventory/-fluid/-item-fill/-fluid-fill, find-by-uuid, override-landing, toggle-rcs, set-flight-mode, free-flight-input/-tick/start-free-flight/ff-prepare-launch/set-flight-assist, event-counts/-full, event-payloads, arm/disarm/prelaunch-cancel-counts, ticksExisted/posY/motionY | `<entityId> …` | `EntityRocket` lifecycle + Free-Flight physics; reads `RocketEventRecorder` counters; `set-state k=v…` reflective mutation `:563` |
| `vs` | permaload, ship-info `id <uuid>`, to-world `id`, ship-repack `id`, teleport-ship-by-id, park/unpark-by-id, load-ship `<dim> <uuid>`, destroy-ship `<dim> <uuid>`, fa-by-id, deck-spot `id` … (the second `vs` row lists the rest) | varies | the tier-2 ship family. **`fa-by-id <dim> <shipUuid> <bool>`** sets Flight Assist on the flight computer of the ship NAMED by that uuid and reports `afcResolved` — FA is the unmanned mode switch (on = hold, off = released and falls), so a test that drives it must address the craft by identity. **Not verbs:** the motion flight recorder is `test/trace/MotionTrace`, an instance of each side's `SideTrace`, read by the test through the harness, and ship lifecycle and mass questions are event-log records — `ship_lifecycle` (`ServerEventRecorder`, off production's own `ShipLifecycleEvent`: `ship`, `durable`, `cause`, `edge`, `dim`), `ship_mass_measured` (`MixinShipMassTriggerEvents`: `ship`, `path` event/round, `cause`) and `ship_mass_compared` (`MixinShipInertiaWriterEvents`: `ship`, `agrees`, `drift`). **`deck-spot <dim> id <vsShipId> [at <offX> <offY> <offZ>]`**: a place on the craft's deck to put something down, as the world point on a cell's floor. The survey form finds a free cell beside the pilot seat by reading blocks — ask it where they are loaded (the pad, just after assembly) — and answers it also as an offset from the craft's block-region corner; the `at` form maps such an offset through the craft as it stands now, reading no block and loading no chunk, and reports `cellLoaded` / `floorSolid`. `handleVs` starts at `TestProbeCommand#handleVs` |
| `assembler` | max-y, pad-bounds | `<dim> <x> <y> <z>` | `TileRocketAssemblingMachine` scan bounds `:1717` |
| `drive` | build, info, charge, arm, press, hull | `<dim> <afcX> <afcY> <afcZ> …` | hyperdrive family: `build` stands a generator+coils / capacitor+cells+sinks / emitters / dampeners beside a flight computer and LINKS each one the way the assembler does; `info` reports production's own answers (scan stats, `CapacitorCharge`, coverage, speed, ETA, the `JumpGate` verdict); `press` calls the SAME `onJumpKey` the pilot seat calls. `info` also carries `driveCoolantMilliK` — what the thermal refusal actually READ off the loop bolted to the generator, in thousandths of a kelvin, reported beside the verdict because `allowed:false` alone cannot tell a drive that is too hot from a drive whose coolant the ship never found, and those are opposite bugs; `0` means nothing measured it |
| `station` | create, list, info, fuel, set-dest/-anchor/-parent, add-pad/remove-pad/pads, dock/undock, set-autoland, controller-set-target | varies | `SpaceObjectManager`/`SpaceStationObject` orbital registry + docking `:1937` |
| `satellite` | create, types, list, info, tick/can-tick/force-tick-dim, battery/force-charge, data, markers, imprint-terminal/terminal-info, biome-add-pos/-set/-list-size/-null, weather-add-pos/-mode/-discard-test/-list-size, poslist-size, ticking-list, set-dead, create-spy-telescope | varies | `SatelliteBase` + `SatelliteRegistry`; biome/weather changer sats; ticking list `:2311` |
| `telescope` | system, place, crystal, scan, abort, passive, info, handover | `<dim> <x> <y> <z> …`; `system <sx> <sy> <sz>`; `scan … <dx> <dy> <dz> <steps>` | `TileObservatory`'s survey: seat a findable system, stand an observatory with a blank crystal, aim it (depth in STEPS of one star's territory), read the sweep. `info` reports the horizon in BOTH forms (`reachLy`/`reachSteps`) plus `stepCells`, the APERTURE the horizon is derived from (`limitMagnitude`, `halfAngleDeg`) and what a detection is followed up with (`wholeSystem`), and a live scan's `min`/`max`/`cells`/`cellsDone`/`distanceLy`/`stride`/`pointing`/`shells` — so a survey that resolves nothing can say whether it is aimed at the wrong SCALE, is too dim to register anything, or is the wrong SHAPE. `handover` physically moves the crystal to a navigation computer `:2480` |
| `vs` | **permaload**, ship-info, push-ship-by-id, spin-ship-by-id, force-vel-by-id, **force-vel-pose-by-id** (`<dim> <shipId> <vx> <vy> <vz> <qw> <qx> <qy> <qz>`: a velocity in blocks per wall second AND an attitude held in one command, as the attitude hold flies a hover with a velocity in place of its zero — `force-vel-by-id` drops any attitude), force-rot-by-id, point-by-id, force-clear-by-id, ff-cruise-at, **ff-cruise-read-by-id**, force-vel-at, point-at, phys-diag, **seat-input-by-id**, seat-mount `id`, seat-occupy, **arrival-trace**, player-ship-data, deck-capture, subspace-census, frame-noise, drop-item, drop-living, **drop-entity** (`<dim> <entityName> <x> <y> <z>`: a registered NON-living entity at rest, by registry name; reports `nearestPlayer`, the distance from the spawn point to the nearest player or `null`, since an XP orb steers toward any player within 8 blocks; refuses a falling block), **drop-falling-block** (`<dim> <blockId> <x> <y> <z>`: a falling block of that block's default state, at rest and a tick into its fall — vanilla kills one on its first update unless its block stands in its cell) | varies; the `-by-id` forms take `<dim> <shipId> …`, the `-at` forms `<dim> <x> <y> <z> …` | the ship family. **No verb finds, lists or counts crafts.** A `-by-id` form names the craft; an `-at` form names ONE tile by its block address. The positional and "first loaded" forms that resolved whatever craft was nearest are gone, as are the counts and lists of a world's ships and rockets: a scenario holds the ids of the crafts it built, from the records of their assembly, and reads how many an act made off those records (`ship_lifecycle` cause `ASSEMBLED`, `rocket_born`). `seat-input-by-id` drives the ship through the SEAT→AFC path server-side (bisecting the pilot's keybind path from the force pipeline): the computer is resolved from the ship, then the seat LINKED to that computer, so the seat→AFC hop the verb exists to exercise is still under test. Both report `seatX/Y/Z` and `afcX/Y/Z` so a caller can tell a delivered command from a misdelivered one `:1282,:1296`. **`ff-cruise-read-by-id <dim> <shipId>` is the READ-ONLY twin of `ff-cruise-by-id`**: without it the only way to see a craft's cruise would be to SET it and read the reply — an observation that destroys its subject. **`velY` off `ship-info` is not a substitute**: that is the hull's actual velocity, it lags the setpoint, and it reads zero for a whole moment after a crossing rebuilds the body while the setpoint is alive (measured at a cell seam: `velY 0.0` at arrival, `0.667` shortly after). **Absence is emitted as `null`, never 0** — a zero cruise is the commonest REAL answer (it means hover), so a zero standing in for "no computer resolved" would be indistinguishable from the mechanic working; a consumer parsing a number gets NaN, one reading `afcResolved` gets the truth. **`push-ship-by-id` and `spin-ship-by-id` WRITE a setpoint; they do not DRIVE.** The substrate recomputes velocity from forces every physics step and overwrites the write, measured 2026-08-22: 25 linear setpoints of 10 b/s a tick apart moved a craft −0.6 blocks, and a re-applied 0.5 rad/s spin read back `omega=0.000` on all ten ticks because the flight computer drives it to zero. Anything that must MOVE goes through `force-vel-by-id` / `force-rot-by-id`, which the craft's own computer realizes as force once per physics tick and HOLDS. The setpoint forms keep their use as the control leg that tells a working drive from a broken one `[T, VSShipMotionServerTest]`. **`point-by-id` COMMANDS a target attitude held by torque — it is the attitude-hold interface, not a pose write**, so the craft SLEWS there (half a turn takes ~31 ticks at the observed 2 rad/s) and the command must stand while it does; commanded once and read 20 ticks later, a craft was still side-on at up.y=+0.038 with omega=2.0. Measured 2026-08-22 against the two alternatives on the same craft: `point-by-id` reaches inversion and HOLDS it after release (reached -0.928, held -0.893), `force-rot-by-id` reaches it and loses it (-0.902 -> +0.353, the unmanned auto-level rights the craft), and `spin-ship-by-id` never gets near (best +0.490) because the write is opposed as fast as it lands. **To arrange an inverted craft, command the attitude until it converges, then `force-clear-by-id`** `[T, VSDeckCaptureAndDismount.enteringAndLeavingTheSeatOnAnInvertedShipWorks]` |
| `vs player-ship-data` / `vs frame-noise` / `vs drop-item` (deck readings) | *(sub-verbs of `vs`)* | `player-ship-data <dim> <entityId> [shipId]`; `frame-noise <dim> <shipId>`; `drop-item <dim> <x> <y> <z> [mergeable]` | what an entity on a deck reads as. With a ship id, `player-ship-data` adds the entity's position in THAT craft's frame from the same read (`bodyShipFrameX/Y/Z`, absent when the craft does not resolve) and `deckHeldBy` (the craft whose deck holds it, `null` when nothing of ours does, in which case the substrate's own collision owns it); always `ticksExisted`, `updateAreaLoaded` and `chunkForced` — vanilla's own reason to tick a non-player entity or not, because a body nobody ticks reads "perfectly still". `frame-noise` is the worst deck→world→deck round trip over a 9³ grid of the craft's region, with the ulp at the largest coordinate. `drop-item … mergeable` keeps vanilla's pickup delay, without which two items can never merge |
| `space nebulae` / `space nebula-find` / `space extinction` | *(sub-verbs of `space`)* | `nebulae <sx> <sy> <sz>`; `nebula-find <steps> <stride>`; `extinction <sx> <sy> <sz> <sx2> <sy2> <sz2>` | the CLOUD half of a cell's sky as the server would send it — `seated` (how many are in reach) beside `drawn` (how many survive the level-of-detail filter), then each cloud's bearing, half-angle, appearance and thickness. `nebula-find` walks out from the origin for a cell that HAS one and reports the largest cloud's CENTRE and radius, because a cloud's position is a fact about the seed and a hard-coded cell would fail as an accusation against the renderer the first time the seed moved. `extinction` measures a sight line: the raw `column` (a fact about the generator) beside the `magnitudes` (a fact about the calibration), so a test can tell a world that seats no clouds from a calibration that reads them as transparent `:3204` |
| `space cell-info` | *(sub-verb of `space`)* | `cell-info <cellKey \| sx sy sz>` | read-only: which system the registry ATTRIBUTES the cell to — `anchor` (null = void) — beside `bodiesAt`, `systemBodies`, `hasOverride`, `bodies`, `cellBodies`. Lets a test check a cell is untouched before seating anything, and compare attribution against what a survey wrote |
| `space seam-carry` | *(sub-verb of `space`)* | `seam-carry <slotDim>` | drives the PRODUCTION cell-seam carry for the settled ship in that slot world: resolves the ship from the ledger, reads its LIVE pose (the ledger's copy is saturated once the ship is past the face, so a lookup from it misses by the whole overshoot), finds its flight computer and calls `CellCrossingController.requestCarry`. Reports `wouldCarry` — the controller's own `carryDestination` on that pose, asked before the carry acts, with `toCell`/`toCellBlocks` when it is non-null — beside `started`, so a test can tell “the ship never left” from “it left and the carry refused”. **`wouldCarry` is the sphere decision, not the CUBE predicate (`CellSeam.shouldCarry`)**, which inside a zone answers "stays" for a craft the sphere carries out; a refusal carries a `reason` and no decision was made. **Exists because the real trigger is not ticking by the time a test moves the craft**: a headless slot world has no player to keep the craft's chunk ticking. *Measured 2026-09-29*: the flight computer DOES tick for a moment after a paste — a craft jumped straight to a far cell of a moon's zone was carried out twice within a second of arriving, with no probe call (`[SPACE] cell-seam carry started` ×2; the only other caller of `requestCarry` is `TileAdvancedFlightComputer`'s tick) — and then leaves the list: the tick-loop census (`flight_computers_in_tick_loop`) of that slot read `tickables:0` for the whole 600 ticks after a later move. So an arrangement that puts the craft out of its cell AT ARRIVAL races the computer; one that moves it afterwards does not |
| `space zone-planets` | *(sub-verb of `space`)* | `zone-planets` | star-lit planets with their sphere of influence by the law (`soi`) and the radius the zone crossing reads (`radius`). Read-only |
| `space zone-membership` | *(sub-verb of `space`)* | `zone-membership <cellKey> <offset>` | production's lattice address for that point and production's `zoneMembershipIn` answer. Read-only |
| `space zone-sphere` | *(sub-verb of `space`)* | `zone-sphere <zoneCellKey>` | the sphere a craft is carried OUT of the zone whose own cell is that key (`radius`, the uncapped extent), and the width that zone's cells are named on (`latticeBlocks`) — production's readings (`SpaceSubsystem.zoneSphereRadiusOf`, `latticeWidthOfZone`), so a test placing a craft against the boundary does not bring a radius of its own. Also `galacticCell` (the galactic cell the zone's system names its planet by) and `fromGalacticCell` — the zone body's position at `tick` as a pose in THAT cell's slot world (body absolute minus that cell's frame origin, both through the registry), which is where a craft fresh from the planet must be put to stand beside the moon. `found:false` when no body stands at the key. Read-only |
| `space jump-key` | *(sub-verb of `space`)* | `jump-key id <durableShipId> <cellKey> [slotDim] [speed]` | the `jump id` form aimed by KEY — the only way to name a cell inside a ZONE, where a sector triple is counted in the zone's own lattice. Re-attaches the zone's width through `latticeWidthOfZone` before any arithmetic and REFUSES (`began:false`, `reason`) where no body stands at the key's zone, because a guessed width renames the cell instead of failing. Keeps the origin's in-cell offsets |
| `space transit-name` | *(sub-verb of `space`)* | `transit-name <dim> <vsShipUuid>` | names the craft the next `transit-begin` is about, for a fixture the transit stack did not build: resolves the physics id's shipyard, the flight computer in it and that computer's durable id, and stores it where `transit-setup-piloted` stores its own. Reports `afcFound` and `durableId` so an arrangement can refuse a nameless jump. **Exists because `transit-begin` otherwise departs under the synthetic `t`**, a jump production never performs (its caller IS the computer): measured 2026-09-05, the nameless capture found no computer at the anchor, carried nobody, and the ledger — never told of `t` — sent a relogging pilot to spawn as `SHIP_UNKNOWN` [V] `TestProbeCommand` `transit-name` block |
| `vs ship-contains` / `vs ship-registered` | *(sub-verbs of `vs`, READ)* | `ship-contains <dim> <shipUuid> <x> <y> <z>`; `ship-registered <dim> <shipUuid>` | questions about ONE named craft, never about which or how many others: `contains` is whether that loaded ship's grown world box holds the point — the containment test production's aboard decision makes (`VSBridge#shipIdsAt`), asked of the one id; `registered` is whether the world's ship registry holds that id, loaded or not, and resolves and loads nothing (unlike `ship-uuid`, whose index repair force-loads shipyards) |
| `vs strand-blockless-record` | *(sub-verb of `vs`, ARRANGE)* | `strand-blockless-record <dim> <x> <y> <z>` | test-only fault injection: registers a blockless, unloaded ship record and answers its `uuid` and `registered` — whether the registry holds THAT record, read on the planting call itself, before any tick could collect it. The registry SIZE it used to answer is gone with every other count of a world's ships |
| `space reload` | *(sub-verb of `space`, ARRANGE)* | `reload <slot> <cell> [<shipUuid>]` | synchronous unload and reload of one pool slot bound to a cell; `present` is whether the slot came back. Given a uuid, `shipRegistered` says whether the reloaded world's registry holds THAT ship, read inside the same call before any tick can auto-unload the world. The world-wide ship count it used to answer is gone |
| `space bodies` | *(sub-verb of `space`, READ)* | `bodies [id <shipId>]` | the ledger rows (`ships`, each with its cell's `cellBodies`) and the sky `feed`; with `id`, the `ships` array holds that one craft's row or nothing, so a caller reads its own craft without walking everyone's. The row count is no longer reported |
| `space transit-status` / `transit-tick` | *(sub-verbs of `space`)* | — | the transit report: `inTransit`, `crossing`, `targetDim`, the target pose `poseX/Y/Z`, `crewDim`, `hyperDim`, `reseating`, and `craftPos` — where THIS transit's own craft stands in the target world, resolved by the durable id the transit departed under and read off its registry record (loaded or not), `x,y,z` as whole blocks, `""` when that world registers no craft of the name. It answers about no other craft: the list of every ship pose in the world and the nearest-ship readings (`ships`, `shipY`, `poseDist`) are gone |
| `server wait` | *(sub-verb of `server`)* | `wait <dim> <ticks>` | **NOT a tick wait, whatever the name says.** Its poll runs on the server thread that advances the clock, so it watches a stopped clock and returns on a wall-clock budget — measured 2026-08-17 as 0 elapsed ticks even on the overworld. It now reports `advanced` and, when false, a hint; read that field before believing any test that says “N ticks passed”. |
| *(family gap)* | — | — | the rest of the `space` sub-verbs (entry-setup, entry-status, descent-begin, ledger-get/-settle/-transit, transit-*, jump, occupy/release, frame, …) are NOT catalogued here yet; read them off `TestProbeCommand.handleSpace`. Recorded so the omission is a known gap rather than a silent claim of coverage |
| `events` (not a verb) | mark, since | — | **The ordered event log is not a probe command.** The log (the only instrument that lets a test wait for something that HAPPENED rather than sample a value) is `ServerEventLog`, a TEST-source class that is an instance field of the server's `SideTrace` (`src/test/.../test/trace/`), and it is read through `invoke-static` on its static reply methods: `invoke-static dev.stannismod.stellurgy.test.trace.ServerEventLog markReply` (taken BEFORE the action; returns the sequence to read from, which removes a poll's start race) and `… sinceReply <seq> [type]` (everything at or after it, in order, so a CHAIN and its order are assertable). There is no `reset`: a log belongs to its server, so a new server starts empty and a scenario reads a window since its own mark. Every reply carries two honesty flags that fail independently: `recording` (the bus recorder was attached at this server's start) and `mixins` — now STRUCTURAL: true exactly when the server carries a log at all, so a server without the test mixin configuration answers `recording:false, mixins:false` and no `seq` instead of an empty window. `dropped` / `droppedByType` name WHICH type lost records — the rings are PER TYPE (4096 each, `ServerEventLog.CAPACITY_PER_TYPE`) so a chatty type cannot evict a rare one. The log is silent about events before the recorder attached at `registerIfTestMode` and about a server with no test configuration. An ABSENCE is a first-class answer: a right-click rejected on the server's reach check never fires its event at all. Reader: `Events` (`src/test/.../test/Events.java:156-161`, `MARK_COMMAND` / `sinceCommand`); `ServerEventLog.java:339-363` |
| `vs arrival-trace` | *(sub-verb of `vs`)* | — | the crosser's own census of the LAST arrival, read-only and with no waits: `{"ok":true, reseatBlock, arrivalCut, departLane}` — why the re-seat stopped short of seating everyone (`""` after a full success, a real answer), what the arrival cut was about to take, and what already sat in the lane the last departure used. **It carries ONLY those three fields**: the position-writer timeline (`pos_jump`/`mount`/`dismount`, each naming the writer) is not here — it is in the server's ordered event log, read through `ServerEventLog` (see the `events` row). It answers `{"error":"production ledger not live"}` when there is no live space stack. `TestProbeCommand.java:1690-1716` |
| `satellite-builder` | press-build, build | `<dim> <x> <y> <z>` | satellite assembler tile build cycle `:3131` |
| `satellite-terminal` | info, load-chip, press-erase | `<dim> <x> <y> <z>` | satellite ID-chip terminal read/erase `:3383` |
| `pipe` | wireless-pair, wireless-info, wireless-set-mode, wireless-set-enabled, wireless-role-on-network | `<dim> <x> <y> <z> …` | `wirelessdata` transceiver pairing/role `:3645` |
| `atmosphere` | get, set-density, detector-output, detector-force-sample/-set-mode, for-player, extinguish-at, torch-block-add/-clear | `<dim> …` | `AtmosphereHandler` density + atmosphere detector tile `:3895`. **`for-player`** asks the per-entity gate, live, about the first connected player — and for a player a craft's deck holds, at the cell of his DECK POINT (`DeckFrameTick.heldDeckPoint`, the gate's own floor/ceil/floor rounding), because that is the cell his living update and every effect path ask while the deck's frame is installed; asked at his world position it would answer about the air outside the hull (measured 2026-10-05: `VSShipAtmosphereFrameSpikeTest` RESULT-3 read `air` while the gate's own `player_atmosphere_changed` record, from inside the update, said `PressurizedAir`). The reply's `deckFrame` says which cell was asked |
| `oxygen` | player | `<name>` | per-player breathable-air / suit-oxygen state `:4186` |
| `machine` | tick-until, info, controller-state, clear-batteries, set-enabled, try-complete, recipe-info/-block, recipes-summary | `<dim> <x> <y> <z> …` | multiblock machine controller: power, recipe progress, forced completion `:4217` |
| `config` | get, set | `<flag> [value]` | reflective read/write of `StellurgyConfiguration` fields (C4) — get returns value, set mutates `:4867`. WHITELISTED keys only; the failure ladder's three thresholds (`shipHeatCrewVeryHotKelvin`, `shipHeatCrewSuperheatedKelvin`, `shipHeatDriveRefusalKelvin`) are on it so a rung test arranges its room or its loop on the far side of a threshold it READ, instead of restating a tuned number |
| `star` | get, set-blackhole | `<starId> …` | `DimensionManager` star / black-hole flag `:4971`. **`get` answers a system's COMPOSITION, and the three counts are deliberately separate**: `planets` is what is attached to the star object (what `SystemContent.bodiesOf` walks, hence what the cell sky and the navigation crystal see), `dimsNamingThisStar` is how many registered dimensions carry that starId, and `maxRetinue` is how many bodies the procedural retinue may derive. They answer different failures — attached-but-unnamed, named-but-unattached, and a system that is simply empty — and only reading them side by side tells those apart. A saved `maxRetinue` of 0 shows as a seven-star galaxy with three bodies, and nothing else says why. `planetDims` lists the attached ids. `planetBodies[{dim,name}]` names WHICH body the star holds under each id, so a registry and a star that disagree about one id can be told apart from one that agree |
| `terraforming` | info, set-density, terminal-info, terminal-load-chip | `<dim> …` | terraformer atmosphere-density ramp + terminal chip `:5009` |
| `worldgen` | create-asteroid-dim, sample, ore-stats | varies | asteroid dim creation; block/ore sampling of generated chunks `:5163` |
| `hatch` | fill, read | `<dim> <x> <y> <z> …` | rocket hatch fluid/item fill + read-back `:5345` |
| `selector` | info, simulate-click | `<dim> <x> <y> <z> …` | `TilePlanetSelector` selection (+ `distanceGauge`, the tile's own distance-bar total for it) + synthetic GUI click `:5451` |
| `tile` | force-tick, force-tick-clock, init-modules, warp-state, multiblock-state, warp-trigger, warp-trigger-debug, **gravity-field** | `<dim> <x> <y> <z> …` | generic tile: force `ITickable.update`, module init, warp-controller state/trigger `:5537`. `gravity-field` READS an area gravity block's target, ramp, face selectors, shape, blend and reach out of its own save writer; its typed twin `arrange gravity-field … <face> <hundredths> [radius [shape]]` sets them through the block's GUI handler. The field those blocks make is READ at a world point by `gravity field-at <dim> <x> <y> <z>` (production's resolution, g on world axes) |
| `commands` | list | — | dumps the server command registry (wiring smoke) `:5873` |
| `energy` | stored, inject | `<dim> <x> <y> <z> [amt]` | `IEnergyStorage` read + creative inject `:5896` |
| `infra` | service-state, laserdrill-mine, info, link/unlink/service-relink, monitor-info, inject-broken-part, service-perform-function/-scan-assemblers, forcefield-tick, comparator-override, item-armor-slot, unloader-debug, railgun-receive-cargo/-fire, astrobody-set-research/-load-chip/-chip-data, databus-set-data | varies | `tile/infrastructure` + station service tiles: drills, monitors, railgun, forcefield, astrobody analyser, databus `:5992` |
| `invoke-static` | *(direct)* | `<class> <method> [arg...]` | calls a static method whose parameters are `int`, `long` or `String` on the SERVER thread and replies `{"ok":true,"returned":"…"}`; the server twin of the client harness's `invoke_static_int`. The method is found by name and argument COUNT and each argument converted to its declared parameter type; the all-`int` signature is tried first (the only form the verb took until the event log needed a `long` sequence and a `String` type), and **two candidates that both accept the arguments are refused as ambiguous** (an error reply naming both), never one picked. A parameter of any other type is refused (`invoke-static carries int, long and String only`); no such class/method, or a method that threw, is an error reply, never an empty `ok`. Names no test class itself — the caller does. Exists so a test can open, read and release a server-side trace WINDOW (`SeatDeliveryWindow`, `SideTrace.discardServerWindows`) and read the ordered event log (`ServerEventLog markReply` / `sinceReply`); replaced `diag reset` and the `vs seat-delivery` read (2026-09-23). `TestProbeCommand.java:15200-15284` |
| `place` | *(direct)* | `<dim> <x> <y> <z> <block-id> [meta]` | `world.setBlockState` one block; force-loads chunk first `:7083` |
| `fill` | *(direct)* | `<dim> <x1 y1 z1 x2 y2 z2> <block-id> [meta]` | volume fill (≤ 32768 cap), pre-loads all spanned chunks `:7117` |
| `fixture` | rocket, machine `<type>`, multiblock `<type>`, uv-rocket | `<dim> <x> <y> <z> [variant]` | builds a whole rocket/multiblock structure in one call; returns builder coords + scan result `:7192` |
| `item` | check | `<item-id> [capability]` | registry presence, unlocalized name, capability probe on a fresh stack `:9696` |
| `weight` | reset, item, fluid, set, set-regex, fuel-scale, content-scale, te `<dim> <x> <y> <z>` (`content` = held mass, `total` = block + content) | varies | the weight/mass engine, ISOLATED: the verbs run on the PROBE's own `WeightEngine` — built from the shipped defaults plus what `set` / `set-regex` added (`probeWeightOverrides` / `probeWeightRegex`, rebuilt after every addition, stamped with the engine's `FORMAT_VERSION` so it is not refused as another schema) — never on the game's engine (`Stellurgy.weights()`), whose file is written back at server stop. `fuel-scale` / `content-scale` DO write the running config (`fuelMassScale`, `contentMassScale`) but park its prior value on first change, and `reset` puts both back and drops the probe engine, so a scenario leaves neither tables nor scales behind. There is no `material-scale`: the material table is kilograms and nothing scales it. `TestProbeCommand#handleWeight` |
| `wear` | *(direct)* | `<name> <slot> <item-id>` | equips an armor piece on a player and reports the worn stack `:9821` |
| `enchant` | check, validates-as-airsuit | `<enchant-id>` / `<item-id>` | enchantment registry + air-suit validation predicate `:9955` |
| `scrubber` | consume | `<dim> <x> <y> <z> …` | CO₂ scrubber cartridge consumption `:10014` |
| `gascharge` | fill-suit | `<name> …` | charges a wearable suit's gas tank `:10061` |
| `fluid` | stored, inject | `<dim> <x> <y> <z> …` | `IFluidHandler` read + creative inject `:10160` |
| `vent` | reseal, info, setair | `<dim> <x> <y> <z>` (+ `<n2> <o2> <co2>` for setair) | atmosphere vent reseal + state `:10285`. `info` also reports the zone's gas partial pressures (`airN2`/`airO2`/`airCO2`, **billionths** of an atm — the composition's own unit, which is also what `setair` takes; a config file is written in millionths, and the two differ by 1000) and `airPressure` (hundredths); **-1 on all four means the position is in no zone**, while `airSource` names WHERE the answer came from — `zone` (a live zone at that position), `vent` (the graph is empty but the vent still holds gases: a breached room in the act of losing them, zeros included once it is empty), `none`, which is how a test tells "unmaintained" from "stale". `setair` overwrites those contents and re-derives the zone's atmosphere — nothing in production can put a chosen amount of CO2 in a room short of parking crew there for minutes |
| `beacon` | list | `<dim>` | landing-beacon registry for a dim `:10491` |
| `entity` | spawn, info, near, **interact** (`<dim> <entityId>`: a right-click with an empty main hand by a Forge fake player through `Entity#processInitialInteract` — for ARRANGING what an entity's click leads to, e.g. centring a hologram; replies `consumed`), tick, set-fall-distance, set-no-gravity, set-pos, scan-items, capsule-state/-set-motion/-set-dst/-set-src/-nbt-roundtrip, rocket-nbt-roundtrip | `<entityId|type> …` | generic entity + `EntityElevatorCapsule` NBT round-trip (C1) `:10536`. `info` carries `ticksExisted`: the only way to tell an entity that SURVIVED its updates from one whose world never updated it |
| `player` | ensure-fake, tick-living, inv-bypass, add/remove/status, open-chest/-container, health/set-health, held-air/-component-route, set/get-fall-distance, try-fall/-sleep/-ignite/-seal-detect/-orescanner-rclick/-biomechanger-rclick/-hovercraft/-atm-analyze, equip-orescanner/-biomechanger/-airsuit/give-suit-chest/equip-space-chest/give-held/clear-armor, advancement/-trigger-direct, last-chat/chat-clear, mount-entity/dismount/riding-entity/drive-ridden-entity/set-move-forward, exec-as-player/-named, position-of, op-named/op-self/deop-self, inventory-contains, **hold-on-deck** | varies | headless fake-player driver: equip, interact, mount, advancements, run sub-commands as the player `:11092`. **`hold-on-deck <shipUuid> <subX> <subY> <subZ>`** arms the server's declared deck hold for the player on that SUBSPACE point — the call a crossing makes at its arrival (`DeckHold.Holds#holdOnDeck`) — and reads it back (`held`, `heldFor`). An arrangement: what the hold does from the next tick is production's, which is what C31's HOLD-3 scenario reads |
| `block` | at, biome-at, light-at, activate | `<dim> <x> <y> <z>` (+ `[sneak]` for activate) | block-state + biome at a position `:12483`. `light-at` is the world's own environment at a point as vanilla answers it outside any update: sky and block light, `canSeeSky`, `isRainingAt`, the height map and precipitation height, `isDaytime` (READ). `activate` drives the block's own `onBlockActivated` — the dispatch that decides whether a click OPENS a machine or acts on it, which calling a tile method directly skips entirely. With no client connected the clicker is Forge's own `FakePlayer` (it no-ops `sendStatusMessage`/`openGui`; the bare `player ensure-fake` one would NPE the tick loop on the first status message), reported as `fakePlayer:true` |
| `atmosphere` / `entity` | `atmosphere get` (where a handler exists) reports `statements`: every `AtmosphereAssertion` production holds at the position, asked of `AtmosphereAssertions.holdsAt` — indoors or out, so it sees a poisonous PLANET. `entity info` on a living entity adds `health` and `lastDamageType` (vanilla's `getLastDamageSource`, which forgets a hit after 40 ticks — `none` means no hit in two seconds, not none ever) | `<dim> …` | `TestProbeCommand#livingFields` |
| `atmosphere` (fire) | `get` reports BOTH answers about fire: `labelCombustible` (the atmosphere type's own hand-assigned flag) and `combustible` (what the AIR says, which is what every ignition path obeys). They disagree until the types are deleted, and a test about which one a mechanic follows can only be written if it can see both. Beside them, where a zone exists: `breathableAir`, `toxic`, `corrosionMilli` and `gases` — the composition as a nested object, substance name to partial pressure. |
| `heat` | set, read, cycle, material, item, dump, signature, silent | `set|read <dim> <x> <y> <z> [amount]` | the energy written down on ONE block of a coolant loop, where `subnet info heat` answers per LOOP. That split is the design: a loop is the thing with a temperature, a block is the thing with a name and therefore the thing that gets saved, so a persistence test has to address the side that persists. `set` goes through the tile's own `setStoredHeat` — the same call the per-tick physics makes. `isLoopBlock:false` with zeros beside it is a value, not a dropped key. The loop readout reports both ends of a chiller from the COLD loop's own tick (`pumpedOut`, `delivered`, `work`), because a heat pump's defect is that the second is not larger than the first by the third — and reading one loop's tick against the other's would measure the solver's visit order as much as the physics. `pumpedIn` on the receiving loop is a per-tick inbox drain and is therefore only meaningful INSIDE the same probe call: a test that reads it with a second command legitimately sees zero, and must witness the arrival by the hot loop's stored energy instead. **`cycle <dim> <x> <y> <z> <charge> [ticks]` charges a whole loop and advances it in ONE call**, and it has to be one: a probe holds the server thread while it runs, but BETWEEN calls the world ticks normally and the heat domain ticks with it, so charging in one command and measuring in the next measures whatever survived some natural ticks. Two loops with different radiating area lose different amounts in that gap — which corrupts precisely the ratio an area test exists to measure, and reads exactly like a broken area law (measured 2026-08-17). Both readouts carry `incidentFluxMilli` — what the outside delivers to ONE cell per tick, in thousandths, BEFORE any shield. Per cell so it compares directly against what a cell radiates, and unshielded so a shielded ship and a ship parked somewhere cold stay distinguishable. `rejected` is SIGNED: negative is a surface running backwards, which is what a radiator under a star does. Both readouts also carry `airTaken` — heat pulled out of compartment AIR this tick, the third figure a conservation check across the air/coolant boundary needs beside `delivered` and `work`. **`heat cycle` zeroes BOLTED machines as well as members**: a chiller is part of a loop's thermal mass without being in its graph, so a members-only sweep left it holding whatever the ticks between two probe calls had given it, and the loop then started at `charge` plus that (measured 2026-08-17: 10700 where 0 was asked). **`heat material <dim> <x> <y> <z>`** answers what the block at a position IS thermally: which substance the table resolved, how much of it stands there (`volumeMilliLitres`, summed from the block's own COLLISION boxes, so a slab is half a cubic metre and a staircase three quarters), and the capacity those two give. Volume and capacity are separate fields on purpose — a block whose substance nobody described still has a size, and one number could not tell "nothing there" from "unknown metal". **`heat item <item-id> [meta]`** asks the same of an ITEM, which is the path with no collision boxes to read: it falls back to the shape of the block the item would place, so a stone slab in the hand reports the same half cubic metre as one on the ground. **`heat signature <dim> <x> <y> <z> [sensorRange]`** answers what a passive sensor sees of the whole SHIP that block belongs to, and reports the two terms separately because that is the clause: `radiatedPowerMilli` drives the range a ship is detected from, `radianceMilli` drives how well a seeker can lock it, and a probe that reported one number could not tell a compact hot array from a large cool one. `sensorRange` is the range at which the ASKING sensor would find the reference ship (default 2000) - it is an argument because sensor quality belongs to the sensor, not to the thermal model, and `referencePowerMilli` is reported beside it so a test can see what the range is quoted against. `skinMilliK` and `cabinMilliK` are reported as a pair: the hull's floor is the enclosed air seen through insulation, and one number could not tell a cold ship from a well-insulated one. `isBody:false` with zeros means the block is in no coolant loop at all, which is a different answer from a signature of zero. **`heat silent <dim> <x> <y> <z> <on|off>`** shuts every sink on that ship in ONE call, or opens them again, and reports how many cells changed hands. It is ship-wide because that is what the control IS - a pilot decides to go dark, not to shut cell 34 - and it exists because the station that will carry that control is unbuilt while the mechanic is: a test may not wait on a GUI to pin what closing the sinks does. `vent info` additionally carries `airTempMilliK` and `airHeatCapacity` — the zone air read as a heat reservoir — and `vent setair` takes an optional trailing temperature in thousandths of a kelvin, because no production path sets a compartment's temperature directly and a mixing test has to arrange two sides that genuinely differ |
| `subnet` | info, solve | `info <domain> <dim> <x> <y> <z>` / `solve <domain> <dim> <ticks>` | the shared subsystem-network primitive, per domain (`lifesupport`, `shield`, `heat`). `info` reports membership and the last solve (status, counts, delivered flow) plus the coolant loop's reservoir (`heatStored`/`heatCapacity`/`heatGeneration`/`temperatureMilliK`, zero in every other domain, emitted in every state so a loop holding nothing parses like one that is) — naming the domain is how a test asks whether two subsystems laid through one wall stayed apart. `solve` drives `SubsystemNetworkManager.tick` N times: a probe runs ON the server thread and holds the tick loop, so anything solved in a `WorldTickEvent` is otherwise unreachable — measured, 300 ticks of waiting bought four solves. **`solve all` ticks EVERY domain once per tick, which is what the game does**: solving one domain to completion and then the next is a different experiment wherever two subsystems feed each other within a tick — a machine hands its waste heat to a coolant loop and sheds the rest to the air, so a loop that turns up 300 ticks late finds almost nothing |
| `jettison` | load, info | `load <dim> <x> <y> <z> <itemId> <count>` / `info <dim> <x> <y> <z>` | the jettison port: what it holds, whether its exit is clear, and how many loose item entities are beside it. `ejected` is the field that carries the contract — an emptied slot is equally consistent with a port that VOIDED its cargo, so the assertion has to be about the world. `obstruction` is a DISTANCE, not a flag, so a red test names the block to go and look at |
| `separator` | info | `<dim> <x> <y> <z>` | `TileGasSeparator` direction (`combining`), tank and the air cell it resolved. `hasServedCell` separates "walled in, found no room" from "found the room and declined to act" — the two look identical in the gas numbers, and the second is what the governor doing its job looks like |
| `field` | info, info-now, tick | `<dim> <x> <y> <z>` | force-field generator state / tick `:13287` |
| `seal-detector` | add-block-ban, remove-block-ban, check | `<dim> <x> <y> <z> …` | atmosphere seal-detector ban list + seal check. **`add-block-ban` / `remove-block-ban` are a RESTORING pair**: the first add per block parks whether it was on the handler's ban list and on its allow list (`parkedSealLists`), and `remove-block-ban` puts it back on exactly those lists (`removed:false` for a block never added) — so a ban added by one scenario does not leak into the next on a shared server. `TestProbeCommand.java:2717,21694-21760` |
| `mission` | start-gas, start-ore, state, advance, complete-now, rocket-cargo, link-infra, infra-state | varies; `rocket-cargo <rocketEntityId>` | `mission/` gas/ore collection lifecycle + infra link `:12671`. `complete-now`'s reply names no rocket: the craft a completion returns is named by its own `rocket_born` record (`mission` = the mission id). `rocket-cargo` reads ONE rocket by that id — its class, tank and inventory contents, and the infrastructure it considers linked; no verb looks for the returned rocket by place or class |
| `tp` | *(direct)* | `<dim> [player]` | transfers player to a dim via `TeleporterSeekBlock`; force-loads the dim `:13369` |
| `event` | tick-counter, handlers, dim-side-effects, transitions | `[dim]` | `PlanetEventHandler` tick wiring (`tick-counter` reads `Stellurgy.serverState().planetEvents.ticks()`, per server), handler-class presence, dim join side-effects, delayed-transition count (`planetEvents.pendingTransitions()`) `TestProbeCommand.java:22540-22644` |
| `clock` | (none) | — | what time it is IN THE GAME: the server's own tick counter plus the overworld's total world time. Exists so a test can budget its waiting in TICKS rather than seconds — a busy machine runs fewer ticks per second, so a wall-clock budget silently buys the mechanic less world and turns load into a red. The two clocks are reported separately because they can disagree: the tick counter advances whatever the worlds are doing, a world's time only while that world ticks. A waiter reads `tick` |
| `chunk` | forceload, cycle, loaded, release, release-all, list, warmup | `<dim> <cx> <cz>` | Stellurgy-namespaced `ForgeChunkManager` ticket per (dim,cx,cz) to keep test chunks hot `:13568`; `loaded <dim> [cx cz]` is the READ-ONLY counterpart — `getLoadedChunk`-style map lookup, never `provideChunk`, because "did this cause a load" cannot be answered by an instrument that loads |
| `server` | wait | `<dim> <ticks>` | busy-waits up to `ticks` world-ticks (≤6000), wall-budget ≈200 ms/tick capped 30 s; reports elapsed `:13742` |
| `docking-port` | set-ids, info, nbt-roundtrip, packet-roundtrip | `<dim> <x> <y> <z> …` | `TileDockingPort` myId/targetId via reflective set + C1/C2 round-trip against a peer tile `:13910` |
| `damage` | impact, impact-memory, stage, records, weld, clear-impacts, guard, unguard-all | `<dim> …` | structural damage: `impact <dim> <x y z> <dx dy dz> <budget> [kind] [impactId]` declares one impact through the production service and reports its whole report (outcome, stopReason, spent/left, staged/destroyed, depth, entry/exit — every field in every state). **A declared `impactId` is moved into a band production never mints**, and the reply carries both `declaredId` (what was asked for) and `impactId` (what the service was given): production mints 1, 2, 3 … from the world's counter, so a test picking a round number picks one that counter reaches on a long-lived shared server, and its impact is then refused as a repeat of a shot's — it spends nothing and reads as a weapon that did no damage. The offset is injective, so a repeated declaration is still a repeat; `stage` is the unified stage reader plus what a stage costs there; `records <dim> <min x y z> <max x y z>` lists every damage record in a box (count + sorted entries, emitted as 0 and `[]` when empty) — the only way to ask what a whole STRUCTURE carries, which is what a relocation can lose; `weld <dim> <x y z> <charge> <material[#meta]|none> [count]` (the `#meta` suffix lets a test hand the player one ore-dict variant) runs one use of the repair welder by a player carrying exactly that, through production's own silent decision (`ItemRepairWelder.weld`), reporting outcome plus stage/energy/material before and after — the probe's player is connectionless, so it must NOT be sent a message, which is why the decision and its wording are separate; `impact-memory <dim> <impactId>` answers whether that identity is already spent and on which tick (`remembered`, `at`, `now`, `size`, every field in every state) — a refusal reports only THAT an id was seen, and when it was seen is what names the other caller; `clear-impacts` resets the dedup memory, which is server-lifetime state on a shared server `:270`; `guard <dim> <x y z> <true|false>` stands in for the protection mod nobody wants to install — it registers an ORDINARY `BreakEvent` subscriber that cancels for those positions, which is exactly what a claim mod registers, so the refusal path weapon fire takes is driven by a real listener rather than by a seam built for the test; `unguard-all` drops the set, which is server-lifetime state |
| `fill` | — | `<dim> <x1 y1 z1> <x2 y2 z2> <block> [meta]` | sets a box of block states AND clears the recorded damage stage at every position in it. The second half is not a convenience: a stage is keyed by POSITION and lives outside the block, and production clears it through the place/break EVENTS, which setting a state directly never fires — so without it a scenario rebuilding a wall over an earlier scenario's crater arrives pre-damaged and reads it as its own doing |
| `damage stage` | — | `<dim> <x y z>` | one block's damage state, and BOTH prices it can be charged: `stageCost` is what a slug pays per stage, `stageCostBeam` what a beam pays for the same stage out of the ablation column. Two columns reported rather than one inferred from a depth — a depth is a conclusion, and reading it off a destroyed block (toughness zero, where both columns agree trivially) proves nothing about either |
| `shot` | fire, list, read, clear, trace, traceclear, crossing | `<dim> …` | the projectile substrate: `fire <dim> <x y z> <vx vy vz> <energy> [lifetime] [kind] [radius] [mass]` admits one shot through production's own `ShotSubstrate.launch` and reports the id it got (`-1` = REFUSED, a real answer and not an error); `list` / `read <id>` report position, velocity and speed **in WORLD terms whichever frame the shot is being kept in**, plus remaining energy and age; a round drilling a hull also reports `hull` (the ship's id, else `null`) and `hullX/hullY/hullZ`, its place in that hull's OWN frame — the two answer different questions, and "did it stay put in the plate while the ship manoeuvred" can only be asked in the second — and once a shot is gone, `read` reports `present:false` plus the `ended` reason AND the WORLD point it ended at (`endX/endY/endZ`), so a test can tell a hit from a timeout and can catch a crossing point that was never mapped out of a ship's frame; `clear` drops that world's shots and its remembered endings (scenario isolation on a shared server). There is deliberately NO step verb: shots advance through the real world tick, driven by `shield tick <dim>`, so nothing here can prove that the integrator works when the probe calls it. `trace <dim> [id] [limit]` reports what each STEP decided — the shield distance and the structure distance as the step itself saw them, `-1` for "that layer answered nothing", plus the damage report each declared impact came back with; earliest entries first (a round that flew through something did so in its first few ticks and then travelled a thousand more) and `matched` says how many there were. It is what separates "the wall was never found" from "the impact was refused", which are one picture from outside — an unmarked wall and a whole budget either way. `traceclear` gives one scenario a clean instrument: the ring is server-lifetime state. `crossing <dim> <x0 y0 z0> <x1 y1 z1>` is the control query — production's own `StructureCrossing.isBlocked` over that segment, plus each voxel's loaded/block/structure, so "nothing is there" and "I am asking about the wrong place" cannot be confused |
| `turret` | read, target, target-player, cleartarget, charge, drive, code, manual, bearing, fire | `<dim> <x y z> …` | a built gun, as it sees itself: `read` reports the DERIVED spec (operable, parts, muzzle speed, impact energy, fire interval, FE/shot, spread, traverse rate), the mount (yaw, pitch, saturated, onTarget, drive) and the gun's live state (heat, buffered energy, shots fired, last shot id, effective target); `target` sets the gun's OWN target, the way a linker does — deliberately not routed through a network, because the no-network path is the one that has to work; `charge` fills the buffer for a scenario that is about firing rather than wiring; `drive` puts the traverse into one of the failure states without breaking blocks. A gun re-walks its build on the tick AFTER a part changes, so a `read` taken in the same tick as the last placement legitimately reports `operable:false` — poll it |
| `weaponconsole` | read, target, target-player, cleartarget, holdfire, code | `<dim> <x y z> …` | the weapons network as a console sees it: `read` gives the network status, how many guns it commands, the shared target and hold-fire; `target` points every gun on the network; `holdfire <true|false>` makes them track without shooting. Each answers `applied:false` when the console is on no network — a real answer (a console alone commands nothing), not an error. **`read`'s `status` is a machine TOKEN** — `balanced`, `powerLimited`, `cableLimited`, `idle`, `disconnected`, `noNetwork` — not the console's display line, which is a translated sentence and would come back as a raw lang key on a dedicated server |
| `sensor` | read, mode, code, charge, sees | `<dim> <x y z> …` | a fire-control sensor: `read` gives the mode it is SET to and the mode it is actually managing (an unpowered illuminator falls back to listening), whether it is emitting, how many contacts it holds and the best one's quality, distance, radiance and whether that is a LOCK; `mode passive|active` switches the channel; `code` sets the credential that keeps a friend out of the list entirely; `sees <player>` answers whether ONE named player is a contact — asked by name because a count cannot distinguish "this player was excluded" from "something else was found instead" |
| `shield` | tick, read, explode, zone, emitters, charge, priority, strike, group, rotate-code, console-info, console-bias | varies | the vendored AFFS shield network: emitter/coil state, per-zone throughput, priority groups, access-code rotation, and the cooperative strike seam. `strike <dim> <ox oy oz> <dx dy dz> <maxDist> <impactEnergy> <kind> [bvx bvy bvz]` — the optional trailing triple DECLARES a travelling body, and the reply's `reflected` + `newV*` report whether the shell mirrored it (MECH-SHD-20). `read` separates the three numbers a damaged emitter pulls apart — `radius` (projected), `declaredRadius` (the setting) and `cycleCost` (billed against the setting) — and reports `conversionPerTick` / `throughput` / `shieldMaxEffective` for the scalar nodes; `zone` answers ownership and COVERAGE side by side (`covered` from the emitter's own predicate, `hullDistance` signed: negative inside the field), which is the pair that comes apart when a field shrinks `:270` |

**`vs permaload <bool>` is the precondition of the entire server tier — and it is ON BY DEFAULT and the TEST's, not the shipped game's.** A headless server has nobody standing near a freshly assembled craft, so without a hold it UNLOADS between probe calls: the craft stays registered while it is not loaded, and every later question about it is asked of something that is not resident. `load-ship` is a one-shot REQUEST for one craft and does not hold it. The hold is a boolean field of the `MinecraftServer` object (`ShipLoadHold`, added by the test mixin `MixinMinecraftServerShipLoadHold`, default `true`), read at the substrate's load decision by the test mixin `MixinShipLoadingHold` OR-ed with the player's own `permanentlyLoaded` setting — so it is created with the server and dies with it, a second server in one JVM starts from the default again, **the VS config is never written**, and a released jar carries no switch. The verb reaches `ShipLoadHold.set` by name (`TestProbeCommand.java:685-697`) and answers `{"ok":false,"reason":"no test-side ship load hold: …"}` when the test classes are absent; `permaload false` is for a scenario whose SUBJECT is an unloaded ship, which turns it off for itself; the shared VS client base does not reset it between scenarios (`AbstractSharedVsClientTest.java:38-47`). A VS ship does become loaded on a headless server once the hold is on `[V, 2026-08-22]`.

**And its opposite is NOT a verb, because it does not need to be** `[V, 2026-08-22]`. There is no
`unload-ships`: the substrate's own loading controller queues an unload every tick for any ship with
no player inside its unload distance (`WorldShipLoadingController.determineLoadAndUnload`), and
`permanentlyLoaded` is the single override. So releasing the hold IS the unload, deterministically,
and waiting for one is not waiting on chance. One was written and then removed the same hour: with
the hold on, the ship reloads before the queued unload lands; with it off, the substrate has already
unloaded before a probe round-trip can ask. There is no window in which such a verb demonstrably does
anything, so there is no way to pin it — and an unpinnable probe is worse than none. If this comes up
again, the answer is `permaload false` plus a poll.


`fixture` second-level types (`:7211`+): `rocket [simple|invalid-no-engine|invalid-no-fuel-tank|invalid-no-seat|invalid-no-guidance|with-cargo|with-fluid-cargo|with-nuclear-stack|with-nuclear-misplaced|with-mining-drill]`;
`machine <cutting|blackhole-gen|…>` where cutting sub-types = `rolling-machine, lathe, precision-assembler, electrolyser, chemical-reactor, crystallizer, arc-furnace, centrifuge, precision-laser-etcher`;
`multiblock <beacon|observatory|railgun|gravity-controller|planet-analyser|space-elevator|microwave-receiver|solar-array|plate-press|…>` (unrecognised → generic-from-structure builder `:7534`).

## Mechanics
- **MECH-ART-01 — Conditional install gate.** `registerIfTestMode` installs the command **iff**
  `Boolean.getBoolean("stellurgy.tests") || Boolean.getBoolean("forge.test.server")` (or
  `forge.test.client`); else no-op. Every server start builds a NEW command instance, so its fixtures
  (recorder, canceller, fake player, tickets, parked generator / weights / seal lists) are that server's. On
  install it registers the command, calls `rocketEvents.ensureRegistered()`, attaches the test event recorder
  of that server (`attachTestEventRecorder` → `ServerEventRecorder.attach`, by class name — a no-op when the
  test source set is absent) and boots the harness bridge. `TestProbeCommandRegistration.java:48-60`
- **MECH-ART-02 — Verb → handler dispatch.** `execute` maps `args[0]` to one of ~50 handlers; missing token →
  usage error; unknown → error blob; every handler runs inside the RuntimeException catch. `TestProbeCommand.java:75`
- **MECH-ART-03 — JSON envelope emission.** All output is one `TextComponentString` line, `{"ok":…}` or
  `{"error":…}`, strings via the minimal `escapeJson`. `:9631`,`:9683`
- **MECH-ART-04 — NBT round-trip oracle.** `docking-port nbt-roundtrip` / `entity capsule-nbt-roundtrip` /
  `entity rocket-nbt-roundtrip` write real NBT then decode into a peer, reporting `has<Key>Key` + peer field
  values — pins C1 without a world save. `:13954`
- **MECH-ART-05 — Packet round-trip oracle.** `docking-port packet-roundtrip <packetId>` drives
  `writeDataToNetwork`→`readDataFromNetwork` (id 0=myId, 1=targetId), reporting byte count + decoded id. `:13980`
- **MECH-ART-06 — Rocket-event recorder.** A bus listener owned by the command instance (so by that server;
  registered once, unregistered when its overworld unloads) counts the six
  `RocketEvent` types and pins `last<Event>EntityId`/`Dim`; surfaced by `rocket event-counts[-full]`/`event-payloads`. `TestProbeCommand.java:23124-23126,7611-7634`
- **MECH-ART-07 — Prelaunch-cancel probe.** `arm-prelaunch-cancel` registers a listener that cancels
  `RocketPreLaunchEvent` and zeroes its two counters; `disarm` unregisters; tests MUST disarm in `@After`. `:772`
- **MECH-ART-08 — Deterministic tick control.** `server wait <dim> <ticks>` blocks on `getTotalWorldTime`
  advancing (wall-budget guarded); `chunk forceload` holds a `ForgeChunkManager` ticket so the natural tick
  loop keeps driving entity/tile updates in a player-less harness. `:13742`,`:13561`
- **MECH-ART-09 — Headless fake player.** `player ensure-fake` builds a bare `EntityPlayerMP` (deliberately not
  a Forge `FakePlayer`, so advancement grants pass); `FakePlayerTicker` posts one `LivingUpdateEvent`/tick while
  `tick-living` budget remains. `:13804`,`:13811`
- **MECH-ART-10 — In-world fixture builder.** `fixture …` assembles a full rocket/multiblock/machine structure
  from registry blocks in one command (chunk-preloaded), returning coordinates + scan outcome, replacing 40+
  `place` calls. `:7192`
- **MECH-ART-11 — Reflective state mutation.** `rocket set-state k=v…`, `docking-port set-ids`, `config set`,
  (and `reflectInt`) reach private fields reflectively to set up or read state no production API exposes
  server-side. (`event transitions` reads `planetEvents.pendingTransitions()` instead.) `TestProbeCommand.java:22439`

## Invariants
- **INV-ART-01 [V]** Command is installed only under the two system-property flags; unset ⇒ never registered,
  never visible in gameplay. `TestProbeCommandRegistration.java:34`
- **INV-ART-02 [V]** `getRequiredPermissionLevel()==4` — op/server-console only. `TestProbeCommand.java:69`
- **INV-ART-03 [V]** Every code path replies with exactly one line that is either `{"ok":true,…}`/a `jsonMap`
  object or `{"error":…}`; an uncaught `RuntimeException` is converted to an `{"error":…}` line, not a crash. `:226`
- **INV-ART-04 [V]** `escapeJson` escapes only `\ " \n \r`; a value containing a control char other than
  `\n`/`\r` (e.g. a tab) yields technically-invalid JSON — parseability relies on inputs being tame. `:9683`
- **INV-ART-05 [V]** Round-trip verbs use the production `writeToNBT`/`writeDataToNetwork`, so a break in the
  real C1/C2 serializer shows up in the probe output (oracle property). `:13966`,`:13993`
- **INV-ART-06 [V]** Invalid/absent dim id is the sentinel `Integer.MIN_VALUE`; handlers reject it before
  touching a world. `:255`,`:13376`
- **INV-ART-07 [V]** `RocketEventRecorder` counters are **monotonic for the life of their server** (they
  are fields of that server's command instance, not process-global — a second server in the JVM
  starts at zero) — there is no reset verb; only the prelaunch-cancel pair is zeroed on `arm`.
  Cross-scenario tests on one shared server must still snapshot deltas. `TestProbeCommand.java:23124,7645-7648`
- **INV-ART-08 [V]** `server wait` is bounded: `ticks∈(0,6000]` and a wall-clock budget (≤30 s) breaks the
  loop so a stalled server cannot hang the harness. `:13746`,`:13762`
- **INV-ART-09 [A]** No verb writes Stellurgy gameplay NBT/registry/config of its own; persistence effects are always
  routed through the owning subsystem's production code. (Inferred from full handler read; not test-pinned.)
- **INV-ART-10 [T]** Every harness child is launched in a MODE (`-Dforge.test.mode=e2e|mechanics`), and a
  harness server child with none does not start (`E2EModeGate#launchedMode`). Every probe verb has a kind in
  `ProbeVerbKind` — READ, BUILD, ARRANGE, TRIGGER (calls the production entry a player, a tick or a packet
  reaches), DECIDE (writes a decision's outcome), STATIC_CALL (an `invoke-static` admitted only on a named
  instrument — `E2EInstrument` on an e2e server, `MechanicsInstrument` on a mechanics one), and the
  e2e-only WALK / START_ITEM — matched on
  its leading one to three words; a verb with no row is UNCLASSIFIED and refused in BOTH modes. Every command
  the harness bridge carries is sent in a ROLE (`CommandRole`: `read` admits READ and a named instrument,
  `arrange` admits ARRANGE / BUILD / DECIDE and the e2e's walk and start item, `act` admits TRIGGER; a SPLIT row
  whose later word picks between two forms admits either), carried in the bridge sender's name after a slash;
  in either mode a bridge command with no role, or of a kind its role does not admit, is refused at the call
  (`E2EModeGate#roleRefusalOf`, kinds `NO_ROLE`, `ROLE`) before the mode's own judgement, and on a mechanics
  server so is a bridge command whose form has no kind (`E2EModeGate#rootKind`, kind `UNCLASSIFIED`). A command
  that is not a probe verb has exactly ONE kind, judged on its arguments where they choose between a read and a
  write: `time query …` is READ and `time set|add …` ARRANGE; `gamerule` with no word or a rule's name is READ
  and with a value ARRANGE; the mod's own tree (`stellurgy`, aliases `ar` / `advrocketry`) is resolved word by
  word to the leaf that will run, as Forge's tree resolves it, and judged by that leaf's row
  (`E2EModeGate#modLeafKind`) — a tree given no further word and the help tree are READ, and a word no tree
  knows, like a leaf with no row, is `UNCLASSIFIED`. An e2e server
  admits READ, BUILD (judged further by place) and the named exceptions. On a MECHANICS server the gate
  refuses at the call an unclassified verb, a static call (`invoke-static`) on anything but a row of
  `MechanicsInstrument`, and
  tile, entity or item NBT written by command (`blockdata`, `entitydata`, a `{` in `give` / `summon` / `fill` /
  `clear` / `replaceitem`); a typed `arrange …` verb sets such state through production's own setter instead
  (`TestProbeCommand#handleTypedArrangement`). Everything else is admitted and tallied per server
  (`E2EModeGate#mechanicsRefusalOf`, `E2EModeGate.Tally`). The harness's client bridge refuses, in the same
  mode, a static chain, a static field read and a static call on no row of its mechanics table.
  `DismountWindowInput` supplies scenario-owned foreign input staging; its permitted bridge entry
  points are the `MechanicsInstrument` ARMING rows, sent through read. They change only the scenario's
  test state. The separately declared BEHAVIOUR mixin applies the selected engine operation once
  after the selected mount's real active window
  step; it does not invoke the window's end decision. The native scenario can therefore observe
  death followed by world removal without racing a command round trip against the short window.
  This staging is excluded from e2e children and does not establish the explosion frontend's wiring.
  `GravitySampleWindow` records the named body's actual gravity reads, including both sampling
  points, source hosts, completeness and the real substrate pose. Its bridge entry points only
  open/close test-owned state. The BEHAVIOUR input can withhold one named craft's identity or pose only
  during that body's read in the original world; the actual craft and registered emitters remain
  present. It stops at the declared sample count and is absent from e2e children. This observes
  field resolution and recovery, not generalised host admission or locomotion.
  `WorldBodyMoveWindow` observes a named body's actual WORLD-framed move: requested and resolved
  body displacement, WORLD bounds/position, native body clock and actual chunk/block callback
  snapshots. `WorldBodyMoveHistory.capture` opens a finite window, waits for its addressed completion
  record and closes it in finally; it does not move the body or select its frame. This catches
  temporary wrong callback coordinates that a return-only observation misses. `WorldGravityDevice`
  is the shared mechanics arrangement for a real formed, powered WORLD device; field settings go
  through its GUI server handler and the ramp through its actual tile updates. Neither instrument
  proves player input, camera orientation or the radial walking path.
  `VehicleCorrectionChunkGap.cycleController` arms controlled passenger packets at the next
  client tick return: a same-driver refresh, no passengers, then the same local driver. Each is decoded through the real
  packet codec and dispatched through its handler; neither carries a new deck handoff. Its record
  checks the actual intermediate loss, final controller identity and unchanged correction-clock
  count, including completion immediately after loss and before return. It observes completion
  publication without ending the request itself. This isolates the
  client receiver's control-presence boundary; it does not prove the server's passenger sender.
  `PendingMountSeedWindow` retains an actual mount-handoff packet and unloads real client field
  chunks before production consumes it. After observing the actual pending-field-data publication,
  its BEHAVIOUR tick input sends a refresh, loss, return and the retained original packet. The seed
  publisher is observed for the original body and request order, including the loss boundary before
  return. The shared stateless `PassengerPacketInput` decodes the controlled metadata for this and
  the correction scenario. This instrumentation does not install or finish a seed itself.
  `VehicleCorrectionChunkGap.openWithMissingPose` stages a real client manager unload before
  delivering the retained correction. It waits for the physics object to disappear, then samples
  WORLD displacement while no transform exists. `restorePoseAfterFloorData` arms a real load once
  both retained floor chunks are present. The world/S measurement frame is explicit in each record;
  no transform or coverage query is overridden. This controls the client lifecycle, not the server
  sender's unload/reload decision.
  `MountControlIntervalWindow` stages an armed server passenger loss/return at a real body-update
  entry, after observing the body's first actual handoff declaration. Its independent update-return
  observer records the latest declaration even when no new packet was constructed. It next sends
  an actual unchanged-controller passenger refresh to distinguish a new interval from a resend.
  The window records actual controller identity and world-clock boundaries; it never allocates or
  resets the production request counter. Its bridge factories are ARMING; the engine inputs live in
  the separately declared `MixinServerMountControlCycleInput` BEHAVIOUR mixin.
  `VehicleForeignResultWindow.openAfterAcceptedMoves` arms a real server result write after the
  requested number of actual accepted S moves. The original next packet is untouched. The
  BEHAVIOUR input runs after thread handoff at a distinct controller-check instruction before
  movement decoding; caller RETURN observes completion even after a cancelled handler. It records
  actual before/written/after S coordinates, immutable claim X and vanilla acceptance. The caller
  supplies the nonzero X offset explicitly in blocks. This isolates stale movement across a result
  write; it does not forge a large claim or bypass vanilla collision checks.
  Its flight-state input runs at the next live step's entry, using vanilla's elytra-flight setter
  before the window reads that state. It neither calls the refusal nor changes the intent.
  `ShoveArming.openWithWorldDeclaration` stages a hostile movement header together with its wild
  step. `MixinClientShoveDeclaration` substitutes WORLD after production has stamped the packet
  and before NetworkManager queues it. This is BEHAVIOUR, excluded from e2e children; the server's
  acceptance and ownership decisions are untouched. `MovementExchangeWindow` correlates the wire
  metadata with the immediate server receipt, including actual episode and accepted declaration,
  so a later correct packet cannot conceal a rejected packet's ownership effect.
  `ClientChunkArrivalHold` delays the actual incoming chunk packets of a scenario-selected region
  after vanilla's client-thread handoff, while its ship object can load. The factory and release
  change only owned test state; the separately classified BEHAVIOUR mixin defers application, and
  the ship-manager tick applies released packets through the original handler. This stages absent
  field data, without changing production's coverage query or refusal decision. It is excluded
  from e2e children.
  `MechanicsModeRefusesAtTheCallTest#aMechanicsPairRefusesStaticCallsAndTagWritesAtTheCallAndAnswersItsArrangements`
  [V] In either mode a command the gate admitted at `HIGHEST` (`E2EModeGate.java:244`) is judged again at
  `LOWEST`, cancelled events included (`E2EModeGate.java:274`), on the command the handler resolved before the
  event and the argument array as it will run — a listener between the two that wrote into that array (the
  handler runs it as is) is refused there, the refusal object carrying `judgedAsItWillRun:true`; an admitted
  command's console verdict is printed at `LOWEST`. A test-source subscriber never takes the array
  (`getParameters`), which the build refuses, so none can write it after that last word.

## State & persistence — asserted, not owned
This subsystem owns **no** NBT key. It drives/asserts keys owned elsewhere (C1); they must appear here for
coverage. Docking-port keys `myId`/`targetId` (`TileDockingPort`, driven by `set-ids`/round-trips `:13974`);
capsule keys `dstDimid`,`srcDimid`,`dstLoc`,`srcLoc`,`motionDir` (`EntityElevatorCapsule`, via
`entity capsule-*` `:10536`); satellite keys `satId`,`satelliteId`,`satelliteName`,`dimId`,`posList`
(`SatelliteRegistry`/changer sats, via `satellite …` `:2311`). Test fixture state (`rocketEvents`' counters,
`chunkTickets`, `fakePlayer`, the parked generator / weight engine / seal lists) is held by the command
INSTANCE — memory of one server, gone with it — and is not static (`TestProbeCommand.java:2710-2725,22660,23099-23124`).

## Integration seams
- **Packets (C2):** `docking-port packet-roundtrip` exercises `TileDockingPort.writeDataToNetwork`/
  `readDataFromNetwork` (packet id 0=myId, 1=targetId). `:13993`
- **Events (C5):** subscribes `RocketEventRecorder` (six `RocketEvent` subtypes) and `FakePlayerTicker`
  (`ServerTickEvent`) to `MinecraftForge.EVENT_BUS`; reads the planet handler's tick count and pending-transition
  count through `ServerState.planetEvents`. `TestProbeCommand.java:23106,22553,22641`
- **Registry (C3):** `registry summary`, `item check`, `enchant check` read Forge registries read-only. `:233`
- **Chunk loading:** holds `ForgeChunkManager` tickets (Stellurgy namespace) — piggybacks on Stellurgy's existing
  `LoadingCallback`. `:13561`
- **Class-presence probe:** `event handlers` uses a classloader resource lookup to confirm client-only
  `RocketEventHandler` is shipped without loading it server-side (avoids `NoClassDefFoundError`). `:13477`

## Config surface
`config get <flag>` / `config set <flag> <value>` reflectively read/write `StellurgyConfiguration` fields (C4), for
keys in `CONFIG_WHITELIST` only. The verb itself is gated by MECH-ART-01, so the whole probe surface is fully
disabled outside test mode; no gameplay config flag gates it. `:4867`

A whitelisted key is also how a test states a tuned threshold WITHOUT restating it: the life-support e2e reads
`lifeSupportMaxPartialO2` to assert that oxygen stops exactly there, so retuning the band moves the test's
expectation with it instead of turning the test red.

## Planet generation verbs

The `space` verb group as a whole is **not** enumerated above; these
rows cover only the planet-generation verbs. They exist because the questions they
answer are impossible to write down as literals: which cell holds an unrealized landable body depends
on the seed, and what that body IS depends on a derivation nobody has run yet.

| sub-verb | args | drives / observes |
|---|---|---|
| `gen-install` | `<density> <minSpacing> [seed]` | installs a `ClusteredGalaxyGenerator` (built over the server's own report-once latch, `serverDimensions().reports()`) on the SAVE's `UniverseRegistry` and binds a seed (default: the registry's world seed); the generator and seed it replaced are parked on the probe command until `gen-reset`. A world with no `<galaxyGen>` runs authored-anchors-only, so without this a procedural-generation test measures an empty universe. **Per-server, not JVM-global**: the generator is an instance field of that server's registry and the park is the command's, so a second server never sees it; a shared-server class still MUST pair it with `gen-reset` because the next CLASS on the same server would. `TestProbeCommand.java:6091-6115` |
| `gen-empty` | — | installs `EmptyGalaxyGenerator` (`UniverseRegistry#detachGenerator`) — the void a pack's `<galaxyGen procedural="false"/>` has — parking what was in force exactly as `gen-install` does, so `gen-reset` restores it; replies `{"ok":true,"generator":"EmptyGalaxyGenerator"}`. For a scenario whose count of bodies or clouds must be its own: a save's own sky is procedural, so `gen-reset` alone does not leave an empty one. |
| `gen-reset` | — | puts back the generator and seed the save had before the FIRST `gen-install` or `gen-empty`, and replies `{"ok":true,"restored":<bool>}` — `restored:false` means nothing was installed (a reset with nothing to restore is a value, not an error). `TestProbeCommand.java:6116-6126` |
| `find-procedural` | `<radius>` | the first cell in a box holding a body a ship could land on that has **no dimension yet** — the precondition of every realization test |
| `derived` | `<sx> <sy> <sz>` | what the DERIVATION says about that body, without realizing anything: the answer a telescope gives from across the system. Its purpose is to be compared against the realized world, so neither side is a literal the test wrote itself |
| `planet knowledge` | `<standingDim> <targetDim>` | what a TIER-1 pad standing on one world may be aimed at, asked of the production gate: a real rocket in the standing world answers `IPlanetDefiner.isPlanetKnown`. Reports `known` beside its two halves, `global` (the pack's authored floor) and `local` (what this body has learned), so a red test says WHICH source moved |
| `telescope crystal` | `<dim> <x> <y> <z> [namedDim]` | (existing verb, extended) puts a blank crystal in the machine, or - with `namedDim` - one holding exactly one address that NAMES that world. The extension exists because a survey teaches the world it is made from as it goes, so a crystal filled by sweeping here holds only what this world already knows: a test of the deposit needs an address no survey could have taught |
| `telescope starter` | `<dim>` | what a brand-new crystal knows, through production's own `ItemMemoryCrystal.ensureSeeded` (the navigation computer's insert path) on a fresh stack in that world; answers `addresses` and `crystalDims`. Needs no observatory - it is the baseline a survey is compared against |
| `telescope info` | `<dim> <x> <y> <z>` | (existing verb, extended) now also reports `crystalDims` - WHICH worlds the crystal in the machine names, read without touching anything. A test that had to call `deposit` to learn them would have performed the very act it was trying to observe |
| `telescope deposit` | `<dim> <x> <y> <z>` | presses the Deposit path on that observatory: the crystal in the machine is read into the KNOWN-SET OF THAT WORLD. Reports `landed`, `total` and the `dims` themselves - a test that could only read a count would have to guess which worlds a pad there may now aim at |
| `find-moon` | `<radius> [giant]` | the first cell in a box whose family holds a MOON, reported by `moonVariant` + `parentVariant` — the identity `realize` takes, so a test can mint a chosen member of a family instead of whatever the cell offers first. With the literal `giant` only a GAS GIANT parent is accepted: that kind is never a descent target, so "the parent has no world yet" is permanent for its moons rather than an ordering accident |
| `realize` | `<sx> <sy> <sz> [variant]` | mints the dimension for that body through the production `PlanetRealizer` and reports the world's own properties + whether the body is now a descent target. **`variant` names WHICH body of the cell** — a cell holds a planet and the moons sharing its address; `0` (the default) is the planet, and a test that wants a moon must say so, exactly as a descent does. Also reports **`moon`** and **`parent`**: a moon realized before its parent would be written down as a plain planet at the parent's own orbit, and without those two fields the probe would answer `ok` for a world that is wrong in the one way that matters |

## Ship flight model verbs

| sub-verb | args | drives / observes |
|---|---|---|
| `vs flight-model` | `<dim> <afcX> <afcY> <afcZ>` | READS the flight model the flight computer at that block address holds: `found` (a computer is there), `model` (`null` before its first survey or off a ship) with `mass{structuralKg,contentKg,crewKg,totalKg}`, `gravity` m/s², `twrLIVE`/`twrDESIGN` (+ `…Infinite`), `canHoverLIVE/DESIGN`, and `directions.<DIR>.{design,live}.{sustained,burst,sustainedAccel,burstAccel,burstSeconds(+Infinite)}`; plus the live `saturated` and `wheelFill`. An infinite figure is `null` with its flag, because JSON has no infinity. Keyed on an address, which names one tile. |

**Stale by construction**: the rates quoted in the `vs` row above (the slew at "the
observed 2 rad/s", 21 blocks flown aboard) were measured under the flat 40 blocks/s² / 4 rad/s²
authority of the old model; a craft gets what its actuators give.

## Launch gate, planetDefs authoring and telescope photometry verbs

Every row below is READ-ONLY except `telescope whole-system`, which presses a machine button the way a
GUI click does. Names are code symbols in `TestProbeCommand`; no line numbers (they move).

| verb | args | drives / observes |
|---|---|---|
| `config set rocketThrustMultiplier` | `<value>` | whitelist entry added. `StatsRocket.getThrust` reads it on every call, so a runtime flip reaches the next launch — the launch-gate tests drive one craft across the threshold by the multiplier alone |
| `config set telescopeResolveMarginMagnitudes` | `<value>` | whitelist entry added. Read at every detection; a test states the shipped margin instead of inheriting an earlier scenario's, and can take it to zero |
| `space gen-config` | — | the generator the save's `UniverseRegistry` has in force (simple class name) and, for a procedural one, the `GalaxyGenConfig` it was BUILT from — scalars, `starTypes`, `galaxyTypes`, `reservedGalaxies` — read off the generator, past `populate`, not off the pack's staging field. `config:null` for a generator that carries none (authored-only), as a value |
| `space anchor` | `<starId>` | the galactic anchor the registry holds as DECLARED for a star: `declared`, `galaxy` (`home` or `gx,gy,gz`), `local`. `declared:false` for a star that declared none — it then has a fallback coordinate, not a declaration. Both forms carry `cell`: the absolute cell the registry PLACED the star at (`coordForSystem`), declared or fallback, `null` with no placement — what `space cell-info` is then asked about |
| `planet authored` | `<dim>` | STRICT lookup (an unknown id answers `found:false`, unlike `planet info`, which describes the overworld): the fields the XML loader DECIDES — `parent` and `children` (both halves of the link), clamped atmosphere and gravity, `terrainSource`, `terrainWorldType`, `usesCustomWorldInfo`, `laserDrillOres[{item,meta,count}]` as resolved stacks |
| `planet named` | `<name>` | every REGISTERED dim whose body carries exactly this name — a list, never "the first" — so a body whose id the allocator chose can be found by what the pack stated |
| `planet orbit-line` | `<dim>` | READS a world's atmosphere↔orbit line as production reads it (`DimensionManager.orbitLineOf`, STRICT lookup): `line` (world Y; `null` for a world with no radius and no stated line), `stated` (whether the planet file's `<orbitHeight>` is set), `radius`, `loaded`, and `entryCeiling` — the line capped below the physics clamp, the number a ship's takeoff actually fires above (`null` when there is no line or the world is not loaded). A second argument is refused: stating is the verb below |
| `planet state-orbit-line` | `<dim> <blocks>\|unset` | STATES the planet file's `<orbitHeight>` for that world (`unset` clears it), then answers as `planet orbit-line` — the arrangement a mechanics test uses for a low line, since the config key that did that is gone. A setter: a shared-server scenario that states one clears it. A separate verb so a read and a write differ by name |
| `oredict get` | `<name>` | Forge's ore dictionary through the NON-creating lookup (`getOres(name,false)` — the plain overload reserves the name by being asked): `exists`, `entries`, and `first` {item, meta, count}; the count is reported because handed-out stacks are the dictionary's own prototypes. Not in the tab-completion list |
| `oredict empty` | — | every name reserved but holding no stack — what a pack can reference that resolves to nothing |
| `star get` | `<starId>` | also reports `planetBodies[{dim,name}]` — the BODY the star holds under each id. The star keys its bodies by id, so it can hold a different body under an id than the dimension registry does (C29 DIMID-1); `planetDims` alone cannot show that |
| `telescope system` | `<sx> <sy> <sz> [name] [retinue] [size] [temperature]` | (existing verb, extended) `retinue` asks the generator in force to derive that many worlds around the minted star (only under a deriving generator; the reply's `retinue` is what was ASKED); `size` (Suns) and `temperature` (hundredths of Sol) set the star's bulk, and the reply now carries `size`, `temperature`, `retinue` — what its brightness is made of |
| `telescope whole-system` | `<dim> <x> <y> <z> <true\|false>` | the operator's choice of following a detection to its bodies, PRESSED through the machine's own `useNetworkData` with the toggle's packet id (read off the tile by the constant's name) as a `FakePlayer`; pressed only when the current choice differs. Replies `wholeSystem` as the machine reports it after, and `pressed` |
| `telescope entries` | `<dim> <x> <y> <z> <sx> <sy> <sz>` | what the crystal holds about ONE system: `bodies` (distinct records the system's bodies make, by production's `TelescopeScan.entryFor(..).identityKey()`), `held` (how many of those the crystal has), `atAnchor` (the bare-address record `entryForSystem` writes), `beyondAddress`, `namedDims`, and `foreign`/`foreignCells` (other records the registry attributes to this system). Bodies made out ⇒ `held == bodies`; address alone ⇒ `atAnchor` with `beyondAddress == 0`. `ok:false` + `reason` when no system owns the cell or no crystal is present |
| `telescope sees` | `<dim> <x> <y> <z> <sx> <sy> <sz>` | production's photometry (`TelescopeScan.detect` asked with no aperture) for every system that look holds, FROM this observatory: `anchor`, `apparentMagnitude` (dust included; non-finite ⇒ `null`), `distanceLy`, `extinction`; beside them the configured `limit`, `resolveLimit` and `obscuredAt`. It does NOT say what registers — that comparison is the survey's decision, and a caller wanting it runs the survey |

## Test coverage
This file **is** the test-support layer; it is exercised transitively by `src/test/` scenario suites
(subsystem `test-suite-map`) rather than by unit tests of its own. Round-trip verbs (MECH-ART-04/05) act as
in-harness assertions of the C1/C2 contracts.

## Failure modes & edge cases
- Reflective coupling to private field names (`destinationDimId`, `myIdStr`,
  `targetIdStr`, `set-state` keys) — a rename in the owning class silently degrades the probe
  to `Integer.MIN_VALUE` / an `{"error":…}` blob instead of failing loudly. `:9621`,`:13924`
- `RocketEventRecorder` counters are never reset within a server (INV-ART-07); a test that
  reads absolute `event-counts` (rather than a delta) on a shared server can see counts leaked from a prior scenario
  (they do not leak across SERVERS). `TestProbeCommand.java:23124`
- `escapeJson` is not a complete JSON string escaper (no `\t`/`\b`/`\f`/`\u00xx`);
  a probe echoing arbitrary text (e.g. a mod block-id or exception message containing a tab/control char)
  emits invalid JSON that the harness parser may reject. `:9683`
- The `getUsage` string (`:65`) lists ~20 verbs but ~50 are registered (missing
  `assembler`, `satellite-builder`, `config`, `star`, `entity`, `player`, `mission`, `docking-port`, …) —
  stale help text; cosmetic, test-only.

## Open questions
- Exact success-field schema of the largest handlers (`rocket`, `player`, `infra`, `satellite`) was mapped at
  the sub-verb level, not field-by-field for every branch; individual response keys beyond those cited were not
  each read.
- Whether any scenario relies on absolute (not delta) `event-counts` — would turn the INV-ART-07 hazard from a
  latent one into a real cross-test flake; not verified against `src/test/`.
