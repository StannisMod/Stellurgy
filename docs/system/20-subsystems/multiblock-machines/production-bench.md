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
- `getModules()` — usually just adds a `ModuleProgress` bar; cutting and rolling also add a
  `ModuleRecipeStatus` side panel at local `(178,0)` (`showFluidTank` false on cutting, true on
  rolling) and rolling also adds a `ModuleLiquidIndicator` tank column at `(188,92)` over the
  first input fluid hatch on the server and a per-screen mirror tank of capacity
  `16000 × TileFluidHatch.capacityMultiplier` on the client [V] `TileCuttingMachine.java:75-82`,
  `TileRollingMachine.java:44-61`.

Everything else — recipe matching against `RecipesMachine.getRecipes(<TileClass>.class)`,
ingredient consumption from `itemInPorts`, output to `itemOutPorts`, power draw, and the
`completionTime` countdown to `processComplete()` — is inherited from `TileMultiblockMachine`.
Recipes are keyed by the concrete tile class: `RecipesMachine` is filled by JSON recipe files
(dataloaders subsystem) and by `RecipeHandler` code registration — rolling `ingot*` → plate and
`plate*` → sheet recipes with water `100` mB, `300` ticks, `20`/`200` FE/t (`util/RecipeHandler.java:104-123,200-202`),
and sawmill `LOG`/`LOG2` (meta 0..3 logs and meta 0..1 `LOG2`) → 6 matching `PLANKS` in `80` ticks at
`10` FE/t, 0 fluid, gated by `allowSawmillVanillaWood` (`util/RecipeHandler.java:173-183`). Only
`TileCentrifuge` and `TileChemicalReactor` override `registerRecipes()` to add code-generated recipes.

### MECH-MBM-15 — Recipe → power → completion cycle (shared)
`onInventoryUpdated` finds a matching recipe, sets `powerPerTick`/`completionTime`, flips the
machine running and captures its declared item/fluid inputs into `inputItemStacks`/`inputFluidStacks`;
the libVulpes running-powered tick draws power and increments `currentTime`
until `completionTime`, then `processComplete()` emits outputs, nulls all four batch lists and calls
`onInventoryUpdated` again. Machines are pure functions of
their hatch contents; they persist no bespoke gameplay NBT beyond libVulpes base state (which carries
the batch lists and `recipeReadoutTag()` — live on the server, last pushed `clientRecipeReadout` on the
client; live readout values are pinned by libvulpes `INV-LVP-42`), the one further exception being the
precision assembler's evidence-gate refusals (`gateEvidenceRefusals`, C36), the synced state its screen reads [V]
`TileChemicalReactor.java:122-148`, `TileCentrifuge.java:63-66`,
`TileMultiblockMachine.java:191-206,593-629,752-756`.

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
| `TileCuttingMachine` | 65 | blockCuttingMachine | cuttingMachine | plain bench + recipe status panel (no fluid tank); saw cuts entity above back face (`update` 41–49) |
| `TileElectricArcFurnace` | 98 | blockArcFurnace | — | plain bench |
| `TileElectrolyser` | 64 | blockElectrolyser | — | plain bench |
| `TileLathe` | 66 | blockLathe | — | plain bench |
| `TilePrecisionAssembler` | 136 | blockPrecisionAssembler | - | `IProgressBar`; adds progress module; overrides the machine's `evidenceAdmitted` seam — the first drive's construction gates here (C36) |
| `TilePrecisionLaserEtcher` | 120 | blockPrecisionLaserEngraver | — | plain bench |
| `TileRollingMachine` | 71 | blockRollingMachine | rollingMachine | recipe status panel with tank mB text + liquid indicator on first input fluid hatch (`liquidTankForGui`) |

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

None bespoke — recipe progress and the batch input/output lists (`inputFluids` among them, see
[libVulpes](../libvulpes.md)) live in libVulpes base NBT. The `Lore`/`display` NBT keys the
seam attributes to `TileChemicalReactor` come from a **commented-out** lore block and are inert;
they are not written at runtime. [V] `TileChemicalReactor.java:84-106`.

## Integration seams

- **Recipes**: `RecipesMachine` keyed by tile class; JSON recipes loaded by
  `integration-dataloaders` plus code-registered ore/sawmill recipes in `util/RecipeHandler.java:104-123,173-183,200-202`.
  No test pins the class↔name mapping.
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
`MachineDomainSmokeTest`, `TileMachineDepthRound2Test`. Live cutting and rolling readout values and
single-batch return to idle are pinned under libvulpes `INV-LVP-42` (`MachineLibraryGroupTest`), and
the client side panel and world workpieces under `INV-IVC-09` and `INV-CLR-28`
(`MachineRecipeGuiClientGroupTest`).

## Failure modes & edge cases

None. The registry-scan recipe generation in the chemical reactor is O(items) but runs once at
recipe-load, not per tick.
