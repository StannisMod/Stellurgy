---
id: C2
covers: network wire format — the Stellurgy BasePacket subclasses in network/, the auxiliary SimpleImpl channels (the shield subsystem's, the vendored substrate's), and their registration (discriminator) order
confidence: high
owner-subsystem: network-wire
see-also: [network-wire (MECH-NW-*, INV-NW-*), C1 (nbt), C4 (config)]
---

# C2 — Network packets / wire format

Stellurgy's custom wire vocabulary is the `BasePacket` subclasses in `network/`. The netty channel,
id→class BiMap and `sendTo*` transport are the vendored `libvulpes.network` `PacketHandler` /
`BasePacket` (the packet-safe `sendToRealPlayer` drops a send aimed at a player with no live
connection rather than dying in the netty pipeline); this contract pins only **which packets exist, their direction, their payload shape, and
their registration (discriminator) order**. Behavioural detail and citations are owned by subsystem doc
`network-wire` (its `MECH-NW-*` and `INV-NW-*` anchors) — this file is the wire surface and the
cross-cutting risks.

## Registration order (= wire discriminator)

Forge entity-spawn IDs are a separate wire namespace owned by `EntityNetworkIds`. The physical
crew registration appends `stellurgy:crewMember` to that sequence, preserving earlier indices.
Crew equipment, damage and mounting use native living-entity replication. AI-core screen state
uses its existing modular container, and the two annotated integer settings
`shipAiCoreCapacityFE` / `shipAiCoreOperatingFEPerTick` join the reflective configuration payload
of PacketConfigSync (C4). The configured `fireControlSensorSurfaceRays` is also annotated for that
copy/synchronization path. No additional BasePacket discriminator is required by these hosts.

An outbound `PacketMachine` may capture explicit payload bytes with `withPayload`.
It copies them at construction; later tile/selection changes cannot rewrite them.
The wire remains dimension + block x/y/z + machine byte id + machine payload, with
the existing sender/world/reach checks. Satellite-series save carries the viewed
archive UUID; delete carries entry id then UUID. Full archive replies are explicit
tile updates of type 1; normal type-0 updates carry live state and archive revision
without its saved-series body. C1 owns their NBT shapes.
Builder preparation uses machine byte id 112: requested ItemStack, selected recipe
int and viewer request long. The outbound bytes are captured, and the server reads
its current declarations plus that player's personal inventory. Explicit replies use
tile-update type 2 and echo the request; stale replies do not replace the current
client view. Buttons 102/103 open preparation/return pages. No inventory is consumed
by an inspection request and no periodic base scan is introduced.
The guidance computer's release-status reply decodes its machine payload into a transient
compound — `orbitLine` among its fields, the orbit line's altitude in km for a satellite release
from that computer — written into the payload server-side (`TileGuidanceComputer.java:230-231`),
decoded client-side (`:249`) and applied to the release readout (`:265`); it never reaches a disk
save `[V]`.
The flight computer's release tab rides the same channel on that tile's own machine ids (0 tab
switch, 1 the stated inclination, 2 a confirm naming its hatch by position ints, 3 the computed
plan). The plan reply decodes its machine payload into a transient compound — `pKnown`, `pRefusal`,
`pAlt`, `pPer`, `pLat`, `pLow`, `pHigh`, `pBLo`, `pBHi`, `pOver`, and `pRows`, the per-hatch rows
(`hx`/`hy`/`hz`, `holds`, `wOpt`, `wHas`, `wDeg`) — computed server-side from where the craft stands
and applied to the open release tab (C34-10); it never reaches a disk save. The satellite hatch's
own release button rides that tile's machine id 0 with an empty payload `[V]`.

The multiblock machine recipe readout rides `PacketMachine` on its libVulpes machine byte id
`NET_RECIPE_READOUT` (`2`, S→C on `TileMultiblockMachine` subclasses; `TOGGLE` is `0` and
`POWERERROR` is `1` in that same per-machine byte space, not the channel's discriminator). `writeDataToNetwork`
writes one `ByteBufUtils` NBT compound (`buildRecipeReadoutTag()`) and `readDataFromNetwork` stores it
under outer key `readout` in the machine packet's NBT; its inner keys are `active`, `itemInput`,
`itemOutput` (each item compound written only while a non-empty stack exists), `fluidInputs`
(`NBTTagList` of `FluidStack` compounds), `timeTicks`, `tankAmount`, `tankCapacity`
(`TileMultiblockMachine.java:41,746-788,809-826`). Client `useNetworkData` for that machine id stores
`readout` into the tile's transient `clientRecipeReadout` (never disk-persisted), and the base machine
ids delegate to `TileMultiPowerConsumer`'s single-boolean payloads untouched
(`TileMultiblockMachine.java:829-837`, `TileMultiPowerConsumer.java:344-363`) `[V]`.

`PacketRegistry.registerAll` opens the channel with ONE ordered list (`PacketRegistry#declared`) during
`Stellurgy#preInit`; the codec numbers the classes in list order — MECH-NW-01, INV-NW-01. The list
carries three libVulpes packets (`PacketMachine`, `PacketEntity`, `PacketChangeKeyState`) at its head and
libVulpes' `PacketItemModifcation` interleaved at Reg#4 of Stellurgy's block; the one counter is shared
by both packages. The "Reg#" below is the 1-based position **within Stellurgy's block** (libVulpes' three
head packets excluded); the *absolute* wire id is readable from `declared()`. `PacketRegistry.verify`
rejects a null or duplicate entry before the channel exists. **Appending is safe; inserting or
reordering renumbers the tail.**

## Consolidated packet table

| Reg# | class | dir | payload shape (wire) | domain object / notes |
|-----|-------|-----|----------------------|-----------------------|
| 1 | `PacketDimInfo` | S→C | dimId int + `DimensionProperties` NBT (compound) + artifacts + custom icon; null props = delete | C1 dim NBT reused; write() may `deleteDimension` on NBT throw |
| 2 | `PacketSatellite` | S→C | `SatelliteBase` NBT (compound) → add to its dim | MECH-NW-04 |
| 3 | `PacketStellarInfo` | S→C | `StellarBody` NBT; null star = remove-star | MECH-NW-04 |
| 4 | `PacketItemModifcation` | — | *(foreign — libVulpes)* | not a Stellurgy packet; occupies a wire slot |
| 5 | `PacketOxygenState` | S→C | zero-byte ping | marks the client's world suffocated, in executeClient (MECH-NW-06) |
| 6 | `PacketStationUpdate` | S→C | `type.ordinal()` int + type-branched body (`Type` enum) | multiplexer, MECH-NW-05; ordinal = wire value (INV-NW-06) |
| 7 | `PacketSpaceStationInfo` | S→C | station NBT + class-id + fuel + warp flag + forward dir | `flag` hardcoded false |
| 8 | `PacketAtmSync` | S→C | NBT: `"pressure"` int (centi-atm; an int because a short wraps above 327.67 atm) + `"breathable"` boolean + `"warning"` string (a lang key) + `"holds"` string list (the statements true of the air, by enum NAME, never by ordinal) | a READOUT, not a model: the client draws it and decides nothing with it. Sent once a second per player, phased on the player's own age so the server does not serve everyone on one tick |
| 9 | `PacketBiomeIDChange` | S→C | pos + 256-byte chunk biome array + terraform FX | |
| 10 | `PacketStorageTileUpdate` | S→C | rebroadcast a tile update inside rocket `StorageChunk` | reads vanilla field via SRG name reflection |
| 11 | `PacketLaserGun` | S→C | entity + Vec3d target → laser FX | FX (MECH-NW-06) |
| 12 | `PacketAsteroidInfo` | S→C | one `Asteroid` def → the client galaxy's `getAsteroidTypes()`; sent per kind at every login, local too | C4 |
| 13 | `PacketAirParticle` | S→C | block pos → oxygen cloud/trace FX | gated by particleSetting |
| 14 | `PacketInvalidLocationNotify` | S→C | pos → red error-block FX | FX |
| 15 | `PacketConfigSync` | S→C | whole `StellurgyConfiguration` via `writeConfigToNetwork` | C4; login push (MECH-NW-07) |
| 16 | `PacketFluidParticle` | S→C | from→to + color + time → fluid trail FX | FX |
| 17 | `PacketSatellitesUpdate` | S→C | all ticking satellites of a dim, keyed by id | MECH-NW-04 |
| 18 | `PacketSyncKnownPlanets` | S→C | station id + known-planet id set | dual-sourced |
| 19 | `PacketBackToRocketGui` | **C→S** | 4 ints: dimId, x, y, z | the only real `executeServer` (MECH-NW-03) |
| 20 | `PacketDeckCapture` | S→C | UTF8 `shipId` + `double subX,subY,subZ` (the deck point in ship SUBSPACE) + `boolean restore` + `int recipientEntityId,recipientDimension` + `long intentSequence` | C8/C31; the bounded server window re-sends one body-owned request sequence; the client ignores copies of terminal requests and obsolete sequences |
| 21 | `PacketSlotDimSync` | S→C | `int typeId`, `int hyperDim`, `boolean hasLoginDimension`, `int loginDim` only when true, `int count`, `count × int dimId`, `int identityCount`, `identityCount × (int dimId, string logicalLodIdentity, boolean dhServer, string nativeDhKey only when true)` | registers slot dimensions, supplies logical/cache identities, and synchronizes the selected login world before JoinGame; see below |
| 22 | `PacketSystemBodiesSync` | S→C | see its own section below | the cell-sky feed |
| 23 | `PacketNavBodyInfo` | S→C | `int tierOrdinal` + `int count` + per field (`int fieldOrdinal`, `String value`) | the redacted nav channel; see below |
| 24 | `PacketSpaceClockSync` | S→C | one `long tick` | C16 — the space clock, whose readers are on both sides |
| 25 | `PacketShotSpawn` | S→C | see its own section below | the projectile drawing channel |
| 26 | `PacketShotEnd` | S→C | see its own section below | the projectile drawing channel |
| 27 | `PacketBeamState` | S→C | see its own section below | the held-beam drawing channel |
| 28 | `PacketKnownPlanets` | S→C | `int count`, `count × int dimId` | the save's globally known planets, added to the client galaxy's `knownPlanets` at every login, local too |
| 29 | `PacketShipReadout` | S→C | see its own section below | a ship's readout to one player |
| 30 | `PacketTeleportOrigin` | S→C | `int recipientEntityId,recipientDimension,teleportId` + `boolean automatic` | C31; precedes the vanilla position-look on the same connection, consumed by id when it actually applies; mismatched recipient is ignored |
| 31 | `PacketDeckHost` | S→C | `int bodyEntityId,dimension` + UUID body + `boolean hasShip` + optional UUID ship | C8/C31; existing server deck host, sent to a new observer after vanilla spawn and on actual ownership changes; addresses the exact body and current play connection |
| 32 | `PacketProbeFall` | S→C | `int dim`, `long entryTick`, `long landing` (packed `BlockPos`), `double heading, radius, gravity, atmosphere, line` | the first probe's fall, as inputs the client computes the trajectory from (first-probe MECH-PRB-05); dropped by a client no longer in `dim` |
| 33 | `PacketTransmitters` | S→C | `int dim`, `unsigned short count` (≤ 4096), `count × long` (packed `BlockPos`) | a world's transmitters, whole, replacing the client's (first-probe MECH-PRB-06); dropped by a client no longer in `dim` |
| 34 | `PacketCellGravitySync` | S→C | `int count`, then per slot world: `int dimId`, `double surfacePerG` (standard gravities), `double radiusM` (metres) | the captured gravity law of every loaded slot world, as one FULL snapshot: a slot absent from the list has no law — weightless by absence, never a zero that could be mistaken for a reading — so an unbound slot is cleared by the snapshot itself; sent at login (`SpaceEventHandler.java:139-142`) and whenever a slot (re)binds (`SpaceSlotPool.java:298`); `readClient` refuses a garbled law (`PointMassGravity.of` on a no-radius or non-number pair) rather than answering gravity for a cell (`PacketCellGravitySync.java:78-80`) |
| 35 | `PacketCompositionRevision` | S→C | `int dim`, `long packedPos`, `long revision`, `long hash` (fixed order: int then three longs = 28 bytes) | variable composition revision notice: controller position, monotonic revision and canonical member hash, no cell manifest; appended at tail of `declared()` (`PacketRegistry.java:75`); `read` and `executeServer` empty (`INV-NW-02`); bytes-only `readClient` and dim-guarded `executeClient` (`PacketCompositionRevision.java:41-76`); server dispatch and gate handoff owned by `network-wire` `MECH-NW-11` and `client-render` `MECH-CLR-38` (`CompositionRevisionSync.java:168-185`) `[V]` |
| — | `PacketMoveRocketInSpace` | dead | 3 doubles + hasWorld bool (+int) + hasStar bool (+int) | **UNREGISTERED** — CON-C2-01 |

Every S→C packet has an `executeClient` body and an empty `executeServer`, so a spoofed inbound copy on
the server is inert (INV-NW-02).

Two of these packets carry test-instrument keys when the shipped `/stellurgytest` gas-harvest fixture
drives them; production gameplay never writes or reads them, and only the test corpus does. A
re-sent native satellite packet (`PacketSatellite`, Reg#2) is marked `stellurgyTestIrregularInfrastructure`
beside a synthetic irregular infrastructure list; a dimension-properties envelope (`PacketDimInfo`,
Reg#1) is marked `stellurgyTestRepeatedMission` and `stellurgyTestMissionId` (which native satellite
id the reuse is about), and its two competing satellite compounds are each tagged
`stellurgyTestVariant` (`original`/`replacement`). They are named here rather than in C1 because
they ride the wire and never reach disk; a client reading these packets simply carries the unknown
keys (`command/test/GasHarvestFixtureProbe.java`) `[V]`.

## Auxiliary SimpleImpl channels (no PacketRegistry id)

Three more netty channels ride beside the `PacketRegistry` channel, each a Forge `SimpleNetworkWrapper`
with a discriminator space of its own: the shield subsystem's `affs` channel
(`affs/AdvancedForceFieldSystem.java:133-139`) and the vendored substrate's `valkyrien_skies`,
`valkyrien_piloting` and `vs_ship_transforms` channels (`ValkyrienSkiesMod.registerNetworks`,
`ValkyrienSkiesMod.java:184-194`). CON-C2-03's same-build rule applies to each channel separately: the
wire id is registration order within that channel, and inserting or reordering an entry renumbers its
tail.

### `affs` — the shield subsystem's channel

| Reg# | class | dir | payload shape (wire) | meaning |
|-----|-------|-----|----------------------|---------|
| 0 | `PacketSetFieldRadius` | C→S | pos int ×3 + radius int | a generator's per-emitter radius (C27 FIELD-8) set from that generator's own screen; the server resolves the generator from the sender's OPEN `ContainerFieldGenerator` — the named position must match it, and is never looked up on its own — then validates the radius itself (`PacketSetFieldRadius.java:53-63`) `[V]` |
| 1 | `PacketSyncCodeValue` | C→S | hand ordinal int + UTF-8 code | copies the access code onto the HELD code device; the server clamps the hand ordinal and writes only when the held item is one, else the packet is inert (`PacketSyncCodeValue.java:45-60`) `[V]` |
| 2 | `PacketSyncActiveGenerators` | S→C | dim int + count int + per entry pos int ×3 + radius int | whole-dimension snapshot of the powered field generators, replacing the client's render cache (`PacketSyncActiveGenerators.java:26-36, 80-91`) `[V]` |
| 3 | `PacketFieldTouchEffect` | S→C | dim int + generator pos int ×3 + touch point double ×3 | one field-touch effect point, broadcast in a 32-block target box around the generator (`PacketFieldTouchEffect.java:35-50`) `[V]` |
| 4 | `PacketOpenGui` | C→S | guiId int + pos int ×3 | asks for the console's network-map screen; only that guiId is honoured and only from the sender's open `ContainerShieldConsole` (`PacketOpenGui.java:59-75`) `[V]` |
| 5 | `PacketSetShieldResistanceBias` | C→S | pos int ×3 + bias double | the console screen's energy-resistance bias, under the same open-container admission (`PacketSetShieldResistanceBias.java:60-69`) `[V]` |

The C→S half follows CON-C2-09's shape — the client names a target, the server resolves it against
what it knows about the sender — with the open container as the check: the position a client names is
MATCHED against the console or generator the sender's own screen shows while he can still use it
(`ContainerShieldConsole.consoleAt`, `ContainerFieldGenerator.generatorAt`), never resolved by lookup,
and a refusal is logged through `PacketSenderCheck.refuse`.

### The vendored substrate's channels

| channel | Reg# | class | dir | payload shape (wire) | meaning |
|---|-----|-------|-----|----------------------|---------|
| `valkyrien_piloting` | 0 | `PilotControlsMessage` | C→S | two packed key bytes (a SET bit = key up: up/down/forward/backward/left/right plus sprint on the first; press edges on the second, top bit ignored), `ControllerInputType` enum, ship UUID, `BlockPos` | the chair-pilot's key sample, press edges detected against the previous sample (`PilotControlsMessage.assignKeyBooleans`); the handler resolves the tile at the named position and delivers it only when the sender is that tile's recorded pilot (`PilotControlsMessageHandler.java:15-27`, `TileEntityPilotableImpl.java:40-44`) `[V]` |
| `valkyrien_piloting` | 1 | `MessageStartPiloting` | S→C | pos int ×3 (absolute ints, deliberately not a packed `BlockPos`) + pilot-ship boolean + `ControllerInputType` enum | the server tells one client it is now piloting the tile at pos; sent when a pilotable tile's pilot changes (`TileEntityPilotableImpl.java:87-99`, `MessageStartPilotingHandler.java:20-43`) `[V]` |
| `valkyrien_piloting` | 2 | `MessageStopPiloting` | S→C | pos int ×3 | tells that client to stop piloting; applied only when the position is the one it controls (`MessageStopPilotingHandler.java:14-27`) `[V]` |
| `valkyrien_piloting` | 3 | `MessagePlayerStoppedPiloting` | C→S | pos int ×3 | the dismount key reports the pilot left; the server asks the tile, which releases only its own pilot (`VSKeyHandler.java:87-93`, `MessagePlayerStoppedPilotingHandler.java:16-29`) `[V]` |
| `valkyrien_skies` | 0 | `ShipIndexDataMessage` | S→C | three counts, then per ship a length-prefixed Jackson blob of its `ShipData`, then the load-UUID list, then the unload-UUID list, then the dimension int | which crafts a client is told about and which to load or unload as physics objects; sent per world from the watch-distance diff (`WorldShipLoadingController.sendUpdatesPackets`) and by the port for one entry (`VSBridge.sendShipIndexEntry`, `integration/vs/VSBridge.java:265-276`); the client drops it when it is no longer in that dimension (`ShipIndexDataMessageHandler.java:24-66`) `[V]` |

`vs_ship_transforms` (Reg#0, `ShipTransformUpdateMessage` S→C) is the pose channel C23 owns.

## Vanilla movement extension

CPacketPlayer's base codec additionally carries `boolean deckOwnerPresent`, followed by a UUID when
present. Absence declares no deck and means WORLD for accepted unmounted movement; vanilla's rider
branch retains MOUNT ownership. This is separate from the substrate's last-contact
metadata: contact is not ownership. The movement variants write/read their own coordinates before
delegating to this base codec. MixinClientMovementDeckOwner supplies the owner at send time;
MixinPlayerMovementDeckOwner writes and reads the same extension. No PacketRegistry id is allocated
and the public PlayerMovementData constructor is unchanged. This pre-release wire change is made
in place. The server publishes that owner only after both vanilla and deck movement validation;
C31 owns its lifetime and cross-side convergence. A changed deck owner makes the ordinary movement
report due even if position, look and ground state did not change; the client body remembers the
owner actually handed to the sender. This uses the existing position-report timer and packet path.

The substrate rides the same base codec with a piggyback of its own: `MixinCPacketPlayer` (the vendored
config `mixins.valkyrienskies.json`, common array) implements `IHasPlayerMovementData` and HEAD-injects
the same two codec methods, so every `CPacketPlayer` variant — and therefore every player-movement
packet — carries a `PlayerMovementData` (the last ship the player touched, the ticks since and the
ticks part of its ground, his position and look in that ship's subspace frame, ground state) ahead of
the vanilla fields
(`MixinCPacketPlayer.java:18-26`, `PlayerMovementData.java:25-49`). The client stamps the payload at
packet construction through that config's client-array constructor mixins on each movement variant,
and the server consumes it in `MixinNetHandlerPlayServer#preProcessPlayer` (C23 DECKSYNC-7, C8's widened
movement bound). Two extensions now inject at the HEAD of the same codec; both sides run the write and
the read through the same woven order, so the combined format cannot desynchronise between what a side
writes and what it reads — the cross-side half rests on the same-build rule (CON-C2-03). `[V]`

SPacketSetPassengers additionally appends a boolean handoff-present marker. A held mount whose
controlling passenger is a server player and whose vanilla steering condition is active carries
its body UUID, controller UUID, dimension (int),
body-owned capture intent (long), ship UUID and three S-frame doubles in blocks. The client applies
this point only after vanilla has actually mounted the matching local controller on that body.
The first completed server capture also publishes it when control preceded capture; a later
transition into canBeSteered publishes when an already-mounted living vehicle becomes steerable.
One intent
belongs to the actual driver's current control interval on that deck episode. Genuine server
passenger changes end the interval immediately, including loss/return within one update; the
driver is retained weakly by object identity. Repeated passenger updates retain it and ended
pending slots absorb them without reapplying the point. The
existing pending-seed lifecycle waits for craft/field data and also voids on controller replacement.
This extension has no PacketRegistry discriminator. The full vehicle-control lifecycle matrix
remains unproven.

CPacketVehicleMove appends body UUID, runtime entity id (int), dimension (int), and a nullable deck
owner marker. A present owner carries ship UUID and three S-frame doubles in blocks; absence
explicitly declares WORLD. The immutable declaration stays separate from vanilla's world target.
Two trailing `long`s identify the latest placement request observed by this body and the latest
request it has resolved. Both are nonnegative, with resolved not exceeding observed. An unresolved
request cannot authorize movement merely because its packet arrived. The server accepts replay
only after both receipts match its current request for the exact body/controller/world; stale
observations re-send the existing request without allocating another sequence. Terminal give-up
also resolves a request, allowing the explicit WORLD path rather than freezing movement forever.
After vanilla's raw-finiteness and actual-controller checks, the server validates the addressed body
and maps an S point through its own pose before vanilla's speed/collision validation. Only the
accepted path publishes ownership and the canonical point. Rejected claims cannot publish an owner;
missing or unrepresentable ship coordinates are refused, never read as world coordinates. The
accepted controller/world association is weak and belongs to the vehicle, not the connection clock.
SPacketMoveVehicle appends the same identity/owner/S-point declaration and a positive `long`
placement request sequence allocated on the server vehicle. Its packet adapter is
separate because the similarly named coordinate fields have different SRG identities. The client
checks the actual vehicle identity inside vanilla's locally-controlled branch and maps an S
correction through its own pose before the original position-write and acknowledgement. WORLD
retains the vanilla world target. The written pending path waits for an unavailable transform or
unknown field data, with a 40-client-tick give-up and weak exact body/controller/world identity.
Corrections and mount seeds share the body's increasing request order; a terminal/older request
cannot reopen, and a newer promise ends the preceding one. Nonfinite mapped points are refused
with a diagnostic. The wire fields alone do not establish replacement, expiry, foreign-write
or other-world endings; C31 describes their individual behavioural evidence and remaining gaps.
The allocator is DeckHeld.stellurgy$nextPlacementRequestSequence. Its original public capture entry
point remains available and advances the same per-body counter; external implementations of that
original interface keep the default route through their capture allocator. This is one request
namespace, not separate counters chosen by packet type. Lifecycle evidence and remaining regions
are owned by C31 rather than inferred from these wire fields.
One negative region now has native proof: replaying the actual correction after changing to a
different locally controlled pig leaves that pig's position unchanged. Removing the client recipient
guard moves it to the previous pig's target. This does not cover replacement objects with reused
identities, another world, or pending corrections whose data has not arrived.

## Collisions & risks

- **CON-C2-01 [V][SYS] — `PacketMoveRocketInSpace` is unregistered.** Absent from `PacketRegistry#declared`
  and never constructed in `src/main`. It therefore has no wire id and cannot be sent. Its `write`
  inverts its guard (`hasWorld = position.world == null`, then dereferences `position.world`) and `read`
  dereferences the null `position` from the no-arg ctor → NPE if ever received
  (`PacketMoveRocketInSpace.java:30-34,51-52`). Pinned by `integration/PacketSerializationTest`. FOR: wire format: same build on both sides (INV-NW-01).

- **CON-C2-02 [T][SYS] — a read consumes exactly what the write produced.** `PacketStationUpdate.FUEL_UPDATE`
  carries one fuel int for every `ISpaceObject`, and `readClient` takes exactly that int: the writer puts
  the station's fuel for a `SpaceStationObject` and `0` for any other subtype, so the reader neither runs
  past the packet nor leaves bytes behind whatever the object is; only a station applies the value
  (`PacketStationUpdate.java:51-55` vs `:94-96`, `:141-144`). Pinned by
  `NetworkWireLawsTest#aFuelUpdateIsReadAsItWasWrittenForAnySpaceObject`, on a space object that is not a
  station. FOR: wire format: same build on both sides (INV-NW-01).

- **CON-C2-03 [V][SYS] — discriminator index instability across builds.** Wire id is pure registration order
  (INV-NW-01). Inserting, removing or reordering **any** entry in `declared()` — including libVulpes
  adding or removing a packet before Stellurgy's block, or the interleaved `PacketItemModifcation`
  (Reg#4) — shifts every subsequent packet's id. Client and server must be the **exact same build** or
  ids silently map to the wrong class. No version handshake exists in `src/main`. FOR: wire format: same build on both sides (INV-NW-01).

- **CON-C2-04 [T][SYS] — `PacketStationUpdate.Type` ordinal is the wire value.** `writeInt(type.ordinal())` /
  `Type.values()[readInt()]`; reordering the enum is a breaking wire change. INV-NW-06. A hostile
  out-of-range ordinal fails bounded. Pinned by
  `NetworkWireLawsTest#aStationUpdateCarriesItsTypeAsTheOrdinal` (the writer, at every type; the reader's
  half is `[V]` — what it decodes is held in fields the packet does not expose, and only `executeClient`,
  which needs a client world, acts on it). FOR: wire format: same build on both sides (INV-NW-01).

- **CON-C2-05 [V][SYS] — client-trusted input surface.** The libVulpes C→S packets (`PacketMachine`,
  `PacketEntity`, `PacketItemModifcation`, `PacketChangeKeyState`) are judged by one sender check —
  the sender's own world, container reach, click reach, tracked-to-him — before any world work
  ([libvulpes](../20-subsystems/libvulpes.md) INV-LVP-05). `PacketBackToRocketGui` (the sole C→S
  Stellurgy packet) is not under that check and needs not be: its client-supplied `dimId,x,y,z` are only
  MATCHED against the return context the server itself recorded
  (`RocketGuiNavigation.openRocketGuiFromReturnContext`, `ctx.matchesSourceTile`), never resolved.
  Trust is delegated entirely to `RocketGuiNavigation`'s re-validation. The holo-projector's layer
   choice rides `PacketItemModifcation` as an int under `yLevel` in the payload compound the decoder
   fills; the server accepts it only within `-1..layers-1` of the machine the item holds (`-1` = every
   layer) and refuses anything else, leaving the item as it was (`ItemProjector.java:706-718` decode,
   `:739-753` judge) `[V]`. FOR: INV-LVP-28.

- **CON-C2-06** — retired.

- **CON-C2-07** — retired.

- **CON-C2-08** — retired.

- **CON-C2-09 [V] — a client's machine or entity packet is a USE, and the target decides who may.**
  `PacketMachine` and `PacketEntity` are the C→S channels every GUI button and pilot key rides; their
  address (dimension + position / entity id) is the client's to write. The server reads none of the
  payload unless the target's `INetworkMachine#canBeUsedBy(sender)` holds — the same predicate that
  keeps that machine's screen open — and logs one WARN on a refusal. No packet on these channels is a
  request for state: state is pushed when a player starts seeing the target (network-wire MECH-NW-10,
  INV-NW-08, which the tests pin). `PacketMachine.java:132-145`, `PacketEntity.java:131-144`.

## `PacketNavBodyInfo` — the redacted nav channel

The **server drops every `PlanetInfoField` above the asking ship's `InfoTier` BEFORE writing**, so an
unearned field never crosses. It answers a `PacketMachine` request from `TileNavigationComputer`;
`read`/`executeServer` are no-ops (INV-NW-02). On the client the reply is delivered into the open
`ContainerNavigationComputer` — and only when the reply's `PlanetInfoField.COORDINATE` equals the cell
the container already inspected, so a reply racing a re-selection or a closed screen changes nothing
(`PacketNavBodyInfo#executeClient`, gated in `ContainerNavigationComputer#acceptBodyInfo`).

The nav computer's client→server actions ride the existing `PacketMachine` `INetworkMachine` channel,
sent by the screen as `PacketMachine.withPayload(tile, id, bytes)` (ids 0-8: copy · erase source ·
clear target · pick address · aim typed coordinate · sync channel · arm/disarm · sky labels · inspect
selection; ids 0-7 are the tile's pre-existing commands, id 8 carries the inspected crystal index as a
4-byte payload). Button tags and wire ids are two numbering families that merely overlap, so the screen
maps one to the other through a single table, `NavWireMap`; the tile's `useNetworkData` decides what
each id does.

## `PacketSlotDimSync` — `hyperDim`

`hyperDim` is which of the synced dims is the hyperspace transit host, or `Integer.MIN_VALUE` when it is
not registered. The list alone cannot say: hyperspace and the pool cells share one
`WorldProviderSpaceSlot`, so a client holding only the ids cannot tell the world it is flying a jump in
from the world it was parked in. It is written and read SECOND (ahead of the list), and applied by the
client handler **ahead of every guard** in it — the sky's gate has nothing to do with the `DimensionType`
negotiation and must not be lost to a mod-set mismatch. Consumed by `ServerView.adoptHyperspaceDimId` /
`HyperspaceWorld.isHyperspace(World)`: the adopted id lives in the client's view of the server it is
connected to (dropped with that view) and deliberately NOT in the server's `dimId`: a client JVM that
joined a dedicated server and then opens a single-player world would otherwise carry the remote id into
`register()`, which skips registration whenever the id is already set. See C14 CON-C14-18 (the backdrop
is not gated on the seat entity's jump phase, so standing up does not empty the sky).

The optional `PacketSlotDimSync.loginDim` is the server player's selected dimension after saved-data
restoration. `SpaceEventHandler.onConnectionFromClient` sends it before JoinGame; the game-thread
client handler updates the Forge dispatcher of its own `ServerView.connection`. Forge's earlier
ServerHello used raw saved NBT, which may name a slot the restore rejected or replaced. Keeping that
old override would construct one client provider while JoinGame assigns a different player dimension.
Pool broadcasts carry `hasLoginDimension=false` and do not change login selection. Presence is a
boolean rather than a reserved dimension id, so every int dimension id remains representable.

## `PacketSystemBodiesSync` — the cell-sky render channel

| class | dir | payload shape (wire) |
|---|---|---|
| `PacketSystemBodiesSync` | S→C | `int dimCount`, then per dim: `int slotDimId`, `int bodyCount`, then per body: `int kindOrdinal`, `long localX`, `long localY`, `long localZ`, `int dimId`, `boolean descendTarget`, `long boundaryRadius`, `long radiusBlocks`, `int parentIndex` (a moon's parent body, a belt's star, else `-1`), `String texture`, `int tint`; **then the NEBULA half** — `int dimCount`, then per dim: `int slotDimId`, `int nebulaCount`, then per cloud: `float dirX`, `float dirY`, `float dirZ`, `float angularRadius`, `int appearanceOrdinal`, `float opacity` |

**`kindOrdinal` is an ordinal, so `SystemBodyKind` is APPEND-ONLY** (`GAS_GIANT` and `ROGUE_PLANET` are
appended last for this reason): every kind keeps the number it has, so a client and a server one commit
apart still agree about what a body is. Reordering the enum — or inserting a kind — silently re-labels
every body in every sky.

**The nebula half rides this packet rather than one of its own** because it answers the same question —
what does the sky of this cell show — keyed by the same cell→slot binding, cleared by the same empty
payload and broadcast on the same tick; a second channel would be a second lifecycle to keep in step,
and the two skies could then disagree about which cell the viewer is in.

**A body carries a POSITION and a cloud carries a DIRECTION, and that asymmetry is the design.** A body
is a destination: the client needs its bearing AND its range, so the triple is a block delta. A nebula
is light years across and hundreds of light years away — it has no parallax across a cell, it is
deliberately not a destination and it has no cell name — so what crosses the wire is a unit vector, the
half-angle it subtends, its appearance and how thick it is. Sending a position for one would be
inventing an address the universe layer refuses to give it.

**`boundaryRadius`** is the distance in blocks from the body's address at which its atmosphere begins
(`0` for a body that is not a descend target). The shell differs per body (a body has a physical
radius), and a client that derived it from a shared constant would draw and label every approach wrong
with nothing to indicate it — a silent, per-body, gameplay-visible error. Sending it keeps the server
the single place that sizes the shell (`space/DescentShell.radiusAround`); the client never has to know
which body kinds have one. The range shown counts down to this surface, and every standoff and
proximity gate is measured from it, not from the body's centre. Same-version consistency only:
both sides ship together.

## `PacketShotSpawn` / `PacketShotEnd` — the projectile drawing channel

| class | dir | payload shape (wire) |
|---|---|---|
| `PacketShotSpawn` | S→C | `long id`, `double x/y/z`, `double vx/vy/vz`, `float radius`, `int lifetimeTicks`, `double gravityPerTickSquared` |
| `PacketShotEnd` | S→C | `long id`, `double x/y/z`, `byte endReasonOrdinal` |

**Two packets for a whole flight, deliberately.** A round's path is completely determined by the launch
numbers, so the client integrates its own copy rather than being sent a position twenty times a second
for up to a minute of flight. `PacketShotEnd` is the correction: without it a client would draw a round
sailing on through the hull that stopped it, because absorption and impact are decisions taken in a
simulation the client does not run.

**Neither packet is authoritative for anything.** The client's copies are drawings — nothing in the mod
reads them, no hit is resolved from them, and a player who received neither packet plays the same game.
That is what makes it safe for the client's integration to drift.

**`endReasonOrdinal` is an ordinal on the wire.** `ShotEndReason` may be appended to; reordering it
changes what a shipped client draws. Same-version consistency only.

## `PacketBeamState` — the held-beam drawing channel

| class | dir | payload shape (wire) |
|---|---|---|
| `PacketBeamState` | S→C | `long gunPos` (`BlockPos.toLong`), `boolean lit`, and **only when lit** an unsigned-byte point COUNT followed by that many `double x/y/z` triples — the path the beam occupies, muzzle first. Two points for the ordinary straight beam; more where something turned it, capped at 9 to match the server's segment budget. **Two fixed endpoints would draw a beam a mirror had bent as a straight line through the mirror** |

**One packet for a state, repeated, rather than two for an event.** A beam has no launch and no impact to
announce: it is a line that exists while a trigger is held, so what travels is the line. The gun's own
position is the whole identity — a gun holds at most one beam — which is why there is no id on the wire.
The endpoints are written only when it is lit; "it went out" needs no coordinates.

**The reader must tolerate the short form.** `write` returns after the boolean when the beam is dark, so
anything that reads this packet reads the flag FIRST and stops. A reader that always pulled six doubles
would desynchronise the buffer on the commonest packet of the pair.

**Not authoritative for anything.** The client's beams are drawings — no damage is resolved from them and
nothing reads them back. See `projectile-substrate` MECH-SHOT-29 for the cadence, and MECH-SHOT-30 for
who is told.

## `PacketShipReadout` — a ship's readout to one player

S→C only. Wire: the addressed tile's `BlockPos` as a long, the live slice (`saturated` boolean,
`wheelFill` double), then `ShipReadout.write` — revision, three masses, the field, and per view ×
endurance × twelve directions an authority and a torque, then per view the twelve burst endurances,
then the reaction mass (double), the propellant aboard (an int count, then per fluid its name as UTF
and its kilograms) and the propellants idle drives wait for (an int count, then each name as UTF), then
whether a bill follows (boolean) and the bill (C10 STAT-48): metered (boolean), the Δv rows (an int count,
then per row its propellant as UTF and its exhaust velocity, usable kilograms and Δv as doubles), why there
is no body below (a byte, −1 when there is one), and only then the start, line and surface altitudes
(doubles) and the ascent, landing and — behind a boolean — climb-back legs, each an outcome byte and its Δv,
propellant, altitude and speed as doubles (`ship/control/ShipReadout#write`, `ship/control/FlightBill#write`,
`network/PacketShipReadout.java`) `[V]`. An infinite endurance
or TWR travels as a double infinity; that is fine on this wire and is why the JSON probe spells it
differently.

**Who is told** (C10 STAT-21): the occupant of the ship's pilot seat and anyone with that flight
computer's console open, on a new model revision, and the live slice at most every `READOUT_PUSH_TICKS`
(`tunable`); whoever pressed Scan/Build on an assembler, once per scan. Nobody else receives a byte. The
client hands it to the tile at that position (`IShipReadoutReceiver`); nothing reads it back — the
server is the source of every figure.

## Ship orders from the tactical console

The flight computer keeps vanilla's identity/position-only chunk update tag. Its
`handleUpdateTag` decodes only that base shape; `readFromNBT` remains the complete persistent
decoder, including the required command-writer map. Client chunk loading does not restore or
reset server command authority. `[V]` (`TileAdvancedFlightComputer#handleUpdateTag`).

Console packet `NET_SHIP_ORDER` carries a typed command choice, the selected opaque contact key
and explicit range/maximum measurement age text. The server validates finite nonnegative values,
whole-tick age, interaction reach, the current console and its exact own flight computer. Client
coordinates are never target authority. The server's held contact supplies geometry and age.
Admission results are returned through localized chat. No new packet discriminator is registered.
The tile packet's decoded keys are `order`, `contact`, `range` and `ageSeconds`. The readout's
`shipOrders` flag advertises the physical-hull command page; actual admission is still server-side.

Console tile packet `NET_COMMAND_WRITER` (10) carries `controlSlot` then `controlWriter` as
UTF-8 enum names. Decoding only copies bytes into the request; the game-thread handler resolves
the names and checks local reach, the exact own hull, loaded hardware and physical helm admission.
Malformed or refused requests leave delegation unchanged and return localized refusal feedback.
The readout publishes `picture.commandWriters` for the Control page. `[V]`
(`TileWeaponConsole#writeDataToNetwork`, `#readDataFromNetwork`, `#useNetworkData`).

The AI-core container synchronizes six 16-bit words: energy halves (0/1), capacity halves (2/3),
physical operating status (4) and resident decision-program status (5). The client waits for all
six words before presenting a complete reading; these values are display data, not another authority.
