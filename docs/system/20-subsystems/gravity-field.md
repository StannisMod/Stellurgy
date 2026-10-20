---
id: gravity-field
owns: [gravity/]
entrypoints: [GravityField#resultant, GravitySources#of, GravityResolution#fieldOnBody]
depends-on: [integration-vs, util-core]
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
frame each is read; the field sum at a body, on the axes of the frame its update runs in.
**Does NOT own:** applying it to a body — `util/GravityHandler` (util-core, space-nav) adds it beside the
dimension's gravity; the deck that holds a body and owns its frame (integration-vs, `DeckFrameTick`); what a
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
  world is read where it is. A source in a subspace no craft claims emits nothing — nothing aboard a craft
  acts until the craft is named. `[V]` `GravitySources.java:32-39`, `GravityResolution.java:29-63`,
  `TileAreaGravityController.java:263-274,353-363`.
- **MECH-GRV-04 — the field at a body.** Asked once per body per tick by the gravity application: the
  field sum at the middle of the body's box, on the axes of the frame its update is running in — the deck's
  while a deck runs it there, the world's otherwise. `[V]` `GravityResolution.java:71-98`, consumed at
  `GravityHandler.java:92-99`. For a body a deck holds it is `g_field` of C8 CREW-C5: with
  `shipGravityByDefault` off the deck adds `g_world − a_ship` beside it and takes its own one g back
  (`GravityHandler.java:107-120`); the field share itself lands one damping step early on a living body
  (the deck's term does not), so it is not quite vanilla's pull for that many g: 2 % strong vertically, 1.83×
  sideways on the ground — a known defect, not yet corrected. `[V]` `GravityHandler.java:197`.

## Invariants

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

## Failure modes & edge cases

- A body's frame does not rotate yet: a field that is not parallel to the frame's −Y pushes the body along
  the frame's axes (a sideways field slides a body standing on a floor) rather than turning its "down".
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
