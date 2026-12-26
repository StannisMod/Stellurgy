---
id: environment
owns: [environment/]
entrypoints: [PlanetEnvironment#sample, PlanetEnvironment#accruedDose, MagnetosphereDerivation#derive, MagnetotailDerivation#derive, DifferentialResponse#reading, SaddlePredicate#qualifies, MagnetotailPredicate#qualifies, CoefficientIdentification#identify, ComparatorModel#read, ResponseCoefficientReduction#reduce]
depends-on: [util-core]
depended-by: [satellite]
contracts: [C24, C33, C37]
confidence: high
---

## Purpose

What is physically present at a point near a body — its magnetic field, the radiation that field
traps, its gravity and the magnetotail its field drags out — asked as a query at a position and a
moment, never stored and never ticked. The first providers are a planet's magnetosphere: a tilted,
offset dipole whose trapped-particle belts give one low orbit a high-dose and a low-dose segment by
geometry alone; the gravity family the body and its named companions make; and the Harris current
sheet the wind stretches anti-sunward of the magnetopause. Over the providers sits the law layer:
the site predicates that name where a differential instrument's arms go, and the ONE
differential-response law that predicts what it reads there — the same law for every site, the same
predicate for truth and knowledge.

## Responsibility boundary

Owns: the environment bundle, the planetary dipole and its belts, the dose accrued along a path, the
derivation of a body's dipole from its bulk, spin and seed, the gravity family a body's environment
sums (the point-mass chain, its closed two-body reference, and the bundle's gravity members), the
magnetotail and its derivation from the dipole, a body's turn and day (how it turns, the
sidereal turn its solar day implies, the local solar time at a place), the site predicates, the
differential-response law with its calibration, its controls, its apparatus systematic and its
engineered source, the gradiometer envelope its signals are judged against, and the identifiability
verdicts a record series earns.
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
| `TailEventModel` | the tail's stateless stochastic event schedule: exact Poisson counts per quantum of `(seed, tick)`, a `sin²` envelope per live event |
| `EventTriggerLaw` | the comparator's local trigger/release/refractory law over its own observed field magnitudes (C37 `CMP-28`) |
| `MagnetotailDerivation` | a body's tail from its dipole and the star's position law |
| `LocalMagnetotail` | the tail at one point: its own field contribution, its plasma, its scales |
| `SaddlePredicate` / `MagnetotailPredicate` | the first two site predicates: conjunctions over one sample, two inputs (C24's BODY-15/16) |
| `EnvironmentSampler` | one query into an environment model — the law layer's only view of a world |
| `DifferentialResponse` | the differential-response law: one reading `y = A_g X_g + A_e X_e`, the algebraic and retarded regimes |
| `DifferentialReading` | one reading: the two channels, the prediction, the systematic, the regime ratios, the control |
| `VacuumCalibration` | the universe's explicit constants the law reads — anchors stated, world-constant |
| `GradiometerNoise` | the benchmark gradiometer's envelope: the ASD and the floor over a window |
| `ComparatorModel` | the comparator instrument's pure reading model over a caller's `EnvironmentSampler`: floors, target-window solver, range limit and `read` outcome (C37 `CMP-13`…`CMP-23`) |
| `ResponseCoefficientReduction` | the chain's PROCESS stage: reduce raw comparator rows into the two response couplings, or refuse with the cause named (C37 `CMP-31`…`CMP-33`) |
| `ControlConfiguration` | the four controls: nominal, field-off, reversed current, dummy load |
| `ApparatusMass` | one point-like apparatus mass, the matter systematic's input |
| `EngineeredCoil` | the engineered source: exact loop field, retarded profiles, availability, and its energy ledger |
| `CoefficientIdentification` | what a record series supports: identified, correlated, or degenerate with the null direction |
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
  `LocalGravity.java:28-70`. FOR: C24's BODY-15 — the saddle predicate's legs read exactly this
  pair net-force-plus-differential, not a field magnitude alone.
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
  the law interpolates, and no body type is consulted. The event RATE is the same construction's third
  law — `rate(L) = scale·L^e` through 4.8 events/day at Earth's `L` and 1/3 event/day at the
  Jupiter-like `L`, taken by `deriveForBody` from the tail's own length (`MagnetotailDerivation.java:79-81,103-107,144-157`).
  The schedule itself is stateless and exact: time partitions into quanta of one event duration `Q`,
  each quantum draws an exact Poisson count of mean `rate·Q·spt` from `(seed, quantum)` alone and
  places its events inside its own quantum, so any slicing of `[a, b)` partitions exactly, a
  reload evaluates the identical function, a zero-rate tail has no events with no special case, and
  one tick's work touches at most two adjacent quanta (`TailEventModel.java:62,110,143`). While an event
  is live its `sin²(π·phase)` envelope `w` modulates the local profile without moving the structure:
  effective half-thickness `δ·(1−0.5w)`, lobe amplitude `×(1+fieldVariability·w)`, sheet flow
  `×(1+2w)`, each through the same `sech²` profile, while every structural scale the point reports
  stays what the tail IS. The variability is the measured local jump at a
  dipolarization front — |ΔB| above 4 nT at 42% of fronts — stated relative to the lobe field. Pinned by
  `PlanetEnvironmentLawsTest#theTailsReachIsTheTwoAnchoredFit`,
  `PlanetEnvironmentLawsTest#theTailsFieldAndPlasmaAreTheSheetItDrags`,
  `PlanetEnvironmentLawsTest#tailEventRateFollowsTheTwoLengthAnchors`,
  `PlanetEnvironmentLawsTest#tailEventSchedulePartitionsExactlyAndSurvivesReload`,
  `PlanetEnvironmentLawsTest#tailEventCountsFollowPoissonMeanAndVariance`,
  `PlanetEnvironmentLawsTest#tailEnvelopeModulatesLocalProfileWithoutMovingStructuralScales`.
  `Magnetotail.java:76-126`, `MagnetotailDerivation.java:30-115`, `TailEventModel.java:110-173`. FOR: C24's BODY-15/16 — the tail-site predicate reads the
  member this derivation produces, and the home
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
  `SatelliteLife.java:302-381`. FOR: C24's BODY-15 — a site predicate's sample is only as wide as
  the chain that names a body's companions.
- **MECH-ENV-13 [T][SYS] The saddle-site predicate.** A CONJUNCTION over one sample, in the order
  the legs fail: the tidal gradient at least the one-hour gradiometer floor (MECH-ENV-19) — the
  discriminator against empty space, which is low-|g| without being a saddle; the net pull |g| —
  the INERTIAL resultant, never a rotating-frame effective potential — no larger than the
  differential across the instrument's baseline, which ties the qualifying REGION to wherever the
  masses have put the force-zero THIS TICK; and no magnetotail member. REGIONS: `the checkpoint saddle`,
  `an unauthored pair`, `a moving pair`, `inside a tail`. Pinned by
  `PlanetEnvironmentLawsTest#theSaddlePredicateQualifiesTheCheckpointSaddleAndRefusesWhatIsBesideIt`,
  `PlanetEnvironmentLawsTest#anUnauthoredBinaryPairIsASaddleSiteByTheSameLegs`,
  `PlanetEnvironmentLawsTest#theSaddleRegionMovesWithItsMassesAndNothingStoresIt`,
  `PlanetEnvironmentLawsTest#onePredicateAnswersBothSidesItIsGiven`. `SaddlePredicate.java:43-63`.
  FOR: C24's BODY-15 — a predicate must find a site nobody authored.
- **MECH-ENV-14 [T][SYS] The magnetotail-site predicate.** A conjunction over the tail's own
  structure descriptors: a member at all; the coherent scale L at least the baseline (the variation
  wider than the apparatus measuring it); the event duration at least the reference window,
  INCLUSIVE — the home tail's derived τ is exactly 3600 s and sits on the boundary by the
  derivation's own construction, so no threshold of this predicate may round it off the qualifying
  side; positive field variability; and the current sheet's neighbourhood — plasma at least halfway
  up the tail's own universal Harris profile (0.275 cm⁻³, midway between the lobes' 0.05 and the
  sheet's 0.5) — never the far lobes. REGIONS: `the home sheet column`, `the home lobes`,
  `a flapping sheet`, `a giant's sheet column`. Pinned by
  `PlanetEnvironmentLawsTest#theTailPredicateTakesTheSheetsNeighbourhoodNotTheLobes`,
  `PlanetEnvironmentLawsTest#theTailSiteMovesWithTheBodysTurn`,
  `PlanetEnvironmentLawsTest#aGiantTailQualifiesByTheSameLegs`. `MagnetotailPredicate.java:58-79`.
  FOR: C24's BODY-15 and the ruled ranking — home coarse, a giant precise, neither failing.
- **MECH-ENV-15 [T][SYS] The differential-response law.** `y = A_g X_g + A_e X_e` with
  `X_g = −n n ∂²K` and `X_e = −n n ∂²I` (K the tidal contraction, I the Maxwell scalar B² − E²/c²;
  the providers of this generation report quasi-static magnetic fields only, so E ≡ 0 — the
  electric term is carried in the form, not yet in a provider), evaluated as central second
  differences over a caller-stated step (10 km holds the saddle's and the sheet's discretisation
  under 1e-6 relative). Three samples serve both terms; one more at the next tick gives the
  temporal ratio τ/(event scale). A sample without the gravity member is REFUSED — no reading is
  predicted where the observable's gravitational channel is not a number. The reading carries the
  regime ratios (ℓ over the tightest source scale, with the tail member's named sheet
  half-thickness taken before any curvature inference — the inference is a fallback where no member
  names the scale, polluted by background components that contribute magnitude without curvature)
  and the matter systematic of the stated apparatus masses. Pinned by
  `DifferentialResponseLawTest#theSaddleReadingIsTheLawsArithmeticOverItsAnchors`,
  `DifferentialResponseLawTest#theSheetsReadingSitsInsideTheInstrumentWindow`,
  `DifferentialResponseLawTest#aSampleWithoutTheGravityMemberHasNoReadingToPredict`,
  `DifferentialResponseLawTest#theApparatusMassesAreTheReadingsSystematic`. `DifferentialResponse.java:104-155`.
  FOR: C33's DIFF-1.
- **MECH-ENV-16 [T][SYS] The engineered coil — the retarded regime.** A circular coil of stated
  radius and energy budget, read on its axis at a stand-off of at least its modelling reach (12
  radii — outside the source region, where the on-axis reduction's transverse Yukawa relation
  holds; inside it the law REFUSES the stand-off rather than extend the relation past its domain).
  The loop's field is the exact elliptic-integral field (AGM, machine-exact on the axis); three
  source shapes — the coil's own B², its B_z (the ambient's cross term, odd in the current), and
  the uniform ambient B² over the region — are convolved with the static Green function
  e^{−κr}/4πℓ²r into axis profiles, tabulated out to four reaches and continued by their own
  monopole. The response includes the first nonlinear correction (a/m)·q_interior. B_available is
  the field at which the stored energy ∫B²/2µ₀ dV hits the stated budget; B_needed is the field at
  which the nonlinear reading clears a stated signal-to-noise over a stated floor — both computed,
  never assumed, and decided before any strong-field question. The energy ledger states the phase
  and interaction densities, the damping dissipation to the apparatus's thermal reservoir, and the
  phi hill's reaction load on the platform. Pinned by
  `DifferentialResponseLawTest#anEngineeredCoilIsReadThroughTheRetardedOperator`,
  `DifferentialResponseLawTest#theCoilsControlsAreItsOwnIdentities`,
  `DifferentialResponseLawTest#bAvailableIsComputedAndExceedsWhatTheSweepNeeds`,
  `DifferentialResponseLawTest#theCoilsPhiLedgerStatesItsReciprocalObligations`.
  `EngineeredCoil.java:111-168`, `DifferentialResponse.java:157-241`. FOR: C33's DIFF-7.
- **MECH-ENV-17 [T][SYS] The calibration the law reads.** Every constant explicit, anchored and
  world-constant (C33's DIFF-4): τ = 3.6 s (the environment chain's tick), ℓ = 1e6 m (one decade
  under the home sheet's half-thickness, so the nonlocal correction at the sheet is ~1 %), c_phi =
  ℓ/τ = v_min (HYPER-28's one-field-constant obligation, checked not retuned), γ = 0.05 (relaxation
  e-folds in 72 s; the driven quasi-static error at the home flap is 2.1e-4), δ = 1/6 (m = 3, a = 7),
  A_g and A_e set by the saddle's signal sitting at three times the one-hour floor and the
  sheet's at 2.7 times (the sheet's X_e is the TOTAL field's curvature — the dipole's transverse
  part crosses the lobe field there, a term worth 11 %), Ψ* from the 6 mT homogeneous fold anchor, ε* from the fold's phase-energy closure. The
  weak-scale degeneracy (Ψ* → hΨ* with amplitudes fixed) leaves every linear reading unchanged and
  is broken only by nonlinear measurement. Pinned by
  `DifferentialResponseLawTest#theCalibrationAnchorsRoundTrip`,
  `DifferentialResponseLawTest#theWeakScaleDegeneracyIsExactUntilNonlinearityBreaksIt`.
  `VacuumCalibration.java:76-79,131-263`. FOR: C33's DIFF-4, DIFF-5.
- **MECH-ENV-18 [T][SYS] Identifiability.** A record series over (X_g, X_e, y) with a constant
  nuisance marginalised: full rank identifies both coefficients (a saddle-and-sheet series recovers
  the anchors to six digits); |ρ| ≥ 0.99 is a correlated ridge whose marginal uncertainty is
  inflated by 1/√(1−ρ²) — ×7.09 at the threshold — and independent variation, not more records,
  narrows it; collinear regressors are degenerate, and the result carries the null direction — the
  coefficient-space move the series cannot see — which is the why a dataset that reduces to nothing
  owes. The same records with one coefficient held from elsewhere identify the other exactly (the
  corona two-arm statement). Pinned by
  `DifferentialResponseLawTest#identifiabilityVerdictsRankWhatASeriesSupports`,
  `DifferentialResponseLawTest#theCoronaDatasetReducesToNothingAndSaysWhyThenReduces`.
  `CoefficientIdentification.java:195-263,266-298`. FOR: C33's DIFF-8, DIFF-9.
- **MECH-ENV-19 [T][SYS] The gradiometer envelope.** The benchmark instrument's noise, reduced to
  the one number its measurements are stated over: an amplitude spectral density of 20 mE/√Hz
  (the conservative component pair, GOCE-class), reduced to a floor σ = ASD/√T over an integration
  window by the matched-filter form. The reference window is one hour — 3600 s, chosen so the home
  tail's own derived event duration sits exactly on the tail predicate's inclusive boundary. Pinned
  by `PlanetEnvironmentLawsTest#theSaddlePredicateQualifiesTheCheckpointSaddleAndRefusesWhatIsBesideIt`
  (the floor the structure leg reads against) and every signal-to-noise statement of
  `DifferentialResponseLawTest`. `GradiometerNoise.java:19-44`. FOR: C33's DIFF-4 — the window the
  anchors' signal-to-noise ratios are stated over.
- **MECH-ENV-20 [T][SYS] One law of a body's own gravity.** `PointMassGravity` answers
  {@code |g|(r) = surface × min(1, (R/r)²)}: the surface value in standard gravities held flat at
  and below the surface, the inverse square of the radius over distance above it — GM/r² with the
  cutoff at the surface. One formula in one place (`PointMassGravity#perGAt`), asked two ways: as a
  stored law (a space cell's captured copy) or as the two numbers a dimension states
  (`DimensionProperties#gravityMultiplierAtAltitude`). A body that is not a sphere defines no law —
  the constructor refuses it, and the cell it frames is weightless by absence; a dimension that
  states a gravity without a radius keeps that value flat (a device's own gravity, not a body's).
  The family (MECH-ENV-08) sums the same GM/r² over a body and its companions for the instrument
  chain; this law is the single body's own pull every mover reads. Pinned by
  `PointMassGravityTest#theSurfaceValueIsHeldFlatAtAndBelowTheSurface`,
  `PointMassGravityTest#gravityAboveTheSurfaceFallsAsTheInverseSquareOfDistance`,
  `PointMassGravityTest#atEarthsOwnLineACraftStillWeighsMostOfItsSurfaceWeight`,
  `PointMassGravityTest#aBodyThatIsNotASphereDefinesNoLaw`. FOR: C24's BODY-19.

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

- **INV-ENV-09 [T][SYS] One predicate, two inputs.** A site predicate is a static function of one
  sample: the same conjunction answers the truth environment a mechanic runs against and the
  knowledge model a readout displays, and there are never two predicate sets. The verdicts follow
  the members each side reports — where they disagree, the disagreement is the models', and each
  verdict is faithful to its own input. Pinned by
  `PlanetEnvironmentLawsTest#onePredicateAnswersBothSidesItIsGiven`. FOR: C24's BODY-16.

- **INV-ENV-10 [T][SYS] The reading chain refuses what it cannot predict, never stands in.** The
  natural placements refuse the engineered-source controls (no current to reverse, no load to
  dummy — a control that does nothing is a label); a sample without the gravity member has no
  reading to predict; an absent magnetic field is the fact that there is none (B = 0), never a
  missing value; and a stand-off inside the coil's source region is refused because the on-axis
  reduction's transverse relation does not hold there. Pinned by
  `DifferentialResponseLawTest#theNaturalPlacementsRefuseTheEngineeredControls`,
  `DifferentialResponseLawTest#aSampleWithoutTheGravityMemberHasNoReadingToPredict`,
  `DifferentialResponseLawTest#anEngineeredCoilIsReadThroughTheRetardedOperator`. FOR: INV-ENV-08's
  empty-vs-zero rule, carried into the law layer.

- **INV-ENV-11 [T][SYS] A reading is a bounded point query.** The natural reading costs exactly four
  sampler queries and the coil's five; nothing ticks, no grid exists, unobserved space costs
  nothing, and the same question asked twice answers the same because nothing was kept. Pinned by
  `DifferentialResponseLawTest#aReadingIsABoundedPointQuery`; the budget also runs under the query
  cost spike. FOR: C24's BODY-12 (nothing is voxelised), one layer out.

- **MECH-ENV-21 [V][SYS] The comparator model wraps the one differential law, never a second law.**
  `ComparatorModel.read` takes an `EnvironmentSampler` and the baseline midpoint and arm axis in that
  sampler's frame, samples the three discretisation points at ±10 km along the axis, evaluates
  `DifferentialResponse` under `VacuumCalibration.UNIVERSE` and returns an immutable `Outcome` — its
  value is `yPhi` (`A_g X_g + A_e X_e`), and its seven conditions state regressors, the self-tide
  budget, the systematic floor and exact baseline/dwell (`ComparatorModel.java:237-307`). Before sampling it refuses unsupported
  controls (`UNSUPPORTED_CONTROL`), and afterwards an over-range residual (`OVER_RANGE`); neither
  refusal nor a missing-gravity refusal produces a `MeasurementRecord` (`ComparatorModel.java:249,263,287-290`). It holds
  no state, reads no config and never touches a carrier — the caller (`TileComparatorController` under
  `multiblock-machines`, C37) supplies baseline, isolation, window length, range limit, leak fraction
   and arm mass. `Outcome` exposes the measured `xG`/`xE` via `xGS4PerM2()`/`xET2PerM2()` and on `OVER_RANGE` keeps them finite (measured before refusal) beside the residual while `record()` is null, with `NaN` on a refusal that took no reading (`ComparatorModel.java:287-290`, `ComparatorModel.java:429-434`; C37 `CMP-30`). Clauses `CMP-13`…`CMP-23` in [C37](../30-contracts/C37-the-comparator-instrument.md).

- **MECH-ENV-22 [V][SYS] The environment layer owns the pure reduction of comparator rows into
  response couplings.** `ResponseCoefficientReduction.reduce`
  (`ResponseCoefficientReduction.java:294`) is the chain's PROCESS stage: a weighted least-squares
  fit of `y = A_g X_g + A_e X_e` over the records a holder carries, with weights `1/rVar` on the
  random variance alone (`rVar = uncertainty² − systematicFloor²`, so CMP-20's floor condition is
  what makes a row's random variance recoverable from its stated uncertainty,
  `ResponseCoefficientReduction.java:348`), the nuisance span
  `{1, sign(tAxial)·systematicFloor}` projected out, and supplied held couplings subtracted with
  their uncertainty propagated through the fit's sensitivity. It answers both couplings with
  sigma, correlation, chi-square per degree of freedom, a verdict partition with every skip cause
  counted, and one `DERIVED_COEFFICIENT` record per estimated coupling (origin `reduction`, no
  conditions, `observedTick` the newest row it used). It ticks nothing, reads no block, and never
  mutates the evidence it is handed — the same stored records reduce again when the missing
  evidence arrives, which is the chain's ordering property (C25 HYPER-14). The machine that runs
  it on held evidence is the analyser's Reduce press (planetary-data `MECH-MBM-37`). Clauses
  `CMP-31`…`CMP-33`
  in [C37](../30-contracts/C37-the-comparator-instrument.md).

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

None inside `environment` itself: the calibration constants map the model onto measured units and are
not knobs (`RadiationBelts`); the derivation's ranges are bounded by measured planets, and
`ComparatorModel` reads no `StellurgyConfiguration` field (its numeric inputs arrive as arguments from
the comparator controller's C4 knobs).

## Test coverage

INV-ENV-01..08, MECH-ENV-06..12 → `PlanetEnvironmentLawsTest`.
MECH-ENV-13..14, INV-ENV-09 → the predicate pins of `PlanetEnvironmentLawsTest`.
MECH-ENV-15..19, INV-ENV-10..11, C33's DIFF-1..10 → `DifferentialResponseLawTest`.
MECH-ENV-20 → `PointMassGravityTest`.
MECH-ENV-21 and C37 `CMP-13`…`CMP-23`, `CMP-28`…`CMP-30` → `ComparatorModelTest` (method list in C37).

## Open questions

- How a belt's intensity scales with a body's field: every body keeps Earth's profile in `L`, and only
  its geometry and its magnetopause differ.
- Only trapped particles are modelled; galactic cosmic rays and stellar particle events are not.
- The stellar wind is a Sun-like star's at every star.
- The tail's plasma values (sheet 0.5 cm⁻³, lobes 0.05, sheet flow 300 km/s), its half-thickness (0.16 of
  the nose), its radius (twice the nose) and its event envelope's modulation depths are Earth-measured,
  carried to every body; only the reach `L` and, through it, the event duration `tau` and the event rate
  scale with the nose.
- The law's electric term is carried in the form (I = B² − E²/c²) but no provider reports an electric
  field yet; the first provider that does widens `maxwellI` without touching the law's shape.
- The retarded regime's transverse curvature uses the vacuum Yukawa relation on the coil's axis; off-axis
  readings (a gradiometer beside the axis) are not modelled — the stand-off domain exists so the on-axis
  reduction never needs them.
- The surface phi-gravity question (C33's DIFF-6 domain note): nothing in the mod consumes Ψ*·q at a
  body's surface today — surface gravity reads `LocalGravity` — so the metric coupling's consequence for
  surface matter is an open question the calibration's anchors leave room for, not a behaviour anything
  depends on.
