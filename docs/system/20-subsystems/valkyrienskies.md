---
id: valkyrienskies
owns: [valkyrienskies:org/valkyrienskies/]
entrypoints: [WorldServerShipManager#tick, VSWorldPhysicsLoop#run, EventsCommon#onWorldTickEvent, WorldServerShipManager#queueShipSpawn, MoveBlocks#copyBlockToPos, QueryableShipData]
depends-on: [space-model (WorldRuntime, AtmosphereDensity, FreeFlightPhysics), structural-damage (DamageState carry), api-public (Constants.modId), mixins-asm-coremod]
depended-by: [integration-vs, hyperdrive, space-model, crew, ship-combat, client-render]
contracts: [C11, C19, C1]
confidence: medium-high — lifecycle, threading and relocation read line by line [V]; collision, water, rendering and the command tree are named, not mapped
---

> **Citation convention.** `VS/` = `valkyrienskies/src/main/java/org/valkyrienskies/`. Every other path
> is relative to the repo root. Tags: `[V]` code read · `[T]` a test in `src/test/**` asserts it ·
> `[A]` inferred. Lines checked mechanically after the last edit.

## Purpose

The rigid-body engine under every Stellurgy ship. A ship is a block set cut out of a world, pasted
into a far-away **shipyard** of ordinary chunks, and posed in the world by a transform that a
per-world **physics thread** integrates. Stellurgy compiles this tree as part of its own jar and
edits it in place; this doc is the owner of the tree, and `integration-vs.md` owns Stellurgy's port onto it.

## Responsibility boundary

**Owns**: ship lifecycle (spawn, load, unload, destroy), the shipyard and its chunk claims, the
physics tick and its thread, ship↔world and entity↔ship collision, entity carrying, pose broadcast,
ship persistence, block relocation, the control-seat blocks (captain / passenger / boat chair, water pump).

**Does NOT own**: how Stellurgy resolves, names or commands a ship (`integration-vs.md`, C11 — it is the
only code allowed to import this package, [C11](../30-contracts/C11-physics-substrate-port.md)
PORT-1); what happens to a ship in space (cells, crossings — `space-model`, [space](./space/00-overview.md));
what damage a block holds (carried here, owned by structural damage); the `valkyrienwarfare.api`
interfaces (`TransformType`, `IPhysicsEntity`) — those come from a binary jar, not this tree
(`gradle/scripts/dependencies.gradle:146`) [V].

## Key types

| type | role |
|---|---|
| `ValkyrienSkiesMod` | not an `@Mod`; Stellurgy drives its pre-init/init and owns its network channels, blocks and physics pool |
| `ship_world/WorldServerShipManager` | per-world: queues, loaded-ship map, the game-thread tick; starts the physics thread |
| `ship_world/WorldClientShipManager` | client mirror: loads/unloads what the server announces, ticks interpolation |
| `ship_world/WorldShipLoadingController` | which ships a world loads, and which players watch which ship |
| `ship_world/PhysicsObject` | one LOADED ship: transforms, claimed-chunk cache, physics controllers, destroy |
| `ShipData` / `QueryableShipData` | the persisted record of a ship / the per-world indexed registry of records |
| `ship_world/VSWorldData` | what a world saves: the registry plus the chunk-claim allocator |
| `chunk_claims/ShipChunkAllocator`, `VSChunkClaim` | where the shipyard is, and the chunks a ship owns |
| `ship_transform/ShipTransform`, `ShipTransformationManager` | the immutable pose, and the tick / physics / render poses of one ship |
| `physics/PhysicsCalculations` | the rigid-body integrator for one ship (forces, torque, integration) |
| `util/multithreaded/VSWorldPhysicsLoop` | the per-world physics thread and its step order |
| `block_relocation/MoveBlocks`, `SpatialDetector` | block/tile copy between frames; flood-fill of the assembling structure |
| `collision/WorldPhysicsCollider` + `entity_interaction/EntityCollisionInjector` | ship-vs-terrain on the physics thread, and what supported the ship (`Support`); entity-vs-ship on the game thread |
| `collision/HullDistance` | a hull's signed distance to its envelope, baked into a grid, and its surface points (INV-VSK-17..20); what every collider meets a hull by |
| `collision/ShipPairCollider` | ship-vs-ship: the encounters of a world's ships, their contacts both ways (INV-VSK-27), and their meetings (INV-VSK-29) |
| `collision/ContactIslands` | which ships are solved together in a step, and their one solve each (INV-VSK-25, -26) |
| `collision/ContactSolve` | the contact solve itself, one body or two per contact (INV-VSK-14..16, -24, -26) |
| `entity_interaction/EntityDraggable` | carries entities with the hull they stand on |
| `EventsCommon` | Forge-bus glue: manager creation, the world-tick drive, pose send, shipyard guards |
| `mixin/**` (`mixins.valkyrienskies.json`) | the vanilla seams: `World`, `Chunk`, `Entity`, `ChunkProviderServer`, `WorldBorder`, net handlers, rendering |

## Mechanics

### MECH-VSK-01 — Hosted, not a mod
There is no `valkyrienskies` mod container: Stellurgy's lifecycle handlers call this class's pre-init,
init, post-init and server-start; its `@EventBusSubscriber` handlers and `@SidedProxy` are owned by
Stellurgy's modid [V] `VS/mod/common/ValkyrienSkiesMod.java:53-57`, `:96-97`, `:140-143`, `:191-200`. Its
mixin config rides in beside Stellurgy's [V] `src/main/java/dev/stannismod/stellurgy/asm/StellurgyPlugin.java:37`,
`required: true` [V] `src/main/resources/mixins.valkyrienskies.json:2`. The pre-init and init each throw on a
second call [V] `ValkyrienSkiesMod.java:141-143`, `:194-196`. Three network channels (`valkyrien_skies`,
`valkyrien_piloting`, `vs_ship_transforms`) are created in pre-init [V] `:211-221`. Registry domain is split:
tile entities register as `valkyrienskies:…`, blocks and items as the host's `stellurgy:…`, while assets sit
under `assets/valkyrienskies/` — so VS blocks have no model at the domain the client looks in [V] `:241-246`,
[T] `src/test/java/dev/stannismod/stellurgy/test/unit/VendoredAssetDomainTest.java:87` (pins the *wrong* state; fixing the bug turns it red).

### MECH-VSK-02 — A ship is two stores
A **record** (`ShipData`: uuid, name, pose, AABB, velocities, inertia, claim, block set, force positions,
Stellurgy's durable id) lives in the per-world registry; the **blocks and tile entities** live as ordinary
chunks at shipyard coordinates, saved in the world's region files. The record is saved by a world
capability; the chunks by vanilla [V] `VS/mod/common/ships/ShipData.java:35-82`, `VS/mod/common/capability/VSCapabilityRegistry.java:32-36`,
`VS/mod/common/ships/chunk_claims/ClaimedChunkCacheController.java:104`. A **physics object** (`PhysicsObject`)
exists only while a ship is loaded; destroying a record never needs one (MECH-VSK-07).

### MECH-VSK-03 — The shipyard and the claim
Ship N's claim is centred at chunk `(CHUNK_X_START, 3200·N)` — one fixed strip in +Z; the cursor only ever
advances and is saved [V] `VS/mod/common/ships/chunk_claims/ShipChunkAllocator.java:47-50`, `:84-86`. A claim
is exactly 15×15 chunks (radius 7), written as a literal in three places [V]
`VS/mod/common/ships/ship_world/WorldServerShipManager.java:210`, `VS/mod/common/ships/chunk_claims/VSChunkClaim.java:67`,
`VS/mod/common/ships/chunk_claims/ClaimedChunkCacheController.java:46`. "Is this chunk shipyard" is a
**half-plane** (`x ≥ CHUNK_X_START − 1599 ∧ z ≥ −1599`), not the claimed strip [V] `ShipChunkAllocator.java:58-60`.
Three vanilla seams honour that predicate: the world border lets every shipyard position through, terrain
population is cancelled there, and a player teleport into it is redirected to the ship's world position or cancelled [V]
`VS/mixin/world/border/MixinWorldBorder.java:17-22`, `VS/mixin/world/chunk/MixinChunk.java:75-81`,
`VS/mixin/network/MixinNetHandlerPlayServer.java:61-86`. `CHUNK_X_START` was raised for Stellurgy's cell geometry
(its javadoc pairs it with `GalacticCoord.CELL`) and the saved cursor does not follow a change [V] `ShipChunkAllocator.java:26-46`.

### MECH-VSK-04 — Assembly is a queued, game-thread cut-and-paste
`queueShipSpawn(record, pos, finder)` only queues [V] `WorldServerShipManager.java:536-539`. The queue is drained by
`spawnNewShips()` inside the manager tick, on the game thread [V] `WorldServerShipManager.java:167`, `WorldServerShipManager.java:182-377`.
For each entry: drop this uuid's own blockless remnant, throw if a *loaded* holder of the uuid remains
[V] `WorldServerShipManager.java:187-190`; flood-fill from the infuser, refused when over `maxDetectedShipSize` or touching bedrock,
reported only to stderr [V] `WorldServerShipManager.java:191-208`, `VS/mod/common/ships/block_relocation/ShipSpawnDetector.java:52-53`;
give the record a 15×15 claim [V] `WorldServerShipManager.java:209-219`; copy each block and tile entity into fresh `Chunk` objects at
`src + (claimCentre − infuser)`, carrying its damage record and updating mass/inertia [V] `WorldServerShipManager.java:233-302`; sweep
the damage records of the holes between blocks, within a margin of 8 blocks around the found blocks [V] `WorldServerShipManager.java:42`,
`WorldServerShipManager.java:308-314`; delete the sources and relight [V] `WorldServerShipManager.java:319-360`; inject the new chunks
straight into the chunk provider's map [V] `WorldServerShipManager.java:361-369`, `WorldServerShipManager.java:416-422`; **only then**
`addShip`, then build the `PhysicsObject` [V] `WorldServerShipManager.java:371-374`. A tile entity implementing `IRelocationAwareTile`
builds its own copy; any other is NBT-copied with rewritten x/y/z [V] `WorldServerShipManager.java:289-298`,
`VS/mod/common/ships/block_relocation/IRelocationAwareTile.java:7-25`. `ValkyrienUtils.createNewShip` mints the record,
allocating the claim at creation, uuid caller-chosen or random [V] `VS/mod/common/util/ValkyrienUtils.java:164-190`.

### MECH-VSK-05 — The manager tick: one fixed order, driven by the world tick
`WorldTickEvent` END calls `physObjectWorld.tick()`, then the pose send, then entity carrying [V]
`VS/mod/common/EventsCommon.java:247-251`. Order inside the tick [V] `WorldServerShipManager.java:101-180`:
(1) destroy loaded ships that want it; (2) collect unloaded records that are dead or blockless; (3) drain the spawn
queue; (4) decide load/unload by player distance; (5) drain load/unload queues; (6) tick every loaded ship;
(7) send watcher updates; (8) publish the thread-safe ship list. The client has its own, shorter tick, run from the
client tick event [V] `VS/mod/client/EventsClient.java:100`, `VS/mod/common/ships/ship_world/WorldClientShipManager.java:44-52`.
The managers are created on `WorldEvent.Load` through a mixin-added field on `World` [V] `EventsCommon.java:282-292`,
`VS/mixin/world/MixinWorld.java:481-492`.

### MECH-VSK-06 — Load and unload follow the nearest player
A ship with no physics object is queued for an **immediate** load if a player is within `loadDistance`, else for a
**background** load within `loadBackgroundDistance` (or always when `permanentlyLoaded`); a loaded ship is queued to unload
beyond `unloadDistance` [V] `VS/mod/common/ships/ship_world/WorldShipLoadingController.java:36-56`. Immediate load builds the
`PhysicsObject`, whose constructor synchronously loads all 225 claim chunks on the game thread [V]
`WorldServerShipManager.java:450`, `ClaimedChunkCacheController.java:96-129`. Background load only asks the chunk provider for the
claim's chunks, and a chunk-provider mixin keeps them out of the drop set [V] `WorldServerShipManager.java:485-493`, `VS/mixin/world/gen/MixinChunkProviderServer.java:27-32`.
A request already satisfied — load of a loaded ship, unload of an unloaded one — is a no-op on the server [V] `WorldServerShipManager.java:440-443`,
`WorldServerShipManager.java:472-474`, `WorldServerShipManager.java:504-506`,
[T] `src/test/java/dev/stannismod/stellurgy/test/server/SpaceSlotVsShipPersistTest.java:113`; on the client it logs an error and continues [V] `WorldClientShipManager.java:59-62`, `WorldClientShipManager.java:85-88`.
The distances are config (`tunable`); their defaults are ordered watch < load < unwatch < unload [V] `VS/mod/common/config/VSConfig.java:154-174`.

### MECH-VSK-07 — Disposal: dead means discard, empty means collect
A loaded ship is destroyed when its record is **dead**, its block set is empty, or a deconstruct state asks (aligned within 2° unless
immediate) [V] `VS/mod/common/ships/ship_world/PhysicsObject.java:229-251`. `destroyShip` tells watchers to unload its chunks, **copies the blocks
back into the world only if the ship is neither dead nor empty and the state says copy**, removes the shipyard tile entities and deletes the
claimed chunks outright [V] `:253-315`. Unloaded records get the same judgement in a second sweep, because the first only walks loaded ships;
a record that is in use (loaded, queued, or streaming) is skipped, and a null block set is "does not say", never "empty" [V]
`WorldServerShipManager.java:114-165`, `:553-559`. `markDead` is transient and never un-set [V] `VS/mod/common/ships/ShipData.java:99`, `:297-299`.
A crossing that cuts a ship out and re-assembles it leaves exactly one ship [T]
`src/test/java/dev/stannismod/stellurgy/test/server/VSCrossingLeavesNoShipBehindTest.java:78`.

### MECH-VSK-08 — The physics thread
Each server world starts one thread (never marked daemon), "VS World Physics Task dim N", in the manager's constructor; the loop runs a step, sleeps up to
`1/targetTps` (default 60 Hz), and idles at 100 ms when the server is down or a single-player game is paused [V]
`WorldServerShipManager.java:56-69`, `VS/mod/common/util/multithreaded/VSWorldPhysicsLoop.java:43`, `:76-122`. It dies by a flag the world-unload
event sets, after the current step [V] `:212-215`, `EventsCommon.java:294-298`. **It never sees a ship the game thread has not published**:
each step reads the immutable list the manager built at the end of its last tick [V] `VSWorldPhysicsLoop.java:126`,
`WorldServerShipManager.java:179`. Ships step only after 20 existing ticks, with physics enabled and a surrounding chunk cache [V]
`VSWorldPhysicsLoop.java:133-137`, `PhysicsObject.java:51`, `:441-443`. Step order [V] `VSWorldPhysicsLoop.java:124-157`, `:162-206`: recurring and queued tasks;
per ship, `rawPhysTickPreCol` (forces) and the water cache; the water tasks fan out on the pool (`threadCount` threads, built in
pre-init); then the collision: every ship's terrain search and every encounter of two ships fan out on the pool, and each island of ships
joined by contacts is solved as one, the islands on the pool too (MECH-VSK-17); `rawPhysTickPostCol` integrates — the pose turns
by any non-zero angular velocity, however slow; only an exact zero, which has no axis, is skipped [V]
`PhysicsCalculations.java` (`integrateAngularVelocity`). A step that produces
velocity² > 50 000 or a non-finite value freezes the ship and clears its velocities [V] `VS/mod/common/physics/PhysicsCalculations.java:99-109`, `:131-137`.
Per-ship exceptions are caught and printed, never rethrown [V] `VSWorldPhysicsLoop.java:177-179`, `:202-204`.

### MECH-VSK-09 — Forces: block controllers and Stellurgy's environment
Each step, in priority order, every registered `IPhysicsBlockController` gets `onPhysicsTick(ship, calc, dt)` — **on the physics thread**; this is
the seam Stellurgy's flight computer uses (the Stellurgy side is `integration-vs.md`) [V] `PhysicsCalculations.java:182-188`,
`VS/mod/common/physics/IPhysicsBlockController.java:15-16`. Controllers are keyed by position: a tile re-created by a chunk reload replaces
its stale predecessor instead of joining it [V] `PhysicsObject.java:209-214`, `VS/mixin/world/chunk/MixinChunk.java:45-56`. Gravity, force- and
torque-providing blocks follow [V] `PhysicsCalculations.java:175-238`. Two Stellurgy hooks sit inside the integrator: drag is
`FreeFlightPhysics.ambientDragFactor(AtmosphereDensity.inAtmospheres(world), dt)` — exactly 1.0 (no damping) in vacuum — and position Y is clamped to a
per-world band `[min(configLower, declaredFloor), max(configUpper, declaredCeiling)]` that Stellurgy may only widen [V] `:294-304`, `:364-372`,
`VS/mod/common/physics/ShipAltitudeBand.java:21-47`. Block mass/inertia are updated by every block change on a shipyard chunk
(MECH-VSK-11).

### MECH-VSK-10 — Frames: subspace, world, and three poses
A ship block's `BlockPos` is a **subspace** address (the shipyard); entities and everything the player sees are **world**. `ShipTransform` is an
immutable `T(pos)·R·T(−centre-of-mass)` with its inverse, applied with `SUBSPACE_TO_GLOBAL` / `GLOBAL_TO_SUBSPACE` [V]
`VS/mod/common/ships/ship_transform/ShipTransform.java:26-27`, `:59-65`. `ShipTransformationManager` holds three poses: **tick** (what the
game thread and entities use), **physics** (what the physics thread integrates; the one cross-thread field, volatile) and **render**
(client, slerped per frame) [V] `ShipTransformationManager.java:19-32`, `:163-168`, `:194-218`. Client poses are advanced from declared
velocity, not filtered toward the last packet [V] `PhysicsObject.java:138`. An entity that joins the world while standing in subspace is
transformed to world frame on join [V] `EventsCommon.java:94-119`. A ship block's position is in subspace,
an entity's in the world frame; the reference-frame design above ship level is C19.

### MECH-VSK-11 — Block edits on a ship are tracked at the chunk
A `setBlockState` on a shipyard chunk (server only) updates the record's block set, force positions and mass/inertia before the write; a
position outside the claim is an exception [V] `VS/mixin/world/chunk/MixinChunk.java:62-71`,
`VS/mod/common/ships/ShipDataMethods.java:20-38`. The ship's world AABB is recomputed from the block set each tick (server) [V]
`ShipTransformationManager.java:138-151`. Tile entities added to a shipyard chunk are registered as controllers [V] `MixinChunk.java:45-49`.

### MECH-VSK-12 — Block relocation back to the world
`MoveBlocks.copyBlockToPos` writes the block into the target chunk's storage directly (no neighbour updates, clients notified with flag 2), registers force
blocks, carries the position-keyed damage record, then copies the tile entity (relocation-aware or NBT) [V]
`VS/mod/common/ships/block_relocation/MoveBlocks.java:23-91`. It is the copy-back used by deconstruction (MECH-VSK-07); the *assembly* paste is
the inline loop of MECH-VSK-04, which has its own copy of the same steps. A per-ship **crossing** (cut here, paste elsewhere, re-assemble under the
same uuid) is composed by Stellurgy from these pieces (`integration-vs`); a damaged hull keeps its damage through it [T]
`src/test/java/dev/stannismod/stellurgy/test/server/ShipDamageSurvivesRelocationTest.java:93`.

### MECH-VSK-13 — Entities and ships: collision and carrying (game thread)
Entity movement is intercepted: `move` is re-issued with a ship-adjusted delta and the ship touched is remembered on the entity; world queries
(`getCollisionBoxes`, entity-in-AABB, ray-trace) are widened to ship space by `World` mixins [V] `VS/mixin/entity/MixinEntityIntrinsic.java:47-72`,
`VS/mixin/world/MixinWorld.java:171`, `:281`, `:306`, `:374`. Which ships an entity may touch is the ships intersecting its box grown by 1 [V]
`VS/mod/common/ships/entity_interaction/EntityCollisionInjector.java:377-380`. After the manager tick every loaded entity is offered the velocity of
the hull it last touched, **if** the touch timer has not run out (`ticksToStickToShip`, 20) **and** the body is still within 1 block of that hull's box,
and **not** within 50 ticks of that ship being teleported [V] `VS/mod/common/ships/entity_interaction/EntityDraggable.java:73-77`, `:118-122`,
`VS/mod/common/util/ValkyrienUtils.java:58`, `:325-327`, `VS/mod/common/ships/ship_world/PhysicsObject.java:53`. The "at the hull" boundary counts a body standing on the
top face [T] `src/test/java/dev/stannismod/stellurgy/test/unit/StandingOnAHullCountsAsBeingAtItTest.java:47`. The ship-vs-terrain
collider (physics thread) samples a cached `ChunkCache` of the world around the hull, not live chunks [V] `VS/mod/common/ships/chunk_claims/SurroundingChunkCacheController.java:17-43`,
`VS/mod/common/collision/WorldPhysicsCollider.java:274`.

### MECH-VSK-14 — Pose broadcast: the game tick sends, the physics thread backstops
Once per game tick, per world, each player gets ONE message carrying the pose, AABB and both velocities of the ships **that player watches** [V]
`EventsCommon.java:180-228`. If no send has happened for 60 ms (the tick has stalled while physics runs) the physics thread sends itself [V] `:140-149`,
`VSWorldPhysicsLoop.java:153-156`. The client drops a pose packet addressed to another dimension [V] `VS/mod/common/network/ShipTransformUpdateMessageHandler.java:36`,
and stores the told velocities where its consumers look [V] `:57-70`. Watchers are recomputed each manager tick by distance
(`watchDistance` in, `unwatchDistance` out); new watchers are sent the ship's chunks and a load id, leavers an unload id [V]
`WorldShipLoadingController.java:61-186`.

### MECH-VSK-15 — Persistence: CBOR in a world capability
`VSWorldData` (registry + allocator) is a world capability, written as a CBOR byte array by Jackson over **fields** (getters and setters ignored; `transient` fields
dropped by Jackson's default `[A]`, so `dead` and the registry back-pointer are not saved) [V] `VS/mod/common/ships/ship_world/VSWorldData.java:7-9`,
`VS/mod/common/capability/framework/VSDefaultCapability.java:90-101`, `VS/mod/common/util/jackson/VSJacksonUtil.java:60-67`, `ShipData.java:99`. A round trip through
a Stellurgy slot unload/reload keeps the registry [T] `SpaceSlotVsShipPersistTest.java:65`. A failed read installs an **empty** `VSWorldData` and logs at FATAL; a failed
write stores an empty array [V] `VSDefaultCapability.java:96-98`, `:108-117`. The block set and force positions are not sent to clients (`@PacketIgnore`) [V] `ShipData.java:51-63`.

### MECH-VSK-16 — Identity added by Stellurgy
`ShipData` carries Stellurgy's durable ship id beside the uuid, indexed (hash, nullable) so id→ship is one probe; two ships claiming one id is logged and answers empty [V]
`ShipData.java:100-117`, `:174-178`, `VS/mod/common/ships/QueryableShipData.java:65-71`, `:142-158`. `setStellurgyDurableIdBeforeRegistration` exists because the indexed setter
would register an unspawned ship [V] `ShipData.java:189-192`. A uuid may be re-used when a ship crosses worlds (MECH-VSK-04's remnant rule).

### MECH-VSK-17 — Ship against terrain and against ship: one contact solve per island per step, with a resting regime
The hull meets terrain, and another hull, as SHAPES, not as block pairs. When construction changes, the game thread captures
solidity and reclassifies the envelope into an immutable snapshot (`HullDistance.Snapshot`). It marks changed envelope cells
against one published grid. At the next physics step an edit affecting no more lattice nodes than one block's distance band
recomputes nodes within the band of changed cells;
larger edits or growth beyond the lattice's resolved extent queue a full bake on the physics pool. Collision keeps the preceding
complete grid until the completed bake is adopted at a step boundary. Edits arriving during a bake are compared against the grid
actually adopted, so a region marked against its predecessor cannot lose an intervening edit. A failed bake reports that the
retained grid does not represent the latest geometry [V] `VS/mod/common/collision/HullRebuild.java:54` (`publish`, `step`),
`VS/mod/common/ships/ship_world/PhysicsObject.java:454` (`bakeHullIfChanged`, `updateHullForPhysicsStep`). A craft is not physics-ready
until its first grid exists; every loaded craft's pending geometry is stepped before that readiness check [V]
`VS/mod/common/util/multithreaded/VSWorldPhysicsLoop.java` (`physicsTick`). Each collision step reads the grid once with the
physics pose [V] `WorldPhysicsCollider.java` (`tickUpdatingTheCollisionCache`). Each step the collider walks the exposed terrain blocks within a block and the hull's skin of the hull's box and
finds two kinds of contact, as one task per ship on the physics pool: a hull SURFACE POINT sunk into a solid block, pushed out along
terrain's way out (`TerrainShape.distance`, INV-VSK-21); and a point of a terrain block's CONVEX EDGE sunk into the hull, pushed out
along the hull's own normal (INV-VSK-22) — the one direction a hull tipped over an edge must be pushed. A point of either kind not yet
sunk but within the step's SKIN of what it faces — the farthest the two can close in the step, plus 0.05 — is a contact too, a GAP
(INV-VSK-33); a surface point in an open block is measured only where a solid block lies within the skin of it. A skin never
exceeds the band a hull's distance is baked to, six blocks — past the skin of two hulls closing at 300 blocks per second, the
fastest the acceptance names; at four a plate flown into a wall at 300 passed through it [V] `WorldPhysicsCollider.java`
(`HULL_BAND`). A terrain block is
solid by the same octree it always was (`Material.isSolid`, a whole cube). The contact's arm runs from the centre of mass at that
step's physics pose [V] `WorldPhysicsCollider.java` (`findContacts`, `solidWithin`), `ContactSolve.java` (`skin`).
**Ship against ship** (on unless `shipsCollide` is off): every pair of loaded physics ships whose world boxes, each grown by a block,
lie within the pair's skin of each other is an ENCOUNTER, searched as one more pool task; each hull's surface points are placed in the
other's frame and measured against its baked distance, both ways, and a point inside the other, or within the skin of it, is a contact
pushed out along the other's normal turned into the world (INV-VSK-27, INV-VSK-33), with an arm on each hull from its centre of mass at
the step's pose [V] `VS/mod/common/collision/ShipPairCollider.java` (`beginStep`, `findContacts`, `endStep`). The skin needs the
ships' velocities, so every ship is a body of the step's solve before any search runs [V] `VSWorldPhysicsLoop.java`
(`collideAndSolve`). A pair contact starts from the push it ended the previous step with while the encounter lasts.
The contacts are answered **together**, once every search of the step has run and before the step integrates: the ships joined by pair
contacts form an ISLAND, terrain joining nothing, and each island is one solve over all its ships' contacts (INV-VSK-25); islands share no
ship and are solved in parallel on the physics pool [V] `VS/mod/common/collision/ContactIslands.java` (`of`, `Island#solve`),
`VSWorldPhysicsLoop.java` (`collideAndSolve`), `WorldPhysicsCollider.java` (`findContacts`, `handleCollision`, `terrainContacts`, `settle`).
The solve is a sequential-impulse one with accumulated, warm-started impulses: every contact is visited in each pass, its total push
is moved toward what its point needs and never below zero, and a contact present in the previous step (same point — a hull surface
point by its block and index, a terrain edge point by its block and index) starts from the push it ended that step with
[V] `VS/mod/common/collision/ContactSolve.java` (`solve`). Between two hulls it is the same contact with the terrain's side made finite:
equal and opposite impulses, both hulls' effective masses, the laws applied to the relative motion (INV-VSK-24). An island is given 8 passes
up to a mass ratio of ten, four times as many for every tenfold beyond, at most 128, and stops after the first pass that moved no hull's
fastest point faster than INV-VSK-15's creep bound (INV-VSK-26); an island past a ratio of 100, the largest its passes are measured to hold,
is logged as a warning once while it stands, naming its ships [V] `ContactSolve.java` (`passCeiling`, `pastWhatItHolds`),
`VSWorldPhysicsLoop.java` (`reportIslandsPastWhatTheyHold`). A contact is one point of a step, kept once at its deepest report however
many terrain blocks reach it (INV-VSK-16) [V] `ContactSolve.java` (`Key`, `StepContacts`). Per contact:
- **restitution only for an impact** — a contact closing at or below `max(0.5, 3·|g|·dt)` blocks per engine second does not bounce
  (INV-VSK-14); one closing faster leaves at 0.52 of its closing speed;
- **a gap closes no faster than itself** — a gap (depth below zero) asks its point to close it in the step and no faster, with no
  position correction and no bounce of its own; a gap whose row pushed — the solve stopped the point at the surface — hands the speed it
  closed at to the same contact in the next step, which bounces on it as an impact (INV-VSK-34) [V] `ContactSolve.java` (`solve`,
  `Contact#carryOver`);
- **position correction** — a sunken point is asked to separate at 2 × its depth per second;
- **Coulomb friction with a static cone** — friction up to 0.74 × the contact's push stops the point sliding; beyond it the point slides
  against the kinetic 0.15.
A contact takes part only when what it touches lies beyond its point as seen from the centre of mass (`axis · arm > 0`, the
engine's own rule) — and, between two hulls, from both centres of mass, so a push acts on both hulls or on neither. Gravity for the
threshold is asked of `StellurgyWorldGravity`, the function the integrator applies (MECH-VSK-09). After the solve the collider counts the
contacts that **carried** the hull — pushed, against terrain or another hull lying the way gravity pulls — with the velocity of that
support where it touched, as one immutable value for the ship's controller to take once per step (`takeSupportingContacts`, `Support`);
a wall brushed sideways is not support, and nothing rests on anything without gravity (INV-VSK-28) [V]. The flight computer idles on
it when the craft moves relative to that support by no more than two steps of free fall (`Support#holdsAtRest`). The first step of an
encounter in which two hulls touch — a point inside the other, or a gap the solve had to close — is a MEETING, queued and posted as
`ShipCollisionEvent` by the manager's next game tick (INV-VSK-29) [V] `WorldServerShipManager.java` (`tick`).
Before this solve each contact was answered once from whatever velocity the contacts before it left behind, with restitution above an
absolute 0.5 — under a gravity of 32 blocks per engine second², below one step's gain (0.533) — so a released hull standing on its pad
hopped, rocked at 0.1–0.3 rad/s and walked 0.04–0.1 blocks in two seconds (measured 2026-10-19; INV-VSK-15).

## State & persistence

| state | owner | where it is saved |
|---|---|---|
| `ShipData` records, claim cursor | `VSWorldData` (world capability `valkyrienskies:world_data_capability`) | CBOR byte array in the world's capability NBT `[A]` that Forge writes it with the world data |
| ship blocks, tile entities | ordinary chunks at shipyard coordinates | region files of the same world |
| loaded set, queues, watch map | `WorldServerShipManager`, `WorldShipLoadingController` | never saved |
| pose/velocity of a live ship | `PhysicsCalculations` → `ShipData` | saved through the record |
| entity "last ship touched" and added velocity | a field mixed into `Entity` (`IDraggable`) | not saved |
| altitude band, pose-send clock, last-player-positions | `WorldRuntime` parts of the world | never saved; dies with the world object |

## Invariants

- **INV-VSK-01** [V] Every registry/manager entry point except `getAllLoadedThreadSafe` throws `CalledFromWrongThreadException` off the game thread
  (`WorldServerShipManager.java:71-75`, `:83-86`, `:529-531`). Physics-thread code asks the snapshot list or
  `getPhysoManagingBlockThreadSafe` (`VS/mod/common/util/ValkyrienUtils.java:73-80`).
- **INV-VSK-02** [V] The physics thread learns of a ship, and of its destruction, only through the snapshot published at the END of the manager tick (`WorldServerShipManager.java:179`);
  the pose it hands back is an immutable `ShipTransform` in a volatile field (`ShipTransformationManager.java:31`). Everything else crossing the threads is
  unsynchronised (see Failure modes).
- **INV-VSK-03** [V] A spawn is drained on the game thread inside the world tick (`EventsCommon.java:248` → `WorldServerShipManager.java:167`); the physics thread never
  assembles, loads or destroys.
- **INV-VSK-04** [V] Every id in the load/unload/background queues must resolve in the registry or the world tick throws, uncaught
  (`WorldServerShipManager.java:429-431`, `:477-479`, `:589-592`). Anything deregistering a ship must ask `isShipInUse`, not `getPhysObjectFromUUID` (`:553-559`).
- **INV-VSK-05** [V] A chunk belongs to at most one ship; two claimants throw (`QueryableShipData.java:107-109`). A uuid may be held by one ship that owns blocks; a
  blockless holder is a remnant and is dropped at spawn (`WorldServerShipManager.java:187-190`, `:399-414`).
- **INV-VSK-06** [V] A dead ship's blocks are never copied back; they are deleted with its chunks (`PhysicsObject.java:280-315`).
- **INV-VSK-07** [V] Shipyard addresses are subspace; no world position inside `x ≥ (CHUNK_X_START−1599)·16, z ≥ −25 584` is a real-world position the
  substrate will leave alone (`ShipChunkAllocator.java:58-60`). Stellurgy's cell geometry is built around this (its javadoc `:26-46`).
- **INV-VSK-08** [V] A claim is 15×15 chunks everywhere it is asked (`WorldServerShipManager.java:210`, `VSChunkClaim.java:67`, `ClaimedChunkCacheController.java:46`);
  changing one literal alone desynchronises assembly, containment and the cache.
- **INV-VSK-09** [V] Vacuum does not damp: air drag retention is exactly 1.0 at zero atmospheric density (`PhysicsCalculations.java:299-301`).
- **INV-VSK-10** [V] A ship's Y never leaves the world's altitude band, which can only be widened (`ShipAltitudeBand.java:31-45`, `PhysicsCalculations.java:370-371`).
- **INV-VSK-11** [V] A body is carried only by a hull it is within 1 block of and that has not just been teleported
  (`EntityDraggable.java:73-77`, `:118-122`); a ship that jumps does not fling its passengers.
- **INV-VSK-12** [V] Block damage records travel with their blocks through assembly and copy-back (`WorldServerShipManager.java:272`, `:308-314`; `MoveBlocks.java:54`).
- **INV-VSK-13 [V]**  A VS ship is present and the registry answers on a loaded server (`src/test/java/dev/stannismod/stellurgy/test/server/VsVendorSmokeTest.java:42`) and
  a commanded ship translates under the physics loop (`src/test/java/dev/stannismod/stellurgy/test/server/VSShipMotionServerTest.java:94`).
- **INV-VSK-14** `[T][SYS]` A contact closing no faster than three steps of the world's gravity (and never less than 0.5 blocks per engine
  second) takes no restitution; one closing faster bounces at the coefficient of restitution. Pinned by
  `CollisionLawsTest#aHullSettlingOntoItsSupportDoesNotBounceAndOneDroppedOntoItDoes`. REGIONS: `settling`, `dropped`, `weak gravity`.
  FOR: maintainer ruling 2026-10-19, *"И починку в VS тогда"* — a released ship on the ground must not creep (the resting-contact regime of the
  fork it chose).
- **INV-VSK-15** `[T][SYS]` A hull standing at rest on its support under gravity, step after step, is left with no velocity across the
  support and no turn — under one texture pixel (1/16 block) of drift per hour — whatever order its contacts are visited in; and nudged
  sideways within its friction cone, it stops. Pinned by `CollisionLawsTest#aHullAtRestOnItsSupportStaysWhereItStands`,
  `CollisionLawsTest#aHullNudgedOnItsSupportStopsInTheStep`, and in a running game, for the largest hull a pad takes, by
  `TierTwoCraftFlightModelGroupTest#aLargeHullRestsOnItsPadAsASmallOneDoes`. REGIONS: `at rest`, `nudged`. FOR: the same ruling.
  The narrow hull after a one-block terrain landing is pinned by
  `TierTwoCraftFlightModelGroupTest#aNarrowCraftDroppedOntoTerrainStopsWalking`: after 45 seconds of landing,
  a fixed hull point's horizontal drift over two mass rounds is below the same one-pixel-per-hour bound.
- **INV-VSK-16** `[T][SYS]` One point of a hull pushed against one face is ONE contact of the step, however many world blocks report
  it, and it asks the hull for as much as the most any report asks: where the solve converges, it answers the merged step as it
  answers every report (a hull pressed into a floor and a wall at once is where it does not — Failure modes).
  Pinned by `CollisionLawsTest#aPointReportedByManyBlocksIsOneContact`. REGIONS: `one depth`, `several depths`, `two faces`.
  FOR: INV-VSK-15 — a hull's rest must not depend on how many world blocks happen to report the same point under it.
- **INV-VSK-17** `[T][SYS]` A hull's ENVELOPE is its blocks plus every air cell of its box that no six-connected path of air
  reaches from outside the box, and a hull's distance is signed to the envelope: below zero inside it, above zero outside.
  Pinned by `CollisionLawsTest#theDistanceIsSignedToTheEnvelope`. REGIONS: `solid`, `enclosed air`, `open cavity`, `outside`.
  FOR: maintainer ruling 2026-10-21, *"идем на сетку и для земли"* — a hull collides as a baked signed-distance grid of itself,
  ship against ship and ship against terrain.
- **INV-VSK-18** `[T][SYS]` Within the band of the envelope's surface a hull's distance is the exact signed distance to the
  envelope at every grid node, and between nodes differs from it by no more than half a grid cell's diagonal (the trilinear
  interpolant of a function that changes by at most the distance moved); at a point whose whole grid cell lies nearest the
  inside of one face, it is exact. Farther than the band from the surface it keeps its sign and reads no nearer than the band less
  half a cell's diagonal, and more than a cell's diagonal past the band it reads the band itself. Pinned by
  `CollisionLawsTest#theDistanceIsExactWhereItMustBeAndBoundedElsewhere`. REGIONS: `node`, `off a face`, `between nodes`,
  `beyond the band`. FOR: the same ruling — a flat hull resting on a flat support must read its true gap.
- **INV-VSK-19** `[T][SYS]` Where the distance is exact off a face (INV-VSK-18), the gradient of a hull's distance is that face's
  outward unit normal. Pinned by `CollisionLawsTest#offAFaceTheGradientIsItsNormal`. REGIONS: `six faces`.
  FOR: INV-VSK-15 — a hull at rest is pushed along its support's normal, and a tilted normal walks it sideways.
- **INV-VSK-20** `[T][SYS]` A hull's SURFACE POINTS include four quarter points on every exposed face of its envelope — a face whose
  neighbour across it is not envelope — and every vertex of those faces, each vertex once, and none elsewhere.
  Along every support-plane normal, the lowest sample reaches the envelope's lowest point within INV-VSK-35's
  one-pixel bound: a tilted corner cannot enter terrain unseen while the face's interior samples remain above it. Pinned by
  `CollisionLawsTest#surfacePointsCoverEveryExposedFaceAndNothingElse`. REGIONS: `exposed face`, `face against the envelope`,
  `enclosed air`, `support angle`. Also pinned by `CollisionLawsTest#surfaceSamplesReachEverySupportPlane`.
  FOR: INV-VSK-15 — a hull rests on its face and its tilted extremities stop at the support.
- **INV-VSK-21** `[T][SYS]` Terrain's distance at a point is the exact signed distance to the union of the solid blocks around it —
  below zero inside one — with its gradient the way out, as far as the reach it is asked for; past that reach it reads the reach,
  with its sign. Pinned by `CollisionLawsTest#theTerrainDistanceIsExactWithinItsReach`. REGIONS: `in air`, `in a block`,
  `past the reach`. FOR: the maintainer ruling of INV-VSK-17 — terrain is collided by its distance, computed where it is asked.
- **INV-VSK-22** `[T][SYS]` A solid block offers a point to the hull at the quarter points of every CONVEX edge it has — an edge
  whose two faces and the block diagonally beyond it are all open — and at no other edge. Pinned by
  `CollisionLawsTest#convexEdgesAndOnlyThoseOfferPoints`. REGIONS: `convex edge`, `edge into a wall`, `edge on a flat floor`,
  `inner corner`. FOR: INV-VSK-15 — a hull tipped over a terrain edge must be pushed along its own face's normal, which only a
  point on that edge, judged against the hull, gives.
- **INV-VSK-23** `[T][BEH]` A craft parked on terrain under no command stays where it stands — under one texture pixel (1/16 block)
  of drift an hour, INV-VSK-15's bound — when it is pressed against a wall as well as standing on its floor, and when it overhangs
  an edge with its centre of mass over its support; a craft whose centre of mass lies past the edge tips off it. Pinned by
  `TierTwoCraftFlightModelGroupTest#aCraftParkedAgainstAWallStaysWhereItStands`,
  `TierTwoCraftFlightModelGroupTest#aCraftParkedOverhangingAnEdgeWithItsMassOverItsSupportStaysWhereItStands`,
  `TierTwoCraftFlightModelGroupTest#aCraftWhoseMassLiesPastTheEdgeTipsOffIt`. REGIONS:
  `against a wall`, `overhanging an edge`, `past the edge`.
- **INV-VSK-24** `[T][SYS]` A contact between two hulls pushes them apart with EQUAL AND OPPOSITE impulses at its one
  point, against both hulls' effective mass there, turn included, and the three laws of a contact (INV-VSK-14's
  threshold, the position correction, the static cone) are applied to the RELATIVE motion of the two hulls' points
  there; so a solve leaves the pair's linear momentum, and its angular momentum about any point, as it found them. It
  acts on both hulls or on neither: only where the point lies, as seen from EACH hull's centre of mass, toward the
  other hull. A contact against terrain is the same contact against a side of infinite mass: it answers as one
  against a hull of infinite mass and inertia does. Pinned by
  `CollisionLawsTest#twoHullsPushEachOtherApartAndKeepTheirMomentum`. REGIONS: `head-on`, `glancing`, `resting`,
  `beyond a centre`, `against terrain`. FOR: maintainer ruling 2026-10-21, *"идем на сетку и для земли"* — hulls
  collide with each other as they collide with terrain.
- **INV-VSK-25** `[T][SYS]` The ships that one another's contacts join in a step are ONE island, solved as one over
  every contact its ships made — against terrain and against each other; terrain joins nothing. So a heavy hull
  resting off-centre on one ten times lighter, which rests on terrain, holds: its centre of mass travels across the
  light hull by no more than 1e-3 blocks from the first second to the tenth (the acceptance ruled for it, measured as
  the spike that set it measured); and two hulls that touch only the same ground are each answered exactly as it
  would be alone. Pinned by `CollisionLawsTest#aStackOfHullsIsSolvedAsOne`. REGIONS:
  `stacked`, `side by side`. FOR: maintainer ruling 2026-10-22 on the collision mechanics, *"ок"* — islands are the
  union over ship pairs with contacts, terrain not a node, each solved as one.
- **INV-VSK-26** `[T][SYS]` A solve is given its passes by its island's mass ratio — the base count up to ten to
  one, more as the ratio grows, never fewer, and at a hundred to one no fewer than the 32 measured to hold it — and
  ends early only after a pass that moved no body's fastest point faster than INV-VSK-15's creep bound; ended there,
  a hull at rest on its support still stays where it stands, step after step, and is answered in fewer passes than
  its ceiling. A ratio past the largest its ceiling is known to hold is told apart from one within it. Pinned by
  `CollisionLawsTest#aSolveIsGivenThePassesItsMassRatioNeedsAndStopsWhenSettled`. REGIONS: `base`, `growing`,
  `at rest`, `past what it holds`. FOR: INV-VSK-15.
- **INV-VSK-27** `[T][SYS]` Between two hulls posed in the world, every SURFACE POINT of either hull (INV-VSK-20) that
  lies inside the other is one contact of the step, pushed out along the other hull's outward normal there turned
  into the world, as deep as it lies inside; a point outside makes none beyond the step's skin (within it, a gap —
  INV-VSK-33); and both hulls' points are asked, so a
  hull's edge pressed into another's face is met by the face's points even where none of the edge's own points sink.
  Pinned by `CollisionLawsTest#twoHullsMeetAtEachOnesPointsInTheOther`. REGIONS: `face on face`, `edge on face`,
  `turned`, `apart`. FOR: maintainer ruling 2026-10-21, *"идем на сетку и для земли"*.
- **INV-VSK-28** `[T][SYS]` A contact that pushed SUPPORTS the hull it pushed when what it touches lies the way
  gravity pulls from it — terrain, or another hull's deck; seen from that other hull the same contact points against
  gravity and supports nothing. A support moves where it touches at its own velocity plus its turn there; terrain
  stands still. A craft RESTS on its support when it was carried and moves relative to the support by no more than
  two steps of free fall; on terrain that is the craft's own speed, as it always was. Nothing supports anything
  without gravity. Pinned by `CollisionLawsTest#aDeckSupportsWhatStandsOnItAndRestIsRelativeToIt`. REGIONS:
  `on terrain`, `on a deck`, `under a deck`, `on a moving deck`, `zero g`. FOR: maintainer rulings 2026-10-22,
  *"Палуба корабля да, считается"* and, on support and rest relative to the support, *"Пункты утверждаю"*.
- **INV-VSK-29** `[T][SYS]` Two ships MEET once per encounter — from the step their world boxes, each grown by a
  block, first come within the pair's skin of each other to the step they no longer do — on the first step of it in
  which their hulls touch: a point of one inside the other, or a gap between them (INV-VSK-33) the step's solve had
  to close; a gap the step leaves open is no touch. A pair
  resting on one another meets once however often a contact comes and goes; a pair that parts and comes back meets
  again; two ships whose boxes are near while their hulls never touch do not meet; with ship collision switched off
  nothing meets. A meeting is posted as `ShipCollisionEvent` on the game thread. Pinned by
  `CollisionLawsTest#twoShipsMeetOncePerEncounter`. REGIONS: `first touch`, `resting`, `parted and back`,
  `near but apart`, `switched off`, `gap left open`, `gap closed`. FOR: maintainer ruling 2026-10-22 on the collision mechanics, *"ок"* —
  `ShipCollisionEvent` posted on a pair's first contact, marshalled to the game thread.
- **INV-VSK-30** `[T][BEH]` Two ships that meet do not pass through each other: a craft let down onto another
  ship's deck comes to rest ON it — its underside within a texture pixel of the deck's top, neither sinking into
  it nor rising off it — and stays on it; with ship collision switched off it falls through. This pin judges
  vertical seating; the narrow-hull terrain landing separately judges drift. Pinned by `TierTwoCraftFlightModelGroupTest#aCraftLetDownOnAnotherShipsDeckRestsThere`. REGIONS:
  `rests on a deck`, `switched off`.
- **INV-VSK-31** `[BEH]` A heavy craft rests on a light one, ten times lighter, as a light one rests on a heavy
  one. UNPINNED: pinned by INV-VSK-25 on another tier.
- **INV-VSK-32** `[BEH]` Momentum is conserved when two ships collide: what one loses the other gains. UNPINNED:
  pinned by INV-VSK-24 on another tier.
- **INV-VSK-33** `[T][SYS]` A surface point of one hull within the step's SKIN of another hull is a contact of the
  step though it has not touched it — a GAP, as far below zero as the point lies outside; the skin is the farthest the
  two can close in the step — their relative speed plus each one's turn times its farthest point's distance from its
  centre of mass — plus a margin, never more than the distance the hulls' grids resolve; a point farther than the skin
  is no contact. A gap asks its point to close no faster than the gap in the step: one the point would close faster is
  closed exactly, the point stopped at the surface, and one it would not close is left as it was. So a hull flown at
  another meets it on the step it would reach it and never passes through it: a one-block plate flown into a one-block
  wall at up to 300 blocks per second, from every phase of the step, is turned back — it neither passes through
  having touched nor tunnels through untouched. Pinned by
  `CollisionLawsTest#aGapClosesNoFasterThanItselfAndAFastHullDoesNotPassThrough`. REGIONS: `beyond the skin`,
  `within the skin`, `closing in the step`, `not closing`, `plate into wall`. FOR: maintainer ruling 2026-10-22 on
  the collision mechanics, *"ок"* — speculative contacts that remember their closing speed — and the acceptance
  numbers ruled the same day, *"ок"* — plate into wall at 300 b/s: 0 passed, 0 tunnelled.
- **INV-VSK-34** `[T][SYS]` A gap the step's solve closed — its point stopped at the surface — at a closing speed above
  INV-VSK-14's threshold is an IMPACT: on the next step, the same point touching, it leaves at the coefficient of
  restitution times the speed the gap closed at; a gap closed at or below the threshold does not bounce, and a gap left
  open hands nothing on. So two equal hulls meeting head-on keep (1 + e²) / 2 of their kinetic energy — 0.635, within
  0.05, the acceptance ruled — at every closing speed from just past the threshold to the fastest their skin covers.
  Pinned by `CollisionLawsTest#aGapThatClosesOnAnImpactBouncesOnTheNextStep`. REGIONS: `impact`, `settling`,
  `left open`, `head-on`. FOR: maintainer ruling 2026-10-22 on the collision mechanics, *"ок"* — "on the step its gap
  closes, its target is −e·closing when above the threshold" — and the acceptance ruled the same day, *"ок"* —
  head-on 1:1 KE kept 0.635 ± 0.05.
- **INV-VSK-35** `[T][BEH]` A craft that falls onto terrain stops at the ground on the step it reaches it, its
  underside sinking into the ground no deeper than it does at rest — within a texture pixel (1/16 block) of where it
  comes to rest — however fast it fell within what one step can carry; and fallen fast enough to strike it, faster
  than INV-VSK-14's threshold, it bounces, leaving the ground at the coefficient of restitution times the speed it
  struck at (INV-VSK-34). Pinned by `TierTwoCraftFlightModelGroupTest#aCraftDroppedOntoTheGroundStopsAtItAndBounces`.
  The mechanics pin lands on unobstructed flat terrain covering its allocated plot, with the assembly equipment
  removed and the floor extending beyond the assembly pad. Tilted hulls are pinned by
  `TierTwoCraftFlightModelGroupTest#aTurningHullStopsItsCornersAtTerrain`, measuring occupied-cell vertices
  against the actual terrain union at every physics pose. REGIONS: `struck`, `settled`, `tilted`.

- **INV-VSK-36** `[T][SYS]` Hull edits publish one immutable geometry snapshot from the game thread.
  At the start of a physics step, a small edit updates only grid nodes within the resolved distance band of
  changed envelope cells. Enclosed air is reclassified on every edit, so opening or closing a cabin also changes
  its interior. A large edit is baked off-thread from the snapshot, while collision keeps the preceding complete
  grid; the completed grid is adopted whole at a step boundary. An edit arriving during a bake is retained and
  applied after it, including an empty hull. A failed bake reports that collision still represents the preceding
  geometry. REGIONS: `local edit`, `opened cabin`, `closed cabin`, `large edit pending`, `edit during bake`,
  `empty hull`, `failed bake`. Pinned by
  `CollisionLawsTest#aLocalHullEditKeepsTheUnchangedGridAndUpdatesItsSurface`,
  `CollisionLawsTest#openingAndClosingACabinReclassifiesItsDistantInterior`,
  `CollisionLawsTest#aHullEditArrivingDuringABakeIsNotLost`,
  `CollisionLawsTest#aRejectedHullBakeReportsItsDegradationOnce`, and the running-game handoff by
  `TierTwoCraftFlightModelGroupTest#aHullBlockChangeReachesThePhysicsStepsGrid`.
  FOR: a block change must reach collision without a full-hull game-thread stall.

- **INV-VSK-37** `[T][SYS]` Each physics step that transfers collision impulse publishes an immutable
  report for each ship pair and each ship against terrain, delivered on the server game thread
  in physics-step order within a world. Contact-point order within a report is unspecified;
  multiplicity is retained.
  It names the two substrate identities (terrain has no ship identity), a monotonic step number
  within the world's physics-loop lifetime, the step length in engine
  seconds, and the world-space contact points with their normal and friction impulses in kg blocks
  per engine second. The total vector is the impulse applied to the first named ship; the other
  ship receives its negative. Both contact-search directions contribute once. Reports retain the
  solved step's values when later steps change contacts or poses; steps with no transferred impulse
  produce no report. This does not apply structural damage or change the first-meeting event.
  REGIONS: `terrain`, `ship pair`, `reverse contact`, `friction`, `no impulse`, `later step`, `normal direction`.
  Pinned by `CollisionLawsTest#collisionImpulseReportsAccountForTheSolvedMomentum`,
  `CollisionLawsTest#aCollisionImpulseReportKeepsItsCompletedStepsPoints`, and the game-thread handoff by
  `TierTwoCraftFlightModelGroupTest#aCraftLetDownOnAnotherShipsDeckRestsThere`.
  FOR: collision consumers need the solved impulse and its location before deciding what an impact breaks;
  successive impacts must be processed in their physical order.

## Failure modes & edge cases

- **The contact solve has no answer in a corner `[A]`.** A hull pressed into a floor and a wall at once is a step whose answer
  wanders by ~1e-2 blocks per engine second between 8 and 16 000 passes, merged or not — the friction of the two faces never
  settles (measured 2026-10-21 against `ContactSolve.solve`; noted, not asserted, in `CollisionLawsTest#aPointReportedByManyBlocksIsOneContact`).
- **Travel beyond the resolved band has no tunnelling guarantee.** Speculative contacts use the step's travel
  bound plus a margin, capped by the hull's resolved band (INV-VSK-33). The fast acceptance covers plates at
  300 blocks per engine second and multiple step phases; it does not establish collision at arbitrary speed.
  A ship the physics loop does not step — the first 20 ticks after it loads, or physics off — is not collided with at all.
- **Refused assembly is silent to the caller.** Too big, or bedrock reached: `System.err` only, the entry is skipped, and the claim allocated at
  `createNewShip` stays spent [V] `WorldServerShipManager.java:195-207`, `ShipChunkAllocator.java:84-86`.
- **No extent check against the claim `[A]`.** The flood reaches ±128 blocks of the infuser (`SpatialDetector.java:39-40`), the paste maps the infuser to the claim centre, and only
  chunks inside the 15×15 claim are injected (`WorldServerShipManager.java:362-369`) — yet the sources of every found block are deleted (`:319-340`). A structure longer than the claim
  would lose the blocks that fall outside it. Not executed.
- **Claims are never released.** The allocator has no free path, so a world's lifetime ship count is bounded: ship N sits at block Z ≈ 51 200·N, and
  vanilla's light code stops treating Z ≥ 30 000 000 as valid (ship ≈ 586 on) [V] `ShipChunkAllocator.java:84-86`, [V] `build/rfg/minecraft-src/java/net/minecraft/world/World.java:261`.
- **Save read failure empties the registry** while the shipyard chunks stay (`VSDefaultCapability.java:108-117`).
- **Immediate load stalls the game thread** for 225 chunk loads (`ClaimedChunkCacheController.java:104`).
- **Cross-thread reads are unsynchronised beyond the pose.** The physics thread iterates `activeForcePositions` while the game thread edits it (the source says so,
  `PhysicsCalculations.java:191-193`), and the pose watchdog reads each ship's `watchingPlayers` list while the manager tick clears and refills it
  (`EventsCommon.java:206`, `WorldShipLoadingController.java:70-71`); the pose send wraps its body in a catch that prints (`EventsCommon.java:225-227`).
- **A ship destroyed this tick may still be in the physics thread's snapshot** until the tick's end publishes a new one (`WorldServerShipManager.java:108`, `:179`) while its chunk storage has
  been nulled (`ClaimedChunkCacheController.java:142-144`); per-ship exceptions in the step are caught (`VSWorldPhysicsLoop.java:177-179`) `[A]` that this window is reachable.
- **The client index handler ignores the packet's dimension**, unlike the pose handler (`VS/mod/common/network/ShipIndexDataMessageHandler.java:22-36` vs `ShipTransformUpdateMessageHandler.java:36`); the dimension is set on send (`WorldShipLoadingController.java:135`).
- **Non-vanilla world providers**: a world that never fired `WorldEvent.Load` throws on first manager access (`MixinWorld.java:481-486`); one without the capability throws (`ValkyrienUtils.java:124-133`).

## Integration seams

- **Stellurgy → VS (the port).** Exclusively `integration-vs.md` / C11; the flight computer tile `TileAdvancedFlightComputer` implements
  `IPhysicsBlockController` itself.
- **VS → Stellurgy (calls this tree makes into Stellurgy code).** Regenerate the list with
  `grep -rn "dev.stannismod.stellurgy" valkyrienskies/` — it is the hosting (`Stellurgy.instance.valkyrienSkies`), `WorldRuntime` parts (altitude band, pose clock, client
  render state), `DamageState` (carry, MECH-VSK-04/12), `AtmosphereDensity`/`FreeFlightPhysics` (drag, MECH-VSK-09), `StellurgyWorldGravity`
  (gravity, MECH-VSK-09/17), the config flag `shipsCollide` read once per physics step and `ShipCollisionEvent` posted on the game thread
  (MECH-VSK-17). Each new such call is a coupling this doc and C11 should name.
- **Mixins (our own, against vanilla).** `mixins.valkyrienskies.json` — see `mixins-asm-coremod` and C6. No production mixin targets this
  tree: it is edited in place.
- **Forge bus.** `EventsCommon` subscribes at HIGHEST priority to world load/unload/tick, entity join, player tick/login, block, explosion and interact events (`EventsCommon.java:78-352`).
- **Wire.** Channels in MECH-VSK-01; the manager sends `ShipIndexDataMessage` (load/unload/index) and `ShipTransformUpdateMessage` (poses) — contract C2.

## Config surface

`VSConfig` is a Forge `@Config` rewritten on reload [V] `VSConfig.java:21`, `:201-215`. Load-bearing for Stellurgy: `targetTps` 57, `threadCount` 75, `maxDetectedShipSize` 83,
`ticksToStickToShip` 100, `SHIP_LOADING_SETTINGS` 133-174 (`permanentlyLoaded` is flipped by Stellurgy's port), `shipLowerLimit`/`shipUpperLimit` 25/28 (widened per world, MECH-VSK-09), `doGravity`, `doPhysicsBlocks`.
Tunable; values are not pinned here. One Stellurgy flag is read here: `shipsCollide` (C4) — off, ships pass through one another and
nothing meets (MECH-VSK-17, INV-VSK-29, -30); terrain collision is not optional.

## Test coverage

| anchor | test |
|---|---|
| MECH-VSK-01 | `test/unit/VendoredAssetDomainTest.java:87` |
| MECH-VSK-06 | `test/server/SpaceSlotVsShipPersistTest.java:113` |
| MECH-VSK-07 | `test/server/VSCrossingLeavesNoShipBehindTest.java:78` |
| MECH-VSK-12 | `test/server/ShipDamageSurvivesRelocationTest.java:93` |
| MECH-VSK-13 | `test/unit/StandingOnAHullCountsAsBeingAtItTest.java:47` |
| MECH-VSK-15 | `test/server/SpaceSlotVsShipPersistTest.java:65` |
| INV-VSK-13 | `test/server/VsVendorSmokeTest.java:42`, `test/server/VSShipMotionServerTest.java:94` |
| INV-VSK-14..22, -24..29, -31..34 | `test/unit/CollisionLawsTest.java` (the solve, the shapes, ship-against-ship contacts, meetings, gaps) |
| INV-VSK-35 | `test/server/TierTwoCraftFlightModelGroupTest.java` (`aCraftDroppedOntoTheGroundStopsAtItAndBounces`) |
| INV-VSK-29, -30 | `test/server/TierTwoCraftFlightModelGroupTest.java` (`aCraftLetDownOnAnotherShipsDeckRestsThere`) |

(All under `src/test/java/dev/stannismod/stellurgy/`.) **No test found** for: the pose-send watchdog, the claim allocator, a failed capability read, the client index handler, the deconstruct states, or the
terrain collider — a grep of `src/test` and `testframework` for `poseSendIsOverdue`, `allocateNextChunkClaim`, `VSDefaultCapability`, `ShipIndexDataMessage`, `DeconstructState`,
`WorldPhysicsCollider` returns no file (2026-10-06). A test-only mixin records each spawn's flood result, which is the only non-stderr trace of a refused assembly
(`src/test/java/dev/stannismod/stellurgy/test/mixin/MixinWorldServerShipManagerDiag.java:97`); it asserts nothing.

## Open questions

- Does Forge write a world capability for every dimension, or only dimensions with their own `WorldInfo`? `[A]` — `SpaceSlotVsShipPersistTest.java:65` shows a slot world round-trips, nothing more.
- `StellurgyMixinPlugin` still says two mixins "MUST be skipped when that mod is absent" and so describes VS as optional (`src/main/java/dev/stannismod/stellurgy/mixin/StellurgyMixinPlugin.java:63-75`); VS is mandatory.
- `ShipChunkAllocator`'s javadoc says the cursor "only increases the xPos" (`ShipChunkAllocator.java:80-83`); the code advances Z (`ShipChunkAllocator.java:84-86`).
