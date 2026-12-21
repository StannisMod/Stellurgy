---
id: environment
owns: [environment/]
entrypoints: [PlanetEnvironment#sample, PlanetEnvironment#accruedDose, MagnetosphereDerivation#derive, MagnetotailDerivation#derive]
depends-on: [util-core]
depended-by: [satellite]
contracts: [C24]
confidence: high
---

## Purpose

What is physically present at a point near a body — its magnetic field, the radiation that field
traps, its gravity and the magnetotail its field drags out — asked as a query at a position and a
moment, never stored and never ticked. The first providers are a planet's magnetosphere: a tilted,
offset dipole whose trapped-particle belts give one low orbit a high-dose and a low-dose segment by
geometry alone; the gravity family the body and its named companions make; and the Harris current
sheet the wind stretches anti-sunward of the magnetopause.

## Responsibility boundary

Owns: the environment bundle, the planetary dipole and its belts, the dose accrued along a path, the
derivation of a body's dipole from its bulk, spin and seed, the gravity family a body's environment
sums (the point-mass chain, its closed two-body reference, and the bundle's gravity members), the
magnetotail and its derivation from the dipole, and a body's turn and day (how it turns, the
sidereal turn its solar day implies, the local solar time at a place).
Types here that need neither registration nor the mod's bootstrap live in the mod's pure root (`src/pure/java`),
keeping their packages; the `checkModuleBoundary` build task holds that line.
Does NOT own: where a body's mass, radius, spin and seed come from (`universe`, `dimension-planets`),
WHICH masses a body's environment names — the wiring that reads the universe is `satellite`'s
(`SatelliteLife`, MECH-ENV-12) — the position of anything on an orbit (whoever holds the orbit hands
in a path), what a dose DOES to the thing that takes it (its consumer), or any reading a player
holds (a measurement is the vocabulary of `DataType`).

## Key types

| class | role |
|---|---|
| `PlanetEnvironment` | one body's environment: `sample(position, tick)` and `accruedDose(path, from, to)` |
| `LocalEnvironment` | the bundle a sample returns: field (tesla) and trapped dose rate (Gy/s), whole and per belt |
| `TrappedDose` | a trapped dose rate split by belt: inner-belt protons, outer-belt electrons |
| `PlanetaryDipole` | a tilted, offset dipole fixed to the body; its field, its belts' dose, its magnetopause |
| `RadiationBelts` | the belt profile over the shell parameter `L` and the fall toward the loss cone; Earth-calibrated |
| `MagnetosphereDerivation` | a body's dipole from mass, radius, spin, kind, distance from its star and seed |
| `GravityFamily` | the point-mass chain about a body: net acceleration and tidal tensor at a point and tick |
| `GravityCompanion` / `CompanionPosition` | one named mass beside the body, and the law its position is read through |
| `LocalGravity` | the gravity at one point: acceleration vector, tidal tensor, and their magnitudes |
| `TwoBodySaddle` | the two-body saddle in closed form — the analytic reference the family is pinned against |
| `Magnetotail` | the tail as a query: the Harris sheet's field, plasma and scales at a point |
| `MagnetotailDerivation` | a body's tail from its dipole and the star's position law |
| `LocalMagnetotail` | the tail at one point: its own field contribution, its plasma, its scales |
| `Trajectory` | a path about a body over time, as the dose integration consumes it |
| `BodyRotation` | how a body turns: meridian 0's angle at a tick — the one rule the field and a satellite's release share |
| `SolarDay` | a body's day: the sidereal turn its solar day implies, and the local solar time at a longitude and tick |

## Mechanics

- **MECH-ENV-01 [V][SYS] A sample is ONE bundle.** `sample` returns the field and the trapped dose
  rate together — whole, and split into the inner belt's protons and the outer belt's electrons, which
  matter shields thin differently and of which only the protons upset memory — at a position in the body-centred frame whose axes do not turn with the body (z the
  spin axis). The field is fixed to the body, so the body's rotation (its period and phase at tick
  zero, `BodyRotation`) carries it round. `PlanetEnvironment.java:48-56,79-81`, `BodyRotation.java:27-30`. FOR: maintainer 2026-09-02, on the local
  environment as one query or one call per family: *"один пакет."*
- **MECH-ENV-02 [V][SYS] The dipole.** A moment, an axis tilted from the spin axis, and a centre offset
  from the body's. The magnetosphere ends at the Chapman–Ferraro stand-off — where the dipole's field,
  doubled by compression, balances the stellar wind's dynamic pressure — stated in body radii.
  `PlanetaryDipole.java:75-94`. FOR: as MECH-ENV-03.
- **MECH-ENV-03 [V][SYS] Trapped dose.** At a point on field shell `L` the dose rate is the belt
  profile at `L` times `(1 − B/B_cut)^n`, where `B` is the local field and `B_cut` the weakest field at
  which that shell's lines reach the absorbing sphere (the body plus its absorbing atmosphere) at ANY
  drift longitude: a trapped particle drifts round the whole shell and is lost at its lowest mirror
  point. A shell whose equator passes inside the absorber anywhere keeps nothing, as does any shell
  below `L = 1` or past the magnetopause. `B_cut` is tabulated per shell when the dipole is built.
  `PlanetaryDipole.java:100-135,142-183`, `RadiationBelts.java:65-74`. FOR: maintainer 2026-10-20, choosing
  that a satellite's failures follow the place it is in — asked *"фазу считать по времени из элементов
  орбиты … Сбой зависит от поля в точке, где спутник сейчас"*, answered *"этот"*.
- **MECH-ENV-04 [V][SYS] Dose along a path.** `accruedDose` integrates the trapped dose rate along a
  trajectory between two ticks with a fixed number of samples per period of the path, one game day
  standing for one Earth day (3.6 s a tick, `AstronomicalBodyHelper.SECONDS_PER_TICK`). `PlanetEnvironment.java:64-77`. FOR: maintainer 2026-10-20,
  on what the field does to a satellite: *"и то и другое в зависимости от дозы"* (both data loss and
  wear, by dose).
- **MECH-ENV-05 [V][SYS] Where a dipole comes from.** Strength by the empirical magnetic Bode's law,
  the moment growing with spin angular momentum `M R² ω` to the power 0.86 through Earth's moment;
  tilt and offset drawn uniformly within ranges bounded by measured planets — rocky by Mercury and
  Earth, giants by Saturn, Jupiter, Uranus and Neptune; axis longitude, offset direction and polarity
  uniform; the stellar wind falling as `1/d²` from its value at 1 AU. Equal seeds give equal dipoles.
  A rocky body keeps a dynamo only when its bulk density — the size of its metallic core — reaches
  4.7 g/cm³, midway between Mars (3.93, field dead) and Mercury (5.43, field alive); below it the body
  has no field, and its environment reports none. A giant always has one.
  `MagnetosphereDerivation.java:76-110`. FOR: maintainer 2026-10-20, asked where tilt and offset come
  from: *"Диапазон по каменным/гигантам"*; and on whether a dead dynamo is modelled: *"добавить кнч"*
  (add it, of course).
- **MECH-ENV-06 [T][SYS] A body turns with its orbits.** In the body-centred frame (z the spin axis: the
  cell's Y, with the cell's Z as −y) a prograde orbit runs clockwise, and a body turns the same way:
  `BodyRotation` advances meridian 0 clockwise once every sidereal period, a negative period the other way.
  East is the way the body turns. Pinned by `PlanetEnvironmentLawsTest#aBodyTurnsTheWayItsOrbitRuns`.
  `BodyRotation.java`. FOR: C16 CLOCK-6; maintainer 2026-10-24, choosing to turn bodies with their orbits so
  the day law holds and a moon can keep one face to its planet: *"этот"*.
- **MECH-ENV-07 [T][SYS] A body's day.** A body's `rotationalPeriod` is its solar day. The star moves round
  its sky with the orbit that carries the body round it — a planet's own, a moon's planet's — so the
  sidereal rate is the solar rate plus that orbit's rate (a prograde body's sidereal period is shorter than
  its day); a body locked to its star turns with its orbit and has no solar rate. Local solar time at a
  longitude (east positive) is the angle from the star's meridian to the place's, zero at noon, and is given
  in vanilla's world-time convention — a day of `rotationalPeriod` ticks, 0 sunrise, a quarter noon: it is the
  space tick plus a constant of the place, the constant for a body locked to its star. A moon facing its
  planet has the solar day its orbit and its planet's make (1/day = 1/orbit − 1/planet's orbit).
  `SolarDay.java`. Pinned by `PlanetEnvironmentLawsTest#aBodysDayIsItsTurnAgainstItsStar`. FOR: C16 CLOCK-6,
  which states it for a world's time of day; maintainer 2026-10-24, *"важно, чтобы игра была согласована
  внутри себя"*, *"ок"* to `rotationalPeriod` as the solar day.
- **MECH-ENV-08 [T][SYS] The gravity family.** The environment about a body sums a CHAIN of point
  masses: the body itself, standing at its frame's origin by construction, plus one companion per
  mass the wiring named. At a point it answers the pair together — the net gravitational acceleration
  (m/s²) and the tidal tensor (s⁻², so that a structure of extent `h` feels `T·h` relative to its
  centre) — in the inertial body-centred frame, never the co-rotating effective potential: the net
  resultant is the low common-mode force the saddle site is about, and the differential observable is
  frame-independent in the Newtonian limit anyway. Each companion's position is read through its own
  law at the ASKED tick — a query, never a snapshot. Pinned by
  `PlanetEnvironmentLawsTest#theSampleAgreesWithTheSaddleItIsPinnedAgainst`. `GravityFamily.java:60-105`,
  `LocalGravity.java:28-70`. FOR: the E2 environment checkpoint (ratified 2026-12-20), which asks for the
  sample as the pair net-force-plus-differential, not a field magnitude alone.
- **MECH-ENV-09 [T][SYS] The two-body saddle — the analytic reference.** Two point masses on one axis:
  the pulls cancel at `d/(1 + √(mu2/mu1))` from mass 1, a saddle of the field's magnitude and not an
  equilibrium; there the axial tidal component is `2(mu1/x³ + mu2/(d−x)³)` and the field-magnitude curve
  `K = ‖T‖²` turns with `K'' = 12(s'² + s·s'')`. Stated in closed form so the sample is pinned against
  arithmetic that cannot drift with the implementation: on the DE440 Earth–Moon pair (mu 3.98600435507e14
  and 4.902800118e12 m³/s², 384 400 km apart) the force-zero stands 346 024.022 km from Earth with
  `T_xx` 1.9274e-10 s⁻², a 0.5 m differential of 9.637e-11 m/s² and `K''` 1.3569e-33 s⁻⁴m⁻² — four orders
  under a 250 km low orbit's 2.7379e-6 s⁻². Pinned by
  `PlanetEnvironmentLawsTest#theSaddlesClosedFormsReproduceTheCheckpoint`,
  `PlanetEnvironmentLawsTest#theSaddlesCurvatureIsTheSecondDifferenceTheSampleReads`. `TwoBodySaddle.java:24-92`.
  FOR: the same checkpoint — a low-force POINT alone does not identify the site; its differential numbers do.
- **MECH-ENV-10 [T][SYS] The magnetotail.** Anti-sunward of the magnetopause the field is dragged into
  one Harris current sheet: a cylinder from the nose (`standoff`, read from the dipole so the tail and
  the magnetopause are one answer) out to `L`, twice the nose wide, the sheet's normal the dipole axis's
  component across the tail axis (so the sheet flaps as the body turns the dipole), the lobe field a
  fixed 0.22 of the compressed nose field — measured on Earth's lobes, 10–20 nT against a ~70 nT nose —
  and the sheet blending the plasma between lobe and sheet values as `sech²(z/δ)`. `L` and the event
  duration `tau` follow two-point power laws fitted through this mod's own derived anchors: an Earth-like
  bulk (nose 9.443 R⊕) maps to a 100 R⊕ tail with hour events, a Jupiter-like one (318 M⊕, 11.2 R⊕, a
  9 840-tick turn, 5.2 AU; nose 39.31 R_J) to a 9000 R_J tail with three-day events; between the anchors
  the law interpolates, and no body type is consulted. The variability is the measured local jump at a
  dipolarization front — |ΔB| above 4 nT at 42% of fronts — stated relative to the lobe field. Pinned by
  `PlanetEnvironmentLawsTest#theTailsReachIsTheTwoAnchoredFit`,
  `PlanetEnvironmentLawsTest#theTailsFieldAndPlasmaAreTheSheetItDrags`. `Magnetotail.java:76-126`,
  `MagnetotailDerivation.java:30-115`. FOR: the E2 environment checkpoint (ratified 2026-12-20): the home
  tail stays legal and coarse — a parametric shape, not a simulation.
- **MECH-ENV-11 [T][SYS] The sample's field is the TOTAL.** Where the point is in the tail, the bundle's
  magnetic field is the dipole's and the tail's together; the tail's own contribution is reported as its
  own member beside it. Pinned by `PlanetEnvironmentLawsTest#theSamplesFieldIsTheDipoleAndTheTailTogether`.
  `PlanetEnvironment.java:72-99`. FOR: MECH-ENV-01's "one bundle" — the field a point has is one answer,
  not one per source.
- **MECH-ENV-12 [T][SYS] The chain a body's environment names.** `SatelliteLife.bodyEnvironment` names the
  body, every moon whose zone is its cell, and its system's DOMINANT star — the most massive, not the
  nearest, because gravity follows mass and the dominant choice cannot swap mid-orbit the way the nearest
  one can in a binary; sister planets are not named, their pull dwarfed by the star's at their separations.
  Companion positions are the chart's block deltas carried into the sample's frame the way `starDirection`
  carries them — x stays x, the cell's Y is the spin axis, its Z is −y — at 250 m a chart block, read at
  the asked tick. Pinned by `PlanetEnvironmentLawsTest#theEnvironmentAboutABodyNamesItsMoonsAndItsDominantStar`.
  `SatelliteLife.java:286-365`. FOR: the E2 environment checkpoint (ratified 2026-12-20).

## State & persistence

None. Every value is derived on demand from its inputs; nothing reaches NBT, the wire or a registry.

## Invariants

- **INV-ENV-01 [T][SYS] One low orbit has a high-dose segment, on the weak-field side.** Along a
  circular low orbit about a body whose dipole is offset, the dose rate spans orders of magnitude, and
  its high-dose segment lies on the side of the body away from the dipole's offset. Pinned by
  `PlanetEnvironmentLawsTest#aLowOrbitHasItsHighDoseSegmentOnTheWeakFieldSide`. FOR: maintainer
  2026-10-20, asked *"фазу считать по времени из элементов орбиты … Сбой зависит от поля в точке, где
  спутник сейчас"*, answered *"этот"*.
- **INV-ENV-02 [T][SYS] A seed decides where, and the same seed decides the same.** Two derivations
  with equal inputs give equal samples everywhere; two that differ only in seed put the high-dose
  segment of the same orbit in different places. REGIONS: `rocky`, `giant`. Pinned by
  `PlanetEnvironmentLawsTest#aSeedDecidesWhereAndTheSameSeedDecidesTheSame`. FOR: maintainer 2026-10-20,
  asked where tilt and offset come from with directions taken from the world's seed: *"Диапазон по
  каменным/гигантам"*.
- **INV-ENV-03 [T][SYS] No magnetosphere above the surface, no trapped dose.** A body whose stand-off
  is under one body radius reports its field and a trapped dose of zero at every point. Pinned by
  `PlanetEnvironmentLawsTest#noMagnetosphereAboveTheSurfaceTrapsNothing`. FOR: maintainer
  2026-10-20, on what the field does to a satellite: *"и то и другое в зависимости от дозы"* — where
  nothing is trapped there is no dose to do either.
- **INV-ENV-04 [T][SYS] Accrual agrees with the sample.** Over a day or more, the dose accrued along a
  path agrees with the sampled dose rate integrated tick by tick, and so does the sum of any two
  consecutive intervals that make up the day, both within 5 % — a fifth of INV-ENV-05's own
  tolerance, so integration error never decides a calibration verdict. Pinned by
  `PlanetEnvironmentLawsTest#accrualAgreesWithTheSample`. FOR: maintainer 2026-10-20:
  *"и то и другое в зависимости от дозы"*.
- **INV-ENV-05 [T][SYS] The model reproduces what was measured.** About Earth's eccentric dipole
  (2020: 7.72e22 A·m², moment toward 80.7°S 107.3°E, centre 570 km toward 22°N 141°E), a 400 km, 51.6°
  orbit averages 426 µGy/day within a quarter — the anchor — and two orbits the fit never saw land in
  their published ranges: geostationary orbit at 5–10 krad(Si)/yr and the 20 200 km, 55° navigation
  orbit at 20–50 krad/yr. Pinned by `PlanetEnvironmentLawsTest#theLowOrbitReproducesItsMeasuredDose`,
  `PlanetEnvironmentLawsTest#geostationaryOrbitLandsInItsPublishedRange`,
  `PlanetEnvironmentLawsTest#theNavigationOrbitLandsInItsPublishedRange`. FOR: maintainer 2026-10-20 on
  the dose quantity: *"Я бы взял то, что по си"*.

- **INV-ENV-06 [T][SYS] Only a core large enough keeps a dynamo.** A rocky body below the dynamo density
  derives no field, and its environment reports neither a field nor a trapped dose and accrues nothing;
  a rocky body at or above it, and every giant, derives a field. Pinned by
  `PlanetEnvironmentLawsTest#onlyACoreLargeEnoughKeepsADynamo`. FOR: maintainer 2026-10-21, asked
  whether Mars and the Moon should keep the field their spin would sustain or a working dynamo should
  be required: *"добавить кнч"*.

- **INV-ENV-07 [T][SYS] The tidal tensor is symmetric with zero trace.** Every sample's tidal tensor is
  symmetric (both triangles written) and its trace vanishes — Newtonian gravity's divergence — at every
  point, whatever the chain. Pinned by
  `PlanetEnvironmentLawsTest#theSampleAgreesWithTheSaddleItIsPinnedAgainst`. `GravityFamily.java:80-105`.

- **INV-ENV-08 [T][SYS] A member is EMPTY when this place has none of it, never a stand-in zero.** The
  gravity family is absent only where the chain named no mass (a body whose mass nobody stated), the
  tail's members only where the point is in no tail — outside its reach, where the star's position law
  answers nothing, or on a pole-on body whose dipole axis leaves the sheet no direction to face. Each is
  a fact about the place, not a zero reading. Pinned by
  `PlanetEnvironmentLawsTest#theTailIsAbsentOutsideItsReachAndWhereNoStarLightsIt`. `Magnetotail.java:76-105`,
  `LocalEnvironment.java:60-90`. FOR: MECH-ENV-01's empty-vs-zero rule, carried to the newer members.

## Failure modes & edge cases

- A point inside the absorbing sphere, or exactly on the dipole's axis, has no trapped dose.
- A sample point sitting at a named mass's centre is refused with an exception: the field there is not
  a number, and a stand-in would be indistinguishable from a reading.
- Inputs that cannot describe a body (non-positive mass, radius, spin period, distance or moment) are
  refused with an exception rather than answered.
- A magnetotail handed no dipole, or a body whose magnetopause sits underground, has no tail — the
  derivation answers absence, and the sample reports no tail member.

## Integration seams

The first consumer is `satellite`: `SatelliteLife` derives a body's environment from its world's
properties and the universe's body (mass, radius, spin, kind, distance from its star, the world's seed),
names its gravity chain (MECH-ENV-12: the body, its moons, its dominant star) and reads the star's
position for the tail's axis, and `SatelliteAccrual` samples it at each segment of a satellite's orbit
for the dose on its parts, the data it loses and what a dosimeter reads. The quantities are `C24`'s
environment in the sense of BODY-14 — derived, never stored: a satellite persists the doses its parts
took and its journal, never a sample.

## Config surface

None. The calibration constants map the model onto measured units and are not knobs
(`RadiationBelts`); the derivation's ranges are bounded by measured planets.

## Test coverage

INV-ENV-01..08, MECH-ENV-06..12 → `PlanetEnvironmentLawsTest`.

## Open questions

- How a belt's intensity scales with a body's field: every body keeps Earth's profile in `L`, and only
  its geometry and its magnetopause differ.
- Only trapped particles are modelled; galactic cosmic rays and stellar particle events are not.
- The stellar wind is a Sun-like star's at every star.
- The tail's plasma values (sheet 0.5 cm⁻³, lobes 0.05, sheet flow 300 km/s), its half-thickness (0.16 of
  the nose) and its radius (twice the nose) are Earth-measured, carried to every body; only the reach `L`
  and the event duration `tau` scale with the nose.
