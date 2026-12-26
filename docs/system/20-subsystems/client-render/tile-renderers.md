---
id: client-render/tile-renderers
parent: client-render
files: [client/render/multiblocks/*.java (21), client/render/socket/*.java, client/render/RenderTank.java, client/render/RendererRocketAssemblingMachine.java, client/render/RendererPhantomBlock.java, client/render/RendererBrokenPart.java, client/render/RenderOrbitalLaserDrillTile.java]
sloc: ~4500
contracts: [C4, C7]
confidence: high
---

## Purpose

The `TileEntitySpecialRenderer`s for Stellurgy's multiblock machines and a handful of special tiles.
Catalogue cluster: one shared OBJ-model pattern reused ~27 times, described once here with a
per-renderer table.

## Shared pattern (MECH-CLR-23)

Every machine TESR follows a shared shape, verified against `RendererLathe` and `RenderBeacon`
(`RendererLathe` and the other socket pilots draw `Hull` and socket details via `MECH-CLR-35`):

1. **Ctor** sets `model` once to the result of `ModelResourceLoader.load(ResourceLocation)` plus a
   texture `ResourceLocation` (`ModelResourceLoader.java:32-43`, `RendererLathe.java:22-25`,
   `RenderBeacon.java:20-23`); socket pilots also store their `SocketRenderContext` ctor argument in a
   final instance field (`RendererLathe.java:18,24`). `load` opens the resource through the running
   client's resource manager when LWJGL and a `Minecraft` client resource manager are present (so
   resource packs are honoured, `ModelResourceLoader.java:45-54,69-77`), and from the classpath asset
   path `assets/<domain>/<path>` otherwise; it parses the stream with `WavefrontObject(String, InputStream)`
   and never returns null. On failure (`ModelFormatException`, `IOException` or parser
   `RuntimeException`) it logs one error on logger `"stellurgy"` naming the `ResourceLocation` and
   passing the cause, and returns an empty `WavefrontObject` (no groups, `ModelResourceLoader.java:79-86`
   with `WavefrontObject.java:248-250`). (C7 asset names.)
2. **`render(tile,x,y,z,f,damage,a)`** casts to the tile's libVulpes base
   (`TileMultiblockMachine` / `TileMultiPowerConsumer`), and **early-returns unless `canRender()`**.
   `RendererLathe.java:32-33`, `RenderBeacon.java:30-31`.
3. Push matrix, translate to block centre, rotate by `RotatableBlock.getFront(blockState)`,
   `bindTexture`, render named model parts (`renderOnly`/`renderPart`) on `model` — on socket pilots
   `model` supplies the moving groups while `Hull` and details come from `SocketRenderContext`
   (`RendererLathe.java:35-41,49-59,84-91`, `MECH-CLR-35`). `RenderBeacon.java:33-49`.
4. **Animate**: either progress-driven (`getProgress(0)/getTotalProgress(0)` → part translate/spin,
   output-material colour tint) or enabled-driven (`getMachineEnabled()` → real-time spin).
   `RendererLathe.java:45-82`, `RenderBeacon.java:47-55`.

`model.renderOnly`/`renderPart`/`renderAll`/`renderAllExcept` calls in `render` operate on the
`WavefrontObject` field directly (`RendererLathe.java:59,65,79,87,91`). For an empty model from
`ModelResourceLoader` `groupObjects` is empty, so `renderOnly`, `renderPart`, `renderAllExcept` and the
`tessellate*` selectors iterate zero groups and emit no faces or GL draw calls (`WavefrontObject.java:328-398`);
`renderAll` likewise iterates zero groups and draws nothing from an empty `groupObjects`
(`WavefrontObject.java:314-318`). A `renderOnly`/`renderPart` group name absent from a non-empty model
likewise matches nothing (`WavefrontObject.java:328-336,350-356`). Constructor-time model calls
(`RendererRollingMachine.java:26`'s `renderOnly("Hull")`) run safely on a degraded model without
dereferencing null, and cached chassis compilation skips a missing or empty `Hull` group
(`SocketRenderContext.java:411-422`).

**MECH-CLR-24 — animation drivers.** Two families: *progress-driven* (recipe progress) —
Lathe, Crystallizer, CuttingMachine, PrecisionAssembler, PrecisionLaserEtcher, RollingMachine; and
*real-time-driven* (`System.currentTimeMillis()`) — Beacon, BlackHoleGenerator, SpaceElevator.
`RenderBeacon.java:48,54`, `RenderBlackHoleGenerator.java:59,68`, `RendererSpaceElevator.java:92`.
(The warp core's renderer was
deleted with the machine in 0.1.0; the `warpcore.obj` ring it loaded now is
loaded into an `orbitRing` instance field of
`RenderPlanetUIEntity` and of `RenderStarUIEntity` (`RenderPlanetUIEntity.java:25-26`,
`RenderStarUIEntity.java:23-24`), one `WavefrontObject` per renderer, not a shared static.)

**MECH-CLR-25 — VFX config gate.** `RendererMicrowaveReciever` only draws its beam/particles when
`StellurgyConfiguration.getCurrentConfig().advancedVFX && getPowerMadeLastTick() > 0`. `RendererMicrowaveReciever.java:46`. C4.

### Fixed-machine socket composition (MECH-CLR-35)

- **MECH-CLR-35** `[V]` Sockets-first visual composition on the three fixed-template pilot multiblocks
  (cutting machine, lathe, precision assembler) draws cached chassis `Hull` and authored detail models at
  declared socket frames, changing no gameplay membership, stats, template arrays, recipes, registry ids or
  sync streams. One client-lifetime `SocketRenderContext` is built once in `ClientProxy.registerRenderers`
  and passed into `private final` TESR fields, holding all caches on instance fields and none static
  (`ClientProxy.java:83-92`, `SocketRenderContext.java:50-64`, `RendererCuttingMachine.java:24`,
  `RendererLathe.java:18`, `RendererPrecisionAssembler.java:22`). Socket placements load from
  `assets/stellurgy/machine_visuals/<machine>.json` and detail `PartDescriptor` parts from socket fragments
  (`socket-fragments.md` `MECH-CLR-41`) via `VisualSpecCodec` (`SocketRenderContext.java:60-64,520-556,581-598`). On every pass after `canRender()` early-return and chassis
  transform/texture setup (`RendererCuttingMachine.java:36-37,74-75,87-89`, `RendererLathe.java:32-33,49-50,84-85`,
  `RendererPrecisionAssembler.java:37-38,70-71,124-126`) it draws `Hull` from a cached display list compiled by
  immediate-mode vertices/normals/UVs and replayed with `callList` (no per-frame OBJ tessellation) and reads
  each socket cell's `TilePlaceholder.getReplacedState()` and master position via `structureCellPosition`
  (F8, no new sync stream) once `fragmentInterfaceFailure` fits the bound fragment (`MECH-CLR-41`), resolving
  through `SocketOccupantResolver` (`SocketRenderContext.java:107-129,411-434,483-518,558-579`).
  Per-host snapshots, once-per-revision failure warnings and handle create/reuse/delete/world-disposal follow
  `INV-CLR-50`/`INV-CLR-52` (`SocketRenderContext.java:89-101,131-133,191-196`). Each resolved detail draws at its
  socket basis (`right, up, forward` columns and `translation` mapping `[0,1]^3` by `mapLocal` into the cell box)
  in its own `.mtl` `Kd` colours (`glColor3f` in the list at `SocketRenderContext.java:449`, texturing disabled at
  draw time and texture/colour restored after) so each part keeps its own band; unresolved, empty or foreign-master
  sockets and missing handles draw nothing — never a stand-in or whole-machine re-skin
  (`SocketRenderContext.java:140-149,162-189,370-409,436-467`). Moving groups and workpieces stay in the TESRs (`MECH-CLR-24`, `INV-CLR-28`); volume remesh, turret/hyperdrive composition and shot-origin changes stay outside, and live client drawing of detail identity and unready non-draw is pinned by `INV-CLR-55`.

### Renderer table (tile ← TESR, from `ClientProxy.registerRenderers` bindings)

| tile class | renderer | model / notes |
|------------|----------|---------------|
| `TileRocketAssemblingMachine` | `RendererRocketAssemblingMachine` | draws the scanned rocket bounds/build preview (`:24`) |
| `TilePrecisionAssembler` | `RendererPrecisionAssembler` | progress-driven; cached `Hull` plus socket details (MECH-CLR-35) and four moving-group `renderPart` submissions running / one `renderOnly` of moving groups idle (INV-CLR-37) |
| `TileCuttingMachine` | `RendererCuttingMachine` | progress-driven; cached `Hull` plus socket details (MECH-CLR-35) and group `Saw` (`Saw` spins about model X through `(1, 1, 1.5)` when `isRunning()`, `RendererCuttingMachine.java:77-84`, idle at rest `:89`); draws the input workpiece stack on the saw bed while `progress < 0.65` and the output stack at `progress >= 0.65` (INV-CLR-28, `RendererCuttingMachine.java:50-73`); swatch texture `textures/models/cuttingmachine.png` (`:22`); GUI adds `ModuleProgress` and `ModuleRecipeStatus` without tank label (`TileCuttingMachine.java:75-82`) |
| `TileCrystallizer` | `RendererCrystallizer` | progress-driven; Y-scaled `Liquid` while running (INV-CLR-36) |
| `TileObservatory` | `RendererObservatory` | five-group shutter model on `observatory.png`; open-progress branch (INV-CLR-29) |
| `TileAstrobodyDataProcessor` | `RenderAstrobodyDataProcessor` | whole-model draw of the authored semantic group set (INV-CLR-42) |
| `TileLathe` | `RendererLathe` | progress-driven; cached `Hull` plus socket details (MECH-CLR-35); tool/shaft/rod spin + material colour on `Tool`/`Shaft`/`Rod` (`RendererLathe.java:45-82,83-93`) |
| `TileRollingMachine` | `RendererRollingMachine` | progress-driven; groups `Hull`, `Roller_1`, `Roller_2` (`Roller_2` drawn twice: lower at `(1.9375, 0.6875, 0)` and counter-rotating upper at `(1.65625, 1.125, 0)`, `Roller_1` at `(1.375, 0.6875, 0)`, all about model Z, `RendererRollingMachine.java:52-68`); draws the input sheet at the nip while `progress < 0.65` and the output sheet at `progress >= 0.65` (INV-CLR-28, `RendererRollingMachine.java:70-103`); swatch texture `textures/models/rollingmachine.png` (`:22`); GUI adds `ModuleProgress`, `ModuleRecipeStatus` with tank mB text and `ModuleLiquidIndicator` below it (`TileRollingMachine.java:44-50`) |
| `TileElectrolyser` | `RendererElectrolyser` | whole model plus a running lightning arc (INV-CLR-33) |
| `TileChemicalReactor` | `RendererChemicalReactor` | OBJ path passed to ctor; single `Hull` group (INV-CLR-35) |
| `TileSchematic` (libVulpes) | `RendererPhantomBlock` | ghost preview block |
| `TileMicrowaveReciever` | `RendererMicrowaveReciever` | `advancedVFX`-gated beam |
| `TileBiomeScanner` | `RenderBiomeScanner` | three-group whole-model draw (INV-CLR-30) |
| `TileBlackHoleGenerator` | `RenderBlackHoleGenerator` | real-time spin; producing-power glow cubes (INV-CLR-38) |
| `TileAtmosphereTerraformer` | `RenderTerraformerAtm` | `terraformeratm.obj` (`RenderTerraformerAtm.java:22`) draws six non-empty UV-textured swatch groups `Fan`, `Body`, `DarkBody`, `Floor`, `Tubes`, `BlueRing` (`:46-57`) after one `bindTexture` of the exclusive swatch `textures/models/terraformeratm.png` (`:19,46`); lighting is off across `Tubes` and `BlueRing` and re-enabled after (`:53-58`), `BlueRing` additionally uses lightmap `196,196` (`:56`), `canRender()` guards the whole draw (`:34-35`) [V]; formed-draw readiness is pinned under `INV-CLR-17` |
| `TileFluidTank` | `RenderTank` | draws fluid sprite quads from `getFluid()` (`:29-44`) |
| `TileOrbitalLaserDrill` | `RenderOrbitalLaserDrill` | (`RenderOrbitalLaserDrillTile` variant commented out in proxy); flat-swatch groups with focal emitter (INV-CLR-41) |
| `TileRailgun` | `RendererRailgun` | recoil-window two-group draw vs whole model (INV-CLR-40) |
| `TileAreaGravityController` | `RenderAreaGravityController` | `Hull`, four texturing-disabled `Blur` shells, five `Arm` instances (INV-CLR-44) |
| `TileSpaceElevator` | `RendererSpaceElevator` | real-time spin; `Anchor`/`Tether`, model shared with the capsule renderer (INV-CLR-39) |
| `TileBeacon` | `RenderBeacon` | real-time dual spin + `RenderLaser` (INV-CLR-32) |
| `TileCentrifuge` | `RenderCentrifuge` | `Hull` + powered-rotating `Cylinder` (INV-CLR-34) |
| `TilePrecisionLaserEtcher` | `RendererPrecisionLaserEtcher` | progress-driven; three-group running draw (INV-CLR-43) |
| `TileSolarArray` | `RendererSolarArray` | two-group whole-model draw (INV-CLR-31) |
| `TileBrokenPart` | `RendererBrokenPart` | renders the broken multiblock part model |
| `TilePlasmaTorchPart` | `RendererBrokenPart` | the torch motor's tile — a `TileBrokenPart` subclass, so the exact-class TESR dispatch needs its own binding beside the base's (`ClientProxy#init`) |

`RenderLaser` is a shared helper (also an entity renderer for `EntityLaserNode`, see
entity-armour-renderers) used by beam-drawing TESRs like `RenderBeacon`. `ClientDynamicTexture`
is a `BufferedImage`-backed dynamic GL texture used by data-processor / scanner readouts.

## State & persistence

No NBT. Config read: `advancedVFX` (C4, MECH-CLR-25). All animation state is derived per-frame from
the tile (progress/enabled) or wall-clock; no client-side persistence.

## Integration seams

- **← multiblock-machines / infrastructure-tiles**: each TESR reads its tile's `canRender()`,
  `isRunning()`, `getProgress()/getTotalProgress()`, `getInputs()/getOutputs()`, `getMachineEnabled()`,
  `getPowerMadeLastTick()`, `getFluid()`.
- **← backward-compat**: `WavefrontObject` OBJ parser.
- **← libVulpes**: `RotatableBlock.getFront`, `TileMultiblockMachine`, `TileMultiPowerConsumer`,
  `MaterialRegistry.getColorFromItemMaterial`.
- **← api-public**: `StellurgyConfiguration.advancedVFX`.
- Bindings registered in `ClientProxy.registerRenderers` (`ClientProxy.java:82-133`). The hyperdrive
  generator and jump capacitor TESRs bound at `ClientProxy.java:112-115`
  (`RendererHyperdriveComposition`, `RendererJumpCapacitorComposition`) draw variable-composition
  sockets and struts rather than fixed-template `SocketRenderContext` models; they and the composed
  branch of `RendererTurret` are documented in [variable-composition](./variable-composition.md)
  (`MECH-CLR-36`, `MECH-CLR-37`) `[V]`.

## Invariants

- **INV-CLR-17 [T][BEH]** No machine model renders unless `canRender()` is true (multiblock formed &
  ready) — the universal first guard. `RendererLathe.java:32-33`, `RenderBeacon.java:30-31`.
  Pinned by `LatheAnimationClientGroupTest#latheAndBeaconModelsRequireClientRenderReadiness`, which
  observes both cited renderers with readiness off/on and restores their model output.
  `#everyOtherRegisteredMachineModelRequiresClientRenderReadiness` exercises the other registered
  machine models through actual client renderer calls, including the receiver's submitted panel
  geometry. Each model has a ready control, an unready window and a restored ready window.
  Each renderer's readiness refusal is independently witnessed; model submissions are observed
  at their native OBJ or Tessellator calls rather than inferred from tile state. Positive formed
  model-asset contracts for cutting and rolling are also exercised by `V0MetalworkingModelCaptureGroupTest`.
- **INV-CLR-18 [T][BEH]** Progress animation is normalised `getProgress(0)/getTotalProgress(0)`, so it is
  independent of the (tunable) recipe duration. `RendererLathe.java:47`. Pinned by
  `LatheAnimationClientGroupTest#theDrawnPoseUsesTheWorkFractionAcrossDurationsAndTheReturnStroke`.
- **INV-CLR-19** — retired.
- **INV-CLR-20** — retired.
- **INV-CLR-26 [T][SYS]** Loading a well-formed OBJ model resource for a renderer returns that
  resource's own parsed model: the returned model's group names and per-group face counts equal the
  groups and faces declared in the OBJ text, and its vertex count equals the OBJ's vertex lines — a
  well-formed resource is never answered with the degraded empty model. `ModelResourceLoader.java:32-38`.
  Pinned by `ModelResourceLoaderTest#aWellFormedObjResourceYieldsItsOwnGroupsFacesAndVertices`.
  REGIONS: `well-formed OBJ resource`. FOR: INV-CLR-17 — a machine's model draw is its own model when the model asset is sound.
- **INV-CLR-27 [T][SYS]** An OBJ model resource that is missing or malformed is announced once per load
  on the mod's logger as an error naming the exact resource and carrying the cause, and yields a
  non-null model with no groups on which group and part draws are safe no-ops rather than throwing:
  the renderer's construction and draw passes continue drawing nothing for that model.
  `ModelResourceLoader.java:39-43,79-86`, `WavefrontObject.java:248-250,328-336,350-356,368-381`. Pinned by
  `ModelResourceLoaderTest#aMissingObjResourceIsLoggedOnceAndDegradesWithoutThrowing`,
  `ModelResourceLoaderTest#aMalformedObjResourceIsLoggedAndDegradesWithoutThrowing`,
  `ModelResourceLoaderTest#anObjWithOutOfRangeFaceIndexDegradesWithoutThrowing`.
  REGIONS: `missing resource`, `malformed OBJ`. FOR: INV-CLR-17 — a machine whose model asset cannot be drawn draws nothing instead of aborting the client.
- **INV-CLR-28 [T][BEH]** On a formed cutting or rolling machine with `canRender()` true, the tile special renderer submits a world workpiece stack to `RenderHelper.renderItem` iff the machine `isRunning()` and the selected list holds a non-empty stack, chosen by batch progress fraction `progress = getTotalProgress(0) > 0 ? getProgress(0)/(float)getTotalProgress(0) : 0` (`RendererCuttingMachine.java:36-73`, `RendererRollingMachine.java:34-103`): while `progress < 0.65` both renderers pick from `getInputs()` (cutting at saw bed translate `(1, 2.2*progress + 0.45, -0.95)` after `Rx(90)`; rolling flat across the nip and feed/outfeed tables at `(1.65625, 0.935, 3.5)` with `scale(5.6, 3.0, 1)` (model `x` span `~[0.26, 3.06]`, `z` span `[2.75, 4.25]`)), and for `progress >= 0.65` both pick from `getOutputs()`; the first non-null non-empty stack of that list is drawn (nothing when the list is null or all its stacks are empty); while `isRunning()` is false no workpiece is submitted. Pinned on real running and completing batches with `canRender()` true by `MachineRecipeGuiClientGroupTest#aCuttingWorkpieceAndPanelFollowRunningToIdle` and `MachineRecipeGuiClientGroupTest#aRollingWorkpieceAndMbsFollowNipWindowToIdle`, which observe each stack actually passed to `RenderHelper.renderItem` in the input phase (`progress < 0.65`, item = recipe input), the output phase (`progress >= 0.65`, item = recipe output) and after batch completion (no stack passed, recorded item empty). The `canRender() == false` early return (`RendererCuttingMachine.java:36-37`, `RendererRollingMachine.java:34-35`) and null/all-empty-list guards are code-read (`[V]` tags above), not separately toggled in those two methods. FOR: maintainer ruling 2026-12-23, *"ну так пофикси"*, and the item-3 requirement to see the world workpiece of the recipe executing on the machine.
- **INV-CLR-29 [T][BEH]** `observatory.obj` (drawn on `textures/models/observatory.png`, `RendererObservatory.java:19,22,54`) carries exactly the five non-empty UV-textured groups `Base`, `Scope`, `Axis`, `CasingXMinus`, `CasingXPlus`: on a formed observatory with `canRender()` true (`RendererObservatory.java:35`) it draws `Base` and both casings — three parts — at zero `getOpenProgress()` and all five groups at full open progress, and draws nothing when `canRender()` is false (`:35-36`); the non-zero-progress branch (`:58-72`) translates the casings by `±offset*1.125` along Z (`:65,70`) [V]. Pinned by `V1ScienceModelCaptureGroupTest#observatoryModelMatchesContract`, which reads the loaded five-group textured census and observes the 3/5/3 part counts across closed, fully open and re-closed progress plus a zero-part unready window (an armed `MachineRenderArming` ready=0 window on the formed tile — the readiness path itself, not an unformed structure; the same instrument pins the unready claim of every model row below).
- **INV-CLR-30 [T][BEH]** `biomescanner.obj` (drawn on `textures/models/biomescanner.png`, `RenderBiomeScanner.java:17,20,39`) carries exactly the three non-empty UV-textured groups `Base`, `Mount`, `SensorHead` (`drawMode` `POSITION_TEX_NORMAL`), drawn whole via `renderAll()` as one submission on a formed biome scanner with `canRender()` true and not drawn when `canRender()` is false (`RenderBiomeScanner.java:28-41`). Pinned by `V1ScienceModelCaptureGroupTest#biomeScannerModelMatchesContract`, which reads the three-group textured census and observes one whole-model submission on a ready window and zero parts on an unready window.
- **INV-CLR-31 [T][BEH]** `solar_array.obj` (drawn on `textures/models/solararray.png`, `RendererSolarArray.java:17,20,40`) carries exactly the two non-empty UV-textured groups `Hull` and `Collector`, drawn whole via `renderAll()` as one submission on a formed solar array with `canRender()` true and not drawn when `canRender()` is false (`RendererSolarArray.java:28-42`). Pinned by `V1PowerBeaconModelCaptureGroupTest#solarArrayModelMatchesContract`, which reads the two-group textured census with raw AABB envelopes and observes one whole-model submission on ready and restored windows and zero parts on an unready window.
- **INV-CLR-32 [T][BEH]** `beacon.obj` (drawn on `textures/models/beacon.png`, `RenderBeacon.java:16,22,42`) carries exactly the three non-empty UV-textured groups `Base`, `OuterSpin`, `InnerSpin`: on a formed beacon with `canRender()` true (`RenderBeacon.java:30`) every ready pass draws all three groups whether the machine is enabled or disabled (`:43,49,55`), while the spin rings rotate about Y only on the `getMachineEnabled()` branches (`:47-48,53-54`), and nothing is drawn when `canRender()` is false (`:30-31`). Pinned by `V1PowerBeaconModelCaptureGroupTest#beaconModelMatchesContract`, which observes three-part draws in both enabled and disabled states, ring rotation records only while enabled, and a zero-part unready window.
- **INV-CLR-33 [T][BEH]** `electrolyser.obj` (drawn on `textures/models/electrolyser.png`, `RendererElectrolyser.java:24,27,46`) has non-empty UV-textured groups sampling palette swatches: a formed electrolyser with `canRender()` true draws the whole model via `renderAll()` (`RendererElectrolyser.java:35,47`) — one submission while idle — and adds one code-drawn lightning arc while `isRunning()` (four cross quads in a single `Tessellator.draw()` with 2D texturing disabled, `:51-94`) for two submissions, and draws nothing when `canRender()` is false (`:35-36`). Pinned by `V0ChemAModelCaptureGroupTest#electrolyserModelMatchesContract`, which observes the one-part idle and restored windows, the two-part body-and-arc running window and the zero-part unready window.
- **INV-CLR-34 [T][BEH]** `centrifuge.obj` (drawn on `textures/models/centrifuge.png`, `RenderCentrifuge.java:17,20,41`) carries exactly the two non-empty UV-textured groups `Hull` and `Cylinder`, both submitted on every ready pass of a formed centrifuge with `canRender()` true (`RenderCentrifuge.java:28,43,51`): the `Cylinder` rotation angle advances with world time only on the `hadPowerLastTick && isRunning()` branch (`:46-51`) and holds constant while idle, and nothing is drawn when `canRender()` is false (`:28-29`). Pinned by `V0ChemAModelCaptureGroupTest#centrifugeModelMatchesContract`, which observes two-part idle and running frames, the constant idle angle against the world-time-following running angle, and a zero-part unready window.
- **INV-CLR-35 [T][BEH]** `chemicalreactor.obj` (drawn on `textures/models/chemicalreactor.png`, `RendererChemicalReactor.java:19-20,40`) carries exactly the single non-empty UV-textured group `Hull`, drawn via `renderOnly("Hull")` as one submission on a formed chemical reactor with `canRender()` true — idle and running alike (`RendererChemicalReactor.java:29,41`) — and not drawn when `canRender()` is false (`:29-30`). Pinned by `V0ChemBModelCaptureGroupTest#chemicalReactorModelMatchesContract`, which observes the one-group census, one-part idle and running frames and a zero-part unready window.
- **INV-CLR-36 [T][BEH]** `crystalliser.obj` (drawn on `textures/models/crystalliser.png`, `RendererCrystallizer.java:22,27,50,116`) carries exactly the two non-empty UV-textured groups `Hull` and `Liquid`: on a formed crystalliser with `canRender()` true (`RendererCrystallizer.java:35`) the running branch draws `Hull` and a Y-scaled `Liquid` (`:46,51,99-108`) — two submissions, the `Liquid` Y scale following `20*progress` below progress 0.05 and `1.1 - progress*1.111` above — while the idle branch draws `Hull` only (`:117`), and nothing is drawn when `canRender()` is false (`:35-36`). Pinned by `V0ChemBModelCaptureGroupTest#crystalliserModelMatchesContract`, which observes the two-group census, one-part idle frames, two-part running frames with the Y-scale curve asserted at two progress bands and falling across them, and a zero-part unready window.
- **INV-CLR-37 [T][BEH]** `precisionassembler.obj` (drawn on `textures/models/precisionassembler.png`, `RendererPrecisionAssembler.java:24,27,70,124`) carries exactly the five non-empty UV-textured groups `Hull`, `Tray`, `ProcessA`, `ProcessB`, `ProcessC`: on a formed precision assembler with `canRender()` true (`RendererPrecisionAssembler.java:37`) cached `Hull` is drawn from `SocketRenderContext`'s GPU display list outside the `model` group submissions (`:71,125`, MECH-CLR-35), the idle branch submits the four non-chassis groups `Tray`, `ProcessA`, `ProcessB`, `ProcessC` together via one `renderOnly` call (`:126`) as one submission, the running branch submits `Tray` and one branch of each `ProcessA`/`ProcessB`/`ProcessC` pair via four `renderPart` calls (`:74,86/89,101/104,118/120`) as four submissions, and nothing (neither cached chassis nor group submission nor socket detail) is drawn when `canRender()` is false (`:37-38`). Pinned by `V1V2FocalModelCaptureGroupTest#precisionAssemblerModelMatchesContract`, which observes the five-group census, one-part idle and restored windows, four-part running windows across the process poses and a zero-part unready window.
- **INV-CLR-38 [T][BEH]** `blackholegenerator.obj` (drawn on `textures/models/blackholegenerator.png`, `RenderBlackHoleGenerator.java:22,25,46`) has non-empty UV-textured groups sampling palette swatches, drawn whole via `renderAll()` as one submission on a formed black hole generator with `canRender()` true (`RenderBlackHoleGenerator.java:33,48`) and not drawn when `canRender()` is false (`:33-34`); while `isProducingPower()` the renderer adds two code-drawn glow cubes, each its own `Tessellator.draw()` (`:50-79`) [V — the producing glow is code-read, not part of the pinned counts]. Pinned by `V1V2FocalModelCaptureGroupTest#blackHoleGeneratorModelMatchesContract`, which observes one-part ready and restored windows and a zero-part unready window.
- **INV-CLR-39 [T][BEH]** `spaceelevator.obj` is shared by two renderers: `RendererSpaceElevator` draws it on `textures/models/spaceelevator.png` (`RendererSpaceElevator.java:22,28,63`) as `Anchor` always and `Tether` on the `isTetherConnected()` branch (`:64-66`) on a formed space elevator with `canRender()` true and nothing when `canRender()` is false (`:40-41`), while `RenderElevatorCapsule` draws groups `Capsule` always and `Door` when `entity.isInMotion()` from the same model on `textures/models/spaceElevatorCapsule.png` (`RenderElevatorCapsule.java:15,17,48-52`); all four groups `Anchor`, `Tether`, `Capsule`, `Door` exist non-empty and UV-textured with per-group face counts matching the exported mesh. The `Tether` draw on a linked elevator, the beads/laser column below a planet-side anchor (`RendererSpaceElevator.java:70-117`) and the palette-swatch colour match across both bound PNGs are code-read [V]. Pinned by `SpaceElevatorModelCaptureGroupTest#spaceElevatorModelMatchesContract`, which observes the four-group textured census with exact face counts, a one-part ready draw on an unlinked elevator (its tether therefore draws nothing), a zero-part unready window, a still capsule drawing no `Door` and a moving capsule drawing it.
- **INV-CLR-40 [T][BEH]** `railgun.obj` (drawn on `textures/models/railgun.png`, `RendererRailgun.java:17,20,44`) carries exactly the two non-empty UV-textured groups `Base` and `Barrel`: on a formed railgun with `canRender()` true (`RendererRailgun.java:32`) the non-recoil branch draws them via `renderAll()` (`:54`) as one submission, while within 20 ticks of a live fire the recoil branch draws `Base` and a Y-offset `Barrel` (`:47-51`) as two submissions, and nothing is drawn when `canRender()` is false (`:32-33`); the `Barrel` Y-offset curve is code-read [V]. Pinned by `RailgunModelCaptureGroupTest#railgunModelMatchesContract`, which observes the two-group textured census, a one-part idle window, a two-part armed window inside the live recoil window with the client recoil stamp observed to advance, and a zero-part unready window.
- **INV-CLR-41 [T][BEH]** `orbitallaserdrill.obj` (drawn on `textures/models/orbitallaserdrill.png`, `RenderOrbitalLaserDrill.java:22,25,49`) has non-empty UV-textured groups sampling palette swatches — every face a single flat swatch point, no untextured or non-triangular group — with the focal emitter group centred on and radially clearing the code-drawn beam's exit column, drawn whole via `renderAll()` as one submission on a formed orbital laser drill with `canRender()` true (`RenderOrbitalLaserDrill.java:37,48-50`) and not drawn when `canRender()` is false (`:37-38`). Pinned by `OrbitalLaserDrillModelCaptureGroupTest#orbitalLaserDrillModelMatchesContract`, which observes the three-group flat-swatch census, the emitter centre and radial-clearance geometry, one-part ready and restored windows and a zero-part unready window.
- **INV-CLR-42 [T][BEH]** `astrobodydataprocessor.obj` (drawn on `textures/models/astrobodydataprocessor.png`, `RenderAstrobodyDataProcessor.java:17,20,40`) has non-empty UV-textured groups sampling palette swatches — the authored semantic group set with per-group face counts and total matching the exported mesh — drawn whole via `renderAll()` as one submission on a formed planet analyser (`TileAstrobodyDataProcessor`) with `canRender()` true (`RenderAstrobodyDataProcessor.java:28,42`) and not drawn when `canRender()` is false (`:28-29`). Pinned by `AstrobodyDataProcessorModelCaptureGroupTest#astrobodyDataProcessorModelMatchesContract`, which observes the whole-group-set census, one-part ready and restored windows, a zero-part unready window and the port crosshair reaching the controller block before formation.
- **INV-CLR-43 [T][BEH]** `precisionlaseretcher.obj` (drawn on `textures/models/precisionlaseretcher.png`, `RendererPrecisionLaserEtcher.java:16,19,44,75`) carries exactly the three non-empty UV-textured groups `Hull`, `Mount`, `Laser`: on a formed precision laser etcher with `canRender()` true (`RendererPrecisionLaserEtcher.java:28`) the idle branch draws the whole model via `renderAll()` (`:76`) as one submission and the running branch draws all three groups via `renderPart` (`:45,59,69`) as three submissions, and nothing is drawn when `canRender()` is false (`:28-29`); the `Mount`/`Laser` progress translations (`:48-57,62-68`) are code-read [V]. Pinned by `V2EtcherGravityModelCaptureGroupTest#precisionLaserEtcherModelMatchesContract`, which observes the three-group textured census, one-part idle and restored windows, three-part running windows and a zero-part unready window.
- **INV-CLR-44 [T][BEH]** `areagravitycontroller.obj` (drawn on `textures/models/areagravitycontroller.png` for `Hull`/`Arm`, `RenderAreaGravityController.java:18,21,41`) carries exactly the three non-empty groups `Hull`, `Blur`, `Arm` (`Hull` and `Arm` UV-textured sampling palette swatches; `Blur` carries texture coordinates but is drawn with 2D texturing disabled, `RenderAreaGravityController.java:48`): on a formed area gravity controller with `canRender()` true (`:29`) each ready pass draws `Hull` once, four `Blur` shells (`:56-62`) and five `Arm` instances (`:74-78`) — ten submissions, powered or idle alike — and draws nothing when `canRender()` is false (`:29-30`); the per-shell scaling and the 72° `Arm` spacing are code-read [V]. Pinned by `V2EtcherGravityModelCaptureGroupTest#areaGravityControllerModelMatchesContract`, which observes the three-group census with `Hull`/`Arm` textured, ten-part ready windows both idle and powered, and a zero-part unready window.
- **INV-CLR-48 [T][SYS]** Socket frame and basis law (P1.5 §1.1): a socket spec has non-blank `id`, `frame` in
  {`CHASSIS`, `YAW`, `PITCH`, `CAPTURE_NORMALIZED`}, integer triple `cell`, finite 3-double `translation`, finite `forward`
  and `up` each of length within `1e-6` of `1` with `|forward·up| <= 1e-6` (double-precision vector tolerance `1e-6`;
  violation fails construction explicitly naming the field — never re-orthogonalizing an invalid axis into a new
  direction), `sizeClass` in {`CELL`, `RUN`, `ASSEMBLY`}, finite `envelope` `min`/`max` with `min[i] < max[i]` on all axes,
  and non-empty non-blank `acceptsVisualRoles`. `right = up × forward` has length and orthogonality residuals within
  `1e-6` and `det([right | up | forward]) = 1` within `1e-6`. Local map `q(p) = translation + right*px + up*py + forward*pz`
  for `p = (px,py,pz)`. With explicit caller inputs (`yawDeg`, `pitchDeg`, `normalizedOrigin` — no hidden defaults) parent
  mapping is `q(p)` (`CHASSIS`), `Ry(yawDeg)·q(p)` (`YAW`, GL `+Y` rotation `x' = cos(a)x + sin(a)z`, `z' = -sin(a)x + cos(a)z`),
  `Rx(pitchDeg)·q(p)` (`PITCH`, GL `+X` rotation `y' = cos(a)y - sin(a)z`, `z' = sin(a)y + cos(a)z`), and `normalizedOrigin +
  Ry(yawDeg)·q(p)` (`CAPTURE_NORMALIZED`); outer parent transforms compose outside on the caller's matrix stack. `id`,
  `cell`, `translation`, `envelope` arrays and role lists are defensively copied and exposed read-only/unmodifiable.
  Pinned by `SocketBasisSpecLawsTest#socketBasisAndFrameMappingMatchContract`,
  `SocketBasisSpecLawsTest#socketConstructorRejectionsAndTolerances`.
  FOR: maintainer ruling 2026-12-25, «разрешаю, по рекомендации» (gloss: allowed per the recommendation). Serves INV-CLR-55.
- **INV-CLR-49 [T][SYS]** Part identity and non-substituting resolution (P1.5 §1.3, §1.4, F7): a `PartVisualKey` holds
  only real block registry id (`domain:path`) and explicit variant string (`facing=north|south|west|east` for horizontal
  rotatable parts, from block state facing name) — never `timeMultiplier`, power, progress or part count, never an invented
  tier ordinal. Over immutable part descriptors (`id`, `variants`, `role`, `band` in {`V0`,`V1`,`V2`,`V3`}, `sizeClass`,
  non-blank `model` asset location, positive expected triangle count), resolution for a socket succeeds iff exactly one
  descriptor matches `descriptor.id == key.registryId`, `key.variant` in `descriptor.variants`, `descriptor.role` in socket
  `acceptsVisualRoles` and `descriptor.sizeClass == socket.sizeClass`, returning that descriptor's `model`, `band` and expected
  triangles. The four libVulpes motors resolve to `V0`/`V1`/`V2`/`V3` and `libvulpes:models/block/models/<lower>.obj` for
  `<lower>` in `motor`, `advancedmotor`, `enhancedmotor`, `elitemotor` with `variant` `facing=<horizontal>`. Unknown `id`,
  undeclared/null/empty variant, role mismatch, `sizeClass` mismatch, duplicate matching descriptors or missing rule return
  a failure outcome carrying machine id, socket `id`, key and non-blank reason code with no model — never another tier,
  default motor or stand-in. Runtime generation/resolution failure is logged once per composition revision and stays
  explicit in the snapshot (never reported as empty-slot success).
  Pinned by `PartVisualResolutionLawsTest#fourMotorsAndExactMatchIffResolution`,
  `PartVisualResolutionLawsTest#resolutionFailureInSnapshotAndLoggedOncePerRevision`,
  `SocketCompositionJointsTest#placeholderOccupantHandoffResolvesExactTierModel`.
  FOR: maintainer ruling 2026-12-25, «разрешаю, по рекомендации» (gloss: allowed per the recommendation). Serves INV-CLR-55.
- **INV-CLR-50 [T][SYS]** Immutable revisioned snapshots (P1.5 §1.2, §1.4, §4.6): a snapshot exposes `long revision`
  starting at `1` on first publication and a read-only per-socket outcome view in declared socket order (mutating input maps,
  key arrays or role lists after construction leaves snapshot contents unchanged; mutating returned collections is refused).
  Canonical content identity is the sorted list of `(socket id, outcome identity)` plus caller-supplied visual-spec generation
  token — independent of input map iteration order and controller world position. Advancing a tracker with equal canonical
  content and equal spec generation keeps `revision` unchanged; advancing with changed content or changed spec generation
  publishes a new snapshot with `revision == previous + 1` (never `0` delta on change, never `>1` per advance call, never
  decreasing). Several external edits coalesced into one `advance` call yield exactly one `+1` transition.
  Pinned by `SocketRevisionSnapshotLawsTest#revisionTrackerFollowsCanonicalRulesEveryAdvance`,
  `SocketRevisionSnapshotLawsTest#snapshotImmutableAgainstMutations`.
  FOR: maintainer ruling 2026-12-25, «разрешаю, по рекомендации» (gloss: allowed per the recommendation). Serves INV-CLR-55.
- **INV-CLR-51 [T][SYS]** Declared sockets bound to template cells and envelope law (P1.5 §1.1, §1.2, F1, F6): each
  pilot visual spec is versioned JSON (`"version": 1`) under `assets/<domain>/machine_visuals/` with `machine` (controller
  registry id), `chassisGroup` (`"Hull"`) and `sockets` (each carrying `cell`); Java holds no duplicate editable socket list.
  A pure validator against supplied template facts (dims `W,H,D`, `controllerCell` offset, per-cell allowable role/block
  identifiers from the template's allowance source, host local transform `(t0, yawDeg, t1)`) rejects the spec naming socket
  `id` and reason when `sockets` is empty, socket ids or `cell`s repeat, `cell` is outside `[0,W)×[0,H)×[0,D)` or equals
  `offset`, `controllerCell` is outside dims, a `CELL` socket with `motor` in `acceptsVisualRoles` sits on a cell whose supplied
  allowance list contains no motor part, or any corner of mapped socket `envelope` lies outside the model-local AABB of `cell`
  by more than `1e-6` blocks. World minimum corner of template cell `(x,y,z)` relative to controller `pos` for horizontal
  `front` `(fx,fz)` is `(x-offset.x)*fz - (z-offset.z)*fx`, `-y + offset.y`, `-(x-offset.x)*fx - (z-offset.z)*fz` (exact
  `TileMultiBlock` `structureCell` algebra); its model-local box is the exact inverse of `W(p) = t0 + Ry(yawDeg)·(p + t1)` with
  `Ry` from INV-CLR-48. `TileMultiBlock` exposes ONE `public static structureCellPosition(controllerPos, x, y, z, offset, front)`
  used by its instance `structureCell` and a public controller-offset accessor, so client lookup and gameplay share one formula.
  Pinned by `SocketSpecValidatorLawsTest#pilotJsonSpecsAndCellAlgebraMatchContract`,
  `SocketSpecValidatorLawsTest#socketValidatorRejectionsAndEnvelopeTolerance`,
  `SocketCompositionJointsTest#constructionRequirementsAndValidatorShareCellFormula`.
  FOR: maintainer ruling 2026-12-25, «разрешаю, по рекомендации» (gloss: allowed per the recommendation). Serves INV-CLR-55.
- **INV-CLR-52 [T][SYS]** Socket render cache lifecycle and GPU handle disposal (P1.5 §4.6, G05): all mutable cache
  and handle tables live on instance fields of one client-lifetime context object constructed once in
  `ClientProxy.registerRenderers` and passed to the three pilot TESRs as final instance fields — no new non-exempt `static`
  field holds cache state on renderers, context or `ClientProxy`. Through an injected handle port (`create`/`delete`), repeated
  passes with unchanged `revision` and unchanged world create `0` detail handles, build chassis `Hull` `0` times (chassis
  handle built at most once per live world and drawn from its handle) and delete `0` handles. On a new `revision`, detail
  model paths still referenced keep their handles (`0` create, `0` delete), each cached detail model path no longer referenced
  is deleted exactly once and dropped, and a new model path shared by several sockets is created at most once. Changing
  world disposes every live handle (chassis and details) exactly once, clears tables and lets the new world build fresh
  handles. `close()` disposes every live handle exactly once, clears tables and is terminal and idempotent: further `close()`
  or world changes or render passes create nothing and delete nothing further.
  Pinned by `SocketRenderCacheCoordinatorLawsTest#cacheCoordinatorPositiveBuildsAndFreshWorld`,
  `SocketRenderCacheCoordinatorLawsTest#cacheCoordinatorLifecycleSafetyMatchesContract`.
  FOR: maintainer ruling 2026-12-25, «разрешаю, по рекомендации» (gloss: allowed per the recommendation). Serves INV-CLR-55.
- **INV-CLR-53 [T][SYS]** Four libVulpes motor tier assets share mount interface, band palette and ladder deltas (ratified
  P1 style-dictionary motor bands V0–V3 and P1.5 budgets): packaged `assets/libvulpes/models/block/models/<lower>.obj` and `.mtl`
  exist for `motor` (V0), `advancedmotor` (V1), `enhancedmotor` (V2), `elitemotor` (V3); each `blockstates/<lower>.json` keeps
  exact 7 variant keys (`facing=north`, `facing=south`, `facing=west`, `facing=east`, `facing=up`, `facing=down`, `inventory`)
  whose models load via Forge blockstate loading to `libvulpes:models/block/models/<lower>.obj` (domain and registry ids
  unchanged). Format: zero `vt` lines, all faces `f v//vn` triangles, one `mtllib <lower>.mtl`, three `o` groups `Mount` plus
  shell/focal pair `Barrel`/`Bearing` (V0), `Shroud`/`Bearing` (V1), `Housing`/`Bearing` (V2), `Shell`/`Core` (V3); every
  `usemtl` names an authored non-anonymous `newmtl`; `.mtl` uses only `newmtl`, `Kd` (`0..1` decimals matching hex sRGB/255
  within `2/255`, the canonical palette exporter tolerance) and `d 1.000000` (no `map_Kd`/`Ka`/`Ks`/`illum`), so Forge OBJ
  baking yields `getTextures()` empty, all materials `isWhite()`, every baked quad sprite `ModelLoader.White`, and baked
  vertex `COLOR` matching face `Kd`. Allowed palette per band: common four `common_frame` `0x1A1A1A`, `common_hull_main`
  `0xA2A5A9`, `common_hull_shadow` `0x6D6F72`, `common_panel_light` `0xCCCCCC` plus V0 `v0_accent_red` `0xAA0000`, V1
  `v1_accent_copper` `0xD16843`, V2 `v2_core_blue` `0x9CB3D1`; V3 palette `common_frame` `0x1A1A1A`, `common_hull_shadow`
  `0x6D6F72`, `common_panel_light` `0xCCCCCC`, `v3_crystal_purple` `0x8C507D`, `v3_seam_cyan` `0x8FEFEF`. Triangles in
  `[128, 200]` (within fragment `320` and standalone `512` caps); all vertices inside `[0,1]×[0,0.875]×[0,1]` within `1e-6`
  with max `z` equal to `1` within `1e-6`; `Mount` vertex position multiset identical across all four (24 positions equal
  within `1e-6`), `Mount` `x` span `[0,1]`, `y` span `[0,0.875]` within `1e-6` and `z` extent `[0, zEnd]` with `0.5 <= zEnd <= 0.8`;
  four pairwise-distinct canonical geometry SHA-256 digests over the sorted list of `(group, triangle's 3 position triples
  rounded to 1e-5)` (material and normal indices ignored). Focal/shell triangle-count shares (group tris / total tris): V0
  focal `>=0.20`, shell `<=0.75`; V1 `>=0.25`, `<=0.75`; V2 `>=0.30`, `<=0.70`; V3 `>=0.35`, `<=0.60`. Glow area share (sum of
  `0.5·|(b-a)×(c-a)|` for glow-material triangles / total surface area) and glow zones (glow triangles unioned when sharing a
  vertex position rounded to `1e-4`) meet: V0 glow materials `{}` (`0` glow triangles, area share `<=0.01`, zones `<=1`), V1
  `{v1_process_cyan, v0_glow_amber}` (`<=0.02`, `<=2`), V2 `{v2_glow_green, v2_core_blue}` (`<=0.04`, `<=3`), V3 `{v3_seam_cyan}`
  (`<=0.06`, `<=3`). V2 recess: `bezelFrontZ - rotorFrontZ >= 0.10` (max `z` over `Housing` triangles minus max `z` over
  `Bearing` `v2_core_blue` triangles) and 8 parallel `-z` rays from `(rx,ry,2.0)` at `{(0.61,0.5),(0.39,0.5),(0.5,0.61),
  (0.5,0.39),(0.57,0.57),(0.43,0.57),(0.57,0.43),(0.43,0.43)}` each have their highest-`z` triangle intersection below
  `z = 2.0` on material `v2_core_blue`. Adjacent deltas (positions and group/role membership only, materials ignored) on
  10 planes `z_k = 0.1 + 0.8k/9` (`k = 0..9`), where slice points are edge intersections with half-open rule `za < z <= zb` or
  `zb < z <= za` and slice area is 2D convex hull area (`0` if fewer than 3 distinct points): channel `A` (all groups except
  `Mount`) iff at least `3` slices have `|area2-area1|/max(area1,1e-6) >= 0.15`; channel `B` (shell groups) iff shell mean slice
  area relative change `>=0.20` or shell surface area relative change `>=0.25`; channel `C` (focal groups) iff focal mean slice
  area relative change `>=0.20` or focal surface area relative change `>=0.20` or area-weighted focal surface centroid `z`
  shift `>=0.06`. Every adjacent pair has at least 2 channels true with `A` or `C` among them, AND contains `{A,B}` (V0→V1),
  `{A,C}` (V1→V2), `{A,B,C}` (V2→V3). The named unit pins verify the OBJ/MTL/blockstate text rules above; the Forge baked-model
  consequences stated here follow from Forge's white-material baking of those `Kd`/`usemtl` files and are also drawn on the
  booted client by INV-CLR-55.
  Pinned by `MotorAssetFormatLawsTest#cleanMotorAssetsPassLaw`,
  `MotorAssetFormatLawsTest#motorLawObjFormatAndMtlPaletteRules`, `MotorAssetFormatLawsTest#motorLawBlockstateRulesMatchOracle`,
  `MotorAssetTriMountGlowLawsTest#motorLawTriBoundsRulesMatchOracle`,
  `MotorAssetTriMountGlowLawsTest#motorLawMountAndDigestRulesMatchOracle`,
  `MotorAssetTriMountGlowLawsTest#motorLawSharesRulesMatchOracle`,
  `MotorAssetTriMountGlowLawsTest#motorLawGlowRulesMatchFormulaOracle`,
  `MotorAssetRecessAndDeltaLawsTest#motorLawV2RecessAndRaysMatchFormulaOracles`,
  `MotorAssetRecessAndDeltaLawsTest#motorLawAdjacentDeltaChannelsAndSubsetsMatchOracle`.
  FOR: maintainer ruling 2026-12-25, «разрешаю, по рекомендации» (gloss: allowed per the recommendation). Serves INV-CLR-55.
- **INV-CLR-54 [T][SYS]** Full assembled pilot triangle budget and footprint (ratified P1.5 budget rule, no additive
  socket allowance): worst-case visible total of a pilot is the sum of all group triangles in its packaged chassis OBJ
  (`assets/stellurgy/models/cuttingmachine.obj`, `lathe.obj`, `precisionassembler.obj`) plus per declared socket the maximum
  expected triangle count among compatible `motor` descriptors, and that total is `<= 1600` triangles for each pilot (the
  ratified standard full-assembly cap, `1600` from P1.5 budget table, not an additive socket allowance); each pilot template's
  largest dimension `max(W,H,D)` is `<= 8` blocks. OBJ group triangles are counted by fan triangulation `n - 2` per face
  from OBJ text, not quad or display-list counts.
  Pinned by `SocketVisualBudgetLawsTest#cleanBudgetFanFormulaAndExactBoundary`,
  `SocketVisualBudgetLawsTest#overBudgetAndOversizedFootprintRejected`.
  FOR: maintainer ruling 2026-12-25, «разрешаю, по рекомендации» (gloss: allowed per the recommendation). Serves INV-CLR-55.
- **INV-CLR-55 [T][BEH]** Installed motor detail follows real occupant identity on a formed pilot host and substitutes
  nothing when unresolved (P1.5 §1.3, §2.2, §6, F8): on a formed cutting machine with `canRender()` true (and by shared socket
  law on lathe and precision assembler) the host draws cached chassis `Hull` and existing moving groups/workpiece under its
  chassis transform (`RendererCuttingMachine.java:36-45,74-89`, `SocketRenderContext.java:135-156`) and draws at each bound
  socket the detail model resolved for the `PartVisualKey` of that cell's `TilePlaceholder.getReplacedState()` through
  `SocketOccupantResolver` (`SocketRenderContext.java:107-124,162-189`, `SocketOccupantResolver.java:25-33`) — real registry id
  plus `facing` from already-synced placeholder state, no new sync stream. When only the installed motor at one socket changes
  between two distinct motor tiers (`motor` and `advancedmotor`), subsequent frames draw the new tier's resolved detail model
  for that socket and not the old one, while chassis `Hull` stays the host's own. When a socket cell has no `TilePlaceholder` of
  this controller, has `AIR` or non-motor replaced state, or yields a `PartVisualKey` failing INV-CLR-49 resolution, nothing is
  drawn for that socket detail and instrumentation records a failed/unresolved socket state (or empty occupant state for `AIR`
  or missing placeholder), never a stand-in model (`PartVisualResolver.java:28-49,85-86`). When `canRender()` is false neither
  chassis nor socket detail draws (`RendererCuttingMachine.java:36-37`). Drawn detail identity is observed through client render
  instrumentation records, never screenshot pixel matching or static checks.
  Pinned by `V0MetalworkingModelCaptureGroupTest#capture03InstalledMotorDetailFollowsOccupantAndDrawsNothingWhenUnresolved`.
  FOR: maintainer ruling 2026-12-25, «разрешаю, по рекомендации» (gloss: allowed per the recommendation).

## Failure modes & edge cases
- [V] `RenderTank` no-ops cleanly when the tank fluid is null. `RenderTank.java:29`.
- [V] Three machine model locations are written with camelCase literals while their packaged
  `.obj` filenames are all-lowercase: `RendererCuttingMachine.java:27` (`cuttingMachine.obj`),
  `RendererRollingMachine.java:25` (`rollingMachine.obj`) and `RenderTerraformerAtm.java:22`
  (`terraformerAtm.obj`). `ResourceLocation` lowercases its path on construction, and both
  `ModelResourceLoader` (`ModelResourceLoader.java:53`) and `WavefrontObject`
  (`WavefrontObject.java:71-72,92`) read that lowercased path, so the lookup names the lowercase
  asset on jar-backed resource packs as well as directory packs.

## Test coverage

`MachineRecipeGuiClientGroupTest#aCuttingWorkpieceAndPanelFollowRunningToIdle` and
`#aRollingWorkpieceAndMbsFollowNipWindowToIdle` (client, framebuffer FBO) pin `INV-CLR-28` on real
powered sawmill and rolling batches, recording each stack handed to `RenderHelper.renderItem` at
`progress < 0.65` and `progress >= 0.65` and the empty item once idle, plus running and idle PNG captures.
`LatheAnimationClientGroupTest` compares the real TESR's tool translation and shaft/rod rotations
at equal work fractions across two durations, including the return stroke, and requires motion
as work advances. One-render progress snapshots are restored afterwards. Colour and final pixels
are outside this verdict. Its readiness scenarios (`INV-CLR-17`) also form and draw the converted
machine TESRs on valid assets on a booted client, observing their `WavefrontObject` submissions.
`V0MetalworkingModelCaptureGroupTest#capture01TheFormedCuttingMachineLoadsAndDrawsItsReplacementModel` and
`#capture02TheFormedRollingMachineLoadsAndDrawsItsReplacementModel` form each structure by a client use-key click,
read the renderer's loaded `model` field (`CuttingModelAccessor`/`RollingModelAccessor`) and assert its group names,
`POSITION_TEX_NORMAL` draw modes, per-group face counts and moving-group AABB envelopes against the pivots its renderer
translates to (`RendererCuttingMachine.java:79-82`, `RendererRollingMachine.java:53-67`). Armed `MetalworkingPoseArming`
windows apply a non-symmetric work-progress snapshot around each matching render and restore it at return. The methods
capture idle, working and 16-block (`1280x720`, FOV `70`) framebuffer views; palette/pixel appearance is reviewed from
those pictures rather than asserted as pixel values (`V0MetalworkingModelCaptureGroupTest.java:81,232,647,678`). [V]

`ModelResourceLoaderTest` (`testUnit`) pins `INV-CLR-26` and `INV-CLR-27` on the loader decision:
`#aWellFormedObjResourceYieldsItsOwnGroupsFacesAndVertices` compares loaded groups/faces and
vertex count of `lathe.obj` against an independent line count of the OBJ text;
`#aMissingObjResourceIsLoggedOnceAndDegradesWithoutThrowing`,
`#aMalformedObjResourceIsLoggedAndDegradesWithoutThrowing` and
`#anObjWithOutOfRangeFaceIndexDegradesWithoutThrowing` stage a missing resource, a
format-invalid vertex line (`ModelFormatException`) and an out-of-range face index
(`ModelFormatException` whose cause chain holds `IndexOutOfBoundsException`), and check the logger
error with resource name and cause and that `renderOnly`/`renderPart`/`renderAllExcept` on the degraded handle complete
without throwing. That unit pin does not see OpenGL calls, real display-list compilation or a TESR
`render(...)` frame (no GL context in `testUnit`).
`AssetBindingsContractTest` (`testUnit`, plain JVM reading resource files and Java source, no client
boot) checks every literal `new ResourceLocation` `.obj` path and every literal `renderOnly`/`renderPart`
group argument against the groups of its single bound `.obj` (`INV-BCMP-11`, `backward-compat.md`;
`test/contract/AssetBindingsCheck.java:807-852`), and checks static model JSON `parent`/texture/override
and blockstate `model` bindings plus explicit-domain Java texture literals (`INV-CLR-46`,
`proxy-lifecycle.md`; `test/contract/AssetBindingsCheck.java:357-436,506-543,860-878`). Those are format
and binding pins only. They do not pin `INV-CLR-29` through `INV-CLR-44`, whose `[T][BEH]` capture pins
above remain with their existing `testClient` capture methods; those capture methods are not disabled
and run when a client capture pass is requested rather than on every model or texture edit.

Pins for `INV-CLR-48` through `INV-CLR-54` are the pure `testUnit` law classes and `testIntegration` handoff methods named in
those clauses' own `Pinned by` lines; they never open a GL context or draw a frame. `INV-CLR-55` is pinned on the real client
by `capture03InstalledMotorDetailFollowsOccupantAndDrawsNothingWhenUnresolved` on `V0MetalworkingModelCaptureGroupTest`, observing real
`GlStateManager.callList` arrivals inside `SocketRenderContext` (cached `Hull` and per-socket detail display lists), each
`SocketPartOutcome` model, key and reason, placeholder `onDataPacket` applications and TESR `canRender` guard/context calls
through client trace records, with a `MachineRenderArming` one-render window supplying `canRender()` false and positive
per-socket outcome records for unresolved or empty states rather than absence-by-timeout checks or pixel matching. [V]
