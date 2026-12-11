# rocket-entity — Classic flight

Parent: [00-overview.md](./00-overview.md). Covers the default `CLASSIC_LAUNCH`
state machine in `EntityRocket` plus `TileGuidanceComputer`. Free-flight is a
separate branch that short-circuits everything here — see [free-flight.md](./free-flight.md).

State lives in three places: replicated `DataParameter`s (`INFLIGHT`, `INORBIT`,
`INSPACEFLIGHT`, `RCS_MODE`, `LAUNCH_COUNTER`, four fuel levels), plain server
fields mirrored into them, and NBT. `setInFlight/setInOrbit` write both the field
and the datamanager (`EntityRocket.java:853`, `:1244`).

## Mechanics

### MECH-RKT-01 — Launch countdown, gating & abort
`prepareLaunch()` is the single entry (Space key → `PacketType.LAUNCH`, or a
monitoring station). If a countdown is already running it aborts (sets
`LAUNCH_COUNTER=-1`, sends `ABORTLAUNCH`) `EntityRocket.java:2555`. Otherwise it
posts `RocketPreLaunchEvent`; if not cancelled, sets `LAUNCH_COUNTER=200`
`:2596`. `onUpdate` counts down and calls `launch()` at 0 `:1928`. `launch()`
(server only, `:2642`) recalculates stats, applies the optional mass / parts-wear
gates (worn seat refuses a crewed launch, wear failure probability can block or
explode the rocket, worn tanks leak fuel `:2673`–`:2713`), resolves the
destination through the guidance computer, and rejects with `setError` if the
target is unreachable `:2723`.

The TWR refusal (`error.rocket.tooHeavy`) calls `stats.canLaunch(g)` with the CURRENT
dimension's `gravitationalMultiplier` (`EntityRocket.java:2845-2849`, C10 STAT-26/29). A no-arg `canLaunch()` would divide by the weight
alone and give the same verdict on every world. After it, the launch runs the ascent forecast
(`EntityRocket#forecastMissionAscent` → `StatsRocket#forecastAscent`, C10 STAT-34) from where the rocket
stands to this flight's orbit height; a craft that would not reach it is told
`error.rocket.shortOfOrbit` (how high it gets, against the line) and LAUNCHES anyway.

### MECH-RKT-02 — Ascent burn & fuel consumption
While `isInFlight()` and not in the space branch, each server tick: if
`isBurningFuel()` burns the rated thrust for `deltaTime` ticks through `EntityRocket#burnPropellant`
(C10 STAT-33: `F·τ/v_e` kg, into mB by density, a pair split by its mixture ratio, the fraction carried;
nuclear nozzles also spend their cores' fuel, STAT-35), nulling the fluid name when a tank empties;
`isBurningFuel()` needs propellant with an exhaust velocity (STAT-32); accelerates `motionY` by
`stats.getAcceleration(gravMult) * deltaTime` `:2126`. Out of fuel or in orbit,
`motionY` instead decays under gravity (`-StatsRocket.GRAVITY_BLOCKS_PER_TICK_SQUARED·gravMult`, floored at −2)
`:2121`. `deltaTime` = world-time delta since last tick `:1745` (catches up after
lag/unload). `isBurningFuel()` also requires either a forward-moving passenger or
not-yet-in-orbit `:1461`.

### MECH-RKT-03 — Orbit-reached dispatch
`onUpdate` calls `onOrbitReached()` once `posY > stats.orbitHeight` and not already
in orbit `EntityRocket.java:2158`. Dispatch `:2258`: a satellite-chip target loads
the satellite into a hatch then dives (`motionY=-2`, orbit=true); else no-seat →
`reachSpaceUnmanned` (asteroid chip spawns a `MissionOreMining` and kills the
entity, otherwise unpacks satellites and warps to the destination dimension); else
crewed → `reachSpaceManned`. Destination + entry height come from
`getEntryHeight` (`stationClearanceHeight` for the space dim, else `orbit`) `:2284`.
The height a flight
climbs to is `flightOrbitHeight()` — the rocket's own `stats.orbitHeight` when set, else
`getEntryHeight`, which answers the world's transfer line
(`DimensionManager.transferLineOf`) and, for a world with none, the top of the block band, reported
once (`EntityRocket.java:2308-2322`; readers `:1405`, `:2177`).

### MECH-RKT-04 — Descent phase & auto-retro landing detection
`isDescentPhase()` is a stepped altitude/velocity ladder, gated on
`automaticRetroRockets` and `isInOrbit()` `EntityRocket.java:1486`; on the client
every rung is force-true so the engine plume renders. In descent, `motionY` is bled
toward zero (`-motionY/120`) `:2115`. Landing = `(inOrbit || !burningFuel) &&
inFlight && (movedLessThanExpected || asteroid-below-64)`: posts
`RocketLandedEvent`, zeros motion, clears flight/orbit, releases the destination
preload `:2145`. A separate on-load path posts `RocketLandedEvent` after 5 ticks if
the rocket is neither in flight nor orbit `:1747`.

### MECH-RKT-05 — Cross-dimension transfer on orbit
Reaching a different, reachable dimension calls `changeDimension(dim, x, entryY, z)`
`EntityRocket.java:2370`, a custom teleporter that re-writes the entity into the
target world and re-mounts passengers via a `FORCEMOUNT` packet (client race
workaround) `:3294`. A preload `ForgeChunkManager` ticket for the destination is
grabbed on the launch event and auto-released after a timeout or on land/abort
`:1945`. If a rocket in orbit falls below y=0 in the space dim it re-enters its
orbiting planet (or `lastDimensionFrom`), else dies `:2164`.

### MECH-RKT-06 — Interplanetary solar-map navigation
When `getInSpaceFlight()` (legacy manned deep-space mode), `onUpdate` integrates a
separate `SpacePosition` (star-relative), steers by yaw + passenger forward input,
and applies `0.98` drag when idle `EntityRocket.java:1951`–`1972`. Proximity checks
capture the craft into a planet's local frame, then landing on a planet / moon /
station sets `destinationDimId`, calls `reachSpaceManned`, and clears space flight
`:1996`–`2064`. Position syncs to the server via the `SENDSPACEPOS` sub-packet
every 20 ticks `:2085`.

### MECH-RKT-07 — RCS deprecation shim
`toggleRCS()` (via `TOGGLE_RCS`) is now a no-op that only messages the pilot
(`msg.entity.rocket.rcsDeprecated`) — deliberately **not** `setError`, which would
carry launch-abort semantics `EntityRocket.java:435`. The `RCS_MODE` DataParameter,
`rcs_mode`/`rcs_mode_counter` fields and the seat-rotation animation
(`getRCSRotateProgress`) remain for legacy saves and solar-map flight; `rcs_mode`
is force-on whenever `getInSpaceFlight()` `:3002`.

### MECH-RKT-08 — Guidance-computer destination & landing resolution
`TileGuidanceComputer` (single inventory slot) resolves the trip from the inserted
chip. `getDestinationDimId` branches by item: planet-chip → its stored dim;
station-chip → the station's orbiting planet or the space dim; asteroid-chip →
current dim (side-effect: sets `landingPos`); satellite-chip → the satellite's dim;
Linker → its stored dim `TileGuidanceComputer.java:133`. `getLandingLocation`
mirrors that tree to produce coordinates, allocating a station landing pad and
optionally committing it as occupied `:182`, `:226`. `getLaunchSequence` /
`getTransBodyInjection` compute burn time via `PlanetaryTravelHelper` `:270`.
Per-station pad choices persist in `landingLoc` (NBT `stationMapping`).

### MECH-RKT-09 — Infrastructure linking & hand-fueling interact
Right-clicking with a Linker bound to an `IInfrastructure` within range links it
(`linkInfrastructure`, coords tracked in `infrastructureCoords`, re-linked at tick 20)
`EntityRocket.java:1291`, `:1792`. Right-clicking with a fluid item, when
`canBeFueledByHand`, fills the matching fuel type `:1333`. Sneak (or a seatless,
non-linking click) opens the modular GUI; a plain click on a seated rocket mounts
the pilot `:1355`. Opening a stored tile's screen binds that exact container to the rocket and tile
(`EntityRocket.java:3577-3581`). Storage access requires the same live tile in this rocket's current
storage and the player in its world, either aboard or within the existing rocket-screen range
(`EntityRocket.java:3648-3653`). This storage-local reach exception does not follow the player to
another container (util-core INV-HLP-02).

## State & persistence

Owned NBT keys written in `writeNetworkableNBT` / read in `readEntityFromNBT`
(`EntityRocket.java:2998`, `:3082`) — full table in [persistence-wire.md](./persistence-wire.md).
Classic-relevant keys: `orbit`, `flight`, `inSpaceFlight`, `rcs_mode`,
`rcs_mode_cnt`, `motionX/Y/Z`, `destinationDimId`, `lastDimensionFrom`,
`infrastructure` (list of `loc` int[3]), `satallite` [sic], `data` (StorageChunk),
plus `SpacePosition` (`x/y/z`+world/star) and `StatsRocket` keys. `TileGuidanceComputer`
persists `destDimId`, `landingx/y/z`, `stationMapping` (list of `pos` int[3] + `id`).

## Invariants

- **INV-RKT-01 [T][BEH]** A countdown launch fires `launch()` exactly once, at
  `LAUNCH_COUNTER==0`; a repeated `launch()` on an in-flight rocket emits no further launch/refusal
  decision and changes no control state. Pinned by
  `RocketLaunchDepthTest#theCountdownCallsLaunchOnceAtZero` and
  `RocketLaunchDepthTest#launchOnAlreadyInFlightRocketIsNoOp`. The latter exercises reachable and
  unreachable destinations, calibrates the native decision listener on a first call, and compares
  state at the repeated call's synchronous entry and return rather than across two game ticks.
- **INV-RKT-02 [V][SYS]** Fuel burn and downward gravity accrual run server-side only
  (`!world.isRemote`) — the client re-integrates `motionY` cosmetically
  `EntityRocket.java:2112`, `:2193`. FOR: INV-RKT-01.
- **INV-RKT-03 [T][BEH]** An unreachable destination aborts the launch with
  `error.rocket.cannotGetThere` before flight begins. Pinned by
  `RocketLaunchDepthTest#launchWithoutDestinationReportsCannotGetThereError`, reading the native
  return's error key and flight state together; separate witnesses cover the error and staying grounded.
- **INV-RKT-26 [T][BEH]** A satellite flight with no destination — a rocket with a satellite hatch and a
  guidance computer naming no planet, which the destination gate admits — flies: crewed, its destination is
  the world it left, so it climbs to the orbit line, releases its satellites there and holds over that world
  for its pilot as any crewed arrival does; uncrewed, it flies the unmanned way. Before this, a crewed one
  counted down and then did nothing, with no error (`EntityRocket#launch`). Pinned by
  `E1SatelliteFailureOnTheTerminalExpeditionE2ETest#aSatelliteInTheBeltLosesDataAndThenFallsSilentOnHisTerminal` (a survival
  player's own launch). FOR: maintainer 2026-10-26,
  *"Чинить второй шлюз"* — the satellite release a player flies himself.
- **INV-RKT-04 [T][SYS]** `RocketFlightMode.DEFAULT == CLASSIC_LAUNCH`, so a legacy
  save with no `flightMode` key loads onto this path `RocketFlightMode.java:20`;
  pinned by `RocketFlightModeNbtTest` (missing-key → DEFAULT)
  `RocketFlightModeNbtTest.java:29`. Pinned by `RocketFlightModeNbtTest#missingNbtKeyReadsDefault`. FOR: save format: flightMode key.
- **INV-RKT-05 [T][BEH]** `toggleRCS` never mutates `RCS_MODE` or launch state — it only
  sends a deprecation notice; that notice cannot abort a launch. Pinned by
  `RocketLaunchDepthTest#deprecatedRcsPacketOnlyNotifiesDuringCountdown` with both legacy RCS inputs,
  an active countdown, the native packet handler and actual message emission. This server mechanics
  test observes the send, not the client's displayed chat.
- **INV-RKT-06 [V][BEH]** A rocket's climb does not depend on server lag: a stall of n ticks, caught up,
  leaves the rocket where n ordinary ticks would. **VIOLATED TODAY**: the catch-up adds `a·n` to the
  velocity (`EntityRocket.java:2145`) and then moves by the new velocity times n (`:2158`), so it climbs
  ≈ `a·n²` where per-tick steps give ≈ `a·n²/2`, and can step past the altitude it was to stop at
  (`deltaTime` at `:1758`).

## Failure modes & edge cases

- Asteroid landing uses `posY < 64` as ground; combined with the "moved less than
  expected" check `:2143`, a rocket that clips terrain mid-ascent could read as
  landed. Guarded by `isInOrbit() || !burningFuel`.
- `getTransBodyInjection(cur,dst,pos)` dereferences `currentSpaceStation` without a
  null check `TileGuidanceComputer.java:296` — NPE if called with a block pos not
  inside a station.
- Falling below y=0 outside the space dim silently `setDead()`s the rocket (and any
  passenger dismount is implicit) `EntityRocket.java:2191`.

## Integration seams

Events posted: `RocketPreLaunchEvent`, `RocketLaunchEvent`, `RocketReachesOrbitEvent`,
`RocketDeOrbitingEvent`, `RocketLandedEvent` (C5). Sub-packets used:
`LAUNCH`, `ABORTLAUNCH`, `TURNUPDATE`, `SENDSPACEPOS`, `SENDPLANETDATA`,
`ROCKETLANDEVENT`, `FORCEMOUNT`, `DECONSTRUCT`. `PacketBackToRocketGui` (guidance
computer → rocket GUI back-button) is a standalone registered packet
`TileGuidanceComputer.java:72`.

## Config surface

Config: see `C4-config-surface`. Values are `tunable`. Disabling `rocketRequireFuel` makes every fuel gate pass.

## Test coverage

- **INV-RKT-29 [T][BEH]** Manual fuelling classifies the liquid against the
  rocket's installed fuel family, with oxidizer admitted only for a bipropellant
  craft. A liquid registered in multiple families fills the installed family's
  slot and records its identity there; nuclear hydrogen therefore contributes
  its carried mass through `workingFluid`, as it does when station-fuelled.
  An incompatible liquid cannot select an unused family's fluid identity.
  FOR: MECH-RKT-09 and MECH-API-07, actual carried material must be weighed.
  `EntityRocket#canRocketFitFluid`, `EntityRocket#interact`.
  Pinned by `EconomicProbeExpeditionE2ETest#aPlayerManufacturesAndComparesTwoNormallyLaunchedDosimeters`
  through actual bucket transfers.

- **INV-RKT-27 [T][SYS]** The classic ascent forecast counts the same discrete
  powered steps as the flight: fuel is spent before the step's acceleration,
  velocity changes before height, and upward coast continues under local gravity
  after the last powered step. Reaching requires crossing the transfer line;
  merely touching it at the apex is insufficient. For constant acceleration `a`
  over `n` powered ticks from rest, powered displacement is `a*n*(n+1)/2`;
  coast adds the positive terms `v-g`, `v-2g`, etc. Equal physical inputs give
  equal verdicts regardless of the caller. FOR: MECH-RKT-02/03; the forecast
  prices the remaining ascent on the fuel actually carried.
  `util/ClassicAscent#reachesTransferLine`, `api/propulsion/ClassicAscent#run`.
  Pinned by `ClassicAscentTest#constantBurnsReachExactlyTheirDiscreteApex`
  and `ClassicAscentTest#laterAccelerationAndCoastRemainAvailableAfterTheFuelIsSpent`.

- **INV-RKT-28 [T][BEH]** A normally fuelled classic rocket whose powered ascent
  plus coast reaches its world's native transfer line launches without the
  short-orbit warning and actually reaches that line. The forecast spends
  propellant by the rocket equation over the decreasing mass, rather than
  requiring thrust to continue throughout the climb. Weight, destination and
  wear gates remain separate. `EntityRocket#forecastMissionAscent`,
  `EntityRocket#warnIfShortOfOrbit`, `EntityRocket#onUpdate`.
  Pinned by `NuclearEngineRocketAssemblyTest#aNormallyFuelledNuclearCraftReachesTheNativeOrbitLine`
  and both loaded releases in
  `EconomicProbeExpeditionE2ETest#aPlayerManufacturesAndComparesTwoNormallyLaunchedDosimeters`.

- INV-RKT-04 → `RocketFlightModeNbtTest.java:29,47`.
- Launch-gate behaviour (classic reject of `start-free-flight`) →
  `FreeFlightCycleTest.java:167`.
