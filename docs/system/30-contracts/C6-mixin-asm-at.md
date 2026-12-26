---
id: C6-mixin-asm-at
covers: [mixins.stellurgy.json, mixins.valkyrienskies.json, stellurgy_at.cfg, StellurgyMixinPlugin, StellurgyPlugin]
confidence: high
owner-subsystem: mixins-asm-coremod
---

# C6 — Mixin targets / access transformer

The bytecode-weaving contract: what Stellurgy injects into vanilla classes, how the config is
registered, and which fields it widens via AT. All behavioural mechanics are **owned by** the subsystem
doc `mixins-asm-coremod` (`MECH-MIX-*`, `INV-MIX-*`); this contract is the consolidated seam table +
the dev-vs-prod risk surface. Do not re-derive mechanics here — cite the anchors. The set of Stellurgy's
own mixins is the `mixins` / `client` arrays of `mixins.stellurgy.json`; a mixin absent from the table
below is unaudited, not non-existent. The vendored physics engine's own `mixins.valkyrienskies.json` is
tabulated in its own section below (its `client` array; the common array's mixins are named by the
clauses that rest on them — C8, C11, C23, C30 — and mapped in `20-subsystems/valkyrienskies.md`).

## Registration path (single, no manifest fallback)

- Config `mixins.stellurgy.json` is registered **only** through
  `StellurgyPlugin implements IEarlyMixinLoader.getMixinConfigs()` (`asm/StellurgyPlugin.java:31-38`),
  which queues it together with `mixins.valkyrienskies.json` — the vendored physics engine's own config,
  queued at the early coremod point so its interface-injection mixins apply before any world class is
  loaded → **MECH-MIX-01**. The coremod deliberately holds no `org.spongepowered.asm.*` reference:
  referencing it from the AppClassLoader re-initiates `GlobalProperties$Keys` on a
  second classloader and ends in a `LinkageError` / "No mixin host service is available".
- The jar manifest carries **`FMLCorePlugin`** (from `coremod_plugin_class_name`) and **`FMLAT`**
  (`build.gradle:234-247`) and **no `MixinConfigs` attribute**, so MixinBooter's `IEarlyMixinLoader`
  queue is the sole load path in dev and in packaged jars. No double-registration risk. `[V]`
- `refmap: mixins.stellurgy.refmap.json` (`mixins.stellurgy.json`, from `mixin_refmap` in
  `gradle.properties:115`); every target is SRG-remapped and depends on the refmap.
- `"required": true`, no `injectors` block (so Mixin's `defaultRequire` is 0), `plugin` =
  `StellurgyMixinPlugin`, `client` = the client-only mixins, `server: []`.

## Consolidated seam table

All targets are vanilla or Forge classes, except the five `@Pseudo` rows at the table's end, whose
targets are Distant Horizons' own classes (under `com.seibel.distanthorizons.`) — an optional mod
this project does not compile, named against the pinned DH 3.3.3 coordinate
(`gradle/scripts/dependencies.gradle:125`). A `@Pseudo` mixin is skipped whole when DH is absent,
so its `require = 1` bites only a DH-present run whose DH reshaped the target; those rows carry
`remap = false` — mod classes, outside the SRG namespace, no refmap entry. Behaviour anchor =
`MECH-MIX-*` in `mixins-asm-coremod` (`—` = described by the mixin's own javadoc and the subsystem
doc's key-types table). Guard column:
`req 1` = the injector carries `require = 1` and fails the load on a miss; `req 0` = `require = 0`
explicitly; `cfg` = no explicit `require`, so the config default 0 applies and a miss is a silent no-op.

> **The standing rule:** a mixin target must be a class this mod does NOT compile — vanilla Minecraft,
> Forge, or (as `@Pseudo` only, per the rows below) an optional soft dependency's classes. A target
> inside `src/` or `valkyrienskies/` is an edit waiting to be made, not an injection
> point. The flight-computer tile and the vendored physics tree are therefore changed in place, not
> woven — the substrate's move-head exclusion for a frame-resolved body (C30 ENT-7) and its
> displacement measurement's publication guard (C31 HOLD-3) live inside the vendored classes
> themselves.

| Mixin (`mixin/`) | Target | Injector @ point | Side | Anchor | Guard |
|---|---|---|---|---|---|
| MixinEntityGravity | Entity + EntityFallingBlock + EntityMinecart + EntityTNTPrimed | `@Inject onUpdate` HEAD | common | MECH-MIX-03 | cfg |
| MixinEntityPlayerInventoryAccess | EntityPlayer | `@Redirect` `Container.canInteractWith` in `onUpdate` | common | MECH-MIX-04 | cfg |
| MixinEntityPlayerMPInventoryAccess | EntityPlayerMP | `@Redirect` `Container.canInteractWith` in `onUpdate` | common | MECH-MIX-04 | cfg |
| MixinWorldSetBlockState | World | `@Inject setBlockState(BlockPos,IBlockState,I)Z` RETURN | common | MECH-MIX-05 | req 1 |
| MixinWorldEnvironmentAtWorldPoint | World | environmental HEAD hooks on `isRainingAt`, `getBiome`, `getLight(BlockPos,boolean)`, `canSeeSky`; raw `canSeeSky` redirect in `getRawLight`; scoped by the current craft `[V][BEH]` | common | C30 ENT-9 | visibility and engine req 1; other hooks cfg |
| MixinWorldEntitySpawnerEnvironment | WorldEntitySpawner | redirect `EntityLiving.getCanSpawnHere` in `findChunksForSpawning` to the candidate's complete environment scope `[V][BEH]` | common | C30 ENT-9 | req 1 |
| MixinForgeSpawnerEnvironment | ForgeEventFactory | redirect `EntityLiving.getCanSpawnHere` in `canEntitySpawnSpawner` (explicit spawner signature), Forge owner unmapped, vanilla invocation remapped `[V][BEH]` | common | C30 ENT-9 | req 1 |
| MixinEntityMobSpawnLight | EntityMob | redirect raw SKY query in `isValidLightLevel` to environmental sky `[V][BEH]` | common | C30 ENT-9 | req 1 |
| MixinLivingDespawnWorldPoint | EntityLiving | redirect X/Y/Z field reads in `despawnEntity` to continuous world coordinates `[V][BEH]` | common | C30 ENT-9 | req 1 each |
| MixinSnowmanWorldClimate | EntitySnowman | redirect first biome column and both positional temperatures in `onLivingUpdate` `[V][BEH]` | common | C30 ENT-9 | req 1 / 2 |
| MixinWorldServerMulti | WorldServerMulti | `@Inject <init>` RETURN | common | MECH-MIX-06 | cfg |
| MixinWorldServer | WorldServer | `@Redirect setWorldTime(J)` ordinal 0 in `tick` | common | MECH-MIX-07 | cfg |
| MixinPlayerList | PlayerList | `@Redirect updateTimeAndWeatherForPlayer` → `WorldServer.isRaining()`; `@Inject` same method at TAIL | common | MECH-MIX-08 | req 1 (both) |
| MixinWorldProvider | WorldProvider | `@Inject setWorld` HEAD — installs a Stellurgy dimension's per-dimension `WorldInfo` before the chunk provider reads it; deliberately NOT gated by `perDimWorldInfo` | common | — | cfg |
| MixinEntityCellVoid | Entity | `@Redirect` `outOfWorld()` in `onEntityUpdate` — skipped in a cell slot world (`WorldProviderSpaceSlot` and NOT hyperspace), so the centred cell's negative half is not the void (`MixinEntityCellVoid.java:55-65`) `[V]` | common | — | cfg |
| MixinEntityDeckHeld | Entity | `@Inject setPosition` HEAD notifies result writes; RETURN publishes an actual network driver's authoritative result, including initial WORLD control, with replay/deck/calculation writes suppressed by their owners. `@Inject addPassenger/removePassenger` RETURN validates the server control interval immediately on actual passenger changes. Client refresh uses its complete-packet boundary instead. `@Unique` body-owned state implements `DeckHeld` and `VehiclePlacementBody`, including the increasing placement-request order (C31). Allocation itself uses ordinary methods. `[V]` | common | C31 HOLD-2, HOLD-3, HOLD-4 | req 1 |
| MixinEntityMinecartDeckWrite | EntityMinecart | `@Inject setPosition` HEAD — the base method's write admission on the one deck body whose `setPosition` override does not call super, so a foreign write on a held cart reaches `DeckFrameTick.noteWrite` and drops its cached gravity-field read `[V]` (`MixinEntityMinecartDeckWrite.java:37-47`) | common | C30 ENT-4; C31 HOLD-3 | cfg |
| MixinWorldDeckFrameTick | World | `@Redirect` `Entity.onUpdate()` in `updateEntityWithOptionalForce` — an entity a deck holds is updated there, by its own unmodified code, in the deck's frame (`MixinWorldDeckFrameTick.java:21-27`) `[V]` | common | — | cfg |
| MixinNetHandlerPlayerDeckFrame | NetHandlerPlayServer | `@Redirect` `EntityPlayerMP.onUpdateEntity()` and `setPositionAndRotation(DDDFF)V` in `update` — run and restore a server player's living update in the deck frame. Movement ownership is reconciled by the bound's accepted path below | common (server logic) | — | cfg |
| MixinEntityLivingDeckFrame | EntityLivingBase | `@Redirect` `onLivingUpdate()` in `onUpdate` — the client runs the living update of the player it plays in his deck's frame (`MixinEntityLivingDeckFrame.java:21-27`) `[V]` | common | — | cfg |
| MixinEntityShipLocalMove | Entity (`priority = 0`) | `@Inject move` HEAD, cancellable — claims `Entity.move` before the physics mod: a body a deck holds is replayed against the deck's blocks in the deck's frame; otherwise inert unless armed through `ShipLocalMoveControl` | common | — | cfg |
| MixinEntityPlayerJetpackKeys | EntityPlayer | none — `@Unique` per-player jetpack thrust-key state | common | — | n/a |
| MixinEntityTrackerRiderSeesVehicle | EntityTrackerEntry | `@Inject isVisibleTo` HEAD, cancellable — a player never loses sight of the vehicle he is riding | common | — | req 1 |
| MixinNetHandlerDeckMovementBound | NetHandlerPlayServer | `@Inject processPlayer` HEAD records the starting point; `@Redirect` the first `isInvulnerableDimensionChange()` substitutes the deck bound; an injection after the sole `lastGoodX` write marks vanilla acceptance; TAIL judges the bound and only then reconciles client ownership. Pending-teleport and rejected movement cannot publish an owner | common (server logic) | — | acceptance require/expect/allow 1 |
| MixinPlayerMovementDeckOwner | CPacketPlayer | `@Inject readPacketData/writePacketData` HEAD encodes the explicit nullable deck-owner UUID in the base codec used by all movement variants; implements `DeckMovementPacket` | common | C31 HOLD-5 | req 1 |
| MixinClientMovementDeckOwner | NetHandlerPlayClient | `@Inject sendPacket` HEAD captures the actual local player's deck owner for every outgoing CPacketPlayer variant | **client** | C31 HOLD-5 | req 1 |
| MixinPassengerDeckHandoff | SPacketSetPassengers | Entity constructor RETURN captures an optional exact deck point; codec TAIL writes/reads body/controller UUIDs, dimension, intent, ship and S coordinates | common | C23 DECKSYNC-1; C31 HOLD-2 | req 1 |
| MixinClientPassengerDeckHandoff | NetHandlerPlayClient | handleSetPassengers RETURN offers the declared S point only to its matching actual local controller; pending-seed sequence/tombstones absorb repeated handoffs | **client** | C23 DECKSYNC-1; C31 HOLD-2 | req 1 |
| MixinVehicleMovementDeckPoint | CPacketVehicleMove | Entity constructor RETURN captures body identity, explicit owner, current S point and observed/resolved placement sequences; codec TAIL writes/reads the declaration and validates the receipt order; implements the server world-target setter separately | common | C23 DECKSYNC-1; C31 HOLD-3, HOLD-5 | req 1 |
| MixinVehicleCorrectionDeckPoint | SPacketMoveVehicle | Entity constructor RETURN captures the actual correction identity/owner/S point and allocates its body placement sequence; codec TAIL shares DeckVehicleMovement encoding then the positive long sequence; separate shadows because SRG coordinate fields differ from the client movement packet | common | C23 DECKSYNC-1; C31 HOLD-5 | req 1 |
| MixinClientVehicleDeckCorrection | NetHandlerPlayClient | handleMoveVehicle's sole getX validates the addressed local vehicle and request order, queues unknown transform/field data, and decodes ready S through the client pose; after the sole setPositionAndRotation, ends the actually applied promise before the original acknowledgement | **client** | C23 DECKSYNC-1; C31 HOLD-2/4/5 | require/expect/allow 1 |
| MixinServerVehicleDeckMovement | NetHandlerPlayServer | processVehicleMove's sole getX call checks the current observed/resolved placement receipt and decodes S through the server pose after raw/controller checks; redirects both correction constructors to retain an unresolved request and both vehicle position/rollback writes to suppress external-placement publication; after serverUpdateMovingPlayer, rechecks exact body/controller then commits ownership | common (server logic) | C23 DECKSYNC-1; C31 HOLD-3, HOLD-5 | require/expect/allow 1 for injections, 2 for each redirect |
| MixinNetworkManagerQueueDrain | NetworkManager | flushOutboundQueue acquires the existing exclusive write lock instead of the shared read lock, serializing queue consumers with each other and with enqueuers; both normal and exceptional unlock sites release that write lock | common | C2; C18 continuity | require/expect/allow 1 for lock, 2 for unlock; JDK calls unremapped |
| MixinClientMovementOwnerReport | EntityPlayerSP | `@Inject onUpdateWalkingPlayer` HEAD makes the ordinary position report due when the actual owner differs from the body's last sent declaration; the existing movement sender retains coordinate and rotation bookkeeping | **client** | C31 HOLD-5 | req 1 |
| MixinNetHandlerServerTeleportCount | NetHandlerPlayServer | `@Inject setPlayerLocation(DDDFFLjava/util/Set;)V` HEAD — counts new placement requests even at the same coordinates; `@Redirect` the four five-argument calls in `processPlayer` — scopes vanilla's automatic retry/corrections; `@Inject sendPacket` HEAD — sends origin metadata before each vanilla position-look (C31 HOLD-2) `[V]` | common (server logic) | — | count req 1; origin req 1; automatic calls require/expect/allow 4 |
| MixinPlayerPosLookTeleportId | SPacketPlayerPosLook | `@Accessor teleportId` — the server reads the id it serializes; vanilla's getter is stripped on the server | common | — | accessor |
| MixinAcidRainRender | EntityRenderer | `@Redirect` `GlStateManager.color(FFFF)` in `renderRainSnow` | **client** | MECH-MIX-09 | req 0 |
| MixinNetHandlerFFCameraRepin | NetHandlerPlayClient | `@Inject handlePlayerPosLook` HEAD + RETURN | **client** | MECH-MIX-10 | cfg |
| MixinNetHandlerClientTeleportCount | NetHandlerPlayClient | `@Inject handlePlayerPosLook` TAIL — consumes server origin metadata by vanilla teleport id; counts new requests even at unchanged coordinates; missing origin counts with a once-per-connection diagnostic (C31 HOLD-2) `[V]` | **client** | — | req 1 |
| MixinEntityRendererShipEye | EntityRenderer | `@Redirect` the `GlStateManager.translate(0,-eyeHeight,0)` in `orientCamera` — offsets the camera along the SHIP's up | **client** | — | req 0 |
| MixinRenderLivingBaseShipRoll | RenderLivingBase | `@Inject applyRotations` HEAD + `@ModifyVariable` (yaw) — stands an aboard model on its deck | **client** | — | req 0 |
| MixinRenderArmorStandShipRoll, MixinRenderSquidShipRoll | RenderArmorStand, RenderSquid | the same two hooks on each renderer's own `applyRotations(EntityArmorStand/EntitySquid;FFF)V` — vanilla's override of the method above calls no `super`, so the base hook never runs for these bodies (`build/rfg/minecraft-src/…/RenderArmorStand.java:52`). `RenderDragon` skips `super` too and is left: it turns by its own movement offsets, not `rotationYaw`, and no deck holds a dragon `[V]` | **client** | — | req 0 |
| MixinEntityDeckLookTurn | Entity | `@Inject turn` HEAD, cancellable — raw mouse-look in the DECK frame for the local player resolved aboard | **client** | — | cfg |
| MixinWorldDeckFrameQueries | World (`priority = 2100`) | `@Inject` HEAD + RETURN on `getEntitiesInAABBexcluding` and typed `getEntitiesWithinAABB` — HEAD takes the box the caller ASKED (the substrate's replaced body reassigns it to the translated world box), RETURN splices the craft's held bodies into the answer at their deck points; the priority sits above the substrate's own `MixinWorld` (2018), so the injections land in its replaced body `[V]` (`MixinWorldDeckFrameQueries.java:28-57`) | common | C30 ENT-6 | cfg |
| MixinEntityBodyFrameMove | Entity | redirects inside `move`: the `posX/Y/Z` reads, all four `getCollisionBoxes` calls, `stepHeight`, the `motionX/Z` writes, `Block.onLanded`, the `new BlockPos` floor, `BlockPos.down()` and `moveRelative`'s `rotationYaw`; `resetPositionToBB` HEAD cancelled — while a body frame resolves the move, vanilla collides, steps, damps, lands and floors on the frame's own axes and the world position is restored before chunk registration `[V]` (`MixinEntityBodyFrameMove.java:21-102`) | common | C8 CREW-C17 | cfg |
| MixinLivingBodyFrame | EntityLivingBase | in `travel`: `@ModifyConstant` on the 0.98 contact damping (with a `@ModifyVariable`/`@Inject` pair reading and finishing it), on the 0.08 / −0.08 / 0.02 gravity constants, `@Redirect` on both pooled floor-point queries; `rotationYaw` redirected in `moveRelative`/`jump` — a living body's gravity, contact damping, ground friction and heading act on its frame's axes while the frame update runs `[V]` (`MixinLivingBodyFrame.java:18-70`) | common | C8 CREW-C17 | req 1 (fluid 2; redirects cfg) |
| MixinDhDataMigrator | DH `core.file.fullDatafile.V2.DataMigratorV1` | `@Redirect` `ThreadPoolExecutor.execute` in `<init>` wraps the queued V1→V2 migration in an `OwnedMigration` that releases the V1 provider in `finally`; `@Inject close` HEAD drains it — or retires the provider directly when the constructor never queued one (DH's missing-executor branch still constructs the repository) (`MixinDhDataMigrator.java:24-39`) `[V]` | common | dh-integration MECH-DH-06; INV-SPC-27 | req 1 (both) |
| MixinDhFullDataProvider | DH `core.file.fullDatafile.V2.FullDataSourceProviderV2` | `@Inject close` HEAD — retires the migration before DH shuts down the updater it may still be using (`MixinDhFullDataProvider.java:18-21`) `[V]` | common | INV-SPC-27 | req 1 |
| MixinDhServerLevelIdentity | DH `common.wrappers.world.ServerLevelWrapper` | `@Inject getDhIdentifier` HEAD, cancellable — a `WorldProviderPlanet` level is named by its captured logical identity instead of DH's own key (`MixinDhServerLevelIdentity.java:18-23`) `[V]` | common | dh-integration MECH-DH-03, MECH-DH-04; INV-SPC-25 | req 1 |
| MixinDhClientLevelIdentity | DH `common.wrappers.world.ClientLevelWrapper` | `@Inject <init>` RETURN captures the client cache identity for a planet level; `@Inject getDhIdentifier` HEAD, cancellable answers with that captured key, so an old wrapper keeps the identity of the world it was built for (`MixinDhClientLevelIdentity.java:20-33`) `[V]` | **client** | dh-integration MECH-DH-04; INV-SPC-25 | req 1 (both) |
| MixinDhServerKeyedClientIdentity | DH `common.wrappers.level.ServerKeyedClientLevelWrapper` | `@Inject getServerLevelKey` HEAD, cancellable — a native level-key message can lag Respawn; the pre-world metadata already names this exact store (`MixinDhServerKeyedClientIdentity.java:17-24`) `[V]` | **client** | dh-integration MECH-DH-04; INV-SPC-25 | req 1 |
| MixinBlockRendererDispatcherVariableComposition | BlockRendererDispatcher | `@Inject renderBlock(Lnet/minecraft/block/state/IBlockState;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/world/IBlockAccess;Lnet/minecraft/client/renderer/BufferBuilder;)Z` HEAD, cancellable — `cir.setReturnValue(false)` iff `CompositionRenderSuppression.shouldSuppress` is true for that member position on a client world (`MixinBlockRendererDispatcherVariableComposition.java:25-36`) `[V]` | **client** | client-render MECH-CLR-39 | req 1 |
| MixinBlockVariableCompositionCulling | Block | `@Inject shouldSideBeRendered(Lnet/minecraft/block/state/IBlockState;Lnet/minecraft/world/IBlockAccess;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/util/EnumFacing;)Z` RETURN, cancellable — when vanilla return is false, sets true iff `pos.offset(side)` is in suppression snapshot (`shouldCullNeighbour`); never cancels true→false (`MixinBlockVariableCompositionCulling.java:25-37`) `[V]` | **client** | client-render MECH-CLR-39 | req 1 |

### The vendored config `mixins.valkyrienskies.json` — the wire-path mixins

The physics engine's own config (queued by the same loader, its `org.valkyrienskies.mixin` package)
carries its own `mixins` / `client` arrays beside `mixins.stellurgy.json`'s. The rows below name its
wire-path members — the two ways it touches the client↔server movement path; its other members are
unaudited, not non-existent. None declares `require`, and that config has no `injectors` block, so a
miss is a silent no-op for every one of them.

| Mixin (`org.valkyrienskies.mixin.`) | Target | Injector @ point | Side | Anchor | Guard |
|---|---|---|---|---|---|
| MixinCPacketPlayer | CPacketPlayer | `@Inject readPacketData`/`writePacketData` HEAD — makes every player-movement packet carry the substrate's `PlayerMovementData` piggyback (C2's movement extension); implements `IHasPlayerMovementData` (`MixinCPacketPlayer.java:18-26`, registered `mixins.valkyrienskies.json:13`) `[V]` | common | C2; C23 DECKSYNC-7 | cfg |
| MixinCPacketPlayerClient | CPacketPlayer | `@Inject <init>(Z)V` RETURN — stamps a freshly generated `PlayerMovementData` into the base packet at client construction (`MixinCPacketPlayerClient.java:15-19`, `mixins.valkyrienskies.json:38`) `[V]` | **client** | C2 | cfg |
| MixinCPacketPlayerPosition | CPacketPlayer.Position | `@Inject <init>(DDDZ)V` RETURN — the same stamp for the position variant (`MixinCPacketPlayerPosition.java:15-19`, `mixins.valkyrienskies.json:39`) `[V]` | **client** | C2 | cfg |
| MixinCPacketPlayerPositionRotation | CPacketPlayer.PositionRotation | `@Inject <init>(DDDFFZ)V` RETURN — the same stamp for the position+rotation variant (`MixinCPacketPlayerPositionRotation.java:15-19`, `mixins.valkyrienskies.json:40`) `[V]` | **client** | C2 | cfg |
| MixinCPacketPlayerRotation | CPacketPlayer.Rotation | `@Inject <init>(FFZ)V` RETURN — the same stamp for the rotation variant (`MixinCPacketPlayerRotation.java:15-19`, `mixins.valkyrienskies.json:41`) `[V]` | **client** | C2 | cfg |
| MixinCPacketPlayerDigging | CPacketPlayerDigging | `@Inject processPacket` HEAD + RETURN — wraps the vanilla handler in `ITransformablePacket` pre/post-processing, the interface's own fix for "a packet that must be transformed into ship space to work properly (Digging packets for example)": when the packet's target block is on a ship the player is backed up and teleported into the ship's subspace frame before the handler runs, then restored; `getPacketParent` resolves the ship managing the dug position (`MixinCPacketPlayerDigging.java:22-42`, `mixins.valkyrienskies.json:14`) `[V]` | common | — | cfg |
| MixinCPacketPlayerTryUseItemOnBlock | CPacketPlayerTryUseItemOnBlock | the same HEAD + RETURN wrap of `processPacket` for block-use packets; `getPacketParent` resolves the ship managing the clicked position (`MixinCPacketPlayerTryUseItemOnBlock.java:23-43`, `mixins.valkyrienskies.json:15`) `[V]` | common | — | cfg |
| MixinCPacketUpdateSign | CPacketUpdateSign | the same HEAD + RETURN wrap of `processPacket` for sign-edit packets; `getPacketParent` resolves the ship managing the sign's position (`MixinCPacketUpdateSign.java:22-42`, `mixins.valkyrienskies.json:16`) `[V]` | common | — | cfg |

The pre/post pair is the substrate's own fix (`fixes/ITransformablePacket.java:34-64`): the backup is
taken only when the packet's target block is on a ship, and the restore is driven by the backup's
presence, not by the parent lookup repeating.

Client/server split (`mixins.stellurgy.json`): `client` = the client mixins above (never woven on a
dedicated server); `server: []`; the rest are in the common `mixins` array.

**No `@Accessor` / `@Invoker` anywhere** in the mixin package. Field widening is done via AT instead —
deliberate: an AT applies at classload independent of refmap state, whereas an `@Accessor` depends on the
refmap and can silently no-op in dev.

The two inventory redirects delegate storage-local reach to `RocketInventoryHelper` under
MECH-MIX-04 and util-core INV-HLP-02; ordinary containers retain their own checks. The joint from
the redirect's refusal to vanilla's close and the client's displayed screen is pinned by
`MachineGuiClientGroupTest#mixinRedirectKeepsContainerOpenAcrossDistance` and
`MachineGuiClientGroupTest#aMachineScreenClosesWhenItsPlayerLeavesReach`.

## Vendored engine client seams (`mixins.valkyrienskies.json`)

The physics engine's own config — queued beside Stellurgy's at the early coremod point (MECH-MIX-01),
`required: true` (`mixins.valkyrienskies.json:2`), no `plugin` and no `injectors` block, and it shares
Stellurgy's refmap (`mixins.valkyrienskies.json:5`). Every injector below therefore carries the config
default `require = 0`: a miss is a silent no-op, and none of these seams is gated by a config plugin —
they are woven unconditionally on the client. Every target is a vanilla client class, so the standing
rule (a target is a class this mod does not compile) holds for the whole array. The engine's
`client` array is its render / camera / input seams; the mechanics behind them are
`20-subsystems/valkyrienskies.md`'s, never re-derived here. Anchor column: the clause or subsystem
invariant that owns the behaviour; `—` = the engine's own client seam with no Stellurgy-side clause.

| Mixin (`valkyrienskies/…/mixin/`) | Target | Injector @ point | Side | Anchor | Guard |
|---|---|---|---|---|---|
| MixinMinecraft | Minecraft | `@Redirect` `PlayerControllerMP.processRightClickBlock` in `rightClickMouse` — a click whose block a ship manages gets its hit vector re-expressed in that ship's subspace, so placement that depends on hit geometry (slabs and the like) lands right on the moved hull (`client/MixinMinecraft.java:30-49`) `[V]` | **client** | C8 CREW-C10 | cfg |
| MixinEntityPlayerSP | EntityPlayerSP | `@Overwrite getLook` — a player mounted on an engine control seat (riding an `EntityMountable`, which the vendored captain / passenger / boat chairs create) aims along his look rotated by the ship's RENDER transform, so ray-trace and interaction follow a rotating hull (`client/entity/MixinEntityPlayerSP.java:28-50`) `[V]` | **client** | — | cfg |
| MixinsAbstractClientPlayer | AbstractClientPlayer | `@Unique` state implements `IShipPilotClient` — `onClientTick`, driven from `VSKeyHandler.playerTick` (`VSKeyHandler.java:77-93`), sends `PilotControlsMessage` with the seat's edge-key state while the player pilots an engine control seat, over the engine's `valkyrien_piloting` channel (`client/entity/MixinsAbstractClientPlayer.java:21-44`; declared deprecated — "replace with a capability") `[V]` | **client** | — | n/a |
| MixinMovementInputFromOptions | MovementInputFromOptions | `@Inject updatePlayerMoveState` HEAD, cancellable — zeroes the walking input (strafe, forward, jump) of a player piloting a seat whose `ControllerInputType` locks player movement, so his keys reach the craft and not his legs (`util/MixinMovementInputFromOptions.java:22-36`; declared deprecated) `[V]` | **client** | — | cfg |
| MixinActiveRenderInfo | ActiveRenderInfo | `@Inject getBlockStateAtEntityViewpoint` HEAD, cancellable — the camera's viewpoint block reads AIR while the viewer stands in a water pump's air pocket (`ticksInAirPocket`, set by the pump `TileEntityWaterPump.java:27`, decremented each client tick `EventsClient.java:90-93`, state on the entity `MixinEntity.java:58`), so the inside-block overlay and water fog do not engage inside a pumped pocket (`client/renderer/MixinActiveRenderInfo.java:17-23`) `[V]` | **client** | — | cfg |
| MixinRenderGlobal | RenderGlobal | `@Overwrite drawBlockDamageTexture` — break progress on a ship's blocks drawn under the ship's render transform (`:76-151`); `@Overwrite drawSelectionBox` — the crosshair outline on a ship's blocks drawn the same way (`:158-197`); `@Inject renderBlockLayer` HEAD — every loaded ship's own layer rendered through its `ShipRenderer`, each with its own frustum (`:237-260`); `@Inject markBlocksForUpdate` HEAD — a re-render mark on a ship's blocks forwarded to that ship's renderer (`:262-282`) (`client/renderer/MixinRenderGlobal.java`) `[V]`. A `renderEntities` HEAD hook in the same class (`:231-235`) has an empty body | **client** | C8 CREW-C10 (outline) | cfg |
| MixinTileEntityRendererDispatcher | TileEntityRendererDispatcher | `@Inject render(TileEntity;FI)` HEAD, cancellable — a tile on a ship is drawn under the ship's render transform, with the dispatcher's static player position swapped to the ship's render offset and the render batch flushed around it (`client/renderer/tileentity/MixinTileEntityRendererDispatcher.java:36-93`) `[V]` | **client** | valkyrienskies INV-VSK-39 | cfg |
| MixinRenderManager | RenderManager | `@Inject renderEntity` HEAD, cancellable — an entity mounted on an engine control seat is drawn at its mount position in the ship's frame under the ship's render transform, its true position fields saved and restored around the draw (`client/renderer/entity/MixinRenderManager.java:25-85`) `[V]` | **client** | — | cfg |
| MixinFrustum | Frustum | `@Overwrite isBoundingBoxInFrustum` — the query box is carried to world coordinates (the enclosing AABB of the ship's transform of it) before the frustum test, so culling sees ship content where it is drawn (`client/renderer/culling/MixinFrustum.java:25-34`) `[V]` | **client** | — | cfg |
| MixinViewFrustum | ViewFrustum | `@Inject markBlocksForUpdate` HEAD — an empty body: registered, woven, changes nothing (`client/renderer/MixinViewFrustum.java:19-23`) `[V]` | **client** | — | cfg |
| MixinParticleManager | ParticleManager | `@Inject addEffect` HEAD — a particle spawned inside a ship's blocks is moved to world coordinates with its velocity through the ship's current-tick transform, so torch smoke on a deck rises where the deck is; a null effect is dropped (`client/particle/MixinParticleManager.java:20-47`) `[V]` | **client** | — | cfg |
| MixinWorldClient | WorldClient | `@Overwrite doVoidFogParticles` — ambient block particles also tick for the ship blocks around the viewer: each candidate point inside a ship's box is sampled at its subspace position, so torches aboard smoke (`client/multiplayer/MixinWorldClient.java:43-61`) `[V]` | **client** | — | cfg |
| MixinClientWorld | World | `@Inject tick` HEAD clears a per-tick cache (`:42-45`); `@Overwrite getPrecipitationHeight` — rain height on a client world includes the ships above the column (config `accurateRain`, `FixAccurateRain.java:26`), cached per tick (`:52-74`); `@Inject getCombinedLight` HEAD, cancellable — the combined light at a position takes the light of the ship blocks around it, read in subspace (`:77-140`) (`world/MixinClientWorld.java`) `[V]`. Registered in the client array and self-guarded by `World.isRemote` — the class is `World`, and a server-side load of the rain path crashes (`FixAccurateRain.java:18-22`) | **client** | — | cfg |

## The vendored engine's own seams (`mixins.valkyrienskies.json`)

The substrate's config is queued by the same loader (registration path above); its mixins are the
vendored physics engine's own weaves into **vanilla** classes, compiled in-tree. They are recorded
here as seams of the mod's bytecode surface; their MECHANICS belong to the valkyrienskies subsystem
doc, which owns the tree — a mixin of that config absent from this table is unaudited, not
non-existent. Paths are under `valkyrienskies/src/main/java/org/valkyrienskies/mixin/`.

| Mixin | Target | Injector @ point | Side | Anchor | Guard |
|---|---|---|---|---|---|
| MixinBlockStateContainer | BlockStateContainer | `@Overwrite set(int, IBlockState)` — beside the palette write, sets a solid and a liquid bit octree bit for the block position, making every container an `ITerrainOctreeProvider`; the octrees the physics collider's terrain contacts and the water tasks read `[V]` (`world/chunk/MixinBlockStateContainer.java:31-47`) | common | valkyrienskies MECH-VSK-17; C11 PORT-12 | overwrite |
| MixinChunkPos | ChunkPos | `@Overwrite getDistanceSq(Entity)` — past a 100000 vanilla distance, a chunk position a loaded ship manages measures the entity transformed into subspace, so vanilla's chunk-distance decisions (random-tick eligibility at 128 through the chunk iterator, chunk-send ordering) treat the ship's shipyard chunks as near the players watching it `[V]` (`util/math/MixinChunkPos.java:37-70`) | common | C11 PORT-15 | overwrite |
| MixinEntityLivingBase | EntityLivingBase | `@Inject canBreatheUnderwater` HEAD, cancellable — answers true inside a water pump's air pocket (the `IDraggable` tick counter `TileEntityWaterPump` keeps alive for 2 ticks) `[V]` (`entity/MixinEntityLivingBase.java:16-23`) | common | valkyrienskies (the water pump) | cfg |
| MixinEntityMinecart | EntityMinecart | `@Inject onUpdate` HEAD, and before `doBlockCollisions` / `moveDerailedMinecart` — gated by the substrate's `VSConfig.minecartsOnShips` (default off) and server-side only: a minecart inside a loaded ship's AABB runs its update in subspace and returns to world coordinates for its block-collision and derailed phases, so rail physics meets the ship's axis-aligned blocks `[V]` (`entity/MixinEntityMinecart.java:25-80`) | common | C30 ENT-1 (minecart) | cfg |
| MixinTileEntity | TileEntity | `@Overwrite getDistanceSq(DDD)` — client-side and only past a 9999999 vanilla distance, a tile a loaded ship manages is measured at its subspace-to-global world position, so the tile renderer's distance cull keeps ship tiles in view `[V]` (`tileentity/MixinTileEntity.java:33-61`) | common | valkyrienskies INV-VSK-39 | overwrite |
| MixinWorldBorder | WorldBorder | `@Inject contains(BlockPos)` HEAD, cancellable — answers true for any shipyard position (`ShipChunkAllocator.isBlockInShipyard`), so vanilla's outside-border rejection of block use never fires aboard a ship in a bordered world `[V]` (`world/border/MixinWorldBorder.java:17-24`) | common | valkyrienskies MECH-VSK-03 | cfg |

## Config-plugin gate (StellurgyMixinPlugin)

- `StellurgyMixinPlugin implements IMixinConfigPlugin` gates exactly three mixins on the
  `Planet.perDimWorldInfo` master flag → **MECH-MIX-02 / INV-MIX-01 [T]**: `MixinWorldServerMulti` and
  `MixinPlayerList` apply iff the flag is on; `MixinWorldServer` applies iff the flag is on OR a
  time-skip policy flag (`allowTimeSkipOnPlanets`, `allowTimeSkipOnOverworld`) asks for a refusal, so a
  skip policy is never a flag that silently does nothing. Off ⇒ the gated mixin is **not woven**
  (weave-time), not merely a no-op. Every other mixin always applies — the time skip's among them
  (`MixinWorldServerTimeSkip`, `WorldServerSleepAccessor`, and `MixinWorldProvider`'s time of day), since
  the universe's clock does not depend on `perDimWorldInfo`.
- The plugin reads the `.cfg` file **directly** rather than via `StellurgyConfiguration` (which
  populates in mod pre-init, after the coremod phase): `onLoad` resolves
  `config/advRocketry/stellurgy.cfg` against `Launch.minecraftHome`, falling back to the process cwd
  (`mixin/StellurgyMixinPlugin.java`). Category/key `"Planet"`/`"perDimWorldInfo"` match
  `StellurgyConfiguration` (`PLANET` at `api/StellurgyConfiguration.java:47`). Fail-open default `true`
  on any read error, logged; a missing file on first launch logs the default taken.
- `MixinWorldServer` additionally re-checks `StellurgyConfiguration.getCurrentConfig().perDimWorldInfo`
  at runtime — belt-and-suspenders over the weave-time gate (MECH-MIX-07).

## Access transformer

`src/main/resources/stellurgy_at.cfg`:

- **Stellurgy's own entry:** `public net.minecraft.world.World field_72986_A` (SRG for
  `World.worldInfo`), "For async weather". **Consumer:** `PlanetWeatherManager` assigns
  `world.worldInfo = wrapped` directly (`world/weather/PlanetWeatherManager.java:187`, `:219`) to swap
  the `StellurgyDimensionWorldInfo` wrapper in and out — possible only because the field is public.
  Contractual constant: **the SRG name `field_72986_A`** must not be renamed (a rename silently breaks the
  wrapper install).
- **The vendored physics tree's entries** (broad "all fields" widening of the `net.minecraft.*` classes
  the physics engine reads, plus `Entity.func_145775_I` and `Minecraft.field_193996_ah`) and the
  **AFFS entries** (`NBTTagLongArray`, `EntityLivingBase`) are in the same file. Their purpose and
  consumers are the vendored trees', not Stellurgy's own mixins'.
- An AT applies at classload independent of refmap state, in dev and in reobf. Wiring:
  `use_access_transformer=true`, `access_transformer_locations` = `stellurgy_at.cfg`
  (`gradle.properties:97-98`); applied to the SRG deobf tasks (`build.gradle:181-186`) and declared as
  the `FMLAT` manifest attribute (`build.gradle:246-247`).

## Dev-vs-prod run flags

- The dev `runs` JVM args set `-Dmixin.hotSwap`, `-Dmixin.checks.interfaces`, `-Dmixin.debug.export`
  when `use_mixins` is on (`build.gradle:94-97`).
- The mitigation `-Dmixin.env.disableRefMap=true` for the dev-only silent no-op is **not** in the
  committed `build.gradle` run block, and `extra_jvm_args` is empty (`gradle.properties:44`). See F2.

## Collisions & risks

- **`required: true` governs APPLICATION failure, not injector misses.** A mixin that fails to apply
  crashes the load and takes every Stellurgy mixin with it; an injector that finds no
  target is silently dropped unless it carries `require = 1` (the config has no `injectors` block, so the
  default is 0). The injectors with `require = 1` are `MixinWorldSetBlockState`,
  `MixinEntityTrackerRiderSeesVehicle` and both of `MixinPlayerList`; the render mixins carry
  `require = 0` explicitly because OptiFine and other render mods rewrite `renderRainSnow` and
  `orientCamera` / `applyRotations`. Any coremod that reshapes the other targets
  (`WorldServer.tick`, `EntityPlayer.onUpdate`, …) silently disables gravity, atmosphere, rocket-GUI,
  weather and ship-frame handling together. Cross-cutting fragility — see F1.
- **dev refmap silent no-op.** With `disableRefMap` absent (F2), every `@Inject` / `@Redirect` here can
  silently no-op in the dev workspace; with no `@Accessor` there is no loud `InvalidAccessorException`
  early warning either.
- **The plugin's config path is resolved against the game directory.** `StellurgyMixinPlugin` reads the
  literal `config/advRocketry/stellurgy.cfg` under `Launch.minecraftHome` while `StellurgyConfiguration`
  uses `event.getModConfigurationDirectory()` (`Stellurgy.java:596`). A launcher / modpack that relocates
  the config directory makes the plugin fail open to `perDimWorldInfo=true`, weaving the gated mixins even
  when the user disabled the flag — silent divergence. See F3.
- **AT / wrapper coupling.** The AT-widened `World.worldInfo` and the `MixinWorldServerMulti` wrapper
  install (MECH-MIX-06) are two owners of the same field on planet worlds; correctness depends on the SRG
  name `field_72986_A` staying pinned.
- **A whole-method replacement re-issues packets by hand.** `MixinPlayerList` issues none of
  `updateTimeAndWeatherForPlayer`'s own packets: it redirects the single call it disagrees with and vanilla
  sends the rest, the world border's included. Replacing the whole method would require re-issuing every packet the method sends, including
  `SPacketSpawnPosition`.
- **Two mixins claim `Entity.move`.** The vendored physics mod injects at the same point, cancellably;
  `MixinEntityShipLocalMove` declares `priority = 0`, below the physics mod's own (1), so its callback runs
  first — a lower priority is applied first, and Mixin emits an `if (ci.isCancelled()) return;` guard after
  each callback, so the first to cancel prevents the rest (`MixinEntityShipLocalMove.java:31`).

## Risks stated as findings

F1 — `required:true` with `defaultRequire` 0: a default-guard injector whose target a third-party mod
reshapes is silently dropped, and a mixin that fails to apply takes the whole config down. Three
injectors fail loud by `require = 1` and the render ones are deliberately soft; the rest rely on the
default. severity med · confidence likely.

F2 — `-Dmixin.env.disableRefMap=true` is absent from the committed dev run config
(`build.gradle:94-97`; `gradle.properties:44`). In a plain `runClient` / `runServer` the remapped mixins
can silently no-op in dev. May be layered by an external IDE / test run configuration not in the repo —
hence "likely", not "confirmed". severity med · confidence likely.

F3 — The plugin's config path (`Launch.minecraftHome` + `config/advRocketry/stellurgy.cfg`) diverges from
`StellurgyConfiguration`'s `getModConfigurationDirectory()`-based path (`Stellurgy.java:596`). If the
config directory is relocated the plugin cannot find the file and fail-opens to `perDimWorldInfo=true`,
weaving the gated mixins against the user's disabled setting. severity low · confidence confirmed.

## Cross-references

- Mechanics & invariants: `20-subsystems/mixins-asm-coremod.md` (`MECH-MIX-*`, `INV-MIX-*`).
- Config flag `Planet.perDimWorldInfo`: contract **C4** (config surface).
- Weather-wrapper consumer of the AT: `20-subsystems/world-gen/providers-weather.md`,
  `world/weather/PlanetWeatherManager.java`.
