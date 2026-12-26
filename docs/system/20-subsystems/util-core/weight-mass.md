# util-core / Mass & weight

Parent: [00-overview.md](./00-overview.md) · Files: `WeightEngine.java` (the Minecraft-facing
shell), `WeightTables.java` (the name-keyed tables and their JSON codec, in the pure module root
`src/pure/java`), `IWeighted.java`

Resolves the **mass in kilograms** of any block, item, fluid or tile-entity. One block is one
cubic metre, so a table entry doubles as that material's density in kg/m³, and a fluid entry is
kilograms per millibucket. Nothing here is a weight — gravity is applied where a force is needed
(`StatsRocket.weightNewtons`), never baked into the table. Single enum singleton
a `final` class (not an enum singleton — there is no `WeightEngine.INSTANCE`) over a
player-editable Gson file `config/advRocketry/weights.json`: the mod holds ONE instance, reached by
`Stellurgy.weights()`, written once in `postInit` (a second write throws) and only read after, lifetime the
process (`Stellurgy.java:330-341,1372-1375`). `WeightEngine.fromJson(json)` builds a file-less engine of its
own for a test or probe, so no caller needs to reach the game's table to try a different one.
The tables themselves — the name-keyed rows, their JSON round-trip and the questions a NAME can
ask — live in `WeightTables.java`, in the mod's pure module root (`src/pure/java`): `WeightEngine` is the
Minecraft-facing half that knows a Fluid,
an ItemStack, a Block or a tile entity, works out what it is named and asks the tables.

**Denominated in kilograms**: every table is 5000 times its per-block figure and there is no
`weightMaterialScale`. The class and method names still say "weight" — deliberately, because
the player-facing config keys (`advancedWeightSystem*`) do too, so renaming half of it would read worse
than renaming neither. C10 STAT-6 carries the full number table.

## Key types

| type | role |
|------|------|
| `WeightEngine` (final class, one instance held by the mod: `Stellurgy.weights()`) | the Minecraft-facing resolver: Fluid/ItemStack/Block/tile-entity → its name → `WeightTables`; the component specials, the config scaling and the capability sums |
| `WeightTables` (pure module root) | the name-keyed mass / propellant / toughness / ablation rows `weights.json` writes, their JSON codec, and the lookups a name can ask (row density, molar mass, monopropellant v_e, pair) |
| `IWeighted` | one-method `float getWeight()` marker for objects that self-weigh — returns a MASS in kg despite the name; `SatelliteProperties` exposes configured complete hardware mass |

## Mechanics

- **MECH-WGT-01 — resolution chain (per single item, first hit wins).**
  `individual` map → `byRegex` (ordered, first regex match) → Stellurgy component specials
  (fuel-tank / motor / pressure-tank / guidance / satellite-hatch by block class or
  registry name) → block `Material` table → recognised non-block material stock
  (OreDictionary substance/meta and shape volume from `ThermalMaterials`) → global `fallback`. Every tier is an
  absolute in kilograms; there is no multiplier left anywhere in the chain, `weightMaterialScale`
  having been removed. `WeightEngine.java:100-158` — the name-keyed tiers' rows themselves live in
  `WeightTables` (pure root), read through its package-private column accessors.
- **MECH-WGT-02 — NOT memoised.** `resolveUnitWeight` resolves the chain afresh
  on every call; there is no cache of unit weights by registry name — a cache that a table mutation
  had to remember to clear would be a second copy of the answer. `getWeight(stack)` multiplies the unit weight by `stack.getCount()`.
  `WeightEngine.java:91-127`.
- **MECH-WGT-03 — fluid mass and the propellant table.** A fluid's row in `fluids` carries its
  density (kg/m³ of the condensed form), and where it is a propellant its `molarMass` (g/mol) and its
  `monopropellantExhaustVelocity` (m/s); `propellantPairs` lists `(fuel, oxidizer) → exhaustVelocity,
  mixtureRatio` (O/F by mass). Mass per mB is density / 1000 (INV-WGT-09). Every seeded row is a
  measured value with its source beside it in `WeightTables#defaultFluids` / `#defaultPairs`. The
  table is the ONE source of a fluid's mass and propellant data; C10 STAT-32 reads it. The rows
  answer by NAME (`WeightTables#rowDensityOf`, `#molarMassOf`, `#monopropellantExhaustVelocityOf`,
  `#pairOf`), so the table half is pinned with no Minecraft classpath at all
  (`WeightTablesTest#theSeededRowsAnswerByFluidName`).
- **MECH-WGT-04 — tile-entity weight.** Sums `getWeight` over every item-handler slot and every
  fluid-tank content of the TE's capabilities, times `contentMassScale`, added to the TE's own block
  weight. Unconditional; the scale is the only knob and it reaches content alone
  (`WeightEngine#getTEWeight`). A tier-2 craft splits the same holdings in two
  (`WeightEngine#cargoWeight` / `#reactionWeight`, read by `ShipHullMass`): fluids an engine can burn
  are reaction mass at their real mass, never scaled; the rest is cargo under the scale (C10 STAT-41).
  `#massPerMillibucket` is the double-precision mass of one mB (INV-WGT-09), the drain's conversion.
  `#heaviestFluidOf(FuelType)` is the densest fluid a fuel role accepts — what a tank with no fluid
  chosen is weighed full of, by the tier-1 gate (`StatsRocket#withTanksFull`) and the tier-2 assembler
  (`ShipHullMass#frameOfBoxWithTanksFull`) alike (C10 STAT-12, STAT-29).
  A satellite hatch delegates its assigned satellite or packed structure to its
  own complete-content reader instead of also weighing the generic item shell;
  ordinary bare items retain the normal per-item resolver (INV-WGT-11).
- **MECH-WGT-05 — JSON load/seed/save.** `load()` reads the five tables
  (`individual`, `byRegex` [LinkedHashMap, order preserved], `fluids` rows, `propellantPairs`, `materials`,
  scalars `fallback`/`fluidFallbackDensity`); missing file → `seedDefaults()` + `save()`; parse
  failure → defaults + warn. `materials`, `fluids` or `propellantPairs` empty ⇒ the built-in defaults.
  `WeightTables.java:274-470` (the pure module root; `WeightEngine#save` delegates to it). The toughness and ablation columns load and save the
  same way, from the same file, and an older file missing its keys simply seeds the defaults.

- **MECH-WGT-06 — schema version.** `save()` writes `formatVersion: 3` (`WeightEngine#FORMAT_VERSION`, `#save`); `load()`
  refuses any file whose version differs, renames it to `weights.json.v<n-1>.bak` and reseeds
  defaults. A file of another schema states its numbers in other units (an older `fluids` entry was
  kilograms per mB; a v3 row is kg/m³ with propellant data); they cannot be converted automatically,
  because an entry may be a default or a deliberate absolute and only its author can tell which. If the rename
  fails, defaults are used in memory and the file is left untouched.
  **The retire happens AFTER the reader closes**, not inside `load()`'s try-with-resources:
  Windows refuses to rename an open file, so the version check sets a flag and the rename runs
  once the resource is released (`WeightTables.java:341-343,445-470`). [V][T]
  `WeightEngineUnitTest.aTableFromAnotherSchemaIsSetAsideRatherThanRead` (`:86`) asserts the backup EXISTS, not merely that the
  stale values were ignored.

- **MECH-WGT-07 — toughness, a second column over the same keys.** `getToughness(block)`
  resolves by the same chain as weight (`toughnessIndividual` → `toughnessByRegex` →
  `toughnessMaterials` → `toughnessFallback`), so a pack that has tuned one has half the
  work done for the other. It answers a different question — what a block costs to *damage*
  rather than what it *masses* — and is spent by the structural-damage engine.
  **Air and anything unrecognised resolve to the fallback, not to zero**: a block that cost
  nothing to break would let one shot walk an entire hull. Unlike weight it is not memoised
  and not scaled by `weightMaterialScale`. `WeightEngine.java:160-186` [V]

- **MECH-WGT-08 — ablation, a THIRD column, and the only sparse one.** `getResistance(block,
  kind)` answers mechanical toughness for every kind except the thermal ones (`THERMAL`,
  `BEAM`); for those it resolves `ablationIndividual` → `ablationByRegex` and, finding
  neither, DERIVES the figure from the block's toughness times
  `ablationResistanceFactor`. There is deliberately no material tier and no separate
  fallback: the table only ever has to name the blocks whose two channels genuinely
  disagree, so "no row" is the normal case rather than a gap.
  `WeightEngine.java:209-240` [V]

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

- **INV-WGT-01** — retired. It said an empty stack or an item with no registry name weighs `0`
  (`WeightEngine.java:91-97`): an empty stack weighs `0` without the guard, since the unit weight is
  multiplied by a count of 0, and an item with no registry name does not exist in a running game. The guard
  decides nothing a player could see; it is listed under failure modes.
- **INV-WGT-02 [T][V][SYS]** `individual` override survives a JSON save→load round-trip.
  `WeightTables.java:290` write, `:347` read. FOR: save format: weight config file. Pinned by `WeightEngineUnitTest#anIndividualOverrideSurvivesASaveAndALoad`.
- **INV-WGT-03** — retired.
- **INV-WGT-09 [T][SYS]** **A millibucket of any fluid is a litre of its condensed form, and its mass
  is the fluid's density / 1000 kg wherever a fluid is weighed** — a rocket's own tanks and what any
  block holds alike, through one function. The density is the fluid's row in the table's `fluids`
  section (kg/m³), else Forge's `getDensity()` when it is POSITIVE (Forge calls it "completely
  arbitrary" and makes gases negative, so a non-positive one is no density), else the table's
  `fluidFallbackDensity` — and that last answer is ANNOUNCED once per fluid in the log, naming the fluid
  and that its mass is not known. Nothing scales it. REGIONS: `row`, `positive Forge density`,
  `non-positive Forge density`, `fallback`. FOR: maintainer ruling 2026-10-16 ("1a, 2a"). Pinned by
  `WeightEngineUnitTest#aMillibucketWeighsItsDensityOverAThousand`; the name-keyed tiers and the
  fallback's own value, with no Minecraft classpath, by
  `WeightTablesTest#aNameWithNoRowIsLeftToTheFallbackDensityTheFileNames`.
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
- **INV-WGT-04 [T][BEH]** `seedDefaults` populates a non-empty material table.
  `test/unit/WeightEngineUnitTest.java:77`; server-side weight system pinned by
  `test/server/WeightSystemTest.java`. Pinned by `WeightEngineUnitTest#seedDefaultsPopulatesMaterialTable`.
- **INV-WGT-05 [V]** Component masses (tank/motor/pressure/guidance/hatch) are `tunable`
  constants. An empty propellant tank is 10 % of its full contents (1 m³ of its role's fluid:
  hydrazine 102.1, hydrogen 7.08, oxidizer 114.1 kg — a ruled RELATION, real stages run 4-10 %);
  the rest (motor 10 000 / pressure tank 25 000 / guidance 9000 / hatch 25 000 kg) are balance numbers and are not
  pinned here — but the motor mass and `BlockRocketMotor`'s thrust rating are **jointly**
  calibrated (C10 STAT-6) — and no test pins that pairing.
- **INV-WGT-06** — retired.
- **INV-WGT-07 [T][SYS]** Every column the file declares survives a save→load cycle carrying its
  value `[V]` (`WeightTables.java:290-311`, `toJson()` writes the columns `read` loads), and every regex column comes back in the order it was written.
  `WeightEngineUnitTest#aRegexColumnKeepsThePackSOrderAcrossASave` (`:113`). Pinned by `WeightEngineUnitTest#aRegexColumnKeepsThePackSOrderAcrossASave`. FOR: save format: weight config file.
- **INV-WGT-08 [T][SYS]** A config file that cannot be read leaves no column carrying the previous load's rows — a column
  the reset forgot would let a broken file silently inherit half of the file before it.
  `WeightEngineUnitTest#aConfigThatCannotBeReadLeavesNoColumnBehind` (`:164`). FOR: save format: weight config file.
- **INV-WGT-12 [T][SYS] A declared fluid-reaction recipe conserves mass and moles against the fluid
  rows.** Every shipped recipe whose declared inputs and outputs are all fluids states
  whole-millibucket amounts that balance two ways through the rows INV-WGT-09 weighs a millibucket
  by: the kilograms going in equal the kilograms coming out, and each reaction's mole relations
  hold (electrolysis: H2 moles equal H2O moles and O2 moles equal half of them; hydrazine
  synthesis: N2H4 moles equal N2 moles and H2 moles equal twice the N2H4 moles) — each within the
  half-millibucket rounding a whole-number declaration carries: a stream's mass error is at most
  half its row's kg-per-millibucket, and a mole relation's bound is that error divided by the row's
  molar mass, scaled per side. A recipe that creates mass, or produces a fluid whose elements its
  inputs do not carry, fails this whatever its time and energy say. The declared streams are the
  ruled chemistry's own (water in, hydrogen and oxygen out; nitrogen and hydrogen in, hydrazine
  out) — a declaration that renames or swaps a stream is a different reaction and fails the
  relation outright. REGIONS: `electrolysis`, `hydrazine synthesis`. FOR: maintainer ruling
  2026-12-26 selecting the stoichiometric reaction-chain repair (electrolysis 2H2O -> 2H2 + O2,
  hydrazine N2 + 2H2 -> N2H4) over the shipped mass-creating declarations. Pinned by
  `WeightTablesTest#electrolysisConservesMassAndMoles` and
  `WeightTablesTest#hydrazineSynthesisConservesMassAndMoles`.

## Failure modes & edge cases

- An empty stack, or an item whose registry name is null, returns `0` before the chain is consulted
  (`WeightEngine.java:91-97`) — a guard against a broken foreign item, not a rule of the table.
- A material with no entry in `MATERIAL_NAMES` maps to `"UNKNOWN"`, misses the `materials`
  table, and falls through to `fallback` (500 kg).
- The chain is keyed only by registry name: two ItemStacks differing solely by NBT
  or meta resolve to the same weight (intended — weight is per registry name; this held for the
  deleted cache and holds for the uncached chain, `WeightEngine.java:91-110`).

## Integration seams

Registry names hard-coded as component discriminators: `stellurgy:guidancecomputer`,
`stellurgy:loader` (C3). No packets, no world NBT, no events.

## Config surface

| flag | mechanic | full-disable path |
|------|----------|-------------------|
| `contentMassScale` (double, default 1.0, ≥ 0) | MECH-WGT-04 | multiplies held content only; 0 ⇒ inventory contents weigh nothing |

## Test coverage

`WeightEngineUnitTest` (unit round-trip/scale), `WeightTablesTest` (the pure name-keyed half:
seeded rows by name, pair validity, the fallback's value, the codec's round-trip and schema
refusal, and the declared reaction recipes' mass and mole conservation) + `WeightSystemTest`
(server). See INV tags above.

## Open questions

- Regex-skip is untested; a malformed user regex degrades silently.
