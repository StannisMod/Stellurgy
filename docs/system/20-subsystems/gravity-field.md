---
id: gravity-field
owns: [gravity/]
entrypoints: [GravityField#resultant, GravitySources#of, GravityResolution#fieldOnBody]
depends-on: [integration-vs, util-core, multiblock-machines]
depended-by: [util-core, multiblock-machines, event-handlers]
contracts: [C25, C30]
confidence: high
---

# Gravity fields

## Purpose

Every artificial gravity source is a FIELD: a vector force per unit of a body's own pull, over a region,
fading to nothing across the region's edge. The body force at a point is the coverage-weighted vector sum
of every field there (`C25` HYPER-33), and one resolution hands that sum to whatever applies gravity to the
body (`C30` ENT-7) — so a body passes between regions of different gravity smoothly, in magnitude and in
direction.

## Responsibility boundary

**Owns:** the field model (shapes, coverage, the resultant); which sources stand in a world and in which
frame each is read; the field sum at a body, on the axes of the frame its update runs in; rigid
host-relative body-frame geometry and transport toward the resultant; the WORLD non-player
frame consumer and its contact response.
**Does NOT own:** the deck that holds a craft's body and owns its host frame
(integration-vs, `DeckFrameTick`); the native gravity-hook entry and dimension baseline supplied by
`util/GravityHandler` (util-core, space-nav); what a
source costs to run or how it is configured (the emitter's own subsystem: the area gravity block is
multiblock-machines MECH-MBM-27).

## Key types

| type | role |
|------|------|
| `GravitySource` | one field, immutable: shape, magnitude in g, box region, blend width; its coverage and its force at a point of its own frame |
| `GravityField` | the resultant of a set of sources at a point |
| `GravitySources` | a world's sources, keyed by the emitter's block in its own frame (world or a craft's subspace); a `WorldRuntime` part |
| `GravityResolution` | the field sum at a world point, each source read in its frame; and at a body, on the axes its update runs in |
| `BodyPull` | how far one g moves a body of a class in a tick — vanilla's own pull for that class |

## Mechanics

- **MECH-GRV-01 — a source.** A source has a SHAPE — uniform (one vector everywhere), radial (toward a
  centre, away for a negative magnitude), toward a line, toward a plane — a magnitude in g (multiples of
  the pull a body's class feels in 1 g), a box REGION and a BLEND width. Its coverage is 1 at least one
  blend width inside the box and falls to 0 at the box's surface; its force is the shape's, at full
  magnitude beyond one blend width from the shape's centre, axis or plane and falling linearly to 0 there.
  `[V]` `GravitySource.java:100-143`.
- **MECH-GRV-02 — the resultant.** The field at a point is Σ coverageᵢ·forceᵢ over every source. `[V]`
  `GravityField.java:15-24`.
- **MECH-GRV-03 — sources stand in their frames.** An emitter registers its source under its own block
  while it runs and withdraws it when it stops, unloads or is broken. A source whose block is in a craft's
  subspace is read at the subspace image of the point and its force is rotated out to the world; one in the
  world is read where it is. A source whose craft identity or pose is unavailable is marked unresolved
  in the structured sample. The legacy vector view returns only known contributions and reports this
  degradation once per source/world; its zero is not proof that no field acts. `[V]`
  `GravitySources.java:32-39`, `GravityResolution.java:34-94`,
  `TileAreaGravityController.java:264-275,354-364`.
- **MECH-GRV-04 — the field at a body.** Asked once per body per tick by the gravity application: the
  field sum at the middle of the body's oriented box, on the axes its update is running in. The
  WORLD consumer in `WorldBodyFrameTick` prepares one sample, activates body axes only at the
  actual native gravity hook, and reuses the sample when declining WORLD ownership. Its living
  consumer applies the resultant at vanilla's travel gravity phase; `BodyFrameMove` runs a private
  body-coordinate collision solve and restores WORLD coordinates before callbacks/registration.
  `BodyFrameContacts` provides vector contact, tangent velocity and step clearance. Land damping
  captures the actual native normal multiplier and tangent coefficient, then applies them on
  the contact normal/tangent instead of the body's unrelated X/Z and Y. Supporting contact is
  published before native fall/walking callbacks, including upstream motion with positive body Y.
  Its current
  rotation escape is verified for shallow turns on existing support; full inversion and constrained
  rotation paths remain unverified. Coverage at the feet and force at the box middle
  come from the same loaded-registry read, with one pose per craft and explicit WORLD/CRAFT source keys.
  This does not yet select a generalised body host. `[V]` `GravityResolution.java:153-188`, consumed at
  `GravityHandler.java:92-99`. For a body a deck holds it is `g_field` of C8 CREW-C5: with
  `shipGravityByDefault` off the deck adds `g_world − a_ship` beside it and takes its own one g back
  (`GravityHandler.java:107-120`); the field share itself lands one damping step early on a living body
  (the deck's term does not), so it is not quite vanilla's pull for that many g: 2 % strong vertically, 1.83×
  sideways on the ground — a known defect, not yet corrected. `[V]` `GravityHandler.java:197`.

## Invariants

`GravityResolution.craftFieldCoverage` answers coverage separately from force summation. It unions
explicit emitters on the named craft with the built-in source when the caller requests it. The
built-in region uses C8 CREW-C17's radius-2 distance to occupied block cells in that craft's frame,
read through `VSIntegration.shipBlocksWithinDistance`. The query reads only loaded chunks of the
craft's actual claim; it does not substitute a whole bounding box or generate chunks. Positive
coverage can be known from one present source. Negative coverage requires the data to rule out
unseen sources, including chunks that may still contain an emitter. It also needs every loaded
gravity controller to have resolved its first active-or-inactive source state: loaded block data
alone cannot establish absence before that update. The integration returns a complete tile snapshot
only when all claimed chunks are loaded (`VSBridge.java:1927-1929`); controllers report first-source
readiness from their own update (`TileAreaGravityController.java:221,291`). Unknown is an empty Optional,
reported once per craft/world by world-owned diagnostic state, never disguised as known no-field.
Deck admission stands down on unknown; a pending restore keeps waiting within its original bound.
This query does not select the host or change the coverage-weighted force sum. Retiring the deck's
other geometric gates and reconciling hull/terrain semantics remain separate unfinished work.

- **INV-GRV-01 [T][SYS] Coverage is a smooth partition across the edge.** For every point, a source's
  coverage is in [0, 1]; it is exactly 1 wherever the point lies at least one blend width inside the
  region, exactly 0 on and outside the region's surface, and it changes by no more than 2/b per block
  moved (b the blend width) — the transition is spread across the blend, never concentrated into a step.
  FOR: `C25` HYPER-33 (*each weighted by its coverage — 1 deep inside its region, falling smoothly to 0
  across its edge*). REGIONS: `deep inside`, `inside the blend`, `on the surface`, `outside`.
  Pinned by `GravityFieldLawsTest#coverageIsOneDeepInsideZeroOutsideAndNeverSteep`.
- **INV-GRV-02 [T][SYS] A source's force is its shape's, with no singularity.** Uniform: the stated vector
  everywhere. Radial: magnitude m toward the centre (away for m < 0). Line: m toward the nearest point of
  the axis. Plane: m toward the plane along its normal. Each at full |m| beyond one blend width from its
  centre, axis or plane, and falling linearly to 0 at it inside that width (its CORE); nowhere does the
  force change by more than |m|/b per block. FOR: `C25` HYPER-33 (*uniform in any direction, radial,
  toward a line, toward a plane*; a body passes smoothly in magnitude and in direction). REGIONS:
  `uniform`, `radial`, `line`, `plane`, `inside the core`.
  Pinned by `GravityFieldLawsTest#eachShapePullsWhereItNamesAtItsMagnitude`.
- **INV-GRV-03 [T][SYS] The resultant is the coverage-weighted vector sum, and it never jumps.** Deep
  inside one source alone the resultant is that source's force; outside every region it is zero; it does
  not depend on the order the sources are listed in; and between any two points it changes by no more
  than Σ 3·|mᵢ|/bᵢ per block (INV-GRV-01's slope times each force, plus INV-GRV-02's) — two overlapping
  regions of opposite direction included. FOR: `C25` HYPER-33 (*forces add … so a body passes smoothly
  between regions of different gravity, in magnitude and in direction*). REGIONS: `no source`,
  `one source`, `two overlapping in opposite directions`, `across an edge`, `outside every region`.
  Pinned by `GravityFieldLawsTest#theResultantIsTheWeightedSumAndNeverJumps`.
- **INV-GRV-04 [T][BEH] A source acts where it stands, in its own frame.** A world source moves a body no
  deck holds along the source's own direction, at the body's class pull per g, and only inside its
  region; a source on a craft moves a body that craft's deck holds along the craft's axes. The behaviour
  `C30` ENT-7 rules (*every gravity source — the craft's own device, an area gravity block on the craft or
  in the world — is a FIELD in one resolution*); a world source reaching a body a deck holds moves it along
  the world direction as the deck's axes see it. REGIONS: `world source, world body`, `craft source, held body`,
  `world source, held body`.
  Pinned by `GravityFieldSourceTest#aWorldFieldPushesAFreeBodyAlongItsDirectionOnlyInsideIt` (world source,
  world body), `GravityFieldSourceTest#aFieldAboardPushesAHeldBodyAlongTheDeck` (craft source, held body),
  `GravityFieldSourceTest#aWorldFieldReachesAHeldBodyOnTheDecksAxes` (world source, held body).

- **INV-GRV-05 [T][SYS] A body's pull per g is the one vanilla gives its class.** A field of m g, and a
  dimension of m g, move a body by m times the acceleration vanilla's own update gives that body's class in
  one g — an item, a cart, a boat, a falling block and primed TNT 0.04F; an arrow 0.05F; a throwable its own
  `getGravityVelocity` (0.03F, a splash potion 0.05F, a bottle o' enchanting 0.07F); an experience orb 0.03F;
  a fishing hook 0.03; llama spit 0.06F — and a class vanilla gives no gravity (a fireball, a firework, an
  eye of ender) is not scaled. Not yet: a living body is scaled by 0.0755, under vanilla's 0.08. FOR: `C25`
  HYPER-33 (*the field acts on every particle of a body at once*: in a field of m g every body falls as it
  would in m g). REGIONS: `cargo`, `arrow`, `throwable`, `heavy throwable`, `experience orb`, `fishing hook`,
  `llama spit`, `weightless`. Pinned by `GravityFieldLawsTest#everyBodyIsPulledAsVanillaPullsItsClass`.
  `[V]` `BodyPull.java:32-54`, applied through `GravityHandler.java:148-155`.

- **INV-GRV-06 [T][SYS] A body frame is rigid and follows the nonzero resultant.** Its point
  mapping uses explicit body and host anchors in blocks; its direction mapping has no translation.
  The inverse preserves points, lengths and handedness. Transport aligns body -Y with the resultant
  using the shortest rotation from the previous up, without extra twist; at an exact antipode the
  previous body-right axis fixes the otherwise ambiguous half-turn. Zero resultant retains the
  previous orientation, since it supplies no down. Magnitude alone cannot change orientation.
  Nonfinite data and a zero quaternion are refused rather than replaced by identity. Unit-direction
  error is at most 1e-12; point round-trip error is at most 32 ulps of the largest participating
  coordinate (or 1e-12 blocks near zero). FOR: C8 CREW-C17's field-owned body frame and C25 HYPER-33's
  smooth resultant. REGIONS: `unchanged down`, `oblique down`, `antipodal down`, `zero resultant`,
  `translated anchors`, `extreme finite magnitude`, `invalid input`.
  Pinned by `GravityFieldLawsTest#aBodyFrameIsRigidAndTransportsItsDownAlongTheResultant`.
- **INV-GRV-07 [T][SYS] A mapped obstacle keeps its geometry.** A host-axis-aligned block becomes
  an oriented box in body coordinates, with the same faces and swept contact, rather than the
  enclosing AABB as its collision shape. The broad-phase host bounds include every corner of a
  body-space query. At right-angle frames the resulting move agrees with vanilla's axis-aligned
  move within OrientedBox.CONTACT plus INV-GRV-06's coordinate-rounding bound. FOR: C8 CREW-C17's
  required world collision in the body's frame.
  REGIONS: `identity frame`, `quarter-turn frame`, `oblique frame`, `translated frame`, `broad phase`.
  Pinned by `GravityFieldJointsTest#aBodyFramesObstaclesKeepTheirFacesAndSweptContact`.

`BodyFrame` supplies the host-relative geometry independently of a ship identity. The craft
collision path now obtains one immutable pose snapshot and uses this same geometry for its world
query and obstacles. Resultant transport exists in the kernel; runtime world-host ownership,
rotated world-body updates, look/camera and wire integration remain unfinished.

- **INV-GRV-08 [T][SYS] Coverage and force share one source read with explicit hosts.** A body's
  field sample reports positive coverage at its feet separately from force at the middle of its
  box. Every registered explicit source contributes on WORLD axes and retains its WORLD or CRAFT
  source identity. One craft pose maps both points and its force within that read. An unavailable
  craft identity or pose makes the sample incomplete; the known contributions remain available,
  but neither a complete zero nor loss of an eligible prior host follows from them. Completeness
  concerns the loaded source registry, not all world chunks. Environmental gravity, host
  acceleration and the implicit built-in source are separate terms. A prepared WORLD read is reused
  by ordinary WORLD gravity when that native update declines field hold; it does not evaluate the
  same update twice on that handoff. FOR: C25 HYPER-33's sum and
  C8 CREW-C17 / C31 HOLD-1's distinction between coverage and host choice.
  REGIONS: `mixed source hosts`, `feet and force point differ`, `unavailable source pose`,
  `unavailable source identity`, `recovery`, `WORLD fallback reuse`.
  Implementation: `GravityResolution.java:34-94,174-188`, `GravityFieldSample.java:13-77`.
  Pinned by `GravityFieldSourceTest#oneBodyReadKeepsSourceHostsCoverageAndForceTogether`; the native
  tier is needed for the loaded registry and actual craft-pose handoff, beyond the pure field/frame laws.

- **INV-GRV-09 [A][SYS] A body-relative move preserves host coordinates at callbacks.** A move
  solves displacement, step and contact in body coordinates against host geometry transformed
  into that frame. Its block callbacks see the resolved host position and host bounds; Forge chunk
  registration sees WORLD coordinates. Ordinary block coordinates retain their meaning. A frame
  change on existing support resolves any introduced shape overlap before normal movement; a
  blocking contact removes the inward normal component, preserving an unobstructed tangent.
  Step assist must not gain tangent distance by leaving and returning to the same continuous
  support plane; an actual higher supporting face remains a valid step.
  A blocking supporting face remains ground when the requested body-Y velocity is positive:
  support is a contact whose outward normal has a positive component along body up, rather
  than a test of that velocity's sign alone.
  Contact damping uses the native tangent multiplier on the contact tangent and the native
  normal multiplier along its normal; changing the body axes cannot turn tangent momentum
  into motion away from that support.
  Fall, landing, walking and slipperiness use the actual supporting block and its host cell.
  A probe along body down is not evidence of that block when an oblique corner touches elsewhere;
  a collision shape extending beyond its cell still belongs to the block that supplied it.
  Position differences used for
  walking and fall distance remain body-relative. The move restores its scope even when a callback
  throws. FOR: C8 CREW-C17's generalised frame and C30 ENT-2's single movement resolution.
  REGIONS: `identity`, `quarter turn`, `oblique`, `frame change on support`, `tangent contact`, `continuous support`, `upstream support`, `contact damping`,
  `block callback`, `support block`, `chunk registration`, `exception`.

- **INV-GRV-10 [A][SYS] A WORLD body spends its effective gravity once at the native phase.**
  The dimension's gravity, an explicit per-body override when present, and the registered explicit
  fields form one resultant on WORLD axes. Kinematics spends that vector on body axes at the
  body's own gravity phase; it does not also add a head-of-update correction. A zero resultant
  adds no gravity velocity and supplies no new down. FOR: C25 HYPER-33's sum, C30 ENT-7's one
  gravity writer and C8 CREW-C17's resultant-oriented body.
  REGIONS: `world baseline`, `field resultant`, `zero resultant`, `native phase`, `body axes`.

## Failure modes & edge cases

- WORLD non-player body updates now have a native frame consumer at their gravity hook, with
  quarter-turn wall contact and zero-resultant retention verified in `GravityFieldSourceTest`.
  Shallow existing-support rotation and oblique sliding have native evidence; full inversions,
  constrained rotations remain unfinished. Ordinary land damping and upstream ground publication
  have native evidence; fluid/Elytra damping and WORLD client/player behaviour remain unverified.
  Player input/look/wire and
  the generalised craft-relative body frame are not implemented by that WORLD consumer.
- A source is read at the middle of the body's box, so a body straddling an edge feels its mean coverage
  there, not an integral over its volume.
- Zero resultant (equal opposite fields): the body floats, with no locomotion of its own.

## Integration seams

`WorldRuntime` part (`GravitySources`, per world, both sides, not persisted — the emitter re-registers on
load). Frame mapping through `VSIntegration` (`registeredShipIdManagingBlock`, `toShipFrameFor`,
`toWorldFrameFor`, the two rotations). Consumers: `GravityHandler.apply` (the per-tick acceleration) and
`PlanetEventHandler.fallEvent` (the fall weighed by the same resolution), both through `GravityHandler`.

## Test coverage

INV-GRV-01..03, 05 → `test/unit/GravityFieldLawsTest`. INV-GRV-04 → `test/server/GravityFieldSourceTest`.
