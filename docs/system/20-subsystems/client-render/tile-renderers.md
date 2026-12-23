---
id: client-render/tile-renderers
parent: client-render
files: [client/render/multiblocks/*.java (22), client/render/RenderTank.java, client/render/RendererRocketAssemblingMachine.java, client/render/RendererPhantomBlock.java, client/render/RendererBrokenPart.java, client/render/RenderOrbitalLaserDrillTile.java]
sloc: ~2200
contracts: [C4, C7]
confidence: high
---

## Purpose

The `TileEntitySpecialRenderer`s for Stellurgy's multiblock machines and a handful of special tiles.
Catalogue cluster: one shared OBJ-model pattern reused ~27 times, described once here with a
per-renderer table.

## Shared pattern (MECH-CLR-23)

Every machine TESR follows the same shape, verified against `RendererLathe` and `RenderBeacon`:

1. **Ctor** sets `model` once to the result of `ModelResourceLoader.load(ResourceLocation)` plus a
   texture `ResourceLocation` (`ModelResourceLoader.java:32-43`, `RendererLathe.java:20-26`,
   `RenderBeacon.java:20-23`). `load` opens the resource through the running client's resource
   manager when LWJGL and a `Minecraft` client resource manager are present (so resource packs are
   honoured, `ModelResourceLoader.java:45-54,69-77`), and from the classpath asset path
   `assets/<domain>/<path>` otherwise; it parses the stream with `WavefrontObject(String, InputStream)`
   and never returns null. On failure (`ModelFormatException`, `IOException` or parser
   `RuntimeException`) it logs one error on logger `"stellurgy"` naming the `ResourceLocation` and
   passing the cause, and returns an empty `WavefrontObject` (no groups, `ModelResourceLoader.java:79-86`
   with `WavefrontObject.java:248-250`). (C7 asset names.)
2. **`render(tile,x,y,z,f,damage,a)`** casts to the tile's libVulpes base
   (`TileMultiblockMachine` / `TileMultiPowerConsumer`), and **early-returns unless `canRender()`**.
   `RendererLathe.java:33-34`, `RenderBeacon.java:30-31`.
3. Push matrix, translate to block centre, rotate by `RotatableBlock.getFront(blockState)`,
   `bindTexture`, render named model parts (`renderOnly`/`renderPart`) on `model`.
   `RendererLathe.java:36-51`, `RenderBeacon.java:33-49`.
4. **Animate**: either progress-driven (`getProgress(0)/getTotalProgress(0)` → part translate/spin,
   output-material colour tint) or enabled-driven (`getMachineEnabled()` → real-time spin).
   `RendererLathe.java:46-95`, `RenderBeacon.java:47-55`.

`model.renderOnly`/`renderPart`/`renderAll`/`renderAllExcept` calls in `render` are unchanged and
operate on the `WavefrontObject` field directly (`RendererLathe.java:51,60,66,80,86,88,93`). For an
empty model from `ModelResourceLoader` `groupObjects` is empty, so `renderOnly`, `renderPart`,
`renderAllExcept` and the `tessellate*` selectors iterate zero groups and emit no faces or GL draw
calls (`WavefrontObject.java:321-398`); `renderAll` likewise iterates zero groups and draws nothing
from an empty `groupObjects` (`WavefrontObject.java:314-318`).
A `renderOnly`/`renderPart` group name absent from a non-empty model likewise matches nothing
(`WavefrontObject.java:328-336,350-356`). Constructor-time model calls (`RendererLathe.java:23-25`'s
`renderOnly("Hull")` inside `glNewList`, `RendererRollingMachine.java:26`'s `renderOnly("Hull")`)
therefore also run safely on a degraded model without dereferencing null.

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

### Renderer table (tile ← TESR, from `ClientProxy.registerRenderers` bindings)

| tile class | renderer | model / notes |
|------------|----------|---------------|
| `TileRocketAssemblingMachine` | `RendererRocketAssemblingMachine` | draws the scanned rocket bounds/build preview (`:24`) |
| `TilePrecisionAssembler` | `RendererPrecisionAssembler` | progress-driven |
| `TileCuttingMachine` | `RendererCuttingMachine` | progress-driven; groups `Hull` and `Saw` (`Saw` spins about model X through `(1, 1, 1.5)` when `isRunning()`, `RendererCuttingMachine.java:48-90`); draws the input workpiece stack on the saw bed while `progress < 0.65` and the output stack at `progress >= 0.65` (INV-CLR-28, `RendererCuttingMachine.java:50-73`); swatch texture `textures/models/cuttingmachine.png` (`:21`); GUI adds `ModuleProgress` and `ModuleRecipeStatus` without tank label (`TileCuttingMachine.java:75-82`) |
| `TileCrystallizer` | `RendererCrystallizer` | progress-driven |
| `TileObservatory` | `RendererObservatory` | |
| `TileAstrobodyDataProcessor` | `RenderAstrobodyDataProcessor` | |
| `TileLathe` | `RendererLathe` | progress-driven; tool/shaft/rod spin + material colour |
| `TileRollingMachine` | `RendererRollingMachine` | progress-driven; groups `Hull`, `Roller_1`, `Roller_2` (`Roller_2` drawn twice: lower at `(1.9375, 0.6875, 0)` and counter-rotating upper at `(1.65625, 1.125, 0)`, `Roller_1` at `(1.375, 0.6875, 0)`, all about model Z, `RendererRollingMachine.java:52-68`); draws the input sheet at the nip while `progress < 0.65` and the output sheet at `progress >= 0.65` (INV-CLR-28, `RendererRollingMachine.java:70-103`); swatch texture `textures/models/rollingmachine.png` (`:22`); GUI adds `ModuleProgress`, `ModuleRecipeStatus` with tank mB text and `ModuleLiquidIndicator` below it (`TileRollingMachine.java:44-50`) |
| `TileElectrolyser` | `RendererElectrolyser` | |
| `TileChemicalReactor` | `RendererChemicalReactor` | OBJ path passed to ctor |
| `TileSchematic` (libVulpes) | `RendererPhantomBlock` | ghost preview block |
| `TileMicrowaveReciever` | `RendererMicrowaveReciever` | `advancedVFX`-gated beam |
| `TileBiomeScanner` | `RenderBiomeScanner` | |
| `TileBlackHoleGenerator` | `RenderBlackHoleGenerator` | real-time spin |
| `TileAtmosphereTerraformer` | `RenderTerraformerAtm` | |
| `TileFluidTank` | `RenderTank` | draws fluid sprite quads from `getFluid()` (`:29-44`) |
| `TileOrbitalLaserDrill` | `RenderOrbitalLaserDrill` | (`RenderOrbitalLaserDrillTile` variant commented out in proxy) |
| `TileRailgun` | `RendererRailgun` | |
| `TileAreaGravityController` | `RenderAreaGravityController` | |
| `TileSpaceElevator` | `RendererSpaceElevator` | real-time spin |
| `TileBeacon` | `RenderBeacon` | real-time dual spin + `RenderLaser` |
| `TileCentrifuge` | `RenderCentrifuge` | |
| `TilePrecisionLaserEtcher` | `RendererPrecisionLaserEtcher` | progress-driven |
| `TileSolarArray` | `RendererSolarArray` | |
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
- Bindings registered in `ClientProxy.registerRenderers` (`ClientProxy.java:107-134`).

## Invariants

- **INV-CLR-17 [T][BEH]** No machine model renders unless `canRender()` is true (multiblock formed &
  ready) — the universal first guard. `RendererLathe.java:33-34`, `RenderBeacon.java:30-31`.
  Pinned by `LatheAnimationClientGroupTest#latheAndBeaconModelsRequireClientRenderReadiness`, which
  observes both cited renderers with readiness off/on and restores their model output.
  `#everyOtherRegisteredMachineModelRequiresClientRenderReadiness` exercises the other registered
  machine models through actual client renderer calls, including the receiver's submitted panel
  geometry. Each model has a ready control, an unready window and a restored ready window.
  Each renderer's readiness refusal is independently witnessed; model submissions are observed
  at their native OBJ or Tessellator calls rather than inferred from tile state. Positive formed
  model-asset contracts for cutting and rolling are also exercised by `V0MetalworkingModelCaptureGroupTest`.
- **INV-CLR-18 [T][BEH]** Progress animation is normalised `getProgress(0)/getTotalProgress(0)`, so it is
  independent of the (tunable) recipe duration. `RendererLathe.java:48`. Pinned by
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
- **INV-CLR-28 [T][BEH]** On a formed cutting or rolling machine with `canRender()` true, the tile special renderer submits a world workpiece stack to `RenderHelper.renderItem` iff the machine `isRunning()` and the selected list holds a non-empty stack, chosen by batch progress fraction `progress = getTotalProgress(0) > 0 ? getProgress(0)/(float)getTotalProgress(0) : 0` (`RendererCuttingMachine.java:35-73`, `RendererRollingMachine.java:34-103`): while `progress < 0.65` both renderers pick from `getInputs()` (cutting at saw bed translate `(1, 2.2*progress + 0.45, -0.95)` after `Rx(90)`; rolling flat across the nip and feed/outfeed tables at `(1.65625, 0.935, 3.5)` with `scale(5.6, 3.0, 1)` (model `x` span `~[0.26, 3.06]`, `z` span `[2.75, 4.25]`)), and for `progress >= 0.65` both pick from `getOutputs()`; the first non-null non-empty stack of that list is drawn (nothing when the list is null or all its stacks are empty); while `isRunning()` is false no workpiece is submitted. Pinned on real running and completing batches with `canRender()` true by `MachineRecipeGuiClientGroupTest#aCuttingWorkpieceAndPanelFollowRunningToIdle` and `MachineRecipeGuiClientGroupTest#aRollingWorkpieceAndMbsFollowNipWindowToIdle`, which observe each stack actually passed to `RenderHelper.renderItem` in the input phase (`progress < 0.65`, item = recipe input), the output phase (`progress >= 0.65`, item = recipe output) and after batch completion (no stack passed, recorded item empty). The `canRender() == false` early return (`RendererCuttingMachine.java:35-36`, `RendererRollingMachine.java:34-35`) and null/all-empty-list guards are code-read (`[V]` tags above), not separately toggled in those two methods. FOR: maintainer ruling 2026-12-23, *"ну так пофикси"*, and the item-3 requirement to see the world workpiece of the recipe executing on the machine.
- **INV-CLR-29 [PLANNED][BEH]** `observatory.obj` (drawn on `textures/models/observatory.png`, `RendererObservatory.java:19,22,54`) carries exactly the five non-empty UV-textured groups `Base`, `Scope`, `Axis`, `CasingXMinus`, `CasingXPlus`: on a formed observatory with `canRender()` true (`RendererObservatory.java:35`) it draws `Base` always, and when `getOpenProgress()` is non-zero also `Scope`, `Axis` and the casings translated by `±offset*1.125` along Z (`:56-72`), while at zero open progress it draws `Base`, `CasingXMinus` and `CasingXPlus` only (`:74-77`), and draws nothing when `canRender()` is false (`:35-36`).
- **INV-CLR-30 [PLANNED][BEH]** `biomescanner.obj` (drawn on `textures/models/biomescanner.png`, `RenderBiomeScanner.java:17,20,39`) has non-empty UV-textured groups sampling palette swatches (`drawMode` `POSITION_TEX_NORMAL`), drawn whole via `renderAll()` on a formed biome scanner with `canRender()` true and not drawn when `canRender()` is false (`RenderBiomeScanner.java:28-41`).
- **INV-CLR-31 [PLANNED][BEH]** `solar_array.obj` (drawn on `textures/models/solararray.png`, `RendererSolarArray.java:17,20,40`) has non-empty UV-textured groups sampling palette swatches, drawn whole via `renderAll()` on a formed solar array with `canRender()` true and not drawn when `canRender()` is false (`RendererSolarArray.java:28-42`).
- **INV-CLR-32 [PLANNED][BEH]** `beacon.obj` (drawn on `textures/models/beacon.png`, `RenderBeacon.java:16,22,42`) carries exactly the three non-empty UV-textured groups `Base`, `OuterSpin`, `InnerSpin`: on a formed beacon with `canRender()` true (`RenderBeacon.java:30`) it draws `Base` always (`:43`) and draws `OuterSpin` and `InnerSpin` on the `getMachineEnabled()` branches (`:47-55`), and draws nothing when `canRender()` is false (`:30-31`).
- **INV-CLR-33 [PLANNED][BEH]** `electrolyser.obj` (drawn on `textures/models/electrolyser.png`, `RendererElectrolyser.java:24,27,46`) has non-empty UV-textured groups sampling palette swatches, drawn whole via `renderAll()` on a formed electrolyser with `canRender()` true (`RendererElectrolyser.java:35,47`) and not drawn when `canRender()` is false (`:35-36`).
- **INV-CLR-34 [PLANNED][BEH]** `centrifuge.obj` (drawn on `textures/models/centrifuge.png`, `RenderCentrifuge.java:17,20,41`) carries exactly the two non-empty UV-textured groups `Hull` and `Cylinder`: on a formed centrifuge with `canRender()` true (`RenderCentrifuge.java:28`) it draws both `Hull` and `Cylinder` (`:43,51`, `Cylinder` rotated only on the `hadPowerLastTick && isRunning()` branch at `:46-51`), and draws nothing when `canRender()` is false (`:28-29`).
- **INV-CLR-35 [PLANNED][BEH]** `chemicalreactor.obj` (drawn on `textures/models/chemicalreactor.png`, `RendererChemicalReactor.java:19-20,40`) carries exactly the single non-empty UV-textured group `Hull`, drawn via `renderOnly("Hull")` on a formed chemical reactor with `canRender()` true and not drawn when `canRender()` is false (`RendererChemicalReactor.java:29,41`).
- **INV-CLR-36 [PLANNED][BEH]** `crystalliser.obj` (drawn on `textures/models/crystalliser.png`, `RendererCrystallizer.java:22,27,50,116`) carries exactly the two non-empty UV-textured groups `Hull` and `Liquid`: on a formed crystalliser with `canRender()` true (`RendererCrystallizer.java:35`) running branch draws `Hull` and Y-scaled `Liquid` (`:46,51,99-108`) and idle branch draws `Hull` only (`:117`), and nothing is drawn when `canRender()` is false (`:35-36`).
- **INV-CLR-37 [PLANNED][BEH]** `precisionassembler.obj` (drawn on `textures/models/precisionassembler.png`, `RendererPrecisionAssembler.java:22,34,76,130`) carries exactly the five non-empty UV-textured groups `Hull`, `Tray`, `ProcessA`, `ProcessB`, `ProcessC`: on a formed precision assembler with `canRender()` true (`RendererPrecisionAssembler.java:43`) running branch draws all five via `renderPart` (`:77,80,92,95,107,110,124,126`) and idle branch draws them via `renderAll()` (`:131`), and nothing is drawn when `canRender()` is false (`:43-44`).
- **INV-CLR-38 [PLANNED][BEH]** `blackholegenerator.obj` (drawn on `textures/models/blackholegenerator.png`, `RenderBlackHoleGenerator.java:22,25,46`) has non-empty UV-textured groups sampling palette swatches, drawn whole via `renderAll()` on a formed black hole generator with `canRender()` true (`RenderBlackHoleGenerator.java:33,48`) and not drawn when `canRender()` is false (`:33-34`).
- **INV-CLR-39 [PLANNED][BEH]** `spaceelevator.obj` is shared by two renderers: `RendererSpaceElevator` draws it on `textures/models/spaceelevator.png` (`RendererSpaceElevator.java:22,28,63`) as `Anchor` always and `Tether` on the `isTetherConnected()` branch (`:64-66`) on a formed space elevator with `canRender()` true and nothing when `canRender()` is false (`:40-41`), while `RenderElevatorCapsule` draws groups `Capsule` always and `Door` when `entity.isInMotion()` from the same model on `textures/models/spaceElevatorCapsule.png` (`RenderElevatorCapsule.java:15,17,48-52`); all four groups `Anchor`, `Tether`, `Capsule`, `Door` exist non-empty and UV-textured and identical swatch UVs sample matching palette colours in both bound PNGs.
- **INV-CLR-40 [PLANNED][BEH]** `railgun.obj` (drawn on `textures/models/railgun.png`, `RendererRailgun.java:17,20,44`) carries exactly the two non-empty UV-textured groups `Base` and `Barrel`: on a formed railgun with `canRender()` true (`RendererRailgun.java:32`) the recoil branch draws `Base` and Y-offset `Barrel` (`:47-51`) and the non-recoil branch draws them via `renderAll()` (`:54`), and nothing is drawn when `canRender()` is false (`:32-33`).
- **INV-CLR-41 [PLANNED][BEH]** `orbitallaserdrill.obj` (drawn on `textures/models/orbitallaserdrill.png`, `RenderOrbitalLaserDrill.java:22,25,49`) has non-empty UV-textured groups sampling palette swatches with its focal emitter aligned to the running beam origin, drawn whole via `renderAll()` on a formed orbital laser drill with `canRender()` true (`RenderOrbitalLaserDrill.java:37,48-50`) and not drawn when `canRender()` is false (`:37-38`).
- **INV-CLR-42 [PLANNED][BEH]** `astrobodydataprocessor.obj` (drawn on `textures/models/astrobodydataprocessor.png`, `RenderAstrobodyDataProcessor.java:17,20,40`) has non-empty UV-textured groups sampling palette swatches, drawn whole via `renderAll()` on a formed planet analyser (`TileAstrobodyDataProcessor`) with `canRender()` true (`RenderAstrobodyDataProcessor.java:28,42`) and not drawn when `canRender()` is false (`:28-29`).
- **INV-CLR-43 [PLANNED][BEH]** `precisionlaseretcher.obj` (drawn on `textures/models/precisionlaseretcher.png`, `RendererPrecisionLaserEtcher.java:16,19,44,75`) carries exactly the three non-empty UV-textured groups `Hull`, `Mount`, `Laser`: on a formed precision laser etcher with `canRender()` true (`RendererPrecisionLaserEtcher.java:28`) running branch draws all three via `renderPart` with `Mount`/`Laser` offsets and idle branch draws them via `renderAll()` (`:40,45,59,69,76`), and nothing is drawn when `canRender()` is false (`:28-29`).
- **INV-CLR-44 [PLANNED][BEH]** `areagravitycontroller.obj` (drawn on `textures/models/areagravitycontroller.png` for `Hull`/`Arm`, `RenderAreaGravityController.java:18,21,41`) carries exactly the three non-empty groups `Hull`, `Blur`, `Arm` (`Hull` and `Arm` UV-textured sampling palette swatches): on a formed area gravity controller with `canRender()` true (`RenderAreaGravityController.java:29`) it draws `Hull`, four scaled untextured `Blur` shells and five rotated `Arm` instances (`:43,49,60,74-77`) and draws nothing when `canRender()` is false (`:29-30`).

## Failure modes & edge cases

- [V] `RendererLathe` ctor compiles a GL display list whose id is discarded — a one-time GL-list
  leak on valid models. `RendererLathe.java:23-25`.
- [V] `RenderTank` no-ops cleanly when the tank fluid is null. `RenderTank.java:29`.
- [V] Three machine model locations are written with camelCase literals while their packaged
  `.obj` filenames are all-lowercase: `RendererCuttingMachine.java:27` (`cuttingMachine.obj`),
  `RendererRollingMachine.java:25` (`rollingMachine.obj`) and `RenderTerraformerAtm.java:24`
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
translates to (`RendererCuttingMachine.java:80-83`, `RendererRollingMachine.java:53-67`). Armed `MetalworkingPoseArming`
windows apply a non-symmetric work-progress snapshot around each matching render and restore it at return. The methods
capture idle, working and 16-block (`1280x720`, FOV `70`) framebuffer views; palette/pixel appearance is reviewed from
those pictures rather than asserted as pixel values (`V0MetalworkingModelCaptureGroupTest.java:81,232,388,419`). [V]

`ModelResourceLoaderTest` (`testUnit`) pins `INV-CLR-26` and `INV-CLR-27` on the loader decision:
`#aWellFormedObjResourceYieldsItsOwnGroupsFacesAndVertices` compares loaded groups/faces and
vertex count of `lathe.obj` against an independent line count of the OBJ text;
`#aMissingObjResourceIsLoggedOnceAndDegradesWithoutThrowing`,
`#aMalformedObjResourceIsLoggedAndDegradesWithoutThrowing` and
`#anObjWithOutOfRangeFaceIndexDegradesWithoutThrowing` stage a missing resource, a
format-invalid vertex line (`ModelFormatException`) and an out-of-range face index
(`ModelFormatException` whose cause chain holds `IndexOutOfBoundsException`), and check the logger
error with resource name and cause
and that `renderOnly`/`renderPart`/`renderAllExcept` on the degraded handle complete without
throwing. That unit pin does not see OpenGL calls, real display-list compilation or a TESR
`render(...)` frame (no GL context in `testUnit`).
