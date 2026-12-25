---
id: inventory-containers
owns: [inventory/, integration/affs/AffsGuiRouter.java]
entrypoints: [GuiHandler#getServerGuiElement, GuiHandler#getClientGuiElement, ModulePlanetSelector#onInventoryButtonPressed, ContainerOreMappingSatellite#slotClick, ContainerNavigationComputer#transferStackInSlot, NavCrystalSlot#isItemValid]
depends-on: [api-public, dimension-planets, satellite, util-core, client-render, hyperdrive, navigation]
depended-by: [items, multiblock-machines, infrastructure-tiles, space-stations, wirelessdata, client-render]
contracts: [C2, C5, C7]
confidence: high
---

## Purpose

`inventory/` is the Stellurgy **GUI-backing layer**: the pieces that populate libVulpes' modular-inventory
framework (`ModuleBase`/`GuiModular`/`ModuleContainerPan`) with Stellurgy-specific widgets, plus two
hand-rolled `Container`/`GuiContainer` pairs — the ore-mapping satellite's and the navigation console's —
and one Forge `IGuiHandler`. Almost every class here is a **client-side render/interaction module** or a static
resource table. Ordinary property-sync plumbing (`numberOfChangesToSend`/`needsUpdate`/`sendChanges`/
`onChangeRecieved`) rides vanilla `Container` properties. The satellite series/preparation modules
instead request explicit bounded/read-only tile frames through the owning tiles' machine packets;
the tile owns persistence and sender validation, while the module owns only its viewer's selections.
The navigation console's window (`inventory/nav/`) is the one GUI here built on the gext component
tree rather than libVulpes' module grid: its widgets are gext components, its container a plain
`Container` whose slot law is its own.

## Responsibility boundary

**Owns:** the Stellurgy `GuiHandler` + its one id `ORE_MAPPING_SATELLITE`; the ore-mapping `Container`/`Gui`; all `modules/*`
widgets (data bars, planet selector, satellite terminal, side-selector overlay, scroll cache); the
`SlotData` slot type; `IPlanetDefiner` (planet-knowledge gate); and `TextureResources` (the GUI
texture/`ProgressBarImage`/`IconResource` constant registry).
**Does NOT own:** the libVulpes GUI framework itself (`ModuleBase`, `GuiModular`, `ModuleButton`,
`ModuleContainerPan*`, `ModuleSlotArray`, `ModuleNumericTextbox`, `ModuleBlockSideSelector` — the
package `dev.stannismod.stellurgy.libvulpes`, owned by `libvulpes`);
the *tiles/items* that assemble module lists and open the GUIs (owned by their subsystems);
`DataStorage`/`SatelliteData` schemas (`api-public`/`satellite`); GUI *registration* order in
`Stellurgy.java` (`misc-oddities`).

## Shared patterns (described once)

- **Module = render + sync.** Each `Module*` extends a libVulpes `ModuleBase`. Client draws in
  `renderBackground`/`renderForeground`/`renderToolTip`; server↔client value transport is the
  4-method window-property protocol `numberOfChangesToSend / needsUpdate(localId) / sendChanges /
  onChangeRecieved` — the enclosing `GuiModular` container polls it (`MECH-IVC-04`).
- **`DataStorage` bar family.** `ModuleData`, `ModuleAutoData`, `ModuleWirelessBufferBar` share one
  visual (8×40 frame + green fill) and one sync shape (`data.length+1` lanes: N amounts + 1 type
  ordinal; buffer-bar uses amount/max/type). They differ only in buttons/slots (`MECH-IVC-08`).
- **`@SideOnly(Side.CLIENT)`** guards the render-only modules; the two modules that also run on the
  server (`ModuleData`/`ModuleSatelliteTerminal`) branch on `!world.isRemote` before computing state.
- **Item-render buttons.** `ModuleItemSlotButton`/`ModuleBrokenPart` are `ModuleButton` subclasses
  that draw an arbitrary `ItemStack` via `RenderItem` (libVulpes' `ModuleSlotButton` handles blocks only).
- **Static resources.** `TextureResources` is a pure constant holder — every `ResourceLocation`,
  `ProgressBarImage`, and `IconResource` used by Stellurgy GUIs (`C7`).

## Key types & catalogue

ONE GUI-open path: every GUI opens on Stellurgy's container (libVulpes is folded into it and has no
container of its own), and FML keeps one handler per container. `AffsGuiRouter` peels off the AFFS range
(`>= AFFS_GUI_BASE`); everything else reaches the **Stellurgy** `GuiHandler` below, which serves its own one
id and forwards every other id to libVulpes' `GuiHandler` (`guiId.MODULAR*`, ordinals 0-3). All `Module*`
rows are client widgets unless noted "sync" (crosses wire).

| class | base / kind | role | sync lanes | key cite |
|-------|-------------|------|-----------|----------|
| `GuiHandler` | Forge `IGuiHandler` | serves `ORE_MAPPING_SATELLITE`; intercepts `MODULARNOINV` over a navigation computer; forwards every other id to libVulpes' handler; item-held guard when `x==-1 && y<-1` | — | inventory/GuiHandler.java:28,41,50,58,64,71,89,93,102 |
| `ContainerOreMappingSatellite` | `Container` | 9 hotbar slots; `slotClick` tags a slot "selected" if its OreDict name starts `ore`/`gem`/`dust` | — | ContainerOreMappingSatellite.java:20,44 |
| `GuiOreMappingSatellite` | `GuiContainer` | async ore-scan viewport: worker `Thread`→`scanChunk`, WASD pan, ↑/↓ zoom, dynamic texture | — | GuiOreMappingSatellite.java:48,84,128 |
| `GuiProgressBarContainer` | abstract `GuiContainer` | directional progress-bar draw helpers (dead: no subclass) | — | GuiProgressBarContainer.java:18 |
| `GuiPlanetButton` | libVulpes `GuiImageButton` | button that renders a live 3D planet via `RenderPlanetarySky` | — | GuiPlanetButton.java:22,52 |
| `GuiSpySatellite` | `GuiScreen` | empty stub (holds a `TileEntity`, no render) | — | GuiSpySatellite.java:7 |
| `IPlanetDefiner` | interface | `isPlanetKnown`/`isStarKnown` gate for selector visibility | — | IPlanetDefiner.java:6 |
| `TextureResources` | constants | GUI textures, `ProgressBarImage`, `IconResource` registry | — | TextureResources.java:13 |
| `ContainerTypes` | — | empty placeholder class | — | ContainerTypes.java:3 |
| `SlotData` | `Slot` | accepts only `IDataItem`; stack limit 1 | — | SlotData.java:19,24 |
| `ContainerNavigationComputer` | `Container` | the nav console's window: source + ship crystal slots and the hotbar; `transferStackInSlot` moves a hotbar crystal only into the ship slot (refusing non-crystals) and a crystal slot's stack into the hotbar; holds the inspected dossier (`selectForInspection`/`acceptBodyInfo`) | — | ContainerNavigationComputer.java:44-56,71-103,110,125 |
| `NavCrystalSlot` | `Slot` | accepts only a memory crystal; stack limit 1 | — | NavCrystalSlot.java:26,31 |
| `GuiNavigationComputer` | gext `ExtendedGuiContainer` | the nav console's screen (616×346): camera + selection state that survives resize, button dispatch through the wire map, the vanilla slot/cursor pipeline with the gext tree between them, and the read-only map report | — | GuiNavigationComputer.java:169,182,467,620,774,918 |
| `inventory/nav/` widgets | gext `GBasic`/`GButton` | `NavButton` (tagged palette button), `NavTextLine` (fitted one-line label), `NavTextBox` (vanilla `GuiTextField` in a bordered box), `NavForecastBox` (wrapped, scrolled, bottom-pinned panel), `NavMapWidget` (the star map canvas with the mouse gestures), `NavPalette` (role→colour) | — | NavButton.java:53, NavTextLine.java:22, NavTextBox.java:26, NavForecastBox.java:28, NavMapWidget.java:41, NavPalette.java:14 |
| `ModulePlanetSelector` | `ModuleContainerPan`, `IButtonInventory` | full planet/star/galaxy map: build button tree, zoom/pan, up/select/list verbs, selection ring; forwards `staticModuleList` sync | delegated | ModulePlanetSelector.java:65,613,752 |
| `ModuleButtonPlanet` | libVulpes `ModuleButton` | selector node that spawns a `GuiPlanetButton` | — | ModuleButtonPlanet.java:28 |
| `ModuleSatelliteTerminal` | `ModuleBase` | Satellite Control Center status text; server computes, 9-tick forced burst | 4 (status,ppt,data,max) | ModuleSatelliteTerminal.java:60,107,157 |
| `ModuleSatellite` | libVulpes `ModuleSlotArray` | chip slot that delegates all sync to the held `SatelliteBase` | satellite-defined | ModuleSatellite.java:35,43 |
| `ModuleData` | `ModuleBase`, `IButtonInventory` | data-chip bar + store/load buttons + the slot `dataSlot` makes — a `SlotData` unless the machine overrides it with a slot that asks its own inventory (the satellite terminal, whose data slot also takes the first probe's flight recorder) | data.len+1 | ModuleData.java:38,82,87,117 |
| `ModuleAutoData` | `ModuleBase` | auto in/out data bar, two `SlotData`, no buttons | data.len+1 | ModuleAutoData.java:35,53 |
| `ModuleWirelessBufferBar` | `ModuleBase` | read-only transceiver buffer bar | 3 (amount,max,type) | ModuleWirelessBufferBar.java:43,49 |
| `ModuleContainerPanYOnlyWithScrollCache` | `ModuleContainerPanYOnly` | persists Y-scroll across GUI reopens in the owning machine's `ScrollMemory`; a stateless Forge wheel router | — | ModuleContainerPanYOnlyWithScrollCache.java:27,75,143 |
| `ModuleItemSlotButton` | `ModuleButton` | slot-like button rendering any (non-block) `ItemStack` | — | ModuleItemSlotButton.java:29,49 |
| `ModuleBrokenPart` | `ModuleBase` | renders a broken rocket-part stack + damage-stage tooltip | — | ModuleBrokenPart.java:24,63 |
| `ModulePlanetImage` | `ModuleBase` | draws one planet icon; `properties` set post-construction via `setDimProperties` | — | ModulePlanetImage.java:21,53 |
| `ModuleNumericTextboxWithTooltip` | `ModuleNumericTextbox` | numeric field with a hover tooltip | — | ModuleNumericTextboxWithTooltip.java:19,36 |
| `ModuleSideSelectorTooltipOverlay` | `ModuleBase` | per-face mode tooltip over a `ModuleBlockSideSelector` | — | ModuleSideSelectorTooltipOverlay.java:38,57 |
| `ModuleStellarBackground` | `ModuleBase` | full-screen starfield backdrop | — | ModuleStellarBackground.java:19 |
| `ModuleOreMapper` | `ModuleBase` | dead widget-port of the ore GUI (only referenced in a comment) | — | ModuleOreMapper.java:25,58 |
| `ModuleRecipeStatus` | libVulpes `ModuleBase` | recipe readout side panel (68×72 at local `(178,0)`) on cutting and rolling controllers: two read-only display slots (`DisplaySlot` refuses insert/take, stack limits 0) showing the batch's item input and output, `>` arrow, up to 5 wrapped detail text lines from panel-local `(4,26)` inside width 60 (input, fluid lines or none, output, cycle ticks when active; localized idle text when idle), and mB amount text at panel-local `(10,82)` above the tank placed below it when `showFluidTank` (foreground drawn in module-local `offsetX`/`offsetY` coordinates inside `GuiContainer`'s already-translated GL matrix, never re-adding `guiOffsetX`/`guiOffsetY`); draws no tooltip itself | 1 property lane that triggers `sendChanges` (`!recipeReadoutTag().equals(sent)`, no later-tick gate): refreshes the 2 server display slots and sends `PacketMachine` machine id `NET_RECIPE_READOUT` (`2`); stacks reach client slots by vanilla slot sync | ModuleRecipeStatus.java:37-118,120-219 |

Supported display floor for the star-map window: `GuiNavigationComputer` keeps a fixed `616×346` window (`GuiNavigationComputer.java:74-76` [V]), and the supported minimum client display configuration is native `1920×1080` resolution with GUI Scale `2` (`960×540` scaled pixels). Vanilla `GUI Scale: Auto` on `1920×1080` chooses scale factor `4` and yields `480×270` scaled pixels because `ScaledResolution` only shrinks toward `320×240` (`ScaledResolution.java:25-38` [V]), which cannot hold `616×346`; Auto and smaller display configurations are outside the supported floor rather than scaled-to-fit by the window. On the client, `gext` is a required mod loaded before Stellurgy (`Constants.java:17` `client-required-after:gext` [V]), while a dedicated server does not require or load client-side-only `gext`.

## Mechanics

- **MECH-IVC-01 — Stellurgy GUI dispatch.** `player.openGui(Stellurgy.instance, GuiHandler.ORE_MAPPING_SATELLITE, world, posX, satId, posZ)` → `GuiHandler` resolves `DimensionManager.getSatellite(y)`, verifies it is a `SatelliteOreMapping` in the right dimension, and returns the `Container`/`Gui`; every other id is forwarded to libVulpes' handler [V] (inventory/GuiHandler.java:50-57,64,80-88,93). **The two id spaces are one**: `ORE_MAPPING_SATELLITE` = libVulpes' `guiId.values().length` (4), past libVulpes' ordinals 0-3 [V] (inventory/GuiHandler.java:28). Ordinal 2 (libVulpes' `MODULARCENTEREDFULLSCREEN`) would collide the moment libVulpes' GUIs move onto this container; the station chip's first open arrives on exactly that id [T] (`ItemRightClickClientGroupTest`, first chain). The navigation console opens through the same dispatch without an id of its own: the block's opener already sends libVulpes' `MODULARNOINV` id, and the handler intercepts it when the tile at the asked position is a `TileNavigationComputer`, returning the console's `ContainerNavigationComputer`/`GuiNavigationComputer`; every other `MODULARNOINV` open still reaches libVulpes [V] (inventory/GuiHandler.java:58-64,89-93,102-106). The interception is exercised through the real handler chain on the server: [T] `NavigationComputerTest#navConsoleInterceptionElevenSlotsAndReachGate` (the id on the console tile builds the console's container, the same id on any other tile still reaches libVulpes), and through the player's own use key on the client: [T] `GuiModularBaselineCaptureGroupTest#capture01NavigationConsoleTheHyperdriveReadoutToday` (the open window is the console's own star-map screen).
- **MECH-IVC-02 — Ore-slot selection.** `slotClick(slot, dragType==0, …)`: if the clicked stack's OreDict name starts `ore`/`gem`/`dust` the container calls `inv.setSelectedSlot(slot)`, else `-1`; the scan reads that selection each frame (ContainerOreMappingSatellite.java:32-52).
- **MECH-IVC-03 — Async ore scan.** The GUI runs `SatelliteOreMapping.scanChunk(...)` on a named worker `Thread`; WASD re-centres, ↑/↓ halves/doubles `scanSize` (clamped to `maxZoom`), each restart interrupts the prior thread and rebuilds a `ClientDynamicTexture`; texture deleted in `onGuiClosed` (GuiOreMappingSatellite.java:84-205).
- **MECH-IVC-04 — Window-property sync.** Container polls each module: `needsUpdate(localId)` flags a dirty lane, `sendChanges` pushes it as a `sendWindowProperty`, client `onChangeRecieved(localId,value)` writes it back. `ModulePlanetSelector` fans this out across its `staticModuleList` by localId ranges (ModulePlanetSelector.java:752-795; ModuleData.java:87-122).
- **MECH-IVC-05 — Terminal forced burst.** Server-only (`!world.isRemote`): every `PERIOD_TICKS=9` world-time bucket (or on satellite-id change) it recomputes `{status,ppt,data,max}` and arms `burstPending` so all 4 lanes ship in one pass; status ∈ {0 no-link,1 no-power,2 out-of-range,3 ok}; client rebuilds localized text and prepends the chip's satellite name (ModuleSatelliteTerminal.java:106-187).
- **MECH-IVC-06 — Planet-selector navigation.** Ctor renders a planetary or star system into `planetList`/`moduleList`; scroll zooms (0.36–4.0); buttons `INVALID_PLANET`=up-a-level, `+1`=confirm (`hostTile.onSelectionConfirmed`+close), `+2`=toggle side list; clicking a body sets `selectedSystem`; re-clicking the selected body descends (`currentSystem`). `redrawSystem` rebuilds the tree; `IPlanetDefiner` hides unknown bodies (ModulePlanetSelector.java:161-176,613-665,668-749). **Scale**: in the star view a planet's button stands `MAP_PIXELS_PER_AU = 100` px per AU of orbit (× zoom) beyond the star's 50-px disc, and a companion star at half that (ModulePlanetSelector.java:46,200-203,341-343) — [T] `test/client/MachineGuiClientGroupTest.java` (`theStarMapDrawsAPlanetAtAHundredPixelsPerAu`); companions unpinned. In the planetary view a MOON's button stands `moonViewUnits` px (Luna 150, `AstronomicalBodyHelper.moonViewUnits`) × the view's 0.5 zoom-1 multiplier beyond the planet's disc — where Luna stood before her distance was corrected (ModulePlanetSelector.java:52,378-381) — [T] `MachineGuiClientGroupTest#thePlanetaryViewDrawsAMoonWhereItDrewLunaAt150`.
- **MECH-IVC-07 — Scroll-position memory.** Each machine whose GUI has a scrolling list owns a `ScrollMemory` (client copy of `TileOrbitalRegistry`, `TileObservatory`), handed to the list on every GUI build; the list restores from it on first render and saves into it on movement, so reopening shows the same place and one machine's position never lands in another's list. The machine clears it when the list's contents change (a new scan). One `WheelRouter`, registered at client init, routes a wheel notch over a `GuiModular` to the scrolling list under the pointer, found among that screen's own modules; the once-per-tick notch coalescing is the list's own state (ModuleContainerPanYOnlyWithScrollCache.java:27,41,75,143-180; ClientProxy.java:469; TileOrbitalRegistry.java:68,1124; TileObservatory.java:71,470,1269) `[V]`.
- **MECH-IVC-08 — Data chip store/load.** `ModuleData` "store"/"load" buttons call `IDataInventory.storeData(slot)`/`loadData(slot)`; `SlotData` restricts the slot to `IDataItem` stacks of size 1, unless the machine's `dataSlot` override asks its own inventory instead (ModuleData.java:82); the bar sums `DataStorage[].getData()/getMaxData()` for fill + tooltip (ModuleData.java:57-75; SlotData.java:19-31).
- **MECH-IVC-09 — The navigation console's container.** The console's window holds eleven slots: two `NavCrystalSlot`s over the tile's crystal slots (0 = copy-source, 1 = the ship's own) and the player's nine hotbar slots, with no main-inventory grid. A crystal slot accepts memory crystals only (`isItemValid`) and caps every stack at one (`getSlotStackLimit`/`getItemStackLimit`), so a cursor holding two lands one and an iron stack never lands at all. Shift-click routing: a hotbar stack goes nowhere but into the ship's own slot and only when it is a crystal — a non-crystal answers `ItemStack.EMPTY` at once without scanning the crystal slots; a crystal slot's stack goes to the hotbar, never into the other crystal slot; every refusal answers `EMPTY`, so the vanilla `QUICK_MOVE` loop cannot spin on the server thread. A crystal inserted this way gains its starter memory on the server only (the tile seeds server-side), while the client's click prediction holds an unseeded stack: vanilla sees the predicted answer match, raises `isChangingQuantityOnly` around its post-click `detectAndSendChanges` (`NetHandlerPlayServer.processClickWindow:1229-1232`), and under that flag `EntityPlayerMP.sendSlotContents:1046` drops the slot packet — the open client would keep an unseeded crystal until the screen reopens. The transfer therefore pushes the authoritative slots itself, calling `detectAndSendChanges` from inside `transferStackInSlot` while the flag is still down (the same act-then-detect shape vanilla uses for enchant-item clicks). `canInteractWith` is the tile's own reach gate (`MachineReach`, 8 blocks), so a player who walks away loses the screen. [V] `ContainerNavigationComputer.java:44-56,71-103`; `NavCrystalSlot.java:25-38`; `TileNavigationComputer.java:579-584`. [T] `NavigationComputerTest#navConsoleInterceptionElevenSlotsAndReachGate`, `NavigationComputerTest#crystalSlotsRejectNonCrystalsAndCapStackOneThroughSlotClick`, `NavigationComputerTest#shiftClickCrystalTargetsOnlyShipSlotAndRefusesWithoutLoop`.

## State & persistence

`ModuleSatelliteSeries` keeps A/B entry ids, summary/parts/raw-reading mode and scroll
on its own viewer instance. Saved observations live in the terminal's archive, not
this widget. `ModuleProbePreparation` keeps a selected part/recipe/ingredient/variant,
parent navigation and scroll; the server supplies a dated snapshot from actual
recipes and personal stock. Neither view scans unseen containers or writes an
independent price catalogue. Both paint the full scaled viewport and wrap/scroll
their columns; buttons use anchors/offsets in that same coordinate system.
The real client paths are pinned at satellite INV-SAT-44/45/47..50 and recipe
INV-RCP-05/06; their data transport is described by C1/C2.

`ModuleSatelliteReadout` stores no NBT and keeps only view state on the viewer (`residualView` toggled by R while
the readout screen is open, focus and bounds of its own screen; `ModuleSatelliteReadout.java:93-102`). Its
placement is computed per frame by `layout()` (`ModuleSatelliteReadout.java:207-237`);
when no region is crossed yet the log still anchors at the left margin whenever rows exist (`empty` only when
`rows()` is empty), so differential rows show before a band is crossed. On `DIFFERENTIAL` rows `valueOf` renders
`OVER_RANGE` plus unit `s^-2` on overload, `diff` plus `valueText()` (`%.2e s^-2`) in range and `no dose here` if
residual is absent, and `drawLog` prefixes that value with the tick and tags (`probe`/`rescued`); `drawDiffFraming`
adds the range/framing lines above the log when differential rows exist (`ModuleSatelliteReadout.java:384-432`,
`ModuleSatelliteReadout.java:478-499`, `ModuleSatelliteReadout.java:435-475`; behavioural rule and its pins in C35 `SEG-6` and satellite `MECH-SAT-32`).

No NBT is owned here — modules read/mutate `DataStorage`/`SatelliteData`/`DimensionProperties` whose
persistence lives in their home subsystems. Cross-side module state is rebuilt every GUI session:
most widgets use **transient vanilla window properties** (16-bit int lanes), while `ModuleRecipeStatus`
triggers a `PacketMachine` (`NET_RECIPE_READOUT` = `2`) readout NBT and relies on vanilla slot sync for
its two display slots (its own readout copy on the client is transient); a list's scroll position is
the client machine's `ScrollMemory`, never saved.

## Invariants

- **INV-IVC-01** — retired.
- **INV-IVC-02 [V][SYS]** `guiId` order is `{RocketBuilder, BlastFurnace, OreMappingSatellite, StationChip}`; `OreMappingSatellite.ordinal()==2` is the wire value both `openGui` sites and the handler agree on (GuiHandler.java:67-72; ItemOreScanner.java:86). FOR: wire format: openGui id agreed by both sites.
- **INV-IVC-03 [T][BEH]** Clicking a selector button whose id is a planet dim (`0 ≤ id < STAR_ID_OFFSET=10000`) registers a server-side selection (`hasSelection:true`, `selectedDim`). Pinned by `MachineGuiClientGroupTest#selectingPlanetUpdatesServerSelection`.
- **INV-IVC-04 [V][SYS]** `ModuleSatelliteTerminal` transports exactly 4 int lanes `{status,ppt,data,max}` and force-refreshes on each `PERIOD_TICKS=9` bucket edge (ModuleSatelliteTerminal.java:37-39,84,118-133). FOR: wire format: terminal lanes.
- **INV-IVC-05 [T][BEH]** `SlotData` accepts only `IDataItem` stacks and caps both stack limits at 1 (SlotData.java:19-31). Pinned by `ContainerSlotAdmissionGroupTest#aDataSlotTakesOnlyADataStoreAndOnlyOneOfIt` (a click and a shift-click into a satellite terminal's data slot).
- **INV-IVC-06 [V][SYS]** Terminal/data status is computed only under `!world.isRemote`; the client path only rebuilds display text (ModuleSatelliteTerminal.java:92,108,150-153). FOR: INV-SAT-07.
- **INV-IVC-07 [A]** A scroll position belongs to the machine whose list it is: two machines never share one (each holds its own `ScrollMemory`), and it dies with the client copy of that machine (TileOrbitalRegistry.java:68; TileObservatory.java:71). There is no static slot shared by every GUI. No test pins it: the two client tests that pinned it (`scrollingBelongsToEachMachineAndEndsWithItsClientCopy`, `aRegistryScrollStaysLocalAndCurrentlyCountsOneNotchTwice`) were lost in a branch merge, and no replacement has been written.
- **INV-IVC-08 [V][SYS]** `Constants.STAR_ID_OFFSET` partitions the selector id space: `currentSystem < STAR_ID_OFFSET` ⇒ planet dim, else star system; star buttons carry `id + STAR_ID_OFFSET` (ModulePlanetSelector.java:103,218,436-440). FOR: wire format: selector id space.
- **INV-IVC-09 [T][BEH]** Cutting and rolling controller screens carry the `ModuleRecipeStatus` recipe panel at local `(178,0)` (size `68×72`), wholly inside the scaled screen on the client that opens it, and its items, text and hover behaviour follow these rules. While a real batch runs and the client holds its active readout, the two display slots show the executing recipe's item input and item output (matching registry ids and output count on the cutting screen) and `renderForeground` draws at least four detail text lines (input, fluid requirement or none, output, cycle); every drawn in-panel string and the `>` arrow (drawn once per pass) land inside the panel's inner screen rectangle as measured by transforming each draw point through the live GL modelview and projection matrices into scaled screen coordinates (`minTextLeft >= panelLeft+1`, `maxTextRight <= panelRight-1`, `minTextTop >= panelTop+1`, `maxTextBottom <= panelBottom-1`) — never off screen from re-adding `guiOffsetX`/`guiOffsetY` on top of `GuiContainer`'s matrix translation. Cutting (`showFluidTank` false) draws no mB label (`mBText` empty), while rolling draws the mB amount label above its liquid tank equal to the water left in the input hatch after start drain (`(capacity/2) - 100` mB, `7900` mB on the default 16 000 mB hatch half-filled before start), positioned horizontally within the panel width and vertically between panel bottom and tank top (`mBTextTop >= panelBottom` and `mBTextTop + fontHeight <= guiTop + 92`) on an opaque `0xC6C6C6` backing rectangle so the dark label reads over the dark world pixels outside the GUI background. Once a batch finishes and no input remains in the hatch (the cutting run fills two batches' logs, verifies the output phase, then empties its input slots by hatch arrangement so the in-flight batch completes naturally; the rolling run loads exactly one batch's items and finishes it), both panels return to `active=false` with idle status text drawn inside the same screen bounds, the cutting and rolling renderers submit no workpiece item and server `machine info` reports `isRunning=false`. The two `DisplaySlot` slots refuse insertion and removal: `PICKUP` (both buttons), Shift-`clickSlotAt`, explicit `QUICK_MOVE`, `SWAP` across four hotbar buttons, `PICKUP` and `QUICK_CRAFT` leave the server-side slot stacks unchanged and the cursor hand empty. Hover tooltips belong only to an item under an empty-hand cursor: after the seal storm lets its overlapped batch settle naturally to idle (`active=false` observed on the client since a pre-settle mark) and a fresh batch is started from idle by arrangement (power refill plus one batch's input items), hovering display slot A's item on that active batch draws vanilla `item_tooltip_drawn` for that item and a `hover_text_drawn` box, whereas hovering six non-item points (tank column interior, power bar, tank mB text, detail text line, arrow between the slot hit boxes, panel background below the text) across a tick/frame window after moving off the item — with `ModuleBase.renderToolTip` and `renderForeground` hooks observed running after the mark — draws zero `module_tooltip_drawn`, `hover_text_drawn` or `item_tooltip_drawn` records. Pinned by `MachineRecipeGuiClientGroupTest#aCuttingWorkpieceAndPanelFollowRunningToIdle`, `MachineRecipeGuiClientGroupTest#aRollingWorkpieceAndMbsFollowNipWindowToIdle` and `MachineRecipeGuiClientGroupTest#aMachinePanelSealsDisplaySlotsAndOpensTooltipsOnlyOnItems` (client, real running sawmill and rolling recipes, framebuffer captures reviewed separately). FOR: maintainer ruling 2026-12-23, *"Тултип может относиться только к предмету под курсором, к остальному не может"* (gloss: a tooltip may belong only to the item under the cursor, never to anything else) and *"ну так пофикси"* (ordered repair).

- **INV-IVC-10 [T][BEH]** The star-map screen's placement is a function of the screen it is drawn on, and its widget table is fixed relative to the window: vanilla centres the `616×346` window by plain division with no clamp of its own, so the mouse and pixel legs run with the window pinned at `1280×720` scale `2` (`guiLeft 12`, `guiTop 7` — a smaller screen does not fit the window: at `640×480` vanilla's auto scale gives `320×240`, and window point `(304,276)` round-trips to display pixel `(609,-73)`, where the harness refuses the click; measured), and there the 13 buttons and 25 text widgets stand at their fixed window-relative rectangles wholly inside the scaled screen with localised text and no tooltip listener of their own, each button's id mirrors its tag, `Set target` starts disabled with nothing selected, and the eleven slots sit at their window-relative positions (`14`/`106`/`444+18n`, `321`) with the player's hotbar as slots 2-10. A fresh screen's empty state is localised text (`Nothing selected`, `No survey data for this point`, `Crystal pins: 0`), never a raw key or a blank widget, and the map canvas sits 8 px inside the window's left edge and 24 below its top. The screen's only tooltip is the vanilla one a slotted ITEM earns: hovering the ship slot's crystal with an empty cursor draws item-tooltip pixels outside the slot rect, while hovering a star-map button draws none outside the button's own hover highlight. The draw order is fixed: the slots and the hovered-slot highlight draw before any scissor, the widget tree draws with `GL_SCISSOR_TEST` enabled and the window rectangle pushed on gext's `FrameStack` — flushed in a `finally` back to the entry depth, where the test is disabled again — the forecast scrollbar strip draws outside the scissor, and the dragged-item cursor and the vanilla item tooltip draw last. [V] `GuiNavigationComputer.java:73-76,169-177,182-207,209-268,247-249,333,387,391,420,936-954,961-979,981-993,995-1037`; `ContainerNavigationComputer.java:44-51`. Pinned by `NavigationComputerGuiClientGroupTest#geometryWidgetsSlotsAt1280Scale2` and `NavigationComputerGuiClientGroupTest#itemOnlyTooltipRendersOverSlottedItemOnly` (pixel assertions read the framebuffer); the two visual capture states hold the same geometry, `NavigationComputerGuiClientGroupTest#visualCaptureEnglishStates` / `NavigationComputerGuiClientGroupTest#visualCaptureRussianStates`.
- **INV-IVC-11 [T][BEH]** Through the open console screen the ship crystal slot admits only a memory crystal: an iron ingot offered to the ship slot by a pickup/place pair is refused on the server and the slot stays empty, a crystal placed into the source slot lands there while the map still reads no ship crystal and no entries, and a shift-clicked hotbar crystal routes into the ship slot only, leaving the source slot untouched — after which the map reads that crystal's recorded entries and the pins line counts them. [V] `NavCrystalSlot.java:25-38`; `ContainerNavigationComputer.java:71-103`. Pinned by
`NavigationComputerGuiClientGroupTest#crystalSlotsRejectIronAndShiftClickRoutesCrystalToShip` (`@Pins` +
`@RedWitness` on `NavCrystalSlot#isItemValid`). The pilot's own walk moves his crystal into the ship slot by
real slot clicks: [T] `NavStarMapPilotE2ETest#navStarMapPilotInspectNeverDisarmsAndSetTargetAims`
(`@Pins` + `@RedWitness` on the inspect's server branch).
- **INV-IVC-12 [T][BEH]** While a star-map text box holds the keyboard focus, every keystroke belongs to it and none to the container: vanilla's inventory key `E` and drop key `Q` neither close the screen nor drop the slotted crystal, the typed characters land in the focused box, and `ESC` still closes through the real key pipeline on the server's own `container_closed` record; a fresh open starts with no selection and an empty search box. [V] `GuiNavigationComputer.java:607-617`. Pinned by `NavigationComputerGuiClientGroupTest#keyboardFocusIsolatesInventoryAndDropKeysAndEscCloses` (`@Pins` + `@RedWitness` on `GuiNavigationComputer#keyTyped`).

## Failure modes & edge cases

- Cached lists save every changed offset immediately in `ScrollMemory`; closing the GUI needs no
  delayed flush. No test currently drives the reopen and client-world-replacement scenarios
  (INV-IVC-07 is `[A]`).
- Cached lists receive wheel input through `WheelRouter` only. Their `readsWheelDuringRender()`
  override disables the inherited accumulator path, so one notch moves the list by 20 pixels.
  Other `ModuleContainerPanYOnly` instances retain their render-time wheel handling.
- `ModulePlanetSelector.renderBackground` calls `redrawSystem()` whenever `Minecraft.getSystemTime() % 5 == 0`, rebuilding the whole button tree several times a second (allocation churn) (ModulePlanetSelector.java:523).
- The ore-scan worker thread swallows `IndexOutOfBoundsException` while blitting `oreMap` if the array shape and texture size disagree (GuiOreMappingSatellite.java:283).
- `ModuleWirelessBufferBar.onChangeRecieved` clamps the type ordinal into `DataType.values()` range, so an out-of-range wire value degrades gracefully instead of throwing (ModuleWirelessBufferBar.java:84).

## Integration seams

- **Forge event (C5):** `ModuleContainerPanYOnlyWithScrollCache.WheelRouter` is registered once by `ClientProxy.registerEventHandlers` and handles `GuiScreenEvent.MouseInputEvent.Pre` (ClientProxy.java:469; ModuleContainerPanYOnlyWithScrollCache.java:146).
- **GUI-open wire (C2):** `guiId` ordinals are the client↔server GUI-open contract; Stellurgy `GuiHandler` is registered via `NetworkRegistry.registerGuiHandler(this, …)` (Stellurgy.java:997).
- **Assets (C7):** `TextureResources` ResourceLocations + `msg.satctrlcenter.*`, `msg.stellurgy.planetselector.*`, `stellurgy.sideselector.direction.*`, `data.label.*`, `msg.wirelessTransceiver.type` lang keys.
- **Consumers:** `ModulePlanetSelector`/`ModulePlanetImage` (TileWarpController, TilePlanetSelector), `ModuleSatelliteTerminal` (TileSatelliteTerminal), `ModuleWirelessBufferBar` (TileWirelessTransceiver), `ModuleData`/`ModuleAutoData` (data-bus tiles), `ModuleOreMapper` (dead, ItemOreScanner comment).

## Config surface

No `StellurgyConfiguration` flag is read here except `spaceDimId`, used by `ModulePlanetSelector.refreshSideBar`
to hide the space dimension from the star's planet list (ModulePlanetSelector.java:701). There is no
config gate that disables these GUIs; they are reachable whenever their host tile/item is.

## Test coverage

- INV-IVC-03 → `MachineGuiClientGroupTest#selectingPlanetUpdatesServerSelection` (place selector, click a planet button, assert server-side selection).
- INV-IVC-09 → `MachineRecipeGuiClientGroupTest#aCuttingWorkpieceAndPanelFollowRunningToIdle`, `MachineRecipeGuiClientGroupTest#aRollingWorkpieceAndMbsFollowNipWindowToIdle`, `MachineRecipeGuiClientGroupTest#aMachinePanelSealsDisplaySlotsAndOpensTooltipsOnlyOnItems` (client: active/idle recipe panel text and mB label placement, sealed display slots under a click storm, item-only tooltips with positive item control and six-point non-item silence).
- INV-IVC-10 → `NavigationComputerGuiClientGroupTest#geometryWidgetsSlotsAt1280Scale2`, `NavigationComputerGuiClientGroupTest#itemOnlyTooltipRendersOverSlottedItemOnly`, `NavigationComputerGuiClientGroupTest#visualCaptureEnglishStates`, `NavigationComputerGuiClientGroupTest#visualCaptureRussianStates` (client: window centring with no vanilla clamp — the legs run with the window pinned at 1280×720 scale 2 — fixed widget/slot table and localised empty state, item-only tooltip by framebuffer pixel diff, the two visual capture states).
- INV-IVC-11 → `NavigationComputerGuiClientGroupTest#crystalSlotsRejectIronAndShiftClickRoutesCrystalToShip`, `NavStarMapPilotE2ETest#navStarMapPilotInspectNeverDisarmsAndSetTargetAims` (client + e2e: iron refused by the ship slot through a real pickup/place pair, hotbar crystal shift-clicked into it, the pilot's own slot clicks moving his crystal in, map seeded from the crystal).
- INV-IVC-12 → `NavigationComputerGuiClientGroupTest#keyboardFocusIsolatesInventoryAndDropKeysAndEscCloses` (client: a focused text box eats E/Q, ESC closes on the server's own record).
- INV-IVC-02/04/05/07 → no direct unit test found (open question below).

## Open questions

- Are `GuiSpySatellite`, `ContainerTypes`, `GuiOrbitalLaserDrill`/`ContainerOrbitalLaserDrill`
  (0-SLOC), and `GuiProgressBarContainer` (no subclass) reachable, or fully dead scaffolding? (unconfirmed: dead code).
- Does the double `registerGuiHandler` on `Stellurgy.instance` actually break `ItemStationChip`'s
  `MODULARFULLSCREEN` GUI at runtime? (needs a runtime check of Forge put-overwrite).
