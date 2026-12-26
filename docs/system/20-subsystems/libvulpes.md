---
id: libvulpes
owns: [libvulpes/]
entrypoints: [LibVulpes#preInit, LibVulpes#init, LibVulpes#postInit, TileMultiBlock#attemptCompleteStructure, TileMultiblockMachine#onInventoryUpdated, PacketHandler#openChannel, GuiHandler#getServerGuiElement, ContainerModular#detectAndSendChanges, MaterialRegistry#registerOres]
depends-on: [api-public]
depended-by: [multiblock-machines, infrastructure-tiles, satellite, wirelessdata, recipe, items, blocks, inventory-containers, network-wire, client-render, integration-jei, rocket-assembly, space-stations]
contracts: [C1, C2, C3, C4, C5]
confidence: medium
---

# libVulpes — the vendored machine library

`sloc` is the physical line count of `src/main/java/dev/stannismod/stellurgy/libvulpes/` (`wc -l`, 185 files); `source-sha` is
`git rev-parse HEAD:src/main/java/dev/stannismod/stellurgy/libvulpes`. Citations are relative to that root unless the file is
named bare (host, test or Minecraft source, each located by file name). This doc is the **overview level**: it maps the mechanics
other subsystems stand on and says in *Open questions* which areas would need a sub-doc of their own.

## Purpose

libVulpes is the library Advanced Rocketry was built on, imported on 2026-09-29 and folded into Stellurgy's single `@Mod` (it is
no longer a mod: no jar, no container, no `@Instance`). It supplies four things the rest of the mod leans on: the **multiblock
engine** (structure scan, hatch/plug wiring, recipe cycle, power gate), the **modular GUI** (module list → container + screen +
window-property sync), the **packet channel** (one FML channel, one codec, game-thread execution) and the **material registry**
(ores/metals/coils/products). It keeps its own registry domain `libvulpes:` for its blocks, items and assets. The tree is
vendored source, edited in place like the rest of the mod; it is what compiles, not any upstream checkout.

## Responsibility boundary

**Owns:** everything under `libvulpes/`: the multiblock base classes and their blocks/tiles (formation, placeholders, hatches, plugs);
the Forge-energy/Tesla/GT energy adapters and the `IUniversalEnergy` batteries; the recipe registry (`RecipesMachine`), its JSON
factory base and the XML override loader; `PacketHandler`/`BasePacket` and the four libVulpes packets; the modular GUI framework
(`GuiHandler`, `ContainerModular`, `GuiModular`, ~30 `Module*`); `EmbeddedInventory`; the linker and holo-projector items; the
`MaterialRegistry`/`AllowedProducts`/`Material` model and the ore/metal/coil/product blocks and items it creates; the
`libvulpes.cfg` file; the jetpack key relay (`InputSyncHandler`).

**Does NOT own:** the machines that extend these bases (→ [multiblock-machines](./multiblock-machines/00-overview.md),
[infrastructure-tiles](./infrastructure-tiles/00-overview.md), [satellite](./satellite.md)); the packet *payloads* Stellurgy adds on
the channel and their order in `PacketRegistry` (→ [network-wire](./network-wire.md), [C2](../30-contracts/C2-network-wire.md));
the Stellurgy GUI handler that fronts libVulpes' ids (→ [inventory-containers](./inventory-containers.md) `MECH-IVC-01`); the
recipe *data* and the Stellurgy `Recipe*` factories (→ [recipe](./recipe.md)); the shared handler wiring in `Stellurgy.java` (host).
Vendored motor and multiblock component blocks carry non-cube render/light flags per [blocks](blocks.md) `INV-BLK-09` (`libvulpes/block/BlockMotor.java:31,56`, `libvulpes/block/multiblock/BlockMultiBlockComponentVisibleAlphaTexture.java:18,38`) [V]; collision boxes are unchanged.

## Key types

| class | role |
|-------|------|
| `LibVulpes` | lifecycle shim: `preInit`/`init`/`postInit` are driven by the host; creates and registers blocks/items/tiles, the `P/p/I/O/L/l` mappings, the missing-mapping remap, `libvulpes.cfg` |
| `tile/multiblock/TileMultiBlock` | controller base: structure scan, assimilation, deconstruction, port lists, `charMapping` |
| `tile/multiblock/TileMultiPowerConsumer` | controller with a power gate, progress counters, speed multiplier, toggle, GUI modules |
| `tile/multiblock/TileMultiblockMachine` | consumer + recipe engine (`onInventoryUpdated` → consume → run → `dumpOutputToInventory`) |
| `tile/multiblock/TileMultiPowerProducer` | controller that pushes generated power into `p` plugs |
| `tile/TilePointer` / `tile/multiblock/TilePlaceholder` | block that forwards to a master / block that stands in for a replaced block and its tile |
| `block/multiblock/Block{MultiblockStructure,Hatch,MultiMachineBattery,MultiblockPlaceHolder,MultiblockMachine}` | the structure-block roles (variant-bit "formed" state, hatches, plugs, placeholder, controller block) |
| `tile/multiblock/hatch/Tile{Input,Output,Inventory,Fluid}Hatch` | item and fluid ports over `EmbeddedInventory`/`FluidTank` |
| `tile/energy/TilePlugBase` + plugs; `util/{UniversalBattery,MultiBattery,CreativeBattery}`; `cap/*` | energy storage, aggregation and the Forge/Tesla/GT capability adapters |
| `tile/TileEntityRFConsumer` family (`TileInventoried*`, `TileEntity{Machine,PowerMachine,ForgeProducer}`) | non-multiblock powered machines |
| `recipe/{RecipesMachine,RecipeMachineFactory}` + `util/XMLRecipeLoader` | per-tile-class recipe lists, JSON factory base, user-editable XML |
| `network/{PacketHandler,BasePacket,PacketMachine,PacketEntity,PacketItemModifcation,PacketChangeKeyState}` | channel, codec, game-thread dispatch, the four libVulpes packets; the `sendTo*` family incl. the packet-safe `sendToRealPlayer` (a player with no live connection — FakePlayers, headless test players — is skipped, not NPE'd) |
| `inventory/{GuiHandler,ContainerModular,GuiModular}` + `inventory/modules/*` | modular GUI: id space, container, screen, `ModuleBase` sync protocol |
| `util/EmbeddedInventory` | `ItemStackHandler` + `ISidedInventory` with per-slot insert/extract flags and an update callback |
| `api/material/{MaterialRegistry,AllowedProducts,Material}` + `block/BlockOre`, `items/ItemOreProduct` | material model and the blocks/items generated from it |
| `items/{ItemLinker,ItemProjector}` | position linker (bind + aimed designation); holo-projector structure ghosts |

## Mechanics

### MECH-LVP-01 — lifecycle: libVulpes is driven, not loaded

The host calls `libVulpes.preInit/init/postInit` from its own handlers; `preInit` runs **first** in the host's pre-init, so libVulpes'
blocks, products, materials and registry listeners exist before the host's multiblocks name them
[V] `H:Stellurgy.java:574`, `LibVulpes.java:300-309`. `preInit` builds the content (`createContent`), registers the object on the Forge
bus (HIGH-priority `registerBlocks`/`registerItems`/`missingMappings`), runs the side proxy, reads `libvulpes.cfg`, and registers the
13 allowed products and the 11 base materials [V] `LibVulpes.java:137-163,300-365`. `postInit` registers the structure-char mappings
(MECH-LVP-02) [V] `LibVulpes.java:385-424`. The `@SidedProxy` is injected against the host's modid because this class is not a `@Mod`
[V] `LibVulpes.java:97`. Block/item registration goes through `LibVulpesBlocks.registerBlock/registerItem`, which writes the Forge
registry directly (`GameData.register_impl`) and also **serves the host's own blocks**; it records every block in `blocks` and, when
asked, in `itemBlocks` (the client model-registration list) [V] `api/LibVulpesBlocks.java:74-115`.

### MECH-LVP-02 — structure language and orientation

A machine's `getStructure()` returns an `Object[][][]` indexed `[y][z][x]`, **layer 0 on top**; the cell holding the character `'c'`
is the controller and the origin of the scan [V] `tile/multiblock/TileMultiBlock.java:276-278,591-601`. Cells are rotated about the
controller by the controller block's facing: `globalX = pos.x + (x-ox)*frontZ - (z-oz)*frontX`, `globalZ = pos.z - (x-ox)*frontX -
(z-oz)*frontZ`, `globalY = pos.y - y + oy` [V] `TileMultiBlock.java:308-322`. A cell is: `null` (ignored); `Blocks.AIR` (must be air, or a
replaceable block that is cleared on success); `'c'`; a `Block` (any meta); a `BlockMeta`; a `Block[]`; a `List<BlockMeta>`; an
ore-dictionary `String`; or a **mapping character** resolved through the shared `charMapping` table; `'*'` asks the subclass
(`getAllowableWildCardBlocks`, empty by default, so an unoverridden `'*'` matches nothing) [V] `TileMultiBlock.java:347-350,513-549`. The
library registers six characters, each over *both* the unformed and formed (`|8`) hatch metas: `I`/`O` item in/out
(hatch metas 0,8 / 1,9), `L`/`l` fluid in/out (2,10 / 3,11), `P` power in (creative, Forge, IC2-if-loaded plugs, any meta), `p`
power out (Forge output plug) [V] `LibVulpes.java:385-424`; a second `addMapping` of a character logs a warning and **replaces** it
[V] `TileMultiBlock.java:69-73`. `BlockMeta.equals` treats meta `-1` as a wildcard on **either** side and is not consistent with its
`hashCode`, so lookups must go through `List.contains`, never a hash container [V] `block/BlockMeta.java:23-38`.

### MECH-LVP-03 — formation: validate everything, then mutate

`attemptCompleteStructure(state)` sets `completeStructure` and `canRender` to the result of
`completeStructure(state)`, and KEEPS the saved claim when the walk refused only because a part's chunk
is absent from memory (`partChunkAbsent`, set at the `isBlockLoaded` refusal) — that verdict is
NOT-KNOWN, not BROKEN: a chunk absent from memory is not evidence about the blocks behind it, so a
reloaded complete machine survives a chunk cycle
[V] `TileMultiBlock.java:329-341,406-409`. That method (a) **clears the port and battery caches first** [V] `:380`; (b) walks every non-null cell
and returns `false` on the first of: a cell whose chunk is not in memory — asked with `isBlockLoaded(pos, false)`, which never loads
or generates the chunk it asks about [V][T] `:406-409`, `MachineLibraryGroupTest` (forming does not load the part's chunk) —,
a `blockPhantom` cell, or a block not in the cell's allowed list (the failing cell raises the `errorBox` particle, on the client's own
walk only) [V] `:392-462`; (c) only then mutates, in this order: structure blocks are hidden or marked formed, **foreign
blocks are replaced by placeholders**, every tile gathered during the scan is `integrateTile`d, and replaceable `AIR` cells are cleared
[V] `:465-505`. A `TilePointer` already mastered by this controller is trusted without checking its
block (`continue`), and a pointer mastered by a *different* controller is re-checked as an ordinary block and, on success,
**re-pointed at this controller** by `integrateTile` — a hatch belongs to the last controller that formed around it, and the previous
one is never told [V] `:423-438,574-576`. Formation can run **on the client too**: a right-click on a controller whose server state is
complete falls through to `attemptCompleteStructure` on the client so the client tile owns port/battery references for its GUI
[V] `block/multiblock/BlockMultiblockMachine.java:84-97`, `TileMultiBlock.java:101-108`.

### MECH-LVP-04 — block roles inside a formed structure

`BlockMultiblockStructure` carries a 4-bit `varient` property whose bit 3 means *formed/hidden*; `hideBlock` sets it, `destroyStructure`
clears it, and `damageDropped` masks it off [V] `block/multiblock/BlockMultiblockStructure.java:24,53-68`. Three roles follow:
**component-visible** blocks get a `TilePointer` only while formed and keep rendering [V] `block/multiblock/BlockMultiBlockComponentVisible.java:19-38`;
**hatches/plugs** always carry their tile (variants 0-3 = item in, item out, fluid in, fluid out; `|8` = formed) and a formed hatch
stops rendering [V] `block/multiblock/BlockHatch.java:56-77,141-151`; **any other block** is swapped for the invisible
`BlockMultiblockPlaceHolder`, whose `TilePlaceholder` stores the replaced state and the replaced tile, forwards drops to the replaced
block's loot for non-creative breakers, and breaking it deconstructs the master [V] `TileMultiBlock.java:560-568`,
`block/multiblock/BlockMultiblockPlaceHolder.java:93-130`. A time-multiplier block therefore never has a tile of its own once formed
(MECH-LVP-07). `getItemInPorts`/`getItemOutPorts` **re-resolve each stored tile by position on every call**, so a tile replaced since
formation is picked up [V] `TileMultiBlock.java:79-99`.

### MECH-LVP-05 — deconstruction and restoration

`constructionRequirements(controllerState)` exposes the rotated native structure's block
requirements at the controller's position, using the private `structureCell` projection, which delegates to
the public static `structureCellPosition(controllerPos, x, y, z, offset, front)`. Formation, deconstruction and
`constructionRequirements` call `structureCell` (`structureCellPosition` on `this.pos`), and client socket lookup calls
`structureCellPosition` directly — one formula. The public `getControllerOffset()` accessor returns the `'c'` offset of
`getStructure()` via `getControllerOffset(Object[][][])`. Ignored cells impose no requirement; the controller cell
uses its actual state; other cells retain `getAllowableBlocks` alternatives. The caller supplies
concrete counted materials and ordinary formation still validates them. This is structure data,
not an alternate completion or power path `[V]` (`TileMultiBlock.java:285-327,591-601`,
`TileMultiBlock#constructionRequirements`, `TileMultiBlock#structureCell`, `TileMultiBlock#structureCellPosition`,
`TileMultiBlock#getControllerOffset`).

`deconstructMultiBlock(world, destroyedPos, blockBroken, state)` clears `completeStructure`/`canRender`, turns the controller's `STATE`
property off (unless the controller itself is the block being broken), then walks the same cells (with the **destroyed controller's current facing**) and calls `destroyBlockAt` on each: a
structure block has its formed bit cleared; a placeholder is marked incomplete, replaced by its stored state, and its stored tile is
rebuilt by a **NBT write/read round trip** onto the new tile; any other pointer is marked incomplete and, **only when its unformed
block carries no tile** (a visible component), `invalidate()`d — a hatch or a plug keeps a tile in both states, and that tile is what
holds the items, fluid and energy put into it, so it stays the one the next lookup finds (the microwave receiver keeps no snapshot/restore of its own around
teardown and formation: restoring a snapshot by merge would double a hatch's stacks) [V][T] `TileMultiBlock.java:180-270`, `MachineLibraryGroupTest` (a teardown leaves the
hatches holding what they held). `TileMultiPowerConsumer` additionally zeroes progress, disables the machine and resets the speed
multiplier; `TileMultiblockMachine` first nulls all four of its pending item/fluid input and output lists [V] `tile/multiblock/TileMultiPowerConsumer.java:271-279`,
`tile/multiblock/TileMultiblockMachine.java:183-189`. Triggers: breaking the controller (`BlockMultiblockMachine.breakBlock`, only if
complete), breaking any structure block or hatch (`BlockMultiblockStructure.breakBlock`), breaking a placeholder
[V] `block/multiblock/BlockMultiblockMachine.java:37-48`, `block/multiblock/BlockMultiblockStructure.java:83-96`,
`block/multiblock/BlockMultiblockPlaceHolder.java:121-130`. A chunk unload of a hatch **un-completes its master without
deconstructing** (flag only), on the world tick after the unload (`World#updateEntities` runs the tiles' `onChunkUnload`) [V][T]
`tile/multiblock/hatch/TileInventoryHatch.java:173-181`, `TileMultiBlock.java:165-167`, `MachineLibraryGroupTest` (a part unloading
across a chunk border un-completes its controller). The hatch finds its master through `TilePointer#getFinalPointedTile`, which asks
whether the master's OWN chunk is loaded; it asked whether a one-block area around the master was, which for a controller on a chunk
border is false exactly when the hatch's chunk has gone, so the master was never told [V] `tile/TilePointer.java:75-90`.

### MECH-LVP-06 — the machine tick and the power gate

Both consumer bases run one deferred re-validation on the first server tick **only if the tile loaded as complete**
[V] `TileMultiPowerConsumer.java:141-157`, `TileMultiblockMachine.java:119-133`. A machine `isRunning` when `completionTime > 0` and
the structure is complete [V] `TileMultiPowerConsumer.java:293-295`. Both bases **retry a structure that is not complete on their
own**, every `FORMATION_RETRY_PERIOD_TICKS` (1000) of world time, through the one `retryFormationIfDue` — `TileMultiblockMachine.update`
(which does not call `super`) and `TileAstrobodyDataProcessor` call it too, so a recipe machine whose part's chunk unloaded and came
back, and a valid structure that never formed, forms again without a click (maintainer ruling 2026-10-07: a
never-formed valid structure included) [V][T] `TileMultiPowerConsumer.java:161,186-203`, `TileMultiblockMachine.java:135`,
`MachineLibraryGroupTest` (a recipe machine whose part came back forms again on its own). Both gate the tick on
`requiredPowerPerTick()` (`powerPerTick × PowerMultiplier`, floor 1) [V] `TileMultiPowerConsumer.java:164,208-210`,
`TileMultiblockMachine.java:142`, and the shared `onRunningPoweredTick` **spends `usedPowerPerTick()`, which is that same figure**,
advances `currentTime` on both sides, and calls `processComplete` at `currentTime == completionTime`
[V] `TileMultiPowerConsumer.java:215-235`. `TileMultiblockMachine` keeps a 1000-tick `onInventoryUpdated` poke for a jammed machine
(`TileMultiblockMachine.java:138-139`). Power state is synced by `hadPowerLastTick`: the server flips it and sends a `POWERERROR`
`PacketMachine` to everything within 256 blocks; the client keeps ticking progress only while the last-known flag is true
[V] `TileMultiPowerConsumer.java:164-186`, `TileMultiblockMachine.java:141-161`.

### MECH-LVP-07 — the recipe cycle

`TileMultiblockMachine.onInventoryUpdated` is the single trigger (hatch change, toggle, formation, the jam poke). If nothing is
pending it picks the **first recipe in the tile class's list that `canProcessRecipe`** (list order is priority), **consumes the
ingredients immediately**, fixes `powerPerTick` and `completionTime` (time = recipe time × structure multiplier, min 1), stores the
recipe's item and fluid outputs, captures the batch readout lists (`inputFluidStacks` as a copy of the recipe's fluid ingredients
and `inputItemStacks` from its declared item ingredients), and turns the controller block's `STATE` on; otherwise it turns `STATE` off
[V] `TileMultiblockMachine.java:582-617`. At `processComplete` the stored outputs are written to the output hatches (item
slots from the end of each hatch under `smartInventoryUpgrade` else from slot 0 up, merging equal stacks) and the fluid outputs
`fillInternal`ed into the out-ports, all four batch lists are nulled, and `onInventoryUpdated` runs again
[V] `TileMultiblockMachine.java:191-234`. `canProcessRecipe` re-entrancy is blocked by a flag. Item ingredients are matched to
input slots by ONE claim (`claimIngredientSlots` / `claimFrom`): each ingredient takes a slot holding a matching stack of at least the
needed count **minus what earlier ingredients already claimed from it** (ore-dict wildcard damage allowed), backtracking when a first
fit would starve a later ingredient; the start check and `consumeItems` use the same claims, so one stack is never promised to two
ingredients and starting consumes exactly the claimed slots [V][T] `TileMultiblockMachine.java:291-344,361-364,379-389`, `MachineLibraryGroupTest` (an
ingredient listed twice needs and takes two). Fluids are summed across all `L` hatches by a simulated drain
(`TileMultiblockMachine.java:520-530`); at the start each fluid ingredient is drained as what is STILL OWED of it, hatch after hatch,
never in full from every hatch [V][T] `TileMultiblockMachine.java:392-414`,
`MachineLibraryGroupTest` (a recipe draws its fluid once across two hatches). Starting is `consumeItems` = `takeClaimedItems` +
`drainFluidIngredients`, both protected; a machine keeps an ingredient (a tool) by answering `consumesIngredient` false — the
precision laser etcher keeps its lens that way, and the chemical reactor's sealing recipe takes exactly the claimed slots
 [V][T] `MachineLibraryGroupTest#theEtcherTakesWhatItsCheckClaimedAndKeepsItsLens`. Chance recipes (`maxoutputsize`) draw their outputs with a `System.currentTimeMillis`-seeded `Random` and need that
many *empty* output slots [V] `recipe/RecipesMachine.java:144-195`, `TileMultiblockMachine.java:423-425,508-518`.

### MECH-LVP-08 — speed multipliers from the structure

`timeMultiplier` starts at 1 and is multiplied, at formation, by `getTimeMultiplierForBlock` for **every cell that gets replaced by a
placeholder**: a block implementing `ITimeModifier` (the four motors: ×1, ×1/1.5, ×1/2, ×1/4), else ore-dictionary coils (gold/electrum
0.9, aluminium/high-voltage 0.8, titanium 0.75, iridium 0.5), else 1 [V] `TileMultiPowerConsumer.java:109-138`,
`LibVulpes.java:152-155`. Several modifiers multiply. It is persisted as `timeMult` only when ≠ 1 and read back only when present
[V] `TileMultiPowerConsumer.java:309-322`; it resets on deconstruction (`:256-265`). The recipe applies it as
`recipe.time × getTimeMultiplierForRecipe` (`TileMultiblockMachine.java:591`, `getTimeMultiplierForRecipe` `:619-621`).

### MECH-LVP-09 — energy: batteries, aggregation, adapters

`UniversalBattery` clamps both ways and persists `energy`/`maxEnergy` [V] `util/UniversalBattery.java:19-81`. `MultiBattery` is a
list of `IUniversalEnergy`: `acceptEnergy` fills sequentially with the remainder; `getUniversalEnergyStored` sums; `extractEnergy`
takes sequentially too, asking each battery only for what is still owed and stopping when it is paid, so a machine with several
power plugs pays its request once in total; an empty aggregate takes a maximum without dividing by zero
[V][T] `util/MultiBattery.java:26-37,57-65`, `MachineEnergyBoundaryTest` (two plugs pay once; the empty-aggregate guard is `[V]` only). A consumer fills its
`batteries` at integrate time with every tile whose block is in the `P` mapping, a producer with the `p` mapping
[V] `TileMultiPowerConsumer.java:291-299`, `TileMultiPowerProducer.java:115-127`. `TilePlugBase` (the plug tiles) holds a battery of
`10^tier × 10000 × energy_multiplier` (tier fixed to 1 by the plug block), exposes **Forge Energy always and Tesla when present** by
wrapping itself in a fresh `ForgePowerCapability` per call, and keeps the **saved** `maxEnergy` over a recomputed one
[V] `tile/energy/TilePlugBase.java:26-72,87-104`, `block/multiblock/BlockMultiMachineBattery.java:44-53`. The output plug pushes its
whole store into every adjacent energy-capable tile each tick; the creative input plug (`CreativeBattery`: always `Integer.MAX>>4`,
extraction never depletes) does the same [V] `tile/energy/TileForgePowerOutput.java:49-59`, `util/CreativeBattery.java:3-17`,
`tile/energy/TileCreativePowerInput.java:91-103`. **The world reaches a store only in the directions it declares**: `ForgePowerCapability`
refuses a receive the store says it cannot take and an extract it says it cannot give, while the store's own methods stay unguarded
because its owner moves energy through them the other way — a machine draws from its input plugs, a generator fills its output plugs
 [V][T] `cap/ForgePowerCapability.java:14-31`, `MachineEnergyBoundaryTest` (an input plug cannot be drained, an output plug
cannot be filled, through Forge Energy). The Forge plugs no longer implement `IEnergyStorage` themselves — that face's `extractEnergy`
is the very method the machine draws through, so it could not refuse an outside caller — and are reached only through the capability
(maintainer ruling 2026-10-07; a mod that cast the tile loses that path) [V] `tile/energy/TileForgePowerInput.java:5-10`,
`tile/energy/TileForgePowerOutput.java:13-18`. A consumer's own `extractEnergy` refuses an outside caller while `canExtract()` says no and
honours `simulate` [V][T] `tile/TileEntityRFConsumer.java:150-160`, `MachineEnergyBoundaryTest` (a consumer cannot be
drained by an outside caller). The Tesla capability asks `canExtract`/`canReceive` too (unpinned: Tesla is on no
runtime classpath); the GregTech one wraps only the GT plug's battery, which extracts by design, so it needs no guard.
Its `acceptEnergyFromNetwork` answers GT in AMPERES — whole packets within the room and the plug's declared input
amperage per tick, each stored as EU × `EUPowerMultiplier` (unpinned: GT is compileOnly). There is no voltage
on this side (ruling 2026-10-08): a packet of any voltage is taken, the declared 32 V / 1 A is information for GT and
the amperage the one real cap. Its stored/capacity readouts still speak FE. `libvulpes.cfg` `EUPowerMultiplier` (default 4)
converts IC2/GT EU to FE; `PowerMultiplier` scales what the multiblock bases both gate on and spend (MECH-LVP-06) and is read by the
single-block consumer's gate (`tile/TileEntityRFConsumer.java:115-121`).

### MECH-LVP-10 — hatches and embedded inventories

- **INV-LV-01** [T][SYS] Clearing an embedded item inventory through `IInventory.clear` removes
  every stored stack while retaining its slot capacity and per-slot insertion/extraction settings.
  The update callback is notified once per changed slot, after all contents have been cleared;
  callbacks never observe an intermediate partial clear. Clearing an already empty inventory is
  idempotent and reports no fictitious changes. REGIONS: `empty`, `partial`, `full`, `bulk update`,
  `retained configuration`, `repeated clear`.
  FOR: the public `IInventory.clear` operation and
  [INV-CRAFT-04](./ship-archetypes.md#physical-construction), whose failed construction must not
  spill configured cargo when its unbuilt blocks are removed.
  Law: `util/EmbeddedInventory.java:268-278`; pinned by
  `EmbeddedInventoryTest#clearingContentsRetainsTheContainerAndPublishesACompleteChange`.
  The physical cleanup handoff is pinned by
  `CraftConstructionGroupTest#lateRefusalRemovesBlocksCrewAndConfiguredCargo`: both a vanilla chest
  and an embedded item hatch must lose their configured cargo before their blocks are removed.

`TileInventoryHatch`/`TileFluidHatch` keep their stacks in an `EmbeddedInventory`: an `ItemStackHandler` that also implements
`ISidedInventory`, with per-slot `canInsert`/`canExtract` flags that are **persisted** (`slotInsert`/`slotExtract`) and enforced on the
capability path (`insertItem`/`extractItem`) and in `canInsertItem`/`canExtractItem` [V] `util/EmbeddedInventory.java:206-231`. A
change reaches the master controller by **two different routes**: the hatch's `setInventorySlotContents` calls the master directly,
while the capability path fires `onContentsChanged` → the update callback → master; `setInventorySlotContents`, `decrStackSize` and
`removeStackFromSlot` on the embedded inventory itself notify nothing [V] `tile/multiblock/hatch/TileInventoryHatch.java:84-89,211-217`, `util/EmbeddedInventory.java:72-79,129-146,244-248`.
The fluid hatch (default 16000 mB × `capacityMultiplier`) refuses external `fill` when output-only but accepts `fillInternal`; at
integration an output-only hatch is classed as an out-port, any other as an in-port; it drains a filled container in slot 0 into the
tank and is filled from containers by right-click [V] `tile/multiblock/hatch/TileFluidHatch.java:36-48,98-143`, `TileMultiBlock.java:582-588`,
`block/multiblock/BlockHatch.java:154-178`. The item hatch is exposed as an item-handler capability that **is** the embedded
inventory (`TileInventoryHatch.java:49-64`).

### MECH-LVP-11 — the packet channel

`PacketHandler.openChannel(list)` creates the FML channel named `libVulpes`, one codec, and registers each class with the **index in the
list as its wire id**; the list is the host's (`PacketRegistry`), which places `PacketMachine`, `PacketEntity`, `PacketChangeKeyState` at
ids 0-2 and `PacketItemModifcation` at 6 [V] `network/PacketHandler.java:42-66`, `PacketRegistry.java:38-44,93`. Sending before opening
throws `IllegalStateException` [V] `PacketHandler.java:99-105`; the `sendTo*` family selects reach through FML outbound attributes
[V] `:107-148`. The codec decodes on the netty thread — client side through `readClient`, server side through `read` — and **nothing
else**; per-class handlers then queue `executeClient`/`executeServer` on that side's game thread, resolving the **player when it runs**
(a respawn queued ahead replaces him) [V] `:150-178`, `network/BasePacket.java:121-150`. Packets implementing
`BasePacket.RequiresCurrentClientConnection` additionally require their receiving play handler to remain
current and open when that task executes. Login payloads do not opt into this body/world lifecycle: they
may arrive before a player exists. Payload ownership and current users of this scope are in `network-wire`
and C2. `BasePacket.idMap` is an empty map that nothing fills (the one put is commented out), so
`getPacketId` always throws — the wire id never comes from it [V] `network/BasePacket.java:40-46,78-84`.

### MECH-LVP-12 — the four libVulpes packets

**Every decoder reads bytes only and touches no world**; everything a packet does happens on the game thread, and a C→S packet is first
judged by ONE sender check, `PacketSenderCheck`: the address must be in the **sender's own world** (a client-sent
dimension that is not his is refused, never looked up), a machine within **container reach** of him, an item action within his **click reach** of what
it touches, an entity one the server's tracker is **showing** him. A refusal is dropped and logged once per packet, never thrown
[V][T] `network/PacketSenderCheck.java:26-110`, `ClientPacketSenderServerGroupTest` (beyond reach, another world, an undecodable payload,
a packet naming no world). The **machine-reach** leg is split by path: a packet asks the target's own gate,
`INetworkMachine#canBeUsedBy` — usually `MachineReach.reaches` (`network/PacketEntity.java:149`, `INetworkMachine.java:24-30`,
`util/MachineReach.java:38-49`: distance² ≤ 64 to the block centre, VS-aware because the physics mod overrides
`getDistanceSq` for a player aboard a ship) — judged against the block's CURRENT pose, which is safe because each tick's END
phase, after the physics tick moved the ships, re-seats a seated sender at his seat through the transform that tick just wrote
(`integration/vs/DeckFollowsItsShip.java:26-30` at LOWEST priority, after `EventsCommon.java:248-250`, calling
`entity/EntityDummy.java:484`): a ship's own motion never takes the block out of his reach (INV-LVP-36). The GUI path keeps
`PacketSenderCheck#withinContainerReach`, which also measures where the ship held the block the tick before and lets the nearer
count; the modular container is that check's sole remaining production caller (`inventory/ContainerModular.java:171`).
**`PacketMachine`** addresses an `INetworkMachine` tile by `(dimension, x, y, z, byte id)` plus a payload that
machine itself writes; the server half refuses a header short of `HEADER_BYTES`, another world and an address beyond reach, drops a
missing block or tile, and treats anything the machine's own reader throws on the client's bytes as a refusal
[V] `network/PacketMachine.java:83-160`. **`PacketEntity`** does the same for `INetworkEntity` by dimension + entity id, resolving the
entity in the sender's world only after the world check, and refusing an entity the server is not showing him [V]
`network/PacketEntity.java:96-160`; each entity adds its own per-id rule — the rocket's is `EntityRocket#acceptsFromClient` (rocket-entity
doc), the hovercraft takes steering only from its controlling passenger. A machine packet only a SCREEN sends
also needs that machine's screen open — `PacketSenderCheck#hasScreenOpen`, i.e. the sender's open container is a
`ContainerModular` whose `isScreenOf(machine)` holds — and a value that screen can produce (each machine's slider range, a
real redstone mode, a real tab); the rocket assembler never takes energy, progress or its rocket link from a client [V][T] `ClientPacketSenderServerGroupTest`. **`PacketItemModifcation`** targets the sender's **main-hand** item if it is an `INetworkItem`, and refuses a packet naming another
entity than the sender or another world [V] `network/PacketItemModifcation.java:98-160`. **`PacketChangeKeyState`** (C→S) speaks only for
the sender, so the one check is that its body decodes (a short one is refused), then relays `(int key, boolean)` to `InputSyncHandler`
[V] `network/PacketChangeKeyState.java:36-70`: key 0 toggles the chest jetpack (or every jetpack inside a modular chestplate), key 1
changes the mode of jetpacks inside a modular chestplate (and toggles a bare jetpack exactly as key 0 does), key 57 sets the player's SPACE flag (stored by a mixin on `EntityPlayer`, cleared on dimension
change) [V] `util/InputSyncHandler.java:18-80`, `MixinEntityPlayerJetpackKeys.java:14`.

### MECH-LVP-13 — the modular GUI

**Opening.** One handler serves five ids (`MODULAR`, `MODULARNOINV`, `MODULARCENTEREDFULLSCREEN`, `MODULARFULLSCREEN`, `MODULARREADOUT` = 0..4); the
target is addressed as `y > -1` → tile at `(x,y,z)`; else `x == -1` → the **held main-hand item** (must implement
`IModularInventory`); else → entity id in `x`. Both sides build `getModules(id, player)` from the target and wrap it in a
`ContainerModular` (server) / `GuiModular` (client); the player-inventory/hotbar flags per id are the same on both sides
[V] `inventory/GuiHandler.java:13-80`. Registration is the host's (`H:Stellurgy.java:1459`, one handler chain).
One `MODULARNOINV` open never reaches this handler: the host's Stellurgy `GuiHandler` intercepts the id when
the tile at the asked position is a `TileNavigationComputer`, serving the console's `ContainerNavigationComputer`
and its own star-map screen [V]
`src/main/java/dev/stannismod/stellurgy/inventory/GuiHandler.java:58-64,89-93,102-106` — see
[inventory-containers](./inventory-containers.md) `MECH-IVC-01`.
**Container.** Every module contributes its slots; the 27 inventory slots are added for id 0 and the hotbar for ids 0 and 1
[V] `inventory/ContainerModular.java:24-49`. Tile screens first require live identity and reach in the player's world;
rocket-storage tiles resolve their owner instead of measuring local coordinates. The target's
`canInteractWithContainer` remains an additional condition (a multiblock: `isComplete()`)
[V] `inventory/ContainerModular.java:159-180`, `TileMultiPowerConsumer.java:397-400`. Shift-click moves between the module slots and
the player slots with vanilla `mergeItemStack` [V] `inventory/ContainerModular.java:107-141`.
**Sync.** A module exposes `numberOfChangesToSend()` variables; the container numbers them consecutively across modules and sends each
as a **window property** (`sendInitialChanges` when a listener attaches, `isUpdateRequired` each tick); the client routes property `n`
back to `onChangeRecieved(local, value)` of the owning module [V] `inventory/ContainerModular.java:57-102`, `inventory/modules/ModuleBase.java:128-143,193-212`.
A window property is a **16-bit value on the wire** (`writeShort`), so a module that carries a wider number must split it — `ModulePower`
does (low/high halves); `ModuleProgress` and `ModuleSync` send an `int` unsplit [V] `SPacketWindowProperty.java:52`,
`inventory/modules/ModulePower.java:41-93`, `inventory/modules/ModuleProgress.java:88-95`, `inventory/modules/ModuleSync.java:35`. The
change detector advances a variable's baseline only on a call in a **later tick**, so a changed value is sent on at least two
consecutive ticks [V] `ModuleBase.java:128-143`. `ModuleLiquidIndicator` overrides `isUpdateRequired` to query `needsUpdate` directly
(no later-tick gate) and carries 3 lanes — low half of mB amount, high half of mB amount, registry fluid id — applied to its receiver
tank as one target state on every received lane (INV-LVP-40) [V] `inventory/modules/ModuleLiquidIndicator.java:80-119,121-158,179-191`.
`ModuleRecipeStatus` (used by cutting and rolling, [inventory-containers](./inventory-containers.md)) likewise overrides
`isUpdateRequired` (`!tile.recipeReadoutTag().equals(sent)`) and sends its NBT readout via `PacketMachine` machine id
`NET_RECIPE_READOUT` in `sendChanges` while its two display slots ride vanilla slot sync [V] `inventory/modules/ModuleRecipeStatus.java:90-108`.
A button press reaches the tile through its `IToggleButton`/`IButtonInventory`
callback on the client, then by an explicit `PacketMachine` to the server (`TileMultiPowerConsumer.java:398-403`). A slot's
acceptance rule belongs to its `Slot` subclass: `ModuleSlotArray` builds plain `Slot`s, which never ask the inventory's
`isItemValidForSlot` [V] `inventory/modules/ModuleSlotArray.java:61`.

### MECH-LVP-14 — materials

`AllowedProducts.registerProduct` hands out one bit per product (13 are registered; `ordinal()` is the registration index) [V]
`api/material/AllowedProducts.java:15-42,74-78`. A `MaterialRegistry` is created per domain (libVulpes' and Stellurgy's own — 11 + 2
materials) and **registers itself in a process-wide list at construction** [V] `api/material/MaterialRegistry.java:64`,
`H:Stellurgy.java:304`. `registerMaterial` assigns the material's `index` = its position in that registry; `registerOres` then creates,
per group of 16 materials, an `ore<i>`, `metal<i>` and `coil<i>` `BlockOre` (block meta = material slot) and one `product<name>` item
per non-block product (item damage = material index), all under the registry's own domain, and registers the ore-dictionary names
`ore/block/coil<Name>` [V] `api/material/MaterialRegistry.java:67-71,104-228`. On the client it also binds each generated
block item's first ore-dictionary-name `ore`/`block`/`coil<name>` model MRL under that same `registryDomain`
(`INV-LVP-43`) [V] `api/material/MaterialRegistry.java:187-218`. Lookups by name or stack search **every** registry in
construction order (`getMaterialFromName`, `getItemStackFromMaterialAndType`); `getMaterialFromItemStack` additionally matches by
**substring** of the ore-dictionary name [V] `api/material/MaterialRegistry.java:249-301,373-382`. The one remap shipped: `libvulpes:productcrystal` → Dilithium gem
[V] `LibVulpes.java:284-293`. Mixed (alloy) materials are a static map keyed by input stack or string
[V] `MaterialRegistry.java:307-329`.

### MECH-LVP-15 — machine recipes

`RecipesMachine` (a singleton) maps a **tile class** to its `IRecipe` list. `addRecipe` accepts outputs as item/fluid stacks and inputs
as ore-dictionary strings, numbered ore stacks, items, blocks, stacks or fluid stacks; **an ore-dictionary input is expanded to its
members at the moment of the call**, and a recipe equal to an existing one (same ingredient lists and fluids) replaces it
[V] `recipe/RecipesMachine.java:244-319`. `RecipeMachineFactory` is the base of the Stellurgy JSON factories: it parses
`itemingredients/itemresults/fluidingredients/fluidresults/time/energy/maxoutputsize`, appends the recipe to
`recipeList.get(getMachine())` itself and returns a dummy vanilla recipe so Forge's own registry stays empty
[V] `recipe/RecipeMachineFactory.java:25-89`. A user file per class (registered with `registerRecipeHandler`) can add to or, with
`useDefault="false"`, replace the list: the first run writes the defaults out, later runs parse it
[V] `LibVulpes.java:123-125,431-483`, `util/XMLRecipeLoader.java:58-66`.

### MECH-LVP-16 — linker and projector

`ItemLinker` stores a binding in item NBT: `MasterPos{MasterX,MasterY,MasterZ}` plus a top-level `dimId`; **"unset" is `MasterY == 0`**,
and a reset clears the top-level `dimId` the readers read (it wrote a `dimId` inside `MasterPos` nobody reads, so a reset linker kept
its old binding's dimension) [V][T] `items/ItemLinker.java:92-114,169-177`, `LinkerBindingTest`. A use on an `ILinkableTile` calls `onLinkStart` when unset, else `onLinkComplete`;
a use on a tile-less block while sneaking clears the binding [V] `:181-208`. A right-click that is not a link use, with the linker bound
(here, or with `dimId -1`) to an `ILinkAimedTile`, traces the player's line of sight (blocks and entities, out to the server's view
distance) and hands the first hit to `onLinkAimed`; an unloaded or other-dimension binding answers with a chat line instead
[V] `:210-288`. `ItemProjector` keeps an in-process list of registered machine prototypes (indexed by `machineId`, kept in the item's
NBT) and, on a server-side request, writes `blockPhantom` ghost blocks (a self-deleting `TileSchematic`, 6000 ticks) over air or
replaceable cells at the position the client sent. What the client sends is judged first: a machine id only when a machine has it
(an id outside the list was written onto the item and crashed every client that later drew its tooltip), a layer only when the
machine has it, a projection only when its footprint is within the holder's click reach and wholly loaded
[V][T] `items/ItemProjector.java:731-830`, `ClientPacketSenderServerGroupTest` (a projector takes only a machine id that exists; projects
only where its holder could have pointed). A ghost remembers the block it was placed over (`displaced`) and puts it back when it fades
or the projector points elsewhere, instead of leaving air [V][T] `tile/TileSchematic.java:27-56`,
`ClientPacketSenderServerGroupTest` (a projection puts back what it stood in).

## State & persistence

libVulpes persists in the **host's** chunk/item NBT; keys below are in the tile's own compound unless stated. The 0.1.0 clean break
applies (no migration); cross-reference [C1](../30-contracts/C1-nbt-persistence.md).

| owner | keys | note |
|-------|------|------|
| `TileMultiBlock` | `completeStructure`, `canRender` | `TileMultiBlock.java:612-626` |
| `TileMultiPowerConsumer` | `completionTime`, `currentTime`, `powerPerTick`, `enabled`, `timeMult` (only if ≠ 1) | `TileMultiPowerConsumer.java:301-327`; also the network-data path |
| `TileMultiblockMachine` | `outputItems`, `inputItems`, `outputFluids`, `inputFluids` (pending batch lists, each written only when non-null; `readFromNBT` nulls all four first and loads keys present, so an absent key means no held list); update packet/tag adds `built`, `hadPowerLastTick` and applies via `readFromNBT` | `TileMultiblockMachine.java:76-108,628-737` |
| `TileMultiPowerProducer` | `enabled` | `TileMultiPowerProducer.java:129-139` |
| `TilePointer` (every hatch/plug/placeholder) | `masterOffset` (packed BlockPos relative to this part; absent = none) | `TilePointer.java:138-169` |
| `TilePlaceholder` | `ID` (**numeric** block id), `damage`, `tile` (replaced tile compound) | `TilePlaceholder.java:68-96` |
| `TileSchematic` | `timeAlive`, `blockIds`, `blockMetas` (**numeric** ids), `displaced` (the block state the ghost stands in, written by `NBTUtil`) | `tile/TileSchematic.java:95-125` |
| `EmbeddedInventory` | `size`, `outputItems` (`Slot`+stack), `slotInsert`, `slotExtract` (byte arrays) | `util/EmbeddedInventory.java:38-100` |
| `UniversalBattery` / `TilePlugBase` | `energy`, `maxEnergy` / `teir` | `util/UniversalBattery.java:73-81`, `TilePlugBase.java:87-104` |
| `TileFluidHatch` | `outputOnly`, `capacity` + `FluidTank` keys | `TileFluidHatch.java:225-244` |
| `ItemLinker` item | `MasterPos{MasterX,MasterY,MasterZ}`, `dimId` | `ItemLinker.java:92-152` |
| `ItemProjector` item | `machineId`, `machineIdPrev`, `yOffset`, `x`, `y`, `z`, `dir` | `ItemProjector.java:545-650` |

Registry identities this tree owns (not in [C3](../30-contracts/C3-registry-ids.md), which was written before the import — see
*Contradictions*): blocks `libvulpes:{hatch, blockPhantom, placeHolder, structureMachine, advStructureMachine, creativePowerBattery,
forgePowerInput, forgePowerOutput, coalGenerator, motor, advancedMotor, enhancedMotor, eliteMotor, IC2Plug*, GTPlug*}`
(*only if the mod is loaded), items `libvulpes:{linker, battery, holoProjector}`, per-registry `ore<i>/metal<i>/coil<i>` and
`product<name>`; tile ids `vulpesoutputHatch, vulpesinputHatch, vulpesplaceHolder, vulpesFluidHatch, vulpesTileSchematic,
vulpesCreativeBattery, vulpesForgePowerInput, vulpesForgePowerOutput, vulpesCoalGenerator, vulpesTilePointer, vulpesTileInvPointer,
ARIC2Plug*, ARGTPlug*` [V] `LibVulpes.java:140-161,214-261`. The tile ids are registered with the legacy two-argument
`registerTileEntity(Class, String)` with **no namespace**, which resolves to the vanilla domain [A] (Forge `GameRegistry.java:230-235`
and vanilla `TileEntity.java:36-39` read; the resulting key was not printed in a running game).

## Invariants

- **INV-LVP-01** — retired.
- **INV-LVP-02** — retired.
- **INV-LVP-03** — retired.
- **INV-LVP-04** — retired.
- **INV-LVP-05 [V][T]** Every libVulpes decoder reads bytes only; no C→S packet acts on a block, entity or item its sender could not
  reach in his own world, and a refused or undecodable packet is dropped and logged, never thrown. `network/PacketSenderCheck.java:26-110`,
  `network/PacketMachine.java:83-160`, `network/PacketEntity.java:96-160`; `ClientPacketSenderServerGroupTest`,
  `RocketPacketSenderClientGroupTest`. Pinned by `ClientPacketSenderServerGroupTest#aMachinePacketFromBeyondReachIsNotApplied`
  (nothing acts beyond the sender's reach), `…#aRedstoneModeNoButtonProducesIsDroppedNotThrown` and
  `…#aProjectorTakesOnlyAMachineIdThatExists` (a refused packet is dropped, never thrown). That the drop is
  logged is `[V]` only (`PacketSenderCheck.java:112-113`).
- **INV-LVP-06 [V][BEH]** A structure is validated in full before the first world mutation of that attempt; the cell list and the port caches
  are cleared before validation, so a failed attempt leaves the machine with no ports. `tile/multiblock/TileMultiBlock.java:355-360,377-510`.
  `MachineLibraryGroupTest#aStructureRefusedOnTheLastCellItWalksChangesNoCell` holds the first half (an attempt refused
  on the last cell walked hides no hatch and stands no placeholder). That a failed attempt leaves no ports is `[V]` only:
  an incomplete machine refuses every recipe at `canProcessRecipe`'s completeness check before any port is read, so no
  behaviour tells an emptied cache from a stale one.
- **INV-LVP-07 [T][BEH]** A controller placed alone is not complete; a fixture-built correct structure validates, and replacing any one
  required cell (lens, motor, the air-required centre) makes validation refuse. The refusal is the cell check at
  `tile/multiblock/TileMultiBlock.java:440-459`. Pinned by `ObservatoryMultiblockTest#observatoryMultiblockValidatesWhenFixtureIsBuilt`,
  `…#observatoryMultiblockInvalidatesWhenCentralLensIsRemoved`, `…#observatoryMultiblockInvalidatesWhenMotorIsRemoved`,
  `…#observatoryMultiblockInvalidatesWhenAirChamberIsFilled`, `MultiblockControllerPreAssemblyTest#observatoryPreAssemblyContract`.
- **INV-LVP-08 [V][BEH]** A block replaced at formation is held by a placeholder (state + a copy of its tile) and put back on
  deconstruction. `TileMultiBlock.java:243-259,560-568`. `MachineLibraryGroupTest#theBlockAFormationReplacesStandsAgainAfterTheTeardown`
  holds it for a block without a tile (the reactor's motor); the copy of a replaced TILE is `[V]` only — no shipped
  structure the harness stands replaces a block that carries one.
- **INV-LVP-09 [V][SYS]** A placeholder and a ghost block persist the replaced block by its **numeric registry id**, so those saves are tied
  to the id table of that session's mod set. `tile/multiblock/TilePlaceholder.java:72,88`, `tile/TileSchematic.java:74`. FOR: INV-LVP-08.
- **INV-LVP-10 [T][BEH]** A recipe's inputs leave the hatches when the recipe **starts**; its outputs reach the hatches when it **completes**;
  deconstruction in between discards the pending outputs. `TileMultiblockMachine.java:183-206,582-617`.
  Pinned for items by `MachineItemRecipeLifetimeTest#itemInputsLeaveAtStartAndItemOutputsArriveOnlyAtCompletion`
  and `MachineItemRecipeLifetimeTest#breakingAPowerPortMidRecipeDiscardsItemOutputsAndAllowsANewBatch`;
  for fluids by `MachineLibraryGroupTest#aRecipeTakesItsInputsAtTheStartAndDeliversToTheOutputHatchesAtTheEnd`
  and `MachineLibraryGroupTest#aMachineTornDownMidRecipeLosesTheBatchAndTakesTheNext`.
  Actual recipes consume their inputs before powered work, deliver their registered outputs at
  completion, and leave no aborted output after an integrated port is broken and rebuilt. The
  same controller then consumes a fresh batch; the item case also verifies its exact delivered
  item types, metadata and counts after rebuilding. Independent inversions cover early delivery,
  lost progress, missing delivery, retained pending state and delivery of an aborted batch.
- **INV-LVP-11 [A][BEH]** A powered, enabled, formed machine consumes at least one input and ends with the recipe's item or fluid output in an
  output hatch, for the nine recipe machines; cargo transits between linked railguns through the hatches. Pinned by
  `ArcFurnaceRecipeEndToEndTest#arcFurnaceRunsFirstRegisteredRecipe`, `CentrifugeRecipeEndToEndTest#centrifugeRunsFirstRegisteredRecipe`,
  `ChemicalReactorRecipeEndToEndTest#chemicalReactorRunsFirstRegisteredRecipe`, `CrystallizerRecipeEndToEndTest#crystallizerRunsFirstRegisteredRecipe`,
  `ElectrolyserRecipeEndToEndTest#electrolyserRunsFirstRegisteredRecipe`, `LatheRecipeEndToEndTest#latheRunsFirstRegisteredRecipe`,
  `PrecisionAssemblerRecipeEndToEndTest#precisionAssemblerRunsFirstRegisteredRecipe`,
  `PrecisionLaserEtcherRecipeEndToEndTest#precisionLaserEtcherRunsFirstRegisteredRecipe`,
  `RollingMachineRecipeEndToEndTest#rollingMachineRunsFirstRegisteredRecipe`,
  `MachineGuiClientGroupTest#cargoTransitsBetweenLinkedRailgunsClientSide`.
- **INV-LVP-12 [T][BEH]** Machine speed is the product of the multipliers of the cells replaced at formation, reset to 1 on deconstruction;
  recipe time never drops below one tick. `TileMultiPowerConsumer.java:109-140,271-277`, `TileMultiblockMachine.java:591`.
  Pinned by `MachineLibraryGroupTest#aMachineRunsAtTheSpeedOfTheMotorItWasLastFormedWith`
  (different motors across formations of one controller) and
  `MachineRecipeSpeedFloorTest#acceleratingCellsMultiplyOncePerFormationAndRecipeTimeHasAOneTickFloor`:
  several actual accelerating coils combine, re-forming them does not retain the old product,
  and a short recipe loaded through the real startup XML path has one tick of work and delivers
  its exact item output after that powered update. Independent inversions cover the product,
  reset, missing floor and lost work progress.
- **INV-LVP-13 [V][T]** `MultiBattery` conserves both ways: `acceptEnergy` passes the remainder on, `extractEnergy` asks each battery only
  for what is still owed. `util/MultiBattery.java:26-37,68-80`; `MachineEnergyBoundaryTest`. Pinned by
  `MachineEnergyBoundaryTest#aMachineWithTwoPowerPlugsPaysItsRequestOnceInTotal`.
- **INV-LVP-14 [T][BEH]** A `PowerMultiplier` ≠ 1 scales what a multiblock consumer — recipe machines included — must hold to run AND what it
  spends, by the one figure `requiredPowerPerTick` / `usedPowerPerTick`. `TileMultiPowerConsumer.java:164,208-217`,
  `TileMultiblockMachine.java:142`, `tile/TileEntityRFConsumer.java:119-124`.
  `GameDirSeed.libVulpesConfig` can now supply the actual integer `general/I:PowerMultiplier` in
  `config/libvulpes.cfg` before preInit. `MultiblockStartupPowerMultiplierTest#aStartupMultiplierControlsAdmissionAndSpendingForRecipesAndTerraforming`
  exercises a real boot at 3: a lathe, atmosphere terraformer and astrobody data processor must refuse
  underfunded work, then advance their actual work counter and spend the scaled cost when funded. The
  direct RF-consumer leg is pinned by
  `RfConsumerStartupPowerMultiplierRegressionTest#actualRegenerationMustSpendTheSameScaledCostThatAdmitsItsOperation`
  (a real recirculator computes its scaled cost once, admits the operation on that figure and
  debits the same figure), and the railgun's ordinary powered entry by
  `RailgunPoweredUpdateRegressionTest#aFundedOrdinaryUpdateMustDeliverCargoAndPayTheStartupScaledCost`.
- **INV-LVP-15 [A]** Window-property values are 16 bits on the wire; a module sending more must split. `SPacketWindowProperty.java:52`,
  `inventory/modules/ModulePower.java:41-93`. No test pins it: the client test that pinned the energy
  split across both word boundaries (`windowPropertiesReconstructEnergyAcrossBothWordBoundaries`) was
  lost in a branch merge; the generic 16-bit fold law survives under INV-RASM-14
  (`ShortWirePartsTest`), which does not drive `ModulePower`'s own encode/reconstruct pair.
- **INV-LVP-16** — retired.
- **INV-LVP-17 [A][BEH]** Slot acceptance is the `Slot` subclass's, never the inventory's `isItemValidForSlot`, for slots built by
  `ModuleSlotArray` (quick-move included). `inventory/modules/ModuleSlotArray.java:61`. No test pins
  this: the only measurement touching it is a note in the witness of
  `MachineGuiClientGroupTest#shiftClickingChipMovesItIntoTheGuidanceComputer` (INV-LVP-18's pinner) --
  making `isItemValidForSlot` refuse the chip left that quick-move green, because the container's
  quick-move never asks it -- an observation beside that method's own assertion, not a pin of this clause.
- **INV-LVP-18 [T][BEH]** Shift-click from the player inventory moves a stack into a machine's module slot and the move is server state.
  `inventory/ContainerModular.java:116-150`. Pinned by `MachineGuiClientGroupTest#shiftClickingChipMovesItIntoTheGuidanceComputer`.
- **INV-LVP-19** — retired.
- **INV-LVP-20 [T][SYS]** A pointer persists its master's offset from its own block position, so moving
  the structure preserves the same part-to-controller relationship before any repair tick. The master
  tile is resolved lazily; changing the link or reading NBT clears the cached tile.
  `tile/TilePointer.java:116-121,147-165`. Real formed-core assembly is the relocation test region.
  Pinned by `PowerPortPointerPersistenceTest#coordinatesSurviveReloadWithoutSerializingOrEagerlyResolvingTheMaster`:
  actual chunk reload preserves all coordinates, reading an update on a live tile leaves its cache
  unresolved, a replaced master is re-fetched, and the pointer's save is independent of its master's payload.
- **INV-LVP-21 [V][BEH]** A hatch is mastered by the last controller that integrated it; the earlier master is not notified.
  `TileMultiBlock.java:423-438,574-576`.
- **INV-LVP-22 [T][BEH]** A linker bound to an `ILinkAimedTile` hands it the block or creature the player's line of sight lands on.
  `LinkerDesignation#bind`, `TileWeaponConsole#onLinkAimed` [V]. Pinned by
  `WeaponClientGroupTest#aPlayerNamesTheBatteryItsTargetByLookingAtItThroughALinker` (client).
- **INV-LVP-23 [T][BEH]** An output-only fluid hatch refuses external fills and accepts internal ones; at integration it is classed by
  `isOutputOnly`. `TileFluidHatch.java:98-103,135-143`, `TileMultiBlock.java:582-588`. Pinned by
  `MachineLibraryGroupTest#aRecipeTakesItsInputsAtTheStartAndDeliversToTheOutputHatchesAtTheEnd` (an outside fill through the
  Forge capability takes nothing; the machine's own fill lands the recipe's output there; a misclassed hatch stops the recipe).
- **INV-LVP-24 [T][BEH]** Plug capacity is `10^tier × 10000 × energy_multiplier` at construction; a saved `maxEnergy` overrides it on load.
  `TilePlugBase.java:47-49,100-104`.
  Pinned by `PowerPortCapacityPersistenceTest#startupMultiplierScalesEachTierAndPersistedCapacityOverridesIt`:
  a startup multiplier of 2.5 scales the constructed store and four tier cases; distinct saved
  capacities survive actual chunk unload/reload rather than being replaced by the construction formula.
- **INV-LVP-25 [T][BEH]** The world moves energy through a power plug only in the plug's direction: through Forge
  Energy nothing is drained out of an input plug and nothing is pushed into an output plug, while the plug's owner
  still moves energy through the store the other way (`cap/ForgePowerCapability.java:20-31`; MECH-LVP-09). Pinned by
  `MachineEnergyBoundaryTest#anInputPlugCannotBeDrainedThroughForgeEnergy`, `…#anOutputPlugCannotBeFilledThroughForgeEnergy`.
- **INV-LVP-26 [T][BEH]** A single-block consumer takes energy and gives none to an outside caller, through Forge
  Energy or through its own store interface: it declares it cannot be extracted from, and both the capability and its
  own `extractEnergy` honour that (`tile/TileEntityRFConsumer.java:26-29, 155-160`). Pinned by
  `MachineEnergyBoundaryTest#aConsumerCannotBeDrainedByAnOutsideCaller`.
- **INV-LVP-27 [T][BEH]** Resetting a linker forgets its binding's dimension as well as its position: afterwards it
  reads as unbound and answers dimension -1 to every reader (`items/ItemLinker.java:165-174`; MECH-LVP-16). Pinned by
  `LinkerBindingTest#aResetLinkerForgetsTheDimensionOfItsOldBinding`.
- **INV-LVP-28 [T][BEH]** A machine packet only a screen sends is taken only from a sender who has THAT machine's screen
  open — his open container is a `ContainerModular` that is the screen of the addressed machine — and only with a value
  the screen can produce, such as a slider position inside the slider's range; a rocket assembler takes its stored
  energy and build progress from no client at all (`network/PacketSenderCheck.java:99-102`,
  `inventory/ContainerModular.java:57-59`; host `TileStationGravityController.java:289-304`,
  `TileStationAltitudeController.java:265`, `TileStationOrientationController.java:239`,
  `TileRocketAssemblingMachine.java:1256-1272`, `TileWarpController.java:558-560`; MECH-LVP-12). Pinned by
  `ClientPacketSenderServerGroupTest#aStationControllerTakesATargetOnlyFromItsOwnOpenScreen`,
  `…#anAssemblerTakesNoStateFromAClientAndItsButtonsOnlyFromItsScreen`,
  `…#aWarpMonitorTakesADestinationOnlyFromItsOpenScreen`.
- **INV-LVP-29 [T][BEH]** A ghost block the projector lays into a cell that held a replaceable block puts that block back
  when it fades, never air (`tile/TileSchematic.java:55-56`, `items/ItemProjector.java:224-226`; MECH-LVP-16). Pinned by
  `ClientPacketSenderServerGroupTest#aProjectionPutsBackWhatItStoodInWhenItFades`.
- **INV-LVP-30 [T][BEH]** Tearing a machine down leaves its hatches holding what they held: a part whose unformed block
  keeps a tile keeps THAT tile, and only a part whose unformed block has none is invalidated
  (`tile/multiblock/TileMultiBlock.java:260-269`; MECH-LVP-05). Pinned by
  `MachineLibraryGroupTest#tearingDownAMachineLeavesItsHatchesHoldingWhatTheyHeld`.
- **INV-LVP-31 [T][BEH]** One input stack is never promised to two ingredients: an ingredient is paid only from what
  earlier ingredients left of a slot, so a recipe listing an item twice needs two of it; and starting a recipe takes
  exactly the slots its check claimed, except an ingredient the machine keeps, which stays in its slot
  (`tile/multiblock/TileMultiblockMachine.java:308-344,361-389`, host `TilePrecisionLaserEtcher.java:59-60`;
  MECH-LVP-07). Pinned by `MachineLibraryGroupTest#anIngredientListedTwiceNeedsAndTakesTwoItems`,
  `…#theEtcherTakesWhatItsCheckClaimedAndKeepsItsLens`.
- **INV-LVP-32 [T][BEH]** A recipe draws each fluid ingredient once in total, however many fluid input hatches could pay
  it: each hatch is asked only for what is still owed (`tile/multiblock/TileMultiblockMachine.java:392-414`;
  MECH-LVP-07). Pinned by `MachineLibraryGroupTest#aRecipeDrawsItsFluidOnceAcrossTwoFluidInputHatches`.
- **INV-LVP-33 [T][BEH]** A controller whose part stands in a chunk that is not in memory refuses to form, and asking
  never loads that chunk (`tile/multiblock/TileMultiBlock.java:406-409`; MECH-LVP-03). Pinned by
  `MachineLibraryGroupTest#formingAMachineDoesNotLoadThePartsChunkItAsksAbout`.
- **INV-LVP-34 [T][BEH]** A part whose chunk unloads un-completes its controller even when the controller stands across a
  chunk border and its own chunk stays loaded: a part reaches its master whenever the master's OWN chunk is loaded
  (`tile/TilePointer.java:82`, `tile/multiblock/hatch/TileInventoryHatch.java:172-180`; MECH-LVP-05). Pinned by
  `MachineLibraryGroupTest#aPartUnloadingAcrossAChunkBorderUncompletesItsController`.
- **INV-LVP-35 [T][BEH]** A recipe machine that is not complete tries to form again on its own every
  `FORMATION_RETRY_PERIOD_TICKS` of world time, so one whose part's chunk unloaded and came back forms again without a
  click (`tile/multiblock/TileMultiblockMachine.java:135`, `tile/multiblock/TileMultiPowerConsumer.java:194-199`;
  MECH-LVP-06). Pinned by `MachineLibraryGroupTest#aRecipeMachineWhosePartCameBackFormsAgainOnItsOwn`.
- **INV-LVP-38 [T][SYS]** A SIMULATED extraction from an output plug changes nothing: it answers what a
  real one would take and leaves the stored energy where it was (`TilePlugBase#extractEnergy` passes
  `simulate` through to the store; a consumer's door refuses extraction outright, INV-LVP-26). Pinned by
  `OutputPlugSimulateTest#aSimulatedExtractionLeavesTheEnergyWhereItWas`.
  FOR: design decision: Forge Energy is the one energy interface, with no interface of our own — so its
  contract, simulate included, is the one every machine honours.
- **INV-LVP-36 [T][BEH]** A ship's own motion never takes a block aboard it out of a sender's reach: a seated
  pilot's input reaches his seat however fast his ship flies. The physics mod moves a ship at the END of a world
  tick (`EventsCommon.java:248-250`), and the same END phase at LOWEST priority — after the ships have moved —
  re-seats every bound rider at his seat's live position through the transform that tick just wrote
  (`integration/vs/DeckFollowsItsShip.java:26-30` → `entity/EntityDummy.java:484`; both sides read their own
  synced transform, so client and server agree), so a packet judged at the start of the next tick is measured
  by its machine gate (`INetworkMachine#canBeUsedBy` → `MachineReach.reaches`) against the pose the sender was
  just re-seated at — a tick of the ship's travel never opens a gap (MECH-LVP-12). The GUI path keeps the older
  double measurement — where the ship held the block the tick before as well as where it holds it now, the nearer
  counting (`network/PacketSenderCheck.java:69`; the modular container is its sole remaining production caller,
  `inventory/ContainerModular.java:171`). Pinned by
  `VSGroundFlightGroupTest#aSeatedPilotIsHeardAtAnySpeedOfHisShip`.

Assumptions: one of 24 (`[A]` on the tile-id domain above) — within the 10 % bound of the methodology's P3.

- **INV-LVP-37 [T][BEH]** A modular screen of a world tile remains usable only while the same live tile
  occupies its address in the player's world and is within the machine-packet reach (including ship
  motion), in addition to the target's own conditions. A tile inside a rocket is instead checked against
  its owning live rocket and current storage membership: passengers or players within the rocket's
  existing screen range may use it. Item and entity screens retain their own rules. A previously opened
  rocket screen grants no access to a different container. `inventory/ContainerModular.java:159-180`.
  Pinned by `MachineContainerAccessTest#aWorldMachineNeedsReachAndItsOriginalTile` and
  `MachineContainerAccessTest#aRocketTileUsesTheRocketRangeInsteadOfItsLocalAddress`, and the client
  close by `MachineGuiClientGroupTest#aMachineScreenClosesWhenItsPlayerLeavesReach`.
- **INV-LVP-39 [T][BEH]** A per-operation cost a subclass declares as zero is charged as zero. The update
  loop's 1-FE floor exists for a positive declaration the power multiplier has made fractional, never
  as a tax on a machine that priced its work elsewhere (per stage, per part) — flooring a declared zero
  bills such a machine for its refusals too. `tile/TileEntityRFConsumer.java:119-124`; the service
  station is the zero-declarer (0 without an assembler). Pinned by
  `RepairWelderTest#everyRefusalOfTheServiceStationIsItsOwnAnswerAndCostsNothing`.
- **INV-LVP-40 [T][SYS]** The tank indicator module transports tank level and fluid identity over three 16-bit window-property lanes — lane 0 low 16 bits of mB amount, lane 1 high 16 bits of mB amount, lane 2 registry fluid id (`-1` when the tank has no fluid) — and each lane's dirty check is independent: `needsUpdate(localId)` compares that lane's current half or fluid id against its own previous baseline, `isUpdateRequired(localId)` returns `needsUpdate(localId)` without waiting for a later tick, and `sendChanges` updates that lane's own baseline on send (`inventory/modules/ModuleLiquidIndicator.java:80-101,178-191`). On the receiving side every `onChangeRecieved` stores that lane's word and reconciles all three received lanes together (`onChangeRecieved` `:108-119`, `reconcileTank` `:121-158`): target fluid is the registry fluid for the received id (or none for `-1`), target mB is 0 when target fluid is none or requested mB is `<= 0` and otherwise `min(requested, capacity)` — never a 1 mB floor over an empty request; target mB 0 drains any held mirror fluid to 0 mB; a differing fluid is fully drained before the new fluid is filled (no previous fluid refilled during or after the lane delivery that carries the new fluid id, and exact convergence to the declared fluid and mB once all three lanes have arrived in any order); and when target state already matches the mirror, no drain and no fill calls are made. An unregistered non-`-1` fluid id never substitutes another fluid and never leaves one standing from a fallback fill: the mirror is drained empty, and the module logs a WARN naming the unknown fluid id to logger `ModuleLiquidIndicator` at most once per module instance (`:57-65,130-137`), staying empty on subsequent lanes and further unknown ids. Pinned by `ModuleLiquidIndicatorTest#laneWordsReportEachHalfIndependentlyWithoutTickWait`, `ModuleLiquidIndicatorTest#mirrorConvergesToExactStateAcrossLaneOrdersAndDrainsToZero` and `ModuleLiquidIndicatorTest#switchingFluidAndUnknownIdsNeverLeaveOrInventWrongFluid`. REGIONS: `empty-initial-sync`, `high-word`, `lane-permutation`, `drain-to-zero`, `fluid-switch`, `unknown-fluid-id`, `repeat-application`. FOR: maintainer ruling 2026-12-23, *"ну так пофикси"* (gloss: ordered fix of the tank module and machine readout bugs).
- **INV-LVP-41 [T][SYS]** `TileMultiblockMachine` batch-list NBT and readout wire codecs round-trip and clear symmetrically, without touching base machine codecs. `writeToNBT` writes `outputItems`, `inputItems`, `outputFluids` and `inputFluids` as `NBTTagList` compounds only when the corresponding list field is non-null, and `readFromNBT` first sets all four list fields to null and then loads only keys present via `hasKey` (`TileMultiblockMachine.java:628-737`). Consequently a live batch on a rolling machine with water serializes its list keys, its item input and output stacks, its `fluidInputs` list, `active` flag and `timeTicks` (`recipeReadoutTag`/`buildRecipeReadoutTag` `:740-788`) identically after `readFromNBT` into a fresh detached peer and `writeToNBT` again (with `inputFluids` key present on that live batch and `fluidInputs` count equal to the recipe's fluid ingredient count); and loading a batchless tag (from a fresh instance holding none of the four keys) into a peer that held a batch nulls all four list fields — `getInputs()` and `getOutputs()` null, neither `inputFluids` nor `outputFluids` re-serialized, readout `fluidInputs` count 0 and neither item compound holding a non-empty stack (`:690-691,694-736,750-773,790-798`). On `PacketMachine`, machine byte id `NET_RECIPE_READOUT` (`2`, `TileMultiblockMachine.java:41`) writes `buildRecipeReadoutTag()` as one `ByteBufUtils` NBT and decodes it into outer `readout` compound equal to the live server `recipeReadoutTag()` (`:809-826`), while base machine id `POWERERROR` (`1`) still writes and reads its single boolean (`hadPowerLastTick`) on a detached peer — byte count read `1`, flag preserved, no `readout` key (`TileMultiPowerConsumer.java:344-363`). The test observation verb runs `readFromNBT`/`useNetworkData` on detached peers so the world's live batch is never consumed by a read (`INV-LVP-41` codec checks are peer-local). Pinned by `MachineLibraryGroupTest#aBatchlessLoadClearsHeldListsAndBatchNbtRoundTrips` and `MachineLibraryGroupTest#recipeReadoutWireCodecCarriesSnapshotAndBaseIdsSurvive` (server). FOR: maintainer ruling 2026-12-23, *"ну так пофикси"* (ordered repair of the machine readout and NBT persistence bugs).
- **INV-LVP-42 [T][BEH]** A formed, powered, enabled recipe machine's `recipeReadoutTag()` on the server describes the batch actually executing, and returns to idle after that single batch finishes. While running (`isRunning()` and `outputItemStacks != null`), `active` is true (`TileMultiblockMachine.java:748`), `itemInput` and `itemOutput` name the first non-empty stack of `inputItemStacks` and `outputItemStacks` (matching the executing recipe's declared item input and output ids, metadata and counts for item input and count for item output), `timeTicks` equals `completionTime` — the batch cycle length in ticks, equal to the recipe's declared time at unit time multiplier and equal to the machine's `totalProgress` (`TileMultiblockMachine.java:591`, `TileMultiPowerConsumer.java:72-79`); `fluidInputs` lists `inputFluidStacks` (`:594,763-773`) — empty (`count` 0) for a fluidless sawmill recipe (`LOG` meta 0 to 6 `PLANKS`) and holding water `100` mB (`fluid` water, `amount` 100, list length 1) for a rolling recipe taking one item input and `100` mB water — and `tankAmount` equals the mB actually remaining in the input fluid hatches after the once-per-batch start drain (`:392-414,778-786`), i.e. injected water minus recipe water (`900` from `1000` mB), cross-checked against `fluid stored` on the liquid hatch. After exactly one batch (exact declared item count placed into slot 0 of the input hatch, so none remains to re-trigger) completes (`completionTime` ticks plus slack), `processComplete` dumps the output count to the output hatch, nulls all four batch lists and `onInventoryUpdated` finds nothing further to run (`:191-206,582-617`), so readout `active` is false, `fluidInputCount` is 0, sawmill `itemInput` is empty and `machine info` `isRunning` is false, with the output hatch holding `outCount` of the recipe's output item. Pinned by `MachineLibraryGroupTest#serverRecipeReadoutTracksRunningBatchAndReturnsToIdle` (server, real `cutting` and `rolling-machine-passive` fixtures, ordinary `energy inject`, `fluid inject` and hatch item fill; multi-recipe chaining, `PowerMultiplier` other than 1 and mid-batch reload are not walked by that method). FOR: maintainer ruling 2026-12-23, *"ну так пофикси"* and the item-3 requirement to see recipes executing on the machines.

- **INV-LVP-43 [T][SYS]** `MaterialRegistry` binds every generated block's model MRL in that registry's own domain.
  The constructor stores its `registryDomain` argument in the instance field `registryDomain`
  (`api/material/MaterialRegistry.java:51,62-63`), and `registerOres` registers `product*` items and
  `ore`/`metal`/`coil` blocks under that same domain (`setRegistryName(registryDomain, ...)`,
  `api/material/MaterialRegistry.java:119,158-160`). For each material slot on the client it takes
  `str = ore.getOreDictNames()[g]` on the first alias (`g == 0`, `api/material/MaterialRegistry.java:188,193`)
  and builds `ore`/`block`/`coil` + `str`
  model names prefixed by `registryDomain + ":"`, passing `new ModelResourceLocation(oreName, "inventory")` to
  `ModelLoader.setCustomModelResourceLocation(itemBlock, j, ...)` — three call sites, all prefixed by
  `registryDomain`, and `MaterialRegistry` contains no `activeModContainer` lookup, which would resolve to the
  host `stellurgy` container during registration even for libVulpes' registry
  (`api/material/MaterialRegistry.java:187-218`). Thus libVulpes' instance `new MaterialRegistry(REGISTRY_DOMAIN)`
  (`REGISTRY_DOMAIN = "libvulpes"`, `LibVulpes.java:84,120`) binds `libvulpes:orealuminum#inventory`-style MRLs
  whose item model JSONs exist under `assets/libvulpes/models/item/` (non-empty `ore*`, `block*` and `coil*` sets
  plus `orealuminum.json`, `blockaluminum.json`, `coilaluminum.json`), and Stellurgy's instance
  `new MaterialRegistry(Constants.modId)` with `Constants.modId = "stellurgy"` (`Stellurgy.java:304`,
  `src/pure/java/dev/stannismod/stellurgy/api/Constants.java:4`) binds `stellurgy:...` MRLs whose block metal
  item models include `assets/stellurgy/models/item/blocktitaniumaluminide.json` and `blocktitaniumiridium.json`.
  REGIONS: `material mrl domain field`, `registry domain consistency`.
  FOR: maintainer ruling 2026-12-24 «при правках моделей и прочих ресурсов НЕ требуется запускать клиентские тесты, достаточно чекера корректности формата» (gloss: model and resource edits are verified by format and binding checkers without client or server boots).
  Pinned by `unit/AssetBindingsContractTest#materialRegistryModelMrlsUseTheirRegistryDomain`.

## Failure modes & edge cases

- **Tearing a machine down loads its unloaded chunks, by design** — `deconstructMultiBlock` reads every cell; the formation walk
  does not (MECH-LVP-03). Ruled 2026-10-07: those chunks existed at formation, so this loads and never generates,
  on a rare player act, while skipping a cell would leave its parts formed with nothing to undo them.
- **Mid-recipe teardown** loses the batch: inputs were taken at start (INV-LVP-10).
- **Material block groups.** `registerOres` fills each group of 16 with that group's own block count (`MaterialRegistry.java:169`);
  the group count is `(len + 15) / 16`, and ≥ 16 materials is unpinned — no registry that large exists, and building one
  writes Forge registries.
- **`HashedBlockPosition.y` is a `short`** (`util/HashedBlockPosition.java:11,16,22`); heights beyond ±32767 wrap silently.
- **`ModuleProgress.setTooltip(null/"")` dereferences an unset list** (`inventory/modules/ModuleProgress.java:23,38-40`).

## Integration seams

`PacketMachine.withPayload(machine, id, bytes)` captures a defensive copy of an
outbound viewer request. Encoding uses those captured bytes instead of asking a
mutable tile to recreate a selected entry id. The address header and game-thread
sender/world/reach checks are unchanged. Ordinary packets still ask their machine
to write its payload. The satellite archive uses this seam for save/delete context;
its full history is fetched explicitly, not bundled into every live contact update.

- **Host (`Stellurgy`)**: drives the lifecycle (`H:Stellurgy.java:574`, `H:Stellurgy.java:1441`, `H:Stellurgy.java:1551`), builds the
  one GUI-handler chain (`H:Stellurgy.java:1459`), registers recipe files (`H:Stellurgy.java:778-788`), registers prototypes with the
  projector (`H:Stellurgy.java:1576-1581`), sets `TilePlugBase.energy_multiplier` and `TileFluidHatch.capacityMultiplier`
  (`H:Stellurgy.java:1697-1698`), owns the second `MaterialRegistry` (`H:Stellurgy.java:311`), and owns packet order
  (`PacketRegistry`). Only `ClientProxy` (`client/ClientProxy.java:33`) reaches back into the host object; the only other host package
  libVulpes imports is `api` (`Constants`).
- **Capabilities ([C5](../30-contracts/C5-capabilities-events.md))**: Forge Energy, item handler (hatches), fluid handler (fluid
  hatch), Tesla (optional), GregTech `IEnergyContainer` adapter (`compat/GTEnergyCapability.java`, optional).
- **Mixin ([C6](../30-contracts/C6-mixin-asm-at.md))**: `JetpackKeys` is implemented on `EntityPlayer` by Stellurgy's
  `MixinEntityPlayerJetpackKeys` (`MixinEntityPlayerJetpackKeys.java:14`; listed in `mixins.stellurgy.json`).
- **Wire ([C2](../30-contracts/C2-network-wire.md))**: the libVulpes packets are wire ids 0, 1, 2, 6 (CON-C2-03).
- **JEI**: `compat/jei/LibVulpesPlugin.java` hides the phantom and placeholder blocks.
- **Assets**: `assets/libvulpes/**` (blockstates, models, five lang files, `defaultrecipe.xml`).

## Config surface

| flag | where | mechanic | full-disable path |
|------|-------|----------|-------------------|
| `general.PowerMultiplier` (default 1) | `config/libvulpes.cfg` | MECH-LVP-06, INV-LVP-14 | none; `1` is identity |
| `general.EUPowerMultiplier` (default 4) | `config/libvulpes.cfg` | MECH-LVP-09 (EU→FE for IC2/GT plugs) | none |
| `blockEnergyHatchCapacityMultiplier`, `blockLiquidHatchCapacityMultiplier` | host `StellurgyConfiguration` | `TilePlugBase.energy_multiplier`, `TileFluidHatch.capacityMultiplier` | none; read once by the host |

The file is libVulpes' own (`<REGISTRY_DOMAIN>.cfg`, not the host's) and is read in `preInit` [V] `LibVulpes.java:310-318`. It is
**not** listed in [C4](../30-contracts/C4-config-surface.md).

## Test coverage

| invariant | test |
|-----------|------|
| INV-LVP-07 | `MultiblockControllerPreAssemblyTest#observatoryPreAssemblyContract` (`:135`); the four `ObservatoryMultiblockTest` formation methods (`:102,127,156,185`) (server) |
| INV-LVP-11 | `MachineRecipeEndToEndKit.java:293,311,337` via `ArcFurnace/Centrifuge/ChemicalReactor/Crystallizer/Electrolyser/Lathe/PrecisionAssembler/PrecisionLaserEtcher/RollingMachine` `RecipeEndToEndTest`; `MachineGuiClientGroupTest#cargoTransitsBetweenLinkedRailgunsClientSide` (`:527`) (client) |
| INV-LVP-18 | `MachineGuiClientGroupTest#shiftClickingChipMovesItIntoTheGuidanceComputer` (`:611`) (client) |
| INV-LVP-38 | `OutputPlugSimulateTest#aSimulatedExtractionLeavesTheEnergyWhereItWas` (unit) |
| INV-LVP-22 | `WeaponClientGroupTest#aPlayerNamesTheBatteryItsTargetByLookingAtItThroughALinker` (client) |
| teardown does not throw | `SpaceElevatorUnlinkedDeconstructTest.java:71` (a machine whose master was never linked) |
| INV-LVP-30 … INV-LVP-35 (formation, teardown, re-form, claims, fluid draw) | `MachineLibraryGroupTest` (server) |
| INV-LVP-23; parts of INV-LVP-06, -08, -10, -12 (named at each clause) | `MachineLibraryGroupTest` (server) |
| INV-LVP-13, INV-LVP-25, INV-LVP-26, MECH-LVP-09 | `MachineEnergyBoundaryTest` (unit) |
| INV-LVP-05, INV-LVP-28, INV-LVP-29, MECH-LVP-12, MECH-LVP-16 (projector) | `ClientPacketSenderServerGroupTest` (server); `RocketPacketSenderClientGroupTest` (client) |
| INV-LVP-27, MECH-LVP-16 (linker reset) | `LinkerBindingTest` (unit) |
| INV-LVP-36 (reach aboard a moving ship) | `VSGroundFlightGroupTest#aSeatedPilotIsHeardAtAnySpeedOfHisShip` (client) |
| INV-LVP-37 (screen identity and reach) | `MachineContainerAccessTest` (server); `MachineGuiClientGroupTest#aMachineScreenClosesWhenItsPlayerLeavesReach` (client) |
| INV-LVP-40 | `ModuleLiquidIndicatorTest` (unit) |
| INV-LVP-41 | `MachineLibraryGroupTest#aBatchlessLoadClearsHeldListsAndBatchNbtRoundTrips`, `MachineLibraryGroupTest#recipeReadoutWireCodecCarriesSnapshotAndBaseIdsSurvive` (server) |
| INV-LVP-42 | `MachineLibraryGroupTest#serverRecipeReadoutTracksRunningBatchAndReturnsToIdle` (server) |
| INV-LVP-43 | `test/unit/AssetBindingsContractTest.java:1294` (`AssetBindingsContractTest#materialRegistryModelMrlsUseTheirRegistryDomain`) |

No test located for: the restoration of a replaced block's tile, `ModuleBase` sync cadence, the material registry's lookups and metadata round-trips (only its model MRL domain is pinned, `INV-LVP-43`), the linker's unbound/other-dimension
replies, a `PowerMultiplier` ≠ 1 (INV-LVP-14). (Searched `src/test/**` for
`TilePlaceholder|MaterialRegistry|ModulePower|EmbeddedInventory|InputSyncHandler`.)

## Contradictions with existing docs

- [C3](../30-contracts/C3-registry-ids.md) `R6` says no `MissingMappings` handler exists anywhere (`C3-registry-ids.md:193`); one does
  (`LibVulpes.java:284-293`, registered at `:307`) — the doc predates the import.
- C3 `:225` counts 63 tile ids "all Stellurgy-prefixed" and lists none of the libVulpes tile, block, item or material ids above.
- [network-wire](./network-wire.md) `:194-196` (Open questions) says the discriminator comes from a counter inside libVulpes and is
  "not verifiable from `src/main`"; it is the list index in `PacketHandler.java:56-58`. Its `INV-NW-01` (`:122`) cites
  `BasePacket.idMap`, which is empty (`BasePacket.java:37-42`). Both it (`:27`) and C2 (`C2-network-wire.md:14`) still call the
  transport "foreign"; it is in-repo since 2026-09-29.
- [inventory-containers](./inventory-containers.md) `:30` says the framework is "owned by no subsystem doc yet"; this doc is its owner.
- [C4](../30-contracts/C4-config-surface.md) has no row for `libvulpes.cfg`.

## Open questions

1. Areas that would need their own sub-doc: the ~30 `Module*` widgets (`ModuleContainerPan*`, `ModuleLiquidIndicator`,
   `ModuleBlockSideSelector`), `ItemProjector`'s client-side preview/GUI, `render/RenderHelper`, and the non-multiblock `TileEntity*`
   machine family. Their state is thin and mostly client rendering; they are covered here only as far as other subsystems depend on them.
