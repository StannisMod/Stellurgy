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
what damage a block holds (carried here, owned by structural damage). The one type left of VS's legacy
API module, the `TransformType` enum (`org/valkyrienskies/api/TransformType.java`), is source in this tree
and compiled into the mod; the module's external manager API is not carried [V].
The vendored water pump block carries non-cube render/light flags per [blocks](blocks.md) `INV-BLK-09` (`org/valkyrienskies/mod/common/block/BlockWaterPump.java:33,38`) [V]; ship physics and collision boxes are unchanged.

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
| `entity_interaction/EntityDraggable` | carries entities with the hull they stand on; its displacement measurement and the position restoration that ends it run inside the body-owned publication guard, so no vehicle correction is sent for an intermediate position (C31 HOLD-3) `[V]` `EntityDraggable.java:145-153` |
| `EventsCommon` | Forge-bus glue: manager creation, the world-tick drive, pose send, shipyard guards |
| `mixin/**` (`mixins.valkyrienskies.json`) | the vanilla seams: `World`, `Chunk`, `Entity`, `ChunkProviderServer`, `WorldBorder`, net handlers, rendering |

## Mechanics

### MECH-VSK-01 — Hosted, not a mod
There is no `valkyrienskies` mod container: Stellurgy's lifecycle handlers call this class's pre-init,
init, post-init and server-start [V] `src/main/java/dev/stannismod/stellurgy/Stellurgy.java:826,1614,1778,1936`;
its `@EventBusSubscriber` (`modid = ValkyrienSkiesMod.HOST_MOD_ID`) and `@SidedProxy` are owned by
Stellurgy's modid [V] `VS/mod/common/RegisterEvents.java:23`, `VS/mod/common/ValkyrienSkiesMod.java:78,84`.
Its mixin config rides in beside Stellurgy's [V] `src/main/java/dev/stannismod/stellurgy/asm/StellurgyPlugin.java:37`,
`required: true` [V] `src/main/resources/mixins.valkyrienskies.json:2`. The pre-init and init each throw on a
second call [V] `ValkyrienSkiesMod.java:129-131`, `:167-169`. Three network channels (`valkyrien_skies`,
`valkyrien_piloting`, `vs_ship_transforms`) are created in pre-init [V] `ValkyrienSkiesMod.java:136-137,184-193`.
Tile entities, blocks and items all register under `valkyrienskies:`: tile entities use
`new ResourceLocation(MOD_ID, ...)` [V] `ValkyrienSkiesMod.java:215-218`, `BaseBlock` and `BaseItem` pass
`MOD_ID` explicitly to `setRegistryName` [V] `VS/mod/common/util/BaseBlock.java:15`,
`VS/mod/common/util/BaseItem.java:11` (reached by all four VS blocks through `BlockPilotableBasic` or
`BaseBlock` and by `ItemShipTracker` through `BaseItem`, `VS/mod/common/block/BlockPilotableBasic.java:15,18`,
`VS/mod/common/item/ItemShipTracker.java:26,31`), `ItemBlock` copies
`block.getRegistryName()` [V] `ValkyrienSkiesMod.java:229-232`, `BaseItem` appends itself to `items` [V]
`VS/mod/common/util/BaseItem.java:18`, and `RegisterEvents` registers both lists [V]
`VS/mod/common/RegisterEvents.java:29-40`. Item model locations also use the item's own domain:
`BaseModel.registerModels` calls `registerItemRender`, which binds `new ModelResourceLocation(item.getRegistryName(), "inventory")`
[V] `VS/mod/common/util/BaseBlock.java:26-27`, `VS/mod/common/util/BaseItem.java:23-24`,
`VS/mod/proxy/ClientProxy.java:20-23`, so blockstates and item models resolve under `assets/valkyrienskies/`
[T] `test/unit/AssetBindingsContractTest.java:1227` (`INV-VSK-51`). Two chair recipes are registered in Java
when `VSConfig.chairRecipes` is set (`recipe_captains_chair`, `recipe_passenger_chair`, output
`new ItemStack(captainsChair)` / `new ItemStack(passengerChair)`) [V] `ValkyrienSkiesMod.java:196-205`,
`VS/mod/common/RegisterEvents.java:42-45`; their names sit in the `valkyrienskies:` domain even though
Stellurgy's container owns the recipe registry event, which Forge logs as an alternative-prefix WARN.

### MECH-VSK-02 — A ship is two stores
A **record** (`ShipData`: uuid, name, pose, AABB, velocities, inertia, claim, block set, force positions,
Stellurgy's durable id) lives in the per-world registry; the **blocks and tile entities** live as ordinary
chunks at shipyard coordinates, saved in the world's region files. The record is saved by a world
capability; the chunks by vanilla [V] `VS/mod/common/ships/ShipData.java:35-82`, `VS/mod/common/capability/VSCapabilityRegistry.java:32-36`,
`VS/mod/common/ships/chunk_claims/ClaimedChunkCacheController.java:104`. A **physics object** (`PhysicsObject`)
exists only while a ship is loaded; destroying a record never needs one (MECH-VSK-07).

### MECH-VSK-03 — The shipyard and the claim
Ship N's claim is centred at chunk `(CHUNK_X_START, 3200·N)` — one fixed strip in +Z. A claim given back by a
ship that no longer exists (`WorldServerShipManager#removeRecord`, the one place every removal of a ship record
goes through — it also announces the lifecycle event — and `refuseSpawn` for a spawn that never held anything)
is handed out again, lowest first, before the cursor
advances; the cursor and the given-back set are both saved with the world (`ShipChunkAllocator#releasedClaimZ`,
`#allocateNextChunkClaim`, `#releaseChunkClaim`). A spawn unloads any chunk still loaded where it injects its
own, so nothing of the previous holder survives in a reused claim (`WorldServerShipManager#injectChunkIntoWorldServer`).
[T] `VSShipAssemblyExtentTest#aCollectedShipsClaimIsTheNextShipsClaim`. A claim
is 17×17 chunks: `VSChunkClaim.RADIUS` is DERIVED from the detection reach (`SpatialDetector.MAX_REACH` = 128
blocks along X/Z from the anchor, which lands on the centre chunk's first block, so radius 8), and the three
places that ask read that one constant [V] `VS/mod/common/ships/chunk_claims/VSChunkClaim.java:32`, `:75`,
`VS/mod/common/ships/ship_world/WorldServerShipManager.java:205`, `VS/mod/common/ships/chunk_claims/ClaimedChunkCacheController.java:45`,
`VS/mod/common/ships/block_relocation/SpatialDetector.java:29`. "Is this chunk shipyard" is a
**half-plane** (`x ≥ CHUNK_X_START − 1599 ∧ z ≥ −1599`), not the claimed strip [V] `ShipChunkAllocator.java:58-60`.
Three vanilla seams honour that predicate: the world border lets every shipyard position through, terrain
population is cancelled there, and a player teleport into it is redirected to the ship's world position or cancelled [V]
`VS/mixin/world/border/MixinWorldBorder.java:17-22`, `VS/mixin/world/chunk/MixinChunk.java:75-81`,
`VS/mixin/network/MixinNetHandlerPlayServer.java:61-86`. `CHUNK_X_START` was raised for Stellurgy's cell geometry
(its javadoc pairs it with `GalacticCoord.CELL`) and the saved cursor does not follow a change [V] `ShipChunkAllocator.java:26-46`.

### MECH-VSK-04 — Assembly is a queued, game-thread cut-and-paste
`queueShipSpawn(record, pos, finder)` only queues [V] `WorldServerShipManager.java:972-978`. The queue is drained by
`spawnNewShips()` inside the manager tick, on the game thread [V] `WorldServerShipManager.java:288`, `WorldServerShipManager.java:326-537`.
For each entry: drop this uuid's own blockless remnant, throw if a *loaded* holder of the uuid remains
[V] `WorldServerShipManager.java:335-338`; flood-fill from the infuser, bounded by the queued spawn's FOOTPRINT box (a block outside it is not part of the craft:
it neither joins the result, counts toward the size cap, nor counts as the structure continuing), which stops at `MAX_REACH` and
flags a structure that continues past it rather than truncating it [V] `SpatialDetector.java:45-60`, `:207-215`; refuse when over
`maxDetectedShipSize` (`TOO_LARGE`), touching bedrock (`BEDROCK`), or past the reach (`REACH_EXCEEDED`) — one decision,
`WorldServerShipManager#refusalOf`, which `#refusalFor(pos, finderType, footprint)` asks ahead of the queue on the world as it
stands; a refused queued spawn is logged with its reason by `refuseSpawn`, gives its claim back and leaves every block
standing [V] `WorldServerShipManager.java:343-348`, `:577-582`, `:918-926`;
give the record its claim [V] `WorldServerShipManager.java:350-356`; copy each block and tile entity into fresh `Chunk` objects at
`src + offset`, where the offset puts the infuser on the claim centre in X/Z and on y = 128 unless the hull would leave 0..255 there,
in which case it is moved the least that keeps the hull inside — and the start pose maps the infuser to wherever that put it
[V] `WorldServerShipManager.java:361-367`, `:378-450`; carrying its damage record and updating mass/inertia [V] `WorldServerShipManager.java:417-433`; sweep
the damage records of the holes between blocks, within a margin of 8 blocks around the found blocks [V] `WorldServerShipManager.java:50`,
`WorldServerShipManager.java:452-463`; delete the sources through the chunks' storage arrays, past their height
maps and light, then rebuild the height map and light of every SOURCE chunk a removed block stood in, so the world
over an emptied column answers sky and rain again [V] `WorldServerShipManager.java:467-511` (INV-VSK-44);
inject the new chunks
straight into the chunk provider's map [V] `WorldServerShipManager.java:513-521`; **only then**
`addShip`, then build the `PhysicsObject` [V] `WorldServerShipManager.java:528-532`. A tile entity implementing `IRelocationAwareTile`
builds its own copy; any other is NBT-copied with rewritten x/y/z [V] `WorldServerShipManager.java:434-450`,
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
`PhysicsObject`, whose constructor synchronously loads all 289 claim chunks (17×17) on the game thread [V]
`WorldServerShipManager.java:450`, `ClaimedChunkCacheController.java:96-129`. Background load only asks the chunk provider for the
claim's chunks, and a chunk-provider mixin keeps them out of the drop set [V] `WorldServerShipManager.java:485-493`, `VS/mixin/world/gen/MixinChunkProviderServer.java:27-32`.
A request already satisfied — load of a loaded ship, unload of an unloaded one — is a no-op on the server [V] `WorldServerShipManager.java:440-443`,
`WorldServerShipManager.java:472-474`, `WorldServerShipManager.java:504-506`,
[T] `src/test/java/dev/stannismod/stellurgy/test/server/SpaceSlotVsShipPersistTest.java:84`; on the client it logs an error and continues [V] `WorldClientShipManager.java:59-62`, `WorldClientShipManager.java:85-88`.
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
per-world band `[min(configLower, declaredFloor), max(configUpper, declaredCeiling)]` that Stellurgy may only widen [V] `:305-317`, `:381-389`,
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
The between-tick world transform composes the rotations about the world positions and the difference
of subspace centres, not the full shipyard translations (`ShipTransform#createTransform:76-89`) [V].
This keeps shipyard cancellation error out of the substrate's carry (INV-VSK-45).

### MECH-VSK-11 — Block edits on a ship are tracked at the chunk
A `setBlockState` on a shipyard chunk (server only) updates the record's block set, force positions and mass/inertia before the write; a
position outside the claim is an exception [V] `VS/mixin/world/chunk/MixinChunk.java:62-71`,
`VS/mod/common/ships/ShipDataMethods.java:20-38`. The ship's world AABB is recomputed from the block set each tick (server) [V]
`ShipTransformationManager.java:138-151`. Tile entities added to a shipyard chunk are registered as controllers [V] `MixinChunk.java:45-49`.

On the server, `VSWorldEventListener#notifyBlockUpdate` also informs `TacticalPictures#partChanged`
of a changed block on its managing ship. The own-hardware baseline is first captured at `ShipUsable`;
subsequent installed or replaced parts update that survey. This reports only the observer's own
hardware, not another craft's hidden condition (fire-control-sensor INV-FCS-23).
`VSWorldEventListener.java:37`, `TacticalPictures.java:265` [V].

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
`VS/mod/common/ships/entity_interaction/EntityCollisionInjector.java:391-394`. After the manager tick every loaded entity is offered the velocity of
the hull it last touched, **if** the touch timer has not run out (`ticksToStickToShip`, 20) **and** the body is still within 1 block of that hull's box,
and **not** within 50 ticks of that ship being teleported [V] `VS/mod/common/ships/entity_interaction/EntityDraggable.java:73-77`, `:118-122`,
`VS/mod/common/util/ValkyrienUtils.java:58`, `:325-327`, `VS/mod/common/ships/ship_world/PhysicsObject.java:53`. The "at the hull" boundary counts a body standing on the
top face [T] `src/test/java/dev/stannismod/stellurgy/test/unit/StandingOnAHullCountsAsBeingAtItTest.java:47`. The ship-vs-terrain
collider (physics thread) samples a cached `ChunkCache` of the world around the hull, not live chunks [V] `VS/mod/common/ships/chunk_claims/SurroundingChunkCacheController.java:17-43`,
`VS/mod/common/collision/WorldPhysicsCollider.java:274`.

### MECH-VSK-14 — Pose broadcast: the game tick sends, the physics thread backstops
Once per game tick, per world, each player gets ONE message carrying the pose, AABB and both velocities of the ships **that player watches** [V]
`EventsCommon.java:180-228`. If no send has happened for 60 ms (the tick has stalled while physics runs) the physics thread sends itself [V] `:140-149`,
`VSWorldPhysicsLoop.java:153-156`. The receiving-context and loaded-body motion-delivery rules are
INV-VSK-46 and INV-VSK-47 below. Watchers are recomputed each manager tick by distance
(`watchDistance` in, `unwatchDistance` out); new watchers are sent the ship's chunks and a load id, leavers an unload id [V]
`WorldShipLoadingController.java:61-186`.

### MECH-VSK-15 — Persistence: CBOR in a world capability
`VSWorldData` (registry + allocator) is a world capability, written as a CBOR byte array by Jackson over **fields** (getters and setters ignored; `transient` fields
dropped by Jackson's default `[A]`, so `dead` and the registry back-pointer are not saved) [V] `VS/mod/common/ships/ship_world/VSWorldData.java:7-9`,
`VS/mod/common/capability/framework/VSDefaultCapability.java:90-101`, `VS/mod/common/util/jackson/VSJacksonUtil.java:60-67`, `ShipData.java:99`. A round trip through
a Stellurgy slot unload/reload keeps the registry [V] (the capability is written and read whole, `VSDefaultCapability.java:90-130`; no test asserts it). A record that cannot be read or written stops the load or the
save instead of standing in an empty one (INV-VSK-40; Failure modes) [V] `VSDefaultCapability.java:90-130`. The block set and force positions are not sent to clients (`@PacketIgnore`) [V] `ShipData.java:51-63`.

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
contacts that **carried** the hull — pushed, against terrain or another hull lying the way gravity pulls, or merely stood on when the hull
is held at its support's surface with gravity kept off it and moves with what it stands on by the rest bound (INV-VSK-28) — with the velocity of that
support where it touched, as one immutable value for the ship's controller to take once per step (`takeSupportingContacts`, `Support`);
a wall brushed sideways is not support, and nothing rests on anything without gravity (INV-VSK-28) [V] `WorldPhysicsCollider.java`
(`settle`, `Support#of`, `Support#standing`). The flight computer idles on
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

- **INV-VSK-01** — retired.
- **INV-VSK-02** — retired.
- **INV-VSK-03** — retired.
- **INV-VSK-04** — retired.
- **INV-VSK-05** [V][SYS] A chunk belongs to at most one ship; two claimants throw (`QueryableShipData.java:107-109`). A uuid may be held by one ship that owns blocks; a
  blockless holder is a remnant and is dropped at spawn (`WorldServerShipManager.java:187-190`, `:399-414`). FOR: INV-VSK-41.
- **INV-VSK-06** [V][BEH] A dead ship's blocks are never copied back; they are deleted with its chunks (`PhysicsObject.java:286`, `:320`).
  Pinned by `VSShipAssemblyExtentTest#aDiscardedShipLeavesNothingInItsShipyard` for the deletion; the never-copied-back half has no
  test (the dead guard decides only for a ship an operator is deconstructing when it is discarded).
- **INV-VSK-07** — retired.
- **INV-VSK-08** [T][BEH] A claim is the same size everywhere it is asked, and it holds everything a detection can find: one constant,
  `VSChunkClaim.RADIUS`, derived from `SpatialDetector.MAX_REACH` (`VSChunkClaim.java:32`, `:75`, `WorldServerShipManager.java:205`,
  `ClaimedChunkCacheController.java:45`). Pinned by `VSShipAssemblyExtentTest#aHullReachingTheFullDetectionReachKeepsEveryBlock`.
- **INV-VSK-38** [T][BEH] An assembly either copies every block it found or refuses and moves none: a hull past the reach is refused
  whole, and a hull taller than the default placement allows is placed lower in the shipyard rather than off its top
  (`WorldServerShipManager.java:343-347`, `:361`, `:593`). Pinned by `VSShipAssemblyExtentTest#aHullStandingFarAboveItsComputerIsAssembledWhole`,
  `VSShipAssemblyExtentTest#aHullContinuingPastTheReachIsRefusedAndLeftStanding`.
- **INV-VSK-09** [V][BEH] Vacuum does not damp: air drag retention is exactly 1.0 at zero atmospheric density (`PhysicsCalculations.java:299-301`).
- **INV-VSK-10** [V][BEH] A ship's Y never leaves the world's altitude band, which can only be widened (`ShipAltitudeBand.java:31-45`, `PhysicsCalculations.java:370-371`).
- **INV-VSK-11** [V][BEH] A body is carried only by a hull it is within 1 block of and that has not just been teleported
  (`EntityDraggable.java:73-77`, `:118-122`); a ship that jumps does not fling its passengers.
- **INV-VSK-12** [V][BEH] Block damage records travel with their blocks through assembly and copy-back (`WorldServerShipManager.java:421`, `:457-463`; `MoveBlocks.java:54`).
  Pinned by `ShipDamageSurvivesRelocationTest#aRelocatedShipCarriesItsDamageAndLeavesNoneBehind` for the assembly a crossing ends in;
  the copy-back half has no test.
- **INV-VSK-13 [V][BEH]**  A VS ship is present and the registry answers on a loaded server (`src/test/java/dev/stannismod/stellurgy/test/server/VsVendorSmokeTest.java:42`) and
  a commanded ship translates under the physics loop. Pinned by
  `VSShipMotionServerTest#aCommandedVelocityTranslatesTheShipWhileARawSetpointDoesNot`, whose witness breaks the translation; the
  registry half is read there and in `VsVendorSmokeTest` but no witness breaks it.
- **INV-VSK-44** [T][BEH] Assembly leaves no trace of the hull in the world's height map or light: over a column it
  emptied, the height map stands on what is left in it, so the sky and the rain reach it again (MECH-VSK-04;
  `WorldServerShipManager.java:490-511`; pinned by `VsVendorSmokeTest#assemblingAHullLeavesTheWorldsHeightMapOverItsEmptiedColumn`).
- **INV-VSK-48** [T][BEH] Assembly carries a hull's own light: the copy into the ship's chunks takes block states and
  no light, so every light-emitting block it copied spreads its light again once the chunks are in the world
  (MECH-VSK-04; `WorldServerShipManager.java:372`, `:415`, `:522-527`). A crossing assembles the craft
  again, so a torch aboard lights the deck on the far side too (pinned by
  `VsVendorSmokeTest#aTorchAboardStillLightsTheDeckAfterTheCraftIsCutAndAssembledAgain`: 13 beside it before, 0
  after without the spread).
- **INV-VSK-39 [T][BEH]** A ship the client unloads leaves none of its tiles among those the client draws. A ship's render
  chunks put its tiles into the world renderer's global tile set, and that set draws a tile wherever the ship managing its
  POSITION stands (`MixinTileEntityRendererDispatcher#preRender`), so a tile left there after its ship is gone is drawn inside
  whichever ship is next handed the claim. `PhysRenderChunk#killRenderChunk`, reached by a ship's unload
  (`PhysObjectRenderManager#killRenderers`) and by a chunk's replacement (`PhysObjectRenderManager#updateChunk`). Pinned by
  `VSShipIndexClientGroupTest#anUnloadedShipLeavesNoTileForTheClientToDraw`.
- **INV-VSK-40 [T][BEH]** A world whose saved ship record cannot be read does not load: the read refuses it rather
  than install an empty record, which would be a world with no ships and which the next save would write over the
  record still on disk (`VSDefaultCapability#readNBT`, `#unreadable`, `VSDefaultCapability.java:106-130`). Pinned by
  `VSWorldDataRecordTest#anUnreadableSavedRecordStopsTheLoadInsteadOfReadingAsNoShips`.
- **INV-VSK-41 [T][BEH]** A ship that no longer exists gives its shipyard claim back, and the next ship assembled in that
  world is built in that claim before the strip's cursor advances (`ShipChunkAllocator.java:86-103`,
  `WorldServerShipManager.java:650-658`; MECH-VSK-03). Pinned by
  `VSShipAssemblyExtentTest#aCollectedShipsClaimIsTheNextShipsClaim`.
- **INV-VSK-42 [T][BEH]** A client applies a ship index only to the world it is addressed to: an index addressed to
  another world leaves the ships of the world he is in loaded, while one addressed to his world is applied
  (`ShipIndexDataMessageHandler.java:31-39`, `:42-61`). Pinned by
  `VSShipIndexClientGroupTest#aShipIndexForAnotherWorldLeavesThisWorldsShipsAlone`.
- **INV-VSK-43 [T][BEH]** When an indexed ship arrives for a claim the client holds under another ship's record, the
  client unloads and drops that other record, so a ship built on the claim of a destroyed ship is loaded by the client
  rather than refused for a claim with two holders (`ShipIndexDataMessageHandler.java:42-54`). Pinned by
  `VSShipIndexClientGroupTest#aShipBuiltOnADestroyedShipsClaimCanBeFlownFromItsSeat`.
- **INV-VSK-50 [T][SYS]** An entity's squared distance to a point or a block keeps vanilla's meaning — the SQUARE of
  the distance from its feet to the point, or to a block's minimum corner — and a point 8 blocks or more off by its
  own address that a loaded ship manages is measured as well where that ship has it this tick (a block at its centre),
  the nearer of the two counting. So the answer is never above vanilla's, and past 8 blocks never above the
  ship-placed one. FOR: vanilla's own contract for these two methods
  (`build/rfg/minecraft-src/java/net/minecraft/entity/Entity.java:1602`, `:1610`), which every vanilla caller
  compares against a squared bound, and MECH-VSK-10 (a ship block's address is subspace). [V]
  `VS/mod/common/util/ShipAwareDistance.java:36-59`, called by both overwrites `VS/mixin/entity/MixinEntity.java:128-146`.
  Pinned by `ShipAwareDistanceTest#aDistanceToAPointIsVanillasOrTheNearerOneAShipGivesIt` and
  `ShipAwareDistanceTest#aDistanceToABlockIsVanillasOrTheNearerOneAShipGivesIt`.

- **INV-VSK-45** [T][SYS] The between-pose world transform is independent of a shared shift of the
  shipyard coordinates: it maps a point at the old pose to that same material point at the new pose.
  Equal poses give no carry; translation, rotation and a change of centre compose without introducing
  a displacement proportional to the absolute shipyard address (`ShipTransform#createTransform`).
  FOR: the maintainer's 2026-10-07 outer-hull ruling (C30 R3): the substrate carries an unheld body
  standing on the outer hull; moving the stored hull to another shipyard address cannot move that body.
  Pinned by `ShipCarryTransformTest#aMaterialPointIsCarriedWithoutShipyardAddressError` (equal poses,
  translation, rotation and changed centre, near/far shipyard and world positions).

- **INV-VSK-46 [T][SYS]** A client ship-index message may update the registry and enqueue loads or
  unloads only in its addressed dimension on the connection that received it. With no current world,
  a different dimension, or a replacement connection, it has no world effect and does not throw.
  A current message still applies all its index/load/unload entries. FOR: C18 JUMP-1/JUMP-3 keep the
  crew with its ship through a crossing, and C31 HOLD-2 prevents outgoing-world work from affecting
  a replacement presence. A ship UUID survives a crossing and is not a world address.
  `network/ShipIndexDataMessageHandler.java:25-39` retains the receiving handler before scheduling
  and validates it with the current world and wire dimension at execution. The world is not
  captured at arrival: a valid JoinGame/Respawn may be ahead of this task on the main thread.
  Pinned by `ShipReplicationConnectionIsolationTest#aCurrentIndexStillAppliesItsActualEntries`,
  `ShipReplicationConnectionIsolationTest#anOldWorldIndexCannotWriteIntoAnotherDimension`,
  `ShipReplicationConnectionIsolationTest#aPriorConnectionsIndexCannotWriteAfterReconnect`,
  `ShipReplicationConnectionIsolationTest#anIndexRetiredWithItsWorldDoesNotThrow`.
  REGIONS: `current delivery`,
  `different dimension on the same connection`, `new connection in the same dimension`, `world absent`.

- **INV-VSK-47 [T][SYS]** A pose task from an outgoing connection cannot deliver data to the replacement
  connection's ship interpolator or change its declared linear/angular motion, even when it joins the same
  dimension and loads the same ship UUID. For a loaded recipient, a current connection's task delivers the pose's actual
  six world-axis velocity components in blocks/second and radians/second. FOR: C23 DECKSYNC-3 sends
  motion with its pose for the current craft; C18 JUMP-9 restores the returning crew to that craft.
  `network/ShipTransformUpdateMessageHandler.java:32-42`, `:55-69` retains the receiving handler before
  scheduling and validates it at execution. Interpolation's timestamp rejection alone is insufficient:
  the following ShipPhysicsData writes are part of the same addressed delivery.
  Pinned by `ShipReplicationConnectionIsolationTest#aCurrentPoseDeliversItsActualLinearMotion`,
  `ShipReplicationConnectionIsolationTest#aCurrentPoseDeliversItsActualAngularMotion`,
  `ShipReplicationConnectionIsolationTest#aPriorConnectionsPoseCannotOverwriteCurrentLinearMotion`,
  `ShipReplicationConnectionIsolationTest#aPriorConnectionsPoseCannotOverwriteCurrentAngularMotion`.
  REGIONS: `current linear motion`, `current angular motion`, `old connection linear motion`,
  `old connection angular motion`.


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
  FOR: maintainer ruling 2026-10-19, *"И починку в VS тогда"* — a hull's rest must not depend on how many world blocks
  happen to report the same point under it; the rest bound is INV-VSK-15's.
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
  FOR: maintainer ruling 2026-10-19, *"И починку в VS тогда"* — a hull at rest is pushed along its support's
  normal, and a tilted normal walks it sideways; the rest bound is INV-VSK-15's.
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
  stands still. A contact the hull merely STANDS on supports it too: one lying the way gravity pulls, within the
  step's skin (a contact at all, INV-VSK-33), whose point the hull moves with by the rest bound — a hull held at its
  support's surface, gravity kept off it by whatever holds it, is carried by that surface all the same
  (`Support#standing`) [V] `WorldPhysicsCollider.java` (`settle`, `Support#standing`). A craft RESTS on its
  support when it was carried and moves relative to the support by no more than
  two steps of free fall; on terrain that is the craft's own speed, as it always was. Nothing supports anything
  without gravity. Pinned by `CollisionLawsTest#aDeckSupportsWhatStandsOnItAndRestIsRelativeToIt`,
  `CollisionLawsTest#aHullHeldAtItsSupportsSurfaceIsCarriedAndOneFallingOntoItIsNot`. REGIONS:
  `on terrain`, `on a deck`, `under a deck`, `on a moving deck`, `zero g`, `held at the surface`, `falling onto it`,
  `brushing a wall`. FOR: maintainer rulings 2026-10-22,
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

- **INV-VSK-49** `[T][SYS]` A ship turning at any non-zero angular velocity, however slow, turns: each physics
  step advances its attitude by |ω| times the step's simulated seconds about ω; only an exactly zero ω leaves
  it as it was (`PhysicsCalculations.java:356-376`). FOR: ship-guidance INV-GDN-14 — a hull that
  steers by leaning is flown by attitude corrections of a few milliradians, which the flight law asks for as
  rates of a few hundredths of a radian a second. Pinned by
  `VSShipMotionServerTest#aSlowRotationTurnsTheHull`, at 0.01 rad/s about one axis; the law sits inside the
  world-bound integrator, so no fast test reaches it yet.

- **INV-VSK-51 [T][SYS]** Vendored VS blocks and items carry their own `valkyrienskies` domain in registry
  and model MRL lookups. `BaseBlock` and `BaseItem` pass `ValkyrienSkiesMod.MOD_ID` as the first
  argument of `setRegistryName(MOD_ID, name)` and never call bare `setRegistryName(name)`, which would
  take the active host container's `stellurgy` domain while assets sit under `assets/valkyrienskies/`
  (`VS/mod/common/util/BaseBlock.java:12-15`, `VS/mod/common/util/BaseItem.java:9-18`,
  `VS/mod/common/ValkyrienSkiesMod.java:77-78`). Model MRLs derive from `item.getRegistryName()` and block
  models from those registry names, so both point into `assets/valkyrienskies/` where the four VS
  blockstates live (`VS/mod/proxy/ClientProxy.java:20-23`); the blockstates for `captains_chair`,
  `passenger_chair` and `boat_chair` map each of `facing=north`, `facing=south`, `facing=east`,
  `facing=west` plus `inventory`, and `vs_water_pump` maps `normal` and `inventory`, each in a non-multipart
  blockstate, and `vs_ship_tracker` has `models/item/vs_ship_tracker.json` under `assets/valkyrienskies/`
  (variant keys and asset presence pinned here; model/texture resolution of those variants is pinned
  under `INV-CLR-47`). Registering under this domain gives block ids `valkyrienskies:captains_chair`,
  `valkyrienskies:passenger_chair`, `valkyrienskies:vs_water_pump`, `valkyrienskies:boat_chair` and item
  `valkyrienskies:vs_ship_tracker` (`VS/mod/common/ValkyrienSkiesMod.java:221-237`,
  `VS/mod/common/RegisterEvents.java:29-40`); item `MissingMappings` handling remaps only
  `libvulpes:productcrystal`, so pre-change `stellurgy:` VS ids are not remapped
  (`src/main/java/dev/stannismod/stellurgy/libvulpes/LibVulpes.java:284-292`).
  REGIONS: `vs explicit registry domain`, `vs blockstate variant coverage`.
  FOR: maintainer ruling «Никто не строил миры под это, мод не выпущен» (gloss: 0.1.0 makes a clean break from pre-release saves, so registry ids may change in place without migration) and maintainer ruling 2026-12-24 «при правках моделей и прочих ресурсов НЕ требуется запускать клиентские тесты, достаточно чекера корректности формата» (gloss: model and resource edits are verified by format and binding checkers without client or server boots).
  Pinned by `unit/AssetBindingsContractTest#vendoredVsBlocksAndItemsRegisterInTheirAssetDomain`.

## Failure modes & edge cases

- **Three VS item JSON recipes are never loaded, and those items have no other recipe.** Forge's JSON recipe
  loader scans `assets/<modId>/recipes/` only for active `ModContainer`s
  (`net/minecraftforge/common/crafting/CraftingHelper.java:633,684-688` in decompiled Forge). `valkyrienskies`
  is not an active mod container (`MECH-VSK-01`), and neither `src/main/resources/assets/stellurgy/recipes/`
  nor VS's code recipe method (`VS/mod/common/ValkyrienSkiesMod.java:196-205`) supplies a recipe for
  `boat_chair`, `vs_ship_tracker` or `vs_water_pump`, so the three files under
  `valkyrienskies/src/main/resources/assets/valkyrienskies/recipes/` are inert and those three items are
  craftable by no recipe [V].
- **Refused assembly is silent to the caller.** Too big, bedrock reached or past the reach: logged with its reason, the entry is skipped, and
  the claim it was given is handed back (`refuseSpawn`) — the caller that queued it has already been handed the uuid, so the log
  is all it ever sees of the refusal
  [V] `WorldServerShipManager.java:343-348`, `:577-582`, `ShipChunkAllocator.java:98-104`.
- **The number of ships ALIVE in one world at once is bounded**: ship N sits at block Z ≈ 51 200·N, and vanilla's
  light code stops treating Z ≥ 30 000 000 as valid, so a world holding ~586 ships at once runs past it
  [V] `build/rfg/minecraft-src/java/net/minecraft/world/World.java:261`. Claims are given back (MECH-VSK-03), so
  it is the count alive at once that is bounded, not a world's lifetime count of assemblies.
- **An unreadable saved ship record stops the world from loading**, and a record that cannot be serialized
  stops the save, leaving the file on disk as the last save that succeeded (`VSDefaultCapability#readNBT`,
  `#writeNBT`, `#unreadable`): neither installs or writes an EMPTY record, which the next save would make
  permanent. [T] `test/unit/VSWorldDataRecordTest` (the read half; a serializer that fails cannot
  be arranged without a stand-in, so the write half is unpinned).
- **Immediate load stalls the game thread** for 289 chunk loads (`ClaimedChunkCacheController.java:95-104`).
- **The contact solve has no answer in a corner `[A]`.** A hull pressed into a floor and a wall at once is a step whose answer
  wanders by ~1e-2 blocks per engine second between 8 and 16 000 passes, merged or not — the friction of the two faces never
  settles (measured 2026-10-21 against `ContactSolve.solve`; noted, not asserted, in `CollisionLawsTest#aPointReportedByManyBlocksIsOneContact`).
- **Travel beyond the resolved band has no tunnelling guarantee.** Speculative contacts use the step's travel
  bound plus a margin, capped by the hull's resolved band (INV-VSK-33). The fast acceptance covers plates at
  300 blocks per engine second and multiple step phases; it does not establish collision at arbitrary speed.
  A ship the physics loop does not step — the first 20 ticks after it loads, or physics off — is not collided with at all.
- **Cross-thread reads are unsynchronised beyond the pose.** The physics thread iterates `activeForcePositions` while the game thread edits it (the source says so,
  `PhysicsCalculations.java:191-193`). The pose watchdog no longer reads the live `watchingPlayers` list: it iterates an immutable
  copy the game thread publishes after each refill, destroy and unload (`PhysicsObject#getPublishedWatchingPlayers`;
  unpinned — a two-thread race).
- **A ship destroyed this tick leaves the physics snapshot at once**: `WorldServerShipManager#tick` republishes the (`volatile`) snapshot
  right after its destroy loop; a step already in flight still holds the old list (unpinned — thread timing).
- **The client index handler drops an index addressed to another world**, as the pose handler does (INV-VSK-42).
- **The client is never told a ship was forgotten** — the index message only adds, loads and unloads. Since claims are handed out
  again, a stale record would leave two client records on one claim, and `QueryableShipData#getShipFromChunk` throws on two, which
  `VSBridge#shipIdManagingBlock` reads as "no ship": every pilot gate on a reused claim would stay shut. The handler therefore lets
  a record arriving for a claim unload and remove any other record holding it (INV-VSK-43).

- **Non-vanilla world providers**: a world that never fired `WorldEvent.Load` throws on first manager access (`MixinWorld.java:481-486`); one without the capability throws (`ValkyrienUtils.java:124-133`).

## Integration seams

- **Stellurgy → VS (the port).** Exclusively `integration-vs.md` / C11; the flight computer tile `TileAdvancedFlightComputer` implements
  `IPhysicsBlockController` itself.
- **VS → Stellurgy (calls this tree makes into Stellurgy code).** Regenerate the list with
  `grep -rn "dev.stannismod.stellurgy" valkyrienskies/` — it is the hosting (`Stellurgy.instance.valkyrienSkies`), `WorldRuntime` parts (altitude band, pose clock, client
  render state), `DamageState` (carry, MECH-VSK-04/12), and `AtmosphereDensity`/`FreeFlightPhysics` (drag, MECH-VSK-09), `StellurgyWorldGravity`
  (gravity, MECH-VSK-09/17), the config flag `shipsCollide` read once per physics step and `ShipCollisionEvent` posted on the game thread
  (MECH-VSK-17). Each new such call is a coupling this doc and C11 should name.
- **Mixins (our own, against vanilla).** `mixins.valkyrienskies.json` — see `mixins-asm-coremod` and C6. No production mixin targets
  this tree: it is edited in place, and VS's own `loadAndUnloadShips` already treats a ship that is already loaded as a satisfied request.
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
| MECH-VSK-01 | `test/unit/AssetBindingsContractTest.java:1227` (`INV-VSK-51`) |
| MECH-VSK-06 | `test/server/SpaceSlotVsShipPersistTest.java:84` |
| MECH-VSK-07 | `test/server/VSCrossingLeavesNoShipBehindTest.java:78` |
| MECH-VSK-12 | `test/server/ShipDamageSurvivesRelocationTest.java:93` |
| MECH-VSK-13 | `test/unit/StandingOnAHullCountsAsBeingAtItTest.java:47` |
| MECH-VSK-15 | none (`[V]` only) |
| INV-VSK-13 | `test/server/VsVendorSmokeTest.java:42`, `test/server/VSShipMotionServerTest.java:94` |
| INV-VSK-39 | `test/client/VSShipIndexClientGroupTest#anUnloadedShipLeavesNoTileForTheClientToDraw` |
| INV-VSK-46 | `test/client/ShipReplicationConnectionIsolationTest` (real scheduled jobs through current delivery, transfer, reconnect and unload) |
| INV-VSK-47 | `test/client/ShipReplicationConnectionIsolationTest` (current and retired-connection delivery to loaded recipients, with linear and angular inputs) |
| INV-VSK-14..22, -24..29, -31..34 | `test/unit/CollisionLawsTest.java` (the solve, the shapes, ship-against-ship contacts, meetings, gaps) |
| INV-VSK-35 | `test/server/TierTwoCraftFlightModelGroupTest.java` (`aCraftDroppedOntoTheGroundStopsAtItAndBounces`) |
| INV-VSK-29, -30 | `test/server/TierTwoCraftFlightModelGroupTest.java` (`aCraftLetDownOnAnotherShipsDeckRestsThere`) |
| INV-VSK-49 | `test/server/VSShipMotionServerTest#aSlowRotationTurnsTheHull` |
| INV-VSK-50 | `test/unit/ShipAwareDistanceTest#aDistanceToAPointIsVanillasOrTheNearerOneAShipGivesIt`, `#aDistanceToABlockIsVanillasOrTheNearerOneAShipGivesIt` |
| INV-VSK-51 | `test/unit/AssetBindingsContractTest.java:1227` |

(All under `src/test/java/dev/stannismod/stellurgy/`.) `checkTestBindings` reports current anchor coverage
from compiled tests; an observation alone is not a pin. **No test found** for: the pose-send watchdog —
`poseSendIsOverdue` appears in no file under `src/test` or `testframework`; the deconstruct states — named in
`VSShipAssemblyExtentTest`'s javadoc as the half of INV-VSK-06 no instrument can stage; the terrain collider —
its contacts are observed through the test mixin `MixinWorldPhysicsColliderContacts`, which feeds
`PhysicsStepWindow`, but no test of it exists. A test-only mixin records each refused spawn with VS's own
reason and each spawn's flood result
(`src/test/java/dev/stannismod/stellurgy/test/mixin/MixinWorldServerShipManagerDiag.java:78,118`); it asserts nothing.

## Open questions

- Does Forge write a world capability for every dimension, or only dimensions with their own `WorldInfo`? `[A]` — nothing in the test corpus asserts even that a slot world round-trips.
