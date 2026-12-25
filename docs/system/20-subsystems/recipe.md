---
id: recipe
owns: [recipe/]
entrypoints: [RecipeMachineFactory#getMachine (overridden per class), ProductionRecipeQuery#fromRegisteredTables, ProductionRecipeQuery#find]
depends-on: [multiblock-machines, libvulpes]
depended-by: [satellite]
contracts: [C1, C2, C3, C7]
confidence: high
---

## Purpose

Ten one-method classes that bind Forge's data-driven recipe loader to Stellurgy's
multiblock processing machines. Each is a thin `RecipeMachineFactory` (libVulpes) subclass
whose sole job is to answer "which tile class do the recipes I parse belong to?" via
`getMachine()`. They are the glue between a `data/…/recipes/*.json` file declaring
`"type": "stellurgy:<name>"` and the `RecipesMachine` recipe table keyed by tile class.

`ProductionRecipeQuery` additionally inspects the actual registered static machine,
crafting and furnace declarations for the probe preparation view. It preserves
alternatives, batch sizes, fluids and declared process costs rather than supplying
another price list. Weighted outcomes are read from declarations without rolling
`Recipe#getOutput`. Unsupported dynamic declarations are explicitly outside the index.

## Responsibility boundary

- **Owns**: the 10 `Recipe*` factory classes in `recipe/` and their tile-class binding.
- **Does NOT own**: the recipe-loading engine, JSON parsing, `RecipesMachine` table, and the
  `IRecipeFactory` contract — all libVulpes (foreign, not described here). Does NOT own the
  machine-set registration (`RecipeHandler` in `util/`, owned by util-core), nor the
  machine-processing runtime (owned by multiblock-machines).

## Key types

| class | binds JSON type → tile machine |
|-------|-------|
| `RecipeRollingMachine` | `TileRollingMachine` |
| `RecipePrecisionAssembler` | `TilePrecisionAssembler` |
| `RecipeElectricArcFurnace` | `TileElectricArcFurnace` |
| `RecipeCuttingMachine` | `TileCuttingMachine` |
| `RecipeChemicalReactor` | `TileChemicalReactor` |
| `RecipeElectrolyser` | `TileElectrolyser` |
| `RecipeCrystallizer` | `TileCrystallizer` |
| `RecipePrecisionLaserEtcher` | `TilePrecisionLaserEtcher` |
| `RecipeCentrifuge` | `TileCentrifuge` — **not registered** (see MECH-RCP-02) |
| `RecipeLathe` | `TileLathe` — **not registered** (see MECH-RCP-02) |

Every class body is identical: override `getMachine()` to return one `Tile*.class` literal
(e.g. `RecipeCentrifuge.java:9-11`). No other state or behaviour.

## Mechanics

**MECH-RCP-01 — factory binds recipe JSON to a tile machine.**
Trigger: Forge resource load reads `assets/stellurgy/recipes/_factories.json`, which
maps a short id (e.g. `"rollingmachine"`) to a fully-qualified factory class name
(`_factories.json:3-10`). State: Forge instantiates the factory and calls it for every recipe
whose `"type"` is `stellurgy:<id>`; the parsed recipe is filed under the tile class the
factory's `getMachine()` names. Effect: authoring a JSON recipe of that type routes it to the
correct machine's recipe list. 8 ids are wired: rollingmachine, precisionassembler,
electricarcfurnace, cuttingmachine, chemicalreactor, electrolyser, crystallizer,
precisionlaseretcher (`_factories.json:3-10`). Actual JSON usage observed for 7 of the 8
(crystallizer recipes come from auto-gen/XML instead). [V] `_factories.json:2-11`

**MECH-RCP-02 — two factory classes are unreachable.**
`RecipeCentrifuge` and `RecipeLathe` exist and pass the mapping test, but neither appears in
`_factories.json`. Forge therefore has no id → class entry for them, so no `stellurgy:centrifuge`
or `stellurgy:lathe` JSON recipe type can resolve. In production these two classes are
instantiated by nothing (grep: only the unit test and their own defs reference them). Centrifuge
and lathe processing recipes are instead supplied via XML (`RecipeHandler.registerXMLRecipes`,
`util/RecipeHandler.java:49,52`) and auto-gen (`util/RecipeHandler.java:100`). [V] absence in
`_factories.json:2-11`; `Stellurgy.java:488-497` registers the tiles but not via these factories.

## State & persistence

Factory classes remain stateless. Query results are immutable declaration captures;
their NBT snapshots carry input variants, output batches/probabilities, known personal
stock counts and optional declared time/energy. They are transient viewer replies,
not a persisted recipe database. Native controller identity is a displayable item,
not an extra save-stable recipe id. C1/C2 own the
preparation reply shape and transport. Refresh reads the current tables again.

## Integration seams

- **C7 / asset**: `assets/stellurgy/recipes/_factories.json` — the id → factory-class map.
  The 8 short ids AND the 8 fully-qualified class-name strings are both contractual: renaming a
  factory class without updating this file, or changing an id, silently breaks every recipe JSON
  of that type. [V] `_factories.json:3-10`
- **C3 / naming**: the recipe-`type` tokens `stellurgy:<id>` in data files must match the
  ids above verbatim. Observed live types: chemicalreactor, cuttingmachine, electricarcfurnace,
  electrolyser, precisionassembler, precisionlaseretcher, rollingmachine. [V] recipe JSON `type` scan.
- **Upstream tile binding**: each `getMachine()` returns a `tile/multiblock/machine/Tile*` class
  (multiblock-machines). The same tiles are separately registered for recipe storage in
  `Stellurgy.java:488-497` and for XML loading in `util/RecipeHandler.java:43-53`.

## Config surface

None. No `StellurgyConfiguration` flag gates these factory classes. (The *content* generated in
`RecipeHandler` is config-gated — `allowSawmillVanillaWood`, `allowMakingItemsForOtherMods` —
but that logic lives in util-core, not here.)

## Invariants

- **INV-RCP-05 [T][BEH] Recipe inspection describes the registered declaration.** A static recipe
  query selects by output item/metadata (including declared ingredient wildcards), preserves input
  alternatives, amounts, fluids, output batch and declared machine time/energy. It reads weighted
  output declarations without rolling the machine's random output. A new query reflects changed
  declarations; a previously captured result does not change underneath its viewer. No separate
  catalogue supplies prices. Unsupported dynamic declarations remain explicitly outside the result.
  FOR: the ratified preparation interface exposes native production routes with optional JEI.
  Domain laws: `ProductionRecipeQueryTest#aCapturedPriceFollowsTheDeclarationAndUsesWholeBatches`
  and `ProductionRecipeQueryTest#metadataAndDeclaredRandomOutcomesDoNotBecomeADifferentProductOrAGuarantee`.
  Actual registry-to-client handoff is pinned by
  `SatelliteClientGroupTest#bPreparationReadsNativeRecipesAndDatedPersonalStock`.
- **INV-RCP-06 [T][BEH] Stock counts name their inspected inventory.** A displayed variant count
  includes only matching stacks in the supplied inventory, including relevant metadata/tags; missing
  stock is zero and a view never mutates it. Per-ingredient counts are not an allocation or a verdict
  that the whole recipe can run, especially when alternatives overlap. A fixed-output request uses
  whole batches and shows its surplus; random output cannot claim a guaranteed batch count.
  FOR: no invisible base-wide inventory and no fabricated manufacturing price. Domain laws:
  `ProductionRecipeQueryTest#aCapturedPriceFollowsTheDeclarationAndUsesWholeBatches` and
  `ProductionRecipeQueryTest#craftingStockRetainsNbtPredicatesInsideAnAlternative`.
  Actual player-inventory/client wiring is pinned by
  `SatelliteClientGroupTest#bPreparationReadsNativeRecipesAndDatedPersonalStock`, including
  a nearby stocked chest that must not change the personal count.

- **INV-RCP-01 [V][BEH]** Each `Recipe*.getMachine()` returns exactly its matching `Tile*` class and
  never null — one literal per class (`recipe/RecipeCentrifuge.java:9`, `RecipeLathe.java:9`, …, ten
  files). No test catches a wrong-tile typo.
- **INV-RCP-02** — retired.
- **INV-RCP-03 [V][SYS]** Only factory ids present in `_factories.json` are loadable; the class set
  is a strict superset of the registered set. `_factories.json:2-11`. FOR: INV-RCP-01.
- **INV-RCP-04** — retired.
- **INV-RCP-07 [T][SYS]** Static recipe JSON format and factory binding law. Every recipe JSON Forge's
  recipe loader visits under `src/main/resources/assets/*/recipes/` (excluding entries relative to
  `recipes/` starting with `_`) is one strict JSON object with no trailing content and carries a
  non-empty string `type` that resolves (lowercased, `<folder domain>:` prepended when it has no colon)
  to one of Forge's four built-in recipe factory ids (`minecraft:crafting_shaped`,
  `minecraft:crafting_shapeless`, `forge:ore_shaped`, `forge:ore_shapeless`) or to a `recipes` key of
  that domain's `_factories.json` (`test/contract/AssetBindingsCheck.java:102-104,973-1075`). Each
  `recipes` entry in `_factories.json` names a non-empty class whose production `.java` file exists and
  names `RecipeMachineFactory` or `IRecipeFactory` (`test/contract/AssetBindingsCheck.java:1091-1128`).
  A `crafting_shaped` recipe has `1..3` pattern rows of uniform width `1..3`, single-character non-space
  `key` symbols equal to the non-space pattern symbols in both directions, and `result.item` as a
  non-empty string; a `crafting_shapeless` recipe has `1..9` `ingredients` and `result.item`; a custom
  machine factory recipe carries numeric `time` and `energy`
  (`test/contract/AssetBindingsCheck.java:973-1075`). This law does not claim that OreDictionary names
  resolve, item ids exist, or FML-time recipe execution succeeds. Multi-root recipe files are refused:
  the corpus check passes an empty debt map to `applyDebt` (`test/unit/AssetBindingsContractTest.java:600`),
  which fails on any violation, a clean-listed entry or a blank reason
  (`test/contract/AssetBindingsCheck.java:451-476`), pinned by synthetic ratchet checks
  (`test/unit/AssetBindingsContractTest.java:712-718`).
  REGIONS: `clean corpus`, `bad syntax or trailing root`, `bad shaped or shapeless shape`, `unregistered type or factory`, `debt ratchet`.
  FOR: maintainer ruling 2026-12-25 «принимаю» on the Part B proposal block whose header he quoted verbatim, covering static recipe JSON format and factory-binding checkers, and maintainer ruling 2026-12-24 «при правках моделей и прочих ресурсов НЕ требуется запускать клиентские тесты, достаточно чекера корректности формата» (gloss: resource deltas are verified by static format and binding checkers, never by client or server boots).
  Pinned by `unit/AssetBindingsContractTest#packagedRecipeJsonMatchesItsFactoryAndShape` and
  `unit/AssetBindingsContractTest#recipeFormatCheckerRefusesPlantedDefects`.

## Failure modes & edge cases

- Renaming a `Tile*` class updates the factory (it imports the class); a wrong-tile typo silently misroutes recipes — nothing guards it.
- Renaming a `Recipe*` class or its package without editing `_factories.json` breaks JSON recipe
  loading for that machine with no compile error — the string reference is only in the asset.
- Machine set is declared in four places that must stay in sync (this subsystem's 10 classes,
  `_factories.json`'s 8 ids, `Stellurgy.registerMachine` ×10, `RecipeHandler.registerXMLRecipes`
  ×11 incl. `BlockSmallPlatePress`). MECH-RCP-02's dead classes are exactly a drift between them.

## Test coverage

- INV-RCP-01 → none: the invariant is `[V]` above. The per-machine recipe e2e classes still exercise the
  routing end to end for the machines they build.
- INV-RCP-07 → `unit/AssetBindingsContractTest#packagedRecipeJsonMatchesItsFactoryAndShape` and
  `unit/AssetBindingsContractTest#recipeFormatCheckerRefusesPlantedDefects` (`testUnit`, plain JVM).

## Open questions

- Are `RecipeCentrifuge`/`RecipeLathe` intended future JSON support, or leftover dead code? The
  test pins them but the asset never wires them.
- Confirm Forge's exact behaviour for an unregistered recipe `type` id (hard error vs
  skipped) in this MC/Forge version — not reproduced in-repo.
