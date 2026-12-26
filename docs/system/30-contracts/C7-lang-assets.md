---
id: C7-lang-assets
covers: [en_us.lang, ru_ru.lang, pack.mcmeta, client-render, items, blocks, infrastructure-tiles, atmosphere-oxygen, integration-jei, integration-probe-waila, rocket-entity, misc-oddities]
confidence: high
---

# C7 — Lang / asset keys

The Stellurgy translation contract lives in `src/main/resources/assets/stellurgy/lang/`, with
companion domain catalogues in `src/main/resources/assets/libvulpes/lang/`,
`src/main/resources/assets/affs/lang/` and
`valkyrienskies/src/main/resources/assets/valkyrienskies/lang/` — all four domains ship in the one
mod jar and are merged by vanilla's `Locale` loader into one `LanguageMap`
(`LanguageManager.java:66-77`, `build/rfg/minecraft-src/java/net/minecraft/client/resources/`).
`en_us.lang` is the **authoritative surface** (`stellurgy` spans about twenty key namespaces).
`Locale.loadLocaleDataFiles` loads `en_us` first and then the active `currentLanguage`
(`LanguageManager.java:66-77`, `Locale.java:30-49`), so a key missing from `ru_ru` falls back to its
`en_us` value and renders in English. **A key missing from every domain's `en_us.lang` — or a domain
whose `en_us.lang` file fails to load — shows as its raw key to every player**, because `Locale`
skips a domain silently when `lang/<code>.lang` throws `IOException` (`Locale.java:38-47`).

Row counts are never stored in this document: a count is an inventory of one row and goes stale
without any gate noticing. Count with `grep -c '^<namespace>\.' en_us.lang` when a number is
needed. The gradle task `checkLangKeys` runs `LangPackCheck`
(`src/test/java/dev/stannismod/stellurgy/test/contract/LangPackCheck.java`) as a JavaExec over the
source roots and the freshly built jar (it `dependsOn 'jar'`), enforcing the pack/locale filename
laws, literal and derived-key completeness and `ru_ru` coverage stated below; `testUnit` and
`test` depend on it (`build.gradle:425-428,435-439`).

Keys that carry a mechanic of their own are named where that mechanic is described. Three examples
of why a key is not interchangeable with a similar one:
`msg.observetory.upload.result` takes two `%s` (landed and total), because an upload that skips
every address of a world nobody has landed on must say so or it cannot be told from a dead button;
`msg.observetory.scan.obscured` tells an operator the dust took his detail, without which
concealment is indistinguishable from a broken instrument; and `msg.shiptransit.directfailed`
exists because a short jump is performed as one crossing, and a crossing that abandons its settle
leaves the ship placed but not cleanly — a different sentence from the hyperspace path's "it stays
in transit and will arrive", which would tell the crew a flight is continuing when there is none.

Nine `stellurgy` locale catalogues ship under exact lowercase Minecraft locale codes (`de_de`,
`en_us`, `es_es`, `fi_fi`, `fr_fr`, `pt_br`, `ru_ru`, `uk_ua`, `zh_cn` — Ukrainian's vanilla code is
`uk_ua`, matching vanilla's `uk_ua.lang` asset entry); `libvulpes` ships `en_us`, `es_es`, `fr_fr`,
`ru_ru`, `zh_cn`; `affs` ships `en_us` and `ru_ru` completely translated; `valkyrienskies` ships
`en_us`, `en_pt`, `fr_fr`, `zh_cn`. Every domain's `en_us.lang` must exist and must be loaded by
`Locale` for English fallback to exist at all. Beyond `en_us` fallback, the contract holds
**`affs` `ru_ru` at zero missing keys** and holds `stellurgy`/`libvulpes` `ru_ru` coverage to
non-growing debt ceilings (`INV-LANG-03`).

## Resource-pack format, locale filenames and catalogue completeness

Minecraft's loader and Forge's pack wrapper make two case/format facts binding on every jar:

- **Pack format and `LegacyV2Adapter` [V].** Forge's `FMLFileResourcePack` and
  `FMLFolderResourcePack` substitute a dummy `pack.mcmeta` declaring `"pack_format": 2` when the
  pack has no root `pack.mcmeta` (`FMLFileResourcePack.java:53-72` under
  `build/rfg/minecraft-src/java/net/minecraftforge/fml/client/`). `FMLClientHandler.addModAsResource`
  then wraps the pack in `LegacyV2Adapter` iff `packFormat == 2`
  (`FMLClientHandler.java:637-642`). `LegacyV2Adapter.fudgePath` rewrites every
  `lang/<lang>_<country>.lang` lookup to `lang/<lang>_<COUNTRY UPPERCASE>.lang`
  (`LegacyV2Adapter.java:29-51`). So a pack without `pack.mcmeta` looks up `lang/ru_RU.lang` and
  `lang/en_US.lang`: uppercase `en_US.lang` filenames answer that while lowercase `en_us.lang`
  files answer nothing — and `Locale` swallows the per-domain `IOException` and loads zero keys for
  that domain (`Locale.java:38-47`). With a root `pack.mcmeta` declaring `"pack_format": 3`,
  `FMLClientHandler` leaves the pack unwrapped (`FMLClientHandler.java:639-642`) and `Locale`
  requests `lang/en_us.lang` and `lang/<currentLanguage>.lang` literally (`Locale.java:34-43`).
- **Exact-case paths on both folders and jars [V].** Inside a jar, `FileResourcePack` resolves
  resources via `ZipFile.getEntry(name)` (`FileResourcePack.java:40-52`), an exact-case string
  lookup. On a folder, `FolderResourcePack.validatePath` requires the canonical path to end with
  the requested name via case-sensitive `String.endsWith` even on Windows
  (`FolderResourcePack.java:29-39,61-69`). Therefore only lowercase `xx_yy.lang` filenames match
  both a pack_format-3 client `Locale` load, server-side `FMLServerHandler` catalogue probing and
  an unwrapped folder pack at once.

Clauses:

- **INV-LANG-01 [T][SYS]** Pack metadata and locale filename law. `pack.mcmeta` exists at the root
  of `src/main/resources`, in processed `build/resources/main` and as entry `pack.mcmeta` of the
  built jar, and its `pack` section carries integer `pack_format` equal to `3` (never `2`), so
  `FMLClientHandler` never wraps the mod pack in `LegacyV2Adapter` (`FMLClientHandler.java:637-642`,
  `FMLFileResourcePack.java:53-72`). Every `.lang` file under `assets/<domain>/lang/` in the source
  resource roots and in the built jar is named `<lowercase locale code>.lang` matching
  `^[a-z]{2,3}_[a-z]{2}\.lang$` with no uppercase letter, because both zip entry lookup
  (`FileResourcePack.java:40-52`) and folder `validatePath` (`FolderResourcePack.java:29-39`) are
  case-sensitive and `Locale` requests `en_us` and `currentLanguage` verbatim
  (`LanguageManager.java:66-77`, `Locale.java:30-49`). Each domain's shipped locale set equals
  exactly: `stellurgy` `{de_de, en_us, es_es, fi_fi, fr_fr, pt_br, ru_ru, uk_ua, zh_cn}` (Ukrainian is
  `uk_ua`, never `ua_ua`); `libvulpes` `{en_us, es_es, fr_fr, ru_ru, zh_cn}`; `affs` `{en_us, ru_ru}`;
  `valkyrienskies` `{en_pt, en_us, fr_fr, zh_cn}`. `LangPackCheck.packMetadataProblems` and
  `langFilenameProblems` judge these rules
  (`src/test/java/dev/stannismod/stellurgy/test/contract/LangPackCheck.java:119,166`) and are run by
  Gradle `checkLangKeys` inside `LangPackCheck.main` (`LangPackCheck.java:848,856,912,919,929,959`)
  over both source roots, processed `build/resources/main` and the built jar's zip entries.
  REGIONS: `pack format 3`, `lowercase locale filenames`, `uk_ua code`, `planted filename and pack format offences`.
  FOR: maintainer ruling 2026-12-26 «Ратифицирую предложения.» (gloss: ratifies R11's inseparable `pack.mcmeta` `pack_format` 3 and canonical lowercase locale filename package across all four domains, together with its exact Ukrainian locale code `uk_ua`).
  Pinned by `unit/LangPackContractTest#packMetadataAndLocaleFilenamesBind`,
  `unit/LangPackContractTest#packMetadataCheckerRefusesNonThreeAndMissingPackFormat` and
  `unit/LangPackContractTest#localeFilenameCheckerRefusesUppercaseAndWrongLocaleCode`.
- **INV-LANG-02 [T][SYS]** Real `Locale` resolution over the mod resource pack. Loading the mod's
  resource pack unwrapped through real `SimpleReloadableResourceManager` and real
  `Locale.loadLocaleDataFiles` (`Locale.java:30-52`, `LanguageManager.java:66-77`) resolves every
  `itemGroup.tabAffs` and `affs` item display key and every `affs` `en_us` key to a non-key,
  non-format-error string with `Locale.hasKey` true in both `en_us` and `en_us`+`ru_ru` loads, in
  both `FMLFileResourcePack` (zip) and `FMLFolderResourcePack` (processed resource directory).
  In the `en_us`+`ru_ru` load every `affs` `en_us` key resolves to its exact `affs` `ru_ru.lang`
  value (not raw key and not English fallback), `itemGroup.tabAffs` resolves to `Щиты Stellurgy`,
  and `stellurgy`'s `msg.shipentry.arrived` and `msg.shipdescent.arrived` resolve to their
  `ru_ru.lang` Russian sentences. Each of the other shipped locale files (`de_de`, `es_es`,
  `fi_fi`, `fr_fr`, `pt_br`, `uk_ua`, `zh_cn`, `en_pt`) contributes its own distinctive non-`%`
  value to `Locale` when its locale code is loaded alongside `en_us`. Wrapping the same pack in
  `new LegacyV2Adapter(pack)` as a negative control makes `affs` keys absent from `Locale` — the
  instrument observes real path rewriting and is not trivially green.
  REGIONS: `english affs and stellurgy resolution`, `russian affs and stellurgy resolution`, `other shipped locales load`, `legacy v2 adapter negative control`.
  FOR: maintainer ruling 2026-12-26 «Ратифицирую предложения.» (gloss: ratifies R11 fixing the affs raw-key creative tab and Russian catalogue values; the reported symptom was testified verbatim on 2026-12-26 as «Сырые ключи я видел, это и смысл моего "не подгрузился файл". Целая креатив-вкладка affs в этом.», gloss: raw keys were seen, the whole affs creative tab is in this state).
  Pinned by `unit/LangPackContractTest#shippedCataloguesResolveThroughRealLocaleOverZipAndFolder`.
- **INV-LANG-03 [T][SYS]** Localization literal, derived display-key and `ru_ru` coverage law.
  `LangPackCheck` (one judge invoked by Gradle `checkLangKeys` and pinned in `testUnit`) enforces
  on comment-stripped source: (a) string literals passed as the key argument to
  `getLocalizedString`, `I18n.format`, `translateToLocal`, `new TextComponentTranslation`, `tr`,
  `messagePilot` or `reportToCrew`, plus `gui.`/`tile.`/`item.`/`chat.`/`itemGroup.`/`key.`-prefixed
  string literals in `affs` Java sources, exist in merged shipped `en_us` catalogues of all four
  domains or vanilla `assets/minecraft/lang/en_us.lang` (skipping concatenation prefixes ending in
  `.` and strings with no `.`), with exemptions held to a two-way ratchet (`tooltip.stellurgy.none`
  exempt only with a non-blank reason while guarded by `I18n.hasKey`, absent from catalogues and
  still present in source); (b) every derived `affs` display key — `tile.<name>.name` for every
  registered AFFS block (`Block.getUnlocalizedName` at `Block.java:993-995` and `.name` append),
  `tile.<name>.tier<t>.name` for `0 <= t < TIER_COUNT` on tiered `ItemBlockTiered` blocks
  (`ItemBlockTiered.java:28-31`, `Item.getItemStackDisplayName` at `Item.java:356-358,461-464`),
  `item.<unlocalizedName>.name` for non-block `affs` items (`Item.java:364-366`) and
  `itemGroup.<label>` for `new CreativeTabs` labels — exists in both `affs` `en_us` and `affs`
  `ru_ru`; (c) for every domain shipping `ru_ru.lang`, the count of `en_us` keys absent from
  `ru_ru` is at most `LangPackCheck.defaultRussianMissingCeiling(domain)` — `0` for `affs` and
  for any domain without a named legacy allowance, and fixed non-growing legacy ceilings `940`
  for `stellurgy` and `25` for `libvulpes` that may only shrink as translations land
  (`src/test/java/dev/stannismod/stellurgy/test/contract/LangPackCheck.java:227-259,268,336,411`).
  REGIONS: `literal and helper call keys`, `affs derived display keys`, `russian coverage ratchet`, `planted missing keys and stale exemptions`.
  FOR: maintainer ruling 2026-12-26 «Ратифицирую предложения.» (gloss: ratifies R11's affs Russian completeness, derived and helper-literal key coverage, and non-growing legacy ru_ru ratchet instead of a one-day hard gate on pre-existing legacy translation debt).
  Pinned by `unit/LangPackContractTest#localizationLiteralsDerivedKeysAndRussianCoverageBind`
  and `unit/LangPackContractTest#langKeyAndCoverageCheckerRefusesPlantedDefects`.
- **INV-LANG-04 [T][SYS]** Containment unit readout window-fit law. Every line `GuiContainmentUnit`
  draws via `drawTitle` or `drawStat` (assembled `label + ": " + value` on one unwrapped line at
  `CONTENT_LEFT`, `GuiAffsBase.java:8,36-38,52-54`, `GuiContainmentUnit.java:18`) or `drawMuted`
  (`GuiAffsBase.java:48-50`) fits the window's inner content width budget `xSize - 2*CONTENT_LEFT`
  = 160 px: title, wall row (both `wall_up` and `wall_down` values), loading row, store row, draw
  row, FE converted row and the warning row, localized from `affs` `en_us` and `ru_ru`. The store
  row value is `<storeSe> / <storeCapacitySe>` without a redundant parenthesized percentage (the
  absolute pair already gives fill; `GuiContainmentUnit.java:39-40`). Width is measured by vanilla
  `FontRenderer.getStringWidth` / `getCharWidth` (`FontRenderer.java:600-683`, implemented in
  `LangPackCheck` at `src/test/java/dev/stannismod/stellurgy/test/contract/LangPackCheck.java:432,470,499`)
  with `charWidth` from vanilla `textures/font/ascii.png` (`FontRenderer.java:153-188`) and `glyphWidth`
  from `font/glyph_sizes.bin` (`FontRenderer.java:191-199`), and must fit 160 px in **both**
  non-unicode and unicode glyph metrics, for all tiers `0..3` with
  `storeCapacity = ContainmentDraw.storeCapacity(containmentStorePerUnit, tierFactor)` with
  `tierFactor = 1 + ModConfig.emitterThroughputTierStep * tier`
  (`affs/te/TileEntityContainmentUnit.java:88-89`, `ModConfig.java:72,134`,
  `src/pure/java/dev/stannismod/stellurgy/api/propulsion/ContainmentDraw.java:67-72`),
  `loadingPercent` in `{0, 100}` and draw/FE up to default `containmentConversionPerTick` times
  `tierFactor` (`ModConfig.java:132`). In `ru_ru` every one of
  these lines uses its own `ru_ru.lang` value, never raw key or English fallback.
  REGIONS: `english lines fit`, `russian lines fit and resolve`, `planted wide string refused`.
  FOR: maintainer ruling 2026-12-26 «Ратифицирую предложения.» (gloss: ratifies R11 including the containment GUI width check and shortening/wrapping or width-fitting the containment warning and stat lines inside the 176 px window).
  Pinned by `unit/LangPackContractTest#containmentUnitLinesFitWindowWidthInEnglishAndRussian`
  and `unit/LangPackContractTest#containmentWidthOracleMeasuresVanillaGlyphsAndFlagsWideLines`.

Status of these four clauses (re-derived from `@Pins`/`@RedWitness` methods in
`LangPackContractTest`, all run by `testUnit` in plain JVM with no Minecraft boot):

| Clause | State | Pinned by (`testUnit`) | Outside the clause |
|---|---|---|---|
| `INV-LANG-01` | `[T][SYS]` | `LangPackContractTest#packMetadataAndLocaleFilenamesBind`, `#packMetadataCheckerRefusesNonThreeAndMissingPackFormat`, `#localeFilenameCheckerRefusesUppercaseAndWrongLocaleCode` | Visual look of creative tab icon; non-`.lang` asset filenames |
| `INV-LANG-02` | `[T][SYS]` | `LangPackContractTest#shippedCataloguesResolveThroughRealLocaleOverZipAndFolder` | Live GL rendering of text on screen (glyph width metrics are pinned by `INV-LANG-04` instead) |
| `INV-LANG-03` | `[T][SYS]` | `LangPackContractTest#localizationLiteralsDerivedKeysAndRussianCoverageBind`, `#langKeyAndCoverageCheckerRefusesPlantedDefects` | Non-literal computed keys outside `affs` derived rules, non-AFFS `getModularInventoryName` string returns |
| `INV-LANG-04` | `[T][SYS]` | `LangPackContractTest#containmentUnitLinesFitWindowWidthInEnglishAndRussian`, `#containmentWidthOracleMeasuresVanillaGlyphsAndFlagsWideLines` | Custom font resource packs replacing vanilla glyph metrics; non-`GuiContainmentUnit` AFFS screens |

Why no client-boot test pins these four clauses: their whole substance is archive entry names,
pack metadata and `Locale` string-table loading plus static font-metric arithmetic — layers that
behave identically with and without a booted client and that `testUnit` and `checkLangKeys` already
exercise directly on Forge's real `FMLFileResourcePack`/`FMLFolderResourcePack`, vanilla's real
`Locale` and the shipped jar. Live on-screen GL text rendering is listed outside the clauses above.

## How names bind to keys

- **Blocks** — `setUnlocalizedName("x")` ⇒ lang key `tile.x.name`; metadata subtypes append the
  meta index (`tile.x.<meta>.name`, e.g. `item.circuitIC.0.name`). Registry id (C3) and unlocalized
  name are **independent** strings and frequently differ (C3 §R8): the *unlocalized* name drives the
  lang key, the *registry* name drives the model/id. Registration site is uniformly
  `Stellurgy.java` (misc-oddities), the same file C3 owns.
- **Items** — `setUnlocalizedName("x")` ⇒ `item.x.name` (or `item.x.<meta>.name`).
- **Modid-baked unlocalized names [V].** The ingredient items call
  `setUnlocalizedName("stellurgy:wafer"|"…:circuitIC"|"…:circuitplate"|"…:dataUnit"|
  "…:itemUpgrade"|"…:lens"|"…:miscpart"|"…:pressureTank"|"…:satellitePowerSource"|
  "…:satellitePrimaryFunction"|"…:sawBlade")`. Yet **no key of those carries a colon** in `en_us`; the
  keys are `item.wafer.0.name` … `item.sawBlade.0.name`. These items extend the vendored libVulpes
  `ItemIngredient` (`ItemPressureTank`, `ItemUpgrade`, `ItemData`), which strips the modid prefix before
  the lang lookup. So display works — but the lang key is coupled to that stripping behaviour, not to the
  literal in this repo (C3 names it "a C7 lang oddity"). §R5. The two items that bake the modid and do
  NOT extend `ItemIngredient` (`item.stellurgy:repairWelder.name`, `item.stellurgy:memoryCrystal.name`)
  carry the colon in their lang rows, spelled exactly so.
- **Enum-derived keys [V].** `BlockCrystal.getUnlocalizedName(int)` returns `"tile."+EnumCrystal[meta]`
  and `EnumCrystal.toString()` returns the lowercase `name` field (`BlockCrystal.java`),
  so the six crystals bind `tile.amethyst.name`…`tile.wulfentite.name` (all present) — **not** the base
  `tile.crystal.name` (absent, and correctly so). Same enum-as-key idiom as `INV-API-21`
  (`DataType.toString()` ⇒ `data.<name>.name`).
- **Doors bind the ITEM name [V].** `blockAirLock` unlocalized `smallAirlockDoor` but the door renders
  via its `ItemDoor` unlocalized `smallAirlock` ⇒ `item.smallAirlock.name` (present,
  `Stellurgy.java`); `tile.smallAirlockDoor.name` is unused.
- **Container / GUI titles** — a tile's `getName()` / `getModularInventoryName()` returns a **full lang
  key string** that the LibVulpes modular GUI localizes (e.g. `TileRocketServiceStation.java`,
  `TileStationAssembler.java`). These are *not* derived from the block key and are the main source
  of the missing-key bugs below (§R6).
- **Tooltips** — `TooltipInjector` (client-render, `MECH-CLR-16`) maps a registry id → base tooltip key
  via `KEY_BY_ID`/`KEY_BY_SUFFIX`, then expands `base` + `.0..N`, `.shift.1..8`, `.alt.1..8`, **each line
  guarded by `I18n.hasKey`** (`TooltipInjector.java`). Missing tooltip lines therefore degrade
  silently — never a raw-key leak. Simple items delegate here (`MECH-ITM-02`, `items.md:25,67`).

## Consolidated namespace table (en_us authoritative)

Counts are intentionally absent (see the opening paragraph). `ru_ru` is a partial translation:
`tooltip` and `stellurgy` have no ru rows, `commands`, `key`, `error`, `death`, `entity`, `warning`
and `jei` are mostly English-only, `advancement` is fully translated. Because en is the fallback
source, an untranslated ru row is a visible-English row, not a break.

| namespace | owner(s) / binding | notes |
|-----------|--------------------|-------|
| tooltip | client-render `TooltipInjector` (MECH-CLR-16) | guarded by `hasKey`; ru wholly untranslated → English tooltips |
| msg | chat/HUD/GUI via `LibVulpes.proxy.getLocalizedString` & `I18n` | Includes Free-Flight HUD `msg.ff.*` (input-hud.md), `msg.highOxygen`, the jump gate's thermal refusal `msg.jumpgate.driveoverheated` (both locales, C12 HEAT-11), the motion slot's refusals `msg.guidance.refused.<reason>` — one per `MotionSlot.Refusal`, lower-cased, both locales (ship-guidance MECH-GDN-05), the player-facing world-model notice `msg.stellurgy.universe.alpha` — chat, so it lives here rather than under `commands`, the held-measurement readout `msg.measurement.*` — tooltip lines for the count, the kind labels, the tick/provenance/conditions rows and the "...and N more" announcement, both locales (held-measurements MECH-MSR-03), and the navigation console's `msg.navcomputer.*` — its forecast, dossier and map text in both locales, arriving on the client as KEYS the server never forms (hyperdrive MECH-HYP-15) |
| tile | blocks / infrastructure-tiles / mb / stn (bind = `tile.<unloc>.name`) | id≠unloc common (C3 §R8). Includes the ship-heat blocks (`tile.heatPipe.name`, `tile.heatAccumulator.name`, `tile.heatRadiator.name`, `tile.heatChiller.name`, `tile.heatIntakeDuct.name`) and the life-support blocks (recirculator, separator, plant, ventilation duct, jettison port), in both locales |
| commands | command subsystem `commands.stellurgy.*` | `reloadrecipes.error`+i ⇒ `.error1..3`; `universe.*` carries the world-model status / upgrade read-out. The refusal text a player meets is NOT here: it is the exception message in `UniverseSchemaMismatchException`, thrown before a world (and therefore a language) exists |
| item | items / atmosphere-oxygen (`item.<unloc>.name`) | meta subtypes `.N.name` |
| advancement | advancements subsystem | fully translated |
| jei | integration-jei (MECH-JEI-*) | recipe/gasgiant category labels |
| key | client-render key bindings (input-hud.md) | keybinding display names |
| error | GUI/command error feedback | `error.rocket.notSameSystem` ru-only (stale, §R4) |
| data | api-public `DataType` (`data.<name>.name`, INV-API-21) | enum-derived |
| death | atmosphere-oxygen damage sources | `death.attack.LowOxygen*` |
| entity | rocket-entity / UI entities (C3) | `entity.stellurgy.rocket.name` is lowercase `rocket`; `I18n` is case-sensitive |
| stellurgy | side-selector direction labels (`stellurgy.sideselector.*`) | ru untranslated |
| fluid | api-public fluids (`fluid.<id>`) | `carbon_dioxide` is snake_case = GT's id (C3); enrichedLava is the ru gap |
| container | GUI titles (`container.*`) | **ru has MORE than en** — §R4 |
| material | material registry | `material.Dilithium.name` ru-only stale (§R4) |
| mission / itemGroup / enchantment | misc | fully translated |
| warning | GUI warning | untranslated |

**The shared tooltip hint keys** `tooltip.stellurgy.hold_shift` ("Hold Shift for details") and
`tooltip.stellurgy.hold_alt` ("Hold Alt for advanced tips") are not bound through
`TooltipInjector`'s registry map: item and block tooltip overrides call `I18n.hasKey` on them
directly and append the formatted line (`BlockLinkedHorizontalTexture`, `ItemPressureTank`,
`ItemData`, `ItemBlockFluidTank`, and `TooltipInjector`'s own fallback chain) `[V]` — the same
guarded-lookup discipline, a second binding path. `tooltip.stellurgy.none` is asked about the same
way but is defined in NO shipped locale, so its guarded fallback — the hardcoded string "None" —
always answers (`TooltipInjector.java:358`) `[V]`; a key the code probes but no lang file defines,
covered by the guard and therefore a translation gap, not a raw-key leak.

## Collisions & risks

- **R1, R2, R3, R7** — retired (the numbers stay burned).
- **R4 — `ru_ru` keys with no `en_us` referent [V].** ru defines keys absent from en; because en is
  the fallback source, these ru rows are dead weight. No code referent (grep over `src/main/java`):
  `tile.controlComp.name`, `tile.dataPipe.name`, `tile.energyPipe.name`, `tile.liquidPipe.name`,
  `error.rocket.notSameSystem`, `container.crystallizer`, `container.cuttingmachine`,
  `container.observatory`, `container.precisionassemblingmachine`, `container.satelliteMonitor`,
  `material.Dilithium.name`, `tile.Dilithium.name`, `tile.coil.dilithium.name`, `item.battery.0.name`,
  `item.battery.1.name`, `msg.atmosphere.higho2` — translations for blocks or messages the code does not
  use (the five `container.*` machine titles are served by `TileMultiblockMachine.getMachineName()`,
  not `container.*`). LOW.
- **R5 — modid-baked unlocalized names depend on LibVulpes stripping [V].** The
  `setUnlocalizedName("stellurgy:…")` ingredients (see "How names bind") resolve to colon-free keys
  (`item.wafer.0.name`, …) only because `ItemIngredient` strips the modid. An item that bakes the modid
  but does **not** extend `ItemIngredient` resolves to `item.stellurgy:x.name`, and its lang row must
  spell the colon (`item.stellurgy:repairWelder.name`, `item.stellurgy:memoryCrystal.name` do). Fragile
  convention, no current breakage. LOW.
- **R6 — a GUI-title `getName()` / `getModularInventoryName()` key missing from lang (raw key in
  the title bar) [V].**
  `TileStationAssembler.getName()` returns `"tile.stationBuilder.name"` (`TileStationAssembler.java:279-280`)
  — absent from en/ru (the block's own name `tile.stationAssembler.name` *is* present, but the container
  title uses the divergent `stationBuilder` string). libVulpes' `TilePowerOutput.getModularInventoryName()`
  likewise returns `"tile.powerOutput.name"` (`TilePowerOutput.java:44-45`), absent from every shipped
  `en_us` and vanilla `en_us` (libVulpes `en_us.lang` instead defines `tile.forgePowerOutput.name`).
  `LangPackCheck` checks literal call-site and `affs` keys (`INV-LANG-03`), not arbitrary
  `getModularInventoryName()` return literals, so R6 remains live on those two keys. MED.
- **R8 — JEI copy-strip set built from non-existent keys (feature no-ops) [V].**
  `SatelliteBuilderWrapper.copyStripStrings()` seeds a strip-set through `I18n.format` with
  `msg.itemchip.unprogrammed`, `msg.satelliteidchip.unprogrammed`, `msg.planetidchip.unprogrammed`,
  `msg.stationchip.unprogrammed`, `msg.orescanner.unprogrammed` and `msg.itemsatellite.empty`. Only the
  last exists in en (with the generic `msg.unprogrammed`); `I18n.format` returns the key unchanged, so the
  set stores raw key strings that never match the displayed "Unprogrammed" text — the intended strip
  silently fails for those chips. Not a visible raw-key leak, a latent functional gap. LOW.
- **R9 — `ru_ru` is a partial translation [V].** The entire `tooltip` namespace and most of
  `commands` / `key` are English-only in a Russian client. Not a break (en fallback) but the largest
  divergence surface; translation debt, not a contract defect. LOW.


## Weapons

| lang key | asset files (LOWERCASE registry name) |
|---|---|
| `tile.turret.name` | `blockstates/turret.json`, `recipes/turret.json` |
| `tile.gunBarrel.name` | `blockstates/gunbarrel.json`, `recipes/gunbarrel.json` |
| `tile.gunAmmoFeed.name` | `blockstates/gunammofeed.json`, `recipes/gunammofeed.json` |
| `tile.gunCooling.name` | `blockstates/guncooling.json`, `recipes/guncooling.json` |
| `tile.weaponConsole.name`, `msg.weaponConsole.holdFire`, `msg.weaponConsole.clearTarget` | `blockstates/weaponconsole.json`, `recipes/weaponconsole.json` |

`en_us` only; the other locales fall back. The four turret blockstates (`turret`, `gunbarrel`, `gunammofeed`,
`guncooling`) reuse existing Stellurgy textures (`machineorientationcontrol`, `railgun`, `intake`, `machinevent`) rather than shipping new PNGs.

## Fire-control sensor

| lang key | asset files (LOWERCASE registry name) |
|---|---|
| `tile.fireControlSensor.name`, `msg.fireControlSensor.mode` | `blockstates/firecontrolsensor.json`, `recipes/firecontrolsensor.json` |

The blockstate rotates its own 3D tracking-sensor model `models/block/firecontrolsensor.json` (phased-array head,
swatch PNGs under `textures/blocks/firecontrolsensor/`) by `facing` on every `facing`/`state` and `inventory` variant.

## Hull transponder

| lang key | asset files (LOWERCASE registry name) |
|---|---|
| `tile.hullTransponder.name` (en_us, ru_ru) | `blockstates/hulltransponder.json` (no recipe — C3 R10) |
| `msg.weaponConsole.allegiance.transponder` (en_us, ru_ru) — the console's sentence for the rule `HullAllegianceRule.TRANSPONDER` | — (no new asset) |

The blockstate rotates its own 3D transponder model `models/block/hulltransponder.json` (antenna mast, body and
swatch PNGs under `textures/blocks/hulltransponder/`) by `facing` on every `facing`/`state` and `inventory` variant.

## Beam emitter, armour, welder

| lang key | asset files (LOWERCASE registry name) |
|---|---|
| `tile.gunBeamEmitter.name` | `blockstates/gunbeamemitter.json`, `recipes/gunbeamemitter.json` |
| `tile.mirrorPlatingAluminium.name` | `blockstates/mirrorplatingaluminium.json` |
| `tile.mirrorPlatingSilver.name` | `blockstates/mirrorplatingsilver.json` |
| `tile.mirrorPlatingGold.name` | `blockstates/mirrorplatinggold.json` |
| `tile.reactivePlate.name` | `blockstates/reactiveplate.json` |
| `tile.reactiveBlock.name` | `blockstates/reactiveblock.json` |
| `item.stellurgy:repairWelder.name`, `msg.welder.repaired`, `msg.welder.undamaged`, `msg.welder.nocost`, `msg.welder.nomaterials`, `msg.welder.nocharge` | `models/item/repairwelder.json` |
| `tile.repairBay.name`, `tile.repairBayPart.name`, `msg.repairbay.{repairing,undamaged,no_recipe,no_materials,no_charge,unfillable,no_structure}` (the bay's `RepairOutcome` NAME lower-cased — `TileRepairBay#statusLine`), `msg.repairbay.size` (added 2026-10-06, en_us only) | `blockstates/repairbay.json`, `blockstates/repairbaypart.json` (own 3D `models/block/{repairbay,repairbaypart}.json` and swatch PNGs under `textures/blocks/{repairbay,repairbaypart}/`; no recipes) |
| `msg.serviceStation.{repairing,undamaged,no_recipe,no_materials,no_charge,no_structure}` — the rocket service station's own repair, its `RepairOutcome` NAME lower-cased, shown in the screen line that read only `serviceProgressNA` before (`TileRocketServiceStation#updateText`; 2026-10-06, en_us + ru_ru). No `unfillable`: a rocket has no holes | — (no new asset) |

**The LOWERCASE in this table's header is the whole rule.** An asset file named in the case a
registry name is DECLARED in (`mirrorPlatingAluminium.json`) is not found: a lookup lowercases,
loose files on a case-insensitive dev filesystem answer anyway, and a jar's entry names do not — so
the dev client works and the shipped jar has no model. Pinned mechanically by
`test/unit/ModelAssetsAreAddressableTest`, which also fails a registered block that has no
blockstate at all.

`en_us` only; the other locales fall back. The armour blockstates carry Stellurgy's existing plating models
and the emitter reuses `blocks/lens1`.

## Console + sensor readouts

The tactical instrument uses the `msg.tactical.*` family in both shipped locales. Its class labels,
sensor health, measurement age, player/sensor provenance and lost designation are translated at the
client. `ModuleTacticalPicture` owns their use; the localization check owns literal-key completeness.

Every readout line of the weapon console and the sensor GUI ("Network: balanced",
"Guns: 3  on target: 1", "Lock: 0.82 at 41m") is a lang key, like the buttons beside them.

| lang keys | where |
|---|---|
| `msg.weaponConsole.status.{noNetwork,disconnected,powerLimited,idle,cableLimited,balanced,unknown}` | `TileWeaponConsole#networkStatusKey` |
| `msg.weaponConsole.line.{network,networkHolding,guns,gunsOutOfArc,targetNone,target,sensorNone,sensor,sensorTooPoor}` | `TileWeaponConsole` readout lines |
| `msg.fireControlSensor.mode.{passive,active}`, `msg.fireControlSensor.line.{mode,modeUnderpowered,contacts,lockNone,lock,lockTooPoor,hullsUnscreened,blind}` (`hullsUnscreened` en_us + ru_ru: a sensor on no network holds no ship; `blind` en_us + ru_ru: the sweep could not measure its own ship) | `TileFireControlSensor` readout lines |

**A whole sentence per key, with its placeholders in it** — never a label concatenated with a value.
Word order is not the same in every language, so a line assembled from fragments can only ever come
out in English order however many of its fragments are translated. That is why there are two keys for
a line that has an optional clause (`network` / `networkHolding`) rather than one key plus a
translated suffix.

The literal key check is the gradle task `checkLangKeys` (`build.gradle`, run by `testUnit` and
`test`), executing `LangPackCheck.literalKeyProblems` over comment-stripped `src/main/java`. It
reads string literals passed as the first argument to `getLocalizedString`, `I18n.format`,
`translateToLocal`, `new TextComponentTranslation`, `tr`, `messagePilot` and `reportToCrew`, plus
key-prefixed string literals in `affs` sources (`INV-LANG-03`); a key built by CONCATENATION
(other than a skipped trailing-`.` prefix), assembled at runtime, or returned by a non-`affs`
`getName()`/`getModularInventoryName()` method is invisible to it (see R6 and R8).

`en_us` only; the other locales fall back, as with every weapons key.

**`key.designateShip`** — the display name of the helm's `T` binding,
"Designate the ship ahead (tier-2 ship)" (`assets/stellurgy/lang/en_us.lang`), registered in
`KeyBindings` under the `PILOTING` conflict context (`client-render/input-hud` MECH-CLR-34).

## Deck hold give-up

| lang keys | where |
|---|---|
| `msg.deckhold.lost` | `DeckHold` give-up — the held-for ship never came within the hold window (`integration/vs/DeckHold.java`) `[V]` |
| `msg.deckhold.shipgone` | `DeckHold` release on `ShipLifecycleEvent.ShipUnnamed` with cause `DESTROYED` — the ship was destroyed under the held player (`DeckHold.java`) `[V]` |

`en_us` only.

## First probe

| lang keys | where |
|---|---|
| `tile.probeWreck.name` | the first probe's wreck block |
| `item.flightRecorder.name`, `item.flightRecorder.readings`, `item.flightRecorder.empty` | the flight recorder and its tooltip (`probe/ItemFlightRecorder`) `[V]` |
| `item.radio.name`, `msg.radio.signal`, `msg.radio.silent` | the direction-finding radio and the strength it reports on use (`probe/ItemRadio`) `[V]` |
| `msg.satctrlcenter.row.probe` | the mark on a probe row in a satellite terminal's journal (`ModuleSatelliteReadout`) `[V]` |

`en_us` and `ru_ru`.

## Ship flight model

| lang keys | where |
|---|---|
| `tile.reactionWheel.name` | the reaction wheel block |
| `tile.omniThruster.name` | the omnidirectional manoeuvring thruster block |
| `msg.ship.readout.*`, `msg.ship.dir.*` (twelve), `msg.ship.warn.{no_authority,burst_only,cannot_hover}` | the flight computer's console (`client/ShipReadoutText#console`) `[V]` |
| `msg.ship.bill.dv`, `msg.ship.bill.dv.{none,unmetered}`, `msg.ship.bill.nobody.<reason>`, `msg.ship.bill.<leg>.<outcome>` (leg `ascent`, `landing`, `back`; outcome the lower-case `FlightBill.Outcome` each leg can end in), `msg.ship.warn.no_way_back` | the bill on the console (`ShipReadoutText#console`, C10 STAT-25) `[V]` |
| `msg.ship.hud.{mass,accel,saturated,wheel}` | the pilot's HUD flight slice (`ShipReadoutText#hud`, appended in `KeyBindings.freeFlightHudLines`) `[V]` |
| `msg.rocketbuilder.shiptwr`, `msg.rocketbuilder.lowtwr.gui`, `msg.rocketbuilder.lowtwr` | the assembler's tier-2 readout and the TWR < 1 warning (GUI line and chat) `[V]` |

`en_us` and `ru_ru`.

## Physical driver presentation

`tile.shipAiCore.name`, `entity.stellurgy.crewMember.name` and `msg.shipdriver.*` name the physical
crew/core surfaces in English and Russian. `msg.shipdriver.coreState.0` through `.5` distinguish
incomplete structure, no live link, insufficient power, an occupied slot, unobserved hardware and
available command admission. `blockstates/shipaicore.json` binds its own 3D rack model `models/block/shipaicore.json` (swatches in `textures/blocks/shipaicore/`); crew rendering
uses the vanilla player model and UUID-selected vanilla player skins, including equipment layers.

Decision status, console commands, range/measurement-age units and admission outcomes use
`msg.decision.*` in both languages. Autonomous designations have their own tactical marker;
they are never labelled as player orders. Guidance reports expired measurements and missing
observation clocks explicitly. The console's numeric command fields start blank so a range or
permitted age is a visible operator choice.
