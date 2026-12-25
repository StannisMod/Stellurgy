---
id: C24
covers: what a celestial object IS, and what the place around it offers — classification as composition, environment as a derived query
confidence: MIXED — the classification axes (BODY-1..BODY-10) are RULED DESIGN-STAGE 2026-09-02 and unwritten; the environment query, its first site predicates, the one gravity law and the tail's stochastic event schedule are BUILT and pinned (see the status table)
owner-subsystem: universe (StellarBody, GalaxyGenConfig, DimensionProperties) + a new environment layer
see-also: [C21 (atmosphere — the same "one model, predicates over it" shape, and its EXTENT clause), C14 (which sky a world draws), C15 (cell address vs position), C19 (reference frames)]
---

# C24 — A celestial body and its environment, clauses BODY-1..BODY-22

Ratified 2026-09-02: the composition axes, and the environment as a query returning one bundle, with
the descriptor rules below.

**Why this is a contract and not a subsystem doc.** A subsystem doc describes **built** mechanics, with
`file:line` and `[V]/[T]/[A]`, and is updated in the commit that changes the code. None of this is built.
The design lives here before implementation — the shape **C21** uses.

## What is wrong today, measured

- `GalaxyGenConfig.StarType` is a **weighted generation archetype** — `(temperature, minSize, maxSize,
  weight)` — **consumed at draw time and discarded** (`GalaxyGenConfig.java`).
- `StellarBody` keeps `mass`, `size`, `temperature`, `orbitalDistance`, `baseTheta`, `planets`, `subStars`,
  `parentStar`, `maxRetinueBodies`, position — **and `isBlackHole`, a boolean**. No spectral class, no
  luminosity class, no evolutionary state, no peculiarity, no compact-object state.
- There is **no environment layer** at all; a design of three nested spheres around a star (unbuilt)
  is the nearest thing.

So the physical core is already right — mass, size, temperature, and derivations that read them — and the
layers **above** and **below** it are missing.

## The classification — a composition, not a type

- **BODY-1** `[PLANNED]` A celestial object's identity is a **composition over independent axes**, never a single
  type. The axes are: physical family · spectral classification · luminosity class · evolutionary state ·
  peculiarities · compact-object state · system relation · variability. No axis is inferable from another.
- **BODY-2** `[PLANNED]` **Exactly one axis is a closed enum: the physical family** — prestellar core, protostar,
  pre-main-sequence, hydrogen-burning, stripped-helium, brown dwarf, white dwarf, neutron star, black hole.
  Every other axis is open and data-declared.
- **BODY-3** `[PLANNED]` **Peculiarities, compact-object state and variability are SETS.** Nature is not exclusive
  here, and the invariant that falsifies any enum-shaped regression is that **a pulsar may also be a
  magnetar**.
- **BODY-4** `[PLANNED]` **A spectral class never determines a physical family.** `L` spans very-low-mass stars
  and brown dwarfs; `M` overlaps hot brown dwarfs. Reading a family off a letter is a violation.
- **BODY-5** `[PLANNED]` **System relation lives on the SYSTEM, not on a star.** Multiplicity, mass transfer,
  Roche-lobe overflow, accretion discs and the interacting families (CV, nova, LMXB, HMXB, microquasar) are
  properties of a relation between bodies.
- **BODY-6** `[PLANNED]` **A black hole is a compact object, not a star** — it sits in the family axis, and
  nothing may read a boolean beside a star to find one.
- **BODY-7** `[PLANNED][BEH]` **Speculative objects are not generated.** Black dwarf, quark/strange star, boson star,
  gravastar, wormhole, quasi-star may exist as addon extension points and never as normal generated classes.

## What classification is FOR — and what it is not

- **BODY-8** `[PLANNED]` **No mechanic reads a classification axis.** Axes serve generation, catalogue, UI, lore,
  render, discovery, data authoring, population constraints and default parameter distributions. Mechanics
  read **physical parameters** and **the local environment**.
- **BODY-9** `[PLANNED]` **A kind carries its relations.** A family knows how to light its system; no derivation
  site may ask what kind it has. `isBlackHole`'s disappearance is structural, not a rename.
- **BODY-10** `[PLANNED]` **Classification SEEDS parameters and is then not consulted again.** Generation draws
  from the axes; everything downstream reads the parameters the draw produced.

## The environment — a query, not a store

- **BODY-11** `[PLANNED]` The local environment is a **query**: `sample(position, time)` returns **one bundle** —
  gravity/tidal, magnetic field, plasma, radiation, rotation/accretion. Not one call per family.
- **BODY-12** `[PLANNED]` **Nothing is voxelised.** Fields are analytic or parametric, transients are sparse
  events, derived state is cached. No grid over space, no MHD solver, no per-tick integration of a field
  nobody is reading.
- **BODY-13** `[PLANNED]` **The environment has ONE representation.** Nothing else may store a second answer to a
  question the sample can answer — the clause `C21`'s `CON-C21-01` exists for, applied one layer out.
  A stellar-geometry model (nested spheres around a star) is an **instance** of this query, never a
  parallel model.

## Descriptors and site predicates (§18)

- **BODY-14** `[PLANNED]` **A descriptor is DERIVED** from the sample or from the body's own parameters, and is
  **never stored**. Time statistics — field variability, reconnection activity — are **parameters of the
  body's model**, not accumulated history.
- **BODY-15** `[PARTIAL — the first two site predicates are written]` **A site is a CONJUNCTION over descriptor ranges**, never a body type. A type test is a
  proxy for a conjunction nobody wrote down, and it fails the moment another object reproduces the
  conditions. The consequence is required, not incidental: **a predicate must be able to find a site nobody
  authored.** The saddle and magnetotail predicates (`SaddlePredicate`, `MagnetotailPredicate`, MECH-ENV-13/14)
  hold the shape: conjunctions over one sample, time-dependent, finding unauthored sites; the descriptor
  vocabulary BODY-18's set names is what later predicates draw from.
- **BODY-16** `[PARTIAL — held by the first two predicates]` **A predicate is evaluated against TRUTH for a mechanic and against KNOWLEDGE for a
  readout.** One predicate, two inputs; never two predicate sets. A UI may not read the true environment.
  The predicates take the sample and only the sample (`EnvironmentSampler` is the law layer's only view of
  a world), so the shape is held by construction and pinned (INV-ENV-09).
- **BODY-17** `[PLANNED]` **A measured QUANTITY and a derived DESCRIPTOR are different vocabularies and never
  merge.** A quantity is what an instrument reads and what a carrier holds (`DataStorage.DataType`, extended —
  one vocabulary, no second scanner); a descriptor is computed from the sample or from the
  body's parameters and is never stored (BODY-14). **Anything derivable from two quantities is a descriptor**
  — surface gravity, bulk density, and a thermal *excess*, which is a residual against a prediction and
  therefore an anomaly rather than a reading. The test: delete the instrument that would read it; if no
  information is lost, it was a descriptor wearing a quantity's name.
- **BODY-18** `[PLANNED]` **The first descriptor set, ratified with units.** Twelve, from the original shield/field brief's
  §18. The set is **open** — unlike BODY-2's closed family axis, a later descriptor extends it, and a
  descriptor's absence from this list is not a claim that nature lacks it.

  | descriptor | unit |
  |---|---|
  | tidal gradient | s⁻² |
  | magnetic field | T |
  | field variability | dimensionless (relative deviation over the body's characteristic time) |
  | plasma density | cm⁻³ |
  | plasma flow | km/s |
  | radiation flux | W/m² |
  | compactness | dimensionless, `GM/(rc²)` |
  | rotation rate | Hz |
  | frame-dragging strength | dimensionless spin `a* = cJ/(GM²)`, 0..1 |
  | accretion state | dimensionless Eddington ratio `L/L_Edd` |
  | stellar-wind power | M☉/yr (mass-loss rate; a power in W is derived from it) |
  | reconnection activity | dimensionless reconnection rate (fraction of the Alfvén speed) |

  **Units are ratified here; VALUES are not.** Each
  shipped number is a reading stated in its own unit, defaulted into a tunable, with its derivation
  attached — and a number stated in cells, ticks or blocks instead of a physical unit is the failure
  this rule prevents.
- **BODY-19** `[T]` **A body's own gravity is one law, and every consumer reads it.**
  {@code |g|(r) = surface × min(1, (R/r)²)} — the surface value in standard gravities held flat at
  and below the surface, GM/r² above it — computed in ONE place, the environment descriptor layer
  (`PointMassGravity`), and read by every consumer of a body's own pull: the entity mixin's
  dimension baseline, the space cells' loose bodies, the ships' physics and the rocket ascent.
  At Earth's own orbit line the law reads 0.969 g — there is no parking in the atmosphere. A body
  that is not a sphere (a belt, a POI) defines no law: the cell it frames is weightless by absence,
  and the law refuses to construct for one. A dimension that states a gravity without a radius
  keeps that value flat — a device's own gravity, not a body's. Pinned by
  `PointMassGravityTest#theSurfaceValueIsHeldFlatAtAndBelowTheSurface`,
  `PointMassGravityTest#gravityAboveTheSurfaceFallsAsTheInverseSquareOfDistance`,
  `PointMassGravityTest#atEarthsOwnLineACraftStillWeighsMostOfItsSurfaceWeight`,
  `PointMassGravityTest#aBodyThatIsNotASphereDefinesNoLaw` — MECH-ENV-20 carries the subsystem
  side of the same law.
- **BODY-20 [SYS][T] The tail's event rate is a two-point power law of its length** Expected
  events per physical second for a tail of coherent length `L` metres is `rate(L) = scale · L^e`,
  fitted through two measured recurrence anchors: 4.8 events/day (mean interval five hours) at
  Earth's `L = 100 R⊕` and 1/3 event/day (mean interval three days) at the Jupiter-like
  `L = 9000 · 11.2 R⊕`; a body's derived tail takes its rate from its own `L` through
  `MagnetotailDerivation.deriveForBody`, and no body type is consulted. Non-positive `L` throws
  `IllegalArgumentException`. `PlanetEnvironmentLawsTest#tailEventRateFollowsTheTwoLengthAnchors`
  FOR: BODY-14's statistics-as-parameters rule — the rate is a parameter of the body's tail model,
  never accumulated history.
- **BODY-21 [SYS][T] The event schedule is a stateless exact Poisson process on the environment
  clock** Time is partitioned into quanta of `Q = durationTicks` environment ticks; each quantum
  `q` draws an exact Poisson count of mean `mu = rate · Q · secondsPerTick` from
  domain-separated uniforms of `(seed, q)` alone and places its events inside its own quantum, so
  the starts in `[a, b)` and `[b, c)` partition the starts in `[a, c)` exactly for every slicing
  (including negative ticks and boundary-aligned cuts), a save/reload or restart evaluates the
  identical function — an event is never rerolled — a zero-rate tail has no events at every tick
  with no special case in the schedule, and per-quantum counts follow the Poisson mean and
  variance in both the small-`mu` and the large-`mu` draw path. One local sample's work is
  bounded: at most two adjacent quanta can start an event reaching one tick.
  `PlanetEnvironmentLawsTest#tailEventSchedulePartitionsExactlyAndSurvivesReload`,
  `PlanetEnvironmentLawsTest#tailEventCountsFollowPoissonMeanAndVariance`
  FOR: BODY-12's nothing-voxelised rule — transients are sparse events evaluated as a pure query
  of `(seed, tick)`, never a per-tick integration.
- **BODY-22 [SYS][T] An event modulates the local profile without moving the structure** While an
  event is live the tail's local sample carries the envelope `w = sin²(π·phase)` per live event,
  combined as `1 − Π(1 − w_i)` in canonical order: the sheet's effective half-thickness is
  `δ · (1 − 0.5·w)`, the lobe amplitude is `lobeFieldT · (1 + fieldVariability · w)` and the
  sheet flow is `sheetFlowKmPerS · (1 + 2·w)`, each through the same `sech²(z/δ_eff)` Harris
  profile as the quiet tail; the structural scales every point reports (`L`, `tau`, `delta`,
  `fieldVariability`) are what the tail IS and never move with the envelope; an event is live at
  its start tick while its envelope there is zero; and a zero-rate tail is bit-identical to a
  quiet tick of the same geometry.
  `PlanetEnvironmentLawsTest#tailEnvelopeModulatesLocalProfileWithoutMovingStructuralScales`
  FOR: BODY-14's derived-never-stored rule — the envelope is evaluated at the asked tick from the
  schedule's pure function, never stored or accumulated.

## Status — ratified DESIGN-STAGE 2026-09-02

**This contract is the authority; the code is a snapshot of how much of it has been written**
(00-methodology, status rows). The classification axes are unwritten, so their rows measure
distance; the environment rows report built and pinned law. What matters is
which rows the CURRENT code answers differently, since those are the shapes a half-implementation would
re-create:

| clause | state today |
|---|---|
| BODY-1..7 | **not written** — there is no classification layer at all; the archetype is discarded at generation |
| BODY-6, BODY-9 | **not written, and today's code answers differently**: `isBlackHole` is a boolean on `StellarBody` read at many call sites, and the light derivation reads it (`lightMultiplier *= 0.25`, with a comment admitting it is a substitute). Those call sites are the size of the rewrite, not a count of breaches |
| BODY-8, BODY-10 | **held by accident** — mechanics read mass/size/temperature because nothing else exists to read. The clause must survive the arrival of axes |
| BODY-11..13 | **the query is written for the first providers**: `PlanetEnvironment#sample` returns one bundle — field (dipole and tail together), trapped dose, gravity and the tail's plasma — all analytic, nothing voxelised, the one representation; `MagnetosphereDerivation`, `MagnetotailDerivation` and `SatelliteLife#bodyEnvironment` are its only construction sites |
| BODY-14, BODY-17, BODY-18 | **not written** — no descriptor vocabulary exists yet; the predicates below read the sample's members directly |
| BODY-15, BODY-16 | **the shape is written and pinned for the first two site predicates** — `SaddlePredicate` and `MagnetotailPredicate` (MECH-ENV-13/14, C33's DIFF-2/3): conjunctions over one sample, time-dependent, finding unauthored sites, one predicate answering truth and knowledge by the members each reports. More predicates extend the set; the descriptor vocabulary they will draw from is BODY-18's, still unwritten |
| BODY-19 | **written and pinned** — `PointMassGravity` is the one law, read through `DimensionProperties#gravityMultiplierAtAltitude` on the dimension side and captured per space cell on the cells side |
| BODY-20..22 | **written and pinned** — the tail's event rate law (`MagnetotailDerivation#eventRatePerSecond`, taken by `deriveForBody`), its stateless exact Poisson schedule (`TailEventModel`) and the envelope's local modulation with unmoved structural scales (`Magnetotail#at`) are built and pinned by `PlanetEnvironmentLawsTest` |

**The shape this contract shares with `C21`**: C21 states what an atmosphere's EXTENT is (the holder's), so
a reader cannot fill the silence with an assumption. BODY-11 states the query's shape and BODY-13 its
uniqueness for the same reason.