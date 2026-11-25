# util-core / Mass & weight

Parent: [00-overview.md](./00-overview.md) · Files: `WeightEngine.java` (643),
`IWeighted.java` (6)

Resolves the **mass in kilograms** of any block, item, fluid or tile-entity. One block is one
cubic metre, so a table entry doubles as that material's density in kg/m³, and a fluid entry is
kilograms per millibucket. Nothing here is a weight — gravity is applied where a force is needed
(`StatsRocket.weightNewtons`), never baked into the table. Single enum singleton
a `final` class (not an enum singleton — there is no `WeightEngine.INSTANCE`) over a
player-editable Gson file `config/advRocketry/weights.json`: the mod holds ONE instance, reached by
`Stellurgy.weights()`, written once in `postInit` (a second write throws) and only read after, lifetime the
process (`Stellurgy.java:330-341,1365-1368`). `WeightEngine.fromJson(json)` builds a file-less engine of its
own for a test or probe, so no caller needs to reach the game's table to try a different one.

**Denominated in kilograms**: every table is 5000 times its per-block figure and there is no
`weightMaterialScale`. The class and method names still say "weight" — deliberately, because
the player-facing config keys (`advancedWeightSystem*`) do too, so renaming half of it would read worse
than renaming neither. C10 STAT-6 carries the full number table.

## Key types

| type | role |
|------|------|
| `WeightEngine` (final class, one instance held by the mod: `Stellurgy.weights()`) | mass resolver + JSON table store |
| `IWeighted` | one-method `float getWeight()` marker for objects that self-weigh — returns a MASS in kg despite the name; `SatelliteProperties` exposes configured complete hardware mass |

## Mechanics

- **MECH-WGT-01 — resolution chain (per single item, first hit wins).**
  `individual` map → `byRegex` (ordered, first regex match) → Stellurgy component specials
  (fuel-tank / motor / pressure-tank / guidance / satellite-hatch by block class or
  registry name) → block `Material` table → recognised non-block material stock
  (OreDictionary substance/meta and shape volume from `ThermalMaterials`) → global `fallback`. Every tier is an
  absolute in kilograms; there is no multiplier left anywhere in the chain, `weightMaterialScale`
  having been removed. `WeightEngine.java:90-140`.
- **MECH-WGT-02 — NOT memoised.** `resolveUnitWeight` resolves the chain afresh
  on every call; there is no cache of unit weights by registry name — a cache that a table mutation
  had to remember to clear would be a second copy of the answer. `getWeight(stack)` multiplies the unit weight by `stack.getCount()`.
  `WeightEngine.java:92-111`.
- **MECH-WGT-03 — fluid weight.** `perMb` from `fluids` map (default `fluidFallback`)
  × amount × `fuelMassScale`. `WeightEngine.java:171-178`.
- **MECH-WGT-04 — tile-entity weight.** Sums `getWeight` over every item-handler slot and every
  fluid-tank content of the TE's capabilities, times `contentMassScale`, added to the TE's own block
  weight. Unconditional; the scale is the only knob and it reaches content alone
  (`WeightEngine#getTEWeight`).
  A satellite hatch delegates its assigned satellite or packed structure to its
  own complete-content reader instead of also weighing the generic item shell;
  ordinary bare items retain the normal per-item resolver (INV-WGT-11).
- **MECH-WGT-05 — JSON load/seed/save.** `load()` reads the five tables
  (`individual`, `byRegex` [LinkedHashMap, order preserved], `fluids`, `materials`,
  scalars `fallback`/`fluidFallback`); missing file → `seedDefaults()` + `save()`; parse
  failure → defaults + warn. `materials` empty ⇒ built-in 26-entry default table.
  `WeightEngine.java:350-405, 468-495`. The toughness and ablation columns load and save the
  same way, from the same file, and an older file missing its keys simply seeds the defaults.

- **MECH-WGT-06 — schema version.** `save()` writes `formatVersion: 2` (`FORMAT_VERSION`, `WeightEngine.java:61,538`); `load()`
  refuses any file whose version differs, renames it to `weights.json.v<n-1>.bak` and reseeds
  defaults. A v1 file holds the pre-kilogram numbers and reading those as kilograms makes every
  hull ~5000x too light; they cannot be converted automatically, because an entry may be a
  material default or a deliberate absolute and only its author can tell which. If the rename
  fails, defaults are used in memory and the file is left untouched.
  **The retire happens AFTER the reader closes**, not inside `load()`'s try-with-resources:
  Windows refuses to rename an open file, so the version check sets a flag and the rename runs
  once the resource is released (`WeightEngine.java:405-406,490-496`). [V][T]
  `WeightEngineUnitTest.aTableFromAnotherSchemaIsSetAsideRatherThanRead` (`:86`) asserts the backup EXISTS, not merely that the
  stale values were ignored.

- **MECH-WGT-07 — toughness, a second column over the same keys.** `getToughness(block)`
  resolves by the same chain as weight (`toughnessIndividual` → `toughnessByRegex` →
  `toughnessMaterials` → `toughnessFallback`), so a pack that has tuned one has half the
  work done for the other. It answers a different question — what a block costs to *damage*
  rather than what it *masses* — and is spent by the structural-damage engine.
  **Air and anything unrecognised resolve to the fallback, not to zero**: a block that cost
  nothing to break would let one shot walk an entire hull. Unlike weight it is not memoised
  and not scaled by `weightMaterialScale`. `WeightEngine.java:170-200` [V]

- **MECH-WGT-08 — ablation, a THIRD column, and the only sparse one.** `getResistance(block,
  kind)` answers mechanical toughness for every kind except the thermal ones (`THERMAL`,
  `BEAM`); for those it resolves `ablationIndividual` → `ablationByRegex` and, finding
  neither, DERIVES the figure from the block's toughness times
  `ablationResistanceFactor`. There is deliberately no material tier and no separate
  fallback: the table only ever has to name the blocks whose two channels genuinely
  disagree, so "no row" is the normal case rather than a gap.
  `WeightEngine.java:242-259` [V]

## State & persistence

Not world NBT — an external config file `config/advRocketry/weights.json`: four weight JSON
objects + two scalars, three toughness objects + one scalar, and two ablation objects. Every
one of the twelve is both read and written; `save()` rewrites the whole file, so a column
that `load()` reads and `save()` omits is not "left alone" but LOST the first time anything
saves. Round-trip pinned column-by-column by test (below) rather than by a hand-picked
key, because the column that goes missing is by definition the one nobody put on a list.
Every regex column (`byRegex`, `toughnessByRegex`, `ablationByRegex`) is a `LinkedHashMap`:
matching is first-match-wins, so the order a pack writes its patterns in IS the precedence
between two patterns that both match.

## Invariants

- **INV-WGT-11 [T][SYS] Satellite cargo is counted once.** A satellite hatch's
  contents carry the complete configured satellite or packed-structure mass,
  replacing the generic item fallback rather than adding to it. Bare items still
  carry their ordinary item mass. The assembler scan, packed stat recalculation
  and packed mass recalculation obtain that content through the same weight
  provider. `contentMassScale` reaches the complete held contents once; the
  hatch's own block mass remains separate. FOR: MECH-WGT-04 and full payload
  accounting during classic delivery.
  Pinned by `WeightSystemTest#aSatelliteHatchCarriesItsCompletePayloadExactlyOnce`
  and the independently weighed loaded releases in `EconomicProbeExpeditionE2ETest`.

- **INV-WGT-10 [T][BEH] Recognised stock has its substance's mass.** Without an explicit item or regex
  override, non-block stock items are priced by their actual OreDictionary material and shape:
  density times volume. Different material metadata of one product item must not share a mass;
  stack counts scale the result once. Explicit configured overrides still take precedence, and the
  aluminium sheet's shielding mass follows that same stock profile. FOR: maintainer 2026-11-04 accepted one aluminium
  plate to two 147.9 kg screens with 1.4% fabrication loss; a generic 500 kg fallback cannot price
  the corresponding material bill. `[V]` `WeightEngine#componentOrMaterialWeight`.
  Pinned by `WeightSystemTest#stockMassUsesItsSubstanceAndKeepsExplicitOverrides`.

- **INV-WGT-01 [V][BEH]** Empty stack or null registry name ⇒ weight `0`.
  `WeightEngine.java:86-88`.
- **INV-WGT-02 [V][SYS]** `individual` override survives a JSON save→load round-trip.
  `WeightEngine.java:546` write, `:420` read. FOR: save format: weight config file.
- **INV-WGT-03 [T][BEH]** Fluid weight is strictly positive and linear in amount, and scales
  with `fuelMassScale` — decided in `WeightEngine#getWeight(Fluid, float)`, the table's mass times the scale
  (`WeightEngine.java:315-317`). `test/unit/WeightEngineUnitTest.java:43,61`. (Every test builds its own engine
  from `WeightEngine.fromJson` / a temp file, so none reaches the mod's table.) Pinned by `WeightSystemTest#fluidWeightUsesFallbackAndFuelScale`.
- **INV-WGT-04 [T][BEH]** `seedDefaults` populates a non-empty material table.
  `test/unit/WeightEngineUnitTest.java:77`; server-side weight system pinned by
  `test/server/WeightSystemTest.java`. Pinned by `WeightEngineUnitTest#seedDefaultsPopulatesMaterialTable`.
- **INV-WGT-05 [V]** Component masses (tank/motor/pressure/guidance/hatch) are `tunable`
  constants. Values (1000 / 10 000 / 25 000 / 9000 / 25 000 kg) are balance numbers and are not
  pinned here — but the motor mass and `BlockRocketMotor`'s thrust rating are **jointly**
  calibrated (C10 STAT-6) — and no test pins that pairing.
- **INV-WGT-06 [V]** Regex rules that fail `Pattern.compile` are silently skipped and do
  not abort resolution. `WeightEngine.java:291-299` (no test).
- **INV-WGT-07 [T][SYS]** Every column the file declares survives a save→load cycle carrying its
  value `[V]` (`WeightEngine.java:534-565`, `save()` writes the columns `read` loads), and every regex column comes back in the order it was written.
  `WeightEngineUnitTest#aRegexColumnKeepsThePackSOrderAcrossASave` (`:113`). Pinned by `WeightEngineUnitTest#aRegexColumnKeepsThePackSOrderAcrossASave`. FOR: save format: weight config file.
- **INV-WGT-08 [T][SYS]** A config file that cannot be read leaves no column carrying the previous load's rows — a column
  the reset forgot would let a broken file silently inherit half of the file before it.
  `WeightEngineUnitTest#aConfigThatCannotBeReadLeavesNoColumnBehind` (`:164`). FOR: save format: weight config file.

## Failure modes & edge cases

- A material with no entry in `MATERIAL_NAMES` maps to `"UNKNOWN"`, misses the `materials`
  table, and falls through to `fallback` (500 kg).
- The chain is keyed only by registry name: two ItemStacks differing solely by NBT
  or meta resolve to the same weight (intended — weight is per registry name; this held for the
  deleted cache and holds for the uncached chain, `WeightEngine.java:92-100`).

## Integration seams

Registry names hard-coded as component discriminators: `stellurgy:guidancecomputer`,
`stellurgy:loader` (C3). No packets, no world NBT, no events.

## Config surface

| flag | mechanic | full-disable path |
|------|----------|-------------------|
| `fuelMassScale` (double) | MECH-WGT-03 | fluid contribution → 0 at scale 0 |
| `contentMassScale` (double, default 1.0, ≥ 0) | MECH-WGT-04 | multiplies held content only; 0 ⇒ inventory contents weigh nothing |

## Test coverage

`WeightEngineUnitTest` (unit round-trip/scale) + `WeightSystemTest` (server). See INV
tags above.

## Open questions

- Regex-skip (INV-WGT-06) is untested; a malformed user regex degrades silently.
