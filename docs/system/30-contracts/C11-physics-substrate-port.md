---
id: C11
covers: the Stellurgy↔physics-substrate boundary — which code may name engine types, the port's operation inventory (the engine-version migration map), id-vs-positional ship resolution, and optional-capability soft-fail
confidence: mostly [V] — the boundary is BUILT and compiler-enforced today; the version-agnostic and optional-capability clauses are [A] (one backend exists)
owner-subsystem: (none — cross-cutting; the port is integration/vs/{VSBridge,VSIntegration,VSFlightBackend}, entity/IFlightBackend, plus tile/TileAdvancedFlightComputer (the force-controller callback))
see-also: [C9 (ship-control), C10 (ship-stats — STAT reads mass over this port)]
---

# C11 — Physics-substrate port contract, clauses PORT-1..16

`PORT-n` are permanent anchors: never renumber, never reuse. VS is a swappable substrate behind
a Stellurgy-owned port; no new Stellurgy↔VS coupling bypasses it.

Unlike C9/C10 this is **not** a design-stage contract — the boundary already exists and is enforced
by the compiler. Its job is therefore (a) to make the containment invariant *checkable* rather than
remembered, and (b) to be the **engine-version migration map**: every operation Stellurgy needs from any
physics substrate, in one place, so a future backend swap has a finite, known surface.

**Terms.** **substrate** = the physics engine (Valkyrien Skies today, vendored in-tree at
`valkyrienskies/`, imported from tag `1.12.2-1.1.7`, `valkyrienskies/NOTICE`) `[V]`.
**port** = the Stellurgy-owned code permitted to name substrate types. **facade** = `VSIntegration`, the
Stellurgy-facing API that carries no substrate types. **business logic** = everything else (space/, crew,
tiles, events, GUI, commands). **ship id** = the substrate's ship identity as a string, read off the
ship's REGISTRY RECORD (`VSIntegration.shipIdOfBlock`; bridge `VSBridge`) `[V]` — and it
IS Stellurgy's own durable `shipId` (C10), the same value, not a second one (PORT-13). **simulated** =
the ship has a physics object, which the substrate builds only while a player is within its load
distance; a ship that is not simulated is still named, still has a persisted transform, and its chunks
may be loaded and ticking (PORT-16).

## Clauses

**Containment — who may name substrate types**

- **PORT-1** `[T][SYS]` Only four roles REFERENCE a substrate type (`org.valkyrienskies.*`) in the
  Stellurgy main classes: the port package (`integration/vs/`), the
  mixins that weave into substrate internals (`mixin/`), the mod entry point that registers the
  integration (`Stellurgy.java`), and the ONE tile the engine calls back into
  (`tile/TileAdvancedFlightComputer`, the force-controller callback). A reference is anything that puts
  the type in a class's constant pool — an import, a fully qualified name, or a field or method signature
  that carries it — so a test probe reaches the substrate through a port method too
  (`VSIntegration#sendShipIndexEntry`). A name in a string literal handed to a class loader is outside
  the rule. Pinned by `VSBoundaryContainmentTest#physicsEngineTypesStayConfinedToThePortAndMixins`, which
  reads every compiled Stellurgy main class, asserts by ROLE (not a file list) and carries an
  instrument-fire control (the bridge must be seen referencing substrate types). (The test source set
  names engine types freely; the rule is about the mod.) FOR: design decision: VS is a swappable substrate behind a Stellurgy-owned port.
- **PORT-2** `[V][SYS]` The bridge is **package-private** — `final class VSBridge`
  (`integration/vs/VSBridge.java`), referenced only from classes of its own package (the facade
  `VSIntegration` and the port's hull / mass classes). Business logic therefore *cannot* call it even by
  accident; PORT-1 is enforced by the compiler, not only by review. FOR: design decision: VS is a swappable substrate behind a Stellurgy-owned port.
- **PORT-3** `[T][SYS]` The facade carries no substrate types: `VSIntegration`'s compiled classes
  reference none — not by import, not by a fully qualified name, and not through the return or parameter
  type of a bridge member it calls, so a bridge member the facade calls answers in Stellurgy or JDK types
  (`VSBridge#isShipRegistered` answers the boolean the facade exposes). The rule is stated in the
  bridge's own javadoc (`VSBridge.java`): *"Every reference to an `org.valkyrienskies.*` type lives in
  this package's bridge classes, never in `VSIntegration`."* Pinned by
  `VSBoundaryContainmentTest#theFacadeReferencesNoSubstrateType`. FOR: design decision: VS is a swappable substrate behind a Stellurgy-owned port.
- **PORT-4** `[V][SYS]` The substrate is compiled into the Stellurgy jar (vendored under `valkyrienskies/`,
  `build.gradle:175`); it is not an optional dependency, and the facade offers no presence query
  (`VSIntegration.java:40-48`). A build without it fails at class load, where the cause is legible; no
  business logic branches on its presence. FOR: design decision: VS is a swappable substrate behind a Stellurgy-owned port.

**Operation inventory — the migration map**

- **PORT-5** `[V][SYS]` The port surface is the following operation groups; a backend swap must supply all
  of them and nothing else. (Signatures in `VSBridge`; the Stellurgy-facing names are `VSIntegration`'s.) FOR: design decision: VS is a swappable substrate behind a Stellurgy-owned port.

  | group | operations (examples; the exact set is `VSBridge`'s non-private members) |
  |---|---|
  | frame conversion, entity-keyed | `toShipFrame`, `toWorldFrame`, `rotateToShipFrame`, `rotateToWorldFrame` |
  | frame conversion, **id-keyed** | `toShipFrameFor`, `toWorldFrameFor`, `rotateToShipFrameFor`, `rotateToWorldFrameFor`, **`renderToWorldFrameFor`** |
  | attitude / transform reads | `getShipAttitude`, `shipAttitudeAt`, `shipAttitudeForId`, `shipWorldPosition`, `seatWorldPosition`, `shipDownDirection`, `hullAboutPosition` (registry-read reach of a named hull about its position: bounding radius and depth of its lowest point) |
  | velocity reads | `shipLinearVelocity` (blocks/second), `shipVelocityAtPointFor` (blocks/**tick** — converted in the port; there is no per-second variant), `shipAngularVelocityById` |
  | ownership / identity | `shipIdOfBlock` (THE block→ship entry point, PORT-16), `isBlockInShipyard`, `isShipyardRemnant`, `shipIdsAt`, `shipyardBoundsAt`, `subspaceStayRegion`, `shipBlockCount` |
  | kinematic transform-set | `teleportShipToByUuid` (guard-flag recipe — see PORT-9) |
  | lifecycle / assembly | `assembleTier2Ship`, `assembleBuiltTier2Ship`, `parkShipAt`, `unparkShipAt`, `declareDeparture`, `loadAllShipsCounted`, `loadShip`, `ensureShipPhysicsEnabled`, `discardShip` |
  | substrate configuration | `shipYPositionMaximum(World)`, `coverShipAltitudeBand(World, floor, ceiling)` (per-world band, not config statics), `simulatedSecondsPerTick()`, `shipUnloadDistance()` (process-wide config reads) |
  | entity association | `clearEntityShipAssociation`, `entityShipMovementData`, `transformConsistency` |
  | capability query | `hasShipSupport` |
  | force / flight application | `IFlightBackend.applyFlightState`, `ownsTransform` |

- **PORT-6** `[V][SYS]` The port distinguishes the substrate's **render** transform from its **tick**
  transform (`renderToWorldFrameFor`, `VSBridge.java`). Any operation whose result is compared
  against something client-rendered must say which transform it used; the two diverge on a moving ship. FOR: design decision: VS is a swappable substrate behind a Stellurgy-owned port.

**Ship resolution — id, not position**

- **PORT-7** `[V][SYS]` Read/convert operations expose an **id-keyed** variant (the `…For` family).
  Positional resolution is the MINTING event at first contact only; per-tick consumers resolve by id.
  Rationale: positional first-match is non-deterministic under overlapping ship AABBs. FOR: PORT-13.
- **PORT-8** `[T][SYS]` The **command and state-read** family is id-keyed — `pushShipById`, `spinShipById`,
  `shipStateById`, `shipAngularVelocityById`, `enableShipPhysicsById` — and **every caller is
  in `command/test` (the probe command core and its `*Verbs` classes)**: zero production callers. It is a **probe surface**, not a
  production hazard. The one positional lookup left, `VSBridge.shipUuidNear`, answers only for a PARKED
  ship (a parked ship does not move, and hyperspace lanes are 2048 blocks apart, so a radius well under
  half that spacing admits no neighbour). A PRODUCTION command path must be id-keyed (PORT-7); adding
  a production caller of the probe family is a violation of this clause. Pinned on the compiled classes,
  facade and bridge both, by `VSBoundaryContainmentTest#theProbeFamilyHasNoProductionCaller`. FOR: PORT-13.

**Wrapping substrate operations**

- **PORT-9** `[V][SYS]` A port operation that WRITES substrate state must reproduce the substrate's own
  write-recipe, not compose it from public setters: a naive `setShipTransform` is silently overwritten
  by the physics loop in the same tick — the working recipe needs the force-transform guard flags,
  copied from the substrate's own `MainCommand.teleportShipToPosition` (`teleportShipToByUuid`,
  `VSBridge.java`). Disassemble the upstream recipe before wrapping. The write's own precision is a
  TRANSFORM precision, not a pos precision: the substrate adopts the written transform exactly and
  holds it through the first physics steps after the adoption `[T]` (measured 2026-12-19 through the
  physics thread's own adoption records), then re-anchors the transform's centre onto the craft's
  game-tick centre of mass at the first post-resume step — a re-parameterisation that leaves the
  matrix, and every block placement it defines, exactly where the write put it and moves only the
  reported pos, by the rotated difference of the two centres (`PhysicsCalculations.java:114-124`,
  `:152-162`). A caller that needs sub-block placement after a hard teleport therefore computes
  through the transform (`to-world`/`to-ship`), never by mixing a pos read from before the resume
  with matrix reads after it. The ship also comes out **parked with the handbrake set** (`parked`,
  `VSBridge.java:1183`) so the parking survives the flight computer's every-tick enable — the
  enable path refuses a parked craft (`VSBridge.ensureShipPhysicsEnabled:600-606`; MECH-VSI-06
  owns the law), which makes the recipe's "caller re-enables a tick later" an explicit UNPARK,
  never a side effect of the computer ticking. FOR: design decision: VS is a swappable substrate behind a Stellurgy-owned port.
- **PORT-10** `[T][SYS]` Substrate physics runs **off the main thread**, and the substrate updates ship mass /
  centre-of-mass / MOI **incrementally on every block change** (`MixinChunk.java` →
  `ShipDataMethods.onSetBlockState` → `BasicCenterOfMassProvider`). Stellurgy keeps no second mass
  accumulator beside it: its own mass frame reaches the physics record only through the one boundary writer
  `ShipInertiaWriter` as the authority over the engine's deltas (C10 STAT-20), and C10's stat vector is a
  Stellurgy-facing VIEW, not a physics input. The one-writer half is pinned on the compiled classes by
  `VSBoundaryContainmentTest#onlyTheBoundaryWriterSetsThePhysicsInertiaRecord`; the threading and the
  incremental update are the substrate's `[V]`. FOR: design decision: VS is a swappable substrate behind a Stellurgy-owned port.

**Version-agnosticism & optional capabilities**

- **PORT-11** `[A][SYS]` A capability Stellurgy wants from the substrate is FIRST an explicit port addition, then a
  backend implementation — never a reach-in from the call site. This is what keeps a version migration a
  backend swap. **Precedent, and the standard for when an interface is warranted**: `IFlightBackend`
  (`entity/IFlightBackend.java`) was extracted because a SECOND implementation genuinely exists
  (legacy entity-move vs ship-physics) `[V]`. A single-implementation interface is ceremony;
  extract when the second backend arrives. FOR: design decision: VS is a swappable substrate behind a Stellurgy-owned port.
- **PORT-13** `[V][BEH]` **ONE SHIP, ONE IDENTITY.** A craft's substrate identity IS the durable name its
  own flight computer carries; there is no second value and no translation. Enforced at the single
  assembly entry point — `VSIntegration.assembleTier2Ship(world, pastedSnapshot, x0, y0, z0)`
  (`VSIntegration.java`) SCANS the footprint for the flight computer, anchors there, reads
  `TileAdvancedFlightComputer.getOrCreateShipId()` and passes it down as BOTH the identity and the
  durable name. A footprint with no flight computer is REFUSED (loud log, null): blocks with no
  computer are not a tier-2 craft, and one assembled nameless would take a substrate-minted id
  nothing else in the game knows. **The signature is the mechanism**: it takes no anchor and no identity
  (each would be a way for a caller to break the equality without seeing that it had) and no extent — the
  extent is DERIVED from the snapshot every caller has just pasted `[V]`, never passed, so there is no
  second place for the snapshot's own layout to be wrong (an anchor on a deck block would return two ids
  for one ship — maintainer ruling 2026-09-11). A name that must cross a world boundary crosses IN THE
  BLOCKS, including the restored-transit paste, which therefore mints no fresh identity. A name already
  held by a LIVE ship refuses the assembly at the bridge (`VSBridge#assembleTier2Ship`) rather than take a
  substrate-minted uuid. "Is this craft in this world" is one registry lookup by that id,
  `VSIntegration#registeredShipUuid`; there is no index and no field beside the record's uuid. The identity
  half is pinned by `TierTwoCraftFlightModelGroupTest#anAssembledCraftIsKnownToThePhysicsByTheNameItsFlightComputerCarries`
  (the naming announcement's substrate id against the name read off the computer aboard). The REFUSAL
  of a footprint with no flight computer is not: no production path reaches it — the assembler sends a
  build with no computer to the rocket tier, and a crossing pastes the computer it carries.
- **PORT-14** `[V][BEH]` **A SHIP IS THE BLOCKS THAT WERE PASTED.** The same footprint PORT-13 scans for the
  flight computer BOUNDS the substrate's block search: `assembleInFootprint` builds it from the
  snapshot's own extent (`VSIntegration.java`), the bridge queues it with the spawn
  (`VSBridge.java`), and the search does not expand outside it (`SpatialDetector.java`) — so a
  neighbour neither joins the ship nor counts toward the substrate's size cap. The footprint is a
  REQUIRED argument of the one queueing method (`WorldServerShipManager.java`); the substrate has no
  unbounded player-assembly path. The search is 26-connected
  (`WorldServerShipManager.java`, `checkCorners = true`), which is why the footprint bound is
  needed: a diagonal neighbour (snow on a pad's rim, foliage) would otherwise take the pad, tower,
  builder and plug with the ship. The "neither joins" half is pinned by
  `TierTwoCraftFlightModelGroupTest#aShipAssembledOnASnowedOnPadLeavesTheLaunchSiteBehind`, red-witnessed
  with the bound disabled; the size-cap half (a neighbour larger than the cap does not refuse the craft
  beside it) has no test.
  **There is no assembly lift, no cut and no snapshot copy:** the
  assembly (`ship/assembly/ShipAssembly#build`, which the assembler calls with its scanned region) hands
  that region
  to `VSIntegration.assembleBuiltTier2Ship`, which FITS it to the
  non-air blocks itself (`fittedToBlocks`) and leaves the world as built for the substrate to relocate,
  so the caller does no extent arithmetic and nothing is copied. The snapshot entry
  (`assembleTier2Ship`/`pasteTier2Ship`, footprint from the snapshot's size) stays for crossings and
  probes, which have a pasted snapshot anyway. A ship's flight computer is at its built address — `#anAssembledShipStaysWhereItWasBuilt` `[T]`, measured
  offset (0,0,0) and a resting hull moving 0.0 blocks over 41 ticks.
  **A refusal is decided at the press, not dropped at the drain.** The substrate's drop rule is ONE
  method (`WorldServerShipManager.refusalOf`), read by the drain and by `refusalFor`, which runs the same
  search on the world as it stands; the facade asks it through `VSIntegration.builtTier2ShipRefusal`
  before handing a craft over, and the assembler shows `SHIP_TOO_LARGE` (or `FAIL_CUT` when the snapshot
  holds no flight computer) instead of "finished" and no ship `[V]`. Test gap: no test pins the
  `SHIP_TOO_LARGE` refusal, because seeding the substrate's size limit needs a harness probe that writes
  that configuration field through its declared writer. The substrate's other refusal, bedrock, cannot
  arise on this search: `FIND_ALL_BLOCKS` takes every block but air and fluid, bedrock included `[V]`.
- **PORT-15** `[V][BEH]` **A LOADED SHIP HOLDS ITS CHUNKS.** While a ship's physics object lives, every
  chunk of its claim stays in the world, whoever is or is not in that world; it is released only by the
  ship unloading. "Loaded" therefore means the whole ship — its simulation, its blocks and its ticking
  tiles — never a physics object over chunks the world has dropped. The physics object reads its blocks
  from its OWN references to the claim's `Chunk` objects, taken once at load
  (`ClaimedChunkCacheController.java`) and used by collision, water and mass; a claim chunk the world
  drops behind it splits the ship in two — physics keeps the dropped object, the world re-loads a new one
  at the next access, edits land in the new one, and the tiles in it stop ticking. **Mechanism**: the
  substrate's one chunk-provider hook (`MixinChunkProviderServer.preTick`) takes every chunk named
  by `WorldServerShipManager.getHeldShipChunks` — the claims of the loaded ships and of the ships
  loading in the background — out of the provider's unload set at the head of each tick; a ship that
  unloads queues its claim (`PhysicsObject.unload`) and leaves `loadedShips` in the same pass
  (`WorldServerShipManager.java`), so the next tick no longer holds it. The claim chunks also live in
  the player chunk map — the substrate injects each into a `PlayerChunkMapEntry` held by the ship's
  watchers (`ClaimedChunkCacheController`) — and vanilla's own chunk-distance decisions over those
  entries (random-tick eligibility at 128 blocks through the chunk iterator, chunk-send ordering)
  measure the watching player through `ChunkPos.getDistanceSq`, which `MixinChunkPos` overwrites
  ship-aware: past a 100000 vanilla distance it transforms the player into subspace, so a watcher
  aboard counts as near the ship's shipyard chunks and they tick as terrain
  (`valkyrienskies/src/main/java/org/valkyrienskies/mixin/util/math/MixinChunkPos.java:37-70`) `[V]`.
  **And an unloaded ship's chunks
  LEAVE.** One queueing does not unload a chunk: the provider unloads at most a hundred a tick, any
  access in between clears the chunk's mark, and a visited entry without its mark is dropped from the
  queue still loaded — so a ship released together with many others (their claims are 225 chunks
  apiece) kept the chunks the first hundred did not reach, its tiles ticking in them unsaved, while it was
  reported unloaded. The manager therefore remembers the claim of every ship it unloads and, in the same
  hook, after the hold, queues again each of those chunks still in the world, until it has left, a ship
  holds it again, or the provider refuses to drop it (`WorldServerShipManager.requeueReleasedChunks`)
  [T `HyperdriveTest#anUnloadedShipsChunksLeaveEvenWhenReachedBeforeTheSweep`].
  **Why the hook is needed at
  all**: nothing else holds these chunks, and the default config only hides it — the substrate loads a
  ship only with a player near it in the same world, and a player's presence stops vanilla's mass unload.
  Without one, a world whose provider forbids respawning queues EVERY loaded chunk for unload on every
  tick (`PlayerChunkMap#tick`), which is a space slot holding a permanently loaded ship
  (`VSConfig.SHIP_LOADING_SETTINGS.permanentlyLoaded`, the probe's `vs permaload`) and nobody in it.
  A hook that held only the background claims would let such a ship keep its tiles only where
  something happened to touch their chunk every tick: measured on a settled 25-block craft, 691 chunks of
  its slot dropped at 100 a tick, the AFC's chunk alone surviving. The HOLD is UNPINNED: maintainer ruling
  2026-10-07, *"не user-facing поломка, а херовый контракт"* (not a user-facing breakage but a bad
  contract) — fixed without a red test.

- **PORT-16** `[T][SYS]` **ONE ENTRY POINT FOR A BLOCK'S SHIP, AND IT READS THE RECORD.** "Which ship is
  this block part of" has exactly one answer in the facade, `VSIntegration.shipIdOfBlock`,
  and it is read off the ship's REGISTRY RECORD (`VSBridge.shipIdOfBlock`,
  `ValkyrienUtils.getShipManagingBlock` → `QueryableShipData.getShipFromChunk`), never off a physics
  object. **There is no "unnamed ship"**: a spawn injects the claim's chunks and registers the record
  in one synchronous pass on the game thread (`WorldServerShipManager.spawnNewShips`), and a load finds
  the record in the world's saved data before any of the ship's chunks arrive — so for every block of
  a real ship the record answers from the first tick that block's tile can run. Its `null` means "no
  ship owns this block", never "nobody is near" — and never "the lookup failed": the substrate's own
  invariant failures (a world with no ship registry, two records on one chunk) are thrown to the caller,
  not answered as `null`. FOR: INV-SHD-25.
  - **Motion is a separate question, asked of the id.** Whether a ship is SIMULATED (has a physics
    object) is answered by the id-keyed operations — `toWorldFrameFor` and its family (PORT-7),
    `null` while there is no physics object. A caller that needs a pose asks one of those; it never
    reads "no ship" off a physics-object lookup. *Until 2026-10-07 the facade carried two
    physics-object lookups beside the record one (`shipIdManagingBlock`, `shipIdOwningBlock` — one
    lookup under two names) and 15 call sites in `src/main` went through them — 14 asking identity
    alone and one (`AboardBodies.release`) asking identity and motion in one null — so every one
    answered "no ship" for a hull nobody was near. Both are deleted.*
  - **A shipyard block no record claims is a REMNANT, not a ship** — what a finished hull leaves when
    its record is collected while unloaded (`VSShipCrosser.disposeParkedLane` →
    `releaseShipIfNothingLoaded` → the record sweep in `WorldServerShipManager.tick`, which deletes
    chunks only for a loaded hull). Its coordinates are a shipyard address with no place in the world,
    and the remnant decision is one method, `VSIntegration.isShipyardRemnant`: the weapons layer
    withholds a remnant's world position (`TurretFireControl#isRemnant`, weapons MECH-GUN-46) and the
    shield layer frames it never-ready and keeps its emitter idle (shields MECH-SHD-24, INV-SHD-25).
    The per-tile "wait until named" gates and the `isOnUnnamedShip` predicate are retired
    (2026-10-07): the state they waited out does not occur.
  Pinned by `UnsimulatedHullGroupTest#anEmitterAboardAHullNobodyIsNearIsStillThatHullsShield`.

- **PORT-12** `[A][SYS]` AStellurgy feature MAY depend on a capability the current backend lacks, provided the port
  exposes a **capability query** (`hasShipSupport` is the built instance, in `VSBridge` `[V]`), Stellurgy
  gates on it at ONE point, and the fallback is a **COMPLETE** behaviour — never a half-state another
  system can silently assume away. Cheapest correct case: the fallback IS the baseline it replaces — a
  substrate without hull-against-hull collision lets ships pass through each other, which breaks nothing.
  Hull collision itself is a SUBSTRATE capability, solved inside the substrate's own physics step beside its
  terrain contacts (built: valkyrienskies MECH-VSK-17), so a backend swap brings its own and the port carries only
  the query. The terrain solidity those contacts read is an octree seam on vanilla's own block storage:
  `MixinBlockStateContainer` maintains a solid and a liquid bit octree on every
  `BlockStateContainer.set` (`valkyrienskies/src/main/java/org/valkyrienskies/mixin/world/chunk/MixinBlockStateContainer.java:31-47`),
  the octrees the collider's terrain contacts and the water tasks walk `[V]`. FOR: design decision: VS is a swappable substrate behind a Stellurgy-owned port.

## Known violated / residue

- **Naming is inconsistent across the attitude readers** — `getShipAttitude(World, BlockPos)` (the only
  `get`-prefixed member), `shipAttitudeAt(World, x,y,z)` and `shipAttitudeForId` are three conventions
  for one concept. Cosmetic; it is not a semantic distinction.
- **No interface over the bridge surface.** Deliberate, per PORT-11 — one backend exists.
