---
id: C4-config-surface
covers: [api/StellurgyConfiguration.java]
confidence: high
---

# Contract C4 — Config surface (`StellurgyConfiguration`)

> **The table can lag the source.** The coverage checker (`docs/system/tools/check-coverage.py`)
> lists the `@ConfigProperty` fields no row names. Treat a flag's ABSENCE here as "not yet audited",
> never as "does not exist".

Consolidates the field-level `@ConfigProperty` annotations of `StellurgyConfiguration` with the mechanics catalogue in
[`20-subsystems/api-public/config.md`]. That doc owns the **loading/sync/copy mechanics**
(MECH-API-01…05, INV-API-01…05); this contract owns the **flag → mechanic → full-disable-path**
matrix and the cross-subsystem collisions.

Load/sync facts reused (not re-derived): flags are read into the live singleton in `loadPreInit`
(MECH-API-01) and resolved into registries/lists in `loadPostInit`; only `needsSync=true` fields cross
the wire keyed by `field.getName().hashCode()` (MECH-API-02/03, INV-API-02). Line numbers are
deliberately absent from this matrix: find a flag's readers with a grep for its field name.

## Legend

- **Type** is the Java field type. `†` = `needsSync=true` (server value overrides client on join).
- **Disable path** semantics (no mechanic is REQUIRED to have one — maintainer ruling 2026-10-06):
  - *boolean gate* → what the flag changes when off, gated on both **accrual** and **consequence**
    of what it names. Verified gates are cited; a gate that only covers one side is a **FLAG**.
  - *multiplier / scalar* → has **no true off-switch**; the calculation always runs. Neutral value
    noted where one exists (identity `1.0`, or a documented "set 0 to disable"). Marked
    `tunable — no disable semantics` otherwise. Balance numbers are tunable, never contractual.
  - **contract** = value other subsystems hardcode-assume; changing it is save/protocol-breaking.
- **FLAG** column: `⚑ DEAD` (declared but no functional read), `⚑ SPLIT` (accrual gated but not
  consequence, or vice-versa), `⚑ STALE` (captured into a static at class-load, disconnected from the
  live singleton / from sync), `⚑ NO-DISK` (functionally read but no `config.get` line — the compiled
  default is the only writer, so the config file cannot set the value and never lists the entry). Empty
  = clean.

## Rockets (`ROCKET`; owned by rocket-entity MECH-RKT-*, rocket-assembly MECH-RASM-*)

> **There is no `weightMaterialScale` flag** (C10 STAT-6). A multiplier applied by one consumer and
> not the other means two answers to "what does this block weigh", and the block-weight table is
> already player-editable (`config/advRocketry/weights.json`), so such a knob would duplicate it.


| Flag | Type | Disk key | Gates (consumer) | Disable path | FLAG |
|---|---|---|---|---|---|
| rocketRequireFuel | boolean† | rocketsRequireFuel | fuel requirement for flight, BOTH tiers: the tier-1 fuel gate and drain, and tier-2 consumption (C10 STAT-38..40) | `false` = fly without fuel (classic); a tier-2 craft's drives are live with empty tanks and nothing is drained | |
| canBeFueledByHand | boolean | canBeFueledByHand | hand-fuelling of rockets | `false` = no manual fuel | |
| fuelPointsPer10Mb | int | fuelPointsPer10Mb | fueling-station pour rate, in the config's historic fuel points (10 mB each) per tick; one throttled pour step = points × 10 mB × `OP_THROTTLE_TICKS` (MECH-INFRA-12), fed by the depot pull (MECH-INFRA-18); default 25 = 250 mB/tick (ruling 2026-12-13) | `0` = no fuel accrual, the station's relevant/full redstone still runs | |
| nuclearRocketsRespectArtifactGating | boolean† | nuclearRocketsRespectArtifactGating | nuclear-rocket artifact gating (mission) | `false` = ignore gating | |
| nuclearRocketsRequireArtifactForGatedStations | boolean† | nuclearRocketsRequireArtifactForGatedStations | station-destination artifact rule | `false` = stations exempt | |
| rocketThrustMultiplier | double† | thrustMultiplier | tier-1 engines' `F_max` AND mass flow together, `v_e` unchanged (StatsRocket, C10 STAT-30) | identity `1.0`; tunable — no off | |
| (fuel lists) | String[] | rocketFuels / rocketBipropellants / rocketOxidizers / rocketNuclearWorkingFluids | which fluids each tank role accepts (`hydrazine` / `hydrogen` / `oxygen` / `hydrogen`); a legacy `name;N` entry parses with a warning, the multiplier is gone — a fluid's worth is its `weights.json` row (C10 STAT-32) | not a switch | |
| fuelCapacityMultiplier | double† | fuelCapacityMultiplier | tank capacity scale | identity `1.0`; tunable — no off | |
| nuclearCorePowerRatio | double† | nuclearCorePowerRatio | nuclear core thermal power scale (C10 STAT-35) | identity `1.0`; tunable | |
| automaticRetroRockets | boolean | autoRetroRockets | auto retro-burn on reentry | `false` = disabled | |
| ~~orbit~~ | — | ~~orbitHeight~~ | **No such flag**: the orbit line is per WORLD — the planet file's `<orbitHeight>`, else derived from the body's radius (`metric-boundary` MECH-MET-02); ships, tier-1 rockets, the elevator and the HUD all read it | — | |
| stationClearanceHeight | int† | stationClearance | station clearance burn | author-warned: **not synced with `orbit`**, wrong on monitors if unequal | |
| transBodyInjection | int† | transBodyInjection | TBI burn distance | author-warned: **not read by flight-worthiness machines** — see Collisions | |
| asteroidTBIBurnMult | float† | asteroidTBIBurnMult | asteroid TBI distance | identity `1.0`; tunable | |
| warpTBIBurnMult | float† | warpTBIBurnMult | warp TBI distance | identity; tunable | |
| experimentalSpaceFlight | boolean† | experimentalSpaceFlight | free-flight-in-space | `false` = classic flight | |
| gravityAffectsFuel | boolean | gravityAffectsFuels | gravity term in accel (StatsRocket) | `false` = gravity-independent | |
| launchingDestroysBlocks | boolean | launchBlockDestruction | launch block damage (EntityRocket) | `false` = no damage | |
| buildSpeedMultiplier | float† | buildSpeedMultiplier | assembler speed (rocket-assembly) | identity `1.0`; tunable | |
| advancedWeightSystem | boolean | advancedWeightSystem | weight calc + TWR gate; gated in StatsRocket, EntityRocket, assembler, UVA, StorageChunk | `false` = classic (both calc and launch decision gated) | |
| contentMassScale | double | contentMassScale | multiplier on held content (inventories, tanks); blocks and people unscaled | default `1.0`; `0` = weightless cargo; negative/NaN refused (logged, 1.0 used); synced | |
| minLaunchTWR | double† | minLaunchTWR | min thrust/weight to launch | tunable; `advancedWeightSystem=false` bypasses TWR gate | |
| wearThrustPenaltyMax | double† | wearThrustPenaltyMax | motor thrust loss with CONDITION (wear or battle damage alike) | `0` = no penalty. **Not gated by `partsWearSystem`** — one stage axis, so gating the consequence would exempt battle damage | |
| wearWarnProbability | double† | wearWarnProbability | pre-launch condition warn / block threshold (EntityRocket) | tunable; **not disabled by `partsWearSystem`** | |
| wearCriticalBlocksLaunch | boolean† | wearCriticalBlocksLaunch | refuse launch on critical wear (EntityRocket) | `false` = warn-only | |
| repairCostPerStageFraction | double† | repairCostPerStageFraction | share of a block's recipe charged per FULL hand repair, spread over its stages (C20 REPAIR-3) | tunable; `1.0` = a full weld costs about what the block costs | |
| repairWelderEnergyPerStage | int† | repairWelderEnergyPerStage | welder charge spent per stage removed | tunable; `0` = welding is free of charge, materials still charged | |
| repairWelderCapacity | int† | repairWelderCapacity | welder charge when full | tunable | |
| wearTankLeakChanceMax | double† | wearTankLeakChanceMax | damaged-tank leak chance (EntityRocket) | `0` = no leak. **Not gated by `partsWearSystem`** | |
| wearTankLeakFuelLoss | double† | wearTankLeakFuelLoss | leak fuel loss fraction (EntityRocket) | `0` = no loss | |
| wearSeatBlockStageFraction | double† | wearSeatBlockStageFraction | damaged-seat crewed-launch block (EntityRocket) | tunable; **not gated by `partsWearSystem`** — a shot-up seat is unsafe whatever the wear flag says | |
| partsWearSystem | boolean | partsWearSystem | wear **ACCRUAL ONLY** (`StorageChunk.damageParts`) | `false` = no part ever advances a stage from use, so nothing to consequence. It may NOT gate a consequence: damage and wear share one stage axis, so a consequence-side gate would make battle damage free and ships unkillable | |
| repairBayMaxPowerPerTick | int (not synced) | repairBayMaxPowerPerTick | ceiling of a repair bay's FE/tick, `rate(N) = this · N / (N + repairBayHalfRateSize)` (C20 REPAIR-10); added 2026-10-06. Since 2026-10-06 this and `repairBayHalfRateSize` / `repairBayEnergyPerStage` also price the rocket service station's own repair (C20 REPAIR-11), which REPLACED `serviceStationStandaloneRepairMultiplier` (removed: the standalone path no longer prices from a recipe, so the multiplier had nothing to scale) | tunable, floor 1; a progression choice with no derivation | |
| repairBayHalfRateSize | int (not synced) | repairBayHalfRateSize | bay size at which it works at half the ceiling; added 2026-10-06 | tunable, floor 1 | |
| repairBayEnergyPerStage | int (not synced) | repairBayEnergyPerStage | FE a bay puts into one stage; a hole costs `DEFAULT_MAX_STAGE` of them; its own number, not the welder's; added 2026-10-06 | tunable, floor 1 | |
| repairBayEnergyCapacity | int (not synced) | repairBayEnergyCapacity | a bay's FE buffer, read live (not saved per tile); added 2026-10-06 | tunable, floor 1 | |
| increaseWearIntensityProb | double | increaseWearIntensityProb | per-part wear gain chance | `0` = no accrual; else `partsWearSystem=false` | |
| blackListRocketBlocks | List<Block> | rocketBlockBlackList | blocks forbidden in rockets (postInit) | empty list = allow all | |

## Weapons (`WEAPONS`; owned by projectile-substrate MECH-SHOT-*)

| flag | type | config key | governs | disable path | FLAG |
|---|---|---|---|---|---|
| ~~enableWeapons~~ | — | — | **There is no weapons gate**, by maintainer ruling 2026-10-03: *"Убираем этот гейт, слишком жирно. Война всегда включена."* (remove this gate, too heavy; the war is always on). A config file still carrying the key is ignored. Combat has no switch. The anchors that described a gate are retired in place (INV-SHOT-06, MECH-SHOT-31, MECH-GUN-35) | none — there is nothing to disable |
| shotReflectionSpeedFloor | double† | shotReflectionSpeedFloor | speed under which a shield-mirrored shot is ENDED at the shell (MECH-SHOT-06) | tunable; `0` = a reflected shot is never ended for slowness | |
| shotPenetrationSpeedFloor | double† | shotPenetrationSpeedFloor | speed under which a round BORING through a hull is treated as having come to rest inside it | tunable; `0` = a spent round creeps forward forever instead of stopping. Twin of the row above, read in the same method, and annotated like it so the copy constructor and the sync see it | |
| shotBodyRadiusCap | double† | shotBodyRadiusCap | the widest a shot's body is SWEPT as, in blocks (MECH-SHOT-25) | tunable, 0..8; caps the geometry only — the declared cross-section still prices the shot, so `0` makes every round meet the world as a line without making any of them cheaper | |
| ablationResistanceFactor | double† | ablationResistanceFactor | how much dearer a block is to boil away than to push through, when it has no ablation row (MECH-DMG-23) | tunable, 0.01..1000; `1.0` collapses the two columns and makes a beam dig exactly like a slug | |
| beamAblationIntensityThreshold | double† | beamAblationIntensityThreshold | energy per unit of a beam's cross-section below which it removes nothing and is absorbed (MECH-DMG-24) | tunable; ships at `50000`, above the affordability line of metal (~38 500 for an iron block). `0` disables it and a sub-threshold beam then passes clean through the plate with all it arrived with | |
| ricochetIncidenceDegrees | double† | ricochetIncidenceDegrees | how glancing a hit must be before a solid round skips off METAL (MECH-SHOT-26) | tunable, 0..90; `90` disables ricochet entirely, `0` makes every hit on metal a bounce | |
| ricochetRestitution | double† | ricochetRestitution | how much of its speed a ricocheting round keeps (MECH-SHOT-26) | tunable, 0..1; below 1 a bounce costs something, which is what stops a round skipping between two plates forever | |
| maxShotsPerWorld | int† | maxShotsPerWorld | how many shots one world carries at once (MECH-SHOT-10) | tunable, minimum 1; over the cap a launch is REFUSED, never traded against a round already in flight | |

## World & ore gen (`WORLDGEN`; owned by world-gen MECH-WGEN-*)

| Flag | Type | Disk key | Gates | Disable path | FLAG |
|---|---|---|---|---|---|
| generateCopper | boolean | GenerateCopper (`&& EnableOreGen`) | copper ore gen | `false` **or** `EnableOreGen=false` | |
| copperPerChunk / copperClumpSize | int | CopperPerChunk / CopperPerClump | copper vein density/size | tunable | |
| generateTin | boolean | GenerateTin `&& master` | tin ore gen | `false`/master | |
| tinPerChunk / tinClumpSize | int | TinPerChunk / TinPerClump | tin density/size | tunable | |
| generateDilithium | boolean | generateDilithium `&& master` | dilithium ore gen | `false`/master | |
| dilithiumClumpSize / dilithiumPerChunk / dilithiumPerChunkMoon | int | DilithiumPerClump / DilithiumPerChunk / DilithiumPerChunkLuna | dilithium density/size | tunable | |
| generateAluminum | boolean | generateAluminum `&& master` | aluminium ore gen | `false`/master | |
| aluminumClumpSize | int | AluminumPerClump | aluminium size | tunable | |
| aluminumPerChunk | int | AluminumPerChunk | aluminium density | tunable | |
| generateRutile | boolean | GenerateRutile `&& master` | rutile ore gen | `false`/master | |
| rutilePerChunk / rutileClumpSize | int | RutilePerChunk / RutilePerClump | rutile density/size | tunable | |
| generateIridium | boolean | generateIridium `&& master` | iridium ore gen (default off) | `false`/master | |
| IridiumClumpSize / IridiumPerChunk | int | IridiumPerClump / IridiumPerChunk | iridium density/size | tunable | |
| laserDrillOresBlackList | boolean | laserDrillOres_blacklist | list-mode for standard laser ores (resolved in `loadPostInit`) | flips whitelist/blacklist; not a mechanic toggle | |
| geodeOresBlackList | boolean | geodeOres_blacklist | list-mode for standard geode ores (`loadPostInit`) | flips whitelist/blacklist | |
| generateGeodes | boolean | generateGeodes | geode gen (overrides planetDefs) | `false` = none | |
| geodeBaseSize / geodeVariation | int | geodeBaseSize / geodeVariation | geode size | tunable | |
| standardGeodeOres | List<String> | (from geodeOres) | default geode ore pool (MapGenGeode) | list content | |
| standardLaserDrillOres | List<String> | (from laserDrillOres) | default laser ore pool (VoidDrill, JEI) | list content | |
| generateCraters | boolean | generateCraters | crater gen (overrides planetDefs) | `false` = none | |
| generateVolcanos | boolean | generateVolcanos | volcano gen | `false` = none | |
| generateVanillaStructures | boolean | generateVanillaStructures | vanilla structures on planets | `false` = none | |

## Station (`STATION`; owned by space-stations MECH-STN-*)

| Flag | Type | Disk key | Gates | Disable path | FLAG |
|---|---|---|---|---|---|
| spaceDimId | int† | spaceStationId | space-station dimension id (**contract**; default `-2`) | contract — INV-API-03 | |
| stationSize | int† | SpaceStationBuildRadius | build radius (**contract**, save-breaking, INV-API-04) | contract — do not change post-station | |
| allowZeroGSpacestations | boolean | allowZeroGSpacestations | zero-g station option | `false` = min gravity kept | |
| shipGravityByDefault | boolean† | shipGravityByDefault (general) | built-in ship gravity: whom a deck holds and what a held body feels (C8 CREW-C5, CREW-C17) | `true` = every deck holds and pulls its crew at one g, the whole no-device physics off; `false` (default) = a deck holds only where an area gravity block on the craft reaches, and a craft with none holds nobody; a held body feels `g_world − a_ship` plus those blocks' fields. The shared test seeds and M1 set `true` | |
| fuelPointsPerDilithium | int | pointsPerDilithium | warp fuel per crystal | tunable | |
| travelTimeMultiplier | float | warpTravelTime | warp travel time | identity `1.0`; tunable | |
| dataBusBigMultiplier | int† | dataBusBigMultiplier (GENERAL) | advanced data-bus capacity (ItemBlockDataBusBig, TileDataBusBig) | tunable | |

## Planet (`PLANET`; owned by dimension-planets MECH-DIM-*, weather MECH-*)

| Flag | Type | Disk key | Gates | Disable path | FLAG |
|---|---|---|---|---|---|
| planetsMustBeDiscovered | boolean† | planetsMustBeDiscovered | discovery gating in warp controller | `false` = all visible | |
| planetDiscoveryChance | int | planetDiscoveryChance | 1/n discovery chance | tunable | |
| canPlayerRespawnInSpace | boolean | allowPlanetRespawn | bed respawn on breathable planets | `false` = no | |
| forcePlayerRespawnInSpace | boolean† | forcePlanetRespawn | bed respawn even without air | `false` = no (needs allowPlanetRespawn) | |
| perDimWorldInfo | boolean | perDimWorldInfo | **master** for per-dim WorldInfo (weather+time mixins). `false` = mixins not woven (classic) | `false` = full un-weave; see Rule 4 / mixins-asm-coremod | |
| enableCustomPlanetWeather | boolean | enableCustomPlanetWeather | per-planet weather cycle; runtime sub-toggle of perDimWorldInfo read by `PlanetWeatherManager.isWeatherManaged` and `WorldProviderPlanet.updateWeather` (does not gate mixin weave — `StellurgyMixinPlugin` gates weave on `perDimWorldInfo` and the time-skip flags) | `false` = `super.updateWeather()` (vanilla cycle) | |
| allowTimeSkipOnPlanets | boolean | allowTimeSkipOnPlanets | whether a sleep on a planet may end the night (C16 CLOCK-7); default `true` | `false` = the night is lived through there, and in the server-wide mode a sleeper there keeps it for everybody | |
| allowTimeSkipOnOverworld | boolean | allowTimeSkipOnOverworld | the same for the overworld; default `true` | `false` = the same | |
| sleepSkipNeedsEveryPlayer | boolean | sleepSkipNeedsEveryPlayer | a night ends when every player on the server sleeps (default `true`) or every player of one world (`false`); the universe moves either way (C16 CLOCK-7, world-gen MECH-WGEN-32) | `false` = per-world sleep | |
| logPlanetWeatherWrapping | boolean | logPlanetWeatherWrapping | diagnostic logging | `false` = quiet | |
| forcePlanetWeatherWorldInfoWrapper | boolean | forcePlanetWeatherWorldInfoWrapper | force wrap on every secondary dim (PlanetWeatherManager) | `false` = normal | |
| minAtmosphereDensityForRain | float† | minAtmosphereDensityForRain | rain/thunder density threshold | tunable | |
| acidRainDamage | float | acidRainDamage | acid-rain damage | `0` = disable acid-rain damage | |
| acidRainDamageInterval | int | acidRainDamageInterval | acid-rain damage cadence | tunable | |
| blackListAllVanillaBiomes | boolean | blackListVanillaBiomes | vanilla biomes on planets | `true` = block vanilla biomes | |
| maxBiomesPerPlanet | int | maxBiomesPerPlanet | biome cap per planet | tunable | |
| ~~initiallyKnownPlanets~~ | — | — | **No such flag**: per-galaxy state, `DimensionManager.getInitiallyKnownPlanets()` | — | |
| ~~MoonId~~ | — | — | **No such flag**: per-galaxy state, `DimensionManager.getMoonId()` | — | |
| minDimension | int | minDimension (Planet) | lowest planet dimension id; seeds each new manager | tunable | |

### Telescope survey

**There is no reach flag.** An instrument reaches a BRIGHTNESS, and how far
that carries is derived from the aperture against the brightest archetype the active generator can
produce (`StellarMagnitude.instrumentReachLightYears`). A configured length was the wrong quantity
twice over: it made one number stand for a red dwarf and a blue giant, whose ranges differ by eighty
times, and it moved whenever the star spacing or the cell edge was retuned (a reach of `24` cells
reads as 0.16 AU, so no aim inside the horizon could leave the solar system). What remains
configurable is the aperture, the opening of the cone, and what a step costs in time.
`RegionScan.Tuning.fromConfig` (`RegionScan.java`) is the only reader.

| Flag | Type | Disk key | Gates | Disable path | FLAG |
|---|---|---|---|---|---|
| telescopeLimitingMagnitude | double† | telescopeLimitingMagnitude | how faint a star registers, in APPARENT MAGNITUDE (smaller is brighter); the instrument's REACH is derived from it | tunable — an aperture has no off | |
| telescopeConeHalfAngleDegrees | double† | telescopeConeHalfAngleDegrees | how wide a patch of sky one pointing covers, axis to edge; work grows as the SQUARE | tunable — min 0.001° | |
| telescopeResolveMarginMagnitudes | double† | telescopeResolveMarginMagnitudes | how much BRIGHTER than `telescopeLimitingMagnitude` a system must be before the instrument can make out what is IN it; DERIVED, not chosen — detection at SNR ~5 against a usable spectrum at ~100, and SNR grows as the square root of the photons, so the flux ratio is 400 = **6.5 mag** | **`0` = anything detectable is also resolvable** — no detection/resolution distinction | |
| telescopeScanMaxCells | int† | telescopeScanMaxCells | ceiling on how many LOOKS one survey holds (INV-SCAN); a pointing that would exceed it is SHORTENED | tunable — never unbounded | |
| telescopeScanBaseTicks | int† | telescopeScanBaseTicks | cost of one step; only with `planetsMustBeDiscovered` | `0` = free step | |
| telescopeScanCellsPerStep | int† | telescopeScanCellsPerStep | how many looks one step resolves (INV-SCAN's per-step bound) | tunable — min 1 | |
| telescopeSurveyDataPerStep | int† | telescopeSurveyDataPerStep | distance data one step consumes; too little = the sweep stalls | `0` (default) = a survey costs nothing | |
| telescopePassiveRadiusSteps | int† | telescopePassiveRadiusSteps | radius of the passive local radar, in STAR TERRITORIES | `0` = the observatory's own territory only | |
| telescopeObscuredAtMagnitudes | double† | telescopeObscuredAtMagnitudes | how much dust a survey sees THROUGH, in magnitudes of visual extinction; past it a look writes the bare coordinate instead of the system's bodies | **`0` = concealment off** — every look resolves whatever dust stands in the way | |

**`telescopeObscuredAtMagnitudes` is a threshold stated in a physical unit.** It is stated in the unit
astronomy measures dust in, and its default (5) is the real boundary at which faint objects behind a
cloud disappear — not a number chosen to feel right. The CALIBRATION
that turns this model's density into magnitudes is deliberately **not** here: it is
`Nebula.MAGNITUDES_PER_DENSITY_LIGHT_YEAR`, a constant with its anchor written out, because moving it
would silently redefine what every magnitude-stated threshold means.

## Oxygen (`OXYGEN`; owned by atmosphere-oxygen MECH-ATM-*/MECH-SEAL-*)

| Flag | Type | Disk key | Gates | Disable path | FLAG |
|---|---|---|---|---|---|
| breathingRequiresO2 | boolean | breathingRequiresO2 | living things need oxygen: respiration, a suit's tank, suffocation and oxygen toxicity (MECH-ATM-35) | `false` = none of those happen to anybody; zones and machines still run; vacuum, pressure, heat unaffected. No flag removes the atmosphere system | |
| enableToxicity | boolean | enableToxicity | poison dose and poison harm (MECH-ATM-32/35) | `false` = no dose, no poison harm, no poison warning; the air still holds and reports its poisons | |
| bypassEntity | LinkedList\<Class\> | entityAtmBypass | entity classes the atmosphere skips: no poison-dose tick and no hazard tick for a class on the list (`atmosphere/AtmosphereHandler.java:323-335`, the exemption read through `api/atmosphere/Atmosphere.java:82-83`), and a non-breathable dimension's spawn denial lets them spawn (`event/PlanetEventHandler.java:169-171`) `[V]`. Populated in `loadPostInit` from the `entityAtmBypass` string list (an entity registry name or a class name; an unresolvable entry is logged and skipped, `api/StellurgyConfiguration.java:1400-1420`), with the armour stand always on the list and MatterOverdrive's androids added when that mod is present | empty list = only the armour stand is exempt; every other living thing suffers the air it stands in | |
| overrideGCAir | boolean | OverrideGCAir | replace Galacticraft air (Stellurgy, AtmosphereHandler) | `false` = defer to GC | |
| oxygenVentConsumptionMult | double | oxygenVentConsumptionMultiplier | vent O2 use scale | identity `1.0`; tunable | |
| oxygenVentPowerMultiplier | double | OxygenVentPowerMultiplier | vent power use scale | identity `1.0`; tunable | |
| spaceSuitOxygenTime | int | spaceSuitO2Buffer | suit O2 buffer minutes | tunable | |
| suitTankCapacity | float | suitTankCapacity | suit tank capacity scale | identity `1.0`; tunable | |
| scrubberRequiresCartrige | boolean | scrubberRequiresCartrige | scrubber cartridge requirement | `false` = no cartridge | |
| vacuumDamage | int | vacuumDamage | damage a vacuum deals per second (MECH-ATM-16c) | tunable; READ from the config object where the damage is dealt, so a runtime change reaches it | |
| lifeSupportMinPartialO2 | long | lifeSupportMinPartialO2 | hypoxia threshold; AUTHORED in millionths of an atm, HELD in the composition's own unit (MECH-ATM-18/16b) | tunable; `max <= min` disables the governor | |
| lifeSupportMaxPartialO2 | long | lifeSupportMaxPartialO2 | oxygen-toxicity threshold; same authored/held split (MECH-ATM-18/19, 16b) | tunable; see above | |
| lifeSupportRespirationRate | long | lifeSupportRespirationRate | O2→CO2 per crew per second × zone volume; authored in millionths (MECH-ATM-17/16b) | `0` = breathing moves nothing; tunable | |
| lifeSupportRecirculatorRate | long | lifeSupportRecirculatorRate | CO2→O2 per T3 unit per second; authored in millionths (MECH-ATM-20/16b) | `0` = machine idles; tunable | |
| lifeSupportRecirculatorPower | int | lifeSupportRecirculatorPower | RF per recirculator operation (MECH-ATM-20) | tunable | |
| lifeSupportCarbonPerDust | long | lifeSupportCarbonPerDust | CO2 regenerated per carbon dust; authored in millionths (MECH-ATM-20/16b) | tunable | |
| lifeSupportScrubberRate | long | lifeSupportScrubberRate | CO2 one T2 scrubber absorbs per second, in the respiration rate's unit (× zone volume); authored in millionths (MECH-ATM-08/16b) | `0` = scrubbers draw nothing; default one crew's breath (a progression choice) | |
| lifeSupportScrubberCo2PerCharge | long | lifeSupportScrubberCo2PerCharge | CO2 one cartridge charge pays for, same unit (MECH-ATM-08) | default ten seconds at the default rate — a cartridge's life under full load stays the classic one charge per 200 ticks; floor 1 in code; tunable | |
| lifeSupportFluidPerAtmBlock | int | lifeSupportFluidPerAtmBlock | mB per atm per block — the room/tank exchange rate (MECH-ATM-21) | tunable | |
| lifeSupportSeparatorRate | long | lifeSupportSeparatorRate | partial pressure a separator moves per second; authored in millionths (MECH-ATM-21/16b) | `0` = idles; tunable | |
| lifeSupportSeparatorPower | int | lifeSupportSeparatorPower | RF per separator operation (MECH-ATM-21) | tunable | |
| lifeSupportPlantRate | int | lifeSupportPlantRate | regeneration a central plant supplies per second, in ppm×blocks — the NETWORK's unit, which stays coarse and stays `int` (MECH-ATM-22/23) | `0` = plant offers nothing; tunable | |
| lifeSupportPlantPower | int | lifeSupportPlantPower | RF per second at full rate, charged in proportion to work done (MECH-ATM-22) | tunable | |
| lifeSupportPlantCarbonPerDust | int | lifeSupportPlantCarbonPerDust | work per carbon dust, ppm×blocks (MECH-ATM-22) | min 1; tunable | |
| lifeSupportDuctThroughput | int | lifeSupportDuctThroughput | work one duct carries per second (MECH-ATM-22/23) | `0` = duct carries nothing; tunable | |
| lifeSupportPortFePerTick | int | lifeSupportPortFePerTick | FE a ventilation port draws each tick, paid by the plants on its network through the ducts (MECH-ATM-34; ruling 2026-10-05, "что-то типа 1 FE/t") | `0` = ports cost nothing but still need a plant on their network; default 1 | |
| lifeSupportBreachVentRate | long | lifeSupportBreachVentRate | how fast a breached zone loses its air; authored in millionths/s (MECH-ATM-25/16b) | `0` = a breached room keeps its air; tunable | |
| jettisonPortIntervalTicks | int | jettisonPortIntervalTicks | how often a jettison port tries to fire, ticks | duty cycle, not a throughput cap; tunable | |
| jettisonPortClearance | int | jettisonPortClearance | blocks that must be empty ahead of a jettison port | blocked ⇒ the port HOLDS its cargo, never voids it; tunable | |
| shipHeat | bool | shipHeat | the ship thermal system (MECH-HEAT-01..07) | `false` ⇒ no block stores heat, no machine accrues it, every loop reads ambient (INV-HEAT-03) | |
| shipHeatAmbientKelvin | int | shipHeatAmbientKelvin | what an empty coolant loop reads, K — the CABIN and nothing else | tunable | |
| shipHeatPipeCapacity | int | shipHeatPipeCapacity | thermal mass of one pipe, heat units per K | `0` ⇒ a pipe is not a reservoir; tunable | |
| shipHeatAccumulatorCapacity | int | shipHeatAccumulatorCapacity | thermal mass of one accumulator, heat units per K | tunable | |
| shipHeatPipeThroughput | int | shipHeatPipeThroughput | heat one pipe carries per second at the loop's boundary | tunable; read as the pipe's network line capacity (`TileHeatLoopBlock.getThroughputPerTick`); heat does not flow inside a loop (ship-heat MECH-HEAT-01) | |
| shipHeatWasteFraction | int | shipHeatWasteFraction | share of spent energy that becomes collectable heat, per mille | `0` ⇒ machines make no collectable heat; tunable | |
| shipHeatRadiatorCellPower | int | shipHeatRadiatorCellPower | one radiating cell's power at the reference temperature (MECH-HEAT-08) | `0` ⇒ nothing sheds; tunable. A POINT ON THE CURVE, not a coefficient | |
| shipHeatRadiatorReferenceKelvin | int | shipHeatRadiatorReferenceKelvin | the temperature that power is quoted at | tunable; rescales every cell without changing the curve's shape | |
| shipHeatRadiatorClearance | int | shipHeatRadiatorClearance | blocks that must be empty ahead of a cell (MECH-HEAT-10) | blocked ⇒ that cell contributes zero area, never the whole array; tunable | |
| shipHeatChillerThroughput | int | shipHeatChillerThroughput | heat one chiller shifts between its two loops per second (MECH-HEAT-12) | `0` ⇒ the chiller does nothing; tunable. A SIZE, never a temperature | |
| shipHeatChillerCopFraction | int | shipHeatChillerCopFraction | fraction of the Carnot ideal a real machine reaches, thousandths (MECH-HEAT-16) | cannot exceed physics, only approach it; tunable | |
| shipHeatChillerCapacity | int | shipHeatChillerCapacity | the chiller's own thermal mass, heat units per K (MECH-HEAT-17) | `0` ⇒ a massless machine; tunable | |
| lifeSupportAirHeatCapacity | int | lifeSupportAirHeatCapacity | heat one block of air at one atmosphere holds per kelvin (MECH-HEAT-22) | `0` ⇒ air carries no heat and every zone reads ambient; tunable |  |
| shipHeatStarFluxReferenceKelvin | int | shipHeatStarFluxReferenceKelvin | starlight as the temperature a cell settles at under an Earth-normal star (MECH-HEAT-19) | `0` ⇒ starlight warms no ship; tunable. A TEMPERATURE, so it sits on the radiator's own curve | |
| shipHeatShieldAttenuation | int | shipHeatShieldAttenuation | how much incident flux a raised shield keeps off, per mille (MECH-HEAT-21) | `0` ⇒ thermally transparent; tunable. `1000` is ACCEPTED by the range and then refused where it is read — no configuration reaches total immunity (C12 HEAT-10) | |
| planetGreenhouseCeilingAtm | int | planetGreenhouseCeilingAtm | the thickest atmosphere whose greenhouse warming is still computed from the correlation rather than held | `0` ⇒ no bound, extrapolate without limit; tunable. The correlation is a two-point fit through Earth and Venus, so the default of 100 is just past the outer point | |
| shipHeatChillerMaxCop | int | shipHeatChillerMaxCop | the most heat one unit of a chiller's work can move, whatever the gradient (C12 HEAT-6b) | a ceiling on the Carnot curve where it climbs without bound; tunable | |
| shipHeatCabinConductionFraction | int | shipHeatCabinConductionFraction | how much of the loop-to-cabin temperature gap crosses into a sealed room's air each second, per mille (MECH-HEAT-25c) | `0` ⇒ a loop never warms the air around it and the crew rungs never fire; tunable. The only path by which a compartment's air gets hotter than the cabin | |
| shipHeatCrewVeryHotKelvin | int | shipHeatCrewVeryHotKelvin | how hot a compartment's AIR is before it is a hostile atmosphere, K (MECH-HEAT-25) | `0` ⇒ the rung never fires; tunable. NOT the planet ladder's 450 K — see MECH-HEAT-25b | |
| shipHeatCrewSuperheatedKelvin | int | shipHeatCrewSuperheatedKelvin | how hot that air is before it is lethal rather than merely hostile, K (MECH-HEAT-25) | `0` ⇒ the rung never fires; tunable | |
| shipHeatDriveRefusalKelvin | int | shipHeatDriveRefusalKelvin | how hot the coolant bolted to a hyperspace drive may run before it refuses to fire, K (MECH-HEAT-26) | `0` ⇒ no clause at all; tunable. The refusal is free — raised above the burst, never after it | |
| shipHeatSlugMarginKelvin | int | shipHeatSlugMarginKelvin | how far below its ceiling a heat slug is charged, K (MECH-HEAT-27) | `0` ⇒ charged to the edge of melting; tunable | |
| shipHeatSlugJoulesPerUnit | int | shipHeatSlugJoulesPerUnit | what one heat unit is worth in real joules, where the material table becomes game currency (MECH-HEAT-27) | tunable; scales every slug at once and changes no material's standing | |
| shipHeatMeltCheckTicks | int | shipHeatMeltCheckTicks | how often a coolant loop sweeps what it is cooking, ticks (MECH-HEAT-29b) | tunable; freshness of the melting rung, not a safety margin. Phased per loop so several do not stack on one tick | |
| shipHeatDumpTriggerKelvin | int | shipHeatDumpTriggerKelvin | how hot the loop must be before the emergency dump runs, K (MECH-HEAT-30) | tunable; below it the dump is inert, which is what keeps it an emergency | |
| shipHeatDumpThroughput | int | shipHeatDumpThroughput | heat one dump pushes into its slug per second (MECH-HEAT-30) | `0` ⇒ the dump does nothing; tunable, and kept below a radiator array by design (C12 HEAT-17) | |
| lifeSupportCombustionMinPartialO2 | long | lifeSupportCombustionMinPartialO2 | oxidiser partial pressure below which nothing burns; AUTHORED in millionths of an atm, HELD in the composition's own unit (C21 CON-C21-07, MECH-ATM-16b) | tunable; `0` ⇒ nothing burns anywhere. **Deliberately NOT the breathing threshold**: a room can be too thin to breathe and still light a torch, and tying the two would make combustion follow the breathing band | |
| shipHeatHullSkinFraction | int | shipHeatHullSkinFraction | how much of the gap between the air a ship encloses and the outside reaches its outer skin, thousandths (MECH-HEAT-33) | tunable; clamped above zero where it is READ (ship-heat MECH-HEAT-33, INV-HEAT-31) | |
| shipHeatPlasmaChamberCapacity | int | shipHeatPlasmaChamberCapacity | thermal mass of one plasma-chamber wall block, heat units per K — what the torch's absorbed share lands in while the containment wall holds, and what the incident share cooks once it does not (ship-heat MECH-HEAT-36, C32-6) | `0` ⇒ a massless wall; tunable | |
| dropExTorches | boolean | dropExtinguishedTorches | drop extinguished torch | `false` = vanilla torch | |
| torchBlocks | List<Block> | torchBlocks | torch-like blocks in non-combustible atmos (postInit) | empty = none | |
| atmosphereHandleBitMask | int | atmosphereCalculationMethod (PERFORMANCE) | threading/volume calc method; read live into the blob search radius by `AtmosphereHandler.maxBlobRadius()` | tunable | |
| oxygenVentSize | int | oxygenVentSize (PERFORMANCE) | vent radius; also read live by `AtmosphereHandler.maxBlobRadius()` | tunable | |
| enableNausea | boolean | EnableAtmosphericNausea (CLIENT) | nausea in bad atmos; read from the live singleton where the effect is applied (`atmosphere/hazard/HazardExposure.java:161`) | `false` = no nausea; a runtime change reaches it | |

## Energy (`ENERGY`; owned by infrastructure-tiles / multiblock-machines)

| Flag | Type | Disk key | Gates | Disable path | FLAG |
|---|---|---|---|---|---|
| solarGeneratorMult | int | solarGeneratorMultiplier | solar output per tick | tunable | |
| microwaveRecieverMulitplier | float | MicrowaveRecieverMultiplier | microwave receiver output | identity `1.0`; tunable | |
| defaultItemTimeBlackHole | int | defaultBurnTime | default burn time for unlisted items | tunable | |
| blackHolePowerMultiplier | int | blackHoleGeneratorMultiplier | black-hole generator output | identity `1`; tunable | |
| blackHoleGeneratorBlocks | Map<ItemStack,Integer> | blackHoleTimings | per-item burn times (postInit) | map content | |
| electricPlantsSpawnLightning | boolean | electricPlantsSpawnLightning (CLIENT) | electric-mushroom lightning | `false` = no lightning | |

## Comparator instrument (`COMPARATOR`; owned by multiblock-machines)

Category string is `"Comparator Instrument"`. All eleven carry `@ConfigProperty` with default
`needsSync = false` (not `†`): the server's `TileComparatorController` reads its own side's singleton,
and none of them disables the instrument or removes its registration (all blocks/recipes always
exist). Clauses are C37's `CMP-*`; C37 does not restate these tunables.

| Flag | Type | Disk key | Gates | Disable path | FLAG |
|---|---|---|---|---|---|
| comparatorLeakFractionBase | double | comparatorLeakFractionBase | leakage fraction of the classical axial tidal gradient in the systematic floor `leak/(1+isolation) · \|tAxial\|` of `ComparatorModel` (`CMP-15`), read on every powered tick and window read | scalar, `tunable` (disk `0.0`–`1.0`): `0.0` zeroes the leakage floor (random floor and quadrature combination remain); no machine off-switch | |
| comparatorBaseRangeS2 | double | comparatorBaseRangeS2 | bare installed dynamic range limit before range modules in `rangeLimitS2` (`CMP-17`, `CMP-7` OVER_RANGE refusal) | `tunable` (disk `1e-15`–`1e6`): no off-switch; range refusal stays active whenever limit < residual | |
| comparatorRangePerModuleS2 | double | comparatorRangePerModuleS2 | range added per `comparatorrange` block on the measurement arm's faces (`CMP-17`) | `tunable` (disk `0.0`–`1e6`): `0` makes range modules add no range (base limit still applies); no machine off-switch | |
| comparatorDefaultDwellTicks | int | comparatorDefaultDwellTicks | initial `dwellTicks` on tile construction and fallback when a loaded NBT lacks `comparatorDwellTicks` (`CMP-5` fixed dwell) | `tunable` (disk `1`–`Integer.MAX_VALUE`): initial/default window length, never overrides an explicit per-tile `dwellTicks` on save/load; not a switch | |
| comparatorPowerPerTickRF | int | comparatorPowerPerTickRF | FE drawn from the controller battery per INTEGRATED environment tick (`delta == 1`, `CMP-6`), clamped in code to `max(1, value)` | `tunable` (disk `1`–`Integer.MAX_VALUE`): `tunable — no disable semantics`; higher draw pauses integration as `NO_POWER` when buffer runs out rather than disabling the machine | |
| comparatorTriggerRingTicks | int | comparatorTriggerRingTicks | consecutive environment ticks held in the TRIGGERED mode's transient pre-trigger baseline ring and required full before a window may arm (`CMP-27`); never persisted, refilled from live samples after reload, power loss or a clock jump; default `150` (`540` s physical / `7.5` s at 20 TPS) is sized against the ~1000-tick substorm quantum so the trailing mean still measures quiet field at `comparatorTriggerRelativeThreshold` default `0.05` (a `20`-tick ring tracks a smooth `sin²` rise within ~3%, under `0.05`) | `tunable` (disk `1`–`1000`): baseline length, not a switch; a longer ring delays arming and widens the mean, never disables recording | |
| comparatorTriggerRelativeThreshold | double | comparatorTriggerRelativeThreshold | fractional local-field deviation `\|B − mean\| / mean` from the ring baseline that opens a TRIGGERED window; release closes at half this fraction (`CMP-27`, `CMP-28`) | `tunable` (disk `0.0`–`1.0`): sensitivity extreme, not an off switch — `0` triggers on any non-zero deviation from a positive baseline; stopping recording is the instrument's plan mode or enable switch | |
| comparatorTriggerRefractoryTicks | int | comparatorTriggerRefractoryTicks | environment ticks of quiet after a TRIGGERED window closes before the mode may arm again, so one event cannot fragment into back-to-back windows (`CMP-27`); resets on reload | `tunable` (disk `0`–`100000`): `0` removes the quiet gap entirely; not a machine switch | |
| comparatorBatteryCapacityRF | int | comparatorBatteryCapacityRF | capacity of the controller's `UniversalBattery` built in constructor and rebuilt in `readFromNBT` | `tunable` (disk `1`–`Integer.MAX_VALUE`): capacity, not a switch; lowering it below stored energy clamps on next battery rebuild/reload | |
| comparatorMaxBaselineBlocks | int | comparatorMaxBaselineBlocks | largest beam distance `d` behind the controller scanned for the measurement arm (`attemptCompleteStructure`, `CMP-1`), clamped `max(2, value)` in code | `tunable` (disk `2`–`64`): geometric bound on formation, never removes or swaps blocks; minimum `d = 2` still forms | |
| comparatorArmMassKg | double | comparatorArmMassKg | stated mass of each proof-mass arm at `±baseline/2` in `DifferentialResponse` self-tide budget (`CMP-19`): fills `matterSystematic` condition only, never `value` | `tunable` (disk `0.0`–`1e6`): documented neutral `0.0` = no proof-mass model (evaluates `DifferentialResponse` without apparatus masses; `matterSystematic` condition still written from law output) | |

## Satellites (`SATELLITE`; owned by satellite MECH-SAT-25..36)

| Flag | Type | Disk key | Gates | Disable path | FLAG |
|---|---|---|---|---|---|
| satelliteRadiationWear | boolean | satelliteRadiationWear | the dose's wear on a satellite's parts, its memory upsets and their journal entries (MECH-SAT-30) | `false` ⇒ no part takes dose, no point is lost, nothing of the kind is journalled; power, eclipses and dosimeter readings unaffected. Its description says this also removes part of the gameplay | |
| satelliteRadiationWearScale | double | satelliteRadiationWearScale | multiplier on the dose a satellite's parts and memory take | identity `1.0` (the measured rate); tunable `0`–`1e6` | |
| firstProbeDelayTicks | int | firstProbeDelayTicks | how long after the save's first login the first probe may fall, on the first night after it (first-probe MECH-PRB-03) | tunable `0`–`Integer.MAX_VALUE`; NOT a disable path — the probe is not switchable (maintainer 2026-10-26) | |
| terminalReadoutTailRows | int | terminalReadoutTailRows | how many raw rows the satellite terminal's readout keeps beside its per-region aggregates (satellite INV-SAT-40, C35 SEG-4) | a bound on storage, not a physical quantity: the aggregates never slide, so this gates only the recent detail - the log beside the picture and a tooltip's rows. Default 256 (the old table's count, demoted to the detail window); `0` = aggregates only - the map and its expectations lose nothing, the series page's exposure estimate goes quiet until rows are kept again | |
| satelliteDifferentialBaseRangeS2 | double | satelliteDifferentialBaseRangeS2 | base dynamic range limit (s^-2) of a dosimeter satellite's differential channel, default `1.0e-2`, `@ConfigProperty` `needsSync=false` (`MECH-SAT-35`) | `<= 0` disables the differential channel (`rangeLimitS2 = 0`: no differential entries recorded or latched; dose readings and segment accrual unaffected, `SatelliteLife.java:209`, `SatelliteAccrual.java:342`); `tunable` field/loader `StellurgyConfiguration.java:281`, `StellurgyConfiguration.java:1131` | |
| satelliteDifferentialRangePerModuleS2 | double | satelliteDifferentialRangePerModuleS2 | extra differential range (s^-2 per module) per installed `RANGE` module in slots 1..6, default `1.0e-2`, `@ConfigProperty` `needsSync=false` (`MECH-SAT-35`) | `< 0` disables via the non-negative guard (`SatelliteLife.java:209`); `0` is NOT a disable path (base-only range). Field/loader `StellurgyConfiguration.java:284`, `StellurgyConfiguration.java:1132`; admin `config get`/`set` whitelist `WorldAdminVerbs.java:157-160` | |
| satelliteRescueRadiusBlocks | double | satelliteRescueRadiusBlocks | reach in blocks from a standing orbiting satellite entity within which holding R progresses rescue, default `16.0`, `@ConfigProperty` `needsSync=false` (`MECH-SAT-36`) | `<= 0` disables proximity rescue entirely (no hold progresses, no copy delivered, hold state dropped; `ServerState.java:247`); `tunable` field/loader `StellurgyConfiguration.java:287`, `StellurgyConfiguration.java:1133` | |
| satelliteRescueHoldSeconds | double | satelliteRescueHoldSeconds | continuous real-time seconds of R hold required for one rescue copy per visit, default `5.0`, `@ConfigProperty` `needsSync=false` (`MECH-SAT-36`) | duration knob, not a switch: converted to server ticks `max(1, round(s * 20))` (`ServerState.java:241`); disable via `satelliteRescueRadiusBlocks <= 0`; field/loader `StellurgyConfiguration.java:290`, `StellurgyConfiguration.java:1134` | |

## Missions (`MISSION`; owned by mission MECH-MSN-*)

| Flag | Type | Disk key | Gates | Disable path | FLAG |
|---|---|---|---|---|---|
| asteroidMiningTimeMult | double | miningMissionTmeMultiplier | mining mission time | identity `1.0`; tunable | |
| gasCollectionMult | double† | gasMissionMultiplier | gas mission time | identity `1.0`; tunable | |
| gasHarvestAmountMultiplier | double† | gasHarvestAmountMultiplier | per-mission harvest cap (× 64000 mB) | identity `1.0`; ignored if infinite | |
| gasHarvestInfinite | boolean† | gasHarvestInfinite | uncap gas harvest | `false` = capped | |
| ~~asteroidTypes~~ | — | — | **No such flag**: per-galaxy state, `DimensionManager.getAsteroidTypes()`, synced by `PacketAsteroidInfo` | — | |

## Terraform / laser / general (`GENERAL`; owned by world-gen / terraform MECH-TERRA-*)

| Flag | Type | Disk key | Gates | Disable path | FLAG |
|---|---|---|---|---|---|
| allowMakingItemsForOtherMods | boolean | makeMaterialsForOtherMods | Stellurgy machines make rods/plates | `false` = Stellurgy-only | |
| allowSawmillVanillaWood | boolean | sawMillCutVanillaWood | sawmill vanilla wood | `false` = no | |
| lowGravityBoots | boolean | lowGravityBoots | low-g boots restriction | `false` = work everywhere | |
| jetPackThrust | float | jetPackForce | jetpack force | tunable (`<1` = low-g only) | |
| blockTankCapacity | float | blockTankCapacity | pressurized-tank capacity scale | identity `1.0`; tunable | |
| blockEnergyHatchCapacityMultiplier | float | blockEnergyHatchCapacityMultiplier | energy-hatch capacity (Stellurgy → TilePlugBase.energy_multiplier, class-load) | identity `1.0`; tunable | |
| blockLiquidHatchCapacityMultiplier | float | blockLiquidHatchCapacityMultiplier | liquid-hatch capacity (Stellurgy) | identity `1.0`; tunable | |
| crystalliserMaximumGravity | float | crystalliserMaximumGravity | crystalliser gravity ceiling | `0.0` = disable crystalliser | |
| enableLaserDrill | boolean | EnableLaserDrill | laser drill | `false` = disabled | |
| spaceLaserPowerMult | float | LaserDrillPowerMultiplier | laser drill power use | identity `1.0`; tunable | |
| laserDrillPlanet | boolean | laserDrillPlanet | drill-down vs void-miner mode | mode switch, not disable | |
| laserBlackListDims | List<Integer> | spaceLaserDimIdBlackList | dims where laser can't mine (parsed) | empty = allow all | |
| enableTerraforming | boolean | EnableTerraforming | terraforming blocks/items | `false` = disabled | |
| terraformSpeed | double† | terraformMult | atmosphere-change speed (TileAtmosphereTerraformer) | identity `1.0`; tunable | |
| terraformRequiresFluid | boolean | TerraformerRequiresFluids | terraformer fluid requirement (TileAtmosphereTerraformer) | `false` = no fluid | |
| terraformliquidRate | int | TerraformerFluidConsumeRate | terraformer mB/t (TileAtmosphereTerraformer) | tunable | |
| allowTerraformNonStellurgy | boolean | allowTerraformingNonStellurgyWorlds | terraform in non-Stellurgy dims (TileAtmosphereTerraformer) | `false` = Stellurgy dims only | |
| allowNonStellurgyBiomesInTerraforming | boolean | allowNonStellurgyBiomesInTerraforming | non-Stellurgy biome decoration in terraform | `false` = default biomes only | |
| enableOrbitalRegistry | boolean | EnableOrbitalRegistry | orbital registry | `false` = disabled | |
| lavaCentrifugeOutputs | String[] | lavaCentrifugeOutputs | enriched-lava centrifuge outputs | list content | |
| lavaCentrifugePower | int | lavaCentrifugePower | centrifuge power/tick | tunable | |
| lavaCentrifugeTime | int | lavaCentrifugeTime | centrifuge process time | tunable | |
| **terraformPlanetSpeed** | int | terraformBlockPerTick (loader **commented out**) | **none** — no functional read anywhere | keeps `0` default forever | ⚑ DEAD |
| **overworldsealevelterraforming** | boolean | overworldSealvlTerraforming (loader **commented out**) | **none** — no functional read anywhere | keeps `false` default forever | ⚑ DEAD |

## Client (`CLIENT`; owned by client-render MECH-CLR-*)

| Flag | Type | Disk key | Gates | Disable path | FLAG |
|---|---|---|---|---|---|
| stationSkyOverride | boolean† | StationSkyOverride | Stellurgy skybox on stations | `false` = vanilla sky | |
| planetSkyOverride | boolean | PlanetSkyOverride | Stellurgy skybox on planets | `false` = vanilla sky | |
| skyOverride | boolean | overworldSkyOverride | Stellurgy skybox only in overworld | `false` = vanilla overworld sky; other providers choose independently | |
| advancedVFX | boolean | advancedVFX | advanced visual effects | `false` = basic | |

## Internal / non-flag surface fields (not player toggles)

- `config` (`net.minecraftforge.common.config.Configuration`) and `configFolder` (`String`) —
  loader plumbing, not player-facing.
- `addSealedBlock(...)` / `addTorchblock(...)` — **methods**, not fields; a scan for `ConfigProperty`
  identifiers may match them.

## Collisions & risks

1. **Dead config fields.** `terraformPlanetSpeed` and `overworldsealevelterraforming` are declared
   `@ConfigProperty` but their disk loaders are commented out (`StellurgyConfiguration.java:907`,
   `:945`) and no consumer reads them anywhere in `src/main` (full-tree grep: only the declaration
   remains). They are permanently pinned at their zero/false defaults. Player-visible symptom: two
   config knobs that silently do nothing.

2. **A flag copied into a `static` at class-initialisation is a defect.** It freezes at whatever the
   live singleton held when the class first loaded, so the answer depends on class-load order rather
   than on the file. A boolean gate reads the LIVE flag at the point of consequence: `enableNausea` is
   read where the effect is APPLIED (`atmosphere/hazard/HazardExposure.java:161`), `vacuumDamage` off
   the config object, and `AtmosphereHandler.maxBlobRadius()` reads `atmosphereHandleBitMask` /
   `oxygenVentSize` at each use, so a runtime change reaches all of them.

3. **Wire id is `field.getName().hashCode()` (INV-API-02).** Renaming any `needsSync` field silently
   changes its 32-bit wire key with no migration; and `readConfigFromNetwork` bails on the first
   hash mismatch, desyncing the rest of the buffer (INV-API-05). Cross-subsystem save/wire risk —
   already owned by api-public; C2 (wire) should cite it.

4. **Flight-worthiness vs burn config disagree (author-documented).** `transBodyInjection` and
   `stationClearanceHeight` are used by the flight sequence but, per the author comments on the
   fields, are **not** consulted by the machines that decide whether a rocket is fit to fly (the
   monitor reads the launch world's own transfer line). Producer (config) and
   consumer (flight-worthiness check) disagree — a rocket flagged flightworthy can still fall back
   to the parent planet. Owned narratively by rocket-entity; recorded here as a config-surface risk.

5. **Accrual and consequence are split on purpose for `partsWearSystem`.** The flag gates ACCRUAL
   only (`StorageChunk.damageParts`); the consequences — the launch warning, the `wearCriticalBlocks`
   refusal, the stochastic explosion, the tank leaks and `wearThrustFactor` — run unconditionally.
   Wear and battle damage share a single stage axis, so a consequence-side gate would make shot-up
   ships unkillable. What the flag promises: off means a save stops getting WORSE, not that the
   damage already on it stops mattering. `advancedWeightSystem` gates calc **and** the launch
   decision across StatsRocket/EntityRocket/assembler/StorageChunk. The only disableability defects
   on this surface are the DEAD class (row-flagged) and risk 2.

## Weapons

| key | section | default | what OFF/zero does |
|---|---|---|---|
| `shotVisibilityRadius` | `Weapons` | `256` | `0` switches the whole weapon drawing channel off — rounds AND held beams: the mechanics still work, guns still fire and hit, and nothing is drawn on any client. Every other value is the distance from a player at which a round's PATH, or a beam's lit LENGTH, must pass before that player is told (`projectile-substrate` MECH-SHOT-14, MECH-SHOT-29/30). One knob for both on purpose: they are the same question about the same weapons, and two would be two answers |

Synced (`@ConfigProperty(needsSync = true)`) because the client uses it for nothing but the server
uses it to decide who is told — a client with a different value would not disagree about anything it
can observe, and syncing keeps the readout honest.

## Fire-control sensor

| key | section | default | what OFF/zero does |
|---|---|---|---|
| `enableFireControlSensor` | `Weapons` | `true` | The master switch. `false` = the sensor acquires nothing, publishes nothing and draws no power; a battery is pointed by hand, which is a supported configuration rather than a degraded one (`fire-control-sensor` INV-FCS-02) |
| `fireControlSensorRadius` | `Weapons` | `96.0` | How far the device can look at all. Not its lock range: a contact inside the envelope may still be resolved too poorly to shoot at |
| `fireControlSensorScanIntervalTicks` | `Weapons` | `10` | Ticks between sweeps — the cadence at which the sensor reconsiders WHICH contact to hand its battery. The mount still follows the contact every tick |
| `fireControlSensorMaxTracks` | `Weapons` | `8` | How many contacts one sensor holds. A bound on work |
| `fireControlSensorSurfaceRays` | `Weapons` | `32` | Loaded-terrain rays per active sweep; zero disables the surface channel. Included in reflective config copies and synchronization. Cardinal directions followed by spherical samples; a small body can fall between rays. Server measurements, not client world discovery |
| `fireControlSensorActiveEnergyPerTick` | `Weapons` | `40` | FE per tick an illuminating sensor draws. `0` makes the active mode free; listening is always free, and a sensor that cannot pay falls back to listening rather than reporting a lock it does not have |
| `fireControlSensorActiveLockQuality` | `Weapons` | `0.95` | The quality an illuminated contact is held at inside the envelope — this number IS the passive/active gap |
| `fireControlSensorLockQualityToFire` | `Weapons` | `0.25` | How well a contact must be resolved before a gun fires at it. `0` = any contact may be engaged, which deletes the detect-but-cannot-hold state the active mode exists to fix |
| `fireControlSensorAcquireHostilesOnly` | `Weapons` | `true` | Automatic acquisition excludes WHITE when true; false permits WHITE too, including measured rock surfaces. GREEN is protected. Manual designation is independent of this acquisition filter |

All synced: the server decides everything here and the client only ever displays it, so a disagreeing
client would produce a readout that contradicts the guns.

## Turret condition

| key | section | default | what OFF/zero does |
|---|---|---|---|
| `turretDerateDamageFraction` | `Weapons` | `0.25` | How far gone a mount's own block must be, 0..1, before its traverse slows. `0` = a mount is slow from the first scratch |
| `turretJamDamageFraction` | `Weapons` | `0.75` | The fraction at which it seizes entirely — and still fires down the bearing it stopped at |

AFFS config (`affs/config/ModConfig.java`):

| key | section | default | what OFF/zero does |
|---|---|---|---|
| `shieldNodeDamagePenaltyMax` | shield | `0.75` | Share of a generator's conversion, a cable's transport or an accumulator's reserve lost one stage from destruction. `0` = battle damage costs these blocks nothing |
| `emitterRadiusDamagePenaltyMax` | shield | `0.5` | Share of an emitter's radius lost one stage from destruction; still billed for the declared radius. `0` = no shrink |
| `shieldStrikeReflectionRestitution` | `Weapons` | `1.0` | Share of a declared travelling body's relative speed kept on reflection off a shell. `0` = reflected bodies stop at the shell |
| `contourMaintenanceEnergyPerFieldBlock` | contour | `4.0` | The contour field's per-tick upkeep while active: the drain is `max(1, ceil(interiorCount × this))` (`affs/te/TileEntityContourInjector.java:366-368`, drawn from the buffer at `:92-93`), scaled by the interior count the key's name does not mention. `0` is floored back to the minimum of 1 — an active field never costs nothing; loaded at `affs/config/ModConfig.java:229-236` `[V]` |
| `entityImpactEnergyPerVelocitySq` | impact | `160.0` | Energy drained per unit of a non-projectile entity's inward speed-squared when it strikes a shell — the entity pricing multiplier, applied where an impact is priced (`affs/config/ModConfig.java:130-137` reads it from the config file; `affs/te/TileEntityFieldGenerator.java:776` and `affs/te/TileEntityContourInjector.java:478` apply it). `0` = an entity impact is priced at the per-impact base floor alone |
| `energyProjectileImpactEnergy` | impact | `10000` | The flat energy absorbing an ENERGY projectile (an `IEnergyProjectile`, e.g. a laser bolt) costs the field, scaled by the radiant strike-kind multiplier and floored at `shieldCollisionBaseEnergyCost` (`TileEntityFieldGenerator.java:773`, `TileEntityContourInjector.java:471`) `[V]`. `0` = such an impact costs the base collision cost only |
| `projectileImpactEnergyPerVelocitySq` | impact | `320.0` | Shield energy drained per projectile velocity-squared unit on impact. `0` = a fast round costs no more than a slow one |
| `explosionImpactEnergyPerResistance` | impact | `12.0` | Shield energy drained per explosion-resistance point for every block protected. `0` = an explosion is free to the wall |
| `minimumImpactEnergyCost` | impact | `1.0` | Floor on the shield energy any impact event that is actually blocked costs. `0` = a blocked tickle is free |
| `accumulatorBuffer` | buffers | `500000` | Bulk shield-energy reserve held by one shield accumulator block. Minimum `1` — an accumulator always holds something |

**There is deliberately no flag that switches this off.** Damage and wear advance the same stage
counter, so a switch here would be a switch that makes ships unkillable; `partsWearSystem`
gates wear where wear ACCRUES and may never gate a consequence. The ORDER of the two
rungs is the mechanic and is not configurable; where they sit is balance.

## Shields — the AFFS balance file

The shield network's balance lives in the vendored mod's own Forge `Configuration` file, read by
`ModConfig.load` at pre-init (`affs/config/ModConfig.java`, `AdvancedForceFieldSystem#preInit`) — not
in `StellurgyConfiguration`, and never synced across the wire: each side reads its own local copy of
the file. Every row is a tunable scalar with no disable semantics; the
mechanics they price are `20-subsystems/shields.md` MECH-SHD-05..07, MECH-SHD-09, MECH-SHD-14,
MECH-SHD-25 and the energy-containment unit's C32.

| key | section | default | what OFF/zero does |
|---|---|---|---|
| `shieldActivationThreshold` | shield | `0.5` | Fraction of coil capacity a dark field must reach before it lights; once lit it stays lit until empty (MECH-SHD-07). `0` = the field lights on any charge |
| `shieldEnergyResistanceBias` | shield | `0.5` | The network default of the energy-vs-physical resistance balance (MECH-SHD-16); a console's slider overrides and persists it per console |
| `shieldTierEfficiencyStep` | shield | `0.2` | Energy-efficiency step per emitter tier above Tier 0 |
| `emitterRechargeThroughputBase` | shield | `4000` | Per-tick shield-energy recharge of a Tier 0 emitter — the per-zone regeneration bottleneck no supply behind it can beat (MECH-SHD-05) |
| `emitterThroughputTierStep` | shield | `0.5` | Fraction of base throughput each tier above Tier 0 adds in the shared law `base × (1 + step × tier)` for emitter recharge, generator conversion and cable transport (MECH-SHD-05, MECH-SHD-22, INV-SHD-27), and the tier factor of the containment unit and plasma chamber |
| `emitterMaintenanceEnergyPerSurfaceArea` | shield | `12.0` | Passive holding cost — this × π × radius² per tick, the small draw of the two (MECH-SHD-06) |
| `cableThroughputPerTick` | shield | `20000` | Tier-0 base of one cable's per-tick transport cap, scaled by tier via `emitterThroughputTierStep` and by condition before binding the network edge — the limiter of last resort, deliberately above a single emitter's recharge base (INV-SHD-12, INV-SHD-28) |
| `generatorShieldBuffer` | buffers | `16000` | Shield-energy smoothing buffer inside a generator: a few ticks of FE→shield conversion, not a reserve |
| `generatorFeBuffer` | buffers | `16000` | Raw-FE intake buffer inside a generator; small so a generator cannot hoard FE |
| `emitterCoilBuffer` | buffers | `40000` | The emitter's field-hold coil; activation is a fraction of this value |
| `shieldCollisionBaseEnergyCost` | impact | `12.0` | Base shield cost of an entity collision the field actually blocks. `0` = collisions cost the shield nothing |
| `shieldCollisionMinDamageEnergy` | impact | `25.0` | Collision energy below this still blocks the entity but deals it no damage |
| `shieldCollisionDamagePerEnergy` | impact | `0.02` | Damage dealt to the entity per collision-energy unit above that threshold |
| `shieldStrikeAbsorptionRate` | weapons | `1.0` | Shield energy spent per unit of a cooperative strike's declared impact energy (MECH-SHD-14) |
| `shieldStrikeDamageToEnergyFactor` | weapons | `500.0` | Converts a cooperating weapon's damage value into declared impact energy when the source reports damage rather than energy |
| `containmentCoveragePerUnit` | containment | `18.0` | Square metres of chamber wall one tier-1 unit coherently supports — coverage is a count a player can place (C32-1); floor 1.0, so no config makes the estimate divide by it. The tier ladder runs through `emitterThroughputTierStep` above: one law, one owner |
| `containmentWallCapacityPerSquareMetre` | containment | `6780000.0` | Absorbed loading per square metre a tier-1 unit's wall holds; the chamber's cap is its WEAKEST unit's (C32-2). Calibrated so a one-core torch's rated absorbed share sits at 60% of it |
| `containmentMaintenancePerSquareMetre` | containment | `3.0` | Per-tick holding draw per square metre of field — tier-blind, the family's maintenance shape; `0` ⇒ holding is free |
| `containmentRecoveryPerUnit` | containment | `24000.0` | Per-tick shield-energy recovery of one unit at FULL loading, scaled by loading fraction and tier (C32-4); `0` ⇒ the store only drains |
| `containmentConversionPerTick` | containment | `16000` | FE→shield-energy conversion per tick — the FE-side leg of the draw; `0` ⇒ no FE becomes store |
| `containmentStorePerUnit` | containment | `500000` | The unit's own store, tier-scaled; the wall raises at `containmentActivationThreshold` of it and dies at zero |
| `containmentFeBuffer` | containment | `16000` | Raw-FE intake buffer — one tick of conversion, kept small so a unit cannot hoard FE |
| `containmentActivationThreshold` | containment | `0.5` | Fraction of the store the wall raises at — the family's activation hysteresis (MECH-SHD-07's shape) |
| `containmentWarningLoadingFraction` | containment | `0.9` | Loading fraction past which the unit argues (C32-5) |
| `containmentWarningStoreFraction` | containment | `0.25` | Store fraction below which the unit argues |
| `containmentWarningIntervalTicks` | containment | `200` | Chat cadence of the warning rung — it argues and never refuses |

## Ship meeting, space registration

| key | section | default | what OFF/zero does |
|---|---|---|---|
| `shipsCollide` | `ROCKET`, synced (`@ConfigProperty(needsSync = true)`, field `api/StellurgyConfiguration.java:632`) | `true` | Two craft no longer collide with each other and no `ShipCollisionEvent` is posted — they pass through each other; collision with terrain is unaffected (read once per physics step, `VS/mod/common/util/multithreaded/VSWorldPhysicsLoop.java` `collideAndSolve`; valkyrienskies INV-VSK-29, -30) `[V]`. Being synced, it is part of the join-time config packet's layout. |

**There is no `enableSpaceSubsystem` flag** (`PERFORMANCE`). Space registers on every server
(`SpaceSubsystem.shouldRegister` answers only "not already built", `space/SpaceSubsystem.java:202`)
`[V]`; a leftover key in a config file is not read. There is no way to boot a server with no space
worlds: `spaceCellPoolSize` has a floor of 1 (`api/StellurgyConfiguration.java:1050`), and hyperspace
registers beside the pool `[V]`. See C16 CLOCK-5.1.

The cell store's garbage collection and the entry anchor are server-only `PERFORMANCE` keys, read
imperatively in `loadPreInit` where the disk key equals the field name
(`api/StellurgyConfiguration.java:1136-1139`); none is `@ConfigProperty`, so none is network-synced.

| key | section | default | meaning |
|---|---|---|---|
| `spaceCellGcPolicy` | PERFORMANCE, server only | `both` | which rule the on-disk store of modified space cells collects by: `age` \| `count` \| `both` \| `never`. Parsed into `SpaceManager.GcPolicy` once at subsystem build (`space/SpaceSubsystem.java:269-272`); an unknown value is warned and answered as `both` (`space/SpaceSubsystem.java:803-814`) `[V]`. A cell with a ship parked in it is never collected — the manager asks the ship ledger, so the protection is derived, not a second flag |
| `spaceCellMaxAgeTicks` | PERFORMANCE, server only | `1728000` (tunable) | ticks since a stored cell's last visit before an `age`/`both` collection deletes it (`1728000` = 24 h at 20 tps); read into `SpaceManager.Config.maxAgeTicks` `[V]` |
| `spaceMaxStoredCells` | PERFORMANCE, server only | `4096` (tunable) | how many modified cells the store may keep before a `count`/`both` collection trims it, oldest first; read into `SpaceManager.Config.maxStoredCells` `[V]` |
| `spaceHomeSystemCoord` | PERFORMANCE, server only | `0,0,0` | the fallback home-system galactic anchor `sectorX,sectorY,sectorZ` a tier-2 entry uses when its launch planet has no placement in the universe registry; an absent or unparseable value answers the galactic origin (`space/ShipEntryController.java:355-362`) `[V]` |

## Craft lair population

| key | category | default | zero / meaning |
|---|---|---|---|
| `craftLairDensity` | World and Ore Generation, server only | `0.05` (tunable) | Acceptance chance per eligible belt: one lair per twenty eligible belts on average. Zero disables discovery, replacement and new reservations; already physical ordinary ships are retained. |
| `craftLairRefillTicks` | World and Ore Generation, server only | `168000` (tunable) | One replacement per seven Minecraft days of enabled deficit time. Zero never replenishes losses; full-stock time is not banked. |

Habitat and stock are explicit external data in `config/advRocketry/craft-lairs.json`; no configured
stock means no generated population. `CraftLairData#tick` applies both settings to the world-owned
records and their `CraftPopulation` law (ship-archetypes INV-CRAFT-05..07) `[V]`. The seeded-density
measurement is pinned by `CraftArchetypeTest#lairDensityUsesCanonicalSeededBeltDraws`; actual physical
sortie disablement requires the corresponding realization/lifecycle wiring.

## Physical driver power inputs

| key | category | default | meaning |
|---|---|---|---|
| `shipAiCoreCapacityFE` | `Ship drivers` | `10000` | AI controller battery capacity in FE; synchronized; provisional engineering input |
| `shipAiCoreOperatingFEPerTick` | `Ship drivers` | `10` | FE for each loaded, operational tick, including idle time; synchronized; provisional until power balance is set |

Both inputs are positive integers. They price operation, not the number of drones. The physical
driver layer contains no drone-count cap. An incomplete, unlinked or blocked core does not operate.
