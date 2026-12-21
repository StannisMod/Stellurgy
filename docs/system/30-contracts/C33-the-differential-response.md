---
id: C33
covers: the differential response — the ONE law that predicts what a gradiometer reads at any site, the site predicates that name where its arms go, the universe calibration it reads, the controls that isolate its terms, the engineered coil it reads through the retarded operator, and the identifiability verdicts a record series earns
confidence: BUILT — the pure laws are pinned by fast tests (`DifferentialResponseLawTest`, the predicate pins of `PlanetEnvironmentLawsTest`); booted-tier observation is owed when a player-facing instrument exists, and the cost spike holds the query budget (`spikeMain`, `DifferentialQueryCostSpike`)
owner-subsystem: environment — the law, its calibration, the predicates, the coil and the identification all live in `src/pure/java/dev/stannismod/stellurgy/environment/`
see-also: [C24 (BODY-15/16: a site is a conjunction, one predicate two inputs), C25 (HYPER-28: one field constant sets v_min and c_phi), C26 (where a harvested joule comes from — the ledger's reciprocal obligations are this contract's statement of the same discipline)]
---

# C33 — The differential response, clauses DIFF-1..DIFF-10

C24 says the place around a body offers a query; C25 says one law runs under shields and hyperdrive.
Neither says what a differential instrument READS there, where its arms go, or what a series of its
records can and cannot tell. This contract is that. **The code is a snapshot; this document is the
authority** (methodology §7b).

## Terms

- **The reading `y`** — the residual gravity-gradient along an axis `n` after the classical tidal
  projection is subtracted, s⁻²; what a gradiometer reads over an integration window.
- **The channels `X_g`, `X_e`** — the −`n n` second derivatives of the tidal contraction `K = T:T`
  (s⁻⁴ m⁻²) and of the Maxwell scalar `I = B² − E²/c²` (T² m⁻²); the regressors a record series
  carries.
- **The calibration** — the universe's explicit constants (τ, ℓ, c_phi, γ, δ, A_g, A_e, Ψ*, ε*),
  stated once in `VacuumCalibration.UNIVERSE` (`environment/VacuumCalibration.java:76`) and nowhere
  else.
- **A site predicate** — a conjunction over what one sample reports (`SaddlePredicate.qualifies`,
  `environment/SaddlePredicate.java:43`; `MagnetotailPredicate.qualifies`,
  `environment/MagnetotailPredicate.java:58`).
- **The engineered coil** — a circular coil of stated radius and energy budget, the controlled
  placement whose source is engineered rather than natural (`EngineeredCoil.of`,
  `environment/EngineeredCoil.java:111`).
- **The controls** — NOMINAL, FIELD_OFF (ambient-field nulling), REVERSED_CURRENT, DUMMY_LOAD
  (`ControlConfiguration`), each naming exactly what the apparatus changes.

## Clauses

- **DIFF-1 (one law, two regimes, never two laws)** The reading is `y = A_g X_g + A_e X_e` — the
  adiabatic weak response of the scalar vacuum degree of freedom, evaluated as central second
  differences of `K` and `I` over a caller-stated step at a natural site
  (`DifferentialResponse.reading`, `environment/DifferentialResponse.java:104`). A compact source
  (scale ≪ ℓ) is read through the SAME law's retarded operator instead — the Green convolution of
  its source region (`environment/DifferentialResponse.java:157`) — because the algebraic relation
  is the operator's far limit, not a separate answer. The omitted sources (E·B, plasma-dependent
  coefficients, nonlocal corrections) are named hypotheses to test, never effects disproved; the
  reading carries its regime ratios so the caller judges where each limit applies. `[T]`
- **DIFF-2 (a site is a conjunction, and a predicate finds sites nobody authored)** The saddle
  predicate: tidal gradient at least the one-hour floor (the discriminator against empty space),
  net pull no larger than the differential across the instrument's baseline (the force-zero
  region, wherever the masses have put it THIS tick), and no tail member. The tail predicate: a
  member at all, coherent scale at least the baseline, event duration at least the reference
  window INCLUSIVE (the home tail sits exactly on the boundary by its derivation's own
  construction), positive variability, and the current sheet's neighbourhood — plasma at least
  halfway up the tail's own universal Harris profile — not the far lobes. No body type, no address
  list; the legs are the whole statement. `[T]`
- **DIFF-3 (the sites move; nothing stores where they were)** A predicate is evaluated per sample,
  per tick: the qualifying region follows the masses' force-zero and the body's turn of the sheet,
  and no stored placement or cached region exists anywhere in the law. `[T]`
- **DIFF-4 (the calibration is explicit, anchored, and world-constant)** τ = 3.6 s (the
  environment chain's tick), ℓ = 1e6 m, c_phi = ℓ/τ = v_min (the one-field-constant obligation,
  C25's HYPER-28: checked, never independently retuned), γ = 0.05, δ = 1/6, A_g = 7.4e20 m² s²,
  A_e = 1.9e17 m² s⁻² T⁻², Ψ* = 5.4137e13 m²/s² (from the homogeneous fold anchor B = 6 mT),
  ε* = 85.94 J/m³ (the fold's phase-energy closure). Every anchor is stated with its derivation in
  the calibration's javadoc; none is presented as derived from real gravitation; and all of them
  are world constants of the vacuum — the same in every save, not tunable per server or per body. `[T]`
- **DIFF-5 (the weak-scale degeneracy is exact, and only a nonlinear measurement breaks it)**
  Scaling (Ψ*, s_g, s_e) by (h, 1/h, 1/h) — equivalently Ψ* → hΨ* with the amplitudes fixed —
  leaves every linear reading unchanged while the homogeneous fold field scales by √h and the
  first nonlinear correction to an engineered source's reading scales by 1/h. More identical weak
  records never narrow the degeneracy; independent nonlinear variation does. `[T]`
- **DIFF-6 (the matter source has a stated domain, and the apparatus enters through its classical
  tidal projection)** J_matter = −ρ Ψ*∕ε* is a term of the forward model with its domain boundary
  written down: under the universe's anchors Ψ*∕ε* = 6.30e11 m³/kg, so any bulk density drives the
  drive far past the fold source — bulk matter is outside the weak branch, and the term is a
  statement about the density at the sample point (zero at the vacuum points the natural sites
  read at). The apparatus's own masses enter the observable chain as the classical tidal projection
  Σ G m (3(n·d̂)²−1)/d³ along the reading axis — the systematic the reduction subtracts, never part
  of y; whatever masses and positions were not stated are not modelled. `[T]`
- **DIFF-7 (the controls isolate terms exactly, and the engineered source pays its reciprocal
  obligations)** FIELD_OFF nulls the ambient field over the apparatus, so y(NOMINAL) − y(FIELD_OFF)
  is exactly A_e X_e at a natural site; the natural placements REFUSE the two engineered-source
  controls (no current to reverse, no load to dummy). For the coil: REVERSED_CURRENT flips every
  term linear in the current, so the nominal-and-reversed sum is twice the even parts; DUMMY_LOAD
  draws the same power without the field, so its difference against nominal is the coil's own
  contribution; and the source is the TOTAL field including the ambient's cross term with the coil,
  never a separately added positive token. The coil's ledger states what it costs to run: stored
  magnetic energy from its own table, phase and interaction energy densities, damping dissipation
  to the apparatus's ordinary thermal reservoir, and the phi hill's reaction load on the platform —
  computed, modelled, never waved at. B_available (the field the stated energy budget sustains) and
  B_needed (the field at which the first nonlinear coefficient clears a stated signal-to-noise over
  a stated floor) are both COMPUTED, and the strong-field question is never decided before they
  are. `[T]`
- **DIFF-8 (identifiability is a verdict the series earns, and the verdict names why)** A series of
  records identifies both coefficients if and only if its design matrix is full rank with the
  nuisance parameters included (the constant offset is always marginalised). |ρ| ≥ 0.99 is
  CORRELATED — a narrow ridge, the marginal uncertainty inflated by 1/√(1−ρ²), ×7.09 at the
  threshold, and independent variation, not more records, narrows it; collinear regressors are
  DEGENERATE — one equation, two unknowns — and the result carries the null direction, the
  coefficient-space move the series cannot see, which IS the why. Out-of-order evidence is real and
  unreducible, never refused. `[T]`
- **DIFF-9 (a dataset that reduces to nothing says so, and the same records reduce once one
  coefficient is supplied)** The corona-first dataset — whose records ride one line through
  coefficient space — returns DEGENERATE with the null direction that explains it record by record;
  the SAME records, with A_g held from elsewhere, identify A_e exactly; and A_g held wrong shifts
  A_e by exactly the null direction's trade, which is the ridge stated behaviourally. One test,
  both arms. `[T]`
- **DIFF-10 (a reading is a bounded point query)** The natural reading costs exactly four sampler
  queries (three along the step, one at the next tick) and the coil's five (the coil's centre
  added); nothing ticks, no grid exists, unobserved space costs nothing, and asking the same
  reading twice answers the same because the law reads the sampler and keeps nothing. The query
  budget is held by the fast test and by the cost spike. `[T]`

## Status — BUILT for the pure law layer 2026-12-21

| clause | state today |
|---|---|
| DIFF-1..10 | **the pure law layer is written and pinned** — `DifferentialResponse`, `SaddlePredicate`, `MagnetotailPredicate`, `VacuumCalibration`, `EngineeredCoil`, `CoefficientIdentification`, `GradiometerNoise` and their reading type, all in `src/pure/java/.../environment/`, pinned by `DifferentialResponseLawTest` (15 methods) and the predicate pins of `PlanetEnvironmentLawsTest` |
| what remains | a player-facing instrument (the in-world gradiometer and its dataset), the corona as a natural phenomenon a series is taken over, and the booted-tier observation of the law through them — none of which this contract's clauses wait on: the clauses state the LAW, and the instrument is a consumer of it |
