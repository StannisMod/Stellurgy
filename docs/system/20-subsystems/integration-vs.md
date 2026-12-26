---
id: integration-vs
owns: [integration/vs/]
entrypoints: [VSIntegration#init, VSIntegration#assembleTier2Ship, VSIntegration#crossShip, DeckFrameTick#update, DeckFrameTick#updatePlayer, DeckFrameTick#followShipPoses, DeckHold#onPlayerTick, DeckHold#onShipUsable]
depends-on: [api-public, util-core, mixins-asm-coremod]
depended-by: [weapons, fire-control-sensor, projectile-substrate, shields, structural-damage, hyperdrive, client-render]
contracts: [C8, C9, C11, C18, C19, C23]
confidence: high for the port and the deck mechanics (read in full); the vendored substrate is quoted only where a claim depends on it
---

## Purpose

Stellurgy's **port onto the vendored Valkyrien Skies physics mod**, and the **deck** that rides on it.
Two jobs share one package because they share one frame discipline: (1) the port — the only code
allowed to name an engine type, answering "which ship, where, how fast, how oriented" and performing
the few writes Stellurgy needs (assemble, park, teleport, cut-and-paste a ship between worlds); and
(2) the deck — running a body's own update in the frame of the craft that holds it, so it stands, walks, falls and
rides on a deck that is rolled, inverted or moving. Neither the physics nor the crew rules are
described here — C11, C8 and C9 own the clauses; this doc maps where in the code they are kept.

## Responsibility boundary

The named-hull block survey stays behind the same port: `VSIntegration.visitShipBlocks` delegates
to `VSBridge.visitShipBlocks`, passing immutable Minecraft block positions to its consumer. A false
result means the named hull has no available block survey, rather than a successful empty survey.
Sensor hardware collects its own state through that visitor and never imports a backend ship type.

Assembly's connected-block detector bounds both its traversal and its chunk cache to the supplied
inclusive footprint. Preparing a refusal or spawn search therefore reads the same already loaded
construction region; it does not generate a surrounding terrain halo that can decorate over an
existing hull (`SpatialDetector#SpatialDetector`, `#tryExpanding`) `[V]`.
This is the PORT-1 containment region `[V]` (`VSIntegration.java:41`,
`VSBridge.java:1857`, `TacticalPictures.java:252`).

**Owns**: the port surface and its containment (C11 PORT-1..13); a craft's single identity at assembly
and its durable-id index; the per-ship crossing recipe (cut, paste, re-assemble); the registry watch
that publishes ship events; the crude ship-meets-ship hold; the held-body state and its per-tick
update in the deck's frame (the one mechanism that holds a body); the server-side bound on what a deck client may
claim; the pending deck seeds; the login/crossing deck hold.

**Does NOT own**: the engine (`valkyrienskies/`, ours to edit but described by C11 as the substrate);
the force controller that actually flies a craft (the flight computer tile, `TileAdvancedFlightComputer`, see
MECH-VSI-11); the mixins that hook the entity update, `Entity.move` and the packet handlers (they call into
this package — `mixins-asm-coremod`); the client's deck look and camera (`client-render`); the durable
"aboard" record and the transit/crossing orchestration (`space/` — `ShipAboardTag`, `CrewTransfer`,
`VSShipCrosser`; C18); gravity under the deck (`util/GravityHandler`, which asks `DeckFrameTick#holds`); what a
weapon or shield does with a ship's pose (their own docs).

## Key types

| type | role |
|---|---|
| `VSBridge` | package-private; the ONE class importing engine types (with `VSFlightBackend`); ≈90 static members, all primitives/MC types out |
| `VSIntegration` | public facade over the bridge, no engine type in any signature; also the crossing recipe, the assembly entry, the scans of a shipyard, `init()` |
| `DeckFrameTick` | the deck frame: admission, stay and release, running a held body's own update in the craft's frame, the server player's update/claim/replayed step, pose follow, seeds |
| `DeckBoarding` | the questions around a hold: excluded states, the keep test, the enclosed interior, the pending seed state machine, the deck heading the client steers by, probes |
| `DeckHeld` | per-`Entity` deck state installed by `MixinEntityDeckHeld`; each body owns its movement state and server placement-request order |
| `DeckFollowsItsShip` | server `WorldTickEvent` END handler at `LOWEST`: calls `DeckFrameTick#followShipPoses` after the engine has moved the ships |
| `DeckHold` | login/crossing hold that pins a body and re-asks its client to capture; `Holds` is the per-server registry |
| `DeckMovementBound` | server's per-packet region test for a player a deck holds |
| `ShipLifecycleEvent` (`api/event/`) | the ship lifecycle family `ShipNamed` / `ShipUsable` / `ShipUnnamed` / `ShipDeparted` / `ShipReleased`, posted by the vendored ship manager at the place each transition happens (valkyrienskies) |
| `ShipLocalMove` / `ShipLocalMoveControl` | an experiment hook that resolves ONE entity's `Entity.move` in ship frame; armed only by the test probe |
| `VSFlightBackend` | an `IFlightBackend` that writes velocity setpoints to a ship — **has no caller** (see Failure modes) |

## Mechanics

### The port

**MECH-VSI-01 — Containment: the engine is named here and nowhere else.** `VSBridge` is `final`,
package-private (`VSBridge.java:46`); `VSIntegration` is the public face and carries no engine type — it
has no `org.valkyrienskies` import (`VSIntegration.java:1-10`) and its signatures use `World`, `UUID`,
`String`, `double[]`, `AxisAlignedBB` and `FreeFlightPhysics.Quat`. Only five main-tree files import the
engine: the bridge, `VSFlightBackend`, two mixins and `Stellurgy.java` `[V]`; the scan is by ROLE, with a
control that fails if it finds nobody `[T]` `test/unit/VSBoundaryContainmentTest.java:40`. The old promise
that the bridge loads only when VS is present is **withdrawn** — the substrate is compiled into the jar,
`isAvailable()` was deleted 2026-09-22, and no caller gates on it (`VSBridge.java:37-44`,
`VSIntegration.java:41-49`). Absence of the engine is a broken build that fails at class load, never a
branch. `VSIntegration.init` registers three watchers and the rest is registered from `Stellurgy.java`
(`VSIntegration.java:58-71`, `Stellurgy.java:1623`, `:1652`).

**MECH-VSI-02 — One ship, one identity, enforced by the assembly signature.** A tier-2 craft's engine
uuid IS the durable name its own flight computer carries. `VSIntegration.assembleTier2Ship(world, pasted,
x0, y0, z0)` takes no anchor and no identity (`VSIntegration.java:142-165`): it derives the footprint from
the pasted snapshot, scans it for the `TileAdvancedFlightComputer` (`:198-215`), anchors there, reads the
name, and **refuses with an ERROR log and `null` when no computer is found** — "blocks with no computer are
not a craft". Then (`:221-279`): a name already held by a LIVE ship means a duplicated computer, so it is
**re-minted** (`:235-244`); a missing name refuses (`:267-276`). The bridge in turn refuses a null name
(`VSBridge.java:86-92`), adopts the craft's own **blockless remnant** (the registry entry a crossing's cut
leaves behind) and keeps the identity (`VSBridge#adoptOwnRemnant`), but if a LIVE ship holds the name the
**assembly is refused** with a loud ERROR — a fresh uuid would give one craft two ids
(`VSBridge#assembleTier2Ship`). The record is created under the name itself, so its uuid IS the name; the
spawn is queued and drains on the engine's own world tick, so it lands next tick or is dropped, not retried
(`valkyrienskies/.../WorldServerShipManager.java:183-187`, `:399`). `[V]` C11 PORT-13.

**MECH-VSI-03 — RETIRED 2026-10-18.** It described a durable-id INDEX beside the record, answered from the
flight computer on a miss. The record's uuid is the durable name (PORT-13), so there is nothing to index:
"is this craft in this world" is `VSIntegration#registeredShipUuid`, a registry lookup by id, which answers
the id back or `null`.

**MECH-VSI-04 — Three ways to name a ship, with different liveness.** (a) By **id** — the engine uuid as a
string; `physoById` walks LOADED ships (`VSBridge.java:1416`); every `…For` frame operation, the velocity
read and the stay region use it, and answer `null` when that ship is not loaded on this side. (b) By
**block** — `shipIdOfBlock`, the one entry point (C11 PORT-16), asks the registry record
(`VSBridge#shipIdOfBlock`) and answers for unloaded ships too; it catches nothing, so the
substrate's own invariant failures reach the caller instead of reading as "no ship".
(c) By **containment** — `shipIdsAt` returns EVERY loaded ship whose world box grown by `ABOARD_MARGIN`
(1.0) contains the point (`VSBridge.java:1476`, `:1776`); the entity-keyed conversions (`toShipFrame`…) take the FIRST
such box (`:1344-1359`) and exist only for first contact. A **nearest-ship** lookup with no distance bound
remains private to the bridge (`VSBridge.java:919`, its NOTE `:909-918` records two failed attempts at bounding it) and
still backs the facade's positional forms (see Failure modes). `[V]` C11 PORT-7.

**MECH-VSI-05 — Frame conversion, attitude and velocity reads.** Point and direction conversions in both
directions exist keyed by entity and keyed by ship id (`VSBridge.java:1362-1407`, `:1513-1600`), plus a
**render** transform (`renderToWorldFrameFor`, `:1563`), meaningful on the client only. Attitude is read by
block (`:247`), by id (`:1530`) and by containment (`:1822`); the facade interpolates previous→current tick
by slerp for a camera (`VSIntegration.java:1041-1055`).

`loadedShipWorldBoundsIfAvailable` distinguishes a successful candidate snapshot, including an empty
one, from an unavailable backend read. The legacy map entry point preserves its signature and reports
the empty degradation; it does not establish an empty world. Failed reads discard partial results and
report once per cause per world through the same world-owned diagnostic filter as motion reads.
`VSBridge.loadedShipWorldBoundsIfAvailable`, `VSIntegration.loadedShipWorldBoundsIfAvailable`; INV-VSI-20.

Remote presentation reads acquisition history through `DeckHostSync`: the existing server episode's
ship id is published at first tracking and actual episode changes, on the exact observed body.
`ShipFrameCamera.fieldHostShipId` prefers that published host over observer-local history while
its field is eligible. A published host missing locally withholds rotation until its data is
available; an observer cannot infer a new owner merely from which physics objects arrived first.
C8 CREW-C17 owns the presentation promise; C2 describes `PacketDeckHost`. This does not implement
the generalised world-field host or a body frame aligned to the resultant field.

`shipVelocityAtPointFor` answers `v + ω×r` in **blocks per TICK** (the engine is per second; converted once at `VSBridge.java:1658-1662`, `SECONDS_PER_TICK`
`:1603`); on the client it reads the interpolator's shown velocity, not the declared one
`[T]` `test/server/TurretOnAShipTest.java:178`. `declaredShipVelocityAtPointFor` answers the same
`v + ω×r` from the craft's DECLARED motion (`ITransformInterpolator#getDeclaredVelocity` on the client;
the physics state on the server, where the two are one number) — what a body's own velocity relative to
the craft is measured against (C23 DECKSYNC-6). `[V]` An exception there is not swallowed silently: it logs
once per cause per world and answers `null` (`VSBridge.java:1831-1843`, `:1863-1875`). `[V]`

**MECH-VSI-06 — Writes: park, unpark, rigid teleport, altitude band.** `parkShip`/`unparkShip` flip
the engine's physics-enabled flag by id AND set/clear the **parking handbrake** `ShipData.parked`
(`VSBridge.java:1106-1131`; positional twins `:1084-1103`). The handbrake exists because the
engine's one flag carries two meanings — "deliberately parked" and "not simulated at all" (a fresh
assembly loads with physics off; the engine itself disables physics as a failure safety) — and the
flight computer's unmanned tick enables physics **every tick** as the law of falling
(`TileAdvancedFlightComputer.java:799`): a computer that respected the flag alone would freeze
every newly built hull at altitude, and a parking it did not respect lasted at most one AFC update
(measured: a parked transit pair ejected at 8.5 blocks a tick; a parked deck rose +0.856 and tilted
3.7° before a straddle read). So `parked == true` holds the parking against that tick — the enable
path refuses a parked craft (`VSBridge.ensureShipPhysicsEnabled:600-606`, which the computer's
unmanned, piloted and motion-intent enable sites all route through) — while `physicsEnabled ==
false` without it still means "not simulated", which the computer may correct. `parked` is written
only by the park/unpark pairs and the parking teleport, persists with the ship through the world's
CBOR round-trip (field-level, `VSJacksonUtil.configureMapper`), and is copied with the rest on the
client index merge (`QueryableShipData.java:172-173`); the raw substrate toggle (`/vs physics`) and
the test force verbs do NOT release it — un-parking is an explicit act (a crossing's arrival leg,
`VSShipCrossingOps.unpark:364-375`, or an `unparkShip` call), never a side effect.
`teleportShip` rewrites the transform position keeping rotation, and copies the engine's own teleport
recipe — the three guard flags on a loaded physics object (`:1168-1171`) — because a plain transform write
is overwritten by the physics step; the ship comes out **parked (handbrake set)** and the caller
UNPARKS it a tick later (`:1181-1185`). The written pose is exact as a TRANSFORM and drifts as a POS FIELD: the solver
re-anchors the transform's centre onto the craft's game-tick centre of mass at the first post-resume
step, which leaves the matrix — block placement, frames, fields — exactly where the write put it and
moves only the reported pos, by the rotated difference of the two centres `[T]` (measured 2026-12-19:
the settled pos equals the written pos plus that shift to the digits; 1.4e-3 on a freshly synced
craft, the half-block settle on one whose centre was stale — the arrangement the deck-seating loops
were built to fight; `PhysicsCalculations.java:114-124`, `:152-162`). A caller computes destinations
through `to-world`/`to-ship`, never by mixing a pos read from before the resume with matrix reads
after it. The world's altitude band is widened to cover the whole space-cell pose range before
the first ship arrives (`:320`, called from `SpaceSubsystemEvents.java:58`); `teleportShip` widens it
again only for a destination outside the band (`VSBridge.java:1146-1153`) and never narrows an operator's setting.
A velocity write (`pushShipById`) is overwritten by the next physics step, so a setpoint must be re-said
every tick (`VSBridge.java:1248`). `[V]` C11 PORT-9.

**MECH-VSI-07 — The crossing recipe: cut a ship out of one world, paste and re-assemble it in another.**
`crossShip(src…, srcShipUuid, dst…)` (`VSIntegration.java:495-655`) in order: resolve the shipyard box
(by id when given, else nearest — `:502-503`) → scan the Y band of real blocks, force-loading the claim
(`:516`, `:983-1007`) → **ask the substrate, before anything is cut, whether it will rebuild this hull**: find
the flight computer the far end will anchor on (the first in the box, in the order the far end scans it) and
run the spawn's own detection and rule from it, with the SOURCE's own shipyard box as the footprint
(`VSBridge#assemblyRefusal` → `WorldServerShipManager#refusalFor`: `TOO_LARGE`, `BEDROCK` or `REACH_EXCEEDED`);
no computer, or a refusal, returns a `CrossResult` carrying `refusal` with the source untouched (`VSIntegration.java:644-646`,
the block after the band scan) → read the source's durable name and **declare the departure** to the announcer
BEFORE cutting (`VSIntegration.java:554-571`) → cut a tight box (`:574-576`; `abandonDeparture` if nothing was cut, `:577-582`)
→ mark the source FINISHED so the engine collects it on its next tick, loaded or not (`:587`,
`VSBridge.java:871-881`; the source is deliberately not deregistered by hand first — `VSIntegration.java:525-553`)
→ retire the pilot-seat dummies bound to the cut seats (`:599-604`) → force-load the destination footprint,
paste in clear sky, anchor on the first non-air block, and `assembleTier2Ship` the pasted snapshot (`:608-641`).
`snapshotShipOf`/`snapshotShipAt` re-cut a parked ship non-destructively for the transit persistence
(`:664-701`); `pasteAndAssemble` is the paste tail for a restored transit and now returns the ship under
its own name (`:715-760`). If the anchor scan of the pasted box finds only air, or the assembly takes nothing,
the source is already cut and the ship exists as loose blocks registered nowhere: a `CrossResult` that is not
`ok()` — `ok()` is a pasted anchor AND a queued identity — and an ERROR log, the destructive failure the pre-cut
check exists to make unreachable. `[T]` a hull past the reach and a hull with its computer broken are refused
before the cut: `test/server/VSShipAssemblyExtentTest.java` (`aShipThatGrewPastTheReachIsNotCutByACrossing`,
`aShipWithItsComputerBrokenIsNotCutByACrossing`). `[T]` a crossing leaves no ship behind:
`test/server/VSCrossingLeavesNoShipBehindTest.java:78`, `:90`, `:141`. The dummy rule is `[T]`
`test/unit/CutLeavesNothingBoundTest.java:38` (and `:52`, `:75` — the match is on the SEAT, not where the
dummy rides).

**MECH-VSI-08 — Registry watch: named, usable, unnamed, departed.** The ship lifecycle is announced at its
source: the vendored ship manager queues one `ShipLifecycleEvent` per transition as it happens —
`ShipNamed` (assembled, pasted, loaded), `ShipUsable` once a loaded ship is ready to be acted on,
`ShipUnnamed` / `ShipDeparted` when a registration ends (a crossing declares the departure before it cuts,
so the removal is announced as what it was), `ShipReleased` when a ship object is let go — and posts the
queue after the pass that produced it (`WorldServerShipManager`, `pendingLifecycle`; the family and its
ordering rules are documented on `api/event/ShipLifecycleEvent`). A world that stops ticking announces
nothing, so the absence of an unnaming is never proof a craft still exists. An unnaming or departure
whose registration ended carries `reservedRegion` — the craft's reserved chunk region, read off the
record before the removal, which is the space being handed back; per-position consumers clear at it
(structural-damage INV-DMG-11). This subsystem consumes the
family (`DeckHold#onShipUsable`, `#onShipGone`). `[V]`

**MECH-VSI-09 — RETIRED.** Ships that met were held at rest by a crude box-overlap stopgap on this side of the
port. Ship against ship is now a collision inside the vendored engine, switched by the same `shipsCollide` flag,
and the engine posts `ShipCollisionEvent` itself (valkyrienskies MECH-VSK-17, INV-VSK-24..30). `[V]`

**MECH-VSI-10 — RETIRED 2026-10-07, superseded by C11 PORT-16.** It said a machine aboard waits until
its ship is named, gated on `isOnUnnamedShip` (the block in the shipyard region AND no registered ship
claiming it). There is no unnamed ship: a ship's record precedes every tick of its tiles, so the
predicate was only ever true for a REMNANT. The predicate and its tile gates are deleted; the remnant
decision is `VSIntegration#isShipyardRemnant` (the region test inside it is pure allocator arithmetic
and answers truthfully without the engine, `VSBridge#isBlockInShipyard`), asked by the weapons layer
(weapons MECH-GUN-46) and the shields (shields MECH-SHD-24).

**MECH-VSI-11 — The flight force is NOT applied from this package.** `VSFlightBackend` would write a
linear velocity setpoint (×20 ticks/s) and a proportional angular rate toward a target attitude
(`VSFlightBackend.java:52-80`, `ownsTransform` true `:83`), but nothing constructs it: `createShipFlightBackend`
(`VSIntegration.java:1016`) has zero callers in `src/` and in `valkyrienskies/` `[V]` (grep, 2026-10-06).
The force that flies a tier-2 craft is the flight computer tile acting as an engine force controller
(`TileAdvancedFlightComputer` implements `IPhysicsBlockController` and is ticked on the physics thread),
outside this package. C11 PORT-5/-11 name `IFlightBackend` as the migration seam for force application;
today the live seam is that interface on the tile.

### The deck

**MECH-VSI-12 — A body is held by an episode on ONE ship; the state lives on the Entity.** The hold
(`DeckFrameTick.Episode`: ship id, deck point, deck-frame velocity, the world motion last written, install
epoch, seed flag) is a field of the entity object through the duck interface `DeckHeld`, installed by
`MixinEntityDeckHeld` (`DeckFrameTick.java:51-86`, `DeckHeld.java:9-28`), so the client's and the server's
copies of one player hold two slots by construction and a hold dies with its object. The state changes at
EDGES (open, release, a seed) and is never re-decided per tick; the deck point is the held value, re-derived
from the world position only after somebody else wrote it (MECH-VSI-14). Every transform of the episode
resolves through its ship id, never re-picked by containment (CREW-C2; `DeckFrameTick#admissionFor` weighs the
candidates once, at admission). `[V]` `DeckBoarding#explainDeckCapture` replicates the admission read-only for
the probe (`DeckBoarding.java:449`).

**MECH-VSI-13 — Admission, stay and release.** `DeckFrameTick#admissionFor` (`DeckFrameTick.java:870-929`)
asks, in order: may a deck hold this body at all (`admissible` — by state, never by class: any body but one a mechanism of the mod's or the substrate's own moves (`#movedByItsOwnMechanism`), and on a client only what the client moves by its own update (`#placedByTheClient`). A vehicle whose rider is this client's player has local physics (`canPassengerSteer`), while remote copies retain interpolation; living-state exclusions still apply after that ownership check. A non-living body's own update acts in the deck's frame: a falling block landing aboard places its block there, a block of the craft; TNT explodes in subspace, which the substrate does not repeat into the world (`EventsCommon#onExplosionStart` returns for a centre inside a craft's block region); a projectile's raytrace meets the craft's blocks. A
living body that is not riding (a ridden one is admitted, and after the end-of-tick re-image
`DeckFrameTick#placeRiders` puts its riders on it again by vanilla's `Entity#updatePassenger`), on the server
and on a client only the player it plays; and none of
`DeckBoarding#excludedStateOf`, `DeckBoarding.java:43-66`: no-gravity, riding, elytra, water, lava, ladder,
levitation, and creative flight unless a deck already holds the flyer or may claim him); a DECLARED craft
(`DeckHold.Holds#heldShipId`) first; a body supported by world terrain is never admitted (`:889`); a
candidate craft whose gravity does not reach the feet is declined (`noField`, `DeckBoarding#craftFieldReaches`
— a shared coverage query unions the radius-2 built-in block-cell region, when configured, with
explicit emitters on that craft. Unknown chunk data or an emitter awaiting its first active-or-inactive
source update refuses admission with a distinct diagnostic;
a pending restore waits for it instead of ending as refused. `C8` CREW-C17's other geometric
reconciliation is still incomplete); each remaining candidate tested in its own frame for STANDING support (`SUPPORT_PROBE` 0.30 extended by fall speed,
`STANDING_TOLERANCE` 0.05, `:917`) — a declared craft is boarded by the keep test instead; else an enclosed
interior (`DeckBoarding#interiorCandidate`, `:750`: inside the margin-0 region, a deck below and a roof
above). These support, floor and roof reads ask for block collision boxes without an entity: another
body cannot supply the craft's geometry, and a read of that geometry must not open an entity query
that leaves its neighbours temporarily in subspace. **Stay**: the craft's own subspace region grown by `STAY_REGION_MARGIN` = 4.0, so a jump above the
deck never exits (`:45`, `:543-548`). **Release reasons**, each reported through the `noteReleased` seam:
`excludedState`, `declaredElsewhere`, `shipUnloaded`, `leftShipRegion`, `noField` (the same predicate, asked
before the keep test and of a flyer too), `noDeckBelow` (the keep test
`DeckBoarding#deckMayKeep`, `:719`: a floor within `FLOOR_PROBE_DEPTH` = 6.0 below the feet, or inside the
craft's own region under a roof; a flyer is let go only by leaving the region), `shipGoneDuringUpdate`
(`DeckFrameTick.java:549-551`, `:623`). `[T]` jump keeps the hold
`VSCrewCaptureContractTest#jumpingOnTheTopDeckKeepsTheCaptureAndLandsBackOnIt`; flyer not snapped back
`#aCreativeFlyingExPilotIsNeverSnappedBackByTheDismountHold`; interior reclaim of a body lost mid-cavity
`VSCrewInteriorBoardingTest#aBodyLostMidCavityOfAnEnclosedInvertedShipIsReclaimedByTheDeck`; a flyer ascends
along the deck normal `#aFlyingCrewMemberAscendsAlongTheDeckNormalAndReseatsOnFlightOff`.

**MECH-VSI-14 — The deck frame runs the body's own update.** `DeckFrameTick#runInDeckFrame`
(`DeckFrameTick.java:493-589`): the body is placed at its deck point (the held point, unless somebody else
wrote its position since — `Entity.setPosition` reports every such write through `DeckFrameTick#noteWrite`,
`:597`, and a written position is mapped in), given its deck-frame velocity plus whatever the world added
since (the difference from the world motion the deck itself last wrote, rotated in — an impulse survives
whole; on the tick it is ADMITTED, "what the deck wrote" is the craft's DECLARED velocity at its point,
`declaredShipVelocityAtPointFor`, so a client retiring a misprediction hands the body nothing — C23
DECKSYNC-6), and its UNMODIFIED update runs there: gravity is deck-down, drag lands on the deck's axes, `move`
collides against the deck's real blocks. `mapOut` (`:614-660`) maps position and velocity back to the world,
re-adds the craft's carry at the point (`shipVelocityAtPointFor`), declares the movement claim of the player
this client plays, and suppresses the substrate's own drag anchor. The update of an item or mob is
redirected at `World.updateEntityWithOptionalForce` (`MixinWorldDeckFrameTick`). A position mapped in is lifted
out of any block it overlaps by no more than 8 ulps of the largest coordinate (`MAPPING_NOISE_ULPS`, `:683`;
measured 2026-09-29: worst deck→world→deck round trip 1.49e-8, i.e. 4 ulps there). If the craft vanishes
during the update the body is put back where the world had it and released (`:620-629`). `[T]` still crew on a
steeply rolled deck `VSShipFlightTelemetryTest#crewStaysOnASteeplyRolledDeck…`; an item, an armor stand and a
cow on rolling decks `VSItemOnADeckTest`, `VSLivingBodyOnADeckTest`.

The World's `Swaps.environmentCrafts` stack is thread-local and restored in `finally`; it scopes
environment reads for a held update and for `canSpawnWithCraftEnvironment` before admission.
`worldPointBlocksOf` preserves a body's continuous world point for distance consumers;
`worldPositionOf` supplies a block position, retaining the ordinary entity getter outside a scope.
`DeckFrameWorld#stellurgy$rawCanSeeSky` separates geometry from the environmental view. C30 ENT-9
owns the rule and its consumer pins; these helpers do not change spawn-point selection. `[V][BEH]`

- **MECH-VSI-15** — retired: the outer hull holds no body; it is the physics substrate's (C8 CREW-C11).

**MECH-VSI-16 — The deck is put back after the ships have moved.** The engine advances every ship pose
at `WorldTickEvent` END at `HIGHEST` (`valkyrienskies/.../EventsCommon.java:230-250`), after the entities
have moved, so a held body stands where the deck WAS one tick ago — a tangential lag that grows with its
distance from the rotation axis. `DeckFollowsItsShip` runs at `LOWEST` on END (`DeckFollowsItsShip.java:26`)
and `DeckFrameTick#followShipPoses` (`:99`) re-images every held body through the now-current transform; the
client does the same from its client tick (`ClientDeckFollowsItsShip.java:23`). It skips a player this side
does not play (his client decides), riders and the dead (`DeckFrameTick.java:103-106`). `[T]`
`test/client/VSCrewRidesRollingDeckTest.java` (red-witnessed with `followShipPoses` doing nothing).
A seat bound to a craft is no deck's, so both handlers then re-glue every bound seat `EntityDummy` through
the advanced pose and re-place its riders (`EntityDummy#followBoundSeats`, `#followSeat`): the seat's own
update glued it to the pose before the advance, and its rider stood — and on the client was drawn — a tick
behind the craft. The substrate's end-of-tick carry of bodies that touched a hull (`EntityDraggable`, run on both
sides after the entities) does not move a seat's rider: the seat disarms it in `EntityDummy#updatePassenger`
through `VSIntegration#suppressShipDrag`, after the rider's own update and before the carry. `[A]`

**MECH-VSI-17 — Seeds: placing a body on an explicit deck point.** A server placement of a non-player body
(a crossing's carried cargo) is `DeckFrameTick#holdAt`, refused for a body the deck would not take
(`DeckFrameTick.java:185`; caller `AboardBodies.java:245`). For the player a client plays, a deck point sent
as `PacketDeckCapture` is a **pending seed** per actual body in each client world (`DeckBoarding#pendingSeedOf`),
driven by a pure decision (`pendingSeedDecision`): already taken → done;
void when the body was teleported since or mounts something it was not on; a hold that predates the slot wins
(a dismount only); expired after `PENDING_SEED_TTL_TICKS` = 40 dissolves without snapping; an excluded body
waits; else apply once through `DeckFrameTick#holdSeeded`, which opens the hold and maps the point
through the pose the client reads now. The packet binds the addressed body/world and an increasing
server-body request sequence, shared by the declared-hold and dismount senders. An active copy refreshes
the streaming grace within the sender's bounded window; after a terminal outcome its slot keeps the latest sequence for the body's
world lifetime. Only a newer request can replace it, so expiry and replacement survive late delivery.
Lookup compares body objects, not Entity equality: vanilla reuses a player id at respawn.
The outgoing client world's Forge unload event ends its live pending requests; an already terminal
slot cannot acquire another outcome there. C31 owns the lifetime and its remaining boundaries.
A **restore** seed (login, crossing arrival) outranks a hold the client made for itself, and while it waits for
its craft to stream in the body is kept still (`DeckBoarding#holdStillForRestore`). A seed the deck
refuses is spent (`noteSeedOutcome` `refused-by-deck`). `[T]` `test/unit/DismountPendingSeedTest` (state
machine). Lifecycle: C31.

**MECH-VSI-18 — The server bounds what a held player may claim.** Movement is client-authoritative and
vanilla's speed check is written for ground, so a body on a moving deck could claim 30 blocks in a tick.
`DeckMovementBound.accepts` applies **only** while a deck holds the player; the region is
`(PLAYER_MAX_OWN_BLOCKS_PER_TICK + carry) × ticks + REGION_FLOOR_BLOCKS`, carry from the same
`shipVelocityAtPointFor` the client was told, ticks the world time since the player's last judged packet
capped at `MAX_CLAIMED_TICKS` (2.0, 1.0 and 10.0, `DeckMovementBound.java`). The positions are read from the
server immediately before and after the packet, so a server-side teleport moves both and never looks like a
claim (`MixinNetHandlerDeckMovementBound`). For a player the bound judges, vanilla's own speed check stands
down (`DeckMovementBound#judges`, via the redirect of the first `isInvulnerableDimensionChange` call in
`processPlayer`); a body no deck holds faces vanilla's check alone. A refused step puts him back; it does not
ban him. Per-server (`ServerState#deckMovement`, `forget` on logout). The constants are `tunable` (the javadoc
records a measured maximum of ≈0.4). `[T]` `VSCrewCaptureContractTest#aWildClientSideStepOnADeckNeverBecomesADeclaredPosition`
(a 6-block step is refused; red-witnessed with `accepts` ratifying all). C23 DECKSYNC-7.

**MECH-VSI-19 — Hold a body on its deck while nothing else can.** `DeckHold` puts a body on its deck point
with ONE teleport and re-sends the SUBSPACE deck point in `PacketDeckCapture` (a restore seed) until the deck
holds the body on **the hold's own ship** (`DeckHold#onPlayerTick`). It starts at (a) login of a player whose
durable aboard record says STANDING (`DeckHold#onPlayerLoggedIn`); (b) `Holds#pinInPlace` — a crew member whose
ship is being cut out from under him, no ship to resolve; (c) `Holds#holdOnDeck` — the far side of a crossing,
ship and point known (callers `CrewTransfer`). A hold with only a durable id resolves **lazily**: at arm time,
and again on `ShipLifecycleEvent.ShipUsable` and `FlightComputerLiveEvent`, never on a clock; an unresolved tick
keeps the body from falling and nothing more (`DeckHold#holdUnresolved`), stands down entirely when a deck
already carries him, and says so once. It ends on: the deck holding him on its own ship, an excluded state, a
teleport after its own (`voidHold`), `ShipLifecycleEvent.ShipUnnamed` for its craft (destroyed — logged and shown
on the action bar, `DeckHold#onShipGone`), or the **give-up** after `HOLD_WINDOW_TICKS` = 200 ticks, which is a
refusal, logged at ERROR with the cause and shown to the player (`DeckHold#giveUp`). A **departure is
deliberately not subscribed**: the hold must outlive the cut and the arrival re-arms it. Per-server registry
`ServerState#deckHolds`; `PlayerRelease` drops it. `DeckHold#reconcileSeatMount` folds a relogged pilot's
re-spawned dummy into the seat's resident, or — seat taken while he was away — stands him on the deck and tells
him who took it. `[T]` seat taken offline: `test/client/VSPilotSeatTakenWhileOfflineTest`; one teleport:
`VSCrewRelogPersistenceTest#aDeclaredHoldPutsHimOnItsDeckPointByOneTeleport`. Lifecycle: C31.

`Holds.install` records cancellation of an old declared request before installing its successor;
`Holds.releaseHold` records only a request it actually removes. The DEBUG lifecycle diagnostics
carry the removed hold's body-owned capture-request sequence (`DeckHold.noteIntentStarted`,
`noteIntentEnded`), so a replacement and its predecessor do not share an outcome. An empty release
adds no end. Ordinary terminal paths use `DeckHold.endHold` to record the actual nonempty removal;
destruction records its iterator's removed hold through the same endpoint. The test observer reads
that endpoint rather than inferring an end from reaching a map operation. The remaining outcome
coverage is stated by C31 rather than inferred from these paths. `[V]`

The dismount sender likewise closes its active slot once before reporting the outgoing body's
request sequence, outcome and reason (`EntityDummy#endWindow`, `#noteWindowEnded`). Death and world
removal use that endpoint as well as the normal update. Presence invalidation precedes expiry;
the elapsed delivery window reports TAKEN only for its own craft's actual deck capture. Server
capture does not stop the delivery window's re-sends early. This endpoint emits production DEBUG
diagnostics; its test observer reads the same typed arguments. C31 states the remaining coverage.

**MECH-VSI-20 — Seams for observers are empty production methods.** `DeckFrameTick#noteHeldTick`,
`#noteEntered`, `#noteReleased` and `DeckBoarding#noteSeedOutcome`, `#clientCensusTick`
have empty bodies in production (`DeckFrameTick.java:668`, `:775`, `:779`; `DeckBoarding.java:115`, `:536`);
the test tree injects at their HEAD to read the values that are parameters there, so no telemetry ships. A
change to their parameter lists is a change to the test harness's mixin targets. `ShipLocalMove.resolve` is a
separate, off-by-default experiment: `ShipLocalMoveControl` is inert until the probe arms it for one entity id
(`ServerState#shipLocalMove`).

**MECH-VSI-21 — A held player on the server: his update, his packet, his replayed step.** His living update is
not run by the world tick: his network handler runs it, once a tick, and puts him back where his client last had
him. `MixinNetHandlerPlayerDeckFrame` redirects that call to `DeckFrameTick#updatePlayer` (`:221`), which runs the
update in the deck's frame from the deck point his client's last packet DECLARED — taken onto the deck as the
packet is handled (`DeckFrameTick#claimArrived`, `:338`, at the tail of `processPlayer`), held between packets,
re-derived from his world position only after somebody else has written it — and which hands his velocity back
by rotation alone. The handler's own write of him back after his update is the deck's bookkeeping
(`DeckFrameTick#restoreAfterUpdate`, `:317`). His `move(PLAYER)` replay collides against the deck's blocks in
the deck's frame (`DeckFrameTick#moveHeld`, `:367`, called from `MixinEntityShipLocalMove`, `priority = 0`,
which must run before the physics mod's own `move` callback). On his own CLIENT the living update of the player
the client plays runs in the deck's frame (`MixinEntityLivingDeckFrame`, `DeckFrameTick#updateLocalPlayerLiving`,
`:447`), steered by the heading he holds on the deck (`DeckBoarding#deckYawDeg`), so the position his client
then sends is already mapped back. A player a deck lets go leaves with the craft's carry at his point added to
his server velocity (`DeckFrameTick#keepCarry`, `:845`). `[T]` `VSCrewRidesRollingDeckTest`,
`VSCrewCaptureContractTest#aTeleportAlongTheDeckIsWhereTheDeckHoldsHimFromThen`.

**MECH-VSI-22 — A teleport is counted on the body, per side.** `DeckHeld#stellurgy$teleports` is raised by
`MixinNetHandlerServerTeleportCount` (every `setPlayerLocation` that puts the player somewhere the server does
not already have him) and `MixinNetHandlerClientTeleportCount` (every applied position-look that puts him
somewhere other than the previous one did); vanilla's re-send of an unconfirmed teleport and its "moved too
quickly" correction are not counted. A seed, the dismount window and every declared hold remember the
count they began at, and a different count voids them (C31 HOLD-2). The declared hold validates its
original body, world, dimension and mount before either unresolved protection or resolved placement;
its own one teleport advances its remembered count. `[V]` `DeckHeld`, `DeckBoarding.PendingSeed`,
`DeckHold.Hold.stillFor`. `[T]` `DismountPendingSeedTest#aSeedWhoseBodyWasPutElsewhereOrMountedIsVoidAndNeverApplies`,
`VSCrewRelogPersistenceTest#aForeignTeleportVoidsAnUnresolvedDeclaredHold` (unresolved server intent).

- **MECH-VSI-23 — A held body collides with the world's blocks, turned into the deck's frame.** `[T][BEH]`
  While a body's update runs in its deck's frame, every collision query vanilla makes for it
  (`World.getCollisionBoxes(entity, box)`, answered at its subspace position) is extended through Forge's
  `GetCollisionBoxesEvent`: the world's block boxes under the query's world bounds are asked with no entity,
  each is turned into the deck's frame as an `OrientedBox` (INV-VSI-19), and those that meet the query are
  added — so vanilla's own move, step-up and ground contact see the world's blocks where the body really is.
  The query bounds and every obstacle now use one immutable `BodyFrame` snapshot from
  `VSIntegration.shipBodyFrameFor`; its host-relative geometry also supports frames without a craft
  (`gravity-field`, INV-GRV-06/07). This does not yet give world fields their own runtime body episode.
  Blocks only, no world entity's box. A body already inside a turned box is not stopped by it, so the two
  ways in are closed apart from the move (C30 ENT-10): vanilla's step up under a turned overhang clips its
  rise against the body box widened by the step, which the turned box reads as already inside, and ends a
  step deep in the block (`Entity.move:884-949`) — the update is cut back to where its straight line first met
  a block (`DeckWorldCollision#cutAtWorldContact`); and the craft's own motion carries world blocks into a
  body the deck keeps still — before each update the body is pushed by them along their path, sliding along
  the craft's own blocks no further than the push itself grants (a way out that needs more is walked over
  the ticks the block keeps coming), and let go `crushed` where those leave it inside (`#afterCarry`); and since the box keeps
  the deck's axes while a turn rotates the world under it, a block the box overlaps now but did not as it stood in
  the world at the body's last update — turned about its feet — counts as carried in, not as already entered. `[V]`
  `DeckWorldCollision.java`, registered at `VSIntegration.init`. Pinned:
  `VSLivingBodyOnADeckTest#aStandSlidingOnARolledDeckStopsAgainstTheWorldsStoneStandingOnIt` (a 30° deck, world
  stone standing on it: the stand stops held and at rest).

- **MECH-VSI-24 — An entity query asked in a craft's frame finds that craft's held bodies in its frame.**
  `[T][BEH]` For a query box in craft S's subspace the substrate answers with the world's bodies around its
  world image, at their WORLD positions (`valkyrienskies/…/mixin/world/MixinWorld`, the two `@Overwrite`s,
  which also reassign the box parameter to that image). `MixinWorldDeckFrameQueries` (priority above the
  substrate's) takes the asked box at each query's head and, at its return, `DeckFrameTick#answerInDeckFrame`
  replaces every body S holds that the substrate found — and every body an earlier query already put in S's
  frame — by the body at its deck point, with its held velocity plus what the world added (ENT-4, ENT-5),
  kept only where its box there meets the asked box. Such a body is `inDeckFrame` until
  `DeckFrameTick#returnToWorld` cuts what was done to it at the world's blocks (ENT-10) and maps it out,
  moving where its last update left it in the world by the push alone (the carry of the next update is
  measured from there, and a push already collided is not carry):
  after each entity's and each ticking tile's update (`MixinWorldDeckFrameTick`), before the entity loop,
  before any query in the world, before a held body's own update and after a server player's, and before
  `followShipPoses`. A pusher aboard therefore pushes in the deck's frame and its `move` collides against S's
  blocks; a pusher in the world reaches the body at its world point and `moveHeld` replays its `move` in S's
  frame for every mover type, a piston's as a move with no per-axis budget, and takes the result as its deck
  point (`#pushHeld`) (C30 ENT-6). A query in ANOTHER craft's subspace keeps the substrate's answer.
  Pinned: `VSLivingBodyOnADeckTest#aPistonOnARolledDeckPushesAStandItHoldsAlongTheDeck`,
  `#aPistonInTheWorldPushesAStandADeckHoldsAlongTheDeck`.

## State & persistence

Nothing in this package writes NBT of its own. What it touches: the engine's per-ship record (created
under the craft's name as its uuid at assembly, `VSBridge#assembleTier2Ship`); the flight
computer's `shipId` (read, minted on a duplicate — `VSIntegration.java:176-182`, `:238`); the snapshot NBT
a transit re-cuts (`:683-701`, owned by `space/`). The durable "aboard" record the deck hold reads is
`space/ShipAboardTag` (`DeckHold.java:216`). Per-body hold, pending seeds, `Holds`, `DeckMovementBound`'s
timestamps and the announcer's memory are runtime state — on the entity, the world (`WorldRuntime`) or
`ServerState` — and none survives a restart; a held body is re-established from the durable record.

## Invariants

- **INV-VSI-01** — retired.
- **INV-VSI-02** — retired.
- **INV-VSI-03 [V][BEH]** A tier-2 assembly happens only through a flight computer found in the footprint, under
  its durable name; the one way the two ids can still differ is a live holder of the name, and that is logged
  at ERROR (`VSIntegration.java:155-163`, `:235-251`; `VSBridge.java:160-166`).
- **INV-VSI-04 [T][BEH]** A crossing leaves no registered ship behind in the world it left, whether the source
  was loaded or not; the source is marked finished, never deregistered by hand first (`VSIntegration.java:525-553`).
  Pinned by `VSCrossingLeavesNoShipBehindTest#aCrossingDoesNotLeaveAShipInTheWorldItLeft` (loaded source) and
  `VSCrossingLeavesNoShipBehindTest#aCrossingOutOfAnUnloadedSourceLeavesNoRegistryEntry` (unloaded source); both pin the
  outcome — four collectors can end the source's registration, and neither test says which one did.
- **INV-VSI-05 [V][BEH]** The departure is declared before the cut and taken back if nothing was cut; the
  announcer therefore never reports a crossing as a destruction (`VSIntegration.java:569-582`).
- **INV-VSI-06 [A]** A velocity read at a point is in blocks per tick, on both sides, with the same
  expression (`TurretOnAShipTest.java:178`).
- **INV-VSI-07 [V]** A held body resolves every transform through its episode's ship id for the whole
  episode; containment weighs candidates only at admission (`DeckFrameTick#admissionFor`, `DeckFrameTick.java:870-929`).
- **INV-VSI-08 [V]** What the world adds to a held body between two updates is the difference from the world
  motion the deck itself last wrote, taken into the deck's frame and added; the carry is never re-sampled
  into the body's own velocity (`DeckFrameTick.java:553-568`, `:638-645`).
- **INV-VSI-09 [T][BEH]** A held body is re-imaged on its deck point after the substrate has advanced the
  ships (`DeckFollowsItsShip.java:27` priority). Pinned by
  `VSCrewRidesRollingDeckTest#aStandingCrewMemberStaysOnTheDeckWhenTheShipRolls`; its witness removes the re-imaging, not
  the ordering the priority buys.
- **INV-VSI-10 [A]** The pending-seed state machine: a taken seed no-ops every re-send; a capture that
  predates the slot wins for a dismount and loses for a restore; an excluded body is waited for; an expired
  slot never snaps (`DismountPendingSeedTest.java:38-114`).
- **INV-VSI-11 [V][BEH]** The server's deck bound refuses a step no input plus the deck's carry could produce and
  has no opinion about an uncaptured body (`DeckMovementBound.java:93-96`). Pinned by
  `VSCrewCaptureContractTest#aWildClientSideStepOnADeckNeverBecomesADeclaredPosition` for the refusal; the uncaptured
  half has no test.
- **INV-VSI-12 [V]** A declared deck hold ends only by the deck holding the body on its own ship, an excluded
  state, a teleport after its own, the destruction of its craft, or an announced give-up; it survives a
  departure (`DeckHold#onPlayerTick`, `#onShipGone`).
- **INV-VSI-13 [V][BEH]** A machine on a shipyard block no ship claims does nothing.
  `TileTurret.java:180-181`, `TileWeaponConsole.java:103`, `TileFireControlSensor.java:125`, `TileEntityFieldGenerator.java:108`, all on `VSIntegration.java:1184`.
  Pinned by `TurretStandaloneTest#aGunAboardAnUnnamedShipDoesNothingAtAll` (the turret) and
  `ShieldTwoBlockFloorTest#anEmitterInTheShipyardThatNoShipClaimsProjectsNothing` (the field generator); the weapon
  console and the fire-control sensor have no test.
- **INV-VSI-14** — retired: the outer hull is the substrate's (C8 CREW-C11).
- **INV-VSI-15 [V][BEH]** A seat bound to blocks a crossing cuts is retired with them, matched on the seat and
  never on where the dummy rides (`CutLeavesNothingBoundTest.java:38`, `:75`). `VSIntegration.java:678-682,1711-1718`.
  The discard's twin: a seat bound to a ship a discard takes is retired with it AT the discard, before the mark —
  `VSBridge#discardShip` retires every dummy whose binding names that ship (`EntityDummy#retireWithItsShip`: the
  freshest seat glue, any open dismount window closed as `shipDiscarded`, riders set down where they sat, then
  dead), so the retire does not depend on the dummy ever ticking: a dummy whose chunk unloads before its next
  tick never reaches the tick-side retire, and one that reloads under the next ship handed the same claim would
  re-glue to a seat it never belonged to, carrying its rider onto a ship he never boarded. [T]
  `test/server/VSPilotSeatDummyReuseTest.java:80` (the riderless frozen twin) and
  `test/server/TierTwoCraftFlightModelGroupTest.java:3549` (`aRiderOfADiscardedCraft…`: the next craft of the
  claim weighs only its own hull, its arrange moving the rider off the claim first).
- **INV-VSI-16 [V][SYS]** The one mutable static in the aboard code is the client look port: written once by
  `DeckBoarding#installClientLookSource` (`DeckBoarding.java:1029`), and a second install throws (caller
  `ClientProxy#preinit`). A null port therefore means "dedicated server" and nothing else. FOR: design decision, maintainer ruling 2026-10-01: «все static поля в моде обязаны быть effective final, не важно, final они там в коде или нет» (every static field in the mod must be effectively final, whether or not it is declared final).
- **INV-VSI-17** — RETIRED with MECH-VSI-09; the flag's off-state is valkyrienskies INV-VSK-29's and -30's.
- **INV-VSI-18 [T][BEH]** A crossing refuses, before it cuts anything, a hull the far end would not rebuild as one ship —
  one with no flight computer, or one the substrate's own assembly rule refuses (past the detection reach, more blocks
  than it builds): the source is left whole in its shipyard, nothing is pasted, and the result carries the refusal's
  reason (`VSIntegration.java:636-656`, `VSBridge.java:87-104,168-179`; MECH-VSI-07). Pinned by
  `VSShipAssemblyExtentTest#aShipThatGrewPastTheReachIsNotCutByACrossing`,
  `…#aShipWithItsComputerBrokenIsNotCutByACrossing`.
- **INV-VSI-20 [T][SYS] Candidate-read unavailability is not an empty snapshot.** A successful loaded-craft
  bounds read is known, including an empty snapshot. A failed backend read is unavailable, not a known
  empty snapshot, and reports its degradation once per cause per world. Entries collected before a
  cursor failure are not a complete snapshot and remain unavailable. A later successful read recovers
  normally. Replacing a world starts that world's own reporting scope. FOR: C8 CREW-C17's common field
  predicate and C31 HOLD-1's eligible prior owner; absent data cannot establish absent coverage.
  REGIONS: `known empty`, `known nonempty`, `unavailable`, `partial read`, `recovery`, `world replacement`.
  The client backend's actual world manager and woven provider require a native world; a fake world would
  exercise a different failure. The availability entry point is `VSIntegration.loadedShipWorldBoundsIfAvailable`.
  Pinned: `ClientCraftCandidateReadTest#aFailedCandidateReadIsUnknownAndReportedWhileEmptyAndRecoveredReadsStayKnown`.
- **INV-VSI-19 [T][SYS] A turned box stops a body where the two would first overlap, and nowhere before.** A
  box moved in a straight line — along one axis, or in any direction — against a box turned by any rotation
  is stopped at the first point of the move at which the two would overlap: moved by the clipped amount it does not overlap the turned box beyond contact,
  and moved any further the same way it would; faces that only touch do not stop a move along them; a body
  that already overlaps the turned box is not stopped by it; and turned by a right angle about any axis the
  box answers exactly as vanilla's axis-aligned box of the same bounds does; and two boxes each turned any way
  overlap beyond contact exactly when some point lies inside both beyond it. FOR: `C8` CREW-C17 (*world collision
  while held … seen from S's frame a world block is an oriented box, so this is a swept-SAT of a box against
  oriented boxes*, ruled 2026-10-03; folded into `C30` ENT-2). REGIONS:
  `right-angle turn`, `any turn`, `any direction`, `already overlapping`, `touching`, `separated for the whole move`,
  `two turned boxes`.
  `[V]` `util/OrientedBox.java`. Pinned: `OrientedBoxLawsTest#aBoxTurnedByARightAngleAnswersAsVanillasBoxOfTheSameBounds`
  (against vanilla's own box), `OrientedBoxLawsTest#aBoxTurnedAnyWayStopsABodyWhereTheyFirstOverlapAndNowhereBefore` (against an
  exact linear program over both boxes' faces), `OrientedBoxLawsTest#aBodyMovedInAnyDirectionStopsWhereItFirstMeetsATurnedBox`
  (the same oracle, a move in any direction), `OrientedBoxLawsTest#twoBoxesTurnedAnyWayOverlapExactlyWhenSomePointIsInsideBoth`
  (the same oracle over both boxes' twelve faces).

## Failure modes & edge cases

- **`VSFlightBackend` is dead code** (MECH-VSI-11). `createShipFlightBackend`'s javadoc still says "or null
  when VS is absent" — it never returns null (`VSIntegration.java:1009-1018`).
- **Nearest-ship, unbounded, still on the facade.** `shipyardBoundsAt`, `parkShipAt`, `unparkShipAt`,
  `snapshotShipAt`, `shipBlockHeight`, `flightComputerAt` and the positional
  `crossShip` overload all go through `nearestQueryableShip` (`VSBridge.java:919`), which compares a
  WORLD-frame pose to whatever position it is handed. The facade's own comment says "the nearest-ship
  lookups are gone" (`VSIntegration.java:1307-1318`), but production still calls `flightComputerAt`
  (`VSShipCrosser.java:240`) and `unparkShipAt` (`VSShipCrossingOps.java:409`). Each has an id-keyed twin;
  the callers listed are not on it. The departure's `parkShipAt` and the re-cut's `snapshotShipAt` fallbacks are
  gone: a re-cut that finds no ship of its name takes NO snapshot and the jump keeps the
  one it has (`VSShipCrosser#snapshotOfNamedShip`), and the departure parks by name, finding a ship still queued
  to spawn (`VSBridge#parkShip` → `WorldServerShipManager#queuedSpawn`).
- **A crossing's re-assembly can still be refused after the cut.** The hull is checked against the spawn's own
  rule before the cut and `CrossResult.ok()` needs a queued identity; but the check and the spawn run on
  different ticks, so a world that changes between them (a block added to the pasted hull) can still be refused
  after the cut — logged by the substrate with its reason.
- **A spawn the engine refuses reaches this side only as a log line.** The drain refuses a ship that
  is too big, attached to bedrock or past the detection reach, logging the reason and giving the shipyard claim
  back (`WorldServerShipManager#refuseSpawn`), while `assembleTier2Ship` has already returned the uuid, so a
  caller that did not ask first holds the id of a ship that was never spawned. The crossing, the jump gate
  (with the ship's chunk claim, full column, as the footprint) and the rocket assembler ask first
  (`VSBridge#assemblyRefusal`).
- **A craft that does not map releases the body.** A deck update that cannot get the ship transform releases
  the hold (`shipUnloaded` / `shipGoneDuringUpdate`, `DeckFrameTick.java:545`, `:623`) and puts the body back
  where the world had it; production logs nothing there.
- **A gate that reads "unloaded" releases.** A ship that unloads on this side releases its crew
  (`shipUnloaded`); the declared deck hold exists for the window where that is wrong.
- **A held body whose chunk is not loaded is not re-seated**: `followShipPoses` walks `world.loadedEntityList`
  (`DeckFrameTick.java:126`).
- **The complete lifecycle is not yet proved:** C31's known violations and coverage own the remaining
  owner-edge, exactly-once outcome and presence-transition work. Capture and excluded-state endings
  already have test observations; unresolved foreign-teleport invalidation is now pinned.

## Integration seams

- **Mixins calling in**: `MixinWorldDeckFrameTick` (item and mob update, the returns of MECH-VSI-24),
  `MixinWorldDeckFrameQueries` (entity queries asked in a craft's frame), `MixinNetHandlerPlayerDeckFrame`
  (server player update and claim), `MixinEntityLivingDeckFrame` (the local player's living update),
  `MixinEntityShipLocalMove` (`moveHeld`), `MixinEntityDeckHeld` (the `DeckHeld` slot, `setPosition` writes),
  `MixinNetHandlerDeckMovementBound`, `MixinNetHandlerServerTeleportCount`, `MixinNetHandlerClientTeleportCount`. The force controller is the flight computer tile itself (`TileAdvancedFlightComputer` implements
  `IPhysicsBlockController`); no production mixin targets the vendored tree or our own tiles.
- **Events published**: none here (`ShipCollisionEvent` is posted by the vendored ship manager, valkyrienskies
  MECH-VSK-17); consumed: `ShipLifecycleEvent.ShipUsable`,
  `ShipLifecycleEvent.ShipUnnamed`, `FlightComputerLiveEvent` by `DeckHold` (`DeckHold#onShipUsable`,
  `#onFlightComputerLive`, `#onShipGone`).
- **Callers outside**: `space/VSShipCrosser`, `VSShipCrossingOps`, `CrewTransfer`, `AboardBodies`,
  `SpaceSubsystemEvents` (altitude band), `TileAdvancedFlightComputer` (`ensureShipPhysicsEnabled`, velocity),
  weapons/sensor/shield/damage (ids, frames, per-tick velocity), `PlayerRelease` (hold release),
  `GravityHandler` (the `DeckFrameTick#holds` gate).
- **Wire**: `PacketDeckCapture` (ship id + SUBSPACE triple + restore flag) — C2/C23 own it.
- **Registration**: `DeckHold` from `Stellurgy.java:1619`; the client look port from `ClientProxy#preinit`.

## Config surface

No config flag governs a mechanic of this subsystem: `shipsCollide`, which once switched MECH-VSI-09, is read
by the vendored engine (valkyrienskies, Config surface). The deck bound's three constants and the stay margin are code constants (`tunable`), not config.

## Test coverage

Unit: `VSBoundaryContainmentTest`, `DismountPendingSeedTest`, `DeckFrameLookTest`, `CutLeavesNothingBoundTest`.
Server e2e: `VSCrossingLeavesNoShipBehindTest`, `VSShipTransitPersistTest` (restored transit),
`TurretOnAShipTest`, `TurretStandaloneTest`. Client e2e: `VSCrewCaptureContractTest`,
`VSCrewRidesRollingDeckTest`, `VSCrewInteriorBoardingTest`, `VSPilotSeatTakenWhileOfflineTest`,
`VSCrewRelogPersistenceTest`, `VSDeckCaptureAndDismountTest`; server: `VSItemOnADeckTest`, `VSLivingBodyOnADeckTest`.
**No test found** for: `shipUuidOfDurableId` and its rebind; `flightComputerOfNamedShip`; `carryHeldBodies`;
`DeckHold`'s give-up and ship-gone ends.

## Open questions

- Should the facade's positional forms be removed (their id-keyed twins exist) — or is a first-contact use
  for them still intended? The comment at `VSIntegration.java:1307` says they are gone.
- Is `VSFlightBackend` to be deleted, or is it the intended seam for force application when the controller
  mixin moves behind the port (C11 PORT-11)?
**Bug leads (by reading)**
- Two positional nearest-ship lookups still run in production: `VSShipCrosser.java:243` (`flightComputerAt`)
  and `VSShipCrossingOps.java:408` (`unparkShipAt`) go through `VSBridge.nearestQueryableShip`
  (`VSBridge.java:1010`). A second ship or a blockless remnant nearer the probe point is searched or unparked
  instead. The departure parks by name, and a re-cut that finds no ship of its name takes no snapshot.
- The rocket assembler asks `VSIntegration#builtTier2ShipRefusal` before it hands the craft over
  (`TileRocketAssemblingMachine.java:860`), so an over-size or past-reach build is refused with the "ship too
  large" status for both `TOO_LARGE` and `REACH_EXCEEDED` (engine side in [valkyrienskies](./valkyrienskies.md)).

**Doc drift found while mapping** (code first, doc second)
- C11 PORT-3 counts `VSIntegration` at 966 lines (now 1636); PORT-4 and the javadocs at `VSBridge.java:39`,
  `VSIntegration.java:1123` cite the deleted `isAvailable()`; PORT-5 names `setShipsPermanentlyLoaded` and
  PORT-8 a nearest-ship command family, none of which exist in `src/`; PORT-2/9/13 line numbers are stale.
- C7 cites `DeckHold.java:473` for `msg.deckhold.lost`; it is at `:469`.
