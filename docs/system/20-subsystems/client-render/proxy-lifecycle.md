---
id: client-render/proxy-lifecycle
parent: client-render
files: [client/ClientProxy.java, client/ModelLoader.java, client/SoundRocketEngine.java, client/model/ModelRocket.java, client/gui/ModuleSelectableAtmosphereButton.java]
sloc: ~1660
contracts: [C4, C5, C7]
confidence: high
---

## Purpose

`ServerView.adoptLoginDimension` applies the server's post-restoration login world to the Forge
dispatcher of that view's connection, before a client player exists (`client/ServerView.java:86-96`).
The pre-spawn slot sync carries the selection; no client-global or cross-connection dimension cache
is introduced. See space INV-SPC-26 and C2's PacketSlotDimSync wire contract.

`ClientProxy` is the client-side implementation of `CommonProxy`: it is the single place
that binds every TESR / entity renderer, registers item & fluid models, wires colorizers,
and services the proxy verbs the common code calls to spawn particles, sounds, and status
messages. This cluster also holds the small client helpers it leans on.

Physical crew rendering is registered by this proxy (`ClientProxy.java:117`) and implemented by
`RenderCrewMember`: a player-shaped biped with the UUID's native default skin and ordinary armour
and held-item layers `[V]`. The body and renderer belong to MECH-DRV-01 in
[Ship drivers](../ship-drivers.md); no player identity or downloaded skin is required.

## Key types

| class | role |
|-------|------|
| `ClientProxy` | client `CommonProxy` impl; renderer/model registration + particle/sound/UI proxy verbs |
| `SoundRocketEngine` | `MovingSound` tracking one `EntityRocket`; volume = engine power, pitch from motionY |
| `ModelRocket` | `IModel` wrapper baking the `stellurgy:rocket.obj` motor model |
| `ModelLoader` | custom `ICustomModelLoader` for `*rocketmotor*` models — **registration not found** |
| `ModuleSelectableAtmosphereButton` | libVulpes GUI button module for the atmosphere detector |

## Mechanics

**Connection-owned dimensions.** `PacketSlotDimSync#executeClient` records the slot dimension
registrations it creates in the current `ServerView`. `ClientProxy#release` withdraws those
registrations when leaving a remote server, as well as that view's planet registrations. It leaves
integrated-server registrations to their server owner. Dropping only the view would leave Forge
able to instantiate the remote server's slot providers during the next local world's startup,
before that world's space subsystem exists.

**MECH-CLR-01 — TESR & entity-renderer registration.** `registerRenderers()` (called from
`preinit`) binds ~25 `TileEntitySpecialRenderer`s via `ClientRegistry.bindTileEntitySpecialRenderer`
and 8 entity renderers via `RenderingRegistry.registerEntityRenderingHandler`. Trigger: FML
client `preinit`. Effect: each tile/entity class gets its Stellurgy renderer. `ClientProxy.java:106-148`,
`:267-272`. Three bindings are commented out (drill TESR, orbital-laser-drill TESR variant).

**MECH-CLR-02 — Item / block / fluid model registration.** `preInitBlocks` + `preInitItems`
map each item meta to a `ModelResourceLocation` via Forge `ModelLoader.setCustomModelResourceLocation`;
fluids get a `FluidStateMapper` + `FluidItemMeshDefinition` so every fluid block/item resolves to
`stellurgy:fluid#<fluidName>`. `ClientProxy.java:155-261`. Contract C7 (asset names).

**MECH-CLR-03 — Colorizer registration.** `init()` registers `CrystalColorizer` as block+item
colour handler for `blockCrystal`, and an inline `IItemColor` giving the four space-suit armour
pieces their dyed-leather tint (tintIndex 0). `ClientProxy.java:150-165`.

**MECH-CLR-04 — Particle spawning proxy verbs.** `spawnParticle(name,…)` switch-dispatches a
string to a concrete `EntityFX` (`rocketFlame`, `smallRocketFlame`, `rocketSmoke[Inverse]`, `arc`,
`smallLazer`, `errorBox`, `gravityEffect`; default → vanilla `EnumParticleTypes`). `spawnDynamicRocketSmoke/Flame`
build multi-engine `TrailFx`/`RocketFx`; `spawnLaser` emits a laser + heat + 4 sparks. All add to
`Minecraft.effectRenderer`. `ClientProxy.java:363-443`. Balance counts/scales `tunable`.

**MECH-CLR-05 — Engine sound.** `SoundRocketEngine` is a looping `MovingSound` constructed by
`EntityRocket` (reverse dep) and handed to `LibVulpes.proxy.playSound`. Each tick `update()` sets
`volume = rocket.getEnginePower()` and derives pitch from `motionY` (orbit vs atmosphere branches);
self-terminates (`donePlaying=true`) when the rocket is dead / world mismatched. `SoundRocketEngine.java:19-45`.

**MECH-CLR-06** — retired.

**MECH-CLR-07 — misc proxy verbs.** HUD layout is not a proxy verb (no `loadUILayout`, no `Client`-category ints): the suit, oxygen, hydrogen and atmosphere
panels are placed by `client/HudLayout`, a pure function of the screen size each frame is drawn at
`[V]` (`HudLayout.java:26-56`). Verbs: `displayMessage` (overlay), `sendClientStatusMessage`
(action-bar `TextComponentTranslation`), `fireFogBurst`, `changeClientPlayerWorld`,
`calculateCelestialAngleSpaceStation`, `getWorldTimeUniversal`, scroll-pan factories. `ClientProxy.java:445-581`.

## State & persistence

- No config and no NBT owned by this subsystem. (There are no `Client`-category HUD layout ints; an old config file may keep the keys, and nothing reads them.)
- **Config reads** (C4): `oxygenVentSize` (tooltip arg, via `TooltipInjector`), no others here.
- No model cache on the proxy: there is no `ClientProxy.getModel` and no static map;
  the one renderer that loaded broken-part models keeps them as its own instance field
  (`RendererBrokenPart.models`), loaded in its constructor — one per `IBrokenPartBlock` in the block
  registry — which is why `ClientProxy.init` binds that TESR and not `registerRenderers` (pre-init,
  before the blocks exist). The same init block binds the renderer a second time, by the torch
  tile's own class: the dispatch keys on the exact class and `TilePlasmaTorchPart` — the motor's
  shape plus the chamber's memory — is a subclass, so without its own entry the torch's motor shape
  would not render.

## Integration seams

- **Events (C5)**: `@Mod.EventBusSubscriber(Side.CLIENT)`; `@SubscribeEvent modelBakeEvent`;
  `registerEventHandlers` registers `RocketEventHandler`, `DelayedParticleRenderingEventHandler`,
  `RenderComponents`, `ModuleContainerPan`, and (if JEI loaded) `JeiClientTickHandler`.
  `ClientProxy.java:314-336`.
- **Test hook**: `bootstrapTestClientBridge` reflectively starts the test-framework client
  bridge iff `-Dforge.test.client=true`; inert (and CNF-safe) in production. `ClientProxy.java:274-297`.

## Invariants

- **INV-CLR-03** — retired.
- **INV-CLR-04** — retired.
- **INV-CLR-05 [T][BEH]** `SoundRocketEngine` stops itself when its rocket dies or belongs to a world
  other than the client's current one. A missing rocket or client world also finishes the sound and
  makes its effective volume zero; a live rocket in the current world keeps its sound active.
  `SoundRocketEngine#update`. Pinned by
  `RocketPresentationClientGroupTest#aRocketEngineSoundStopsWhenItsRocketIsGone` and
  `#aRocketEngineSoundCannotSurviveLeavingItsClientWorld`, including a real disconnect and reconnect.
  These mechanics tests observe the sound's public completion and volume after its native update;
  they do not judge audibility or the audio mixer's output.
- **INV-CLR-06** — retired.
- **INV-CLR-45 [T][SYS]** Item model binding coverage on holder items and literal model targets. Every
  `StellurgyItems` field registered by `setRegistryName(...)` in `Stellurgy.registerItems`
  (`Stellurgy.java:842,919-973`) and every `LibVulpesItems` field passed to `LibVulpesBlocks.registerItem`
  in `LibVulpes.registerItems` (`libvulpes/LibVulpes.java:164-170`) is named in the first argument of a
  `ModelLoader.setCustomModelResourceLocation` or `ModelLoader.setCustomMeshDefinition` call across
  production Java source (`ClientProxy.java:181-260`, `libvulpes/client/ClientProxy.java:55-58`): Forge's
  item mesher maps only the model locations and mesh definitions handed to it and answers its missing
  model for an unmapped item even when a `models/item` JSON exists. Every literal
  `new ModelResourceLocation("<path>")` inside `setCustomModelResourceLocation` also resolves after
  `#variant` stripping and lowercasing to an exact-case packaged `models/item/<path>.json`
  (`test/contract/AssetBindingsCheck.java:881-964`). The holder-binding corpus check passes an empty debt
  map to `applyDebt` (`test/unit/AssetBindingsContractTest.java:94`), so every registered holder field
  must be bound; `applyDebt` refuses unlisted violations and clean-listed or blank-reason debt entries
  (`test/contract/AssetBindingsCheck.java:453-478,923-934`), pinned by synthetic ratchet checks
  (`test/unit/AssetBindingsContractTest.java:133-149`).
  REGIONS: `clean bound items`, `unbound registered item`, `missing or case-mismatched model file`, `debt ratchet`.
  FOR: maintainer ruling 2026-12-25 «принимаю» on the Part B proposal block whose header he quoted verbatim, covering the static item-binding and model-binding cross-checkers, and maintainer ruling 2026-12-24 «при правках моделей и прочих ресурсов НЕ требуется запускать клиентские тесты, достаточно чекера корректности формата» (gloss: resource deltas are verified by static format and binding checkers, never by client or server boots).
  Pinned by `unit/AssetBindingsContractTest#registeredHolderItemsHaveModelBindings`
  and `unit/AssetBindingsContractTest#itemModelBindingCheckerRefusesUnboundAndBadPaths`.
- **INV-CLR-46 [T][SYS]** Model JSON, blockstate and texture format/binding law. Every repo model JSON
  under `src/main/resources/assets/*/models/` is one strict JSON object with no trailing content, its
  non-`builtin/` `parent` resolves by lowercased `ResourceLocation` rules (default domain `minecraft`)
  through an acyclic chain of packaged model JSONs, every direct non-`#` `textures` value resolves to
  a packaged `textures/<path>.png`, every face/particle `#key` texture reference resolves under
  `ModelBlock`'s `missingno` semantics to either `missingno` (an allowed template placeholder, not a
  file) or a packaged `.png`, and every `overrides[].model` resolves to a packaged model JSON
  (`test/contract/AssetBindingsCheck.java:119-143,357-436`). Every `blockstates/*.json` under
  `src/main/resources/assets/` is one strict JSON object and its `model` strings (outside `textures`
  maps) resolve under Forge's `block/` + `models/` path rule to a packaged block model JSON, a `.obj`
  in an `OBJLoader.addDomain` domain, or `forge:fluid` (`test/contract/AssetBindingsCheck.java:480-543`);
  blockstate variant keys and resolved variant texture sprites, including OBJ material replacements,
  are judged under `INV-CLR-47`. Explicit-domain
  `domain:textures/...` `.png`/`.jpg` string literals in Java source resolve to exact-case packaged
  files (`test/contract/AssetBindingsCheck.java:860-878`). Asset lookups compare lowercased
  `ResourceLocation` paths against exact-case packaged relative paths, so a case-mismatched filename
  fails as a jar lookup fails. Nonconforming model files sit only in a reasoned debt map while blockstates
  and Java texture literals pass empty debt maps (`test/unit/AssetBindingsContractTest.java:235,256-257,263-264`);
  `applyDebt` refuses new violations, clean listed entries and stale entries
  (`test/contract/AssetBindingsCheck.java:453-478`). This pins format and binding existence only,
  never visual appearance. REGIONS: `clean corpus`, `bad model parent or texture`, `bad blockstate model`, `case mismatch`, `debt ratchet`.
  FOR: maintainer ruling 2026-12-25 «принимаю» on the Part B proposal block whose header he quoted verbatim, covering static model, texture and blockstate format/binding checkers, and maintainer ruling 2026-12-24 «при правках моделей и прочих ресурсов НЕ требуется запускать клиентские тесты, достаточно чекера корректности формата» (gloss: resource deltas are verified by static format and binding checkers, never by client or server boots).
  Pinned by `unit/AssetBindingsContractTest#packagedModelsBlockstatesAndTexturesBind` and
  `unit/AssetBindingsContractTest#modelAndBlockstateCheckerRefusesPlantedDefects`.
- **INV-CLR-47 [T][SYS]** Blockstate variant expansion, variant texture sprite and required-variant law.
  Every blockstate JSON under `src/main/resources/assets/` and
  `valkyrienskies/src/main/resources/assets/` is one strict JSON object and expands into its Forge
  `mapVariants` table without format errors (`test/contract/AssetBindingsCheck.java:1185-1203,1579-1747`).
  In a Forge-1 file (`forge_marker` 1) `defaults` syncs into every variant; an array value lists
  fully-defined variants (`[{}]` inherits `defaults` and an empty array `[]` is refused); an object
  value whose first inner value is a JSON object is a condensed `property -> value -> variant` map
  expanding to sorted, comma-joined `property=value` keys (nesting `down: [{}]` directly under a
  top-level property name instead of `facing=down` produces one literal key `facing` and no `facing=...`
  keys); an empty object `{}` in a `variants` value is refused because Forge's deserializer reads its
  first entry unconditionally; a variant with no `model` after `defaults` sync (and no submodel parts)
  is refused (`test/contract/AssetBindingsCheck.java:1204-1212,1469-1675`). Vanilla-format files expand
  `variants` entries and refuse a file with neither `variants` entries nor non-empty `multipart`
  (`test/contract/AssetBindingsCheck.java:1706-1746`). Each non-fluid variant `model` resolves to a
  packaged `models/.../*.json` (or `.obj` below) after Forge's `block/` prefix; for a JSON model the
  variant `textures` overrides merge over the model's own `textures`, and every non-`#` texture entry
  key set by the variant names an exact-case packaged `textures/<path>.png`; a `forge:fluid` model takes
  its textures from the `Fluid` and is exempt (`test/contract/AssetBindingsCheck.java:1213-1223,1228-1283`).
  Forge-1 variant `textures` values starting with `#` must resolve one hop inside the synced variant
  `textures` map (`test/contract/AssetBindingsCheck.java:1683-1698`). For a `.obj` child model its domain
  is in `OBJLoader.addDomain` (literal `addDomain("...")` domains plus `valkyrienskies` from
  `ValkyrienSkiesMod.MOD_ID`, `valkyrienskies/src/main/java/org/valkyrienskies/mod/proxy/ClientProxy.java:36`),
  the `.obj` and its `mtllib` `.mtl` exist and parse, and every non-white material texture after Forge's
  `makeLibWithReplacements` semantics — replaced only by a matching `#<material>` or `#<map_Kd path>`
  (the `map_Kd` path without its `.png` suffix) key, never by an unrelated key — names an exact-case
  packaged `.png`
  (`test/contract/AssetBindingsCheck.java:1225-1227,1749-1885`). Required variant keys derived from code
  bindings exist in the expanded table of a non-multipart blockstate
  (`test/contract/AssetBindingsCheck.java:1295-1319`): every `registerFluidModel` target's
  `ModelResourceLocation` variant (`stellurgy:fluid#<fluid name lowercased>` resolved from
  `StellurgyBlocks` assignment → `StellurgyFluids` field → `new Fluid("<name>", ...)` constructor,
  `test/contract/AssetBindingsCheck.java:1329-1382`) and the six `BlockHeatRadiator` `facing=...` states
  plus `inventory` (`FACING` is its only blockstate property,
  `src/main/java/dev/stannismod/stellurgy/block/BlockHeatRadiator.java:28,43-45`). Corpus checks pass
  empty debt maps (`test/contract/AssetBindingsCheck.java:453-478`). Visual appearance is outside this law.
  REGIONS: `clean variant corpus`, `variant format and model resolution`, `variant texture sprites`, `required state variants`.
  FOR: maintainer ruling 2026-12-24 «при правках моделей и прочих ресурсов НЕ требуется запускать клиентские тесты, достаточно чекера корректности формата» (gloss: model and resource edits are verified by format and binding checkers without client or server boots).
  Pinned by `unit/AssetBindingsContractTest#blockstateVariantsAndTexturesBind` and
  `unit/AssetBindingsContractTest#blockstateVariantCheckerRefusesPlantedDefects`.

## Failure modes & edge cases

- `modelBakeEvent` builds a `ModelRocket customModel` but re-inserts the **original** baked model,
  discarding the custom one → the intended rocket-model override is a silent no-op.
- `fireFogBurst` / `getWorldTimeUniversal` reference `Minecraft…world` before it exists on the
  title screen; guarded by try/catch.

- **modelBakeEvent no-op**: `ClientProxy.java:315-320` constructs `new ModelRocket()` then
  `putObject(ModelRocket.resource, bakedModel)` (the original), so `customModel` is dead and the
  override never applies.
- **`ModelLoader` never registered**: no `ModelLoaderRegistry.registerLoader(new ModelLoader())`
  anywhere in `src/main` → the custom `*rocketmotor*` loader is unreachable dead code.
  `ModelLoader.java:12`.

## Test coverage

- `INV-CLR-45`, `INV-CLR-46`, `INV-CLR-47` → `unit/AssetBindingsContractTest` (`testUnit`, plain JVM reading source
  and resource files from disk; no client boot).
- Runtime `ClientProxy` verbs have no unit test: the test-client bridge (`bootstrapTestClientBridge`)
  is what lets the harness drive a real client, and proxy behaviour is exercised indirectly by
  `FreeFlightModeTest`.
