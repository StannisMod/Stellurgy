---
id: client-render/tile-renderers
parent: client-render
files: [client/render/multiblocks/*.java (21), client/render/RenderTank.java, client/render/RendererRocketAssemblingMachine.java, client/render/RendererPhantomBlock.java, client/render/RendererBrokenPart.java, client/render/RenderOrbitalLaserDrillTile.java]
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
| `TilePrecisionAssembler` | `RendererPrecisionAssembler` | progress-driven; five-group running draw (INV-CLR-37) |
| `TileCuttingMachine` | `RendererCuttingMachine` | progress-driven; groups `Hull` and `Saw` (`Saw` spins about model X through `(1, 1, 1.5)` when `isRunning()`, `RendererCuttingMachine.java:48-90`); draws the input workpiece stack on the saw bed while `progress < 0.65` and the output stack at `progress >= 0.65` (INV-CLR-28, `RendererCuttingMachine.java:50-73`); swatch texture `textures/models/cuttingmachine.png` (`:21`); GUI adds `ModuleProgress` and `ModuleRecipeStatus` without tank label (`TileCuttingMachine.java:75-82`) |
| `TileCrystallizer` | `RendererCrystallizer` | progress-driven; Y-scaled `Liquid` while running (INV-CLR-36) |
| `TileObservatory` | `RendererObservatory` | five-group shutter model on `observatory.png`; open-progress branch (INV-CLR-29) |
| `TileAstrobodyDataProcessor` | `RenderAstrobodyDataProcessor` | whole-model draw of the authored semantic group set (INV-CLR-42) |
| `TileLathe` | `RendererLathe` | progress-driven; tool/shaft/rod spin + material colour |
| `TileRollingMachine` | `RendererRollingMachine` | progress-driven; groups `Hull`, `Roller_1`, `Roller_2` (`Roller_2` drawn twice: lower at `(1.9375, 0.6875, 0)` and counter-rotating upper at `(1.65625, 1.125, 0)`, `Roller_1` at `(1.375, 0.6875, 0)`, all about model Z, `RendererRollingMachine.java:52-68`); draws the input sheet at the nip while `progress < 0.65` and the output sheet at `progress >= 0.65` (INV-CLR-28, `RendererRollingMachine.java:70-103`); swatch texture `textures/models/rollingmachine.png` (`:22`); GUI adds `ModuleProgress`, `ModuleRecipeStatus` with tank mB text and `ModuleLiquidIndicator` below it (`TileRollingMachine.java:44-50`) |
| `TileElectrolyser` | `RendererElectrolyser` | whole model plus a running lightning arc (INV-CLR-33) |
| `TileChemicalReactor` | `RendererChemicalReactor` | OBJ path passed to ctor; single `Hull` group (INV-CLR-35) |
| `TileSchematic` (libVulpes) | `RendererPhantomBlock` | ghost preview block |
| `TileMicrowaveReciever` | `RendererMicrowaveReciever` | `advancedVFX`-gated beam |
| `TileBiomeScanner` | `RenderBiomeScanner` | three-group whole-model draw (INV-CLR-30) |
| `TileBlackHoleGenerator` | `RenderBlackHoleGenerator` | real-time spin; producing-power glow cubes (INV-CLR-38) |
| `TileAtmosphereTerraformer` | `RenderTerraformerAtm` | |
| `TileFluidTank` | `RenderTank` | draws fluid sprite quads from `getFluid()` (`:29-44`) |
| `TileOrbitalLaserDrill` | `RenderOrbitalLaserDrill` | (`RenderOrbitalLaserDrillTile` variant commented out in proxy); flat-swatch groups with focal emitter (INV-CLR-41) |
| `TileRailgun` | `RendererRailgun` | recoil-window two-group draw vs whole model (INV-CLR-40) |
| `TileAreaGravityController` | `RenderAreaGravityController` | `Hull`, four texturing-disabled `Blur` shells, five `Arm` instances (INV-CLR-44) |
| `TileSpaceElevator` | `RendererSpaceElevator` | real-time spin; `Anchor`/`Tether`, model shared with the capsule renderer (INV-CLR-39) |
| `TileBeacon` | `RenderBeacon` | real-time dual spin + `RenderLaser` (INV-CLR-32) |
| `TileCentrifuge` | `RenderCentrifuge` | `Hull` + powered-rotating `Cylinder` (INV-CLR-34) |
| `TilePrecisionLaserEtcher` | `RendererPrecisionLaserEtcher` | progress-driven; three-group running draw (INV-CLR-43) |
| `TileSolarArray` | `RendererSolarArray` | two-group whole-model draw (INV-CLR-31) |
| `TileBrokenPart` | `RendererBrokenPart` | whole-model `renderAll()` draw of the per-motor `.obj` on its swatch `.png` with `stage/3` wear darkening and vanilla break-stage overlay (rules below) |
| `TilePlasmaTorchPart` | `RendererBrokenPart` | the torch motor's tile — a `TileBrokenPart` subclass, so the exact-class TESR dispatch needs its own binding beside the base's (`ClientProxy.java:147,150-151`); shares the draw path above |

`RendererBrokenPart` [V] draws `IBrokenPartBlock` motor tiles (`TileBrokenPart` and its subclass
`TilePlasmaTorchPart`, each constructed with `maxStage = 10` in `BlockRocketMotor.java:156`,
`BlockBipropellantRocketMotor.java:143`, `BlockAdvancedRocketMotor.java:36`,
`BlockAdvancedBipropellantRocketMotor.java:35`, `BlockNuclearRocketMotor.java:76`,
`BlockPlasmaTorchMotor.java:218`); those motor blocks render `INVISIBLE` in the chunk and rely on this
TESR for their world model. The constructor loads one `WavefrontObject` per registered
`IBrokenPartBlock` into the instance map `models` from `<domain>:models/block/models/<name>.obj`,
where `<name>` is the lowercased second dot-segment of `getUnlocalizedName()`
(`RendererBrokenPart.java:25-37`); a lookup miss throws `IllegalStateException` (`:39-46`). `render`
guards on `block instanceof IBrokenPartBlock` and rotates around the block centre by
`BlockFullyRotatable.FACING` when applicable (`:67-88`), then branches on `destroyStage`:
`destroyStage >= 0` binds `DESTROY_STAGES[destroyStage]` and applies the texture-matrix 5890 scale(4)
/ translate(0.0625) transform around `renderAll()`, restoring matrix mode afterwards and leaving GL
colour untouched (`:90-96,103,105-108`); `destroyStage < 0` binds the swatch
`textures/models/<name>.png` on the block's registry domain, applies `GlStateManager.color(b, b, b, 1.0F)`
with `b = wearBrightness(stage)` — `1.0` when `stage / 3 <= 0`, `0.8` for bucket `1`, `0.6` for bucket
`2`, `0.45` for bucket `>= 3` (stages `0..2`, `3..5`, `6..8`, `9+`) — across `renderAll()` and resets
`GlStateManager.color(1, 1, 1, 1)` immediately after (`:48-60,97-101,109-111`). Every face UV sits
inside its material's uniform swatch slot and the groups draw as `POSITION_TEX_NORMAL`
(`WavefrontObject.java:285,439-446`), so GL colour modulates the swatch colour.

Inventory and item-model rendering of the same motors comes from their `forge_marker: 1` blockstates:
every `facing=...` variant and `inventory` names `stellurgy:models/<name>.obj` (resolved to
`models/block/models/<name>.obj` after Forge's `block/` prefix) with `custom: {"flip-v": true}` as a
JSON boolean, `defaults` carrying `transform: forge:default-block`, and no `textures` or `texture`
keys. Forge's `OBJLoader` resolves each material's `map_Kd stellurgy:models/<name>` in `.mtl` to
`textures/models/<name>.png`; materials carry white `Kd` so the swatch pixel is untinted, and
`flip-v` (`V_used = 1 - tc.v`) maps UVs to the same top-first swatch pixel as `WavefrontObject`'s
`1 - vt_v` (`WavefrontObject.java:446`).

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
- **INV-CLR-29 [T][BEH]** `observatory.obj` (drawn on `textures/models/observatory.png`, `RendererObservatory.java:19,22,54`) carries exactly the five non-empty UV-textured groups `Base`, `Scope`, `Axis`, `CasingXMinus`, `CasingXPlus`: on a formed observatory with `canRender()` true (`RendererObservatory.java:35`) it draws `Base` and both casings — three parts — at zero `getOpenProgress()` and all five groups at full open progress, and draws nothing when `canRender()` is false (`:35-36`); the non-zero-progress branch (`:58-72`) translates the casings by `±offset*1.125` along Z (`:65,70`) [V]. Pinned by `V1ScienceModelCaptureGroupTest#observatoryModelMatchesContract`, which reads the loaded five-group textured census and observes the 3/5/3 part counts across closed, fully open and re-closed progress plus a zero-part unready window (an armed `MachineRenderArming` ready=0 window on the formed tile — the readiness path itself, not an unformed structure; the same instrument pins the unready claim of every model row below).
- **INV-CLR-30 [T][BEH]** `biomescanner.obj` (drawn on `textures/models/biomescanner.png`, `RenderBiomeScanner.java:17,20,39`) carries exactly the three non-empty UV-textured groups `Base`, `Mount`, `SensorHead` (`drawMode` `POSITION_TEX_NORMAL`), drawn whole via `renderAll()` as one submission on a formed biome scanner with `canRender()` true and not drawn when `canRender()` is false (`RenderBiomeScanner.java:28-41`). Pinned by `V1ScienceModelCaptureGroupTest#biomeScannerModelMatchesContract`, which reads the three-group textured census and observes one whole-model submission on a ready window and zero parts on an unready window.
- **INV-CLR-31 [T][BEH]** `solar_array.obj` (drawn on `textures/models/solararray.png`, `RendererSolarArray.java:17,20,40`) carries exactly the two non-empty UV-textured groups `Hull` and `Collector`, drawn whole via `renderAll()` as one submission on a formed solar array with `canRender()` true and not drawn when `canRender()` is false (`RendererSolarArray.java:28-42`). Pinned by `V1PowerBeaconModelCaptureGroupTest#solarArrayModelMatchesContract`, which reads the two-group textured census with raw AABB envelopes and observes one whole-model submission on ready and restored windows and zero parts on an unready window.
- **INV-CLR-32 [T][BEH]** `beacon.obj` (drawn on `textures/models/beacon.png`, `RenderBeacon.java:16,22,42`) carries exactly the three non-empty UV-textured groups `Base`, `OuterSpin`, `InnerSpin`: on a formed beacon with `canRender()` true (`RenderBeacon.java:30`) every ready pass draws all three groups whether the machine is enabled or disabled (`:43,49,55`), while the spin rings rotate about Y only on the `getMachineEnabled()` branches (`:47-48,53-54`), and nothing is drawn when `canRender()` is false (`:30-31`). Pinned by `V1PowerBeaconModelCaptureGroupTest#beaconModelMatchesContract`, which observes three-part draws in both enabled and disabled states, ring rotation records only while enabled, and a zero-part unready window.
- **INV-CLR-33 [T][BEH]** `electrolyser.obj` (drawn on `textures/models/electrolyser.png`, `RendererElectrolyser.java:24,27,46`) has non-empty UV-textured groups sampling palette swatches: a formed electrolyser with `canRender()` true draws the whole model via `renderAll()` (`RendererElectrolyser.java:35,47`) — one submission while idle — and adds one code-drawn lightning arc while `isRunning()` (four cross quads in a single `Tessellator.draw()` with 2D texturing disabled, `:51-94`) for two submissions, and draws nothing when `canRender()` is false (`:35-36`). Pinned by `V0ChemAModelCaptureGroupTest#electrolyserModelMatchesContract`, which observes the one-part idle and restored windows, the two-part body-and-arc running window and the zero-part unready window.
- **INV-CLR-34 [T][BEH]** `centrifuge.obj` (drawn on `textures/models/centrifuge.png`, `RenderCentrifuge.java:17,20,41`) carries exactly the two non-empty UV-textured groups `Hull` and `Cylinder`, both submitted on every ready pass of a formed centrifuge with `canRender()` true (`RenderCentrifuge.java:28,43,51`): the `Cylinder` rotation angle advances with world time only on the `hadPowerLastTick && isRunning()` branch (`:46-51`) and holds constant while idle, and nothing is drawn when `canRender()` is false (`:28-29`). Pinned by `V0ChemAModelCaptureGroupTest#centrifugeModelMatchesContract`, which observes two-part idle and running frames, the constant idle angle against the world-time-following running angle, and a zero-part unready window.
- **INV-CLR-35 [T][BEH]** `chemicalreactor.obj` (drawn on `textures/models/chemicalreactor.png`, `RendererChemicalReactor.java:19-20,40`) carries exactly the single non-empty UV-textured group `Hull`, drawn via `renderOnly("Hull")` as one submission on a formed chemical reactor with `canRender()` true — idle and running alike (`RendererChemicalReactor.java:29,41`) — and not drawn when `canRender()` is false (`:29-30`). Pinned by `V0ChemBModelCaptureGroupTest#chemicalReactorModelMatchesContract`, which observes the one-group census, one-part idle and running frames and a zero-part unready window.
- **INV-CLR-36 [T][BEH]** `crystalliser.obj` (drawn on `textures/models/crystalliser.png`, `RendererCrystallizer.java:22,27,50,116`) carries exactly the two non-empty UV-textured groups `Hull` and `Liquid`: on a formed crystalliser with `canRender()` true (`RendererCrystallizer.java:35`) the running branch draws `Hull` and a Y-scaled `Liquid` (`:46,51,99-108`) — two submissions, the `Liquid` Y scale following `20*progress` below progress 0.05 and `1.1 - progress*1.111` above — while the idle branch draws `Hull` only (`:117`), and nothing is drawn when `canRender()` is false (`:35-36`). Pinned by `V0ChemBModelCaptureGroupTest#crystalliserModelMatchesContract`, which observes the two-group census, one-part idle frames, two-part running frames with the Y-scale curve asserted at two progress bands and falling across them, and a zero-part unready window.
- **INV-CLR-37 [T][BEH]** `precisionassembler.obj` (drawn on `textures/models/precisionassembler.png`, `RendererPrecisionAssembler.java:22,34,76,130`) carries exactly the five non-empty UV-textured groups `Hull`, `Tray`, `ProcessA`, `ProcessB`, `ProcessC`: on a formed precision assembler with `canRender()` true (`RendererPrecisionAssembler.java:43`) the idle branch draws the whole model via `renderAll()` (`:131`) as one submission and the running branch draws all five groups via five `renderPart` calls (`Hull`, `Tray` and one branch of each `ProcessA`/`ProcessB`/`ProcessC` pair at `:77,80,92/95,107/110,124/126`) as five submissions, and nothing is drawn when `canRender()` is false (`:43-44`). Pinned by `V1V2FocalModelCaptureGroupTest#precisionAssemblerModelMatchesContract`, which observes the five-group census, one-part idle and restored windows, five-part running windows across the process poses and a zero-part unready window.
- **INV-CLR-38 [T][BEH]** `blackholegenerator.obj` (drawn on `textures/models/blackholegenerator.png`, `RenderBlackHoleGenerator.java:22,25,46`) has non-empty UV-textured groups sampling palette swatches, drawn whole via `renderAll()` as one submission on a formed black hole generator with `canRender()` true (`RenderBlackHoleGenerator.java:33,48`) and not drawn when `canRender()` is false (`:33-34`); while `isProducingPower()` the renderer adds two code-drawn glow cubes, each its own `Tessellator.draw()` (`:50-79`) [V — the producing glow is code-read, not part of the pinned counts]. Pinned by `V1V2FocalModelCaptureGroupTest#blackHoleGeneratorModelMatchesContract`, which observes one-part ready and restored windows and a zero-part unready window.
- **INV-CLR-39 [T][BEH]** `spaceelevator.obj` is shared by two renderers: `RendererSpaceElevator` draws it on `textures/models/spaceelevator.png` (`RendererSpaceElevator.java:22,28,63`) as `Anchor` always and `Tether` on the `isTetherConnected()` branch (`:64-66`) on a formed space elevator with `canRender()` true and nothing when `canRender()` is false (`:40-41`), while `RenderElevatorCapsule` draws groups `Capsule` always and `Door` when `entity.isInMotion()` from the same model on `textures/models/spaceElevatorCapsule.png` (`RenderElevatorCapsule.java:15,17,48-52`); all four groups `Anchor`, `Tether`, `Capsule`, `Door` exist non-empty and UV-textured with per-group face counts matching the exported mesh. The `Tether` draw on a linked elevator, the beads/laser column below a planet-side anchor (`RendererSpaceElevator.java:70-117`) and the palette-swatch colour match across both bound PNGs are code-read [V]. Pinned by `SpaceElevatorModelCaptureGroupTest#spaceElevatorModelMatchesContract`, which observes the four-group textured census with exact face counts, a one-part ready draw on an unlinked elevator (its tether therefore draws nothing), a zero-part unready window, a still capsule drawing no `Door` and a moving capsule drawing it.
- **INV-CLR-40 [T][BEH]** `railgun.obj` (drawn on `textures/models/railgun.png`, `RendererRailgun.java:17,20,44`) carries exactly the two non-empty UV-textured groups `Base` and `Barrel`: on a formed railgun with `canRender()` true (`RendererRailgun.java:32`) the non-recoil branch draws them via `renderAll()` (`:54`) as one submission, while within 20 ticks of a live fire the recoil branch draws `Base` and a Y-offset `Barrel` (`:47-51`) as two submissions, and nothing is drawn when `canRender()` is false (`:32-33`); the `Barrel` Y-offset curve is code-read [V]. Pinned by `RailgunModelCaptureGroupTest#railgunModelMatchesContract`, which observes the two-group textured census, a one-part idle window, a two-part armed window inside the live recoil window with the client recoil stamp observed to advance, and a zero-part unready window.
- **INV-CLR-41 [T][BEH]** `orbitallaserdrill.obj` (drawn on `textures/models/orbitallaserdrill.png`, `RenderOrbitalLaserDrill.java:22,25,49`) has non-empty UV-textured groups sampling palette swatches — every face a single flat swatch point, no untextured or non-triangular group — with the focal emitter group centred on and radially clearing the code-drawn beam's exit column, drawn whole via `renderAll()` as one submission on a formed orbital laser drill with `canRender()` true (`RenderOrbitalLaserDrill.java:37,48-50`) and not drawn when `canRender()` is false (`:37-38`). Pinned by `OrbitalLaserDrillModelCaptureGroupTest#orbitalLaserDrillModelMatchesContract`, which observes the three-group flat-swatch census, the emitter centre and radial-clearance geometry, one-part ready and restored windows and a zero-part unready window.
- **INV-CLR-42 [T][BEH]** `astrobodydataprocessor.obj` (drawn on `textures/models/astrobodydataprocessor.png`, `RenderAstrobodyDataProcessor.java:17,20,40`) has non-empty UV-textured groups sampling palette swatches — the authored semantic group set with per-group face counts and total matching the exported mesh — drawn whole via `renderAll()` as one submission on a formed planet analyser (`TileAstrobodyDataProcessor`) with `canRender()` true (`RenderAstrobodyDataProcessor.java:28,42`) and not drawn when `canRender()` is false (`:28-29`). Pinned by `AstrobodyDataProcessorModelCaptureGroupTest#astrobodyDataProcessorModelMatchesContract`, which observes the whole-group-set census, one-part ready and restored windows, a zero-part unready window and the port crosshair reaching the controller block before formation.
- **INV-CLR-43 [T][BEH]** `precisionlaseretcher.obj` (drawn on `textures/models/precisionlaseretcher.png`, `RendererPrecisionLaserEtcher.java:16,19,44,75`) carries exactly the three non-empty UV-textured groups `Hull`, `Mount`, `Laser`: on a formed precision laser etcher with `canRender()` true (`RendererPrecisionLaserEtcher.java:28`) the idle branch draws the whole model via `renderAll()` (`:76`) as one submission and the running branch draws all three groups via `renderPart` (`:45,59,69`) as three submissions, and nothing is drawn when `canRender()` is false (`:28-29`); the `Mount`/`Laser` progress translations (`:48-57,62-68`) are code-read [V]. Pinned by `V2EtcherGravityModelCaptureGroupTest#precisionLaserEtcherModelMatchesContract`, which observes the three-group textured census, one-part idle and restored windows, three-part running windows and a zero-part unready window.
- **INV-CLR-44 [T][BEH]** `areagravitycontroller.obj` (drawn on `textures/models/areagravitycontroller.png` for `Hull`/`Arm`, `RenderAreaGravityController.java:18,21,41`) carries exactly the three non-empty groups `Hull`, `Blur`, `Arm` (`Hull` and `Arm` UV-textured sampling palette swatches; `Blur` carries texture coordinates but is drawn with 2D texturing disabled, `RenderAreaGravityController.java:48`): on a formed area gravity controller with `canRender()` true (`:29`) each ready pass draws `Hull` once, four `Blur` shells (`:56-62`) and five `Arm` instances (`:74-78`) — ten submissions, powered or idle alike — and draws nothing when `canRender()` is false (`:29-30`); the per-shell scaling and the 72° `Arm` spacing are code-read [V]. Pinned by `V2EtcherGravityModelCaptureGroupTest#areaGravityControllerModelMatchesContract`, which observes the three-group census with `Hull`/`Arm` textured, ten-part ready windows both idle and powered, and a zero-part unready window.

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

`AssetBindingsContractTest` (`testUnit`, plain JVM reading resource files and Java source, no client
boot) checks every literal `new ResourceLocation` `.obj` path and every literal `renderOnly`/`renderPart`
group argument against the groups of its single bound `.obj` (`INV-BCMP-11`, `backward-compat.md`;
`test/contract/AssetBindingsCheck.java:807-852`), and checks static model JSON `parent`/texture/override
and blockstate `model` bindings plus explicit-domain Java texture literals (`INV-CLR-46`,
`proxy-lifecycle.md`; `test/contract/AssetBindingsCheck.java:357-436,506-543,860-878`). Those are format
and binding pins only. They do not pin `INV-CLR-29` through `INV-CLR-44`, whose `[T][BEH]` capture pins
above remain with their existing `testClient` capture methods; those capture methods are not disabled
and run when a client capture pass is requested rather than on every model or texture edit.

For the motor models and blockstates drawn by `RendererBrokenPart`, `AssetBindingsContractTest`
(`testUnit`) pins `INV-CLR-46` and `INV-CLR-47` — variant `model` resolution to
`models/block/models/<name>.obj`, strict variant JSON including `custom` object form, and `.obj`
`mtllib` plus `map_Kd` resolution to the packaged `textures/models/<name>.png` swatches
(`proxy-lifecycle.md`); `WavefrontParserContractTest#everyPackagedObjLoadsWithItsGroupsAndConsistentFormats`
(`testUnit`, `INV-BCMP-10`, `backward-compat.md`) pins that each packaged `.obj` loads in
`WavefrontObject` with group names, face counts and `drawMode`/`glDrawingMode` consistent with its
UV-carrying faces (`POSITION_TEX_NORMAL` here). These unit checks execute neither
`RendererBrokenPart.render` nor `wearBrightness` GL colour changes nor a baked `OBJModel` draw; wear
darkening, swatch appearance and inventory orientation are judged in game.
