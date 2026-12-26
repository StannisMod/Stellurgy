---
id: held-measurements
owns: [measurement/, item/IMeasurementCarrier.java, item/MeasurementTooltips.java]
entrypoints: [MeasurementLog#record, MeasurementLog#copyFrom, ItemData#measurementsOf, ItemMemoryCrystal#measurementsOf, MeasurementTooltips#addLines]
depends-on: [items, navigation]
depended-by: []
contracts: [C1]
confidence: high
---

## Purpose

What a holder carries when the evidence the research chain runs on is a physical reading rather than
a count of survey data or a navigation address: the smallest record a coefficient reduction can be
computed from, the merge laws that decide what one record is worth beside another, the two item
compartments that carry records through play, and the readout that shows a player what he holds.

## Responsibility boundary

**Owns**: the pure record vocabulary — `MeasuredQuantity`, `MeasurementCondition`,
`MeasurementRecord`, `MeasurementLog` (`measurement/`, boot-independent root) — plus the carrier
interface `IMeasurementCarrier` and the shared tooltip readout `MeasurementTooltips`.

**Does not own**: the carrier items themselves (`items.md` owns the files; the measurement methods
are entrypoints named below), the navigation addresses that ride the same crystal (`navigation.md`),
the count storage a data stick also carries (`DataStorage`), the instruments that produce records
(the comparator is the first — `multiblock-machines/comparator.md`, C37 CMP-19; this subsystem
defines what a producer hands over, not what reads one), and the reductions and gates that consume
them (the response-coupling reduction is `environment.md` MECH-ENV-22, C37 CMP-31–CMP-33).

The boundary against the body-environment vocabularies is BODY-17's, extended one step: a count
(`DataStorage.DataType`) is one vocabulary, a derived descriptor another, and a **held measurement is
a third thing** — a quantity WITH its precision and its moment. None of the three is ever
reinterpreted as another: a record is not a count of data, not a descriptor, and not an address.

## Mechanics

- **MECH-MSR-01 [V][SYS] A measurement is a record, not a count.** One record carries WHAT was
  measured (a `MeasuredQuantity`: stable key + the real-world unit every value is stated in + the
  staleness class of the thing measured), HOW WELL (an uncertainty ≥ 0 in that unit — the record's
  precision), UNDER WHICH CONDITIONS (a set of `MeasurementCondition`s, each with its own key, unit
  and value, where an absent value is the none-here fact and an unstated uncertainty is unknown,
  never zero), WHEN (the observation tick), WHETHER raw or derived (the kind), and WHAT PRODUCED it
  (the provenance origin). `MeasurementRecord.java:30-64` is the shape; the quantity identity is
  `MeasuredQuantity.java:34-96` and the staleness classes — a constant never goes stale, a
  phase-and-period quantity is stale but recoverable, a state is genuinely stale — are
  `MeasuredQuantity.java:22-33`.
- **MECH-MSR-02 [V][BEH] Two carriers, one compartment each.** The memory crystal and the data stick
  both carry records under `heldMeasurements` in their stack's root compound, beside and never
  touching their other compartments (`ItemMemoryCrystal.java:106-120`, `ItemData.java:118-131`): an
  address is where a body stood, a count is how much survey data a stick holds, a measurement is
  what an instrument read, and none is ever reinterpreted as another. A count write goes through
  `writeStoragePreservingOthers` (`ItemData.java:108-112`), which writes the count keys into the
  stack's EXISTING compound rather than replacing it — see INV-MSR-06. A blank crystal stays blank:
  there is no measurement seeding beside the address seeding (`ItemMemoryCrystal#ensureSeeded`
  writes addresses only).
- **MECH-MSR-03 [V][BEH] The readout reads the store.** A carrier's tooltip lists the SAME records a
  gate or a reduction will read — `MeasurementTooltips.addLines` (`MeasurementTooltips.java:41-64`)
  is handed the log from `measurementsOf`, never a second reconstruction. Nothing at all for an
  empty holder; the count line otherwise; each record's quantity, value ± uncertainty and unit,
  observation tick, provenance, kind and conditions when shift is held, up to `LISTED_RECORDS = 8`
  (`MeasurementTooltips.java:31`) — a bound on tooltip rows, not on storage — and past it an
  "...and N more" line announces the rest (`MeasurementTooltips.java:60`).
- **MECH-MSR-04 [V][SYS] One quantity identity is declared; the coefficients' identities follow the
  response law that is now ratified.** The gradiometer's primary observable — differential
  acceleration of separated test masses, stated as a gravity-gradient component — is
  `HyperphysicsQuantities.GRAVITY_GRADIENT` (`HyperphysicsQuantities.java`): key `gravityGradient`,
  unit s⁻² (the dimension BODY-18 ratified for the tidal gradient), staleness STOCHASTIC, so a
  holder retains the sample series rather than one best reading. FOR: maintainer 2026-11-26, «Да,
  берём градиометр» (yes — take the gradiometer). The two response couplings of the field's source
  law — `RESPONSE_COUPLING_TIDAL` (key `responseCouplingTidal`, unit m² s²) and
  `RESPONSE_COUPLING_ELECTROMAGNETIC` (key `responseCouplingElectromagnetic`, unit m² s⁻² T⁻²) —
  are declared here since the differential-response law was ratified (C33 DIFF-1/4 fixes their
  units), both GEOMETRIC: a world constant of the vacuum, held once at its best precision. No
  instrument reads a coupling directly — it is recovered by reducing a record series, so the records
  that carry one are DERIVED_COEFFICIENT ones, and the reduction that produces them is
  `ResponseCoefficientReduction.reduce` (`environment.md` MECH-ENV-22, C37 CMP-31–CMP-33).
  The gate that consumes them — the first construction's making gate (C36) — reads them through this
  subsystem's carriers and asks nothing else to store them.

## State & persistence

The whole store is one `NBTTagList` under `heldMeasurements` in the carrier item's root compound
(`MeasurementLog.java:135-151` write, `:153-171` read); the per-record and per-condition sub-keys are
C1's to table (C1, "Held-measurement keys"). The carriers are traded between players and carried
between ships, so the shape is a same-version wire contract as well as a save one. Enums travel as
`name()` strings, never ordinals (`MeasurementRecord.java:140-141`), so reordering an enum cannot
silently reinterpret a saved value. Capacity is unlimited by design, like a crystal's addresses: the
holder is not a flash drive, and the platform's item-NBT wire limit is the only ceiling. Insertion
order is preserved (`LinkedHashMap`, `MeasurementLog.java:53`), so a readout lists measurements in
the order they were learned.

## Invariants

- **INV-MSR-01 [T][SYS] What a record MEANS decides how it is held, and a constant means the
  constant.** For a GEOMETRIC quantity the holder keeps the best-precision record: the first record
  is NEW, one with a smaller uncertainty IMPROVES what is held, and an equal or larger uncertainty
  changes nothing AND SAYS SO (`NO_IMPROVEMENT`, `MeasurementLog.java:74-94`) — whatever its
  observation tick, so a newer worse reading never displaces a better older one. This is NOT the
  navigation merge (a newer observation of a body wins outright); measurements merge by precision,
  because building a better instrument must not be pointless the moment anyone re-measures.
  REGIONS: `first`, `better`, `same`, `worse-but-newer`. Pinned by
  `MeasurementLogTest#constantsDedupeByPrecisionAndAnnounce`. FOR: maintainer 2026-09-03, *"A
  measurement of the same quantity at HIGHER precision is a different measurement. It is an
  improvement, it is worth something, and it is never a duplicate."*
- **INV-MSR-02 [T][SYS] A state's samples are evidence per moment.** For a CYCLIC or STOCHASTIC
  quantity a record means the quantity AT one moment under one set of conditions
  (`MeasurementLog.java:173-183`): a different moment, or the same moment under different
  conditions, is different evidence and is retained — never deduplicated into one timeless
  constant; the same meaning already held follows the precision contest. The conditions are a set:
  equal in any order, unequal on any value, unit, stated uncertainty, or none-here fact.
  REGIONS: `another moment`, `same moment other conditions`, `same meaning better precision`,
  `conditions reordered`. Pinned by `MeasurementLogTest#stateSamplesAreRetainedPerMeaning`. FOR:
  maintainer 2026-09-03, *"измерение деградирует, но неявно. у него есть timestamp, он же является
  мерой свежести. никто не говорит, протухло ли измерение."* (a measurement degrades, implicitly —
  it carries a timestamp, which is its freshness measure) and the staleness classes of
  MECH-MSR-01: an old sample of a state gives the rate, never the current state.
- **INV-MSR-03 [T][SYS] Evidence is never consumed.** Reading (`list`, `samplesOf`) returns the
  records unchanged, and `copyFrom` is add-only: the target keeps everything it knew, gains what it
  did not, keeps the better record wherever both held the same meaning, and the SOURCE is untouched
  (`MeasurementLog.java:96-109`). Recording the same evidence twice announces
  `NO_IMPROVEMENT` rather than passing silently — a duplicate that passed silently would read as a
  broken instrument. REGIONS: `read`, `copy adds`, `copy improves`, `copy changes nothing`. Pinned by
  `MeasurementLogTest#evidenceIsNeverConsumedByReadingOrCopying`. FOR: maintainer 2026-09-01, the
  ruling that a measurement crystal is a permanent key that can never be consumed and whose copies
  must be freely makeable — one lost crystal must not kill a technology line.
- **INV-MSR-04 [T][SYS] The wire preserves every distinction.** A record's trip through item NBT
  returns it equal in every field, and the two absences survive as absences: a condition with no
  value reads back as none-here (never zero), a condition with no stated uncertainty reads back as
  unstated (never zero) — written and read through `hasKey`, never through an accessor's
  absent-value default (`MeasurementCondition.java:147-170`, `MeasurementRecord.java:137-188`). A
  missing `heldMeasurements` key reads as an empty holder, so a freshly crafted carrier carries
  none. REGIONS: `value absent`, `uncertainty unstated`, `measured`, `exact`, `empty holder`. Pinned
  by `MeasurementLogTest#theWirePreservesEveryDistinction`.
- **INV-MSR-05 [T][SYS] One key, one definition.** The holder refuses to hold one quantity key under
  two definitions — the same key with a different unit or staleness class is a vocabulary conflict,
  and merging the two would silently compare numbers in different units — by throwing
  `IllegalArgumentException` on the live path (`MeasurementLog.java:206-215`); the load path keeps
  the first and skips the rest for that key, which only hand-edited or cross-build NBT can reach,
  because production never writes a conflict (`MeasurementLog.java:217-229`). REGIONS: `live conflict`,
  `stored conflict`. Pinned by `MeasurementLogTest#oneKeyOneDefinition`. FOR: BODY-17 —
  two vocabularies for one thing never merge.
- **INV-MSR-06 [T][BEH] A count transfer never costs evidence.** The data bus moves survey-data
  counts through `ItemData#addData`/`removeData`/`setData`, and every one of them writes the count
  storage into the stack's existing compound (`ItemData.java:108-112`) — so a stick that rides the
  bus keeps its held measurements through the transfer. The count write REPLACING the stack's tag
  compound, as it did before the compartment existed, is the one bug this invariant exists to
  forbid. REGIONS: `add`, `remove`, `set`. Pinned by
  `ItemDataCarrierNBTRoundTripTest#dataStickCountWritesNeverWipeHeldMeasurements`.

## Failure modes & edge cases

- An unreadable entry in stored NBT is skipped rather than failing the whole holder
  (`MeasurementLog.readFromNBT`, `MeasurementLog.java:153-171`); an unreadable condition is skipped
  rather than failing its record.
- A staleness class a build does not know falls back to STOCHASTIC — the class that retains every
  sample — and an unreadable kind falls back to RAW_READING, which errs toward re-reduction rather
  than toward trusting a derived value (`MeasurementRecord.java:189-204`); both are cross-build
  recoveries, announced here, that a same-version wire never produces.
- Recording `null` is refused (`Objects.requireNonNull`, `MeasurementLog.java:75`) rather than
  swallowed as no-improvement — a null record is caller error, not duplicate evidence.

## Integration seams

- `IMeasurementCarrier` (`item/IMeasurementCarrier.java`) is the producer's and the consumer's one
  route: a producer hands a record to whatever carrier is inserted, a gate or reduction reads the
  same records back. `recordMeasurement` writes back only when the holder changed.
- The NBT keys are tabled in C1 ("Held-measurement keys"); the lang keys of the readout
  (`msg.measurement.*`) are C7's domain.

## Config surface

None. No knob of this subsystem is configurable — the merge laws are the design, not a tunable.

## Test coverage

`MeasurementLogTest` (unit tier) pins INV-MSR-01..05 on the pure holder;
`ItemDataCarrierNBTRoundTripTest#dataStickCountWritesNeverWipeHeldMeasurements` (unit tier) pins
INV-MSR-06 on the real item stack. The comparator e2e writes raw records onto a carrier through
the player's own hands (`E2ComparatorExpeditionE2ETest#playerFliesHisComparatorIntoTheMagnetotailAndRecordsThere`,
C37 CMP-25), and the reduction that turns raw rows into `DERIVED_COEFFICIENT` records is pinned on
the pure law (C37 CMP-31–CMP-33, `ResponseCoefficientReductionTest`); the analyser's Reduce press
hosts it (planetary-data `MECH-MBM-37`, `PlanetAnalyserResearchContractTest` — the press reads the
input carriers and writes the output carrier through `recordMeasurement`), and the player-path e2e
through the machine remains the slice e2e's leg.

## Open questions

- The reduction's write target is settled: the analyser's Reduce press records its
  `DERIVED_COEFFICIENT` couplings onto the DEDICATED output carrier in its slot 3 — never onto the
  carriers it read (a union copy leaves them intact), never onto a site database (planetary-data
  `MECH-MBM-37`). What remains open is the player-path e2e through the machine: finding the
  evidence, pressing the button in a GUI, carrying the coefficients to a craft — the slice e2e's
  leg.
