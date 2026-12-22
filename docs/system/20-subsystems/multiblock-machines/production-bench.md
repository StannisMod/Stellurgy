# Production Bench (machine/)

Part of [multiblock-machines](./00-overview.md). Ten controller tiles in
`tile/multiblock/machine/`, all subclasses of libVulpes `TileMultiblockMachine`. Catalogue doc:
the shared recipe/power cycle is described once, then one table row per machine.

## Shared pattern

Each bench machine is a thin subclass. It supplies:
- `getStructure()` — the block template,
- `getMachineName()` — the block's localized name,
- `getSound()` / `getSoundDuration()` — `AudioRegistry` entry,
- `getRenderBoundingBox()`, `shouldHideBlock()`,
- `getModules()` — usually just adds a `ModuleProgress` bar.

Everything else — recipe matching against `RecipesMachine.getRecipes(<TileClass>.class)`,
ingredient consumption from `itemInPorts`, output to `itemOutPorts`, power draw, and the
`completionTime` countdown to `processComplete()` — is inherited from `TileMultiblockMachine`.
Recipes are keyed by the concrete tile class and are loaded from JSON by the dataloaders
subsystem; only `TileCentrifuge` and `TileChemicalReactor` override `registerRecipes()` to add
code-generated recipes.

### MECH-MBM-15 — Recipe → power → completion cycle (shared)
`onInventoryUpdated` finds a matching recipe, sets `powerPerTick`/`completionTime`, flips the
machine running; the libVulpes running-powered tick draws power and increments `currentTime`
until `completionTime`, then `processComplete()` emits outputs. Machines are pure functions of
their hatch contents; they persist no bespoke gameplay NBT beyond libVulpes base state — the one
exception is the precision assembler's evidence-gate refusals (`gateEvidenceRefusals`, C36), the
synced state its screen reads. [V]
`TileChemicalReactor.java:122-148`, `TileCentrifuge.java:63-66`.

## Catalogue

- **INV-MBM-26 [T][BEH] Probe parts are made by native processing.** The precision assembler consumes
two silicon wafers, one basic circuit and one copper plate to make one two-channel dosimeter in
500 ticks at 60 FE/t. The rolling machine consumes one aluminium plate and 100 mB water to make two
ordinary aluminium sheets in 300 ticks at 20 FE/t. A sheet serves as passive radiation shielding
when installed in a satellite; no distinct screen item or forming die is required. Normal output
blocking, insufficient inputs and power requirements apply. The aluminium sheet recipe REPLACES
the original one-sheet route; there is no second process with the same input signature.
The default aluminium balance is about 299.9997 kg to 295.8012 kg of sheets, with the
remaining 4.1985 kg (approximately 1.4%) discharged as fabrication waste, not recoverable inventory. These are batch
prices and their consequences, not a closed chemistry/water loop. FOR: maintainer 2026-11-04,
*"Принимаем: одна пластина на два экрана с технологической потерей 1,4%"* and the accepted dosimeter
manufacturing proposal. `[V]` `recipes/satellitedosimeter.json`,
`RecipeHandler#createAutoGennedRecipes`. Aluminium's profile is 54778 ml per sheet;
other materials keep their previous stock-resolution behaviour and processing costs.
Pinned by `ProbeManufacturingGroupTest#nativeMachinesProduceTheDosimeterAndShieldingSheet`
(real hatches, ordinary power input and powered cycles). This is not the survival procurement/launch path.

| tile | sloc | block name | sound | special behaviour |
|------|-----:|------------|-------|-------------------|
| `TileCentrifuge` | 134 | blockCentrifuge | electrolyser | `registerRecipes` builds a lava→nugget recipe from `lavaCentrifugeOutputs` (ore-dict:chance), fixed `lavaCentrifugeTime`/`Power`, enriched-lava→lava fluid |
| `TileChemicalReactor` | 239 | blockChemicalReactor | rollingMachine | MECH-MBM-16 suit-seal recipe generation; ungated |
| `TileCrystallizer` | 84 | blockCrystallizer | crystallizer | MECH-MBM-17 gravity gate |
| `TileCuttingMachine` | 80 | blockCuttingMachine | — | plain bench |
| `TileElectricArcFurnace` | 98 | blockArcFurnace | — | plain bench |
| `TileElectrolyser` | 64 | blockElectrolyser | — | plain bench |
| `TileLathe` | 66 | blockLathe | — | plain bench |
| `TilePrecisionAssembler` | 136 | blockPrecisionAssembler | - | `IProgressBar`; adds progress module; overrides the machine's `evidenceAdmitted` seam — the first drive's construction gates here (C36) |
| `TilePrecisionLaserEtcher` | 120 | blockPrecisionLaserEngraver | — | plain bench |
| `TileRollingMachine` | 72 | blockRollingMachine | rollingMachine | plain bench |

### MECH-MBM-16 — Chemical reactor suit-seal recipes
`registerRecipes` (unconditional) scans the whole item registry and, for every `ItemArmor`
that is not already an `ItemSpaceArmor`, generates a recipe that consumes the armour +
`blockPipeSealer` + titanium-aluminide sheet (+ a pressure tank for chestplates) and outputs the
same armour enchanted with `enchantmentSpaceProtection`. `reloadRecipesSpecial` re-derives that
special set idempotently after a recipe reload, dropping any removed by other mods. Ingredient
consumption is custom (`consumeItemsSpecial`) so the enchant is applied to the actual input stack;
it takes exactly the slots the recipe check claimed (`takeClaimedItems`) and drains
the fluids. [V] `TileChemicalReactor.java:49-204`. The precision laser etcher starts
through the base claim and keeps its lens by `consumesIngredient` (libvulpes MECH-LVP-07).

### MECH-MBM-17 — Crystallizer gravity gate
`isGravityWithinBounds()` returns true unless `crystalliserMaximumGravity != 0` **and** the local
dim's `gravitationalMultiplier ≥ crystalliserMaximumGravity`. `onRunningPoweredTick` only advances
when within bounds (so a high-gravity world stalls it), and the GUI shows a "gravity too high"
line. [V] `TileCrystallizer.java:54-78`.

## State & persistence

None bespoke — recipe progress lives in libVulpes base NBT. The `Lore`/`display` NBT keys the
seam attributes to `TileChemicalReactor` come from a **commented-out** lore block and are inert;
they are not written at runtime. [V] `TileChemicalReactor.java:84-106`.

## Integration seams

- **Recipes**: `RecipesMachine` keyed by tile class; JSON recipes loaded by
  `integration-dataloaders`. No test pins the class↔name mapping.
- **→ atmosphere-oxygen**: chemical reactor outputs the `enchantmentSpaceProtection` enchant; no
  flag gates its suit recipes.
- **→ dimension-planets**: crystallizer reads `gravitationalMultiplier`.

## Config surface

Config: see `C4-config-surface`.

## Invariants

- **INV-MBM-13** [T][BEH] A centrifuge and a crystallizer run a full recipe end-to-end producing the
  expected output. `CentrifugeRecipeEndToEndTest`, `CrystallizerRecipeEndToEndTest`. Pinned by `CentrifugeRecipeEndToEndTest#centrifugeRunsFirstRegisteredRecipe`, `CrystallizerRecipeEndToEndTest#crystallizerRunsFirstRegisteredRecipe`.
- **INV-MBM-14** [T][BEH] `reloadRecipesSpecial` is idempotent: it removes the prior special set before
  regenerating, so repeated reloads never duplicate suit recipes. `TileChemicalReactor.java:61-81`.
  Pinned by `ChemicalReactorSpecialReloadTest#repeatedSpecialReloadsNeitherDuplicateNorLoseRegisteredRecipes`:
  repeated calls preserve the actual complete recipe multiset, including ingredient alternatives,
  declared chance outputs, fluids and costs. The recipe registry also replaces matching ingredients,
  independently protecting against duplicates (`RecipesMachine.java:302-304`).
- **INV-MBM-15** [T][BEH] The crystallizer's gravity gate blocks *accrual* (`onRunningPoweredTick`),
  not merely the GUI text. `TileCrystallizer.java:62-67`.
  Pinned by `CrystallizerRecipeEndToEndTest#theGravityLimitGatesActualPoweredRecipeAccrual`:
  a supplied registered recipe reaches actual powered ticks; limits below or equal to local
  gravity stop progress, a higher limit permits it, and zero disables the gate.

## Test coverage

`CentrifugeRecipeEndToEndTest`, `CrystallizerRecipeEndToEndTest`, `MachineRecipeEndToEndKit`,
`MachineDomainSmokeTest`, `TileMachineDepthRound2Test`

## Failure modes & edge cases

None. The registry-scan recipe generation in the chemical reactor is O(items) but runs once at
recipe-load, not per tick.
