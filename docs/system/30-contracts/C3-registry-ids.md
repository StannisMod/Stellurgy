---
id: C3-registry-ids
covers: [blocks, items, multiblock-machines, infrastructure-tiles, space-stations, atmosphere-oxygen, rocket-entity, rocket-assembly, dimension-planets, world-gen, api-public, misc-oddities]
confidence: high
---

# C3 — Registry names

The registry ids the mod mints. **The exhaustive list of ids is computed from the live tree by
`docs/system/tools/check-coverage.py` and is not copied here**: a hand-kept table of ~250 ids is an
inventory that decays in one direction (the source gains a member and nothing goes red). This contract
keeps what the source cannot say — where ids are minted, the naming rules, and the hazards.

**Where ids are minted.** Almost every id is minted in `Stellurgy.java` (subsystem `misc-oddities`): entities
via `EntityNetworkIds.register` (`Stellurgy.java:649-668`), tile entities via
`GameRegistry.registerTileEntity` in `preInit`, items in `registerItems`, blocks and fluid blocks in
`registerBlocks`. The one other minting site is the vendored AFFS line: its blocks, items and tile ids
are registered in `affs/AdvancedForceFieldSystem#initContent` under the explicit `affs:` namespace
(`new ResourceLocation(MODID, …)`), outside the active mod container and its auto-namespacing rule
below. The block / item / biome classes are owned by their
behavioural subsystem (blocks → `blocks`, items → `items`, …); the **id string** and its namespace are
owned here.

**Namespace rule [V].** No `setRegistryName(String)` / `setUnlocalizedName` call carries an explicit
modid; ids are auto-namespaced to `stellurgy:` by the active mod container during the `RegistryEvent`.
The only explicitly-namespaced id is the enchantment `stellurgy:spacebreathing`
(`Stellurgy.java:829`). So **no id is missing its namespace at runtime** — but several
`setUnlocalizedName("stellurgy:…")` calls bake the modid into the *translation key* instead, a C7 lang
oddity, not a C3 defect.

**Registry paths are lowercased by Forge** [V]: the item registered as `carbonDust`
(`Stellurgy.java:947`) is stored as `stellurgy:carbondust` (a server test asserting the camelCase form
failed) — `ResourceLocation` lowercases both domain and path, so `dataUnit` and `memoryCrystal`
(`Stellurgy.java:933-934`) are stored as `stellurgy:dataunit` and `stellurgy:memorycrystal`. It is
also registered in the ore dictionary as `dustCarbon` (`:950`) — an un-namespaced
registry joined ON PURPOSE so tech-mod carbon and ours unify.

**Fluid ids.** The fluid-block registry names (`oxygenFluid`, `hydrogenFluid`, `nitrogenFluid`,
`carbonDioxideFluid`, `hydrazine`, `enrichedLavaFluid`) are separate from the underlying `Fluid` ids
(`oxygen`, `hydrogen`, `nitrogen`, `carbon_dioxide`, `hydrazine`, `enrichedLava`). All suppress their
auto-ItemBlock. `carbon_dioxide` is snake_case on purpose: it is GregTechCEu's own material-fluid
registry name (`gregtechId("carbon_dioxide")`, `.gas()`; `prefixedRegistryName` returns the bare name for
a material's primary key), so the two mods unify into ONE `Fluid` by name, the way `oxygen` does.
Renaming it breaks that unify silently.

**Owner column of the checker's output** = the subsystem whose runtime object the id denotes; the
registration site is uniformly `misc-oddities`.

## Naming rules

The radiation-shield role belongs to the existing native aluminium sheet
(`libvulpes:productsheet`, material metadata), not a standalone registry item.
`stellurgy:satelliteshield` is no longer registered. The existing dosimeter remains
`stellurgy:satelliteprimaryfunction` metadata 7; its new manufacturing recipe does
not introduce another item id. SHIELD is assigned through satellite part properties.

- **Tile-entity ids carry a prefix, and the prefix is not uniform:** `Stellurgy…` for the older set and
  `AR…` for the rest; a tile id is the string in `registerTileEntity`, written as the tile's NBT `"id"`
  into every saved chunk and into packed rockets and stations (`StorageChunk`). A mismatch drops the
  tile silently on load: the block survives, its state does not. The wireless transceiver's tile id is
  `StellurgyTransciever` and its block registry name `wirelessTransciever` (`Stellurgy.java:760`,
  `:1263`) — both spelt `Transciever`; a rename is a save break that must also reach every packed
  `StorageChunk`.
- **Item id ≠ block id for the same object is intentional in places** (R3, R4).
- **Entity ids** are the `ResourceLocation` path passed to `EntityNetworkIds.register`; the legacy
  name string of the hover-craft entity is `hovercraft` (R9).
- A gun's PARTS carry no tile entity: the contribution is asked of the block, so a hundred-block gun adds
  a hundred registry entries of nothing and no tick load (`weapons` INV-GUN-04). The armour family
  (mirror plating by metal, reactive plate / block) is one registry entry per tier — the tiers differ by
  one number each, and a pack retunes a tier by naming it.

## Collisions & risks

- **R1 — config-gated ids drop out when the flag is off [V].** `biomeChanger` / `weatherController`
  items (gated on `enableTerraforming`, `Stellurgy.java:934`), `terraformer` (`enableTerraforming`,
  `:1291`), `spaceLaser` (`enableLaserDrill`,
  `:1295`) and `orbitalRegistry` (`enableOrbitalRegistry`, `:1349`) are registered only when their flag
  is on. With the flag off the id is never registered and any world with that block / item placed loses
  it (no remapper — R6). Reversible only by re-enabling the flag. **Not safely disableable.**
- **R2 — `hydrazine` string reused across two registries [V].** Registered as a `Fluid` and as the
  fluid-block registry id (`Stellurgy#registerBlocks`). Different Forge registries and
  the block suppresses its ItemBlock, so no hard collision — but the shared literal is a rename hazard.
  LOW.
- **R3 — item id ≠ block id for the same object (intentional) [V].** `lens` (item) vs `blockLens`
  (block); `sawBladeIron` (item) vs `sawBlade` (block); `smallAirlockDoor` (item) vs `airlock_door`
  (block). Recipes / JEI / pick-block must use the correct per-registry id. LOW.
- **R4 — `quartzcrucible` block has no matching ItemBlock; the item id is `iquartzcrucible` [V].** The
  block is registered with a suppressed ItemBlock (`Stellurgy.java:1252`, `null, false`) and a
  *separate* item is minted under `iquartzcrucible` (`:942`). Pick-block and any recipe referencing the
  crucible **item** must use `stellurgy:iquartzcrucible`, not the block id. MED.
- **R5 — `orbitalRegistry` in two registries [V].** Block id and TileEntity id share the string
  (`Stellurgy.java:766`, `:1350`). Separate registries; intentional (a block sharing its TE id). LOW.
- **R6 — no remap handler for any Stellurgy id [V].** The tree has exactly one
  `RegistryEvent.MissingMappings` handler, libVulpes' item remap of `libvulpes:productcrystal`
  (`libvulpes/LibVulpes.java:285`). Any Stellurgy id that is renamed, or that R1 disables, is silently
  dropped from old saves rather than remapped; `MissingMappings` does not cover `TileEntity.REGISTRY`
  either. The `backward-compat` subsystem does **not** cover this. MED.
- **R7 — string-form ids are easy to miss [V].** The tile-entity ids (`registerTileEntity(Class,
  "name")`), the `Fluid` ids and the enchant id `spacebreathing` are not `setRegistryName` calls; a scan
  for registry names alone misses them, and they are contract-relevant for save compatibility.
- **R8 — registry id vs unlocalized-name skew [V].** Several blocks carry an unlocalized name that
  differs from their registry id: engine `rocket` → `rocketmotor`, `chemreactor` → `chemicalReactor`
  (`Stellurgy.java:1017`), `scrubber` → `oxygenScrubber` (`:1146`), `atmosphereDetector` →
  `oxygenDetection` (`:1160`), `stationmonitor` → `warpMonitor` (`:1139`), `satelliteMonitor` →
  `satelliteControlCenter` (`:1133`), `pad` → `launchpad`, `dockingPad` → `landingPad` (`:1048`). The
  registry id is the save contract, so the skew breaks no save by itself. LOW.
- **R9 — `StellurgyHoverCraft` entity id is inconsistent with its siblings [V].** `Stellurgy`+PascalCase
  path with a divergent legacy name string `hovercraft` (`Stellurgy.java:670`), while `mountDummy` /
  `rocket` / `laserNode` / `deployedRocket` use camelCase without the prefix. Cosmetic. LOW.
- **R10 — `hullTransponder` is registered with no recipe, on purpose [V].** The block
  (`Stellurgy.java:1328`) and its tile id `StellurgyHullTransponder` (`:766-767`) exist; a survival player
  cannot craft it until its price is set (maintainer, 2026-10-07: *«Да, рецепта пока не будет»* — no
  recipe for now). Creative and commands reach it. Not a defect: an id with no recipe is a decision.

## Physical driver registrations

`stellurgy:crewmember` is the real crew entity, registered through `EntityNetworkIds` in the shared
entity packet-id space. Its entry is appended after the existing physics-engine entries; none of
the previous ids are renumbered. `stellurgy:shipaicore` is the AI multiblock controller block and
its tile mapping. The block holder is written during `Stellurgy.registerBlocks`; every world owns
its own tile and energy state. These registrations add no recipes or natural-spawn rule.

The containment line lands in both namespaces: `stellurgy:plasmatorchmotor` and
`stellurgy:plasmachamber` (blocks, `Stellurgy.java:1365-1366`) with the string-form tile ids
`ARplasmaTorchPart` / `ARplasmaChamber` (`:673-674` — R7's easy-to-miss form), and
`affs:containment_unit` (block and tile, `AdvancedForceFieldSystem.java:155,196`) — the first
craftable `affs:` block. Their mechanics are C32's.

## Comparator instrument registrations

The differential comparator mints four block ids and one string-form tile-entity id. None is gated by
a config flag (no R1 dropout). Unprefixed `setRegistryName` literals are prefixed by
`GameData.checkPrefix` with the active mod's id `stellurgy` and lowercased by `ResourceLocation`:

- Blocks (`LibVulpesBlocks.registerBlock(...setRegistryName(...))`, `Stellurgy.java:1407-1410`, holders
  `StellurgyBlocks.java:18-25`): literal `"comparatorcontroller"` → `stellurgy:comparatorcontroller`
  (`BlockComparatorController`, TE `TileComparatorController`); `"comparatorarm"` →
  `stellurgy:comparatorarm`; `"comparatorisolation"` → `stellurgy:comparatorisolation`;
  `"comparatorrange"` → `stellurgy:comparatorrange` (the last three plain `Block`s, each with its own
  `ItemBlock` via `LibVulpesBlocks.registerBlock`). Their unlocalized names are camelCase
  (`comparatorController`, `comparatorArm`, `comparatorIsolation`, `comparatorRange`,
  `Stellurgy.java:1160-1163`) — an R8 unlocalized-name vs registry-id skew, and their blockstate JSONs
  live under `assets/stellurgy/blockstates/` under the lowercase registry path names.
- Tile entity: `GameRegistry.registerTileEntity(TileComparatorController.class,
  "StellurgyComparatorController")` (`Stellurgy.java:709`) — R7 string-form tile id in the
  `Stellurgy…` prefix group; a rename drops tile state on load (R6, no remap handler).

Ids the comparator *consumes* but does not mint (owned by their own registries/mods, named here so
builds and recipes address them unambiguously): beam `libvulpes:structuremachine`; item ports
`libvulpes:hatch` (metadata `0` input hatch, `1` output hatch); measurement carriers
`stellurgy:dataunit` and `stellurgy:memorycrystal` (see the lowercase rule above — camelCase
`dataUnit`/`memoryCrystal` registry strings never match a case-sensitive lookup of the runtime id).
