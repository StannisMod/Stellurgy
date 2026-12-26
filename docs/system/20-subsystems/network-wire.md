---
id: network-wire
owns: [network/]
entrypoints: [PacketRegistry#registerAll, PacketHandler#openChannel, BasePacket#write/read/readClient/executeClient/executeServer]
depends-on: [dimension-planets, space-stations, satellite, atmosphere-oxygen, api-public, util-core]
depended-by: [rocket-entity, atmosphere-oxygen, dimension-planets, space-stations, satellite, event-handlers, commands-gameplay, client-render]
contracts: [C2, C4, C1, C31]
confidence: high
---

## Purpose

The concrete `BasePacket` subclasses in `network/` are Stellurgy's custom
wire vocabulary. They carry server→client world/registry state (planets, stars, stations,
satellites, config, atmosphere) and a handful of FX/signal messages, plus one client→server
GUI-navigation request. The dispatch channel, id assignment and side routing live in
libVulpes' `PacketHandler`/`BasePacket`; this subsystem owns only the payloads and their
registration order.

## Responsibility boundary

`EntityNetworkIds` separately owns the Forge entity-spawn ID sequence shared by the bundled
codebases. `stellurgy:crewMember` is appended to its declared tail; existing entries keep their
indices. This is Forge's entity-spawn path, independent of BasePacket discriminators. The crew
uses native living-entity equipment and mount replication; its renderer is registered client-side.

Owns: the payload `write`/`read`/`readClient` serialization and `executeClient`/`executeServer`
handlers of each `Packet*` class; the `addDiscriminator` registration block in
`Stellurgy.java`; and, since libVulpes is part of the tree, the TRUST rule of the two generic
channels `libvulpes/network/PacketMachine` and `PacketEntity` (MECH-NW-10, INV-NW-13) — what each
machine's bytes mean stays its own subsystem's. Does NOT own: the netty channel, id→class BiMap, or the `sendTo*`
transport (libVulpes `PacketHandler`, foreign — described only as a seam); nor the domain
objects it serializes (`DimensionProperties`, `SpaceStationObject`, `SatelliteBase`,
`StellurgyConfiguration`, `Asteroid`, `StellarBody`) — those are other subsystems' NBT contracts,
reused here verbatim over the wire.

## Key types

The weapon console's tactical view and designation operations use its existing `PacketMachine`
channel. Operations 6/7 open picture/controls and operation 8 sends one opaque contact key; the
server checks reach and current picture membership. Operation 2 carries the measured picture via
`TacticalDisplay`, whose field boundary is owned by `fire-control-sensor` (INV-FCS-28). No client
world scan or target identity enrichment participates in this path.

The packet inventory (class, direction, payload shape) is `C2-network-wire`'s consolidated packet table; this doc owns
what the dispatch does with them (MECH-NW-*). On a REMOTE client the `PacketDimInfo` delete signal also withdraws the Forge
registration (`DimensionManager#withdrawDimension`; dimension-planets). `PacketSystemBodiesSync` carries each sky
body's picture and tint as the SERVER chose them (`BodyAppearance#of`, `CON-C14-22`): the client resolves no appearance
of its own, because only the server knows a body nobody has landed on; and it names each belt's star in
`parentIndex`, the centre the client draws the belt's ring around. `[V]`
`PacketCellGravitySync` carries each loaded slot world's captured gravity law the same way — a whole
snapshot, because the pool's bindings are server state a client cannot derive, and a client simulates
the bodies of a slot world it is in: both sides answer a cell's law through `CellGravity#lawFor` (server:
the pool's runtime; client: `ServerView#cellLaw`), and a slot the snapshot omits is weightless by
absence. `readClient` refuses a garbled law rather than answering gravity for a cell
(`PacketCellGravitySync.java:78-80`). `[V]`
`PacketNavBodyInfo`'s reply is delivered the same delivery-only way: `executeClient` hands the redacted
fields to the player's OPEN `ContainerNavigationComputer`, gated on the reply's `PlanetInfoField.COORDINATE`
matching the cell that container already inspected, so a reply racing a re-selection or a closed screen
changes nothing; `read`/`executeServer` stay no-ops (INV-NW-02). `[V]` `PacketNavBodyInfo.java:96-98`
(the packet's payload shape is [C2](../30-contracts/C2-network-wire.md)'s row).
`PacketCompositionRevision` is the variable-composition S→C revision/hash notice: bytes-only
`write`/`readClient` (28 bytes), empty `read`/`executeServer` (`INV-NW-02`), dim-guarded `executeClient`
handing to `VariableCompositionClientEvents.onPacketNotice`; its server producer
`CompositionRevisionSync` dispatches via `PacketHandler.sendToRealPlayer` from `WorldRuntime` state
(`PacketCompositionRevision.java:41-76`, `CompositionRevisionSync.java:168-185`, `MECH-NW-11` below) `[V]`.

## Mechanics

- **MECH-NW-01 — discriminator registration = wire id; the channel is FML's.** `Stellurgy#preInit`
  calls `PacketRegistry.registerAll`, which hands the ONE ordered list — libVulpes' three packets at
  its head, then the mod's — to `PacketHandler.openChannel`. That call registers the `libVulpes`
  channel with FML and numbers every class in list order on a codec that lives only inside the call.
  Nothing of ours holds the channel: senders look it up by name (`NetworkRegistry.getChannel`), which
  is loud before `preInit`, and FML refuses a second opening. The channel is neither created by a static initialiser nor held in a field of ours: FML owns it. `PacketRegistry#registerAll`, `PacketHandler#openChannel`, `#channel` [V]
- **MECH-NW-02 — server→client dispatch (dominant pattern).** Sender builds packet, calls a
  `PacketHandler.sendTo*`; on receipt libVulpes calls `readClient(ByteBuf)` then
  `executeClient(EntityPlayer)`. Most packets are this shape; their `read`/`executeServer`
  are empty guards ("should never be read on the server"). e.g. `PacketDimInfo.java:80,113`.
- **MECH-NW-09 — every packet EXECUTES on the game thread; the player is read when it runs.** The
  codec only decodes, on the netty thread, and so does each packet: its no-arg constructor,
  `readClient` and `read` turn bytes into the packet's own fields and read or change no world,
  entity, tile, player, manager or configuration in force — on a client that state may not exist
  yet, and a throw while decoding is fatal to the connection. `BasePacket` class javadoc [V];
  `PacketSatellite`, `PacketSatellitesUpdate` and `PacketStorageTileUpdate` keep the raw tag / ids
  and resolve them in `executeClient` [V]. Each packet class is registered with a Forge
  `SimpleChannelHandlerWrapper` whose handler (`BasePacket.BasePacketHandlerClient` /
  `BasePacketHandlerServer`) queues `executeClient` / `executeServer` on that side's game thread, in
  arrival order, in the queue vanilla's packets are applied from. The player handed to it is read at
  that moment (`mc.player` / the connection's `player`), not on arrival: a respawn or dimension change
  queued ahead of it replaces the player, and one captured on arrival would send the packet to the
  world he left. `BasePacket.java` handlers, `PacketHandler.Codec#decodeInto` [V]
  `PacketDeckCapture` additionally checks its addressed entity id and dimension before installing
  a client intent. Its body-owned request sequence survives re-sends, and C31's terminal slot absorbs
  copies after expiry or replacement; an older sequence cannot replace a newer request. Numeric
  entity ids alone do not identify a respawned presence: C31 owns that lifecycle boundary.
  A packet implementing `BasePacket.RequiresCurrentClientConnection` additionally belongs to the
  play handler that received it. The queued executor rejects a different or closed connection;
  a respawn ahead of it still supplies the current player on the same connection. This opt-in is
  necessary because login payloads such as `PacketConfigSync` execute before a player exists.
  `PacketDeckHost` uses this scope and checks dimension, numeric body id and body UUID at execution.
  It publishes the existing deck episode to tracking observers, including the first tracking edge;
  it gives the renderer that body's acquisition history without granting a new movement authority.
  INV-NW-09 owns the native delayed-delivery evidence across replaced and closed connections.
  `PacketTeleportOrigin` precedes its vanilla position-look on the same connection. It carries the
  recipient id/dimension, vanilla teleport id and explicit automatic flag. The client connection
  pairs by id and consumes the record only when vanilla applies that position. Missing origin is
  reported once per connection and counts as a new request; coordinates never grant the automatic
  exemption. This leaves the vanilla packet format intact (C31 HOLD-2).
  [T `ModPacketDeliveryClientGroupTest#aModPacketQueuedBehindARespawnRunsForTheNewPlayer`, client
  half only: a test mixin hands a packet to the client handler in the window between a respawn being
  queued and applied; the server handler's half has no test]
- **Vanilla movement ownership** — all CPacketPlayer variants carry the explicit nullable deck-owner
  UUID through their base codec (C2). The client captures the owner at send time. A server body keeps
  the latest accepted ownership declaration, including WORLD, independently of substrate contact.
  MixinNetHandlerDeckMovementBound reconciles it only after vanilla acceptance and the deck bound;
  pending teleports and refused movement cannot publish it. C31 defines the ownership boundary.
- **Mount control handoff** — SPacketSetPassengers carries an optional DeckMountHandoff with the
  actual body/controller identities, dimension, request sequence, ship and exact S point. It is
  consumed after the real local mounting transition, through the existing pending-seed lifecycle;
  remote riders cannot consume it; repeats keep the same intent and cannot reseed an ended slot.
  First capture of an already-controlled mount publishes the same handoff path. This avoids converting a
  server world point through a different shown craft pose. Full lifecycle verification remains open.
- **Vehicle movement** — CPacketVehicleMove carries DeckVehicleMovement's body UUID/id/dimension,
  explicit nullable owner and S point. The server decodes the point through its own pose only for
  the current placement context: trailing observed/resolved request sequences distinguish reception
  from a completed client placement. Old input re-sends the same authoritative request; pending
  input is withheld until resolution, including an explicit terminal give-up. It then checks
  vanilla's actual vehicle/controller, then retains vanilla speed/collision validation. Its accepted
  branch commits the canonical point and owner; WORLD prevents proximity recapture during that
  controller's interval. Identity is checked again after chunk-watch callbacks before commitment.
  The ordinary native joint and mapper-disabled control are measured by
  `VSRiderKeepsHisMountAtCruiseTest#aPlayerSteeringAPigOnARolledDeckKeepsItsFeetOnTheDeck`.
- **Vehicle corrections** — SPacketMoveVehicle carries that same immutable declaration plus the
  server vehicle's positive placement-request sequence. A matching
  local vehicle reconstructs the S point through its own pose before vanilla writes the position
  and sends its ordinary acknowledgement. Native testing observes an actual excessive movement,
  refusal and correction write, not a probe call of the correction. The written world-owned queue
  waits up to 40 client ticks for a missing transform or unknown field data, retaining exact weak
  presence and sharing request ordering with mount seeds. Nonfinite targets refuse explicitly.
  C31 describes the native queuing and terminal-path evidence; it must not be inferred
  from the loaded-pose case or the distinct-body duplicate control.
- **MECH-NW-03 — client→server request.** `PacketBackToRocketGui` is the sole server-bound Stellurgy
  packet: `write` on client, `read`+`executeServer` on server (calls
  `RocketGuiNavigation.openRocketGuiFromReturnContext`); its `readClient` merely delegates to
  `read`. `PacketBackToRocketGui.java:41,58`; senders `TileGuidanceComputer.java:72`,
  `TileSatelliteHatch.java:50`.
- **MECH-NW-04 — NBT-envelope encoding.** Domain packets serialize their object to an
  `NBTTagCompound` and push it with `PacketBuffer.writeCompoundTag`, reversed with
  `readCompoundTag`. Used by Dim/Stellar/SpaceStationInfo/Satellite/SatellitesUpdate/Atm and
  `StationUpdate.DIM_PROPERTY_UPDATE`. e.g. `PacketDimInfo.java:56`, `PacketSatellite.java:43`.
- **MECH-NW-05 — typed sub-command multiplex.** `PacketStationUpdate` writes
  `type.ordinal()` then branches on a 7-value `Type` enum (orbit/dest/fuel/rotation/altitude/
  dim-property/white-burst); reader rebuilds via `Type.values()[readInt()]`.
  `PacketStationUpdate.java:44,88,229` (enum `:229`).
- **MECH-NW-06 — FX/signal packets.** Particle packets spawn client effects gated by
  `gameSettings.particleSetting`; `PacketOxygenState` is a zero-byte ping whose entire effect
  is marking the client's world as suffocated at its current time, in `executeClient`
  (`ClientAtmosphere#suffocatedAt`). `PacketAirParticle.java:44`, `PacketOxygenState.java:33-36`.
- **MECH-NW-07 — config push on login.** `PlanetEventHandler` sends `PacketConfigSync` (+ per-
  dim `PacketDimInfo`) to a joining connection; the client hands it to that connection
  (`proxy.adoptServerConfig`, api-public MECH-API-04). `PacketConfigSync.java:39`, `PlanetEventHandler.java:359`.
- **MECH-NW-08 — dispatch verbs.** Callers pick reach via libVulpes:
  `sendToServer` (119×), `sendToNearby` (45×), `sendToAll` (32×), `sendToPlayer` (18×),
  `sendToPlayersTrackingEntity` (17×), `sendToDispatcher` (5×, login-time). Counts from grep
  over `network/` callers.
- **MECH-NW-10 — a client's packet to a machine or an entity is that player USING it, and the
  server asks before reading a byte (2026-10-06).** The two generic channels,
  `libvulpes/network/PacketMachine` (a tile, addressed by dimension + position) and `PacketEntity`
  (an `INetworkEntity`, addressed by dimension + entity id), carry an address the CLIENT wrote. On the
  server both resolve the target on the game thread and call `INetworkMachine#canBeUsedBy(player)`
  first; a refusal is one WARN naming packet id, target, place and player, and `readDataFromNetwork`
  / `useNetworkData` never run. `PacketMachine.java:132-145`, `PacketEntity.java:131-144`,
  `INetworkMachine.java:30` [V]. Maintainer ruling 2026-10-06: *"открытое GUI - это абстракция "я
  использую эту машину". Использовать машину издалека нельзя"* — so the same predicate answers a
  machine's container question (`canInteractWithContainer`), and its screen closes when the player
  walks out of reach.
  The predicate is ABSTRACT (no default), and it is deliberately not `IInventory#isUsableByPlayer`:
  sharing that signature would let an inventory's answer (often a bare `true`) answer this without a
  decision. The usual answer is `MachineReach#reaches` — vanilla's rule, distanceSq to the block
  centre ≤ 64.0 in the same world, still the tile there; for an entity, riding it or within 8 blocks of
  its bounding box (`MachineReach.java:38,58`) [V]. A multiblock answers `isComplete()` AND reach to
  the controller (`TileMultiPowerConsumer.java:401`); the pilot seat answers "seated on THIS seat" AND
  reach (`TilePilotSeat.java:229`) [V]. On a VS ship the tile's position is a shipyard address and VS's
  `MixinEntity#getDistanceSq(double,double,double)` measures to where the block really is [V]. A tile
  inside rocket storage has no address in the player's world, so `reaches` asks its owner instead:
  `WorldDummy#canPlayerUseTile` resolves liveness, identity and range on the storage's rocket
  (`MachineReach.java:42-44`), the same resolution `ContainerModular` applies before consulting the
  tile's own condition [V].
  **A request for STATE is not a use, so there is none**: what a player needs to see a machine or an
  entity is pushed by the server when he starts seeing it — `EntityRocket#addTrackingPlayer` and
  `EntityElevatorCapsule#addTrackingPlayer` (called by vanilla's tracker after the spawn packet, on the
  same connection), and `TileOrbitalLaserDrill#getUpdateTag` / `#handleUpdateTag` (sent with the chunk)
  replaced three client→server requests (`REQUESTNBT`, capsule `PACKET_RECIEVE_NBT`, drill id 13)
  that any viewer used to send (`EntityRocket.java:844`, `EntityElevatorCapsule.java:151`,
  `TileOrbitalLaserDrill.java:588,599`) [V]. `REQUESTNBT` stays in `EntityRocket.PacketType` only to
  keep the later ordinals.
- **MECH-NW-11 — variable-composition revision notice producer and dispatch (`PacketCompositionRevision`).**
  `PacketCompositionRevision` is S→C only and appended at the tail of `declared()` (`PacketRegistry.java:75`,
  after `PacketCellGravitySync`, never renumbering earlier entries): `write` writes `int dimension` then
  `long packedPos`, `long revision`, `long hash` (28 bytes) and `readClient` reads the same four in the same
  order into primitive fields with no world lookup on the Netty thread; `read` and `executeServer` are
  empty no-ops (`INV-NW-02`), and `executeClient` runs on the client game thread (`BasePacket` handler
  convention MECH-NW-09) after checking `player != null`, `player.world != null` and
  `player.world.provider.getDimension() == dimension` (`PacketCompositionRevision.java:41-76`). The server
  producer lives in `CompositionRevisionSync` (`@Mod.EventBusSubscriber(Side.SERVER)`) with per-world state
  in `WorldRuntime` and never writes NBT: turrets publish from `TileTurret`'s existing dirty assembly walk
  (`TileTurret.java:143-151`) and dispatch only when `RevisionProducer.observe` advances the per-controller-position
  monotonic revision; non-ticking bank controllers (`TileHyperdriveGenerator`, `TileJumpCapacitor`) are
  found by reverse connectivity floods from coalesced dirty seeds at `WorldTickEvent` END and announced
  on initial chunk load (`forceSend = true`) or revision change, and `ChunkWatchEvent.Watch` pushes current
  notices to that one player (`CompositionRevisionSync.java:60-92,243-353,402-422`). Single dispatch
  `sendNotice` calls libVulpes `PacketHandler.sendToRealPlayer` for `onlyPlayer` or each watcher of the
  controller's `PlayerChunkMapEntry` (`CompositionRevisionSync.java:168-185`). The client gate, replica
  hash check and atomic bake handoff consuming this packet are owned by
  [client-render/variable-composition](client-render/variable-composition.md) (`MECH-CLR-38`) and are not
  restated here. `[V]`

## State & persistence

The weapon console's per-tile `PacketMachine` operations 4 and 5 submit the complete tolerance
policy and reset observer memory respectively. Operation 4 decodes three text values only; the
game-thread handler validates finite, nonnegative, ordered percentages and converts forgiveness
from percent per minute to fraction per tick. Both operations require the player's tile usability
check before changing server state. Operation 2's existing server readout also carries the three
policy values. No channel discriminator or decoder world lookup was added.
`TileWeaponConsole.java:711`, `TileWeaponConsole#readDataFromNetwork`,
`TileWeaponConsole#writeDataToNetwork` [V].

No packet persists state; all NBT here is ephemeral wire framing that reuses each domain's
own persisted schema (C1). The only packet-local wire NBT keys are in `PacketAtmSync.write`, which
sends a finished `AtmosphereSummary` rather than the
atmosphere's name: `"pressure"` (int centi-atm; a short would wrap above
327.67 atm), `"breathable"` (boolean), `"warning"` (a lang key) and
`"holds"` (string list) — the full row is C2's `PacketAtmSync` line. These are C2 wire keys, never
written to disk.

## Invariants

- **INV-NW-01 [V][SYS]** Wire discriminator id is determined solely by `addDiscriminator` call
  order; client and server must register the identical set in the identical order (same mod
  build) or ids desync. `Stellurgy.java:334-352`; libVulpes `BasePacket.idMap`. FOR: wire format: same build on both sides.
- **INV-NW-02 [V][SYS]** Client-bound packets treat `read`/`executeServer` as no-ops, so a spoofed
  inbound copy on the server does nothing (`PacketAtmSync.java:81` "we don't want hackers";
  `PacketCompositionRevision.java:57-60,73-76` where `read` is likewise an empty no-op). FOR: INV-LVP-28.
- **INV-NW-03** — retired.
- **INV-NW-04 [T][SYS]** NBT-envelope packets round-trip byte-for-byte through
  `writeCompoundTag`/`readCompoundTag`: each writes its compound and reads it back with the
  matching call at the same point of the stream — `PacketDimInfo.java:52,88`,
  `PacketSatellite.java:43,49`, `PacketStationUpdate.java:71,112`,
  `PacketSpaceStationInfo.java:51,81`. Pinned by `NetworkWireLawsTest#aDimensionReadsItsCompoundWhereItWasWritten`,
  `NetworkWireLawsTest#aSatelliteReadsItsCompoundWhereItWasWritten`,
  `NetworkWireLawsTest#aStationPropertyUpdateReadsItsCompoundWhereItWasWritten` (that each read
  consumes the stream exactly where the write put it; the decoded compound is not exposed outside the
  packet, so its content is `[V]`); the `PacketSpaceStationInfo` half is `[V]` (its writer needs a real station and the mod's registered
  station type names). FOR: wire format: same build on both sides.
- **INV-NW-05** — retired.
- **INV-NW-06 [T][SYS]** `PacketStationUpdate.Type` ordinal is the wire value
  (`writeInt(type.ordinal())` / `Type.values()[readInt()]`); reordering the enum is a
  breaking wire change. `PacketStationUpdate.java:44,88`. Pinned by
  `NetworkWireLawsTest#aStationUpdateCarriesItsTypeAsTheOrdinal` (the write half; the read half is `[V]`:
  the decoded type is not exposed outside the packet). FOR: wire format: same build on both sides.
- **INV-NW-07** — retired.
- **INV-NW-11 [T][BEH]** A satellite the server adds to a dimension is, once its `PacketSatellite`
  is applied, in the CLIENT's copy of that dimension under its own id — what the client's satellite
  chip, scanner and GUIs look up by id; it is added on the game thread (MECH-NW-09).
  `PacketSatellite#executeClient`, `DimensionProperties#addSatellite(SatelliteBase,int,boolean)`
  (the server's broadcast). Pinned by `SatelliteClientGroupTest#aSatelliteTheServerAddsIsInTheClientsCopyOfItsWorld`.
- **INV-NW-12 [A]** A hostile out-of-range `Type` ordinal fails bounded (no OOB read past a
  bad buffer) — inferred from the read at `PacketStationUpdate.java:86` (`Type.values()[in.readInt()]`,
  which throws on an out-of-range index rather than reading past anything). No test pins it.
- **INV-NW-13 [V][T][BEH]** No byte of a client's `PacketMachine` / `PacketEntity` reaches its target unless
  the target's `canBeUsedBy(sender)` is true, and neither decoder touches a world: both copy the
  address and the payload on the netty thread and resolve on the game thread, so an address naming an
  unloaded dimension is dropped instead of disconnecting the sender.
  `PacketMachine.java:89,107,132-145`, `PacketEntity.java:90,117,131-144`. Pinned by
  `MachineGuiClientGroupTest#aWeaponConsolePressFromBeyondReachChangesNothing`,
  `MachineGuiClientGroupTest#aFireControlSensorPressFromBeyondReachChangesNothing`,
  `MachineGuiClientGroupTest#aRocketRefusesAPacketFromBeyondReach`.
- **INV-NW-14 [T][BEH]** A machine's open screen is the player USING it, so it closes when he walks out
  of the machine's reach, on the server's own check of the same `canBeUsedBy` the packets ask
  (`canInteractWithContainer` answers with it). Pinned by
  `MachineGuiClientGroupTest#aMachineScreenClosesWhenItsUserWalksOutOfReach`.
- **INV-NW-15 [T][BEH]** Being shown a craft is not using it: the server PUSHES a rocket's blocks to a
  player when he starts tracking it (`EntityRocket#addTrackingPlayer`), from wherever he stands, and no
  client request is needed or accepted for them. Pinned by
  `MachineGuiClientGroupTest#aRocketIsShownToAPlayerWhoSeesItFromBeyondReach`.

## Shared connection queue

- **INV-NW-09 [T][SYS] A deck-host publication belongs to its receiving client presence.** It may
  affect a body only on the same current, open play connection. A queued publication from a
  replaced connection or a connection already closed cannot write to a body, even if dimension,
  numeric id and UUID match. A publication received on the current open connection still applies.
  FOR: C8 CREW-C17's existing host on remote observation and C31 HOLD-2's actual-presence boundary.
  REGIONS: `current open connection`, `replaced connection`, `current closed connection`.
  Its native proof needs actual receiving handlers, decoded packets, world replacement and channel
  closure; a fake player or a manually substituted context would skip that boundary. Login data
  preceding a player has its separate lifecycle and does not opt into this body scope.
  Pinned by `VSRemoteBodyModelGateTest#aLateObserverDrawsAnOverlappingBodyAlongTheHostThatAlreadyHoldsIt`.

- **INV-NW-08 [T][SYS]** Concurrent flush requests on one connection hand each queued packet to the
  transport exactly once, in insertion order, without dereferencing an absent queue element.
  An empty queue dispatches nothing. FOR: C18 connection continuity across relog/transfer and C31
  outgoing-world request completion; either thread may flush during connection establishment.
  `MixinNetworkManagerQueueDrain.java:20` serializes consumers with the connection's existing
  exclusive lock. Pinned by
  `OutboundConnectionQueueTest#concurrentFlushAndSendPreserveQueuedPacketsExactlyOnceInOrder`;
  its mechanics proof requires the real woven NetworkManager, rather than a copy of its loop.

## Failure modes & edge cases

- `PacketMoveRocketInSpace.write` inverts its own guard: `hasWorld = position.world == null`
  then `if (hasWorld) writeInt(position.world.getId())` → NPE when world is null; `read`
  dereferences a null `position`. Dead code so unreachable in practice.
  `PacketMoveRocketInSpace.java:26-38,47`..
- `PacketSpaceStationInfo.write` hardcodes `boolean flag = false` (TODO), so the null-guard is
  dead and a null `spaceObject` NPEs in `writeToNbt`. `PacketSpaceStationInfo.java:40`..
- `PacketStorageTileUpdate.write` reads the vanilla `SPacketUpdateTileEntity` private field via
  SRG name `"field_148860_e"` reflection — a dev/prod obf-name trap. `PacketStorageTileUpdate.java:49`..
- Serialization side effects: `PacketDimInfo.write` / `PacketStationUpdate.write` /
  `PacketSpaceStationInfo.write` call `DimensionManager.deleteDimension(...)` from inside
  `write()` when NBT throws — world mutation during wire encode. `PacketDimInfo.java:66`.

## Integration seams

- **Packets (C2):** the class/direction/payload inventory is C2's consolidated table; the wire ids
  come from the one ordered declaration list (`PacketRegistry#declared`, opened by `Stellurgy#preInit`
  — MECH-NW-01). Note
  `PacketItemModifcation` (libVulpes) is registered in the same Stellurgy block.
- **Config (C4):** `PacketConfigSync` ferries the entire `StellurgyConfiguration` server→client on
  login (`writeConfigToNetwork`/`readConfigFromNetwork`); `PacketAsteroidInfo` injects one
  entry into the connection galaxy's `getAsteroidTypes()`, one per kind at every login.
- **NBT (C1):** every envelope packet reuses a domain object's own `writeToNBT`/`readFromNBT`
  contract; no new persisted keys are introduced here.
- **Events:** `PlanetEventHandler` is the login-time driver (`sendToDispatcher`).
- **Transport (foreign):** libVulpes `PacketHandler.sendTo{Server,All,Player,Nearby,
  PlayersTrackingEntity,Dispatcher}` and `BasePacket.{toBytes,fromBytes,getPacketId,
  constructPacket}`.

## Config surface

- `StellurgyConfiguration` (whole struct) — `PacketConfigSync` → MECH-NW-07. Full-disable path: none;
  config sync is unconditional on player login.
- `gameSettings.particleSetting` (vanilla client option) gates FX packet output volume
  (MECH-NW-06); does not disable the packet, only particle count.

## Test coverage

- INV-NW-04 → `test/unit/NetworkWireLawsTest` (`aDimensionReadsItsCompoundWhereItWasWritten`, `aSatelliteReadsItsCompoundWhereItWasWritten`, `aStationPropertyUpdateReadsItsCompoundWhereItWasWritten`; the `PacketSpaceStationInfo` half is `[V]`)
- CON-C2-01 → `integration/PacketSerializationTest.java:126` (`packetMoveRocketInSpaceDocumentsKnownBugs`)
- INV-NW-11 → `test/client/SatelliteClientGroupTest#aSatelliteTheServerAddsIsInTheClientsCopyOfItsWorld`
- INV-NW-12 → none (`[A]` above)
- INV-NW-13 / MECH-NW-10 → `client/MachineGuiClientGroupTest`: `aWeaponConsolePressFromBeyondReachChangesNothing`,
  `aFireControlSensorPressFromBeyondReachChangesNothing` (a forged `PacketMachine` from 24 blocks is
  judged unusable and changes nothing; from beside, accepted), `aRocketRefusesAPacketFromBeyondReach`
  (the `PacketEntity` half). Each red-witnessed 2026-10-06. Not seen: the decoder half of INV-NW-13
  (an unloaded dimension), the capsule's and the laser drill's push.
- INV-NW-14 → `client/MachineGuiClientGroupTest#aMachineScreenClosesWhenItsUserWalksOutOfReach` (an air
  recirculator's screen closes on the server's own reach check)
- INV-NW-15 → `client/MachineGuiClientGroupTest#aRocketIsShownToAPlayerWhoSeesItFromBeyondReach` (the push)
- Empty-buffer safety of `readClient` for Laser/AirParticle/InvalidLocation/Fluid/BiomeID/
  DimInfo/SpaceStationInfo/StationUpdate/Asteroid/ConfigSync/Satellite/SatellitesUpdate/AtmSync/
  StellarInfo/SyncKnownPlanets → not tested (the delete-flag short-circuit tests exist, `integration/PacketSerializationTest.java:147,165`).
- `PacketCellGravitySync` → the law each entry carries is pinned server-side by the cell group
  (`server/SpaceCellGravityGroupTest`; the capture itself is cells-and-crossings MECH-SPC-06); the
  packet's own send/adopt path is asserted nowhere, and its `readClient` empty-buffer safety is not
  tested.

## Open questions

The tactical console's Orders page uses its existing tile packet channel with a distinct
`NET_SHIP_ORDER` subtype. It sends a command choice, opaque contact handle and explicit numeric
range/age text; C2 owns validation and authority. Neither autonomous nor player ship commands send
authoritative target positions from the client. Admission outcomes use ordinary localized chat.

- libVulpes assigns discriminator numbers from a shared static counter that also numbers
  libVulpes' own packets; the exact numeric id of each Stellurgy packet is a libVulpes-internal detail
  not verifiable from `src/main` (foreign). Only the relative order (INV-NW-01) is asserted here.
