# Transport & Field Machines

Part of [multiblock-machines](./00-overview.md). Files: `TileRailgun.java` (652),
`TileSpaceElevator.java` (427), `TileAreaGravityController.java` (431), `TileBeacon.java` (84).

## Purpose

Machines that move matter, people, or physics between/within dimensions: the railgun (item cargo
across a planetary system), the space elevator (a tethered capsule between a planet and its
station), the area gravity block (a gravity field source, see gravity-field), and the beacon (a rocket
landing marker).

There is no warp core and no station FTL: faster-than-light travel is one mechanic, the
hyperdrive a craft carries (see [hyperdrive](../hyperdrive.md)). `MECH-MBM-26` is retired.

## Key types

| class | role |
|-------|------|
| `TileRailgun` | linked-pair cargo transfer; `ILinkableTile`; fire-status feedback |
| `TileSpaceElevator` | linked-pair tether; summons `EntityElevatorCapsule`; `ILinkableTile` |
| `TileAreaGravityController` | sustains one uniform gravity field over a box, in its own frame (gravity-field); `ISliderBar` |
| `TileBeacon` | registers a beacon location on `DimensionProperties` |

## Mechanics

### MECH-MBM-24 — Railgun cargo transfer
`useEnergy` only draws power (and thus runs) when enabled, redstone-satisfied, and a cargo
transfer succeeds. `attemptCargoTransfer` picks a stack ≥ `minStackTransferSize` from an input
hatch, resolves the linked destination (`ItemLinker` master coords + dim), **loading the dim if it
is registered-but-unloaded**, checks the target is a railgun with room and in the same planetary
system, then moves the stack, spawns an `EntityItemAbducted`, and plays effects. Every outcome is
recorded in a `FireStatus` enum (IDLE/FIRED/NO_TARGET/TARGET_UNAVAILABLE/TARGET_FULL/
DIFFERENT_SYSTEM) synced to the GUI (a failure is never a silent no-op). Required
power scales with distance. Owns its chunk via a `ForgeChunkManager` ticket in `onLoad`. [V]
`TileRailgun.java:200-210,273-329,331-429`.

### MECH-MBM-25 — Space-elevator tether & capsule
Linking two elevators (`onLinkComplete`) validates geostationary orbit
(`isDestinationValid`) and that the tether would not break the station, then records the paired
`DimensionBlockPosition` on both tiles and anchors the station. `summonCapsule` (packet 2) spawns a
single `EntityElevatorCapsule` at the landing pad, killing any existing capsule on either end.
Deconstruction unlinks both ends. Anchoring calls `SpaceStationObject.setIsAnchored` / zeroes
delta-rotation. [V] `TileSpaceElevator.java:80-115,248-381`.

### MECH-MBM-26 — retired
No warp-core machine or `fuelPointsPerDilithium` config exists. See [hyperdrive](../hyperdrive.md).

### MECH-MBM-27 — Area gravity block, a field source
When enabled and its redstone state is satisfied, ramps `currentProgress` toward the slider target
`gravity/100` at ±0.001/tick and sustains ONE gravity field (gravity-field MECH-GRV-01) of
`currentProgress` g over the box of half-side `getRadius()` (= `radius+10`) around the block, reaching full
strength a blend width inside it (a slider of 1–10 blocks, default 2, provisional). Its SHAPE is the
player's choice, cycled by a button: uniform (a pull along every face whose selector is on, summed), toward
the block's centre, away from it, toward the line through the centre along the axis of the first face that
is on, or toward the plane through the centre with that axis as its normal; a shape that needs a direction
and has none sustains nothing. The field stands in the block's own frame — a craft's subspace when the
block is aboard — and is placed in the world's `GravitySources` while the block runs, withdrawn when it
stops, unloads or is broken. It moves no body itself and leaves fall distance alone: bodies feel it
through the gravity application. Fields add (`C25` HYPER-33), so none replaces the dimension's gravity.
When disabled it decays `currentProgress` to 0. [V] `TileAreaGravityController.java`, `update`, `field`.
The first source update resolves this loaded instance's field state, including an inactive answer.
Until then `hasResolvedFieldState` is false: receiving block data does not establish that the
device sustains no field. Readiness belongs to the tile instance, is not saved, and resets when
the tile invalidates or unloads (`TileAreaGravityController.java:108,220,290,361,368`) [V].
Gravity coverage uses it to distinguish incomplete emitter data from known no-field (C30 ENT-7).

### MECH-MBM-28 — Beacon register/unregister
`setMachineEnabled` adds/removes a `HashedBlockPosition` beacon on the local dim's
`DimensionProperties` (`addBeaconLocation`/`removeBeaconLocation`), used by rocket auto-landing.
[V] `TileBeacon.java:62-72`.

## State & persistence

| tile | keys | notes |
|------|------|-------|
| Railgun | `minTfrSize` (int, disk), `redstoneState` (byte, disk), `fireStatus` (byte, network) | packet path also uses `minTransferSize`/`state` transient keys |
| Space elevator | `dstDimId` (int), `dstPos` (int[3]), `tether` (bool) | network-data only; rebuilt into `DimensionBlockPosition` |
| Gravity controller | `gravity` (short), `currGravity` (**float**), `radius` (short), `shape` (byte, `FieldShape` ordinal), `blend` (byte, blocks), `redstoneState` (byte), `BDFstates` (the six face selectors, 0 off / 1 on); packet keys `progress`, `bytes`, `blend`, `shape` | network-data; `currGravity` is the field's magnitude in g |
| Warp core | — | stateless beyond libVulpes base |
| Beacon | — | writes to `DimensionProperties`, not local NBT |

See [C1](../../30-contracts/C1-nbt-persistence.md). `redstoneState` is shared as a key name across
railgun / gravity controller / several infrastructure tiles — same semantic, distinct owners.

## Integration seams

- **Packets** (`PacketMachine`): Railgun 3 fire-fx, 4 min-transfer, 5 redstone. Elevator 2 summon,
  ≥5 button/clear-dest. Gravity 3 sliders (target, radius, blend), 4 side-state, 5 redstone, 6 shape.
- **→ space-stations**: `SpaceStationObject` fuel/anchor/tether; `getSpaceStationFromBlockCoords`.
- **→ dimension-planets**: beacon locations; `DimensionManager.getEffectiveDimId`.
- **→ util-core**: `PlanetaryTravelHelper` (same-system / geostationary checks), `ItemLinker`,
  `DimensionBlockPosition`.
- **→ gravity-field**: the area gravity block places and withdraws its `GravitySource` in the world's
  `GravitySources`.
- **Forge**: railgun `ForgeChunkManager` ticket; `DimensionManager.initDimension` on both railgun
  and elevator destination resolution.
- **Entities**: `EntityItemAbducted`, `EntityElevatorCapsule`.

## Config surface

`spaceDimId` — elevator
station-side branch. Railgun/gravity/beacon have no dedicated flags. The gravity block's blend width
(`FIELD_BLEND_BLOCKS`) is code-level and provisional (`tunable`).

## Invariants

- **INV-MBM-20** [T][BEH] The railgun fires to a linked railgun in the same dimension, drains the
  source and fills the destination, and sets `FireStatus.FIRED`; firing at a registered-but-
  unloaded dim loads it and reports `TARGET_UNAVAILABLE` when no railgun is there, preserving cargo.
  `TileRailgun.java:307-315,331-429`. The direct transfer and destination guards are exercised by
  `RailgunFiringContractTest#railgunFiresCargoToLinkedRailgunInSameDimension`,
  `RailgunFiringContractTest#railgunLoadsRegisteredButUnloadedDestinationDimension` and
  `RailgunFiringContractTest#railgunReportsUnavailableForUnloadableDestination`. The ordinary
  powered entry is pinned by
  `RailgunPoweredUpdateRegressionTest#aFundedOrdinaryUpdateMustDeliverCargoAndPayTheStartupScaledCost`:
  an enabled, linked, funded installation ticking through the real update path pays its
  `usedPowerPerTick` on the server and delivers the cargo.
- **INV-MBM-21** [T][BEH] A failed shot never destroys cargo (cargo preserved on every non-FIRED path).
  `RailgunFiringContractTest.java:95,137,165`. Pinned by `RailgunFiringContractTest#railgunLoadsRegisteredButUnloadedDestinationDimension`, `RailgunFiringContractTest#railgunReportsUnavailableForUnloadableDestination`.
- **INV-MBM-22** [T][BEH] The elevator refuses a same-dimension link and a non-geostationary link, and
  keeps at most one live capsule per line. `TileSpaceElevator.java:308-367,208-227,257-293`.
  Pinned by `ElevatorLinkAndCapsuleAdmissionTest#linkGuardsAndBothSummonDirectionsKeepOneLiveCapsulePerLine`:
  actual callbacks reject both invalid pairings, establish a valid geostationary tether, and leave
  exactly one live capsule after repeated summons from either endpoint. The observation follows
  capsule source identities across both worlds, independently of the controller's search box and cache.
- **INV-MBM-23** — retired. (The block no longer writes a body's state; a fall in its field is weighed by
  the gravity felt, event-handlers MECH-EVT-03.)
- **INV-MBM-25** [T][BEH] The shape the player chose is the shape of the field the block sustains: at a
  point a blend width or more from the box's surface and from the shape's centre, axis or plane, the field
  is the block's magnitude along the chosen face (uniform), toward the block's centre or away from it,
  toward the nearest point of the chosen axis through the centre, or toward the plane through the centre
  normal to it. REGIONS: `uniform`, `toward a point`, `away from a point`, `toward a line`, `toward a plane`.
  Pinned by `GravityFieldSourceTest#theShapeTheBlockIsSetToIsTheShapeOfItsField`.
- **INV-MBM-24** [A] `currGravity` is persisted as a float; it is the field's magnitude, re-derived
  toward an integer `gravity/100` target each running tick, so float drift across save/load is
  self-correcting rather than contract-breaking — assumed, not test-pinned.
  `TileAreaGravityController.java:242-262,452,464`.

## Test coverage

`RailgunMultiblockTest`, `RailgunFiringContractTest` (INV-MBM-20/21),
`RailgunCargoReceiveContractTest`, `RailgunCargoTransitE2ETest`, `SpaceElevatorMultiblockTest`,
`ElevatorCapsuleStateAndNbtTest`, `ElevatorCapsuleRideE2ETest`,
`AreaGravityControllerMultiblockTest`, `GravityFieldSourceTest` (the field it sustains, gravity-field INV-GRV-04),
`BeaconMultiblockTest`, `BeaconEnableCycleTest`.

## Failure modes & edge cases

- **SpaceElevator deconstruct NPE.** `deconstructMultiBlock:103` dereferences
  `dimBlockPos.dimid` with no null guard, but `dimBlockPos` is null for an elevator that was never
  tether-linked (initialized null in the constructor, only set on link). Breaking an unlinked
  elevator multiblock NPEs in `deconstructMultiBlock`, which can abort the teardown.
- Debug `System.out.println("client should not call setRunning")` remains in the laser drill hot
  path (cross-referenced from [orbital-laser-drill](./orbital-laser-drill.md)); the railgun/elevator
  are clean of stray prints.
