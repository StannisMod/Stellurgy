---
id: weapons
owns: [api/weapon/, weapon/, tile/weapon/, block/weapon/]
entrypoints: [TileTurret#update, GunAssembly#scan, TurretFireControl#fire, WeaponNetworkDomain#INSTANCE]
depends-on: [projectile-substrate, subsystem-network, fire-control-sensor, integration-vs, dimension-planets, api-public]
depended-by: [fire-control-sensor, turret-archetypes (planned)]
contracts: [C1, C2, C3, C5, C7]
confidence: high
---

## Purpose

The tactical console's Orders page exposes ordinary ship slot commands through
`TileWeaponConsole#issueShipOrder` and `ShipIntentCommands`, the same executor used by physical
autonomous drivers. Weapon commands still enter `issueWeaponIntent`: hold fire or explicitly
designate a currently held contact. They never bypass normal acquisition, aim or firing checks.
`WeaponNetworkState` preserves designation provenance through copy/save/load, and the display
distinguishes autonomous from player designation. Unknown saved provenance refuses that order.
The console accepts explicit measurement age/range and validates server-side reach and own-hull
binding; C2 owns the packet surface and C1 the saved representation.
Motion additionally goes through the operator's actual pilot seat or the existing control-station
reservation guard. A console is not a way around a live core's capture boundary.

The Control page explicitly changes the writer of each implemented ship subsystem. Weapon
handover enters ordinary `HOLD_FIRE` on the hull's weapon consoles and preserves the measured
picture. It refuses when a hull block is unloaded or a console's network command state is not
registered, so an unobserved saved designation cannot be acknowledged as cleared. The readout
publishes the flight computer's `commandWriters`; the client displays that state after the
server checks local reach and physical admission. `[V]` (`TileWeaponConsole#changeShipControl`,
`TileAdvancedFlightComputer#clearDelegatedCommand`, `ModuleTacticalPicture#renderDelegation`).

A **gun**: the block a player builds a weapon around, the parts that decide what it is worth, the mount
that points it, and the decision to pull the trigger. It ends where the round leaves the muzzle —
everything after that belongs to `projectile-substrate`.

## The two weapon families, and what separates them 

**MECH-GUN-30 — A gun either THROWS a round or HOLDS a beam, and one field decides which.**
`GunSpec.getBeamPowerPerTick()` above zero makes the assembly a beam; there is no separate "type"
field, because a type and a power could disagree and then two places would decide what a gun is. A
thrower spends energy in lumps at intervals; a beam spends every tick it is lit, and its depth grows
with dwell rather than arriving in a budget. `GunSpec.java:42-62`, `TileTurret#holdBeam` [V]
[T `ABeamIsHeldNotThrownTest`]

**MECH-GUN-31 — "Operable" means CAN DELIVER, never "has a barrel".** A beam has no muzzle speed and
no round worth firing, by nature. The first version of `isOperable()` was a list of required fields
written around a thrower, and a beam that was built, wired, charged and aimed reported itself
inoperable while every layer above dutifully refused to fire it. A list of fields is a definition that
quietly excludes the next family. `GunSpec.java:84-105` [V] [T].

**MECH-GUN-32 — One muzzle for every family.** Where a body leaves a gun — the standoff past the gun's
own blocks, the frame conversion, the hull's inherited motion, and the refusal when the line of fire is
not clear — is `TurretFireControl.muzzleOf`, asked by the round path and the beam path alike. It was
inside `fire()`, reachable only by something launching a shot; a beam that computed its own origin
started inside the barrel and **cut its own weapon apart on the first tick**.
`TurretFireControl.java:145-215` [V] [T `TurretStandaloneTest`, `ABeamIsHeldNotThrownTest`].

**MECH-GUN-33 — A starved weapon DUTY-CYCLES: dark, saving, then lit.** Below the price of one tick a
beam goes out, accumulates a quantum — one second of unaided burn — and only then relights, so a weak
feed produces real bursts a player can read instead of a stutter at whatever rate energy happened to
arrive. The buffer is sized from that quantum: sized from the price of a SHOT, as a thrower's is, a
beam gun can never hold what it goes dark to accumulate and is dark forever — which reports identically
to one that is correctly recharging. `TileTurret#holdBeam`, `TileTurret#resizeBufferFor` [V] [T].
**Lit** and **recharging** are separate answers on purpose: fire control cannot be built if
"not shooting" and "cannot shoot yet" are one state.

**MECH-GUN-35 — There is no war switch; the war is always
on (maintainer ruling 2026-10-03).** *"Убираем этот гейт, слишком жирно. Война всегда включена."* (remove this gate, too heavy; the
war is always on). No config key switches weapons off, and nothing reads one: no gate in
`TileTurret#canFireNow` / `#burnOneTick`, `HeldBeam#emit`, `ShotSubstrate#launch` / `#tick` or
`TileFireControlSensor#update`; no `TileTurret#isDisabledByConfig` and no `weaponsDisabled` field in
the `turret read` probe. A gun's silent states are only "holding fire" and "nothing left". The acquisition flag
`enableFireControlSensor` is a different question and survives (`fire-control-sensor` INV-FCS-02).
[V]

- **MECH-GUN-34 — The gun tells the players around it what its beam is doing, on every path.** The beam
  has no existence apart from the gun holding it, so there is no register of live beams to walk and no
  static map keyed by position: each controller keeps its own replication channel and offers it this
  tick's state. Every way of NOT burning — no trigger, too hot, saving up, no line of fire, rebuilt into a
  thrower, blown up, chunk unloaded — reaches that channel by the same road burning does, because a path
  that ended without saying so would leave a beam drawn on a gun that had stopped firing. The channel
  decides what is worth a packet (`projectile-substrate` MECH-SHOT-29); the gun decides only what is true.
  `TileTurret#holdBeam`, `#burnOneTick`, `#extinguishBeam` [V]
  [T `WeaponClientGroupTest#aBeamBurningNearbyIsDrawnByTheClientAndOneFourKilometresAwayIsNot`, `BeamReplicationCadenceTest`]

- **MECH-GUN-37 — What the gun offers the channel is a PATH, not two ends.** A beam can be turned — a mirror sends it back along the reflected direction as a further leg of the same tick — so the corner is a real point on the line it occupies. The tick's emission carries the whole path, the channel compares the whole path when deciding whether the drawing has moved (two ends can stay put while a corner walks along the plating), and the packet carries a point count. A beam nothing turned is exactly its two ends, which is the overwhelming case and costs one extra byte. `HeldBeam.Emission#path`, `TileTurret#replicatedPath`, `BeamReplication.Channel#offer` [V]
  [T `WeaponClientGroupTest#aBeamTurnedByAMirrorReachesTheClientWithItsCornerInIt` (INV-GUN-08) — falsified by capping the wire at two points, which draws the beam through the mirror that bent it]

## Responsibility boundary

**Owns**: what a built gun is worth (the derived spec); the assembly walk that derives it; the traverse
mechanism and its failure vocabulary; the energy buffer and heat a gun carries; when a round is fired;
the frame conversion at the muzzle.

**Does NOT own**: how a round flies, what it crosses first, or what it does on arrival (the substrate,
the field layer, the damage service); who is a legitimate target (the `fire-control-sensor` layer — a gun is
told what to shoot at, and works out where to aim from what it was told); how energy reaches the gun (Forge Energy from any source, or the weapons network).

## Key types

| type | role |
|---|---|
| `api.weapon.GunSpec` | what a built gun is worth: muzzle speed, impact energy, interval, FE/shot, heat, spread, traverse rate, reach. Immutable, built by `GunSpec.Builder` |
| `api.weapon.IGunPart` | implemented by a BLOCK; contributes to a spec being assembled. The addon seam |
| `api.weapon.GunInput` | what a build needs delivered: `FORGE_ENERGY` (implemented) or `GAS` (declared, reserved) |
| `api.weapon.TurretDriveState` | working / derated / jammed / freewheeling / locked / dead — and what each permits |
| `weapon.GunAssembly` | the connectivity walk from the controller, and the spec + reach it produces |
| `weapon.TurretMechanism` | bearing, command, declared arc, rate limit, saturation, drive state; NBT |
| `weapon.TurretFireControl` | the world/ship frame seam and the launch call |
| `weapon.WeaponNetworkDomain` | the `SubsystemNetworkDomain` for guns; commodity is Forge Energy |
| `weapon.WeaponNetworkState` | the network's shared target and hold-fire switch |
| `tile.weapon.TileTurret` | the controller tile: buffer, heat, cooldown, assembly, the tick |
| `tile.weapon.TileWeaponConsole` | the network's editor: target, hold-fire, readouts. Owns no state of its own |
| `weapon.HullAllegianceRule` | the hull friend-or-foe rules a console cycles: `CODE_ON_WEAPONS`, `CODE_ON_CREW`, `NONE`, `TRANSPONDER` |
| `tile.weapon.TileHullTransponder` / `weapon.HullTransponderDomain` | a ship's credential holder (one code-device slot), and the index that finds the loaded ones |
| `block.weapon.BlockTurret` / `BlockGunPart` | the controller block, and one class for every part |

## The parts a player can place, and what each is worth

One class, `BlockGunPart`, holds a lambda per registry entry; a part IS its contribution and has no
other behaviour, which is why adding one is a registration line rather than a class. Declared at
`Stellurgy.java:766-789`, registered at `:994-1000`. [V]

| registry name | contributes |
|---|---|
| `turret` | the controller itself (`BlockTurret` + `TileTurret`); contributes nothing to the spec |
| `gunBarrel` | muzzle speed +0.9, impact energy +8, spread **−0.8°**, lifetime +20 ticks, +50 FE/shot, +1 heat/shot |
| `gunAmmoFeed` | fire interval −3 ticks, impact energy +6, +75 FE/shot, +2 heat/shot; declares `FORGE_ENERGY` |
| `gunBeamEmitter` | beam power **+4 000 FE/tick**, declares `ImpactKind.BEAM`, +1 heat/shot, heat capacity +20; declares `FORGE_ENERGY` |
| `gunCooling` | heat capacity +40, cooling +2/tick, traverse +0.5°/tick |

The emitter is the one part that changes what KIND of weapon the build is (MECH-GUN-30), and its
power is per TICK rather than per shot: a bigger laser is a laser with more emitters, not a larger
number written beside one. Its declared kind is what prices it against the ablation column and gets
it absorbed whole by a shell instead of thrown back off it.

A registered block with no blockstate fails `test/unit/ModelAssetsAreAddressableTest`, so a gun part cannot draw as the missing-model checkerboard.

## Mechanics

**MECH-GUN-01 — A gun works with no network, and the network is a convenience.** Nothing on the firing
path consults a network before aiming or firing: `TileTurret#update` reads a target that is the
network's if it has one and the gun's own otherwise, and every other condition — charge, heat, cooldown,
drive — is the gun's own state. A battery of one, wired to nothing, is a supported build.
`TileTurret.java:171-205,455-462,470-502` [V]
[T `TurretStandaloneTest#aGunWithNoNetworkFiresAtWhatItWasPointedAt`]

**MECH-GUN-02 — A gun's numbers are DERIVED from what was built, never authored.** `GunAssembly.scan`
walks block adjacency from the controller, asks every `IGunPart` it meets to contribute, and sums. Two
guns with the same parts have the same spec wherever they stand, and adding a barrel is a change the
player can measure. The result also exposes the credited member positions through `getMemberCells()`
as an unmodifiable list in walk order (same count as `spec.getPartCount()`, controller excluded).
`GunAssembly.java:64-70,76-131` [V]
[T `GunSpecTest`, `TurretStandaloneTest#theRoundItFiresIsTheRoundItsBuildDescribes`]

**MECH-GUN-03 — Connectivity, not a template.** There is no fixed shape to match, so a part shipped by
an addon joins a gun by being placed against one and the walk that finds it was not written knowing it
exists. The walk is bounded at `MAX_PARTS` = 256 — a bound on work; a build past it is still a gun,
just not credited further. `GunAssembly.java:37,92` [V]

**MECH-GUN-04 — Parts add; only spread may subtract, and it floors at true.** A part never resets what
another contributed. More barrel makes a gun truer, which is the one place a negative contribution is
meaningful, and the result is floored at zero rather than becoming an undeclared aim bonus.
`GunSpec.java:186-190`, `:146-160` [V] [T `GunSpecTest#spreadTightensTowardsZeroAndStopsThere`]

**MECH-GUN-05 — The build is re-walked when it CHANGES, never on a timer.** A block cannot enter or
leave the world without its own `onBlockAdded` / `breakBlock` running — whoever put it there, a player,
a fill command or another mod — so a part tells the guns around it and the walk happens on the next
tick. Idle guns cost one boolean per tick. The notification is a TRIGGER, not a source of truth: what
it causes is the same full walk, so a missed one costs latency and never a wrong number. After the walk
updates `spec`/`assemblyReach` and resizes the buffer, the turret also hands the credited member cells
to `CompositionRevisionSync.onTurretAssembly` (derived visual revision only; gun numbers untouched).
`BlockGunPart.java:41-58`, `GunAssembly.java:148-180`, `TileTurret.java:82,143-151,780-788` [V]

**MECH-GUN-05a — The marker is a walk, not a look at six neighbours.** A section added at the far end
of a ten-block barrel is nowhere near the controller whose numbers it changes, so the mark propagates
out through the parts still standing. Bounded by the same `MAX_PARTS`. On a break the part is already
gone from the world, so a removal that SPLITS a gun marks only the halves still reachable — which is
the right answer, since the other half's controller does not have it either.
`GunAssembly.java:148-180` [V]

**MECH-GUN-05b — The re-walk is deferred one tick.** Laying a run of barrel sections would otherwise
pay for a full walk per block placed, and a walk running inside `breakBlock` would be reading a world
in the middle of being changed. `TileTurret.java:143-151,780-788` [V]

**MECH-GUN-06 — A commanded bearing outside the arc SATURATES visibly.** The mount goes as far as it
may and reports saturation for as long as the command is out of reach; `isOnTarget` is measured against
what was ASKED for, not against the clamped version, so a gun at the edge of its arc does not report a
hit it cannot take. `TurretMechanism.java:97-124`, `:126-138` [V]
[T `TurretMechanismTest#anUnreachableCommandSaturatesInsteadOfClampingSilently`]

**MECH-GUN-07 — The declared traverse rate is a hard ceiling, derated by the drive state.** One tick
moves the mount by at most `rate × TurretDriveState.getRateFactor()`.
`TurretMechanism.java:114-122`, `TurretDriveState.java:16-40` [V]
[T `TurretMechanismTest#aTickNeverTurnsFurtherThanTheDeclaredRate`]

**MECH-GUN-08 — A killed drive leaves the barrel somewhere definite, and the aim path reads it as
truth.** Jammed holds its bearing and still fires down it; freewheeling drifts and holds nothing;
locked is a player's decision rather than a fault; dead alone stops the shooting.
`TurretDriveState.java:16-66`, `TurretMechanism.java:98-104` [V]
[T `TurretMechanismTest#aJammedDriveHoldsItsBearingAndStillFires`,
`TurretStandaloneTest#aDeadDriveStopsTheGunFiring`]

**MECH-GUN-09 — A ship gun aims in the ship's frame; a ground gun aims in the world's.** The mount's
bearing is held in whichever frame the gun sits in, so a rolling hull carries the barrel exactly as it
carries the deck. The ship id comes from the REGISTRY (`shipIdOfBlock`), so a gun does
not stop belonging to its ship when nobody is near enough for it to be simulated.
`TurretFireControl.java:56-71,82-105`, `TileTurret.java:180-186` [V]

**MECH-GUN-10 — At the muzzle, point and direction are converted separately, and ship motion is
inherited.** `toWorldFrameFor` maps the muzzle point, `rotateToWorldFrameFor` maps the aim direction,
and `shipVelocityAtPointFor` is ADDED to the round's velocity — a gun on a hull doing forty blocks a
tick that fired with only its own muzzle speed would be firing backwards.
`TurretFireControl.java:82-105,213-228` [V] Both are blocks per TICK: the conversion from the per-second figure lives in
the port (`VSBridge#shipVelocityAtPointFor`).

**MECH-GUN-16 — RETIRED 2026-10-07, superseded by MECH-GUN-46.** It said a gun "aboard an
unnamed ship" did nothing at all, gated at the top of the tick on `VSIntegration#isOnUnnamedShip`.
There is no unnamed ship (C11 PORT-16): a ship's record precedes every tick of its tiles. The gate
was only ever true for a shipyard block NO record claims — a remnant — and is deleted with the
accessor.

**MECH-GUN-10a — RETIRED 2026-10-07, folded into MECH-GUN-46.** The launch path's own
shipyard check was "depth" behind MECH-GUN-16; with that gone it is the primary guard, and it is the
same decision as the aim's, so it lives in one place.

**MECH-GUN-46 — A gun block in the shipyard that no ship owns has NO PLACE IN THE WORLD.** A remnant
(C11 PORT-16) is a built gun and runs like one — it counts its build, cools, joins its network — but
its coordinates are a shipyard address, so `TurretFireControl#isRemnant` (`TurretFireControl.java:72-81`)
withholds everything that would read them as world coordinates: no bearing is commanded
(`aimDirection`, `:82-105`), no world position is given (`worldPositionOf`, `:106-134` — so a sensor block
there sweeps nothing), and no muzzle is formed (`muzzleOf`, `:197`). A gun on a NAMED ship nobody is
near is a different case and needs no rule of its own: its id-keyed transforms answer `null` while
the hull is not simulated, and every one of the three already treats that as "do nothing". [V]
[T `TurretStandaloneTest#aGunInTheShipyardThatNoShipOwnsNeitherTurnsNorFires`]

**MECH-GUN-10b — A blocked line of fire is a HOLD, not a demolition.** The first three blocks past
the muzzle are tested with the substrate's own crossing test; anything solid there — a hull the
turret is recessed into, a superstructure its arc crosses, the wall a ground battery sits behind —
refuses the shot. Deliberately short: this is a self-shelling check, not a clear-shot guarantee, and
a target behind a distant wall remains a legitimate miss. Reusing `StructureCrossing` rather than
asking the world directly means the gun and the round cannot disagree about what counts as structure.
`TurretFireControl.java:230-237`, `StructureCrossing.java:68-79` [V]
[T `TurretStandaloneTest#aGunWithItsOwnHullInFrontOfTheBarrelHoldsFire`]

**MECH-GUN-11 — The round is born clear of its own gun.** The muzzle is placed `reach + 1.5` blocks
along the aim, where `reach` is how far the furthest counted part sits from the controller. A round
spawned inside the barrel resolves a structure crossing on its first tick and the weapon destroys
itself. `TurretFireControl.java:201-205,277-279`, `GunAssembly.java:56-62,119,183-186` [V]
Generated variable-composition `muzzleSocket` is published metadata only and is never read by
`TurretFireControl.muzzleOf` or `TileTurret.launch` (`GeneratedComposition.java:16-18`,
`TurretFireControl.java:190-205`, `TileTurret.java:395-408`; see
[client-render/variable-composition](client-render/variable-composition.md) `MECH-CLR-36`) [V].

**MECH-GUN-12 — The environment is read from the world once, at the muzzle.** AStellurgy planet contributes
its own gravity multiplier; a vanilla world gets vanilla's 0.03 per tick squared. The shot then carries
it. `TurretFireControl.java:127-143` [V]

**MECH-GUN-13 — A gun is a network SINK, and only ever asks for what its buffer can hold.** It is
registered into the weapons domain on its first server tick and unregistered on invalidate or chunk
unload; its requested amount is its free capacity and its stated consumption is FE-per-shot over the
fire interval, so a readout can tell a topping-up buffer from a firing gun.
`TileTurret.java:133-137,926-967` [V]

**MECH-GUN-14 — The network's target wins when it has one; its silence is not an order to stop.** A
console assigning a target points the whole component; when the network has no target the gun uses its
own. Hold-fire is a separate switch from having a target, so a battery can track without shooting.
`TileTurret.java:470-502,754-763`, `WeaponNetworkState.java:19-45` [V]

A console picture designation is an opaque held-contact key, not a linker body order. It outranks
older gun orders and follows only that installation's measured point and velocity. Measurement loss
suspends it without selecting another contact or falling through to an older order. Its display,
membership validation and manual-class policy are fire-control-sensor MECH-FCS-31; existing trigger
credential protection remains in force. It introduces no heterogeneous assignment or aim-error law.

**MECH-GUN-15 — A network that loses its last console forgets its target.** Otherwise a battery would
be left firing at a point nobody can retract — the one failure a player cannot fix by breaking
something. `WeaponNetworkDomain.java:41-51` [V]
[T `WeaponConsoleTest#losingTheLastConsoleClearsTheTarget`, falsified: with the clear disabled
that test goes red and the other two stay green]

**MECH-GUN-17 — The barrel is DRAWN, not built, because a block cannot be turned — and a valid variable
composition draws it instead of the capped legacy loop.** A block occupies a grid cell at one of a handful
of fixed orientations, so a gun made of blocks cannot point anywhere off-axis. The bearing lives as two
doubles and `RendererTurret` is what turns them into what a player sees (`RendererTurret.java:28-32,57-63`).
When the client's variable-composition gate holds an active, current, hash-matching valid revision for
the controller, `RendererTurret` draws that revision's generated run meshes and detail instances through
`VariableCompositionRenderBridge.renderTurret` and returns BEFORE its legacy segment loop — the drawn
model then has no five-segment cap while real member cubes are suppressed render-only and real blocks
stay untouched in the world (`RendererTurret.java:23-26,46-52`, `TileTurret.java:70-73`). In every other
case — no active revision, unsupported barrel junction, unresolved detail or budget refusal, replica
drift, controller missing — `renderTurret` returns false and `RendererTurret` runs the legacy loop
unchanged, drawing `getBarrelLength()` = `max(1, min(5, spec.getPartCount()/2))` barrel segments when
`turret.getSpec().isOperable() || getBarrelLength() > 1`, with real member blocks still present
(`RendererTurret.java:49-78`, `TileTurret.java:903-906`). Rejected alternative: moving the barrel into a
`StorageChunk` — its rotation is 90-degree steps over an array, its blocks live in a `WorldDummy`
outside the real world, and both the shot substrate and the damage engine read the real world, so the
barrel would stop being something a round could hit. Generation, suppression and gate rules live in
[client-render/variable-composition](client-render/variable-composition.md) (`MECH-CLR-36`, `MECH-CLR-39`).
`RendererTurret.java:22-78`, `TileTurret.java:70-73,900-906` [V]

- **MECH-GUN-18 — The client is sent the COMMAND, not the pose.** The bearing changes every tick while
  a mount swings and the command changes once per engagement, so the tile's update tag carries the
  commanded bearing, the traverse rate and the drive state, and the client runs the same
  `TurretMechanism` against them. Sent only when the command has moved more than 2 degrees or the drive
  state changed — a battery would otherwise put its barrels on the connection at the same rate as its
  rounds. `TileTurret.java:871-888,1032-1059` [V]
  [T `WeaponClientGroupTest#theBearingTheServerCommandsArrivesAtTheClient` (INV-GUN-09) — falsified against a build with the sync disabled]

**MECH-GUN-44 — Only a player within reach operates a console or a sensor.**
`TileWeaponConsole#canBeUsedBy` and `TileFireControlSensor#canBeUsedBy` answer `MachineReach#reaches`
— same world, tile still there, `getDistanceSq(centre) <= 64.0` (vanilla's `TileEntityFurnace` /
`TileEntityLockableLoot#isUsableByPlayer`; on a VS ship VS's `MixinEntity` measures to where the block
really is) — and `canInteractWithContainer` answers with it. Since 2026-10-06 the refusal is no longer
the console's own: `PacketMachine#executeServer` asks every machine before reading its packet, with
one WARN (network-wire MECH-NW-10). Pinned by `MachineGuiClientGroupTest#aWeaponConsolePressFromBeyondReachChangesNothing`
(a forged press from 24 blocks is judged out of reach and changes nothing). `[T]`

- **MECH-GUN-19 — A console is a stateless EDITOR, not an owner.** It keeps no target, no hold-fire
  flag and no copy of the network's state; every button writes to `WeaponNetworkState` and every
  readout reads from it. Two consoles on one network therefore cannot disagree — they are looking at
  the same object — and breaking one loses the window, not the setting. Its `writeToNBT` deliberately
  saves nothing of its own. `TileWeaponConsole.java:39-49,96-161,275-282` [V]
  [T `WeaponConsoleTest#aConsolePointsEveryGunOnItsNetwork`]
  Its BUTTONS reach that state through a packet: a GUI button fires on the client, where the network
  state does not exist, so Hold Fire and Clear Target send a `PacketMachine` and the server applies
  them in `useNetworkData` (the toggle computed from the server's own flag), once `PacketMachine` has
  judged the sender within reach (MECH-GUN-44). A button press only sends a `PacketMachine` (`TileWeaponConsole.java:595-603`); nothing is written to the client tile, which a dedicated server would never hear. `TileWeaponConsole#onInventoryButtonPressed`, `#useNetworkData` [V]
  [T `WeaponClientGroupTest#theConsolesHoldFireButtonHoldsTheBatteryOnTheServer` (INV-GUN-11)]

- **MECH-GUN-38 — The console's screen is TOLD by the server, while it is open.** Every line the screen
  shows — network status, hold-fire, gun and on-target counts, the target, the sensor's contact — is
  the network's or the guns' state, which exists only in the server session. So the server builds the
  readout (`readoutTag`) and a module in the open container (`ReadoutSync`) sends it to that player as a
  `PacketMachine` on opening and again whenever it differs from the last one sent; the client only
  translates this telemetry into lines. The picture tab separately projects the transmitted measured
  positions into the viewer's basis (fire-control-sensor INV-FCS-28/29). A window property cannot carry it (a `short`; a target coordinate is not),
  and an update tag would make every console push forever for screens nobody has open. The client
  builds its lines BLANK until the first readout lands, rather than answering "no network" from its own
  empty JVM. The client never derives telemetry from its own network state (`TileWeaponConsole.java:432-440`): on a dedicated server the panel would always read "no network" / not holding, and in single player it would read the integrated server's objects
  across threads. `TileWeaponConsole#getModules`, `#readoutTag`, `#showReadout`,
  `ReadoutSync` [V]
  [T `WeaponClientGroupTest#theConsolesScreenShowsTheServersNetwork` (INV-GUN-12)]

- **MECH-GUN-39 — A player names a target by LOOKING at it through a linker bound to the weapon
  (ruled 2026-10-04).** Two acts. **Bind**: a linker clicked on a console (a SNEAKING right-click — a
  plain one opens the console's screen, as on every machine with one) or on a gun is bound to that
  tile; a linker already bound elsewhere is re-bound, because the second click has no other meaning
  here. **Designate**: a right-click with the bound linker anywhere that is not a linkable machine — into
  the air, or on an ordinary block within arm's reach — traces the player's line of sight and hands the
  tile the first thing it crosses. A creature becomes an entity order (followed as it moves, MECH-GUN-21);
  a block becomes a POINT order at the spot the sight landed on, in WORLD coordinates — a ship block's
  point is reported globally by the physics substrate, so no frame conversion is needed. One replaces
  the other, because a followed entity outranks a point and a stale order would win. Bound to a CONSOLE
  the order goes to the network (every gun on it); bound to a GUN it is that gun's own order, which a
  network order still outranks (MECH-GUN-14). A console on no network refuses and says so. The trace
  reaches the server's view distance — the farthest the server keeps the world loaded around a player,
  so nothing he can see is beyond it and a trace past it would load chunks for a click. Every refusal
  the player could not otherwise tell from success is a chat line: nothing in sight, a binding whose
  machine is not loaded here, a console with no network. The design question (a click on a block reaches
  only ~5 blocks, useless for a battery) was put to the maintainer, who chose the line-of-sight form.
  Both `onLinkStart` and `onLinkComplete` bind the linker to the console (`TileWeaponConsole.java:397-408`); the order itself is given by `onLinkAimed` (`:415`). `ItemLinker#onItemRightClick`, `#lineOfSight`, `ILinkAimedTile`,
  `LinkerDesignation`, `TileWeaponConsole#onLinkAimed`, `TileTurret#onLinkAimed` [V]
  [T `WeaponClientGroupTest#aPlayerNamesTheBatteryItsTargetByLookingAtItThroughALinker` (`libvulpes`
  INV-LVP-22) — a real client binds, looks and clicks; the battery turns onto a block 22 blocks off and
  fires, then onto a creature, then back onto the block]

**MECH-GUN-40 — A pilot names a SHIP as his battery's target with T (rulings 2026-10-05).**
*"по нажатию T выдавать целеуказание на корабль, находящийся в окрестности курсора игрока (по сути же
"вперёд" от него, ибо в кресле он сидит в фиксированной позиции)"*. Only from the helm: T is the
`PILOTING` binding, vanilla chat the `NOT_PILOTING` one (`client-render/input-hud` MECH-CLR-09). The
server takes the pilot's eye and his ship's HEADING — read from the hull's attitude
(`FreeFlightPhysics#bodyBasisFromQuat`), since a seated pilot's view is pinned to it — and names, among
the loaded ships other than his own, the one whose world bounds lie at the smallest angle from that
line (zero when it passes through them); a ship behind him (>= 90 degrees) is never named, and there is no
further cone, the chat line saying how far the named ship is. Every weapons network with a console
aboard the pilot's ship takes a SHIP order, replacing any point, creature or ship order. Refusals are
chat lines: no ship ahead, no battery aboard, a seat on no ship. `ShipDesignation#designate`,
`TilePilotSeat` `PACKET_DESIGNATE_SHIP` [V]
[T `HelmControlsClientGroupTest#aPilotsTNamesTheShipAheadAndTheCrewRuleSparesItOnceHeBoardsIt` — a
nearer ship 45 degrees off is not named over the one dead ahead; the one ahead, moved behind him, is not
named at all]

**MECH-GUN-41 — A ship order aims at the hull as a whole, wherever it is, led.** Hull-as-a-whole by
ruling (aiming at modules and compartments does not exist). Each tick the gun reads the target's WORLD bounds
(`shipWorldBoundsOf`) and aims at their middle, led by the ship's velocity there minus the shooter's own
(MECH-GUN-26's intercept, blocks per tick). A ship order is a NETWORK order and outranks
every order the gun holds itself; a ship that is not loaded on this side (no bounds, or no velocity) is
aimed at nowhere — the mount holds its bearing — rather than falling through to an older order.
`TileTurret#shipIntercept`, `#getEffectiveTarget` [V]
[T `TurretOnAShipTest#aBatteryToldToEngageAShipAimsAtItsHullWhereverItIs` — moved 120 blocks, the
aim follows; red with the shipyard bounds read instead]

**MECH-GUN-42 — A HULL's friend-or-foe is a RULE the installation picks (ruling 2026-10-05).** *"надо
сделать все три через общий интерфейс и дать игроку выбирать в оружейной консоли"*. A hull carries no
credential, so `HullAllegiance#isFriend(world, ship, code)` decides, and the console's "Friendly Ships"
button cycles the network through `HullAllegianceRule`: `CODE_ON_WEAPONS` (a console or gun aboard that
ship carries our code — a new network's rule, the one its owner controls), `CODE_ON_CREW` (a player
aboard carries our code — "aboard" is `ShipFrameTravel#isOnShip`, held by that ship's deck or standing
on it, never inside its box; fire-control-sensor MECH-FCS-04), `NONE`, and — a fourth on the cycle,
ruling 2026-10-20, the default unchanged — `TRANSPONDER` (a HULL TRANSPONDER aboard that ship holds a
code device carrying our code; `HullAllegianceRule.java:86-100`). An empty code recognises no hull, as it recognises no creature. A
friend below the observer's damage/loss tolerance is not fired on (`TileTurret.java:658-694`), and the same rule
measures their credential at the sweep (fire-control-sensor MECH-FCS-03). The live consequence of the default: once
hulls are acquired, a player's own parked or unarmed ship that answers no rule is a contact for his
own base's acquisition.

**The hull transponder (rulings 2026-10-07, 2026-10-20).** *«Отдельный блок-транспондер»* (a separate
transponder block). Block `hullTransponder`, tile `TileHullTransponder`: one slot that admits only an
AFFS code device (`TileHullTransponder.java:169-171`). The credential stays a physical object — take
the device, or the block, and the accreditation goes with it; a boarding party switches a hull's side
by pocketing one item. The code is read off the device at every screening, never copied onto the tile
(`TileHullTransponder.java:51-53`), so a code changed on the device changes the hull's standing with
no other step. "Aboard" is the transponder block's ship by id (`HullAllegianceRule#aboard`), never a
position, so two hulls sharing space vouch only for themselves; one matching transponder suffices. It
takes no power, no cable and no tick — a transponder that could run flat would make a supply fault a
ship its own side shoots at. The transponders loaded in a world are found through their own minimal
index, `HullTransponderDomain` (`HullTransponderDomain.java:21`, a subsystem-network domain with no
console, no member counting and no solve), never by scanning a ship's blocks; the tile registers on
load and leaves on invalidation or unload (`TileHullTransponder.java:57-80`). It has no recipe
(*«Да, рецепта пока не будет»* — no recipe for now). It is not the shield's carried transponder:
the two share the carried code, not behaviour. [V]

**MECH-GUN-47 — An ACQUIRED hull is engaged as a hull.** When the sensor's contact is a hull
(fire-control-sensor MECH-FCS-15) the gun treats it as an acquisition in every respect, and as a hull
in the three places an entity's handling would be wrong: it is re-read by the ship's id every tick —
aimed at the middle of its current world bounds, led by its motion, exactly as a ship order is
(`TileTurret.java:514-556`), never at where the sweep last saw it; it is held to the lock floor like
any acquisition (MECH-GUN-27), because a ship ORDER is the only thing that bypasses that gate and an
acquired hull is not one; and at the trigger it is screened by the network's hull rule
(`TileTurret.java:456,658-694`), the depth half that answers within a tick of a credential arriving aboard.
[V] What re-reads authoritative state each tick here is the same per-tick refresh entities get.

**MECH-GUN-43 — A battery's orders live on its CONSOLES and come back after a restart (rulings 2026-10-05).** The network is still never saved — it has no durable name and is rebuilt from
the world — but every order (access code, hold-fire, hull rule, and the target: point, creature,
ship or opaque measured-contact key) is copied onto every weapon console of the network, which writes it as `weaponOrders` with the
stamp `weaponOrdersStamp` (the world's total time of the order). Every order setter of
`WeaponNetworkState` bumps a revision, and each console re-copies on the next solve when it changed
(`TileWeaponConsole#applyNetworkState`); an order a console itself issues is copied at once, so a cable
join in the same tick cannot lose it. A rebuilt component adopts the orders of its FRESHEST console
(`WeaponNetworkDomain#onComponentRebuilt`, `seedFromLatestOrders`, ties keep the inherited state): the
last order wins when two batteries are joined. The sensor's acquired track is not saved — it is
re-acquired. A measured-contact designation saves its key alone; it waits for a new held measurement
after reconstruction and never restores saved geometry. Pinned by `SubsystemNetworkRestartTest#aWeaponNetworksOrdersComeBackFromItsConsolesAndTheBatteryObeysThem`
(two real boots; the gun holds fire after the restart) and
`WeaponConsoleTest#theLastOrderWinsWhenTwoBatteriesAreJoined`. A gun whose chunk loads before its
console's no longer runs order-less meanwhile — it holds fire (MECH-GUN-45).

**MECH-GUN-45 — A gun that answered to a console is silent while its network has none (maintainer
ruling 2026-10-06: "Пушка молчит до консоли").** The network records on every rebuild
whether a weapon console is among its members (`WeaponNetworkDomain#onComponentRebuilt` →
`WeaponNetworkState#hasConsole`; a fact, not an order, so not stamped or copied). A gun that has once
been in a network with a console remembers it (`TileTurret#answersToConsole`, saved as
`answersToConsole`, C1) and, while its network has no console, holds fire whatever target it has
(`TileTurret#isHoldingFire`). It cannot tell a console still loading from one that is broken, so a
battery whose console is gone stays silent until a console joins again; a gun that never had a console
is a standalone gun and fires as one (MECH-GUN standalone tests unchanged). The manual trigger is not
gated. [V] [T `WeaponConsoleTest#aGunThatAnsweredToAConsoleHoldsFireUntilAConsoleJoinsAgain` —
the gun's chunk dropped and read back from disk with no console, then a console placed back]
`HullAllegianceRule`, `WeaponNetworkState#getHullAllegiance`, `TileWeaponConsole.java:90-91,704-721` (`weaponOrders`, `weaponOrdersStamp`) [V]
[T `TurretOnAShipTest#aHullWhoseWeaponsCarryOurCodeIsSparedOnlyUnderThatRule` (CODE_ON_WEAPONS,
NONE); `HelmControlsClientGroupTest` (CODE_ON_CREW)]

**MECH-GUN-20 — Tracking and shooting are separate switches.** Hold-fire stops the firing and keeps
the target, so a battery watching an approaching ship does not have to forget where it is in order to
stop shooting. Releasing it resumes. `TileWeaponConsole.java:133-150`, `WeaponNetworkState.java:36-45`
[V] [T `WeaponConsoleTest#holdFireStopsTheShootingAndKeepsTheTarget`]

- **MECH-GUN-21 — A gun tracks an ENTITY, not only a point.** A target that moves is followed: the
  aim is recomputed each tick from the entity's body centre, and an entity that dies or logs out simply
  stops being found, which leaves the mount holding its bearing rather than swinging to a remembered
  position. `TileTurret.java:484-489,620-657` [V]
  [T `WeaponClientGroupTest#aGunHoldsFireOnAPlayerCarryingItsCodeAndFiresOnOneWhoIsNot` — the gun follows
  the player it was pointed at]

- **MECH-GUN-22 — Friend-or-foe is a credential the TARGET carries.** *(Only a
  PLAYER can present it — `CodeUtils.entityHasMatchingCode` returns false for anything else,
  `affs/util/CodeUtils.java:43`. The network's code survives a restart on its consoles — MECH-GUN-43.)* An entity presenting the
  installation's access code is a friend for exactly as long as it carries it; nothing keeps a list of
  who is friendly. A gun with no code recognises nobody, deliberately: a battery that shoots nothing is
  indistinguishable from a broken one. The code lives on the NETWORK when there is one, because "whose
  side are we on" is a property of the installation and guns that disagreed would shoot the crew at
  random. `TileTurret.java:658-694,724-731`, `TileWeaponConsole.java:133-160`, `CodeUtils#entityHasMatchingCode` [V]
  [T `WeaponClientGroupTest#aGunHoldsFireOnAPlayerCarryingItsCodeAndFiresOnOneWhoIsNot` (INV-GUN-10),
  falsified: with the check removed the gun is permitted to fire on the code-carrying player]

**MECH-GUN-36 — Commanding a battery is UNGUARDED, and that is the ruling (2026-08-20).** The
console's commands — `assignTarget`, `assignTargetEntity`, `setAccessCode`, `clearTarget`,
`setHoldFire` — take no player and ask nothing; a linker's designation (`onLinkAimed`, MECH-GUN-39)
likewise. Anybody who can
reach the block can point the guns. This is deliberate and matches how nearly every machine in this
game behaves: keeping strangers away from a block is a protection mod's job, and one is already
consulted before any block is TAKEN (`structural-damage` MECH-DMG-33). A bespoke permission layer here
would duplicate that and still lose to a pickaxe.

The turret and its rounds carry no owner or faction. The access code remains a target-side
credential (MECH-GUN-22), used by acquisition and installation authorization; firing does not stamp
that credential onto the round. Commanding a gun remains a local physical operation.
`TileTurret#launch`, `TurretFireControl#fire`, `ShotSpec` [V]

**MECH-GUN-23 — A build DECLARES what it needs delivered.** `GunSpec.getDeclaredInputs()` is never
empty (Forge Energy is the floor), and a part shipped by an addon declares its own. `GAS` is declared
and reserved — nothing consumes it, which is what makes adding the supply later a change to one place
rather than to every gun. `GunInput.java:5-19`, `GunSpec.java:133-139` [V]

**MECH-GUN-24 — Manual control is a MODE, not a second gun.** Under a hand nothing assigns a target,
the mount obeys the bearing it is handed, and firing is an explicit act — through the same `launch`
the automatic path uses, so heat, cooldown, charge, line of fire and friend-or-foe all still apply. A
manned gun that skipped any of them would be strictly better than the same gun on a console, which is
a balance decision nobody made. The seat and the first-person view are a later wave; this is the half
that has to exist for them not to be a rewrite. `TileTurret.java:160-169,395-408,445-454` [V]
[T `TurretStandaloneTest#aGunUnderManualControlIgnoresItsTargetAndFiresOnlyWhenTold`]

**MECH-GUN-25 — Mount telemetry is READ off the guns, never accumulated.** The console counts how
many of its members are on target and how many are saturated by asking them; a second copy on a
different cadence would be a readout that disagrees with the guns it describes. A saturated count
above zero is the console's answer to "why is nothing being hit" — the target is outside somebody's
arc, a fact about the build rather than a fault. `TileWeaponConsole.java:163-197` [V]

**MECH-GUN-26 — An acquired contact is LED; a named one is not.** Given a track, the mount is pointed
at where the target and the round arrive together, solved from the track's velocity and this gun's own
muzzle speed. Aboard a moving hull the shooter's own motion is subtracted first, because the round
inherits it — the lead that matters is relative. A target a human named carries no velocity, so it is
aimed at directly; that is not an oversight but the absence of the measurement.
`TileTurret.java:514-533`, `TurretFireControl.java:135-161` [V]
[T `TurretInterceptTest` — the contract is a ARRIVAL, not a formula: round and target reach the aim
point together]

**MECH-GUN-27 — A poor lock tracks without shooting, and only ever for an ACQUISITION.** A contact
resolved below `fireControlSensorLockQualityToFire` is followed and not fired at, which is the state
that makes illuminating worth its emission. An order a human gave is never vetoed this way: the
sensor's opinion of a target is not authority over a player's. Precedence is console target → gun's
own target → acquisition, with manual control outranking all three.
`TileTurret.java:455-469,608-619` [V]
[T `FireControlSensorTest#aCoolTargetTooFarToHoldByListeningIsHeldByIlluminating`, falsified: with
the gate forced true the battery puts six rounds into a contact held at 0.038 and only that test
reddens]

## Invariants

**INV-GUN-01 — Server only.** The gun's tick returns immediately on a client world; nothing about
firing exists on the client except the drawing of the round.
`TileTurret.java:125-131`, `TurretFireControl.java:192` [V]

**INV-GUN-02 — A spec that is not operable never fires.** "Complete" is decided once, on the sum
(`GunSpec#isOperable`), and both the fire gate and the launch path check it — a bare controller is not
a gun. `GunSpec.java:96-101`, `TileTurret.java:455-462`, `TurretFireControl.java:190-195` [V]
[T `TurretStandaloneTest#anUnbuiltControllerIsNotAGunAndFiresNothing`]

**INV-GUN-03 — A round is paid for before it counts as fired.** Cooldown, heat and energy are only
spent when the substrate accepted the launch; a refused launch (`-1`) leaves the gun exactly as it was.
`TileTurret.java:395-408` [V]

**INV-GUN-04 — A part is a block, not a tile entity.** A hundred-block gun costs a hundred block
lookups and no tile entities, and an addon adds a part by implementing one interface with nothing to
register. `IGunPart.java:6-21`, `BlockGunPart.java:23-38` [V]

**INV-GUN-05 — The mount's bearing survives a save.** Yaw, pitch, the standing command and the drive
state round-trip; a reloaded gun points where it was left.
`TurretMechanism.java:211-229`, `TileTurret.java:1064-1095` [V] (no test).

- **INV-GUN-06** [T][BEH] A gun that has answered to a console holds its fire while its network has no
  console — across a save and a reload of its chunk — and fires again once a console joins; a gun that
  never had a console is a standalone gun and fires as one (MECH-GUN-45). Pinned by
  `WeaponConsoleTest#aGunThatAnsweredToAConsoleHoldsFireUntilAConsoleJoinsAgain`.
- **INV-GUN-07** [T][BEH] A gun in the shipyard that no ship owns (a remnant, C11 PORT-16) runs and counts
  its build, but is never commanded onto a world target and its trigger forms no muzzle: nothing reads
  its shipyard address as a place in the world (MECH-GUN-46). Pinned by
  `TurretStandaloneTest#aGunInTheShipyardThatNoShipOwnsNeitherTurnsNorFires`.
- **INV-GUN-08** [T][BEH] A beam a mirror turned reaches a client near it with its corner in it, and a
  beam nothing turned reaches it with none: what the player is shown is the path the server resolved,
  never a line between its two ends (MECH-GUN-37). `PacketBeamState#of` carries the path point by point
  [V]. Pinned by `WeaponClientGroupTest#aBeamTurnedByAMirrorReachesTheClientWithItsCornerInIt`.
- **INV-GUN-09** [T][BEH] The bearing the server commands a turret reaches a client that tracks it: the
  client's own mount reports itself on target on the SERVER's commanded bearing, and points there
  within the aim tolerance (MECH-GUN-18). `TileTurret#getUpdateTag`, `TurretMechanism#isOnTarget` [V].
  Pinned by `WeaponClientGroupTest#theBearingTheServerCommandsArrivesAtTheClient`.
- **INV-GUN-10** [T][BEH] A gun on target holds fire on a player carrying its installation's access code,
  and fires on the same player once the code he carries does not match (MECH-GUN-22). `TileTurret#canFireNow`
  [V]. Pinned by `WeaponClientGroupTest#aGunHoldsFireOnAPlayerCarryingItsCodeAndFiresOnOneWhoIsNot`.
- **INV-GUN-11** [T][BEH] A press of the console's Hold Fire button on a real client holds the battery
  on the server (MECH-GUN-19). `TileWeaponConsole#onInventoryButtonPressed`, `#useNetworkData` [V].
  Pinned by `WeaponClientGroupTest#theConsolesHoldFireButtonHoldsTheBatteryOnTheServer`.
- **INV-GUN-12** [T][BEH] A console's open screen shows the server's network — its gun count, its hold
  fire and its status — and follows it when it changes (MECH-GUN-38). `TileWeaponConsole#getModules`,
  `#readoutTag`, `ReadoutSync#isUpdateRequired` [V]. Pinned by
  `WeaponClientGroupTest#theConsolesScreenShowsTheServersNetwork`.
- **INV-GUN-13** [T][BEH] A gun whose network's sensor holds a hull too poorly resolved to lock is on
  target and is not permitted to fire: it tracks the hull and puts no round into it (MECH-GUN-47,
  MECH-GUN-27). `TileTurret#isLockedWellEnoughToFire` [V]. Pinned by
  `HullContactGroupTest#aWeaklyHeldHullIsTrackedButNeverFiredOn`.
- **INV-GUN-14** [T][BEH] A gun on an acquired hull points where the hull IS: moved after the sweep that
  published it, the hull is followed by exactly the move, while the contact the sweep published stays
  where it was taken (MECH-GUN-47). `TileTurret#interceptOf` [V]. Pinned by
  `HullContactGroupTest#aGunFollowsAnAcquiredHullWhereItIsNotWhereTheSweepSawIt`.
- **INV-GUN-15** [T][BEH] A gun firing on an acquired hull stops at the trigger, before any sweep has
  screened again, once a device carrying the network's code is put into a transponder aboard that hull
  under the rule `TRANSPONDER` (MECH-GUN-47, MECH-GUN-42). `TileTurret#targetIsFriendly` [V]. Pinned by
  `HullContactGroupTest#aCredentialArrivingAboardStopsTheShootingAtTheTrigger`.
- **INV-GUN-16** [T][BEH] On the ground (`ship` empty in `turret_muzzle`), a charged operable eight-part
  turret gun on a clear corridor (four vertical `gunbarrel` barrels at dy `1..4`, two `gunammofeed` at
  `dx` in `{-1, 1}`, two `guncooling` at `dz` in `{-1, 1}`, so Chebyshev member reach `max(|dx|,|dy|,|dz|)`
  from the controller is `4` per `GunAssembly`) emits a `turret_muzzle` record whose direction
  `(dx, dy, dz)` has unit length within `1e-6`, whose muzzle point `(px, py, pz)` equals the mount block
  centre `(x+0.5, y+0.5, z+0.5)` plus `d * (reach + 1.5)` with `reach = 4` within `1e-9` on each axis,
  and whose inherited motion `(cx, cy, cz)` is `(0, 0, 0)` exactly (`0.0` tolerance), and the gun then
  leaves a round (`turret_fired` after the muzzle mark via `Weapons.awaitFired`); production computes
  this in `TurretFireControl.muzzleOf` with `standoff = reach + 1.5D`
  (`TurretFireControl.java:190-204,239,277-279`, `GunAssembly.java:118-119,183-186`). Pinned by
  `TurretStandaloneTest#onTheGroundAMuzzleSitsOnTheAimRayAtReachPlusOneAndAHalf`.

## Failure modes & edge cases

The shared acquisition now comes from the installation's complete classified picture. Separate
weapon circuits aboard one ship read the same contacts and remembered acts, including a circuit
with no local sensor. Greens are excluded, whites follow the acquisition config, and lock/observed
act precede kinematic threat order. Explicit player targets retain precedence.
`WeaponNetworkState.java:310`, `WeaponNetworkDomain.java:105` [V].

The console's two tolerance fields use percent of full strength; forgiveness uses percent per game
minute, default zero. Enter submits all three values together, and manual reset forgets remembered
acts and knowledge while retaining current measurements. Both new client requests are decoded as
strings/bytes, then validated and applied on the server game thread through the tile's usability
check. The policy is shared with the picture and saved in console orders (C1).
`TileWeaponConsole.java:711`, `TileWeaponConsole.java:674` [V].

**A target a human named is a point (open).** An ACQUIRED contact is led (MECH-GUN-26), but a named
target is a point: nothing measures its velocity, and a gun cannot measure one on its own — which
is what a fire-control sensor is for. Neither path compensates for the round's fall
(see `fire-control-sensor`, the ballistic-drop gap). [A]

**Friend-or-foe screening has one open edge.** Acquisition excludes contacts classified green
(`fire-control-sensor` MECH-FCS-03/04), while live credentials are rechecked at the trigger.
The observer's damage/loss budget can revoke credential protection. A SHIP order is screened by the
installation's hull rule (MECH-GUN-42), so a gun pointed at an allied ship spares it, and an ACQUIRED
hull has its credential measured at the sweep and checked again at the trigger (MECH-GUN-47). A gun pointed at
a POINT on an allied hull (a linker's block click, MECH-GUN-39) still fires — a point carries no ship.
[A]

**MECH-GUN-28 — A shot-up mount walks DOWN a ladder of named states, and the last rung still
fires.** The controller reads its own block's condition every tick and derives a drive state from it:
turning, turning slowly, seized. Seized is not dead — it holds the bearing it stopped at and shoots
down it, which is why the ladder ends in a name and not in a rate of zero. Nothing pushes: the stage
is a fact in the world and one lookup a tick is cheaper than a subscription, so this survives a save,
a chunk reload and a ship reassembly for free, exactly as the stage does. The two rungs' positions
are config; their ORDER is the mechanic. `TileTurret.java:141,221-251`, `TurretDriveState.java:57-64` [V]
[T `TurretDamageDegradesTest`, falsified: with the read removed only that test reddens and all
seven standalone gun tests stay green; `TurretConditionTest`]

**MECH-GUN-28a — Condition never overrules a DECISION.** An explicitly set state — a player's lock, a
probe's kill, whatever later wave adds a power failure — outranks the condition-derived one, and the
condition speaks only for a mount nobody has said anything about. The alternative loses a lock the
first time the gun is scratched and can never give it back after a repair.
`TurretMechanism.java:181-195` [V] [T `TurretConditionTest#aDecisionOutranksCondition`]

**MECH-GUN-29 — A damaged PART gives less of what it gives.** The assembly walk scales each part's
contribution by its own condition, so a battered barrel adds less speed AND tightens the cone less —
the negative contribution scales too, which is the case a plain multiply gets backwards. A part
damaged to nothing still counts as a part: it is bolted on, it is in the way, and it is something to
repair. Read during the walk, so it takes effect on the next re-walk rather than instantly.
`GunAssembly.java:108-119`, `GunSpec.java:214-225` [V] [T `GunPartConditionTest`]

## Relationships

- **projectile-substrate** — the only thing this hands a round to: `ShotSubstrate.launch(world, spec)`.
  The gun decides nothing about the flight and the substrate decides nothing about the gun.
- **subsystem-network** — one domain (`Weapon`) over the shared solver; a gun is a sink. Absence of a
  network is a supported configuration, which is why nothing here treats a null state as an error.
- **fire-control-sensor** — the only thing that ACQUIRES. Its shared picture supplies one eligible contact to each weapons
  network's state; a gun reads it last, after every order a human gave, and refuses to fire on one it
  cannot hold.
- **integration-vs** — the ship-frame port at the muzzle, by ship id.
- **dimension-planets** — the gravity multiplier that becomes the round's declared environment.
- **structural-damage** — read-only, one way: the gun asks `DamageState` how far gone its own blocks
  are. The damage engine knows nothing about guns, and there is no event between them.
- **stellurgytest-probe-catalog** — `/stellurgytest turret read|target|cleartarget|charge|drive`.
