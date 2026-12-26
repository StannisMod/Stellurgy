---
id: C1-nbt-persistence
covers: [all subsystem "State & persistence" sections]
confidence: high
---

# C1 — NBT persistence keys

Consolidates the NBT keys written by the mod against the "State & persistence" section of every
subsystem doc. The exhaustive key list is computed from the live tree by the coverage checker
(`docs/system/tools/check-coverage.py`), not stored here; this doc keeps the rules, the collisions
and the hazards.

NBT handed to a vanilla consumer retains that consumer's schema. In particular, the probe's explicit
spawner candidate is entity NBT consumed by `MobSpawnerBaseLogic#updateSpawner` and
`EntityList#createEntityFromNBT`, not a Stellurgy persistence root. Its arrangement protocol belongs
to `stellurgytest-probe-catalog`; constructing it does not allocate mod save keys. `[V]`

## Persistence model — why most apparent clashes are not clashes

The flight computer's private compound persists subsystem delegation in `commandWriters`, a
compound list whose rows hold `subsystem` and `writer` enum names. Restoration requires a
complete subsystem map and refuses unknown names or missing slots; it does not invent a writer
for incomplete data. This state is independent of `motionSlot`, so an empty order and its
authorized writer remain separate facts. Motion intent `kind` uses the shared `ShipVerb` names;
only motion-family words are admitted, including explicit-destination `BREAK_OFF`. `[V]`
(`TileAdvancedFlightComputer#writeToNBT`, `TileAdvancedFlightComputer#readFromNBT`,
`CommandDelegation#restore`, `MotionIntent#readFromNBT`).

Logical craft population owns a private compound containing `stock`, `active`, `folded`, ordered
`losses`, `lastTick`, `refillTicks`, `partialTicks`, `nextSerial` and `enabled`. Survivor `state` lives
inside its reservation, independently of the stock rows. The complete typed format and conserved
partition are [INV-CRAFT-05](../20-subsystems/ship-archetypes.md#logical-population);
`CraftPopulation#writeToNBT` / `#readFromNBT` preserve partial refill time, resources and identities,
and refuse contradictory data `[T]` (`CraftArchetypeTest#populationSaveContinuesTheSameStockAndPartialInterval`).
This codec does not itself install a world-save owner or realize a physical craft.
Every active/folded row writes `physicalState` (`UNBOUND`, `QUEUED` or `NAMED`) and, when associated,
the canonical durable UUID string in `ship`. A queued/named row requires a UUID; folded survivors
are unbound and retain an existing UUID for their next departure. A UUID is unique across both
partitions and across the enclosing lairs. Missing phases, invalid combinations and duplicate
physical identities are refused (`CraftPopulation#readSorties`, `#validateSavedPartition`,
`CraftLairData#readFromNBT`) `[V]`. These fields are changed in place within the unreleased format.

The overworld `WorldSavedData` named `stellurgy_craft_lairs` owns the enclosing `lairs` list. Each
entry contains the canonical `galacticCoord` representation plus its complete `population` compound.
Duplicate sites, missing coordinate fields and partial population records refuse the candidate load;
the previous live map is preserved. `CraftLairData#readFromNBT` / `#writeToNBT` own that outer codec,
with the population handoff pinned by `CraftArchetypeJointsTest#savedLairHandsThePopulationItsSurvivorsAndPartialRefill`
(ship-archetypes INV-CRAFT-07) `[T]`.
Vanilla `MapStorage#getOrLoadData` can catch a decoder exception and return an unread instance.
`CraftLairData#get` checks successful decoding before returning that existing instance to its
callers; it refuses an empty replacement `[V]` (`CraftLairData.java:43`). The native
`CraftLairPersistenceTest#generatedLairsUseNoExtraSlotAndSurviveARealRestartWithTheirLosses`
enters this handoff through the real compressed file and a new server boot.

The energy-containment unit persists one private compound — `seStore`, `wallUp` and the five
`gauge*` reads the GUI shows — and the SAME compound doubles as its client update tag
(`getUpdateTag` returns `writeToNBT`), so the gauges cross the wire with the store they read
from; the read clamps the store and every gauge at zero rather than trusting a hand-edited
save. The torch's tile and the chamber's wall block persist nothing of the chamber at all: a
chamber IS blocks, so the scan re-reads the world on load, and the torch's uncollected heat is
dropped at save with a debug line — heat the loop never collected was never the loop's.
`affs/te/TileEntityContainmentUnit#writeToNBT`/`#readFromNBT`, `tile/TilePlasmaTorchPart#readFromNBT` `[V]`.

Minecraft hands every persistence root its **own private `NBTTagCompound`**: one per
`TileEntity` (`writeToNBT`), one per `Entity` (`writeEntityToNBT`), one per `ItemStack`
(the stack tag), one per `WorldSavedData`, one per nested sub-tag a class allocates. Two
tiles that both write `state` write into two different compounds that never meet on disk.

A helper's name does not determine its storage boundary. `TileMultiBlock.writeToNBT/readFromNBT`
calls the virtual `writeNetworkData/readNetworkData` helpers too, so their subclass fields can be
both saved and synchronized. The terraformer's `selected` radio option follows this path; its
`oofluid` flag is written, then explicitly reset after the disk read. Determine persistence from
the complete entry-point call path and any subsequent reset, rather than the helper's name.

Therefore a key is a **collision only when two *unrelated* owners co-write it into the
*same* compound**. In this codebase that happens in exactly three structural ways:

- *shared stack tag* — several item / util / capability classes read-modify-write
  the *same* stack's root tag (e.g. a space-suit chest).
- *delegated co-write* — one class calls another's `writeToNBT(sameCompound)`, so both
  key-sets land in one compound. Live case: `SpaceStationObject.writeToNBT` calls
  `properties.writeToNBT(nbt)` (`SpaceStationObject.java`), merging all `DimensionProperties`
  keys into the station compound.
- *global SavedData* — `DimensionManager`, `SpaceObjectManager`,
  `WirelessNetworkSavedData`, `PlanetWeatherSavedData` each own one process-wide compound.

Everything else in the `id` / `state` / `redstoneState` / `x,y,z` / `pos` / `dimId`
fanout is **N distinct private compounds**, disambiguated below. This is stated in-repo at
`multiblock-machines/orbital-laser-drill.md`, `satellite.md`,
`space-stations/object-model.md`.

**Scope note:** a plain key scan also matches non-persistence names — config
field names (`minDimension`, `orbitHeight`, `lavaCentrifugePower/Time`, `stationClearance`,
`dataBusBigMultiplier`, `blackListVanillaBiomes`, `generateVanillaStructures`,
`transBodyInjection`, `resetPlanetsFromXML`, `ResetOnlyOnce` → **C4**), lang keys
(`tooltip.stellurgy.*` → **C7**), vanilla/mixin gamerule + reflection names
(`doDaylightCycle`, `doWeatherCycle`, `forge.test.client`), and packet-only fields
(`pressure` — an int —, `breathable`, `warning`, `holds` in `PacketAtmSync`; `yLevel` — the
holo-projector's layer choice, decoded into `PacketItemModifcation`'s payload compound and never
persisted under that name → **C2**). It also
matches the vendored AFFS `Configuration.getInt/getFloat` calls, whose names are config keys not
NBT keys (`accumulatorBuffer`, `explosionImpactEnergyPerResistance`, `minimumImpactEnergyCost`,
`projectileImpactEnergyPerVelocitySq` → **C4**). They are excluded from the persistence
analysis but listed here so contract coverage counts them as owned.

## Disambiguation — the high-fanout keys

| key | co-owners (distinct compounds unless noted) | verdict |
|-----|----------|---------|
| `id` | `StellarBody` (star id), `SpaceObjectBase`/`SpaceStationObject` (station id), `TileOrbitalRegistry`/`TileGuidanceComputer`/`TileDockingPort`/`TileLandingPad`/`TileWarpController` (registry/link ids), `StorageChunk` (per-tile sub-tag), `ItemOreScanner`/`ItemAirUtils` (stack), `TilePlanetSelector`, `TileRocketMonitoringStation`, `TileRocketAssemblingMachine` | **no clash** — every use is a private TE/entity/item/star compound or a list sub-tag |
| `state` | 12 tiles (oxygen vent, fueling, fluid/rocket loader, monitoring, astrobody, railgun, altitude/gravity controllers, holographic selector, transceiver) each in own `writeToNBT` | **no clash** — 12 private tile compounds; semantics = "redstone/machine state" per tile |
| `redstoneState` | 9 tiles, own compounds | **no clash**; enum-ordinal hazard → see risks |
| `x` `y` `z` | `DimensionProperties` (sub-tags), `EntityElevatorCapsule` (entity), `ItemStationChip` (stack), `SpacePosition`/`StorageChunk` (sub-tags), `RocketEntityProvider` (waila render, not persisted) | **no clash** — coordinate triples inside separate compounds |
| `dimId` | `SatelliteBase`/`ItemSatelliteIdentificationChip` (sat id-chip stack + props), `TileOrbitalRegistry`, `ItemLinker` (linker stack) | distinct compounds; the linker's names the bound master's dimension, `-1` = unset |
| `dimid` (lower) | `EntityElevatorCapsule`, `ItemStationChip` | distinct from `dimId`; **casing SSOT smell** (see risks) |
| `pos` | `EntityRocket` (entity), `SpaceStationObject` (list sub-tags), `TileGuidanceComputer`, `TileMicrowaveReciever` | no clash |
| `name` | `DimensionProperties` **owns top-level** `name` in the delegated-co-write station compound; `StellarBody`, `ItemIdWithName`/`ItemStationChip` (stack), `TileLandingPad`/`SpaceStationObject` (list sub-tags `pos.getName()` at `:750`, not top-level), `NBTHelper` (generic) | no clash — station's own `name` writes are list-scoped, not top-level |
| `mode` | `ItemJetpack` (stack), `TileWirelessTransceiver`, `TileOrbitalLaserDrill` | no clash |
| `data` | `SatelliteData` vs `TileSatelliteTerminal` — nested `DataStorage`, distinct scopes, no clash (`satellite.md`); `EntityRocket`, `DataBlockProvider` | no clash |
| `weight` | `SatelliteProperties`/`ItemSatellite` (props, read through `ISatelliteIdItem.propertiesOf`), `ItemSatelliteIdentificationChip` (stack) | no clash |
| `mass` | `StatsRocket`, `StorageChunk` — the key is `mass` because tier-1 is denominated in kilograms | no clash |
| `type` | `PacketAtmSync` (wire, not saved), `SpaceObjectManager` (saved), `DataBlockProvider` | mixed wire/save; distinct compounds |

## Consolidated inventory by owning compound

Each block = one owner (one private compound, or shared-stack-tag/2/3 as noted). Keys are contractual
unless the owning subsystem doc tags them `tunable`/balance. Read-default and migration
notes are called out only where they carry risk (full risk table below).

**dimension-planets** — `DimensionProperties` (own compound, also merged into station via delegated-co-write):
`name`, `fillBlock`, `fillBlockMeta`, `oceanBlock`, `oceanBlockMeta`, `air` (the atmosphere's
composition), `originalAtmosphereDensity`, `avgTemperature`, `gravitationalMultiplier`, `orbitTheta`,
`orbitPhi`, `orbitalDist`, `baseOrbitTheta`, `rotationalPeriod`, `rotationalPhi`, `sealevel`,
`skyColor`, `fogColor`, `sunriseSunsetColors`, `colorOverride`, `starId`, `parentPlanet`,
`childrenPlanets`, `satallites`, `isNative`, `isGasGiant`, `isRetrograde`,
`hasRings`, `hasRivers`, `ringColor`, `ringAngle`, `genType`, `biomeNames`,
`craterBiomeNames`, `craterWeights`, `craterOres`, `craterFrequencyMultiplier`,
`geodeOres`, `geodeFrequencyMultiplier`, `volcanoFrequencyMultiplier`, `laserDrillOres`,
`laserDrillOresRaw`, `canGenerateCraters`, `canGenerateGeodes`, `canGenerateStructures`,
`canGenerateVolcanos`, `canGenerateCaves`, `albedo`, `climateChanges`, `terrainSource`,
`terrainWorldType`, `terrainTemplate`, `terrainGeneratorOptions`,
`acidicRain`, `artifacts`, `beaconLocations`, `weights`, `icon`, `peakInsolationMultiplier`,
`peakInsolationMultiplierWithoutAtmosphere`, `target_sea_level`(dead), `rainMarker`/`thunderMarker`,
`rainStartLength`/`rainProlongationLength`/`thunderStartLength`/`thunderProlongationLength`,
`locallyKnownPlanets` (int array, **written only when non-empty** - what THIS body has learned,
additive over the global set).
`DimensionManager` (**global-SavedData** global): `spaceObjects`, `starSystems`, `dimList`, `stat`,
`hasReachedMoon`, `hasReachedWarp`, `nextSatelliteId`, `prevVersion`.
`TerraformingRecord` (`WorldSavedData` `stellurgy_terraforming`, per planet world):
`fullyGeneratedChunks`, `fullyBiomeChangedChunks`, `terraformingProtectedBlocks` — not part of
`dimList`.

**space-stations** — `SpaceStationObject`/`SpaceObjectBase` (**delegated-co-write** compound, shared with
DimensionProperties above): `id`, `posX`, `posY`, `posZ`, `altitude`, `spawnX`, `spawnY`, `spawnZ`
(the object's paste centre — the position its storage chunk pastes into the space dimension
centred on; both classes write the triple into their own compound, `SpaceObjectBase.java:258-260`,
`SpaceStationObject.java:715-717` `[V]`),
`rotationX`, `rotationY`, `rotationZ` (the station's orientation about each axis —
`SpaceObjectBase.java:261-263` write, `:278-280` read, and `SpaceStationObject.java:726-728` write,
`:792-794` read for the same keys), `deltaRotationX`/`deltaRotationY`/`deltaRotationZ` (the station's angular
velocity per axis, `SpaceObjectBase.java:265-266` and `SpaceStationObject.java:730-731`),
`launchposX`/`launchposY`, `isAnchored`,
`created`, `occupied`, `autoLand`, `direction`, `destinationDimId`, `fuel`, `orbitalDistance`,
`targetOrbitalDistance`, `targetGravity`, `targetRotationX`/`targetRotationY`/`targetRotationZ`
(the commanded rotations per hour, `SpaceStationObject.java:724-725`), `knownPlanets`,
`transitionEta`, `numPlayers`, `spawnPositions`, `warpCorePositions`, `dockingPositons`.
`SpaceObjectManager` (**global-SavedData**): `spaceContents`, `expireTime`, `nextInt`, `numPlayers`,
`nextStationTransitionTick`. `TileOrbitalRegistry`: `id`, `tab`, `anchored`, `buttonSat`,
`buttonStation`, `freePads`, `generatesData`, `mobile`, `orbitingBodyId`, `powerGen`,
`registryKey`, `satCache`/`stationCache`, `satDimId`, `scanNonce`, `selectedSatId`,
`selectedStationId`, `lastSatButton`/`lastStationButton`, `maxData`.

**rocket-entity** — `EntityRocket` (entity compound): `data`, `pos`, `loc`, `infrastructure`,
`satallite`, `orbit`, `flight`, `selection`, `destinationDimId`, `lastDimensionFrom`,
`drainOwedFuel`/`drainOwedOxidizer` (the fraction of a millibucket the drain still owes, C10 STAT-33),
`inSpaceFlight`, `motionX`, `motionY`, `motionZ` (the entity's own velocity, restored on load so a
coasting rocket resumes its flight instead of stopping — `EntityRocket.java:3301-3303` write,
`:3226-3228` read) `[V]`, `up`/`down`/`left`/`right`, `flightMode`, `DataType`,
`stellurgyRocketTransferGrace`, and Free-Flight v2 set (`flightAssistOn`, `ffHasLeftGround`,
`ffLiftoffTargetY`, `ffQuatW`/`ffQuatX`/`ffQuatY`/`ffQuatZ` (the free-flight attitude quaternion —
written unconditionally as the source of truth, the Euler angles being derived,
`EntityRocket.java:3310-3313`; loaded as one unit behind the `ffQuatW` guard — absent means the
upright identity, `EntityRocket.java:3234-3239` [V]), `ffFwd`/`ffStrafe`/`ffVert`/`ffPitch`/`ffYaw`/
`ffRoll`/`ffBrake`/`ffCut`, `faSetpointFwd`, `faSetpointRight`, `faSetpointUp` (the FA velocity
setpoint in the rocket's own forward/right/up axes; a missing key reads as zero, the hover intent —
`EntityRocket.java:3318-3320` write, `:3257-3259` read) `[V]`, `rcs_mode`, `rcs_mode_cnt`).
`EntityStationDeployedRocket`: `gas`, `fwd`, `launchX`/`Y`/`Z`, `AlaunchX`, `AlaunchY`,
`AlaunchZ` — the departure position written twice: floored to an int triple, and exact as doubles
(the point the coasting and hover motion is anchored to, set from the spawn position;
`EntityStationDeployedRocket.java:542-548` writes both, `:600-607` reads them) `[V]`.
`plannedHarvestMb`(dead). `EntityElevatorCapsule`: `x`/`y`/`z`, `dimid`, `dstDimid`, `srcDimid`,
`srcLoc`/`dstLoc`, `motionDir`. `EntityItemAbducted`: `Item`, `Age`, `Lifespan`.
`TileGuidanceComputer`: `id`, `pos`, `landingx`, `landingy`, `landingz` (floats, world
coordinates — the landing point a rocket is aimed at in its destination dimension; the fallback a
station destination or an asteroid chip names, `TileGuidanceComputer.java:551-553` `[V]`),
`destDimId`, `stationMapping`.
`EntityHoverCraft`: `up`/`down`.

**rocket-assembly** — `TileRocketAssemblingMachine`: `id`, `status`, `building`, `bb`, `bytes`(via),
`minX`/`minY`/`minZ`, `maxX`/`maxY`/`maxZ` (the scanned rocket's bounding box, doubles,
`TileRocketAssemblingMachine.java:1152-1156` write, `:1197-1198` read), `pwr`, `tik`, `scanTime`, `scanTotalBlocks`,
`infrastructureLocations`. `StorageChunk` (own compound + per-tile sub-tags): `id`, `mass` (kg),
`xSize`/`ySize`/`zSize`, `idList`, `metaList`, `tiles`, `hasServiceMonitor`, `x`/`y`/`z` (cells),
`damageLayer` (the blob's block-damage stages, written by `DamageLayer`; absent = an undamaged blob).

**infrastructure-tiles** — fueling/loader/monitor tiles: `state`, `redstoneState`,
`inputRedstoneState`, `inputstate`, `bytes`, `status`,
`statuses`, `chipEjected`, `was_powered`, `abortReason`, `missionID`, `missionDimId`,
`lastFuelCap`/`lastOxCap`, `lastStatusTick`, `uiStatus`, `repairInv`, `initialPartToRepairCount`,
`assemblerPoses`/`partsProcessing`/`statesProcessing`.
The master reference is written two ways: the fueling station persists it as the `masterPos` int
array (`TileFuelingStation.java:666`, read `:678-681`), the monitoring station as the flat ints
`masterX`, `masterY`, `masterZ` (`TileRocketMonitoringStation.java:718-720`, read back only when
`masterY` is present and above `-1`, `:689-694`) — one concept, two encodings, distinct compounds
`[V]`. The per-side selector state of the loaders and the gravity controller is `BDFstates`, a
six-byte array indexed by `EnumFacing` ordinal holding the state each side's GUI button has cycled
to; the libVulpes `BlockDirectionFunction` owns the codec (`libvulpes/util/BlockDirectionFunction.java:35`,
`:39-40`), and it lands flat in each user's tile compound (`TileRocketLoader.java:388`,
`TileRocketFluidLoader.java:359`, and the gravity controller through the `TileMultiBlock`
`writeNetworkData` delegation, `TileAreaGravityController.java:463`) `[V]`.
The jettison port (an item hatch) adds
`ticksSinceAttempt` — ticks since it last tried to throw its slot overboard, its own counter rather
than a world-clock modulo so ports aboard one ship do not all wake in the same tick — and
`obstruction`, the distance in blocks to the first thing in the door's way, 0 meaning clear
(`TileJettisonPort.java:103-113` `[V]`).

**multiblock-machines** — energy tiles: `amtPwr`, `canRender`, `completeStructure`, `numPanels`,
`powerMadeLastTick`, `masterOffset` (native part pointers: packed BlockPos relative to the part;
absent = no master), `slot`, `items`, `savedHatchInv`. `completeStructure` and `canRender` are
written into every multiblock machine's compound by the libVulpes `TileMultiBlock` base — whether
the structure is fully formed, and whether the formed machine renders as one
(`libvulpes/tile/multiblock/TileMultiBlock.java:588-589`, read `:597-598`) `[V]`.
Gravity/railgun: `state`, `redstoneState`, `radius`, `bytes`,
`gravity`, `currGravity`, `progress`, `minTfrSize`/`minTransferSize`, `fireStatus`.
Astrobody: `researchingAtmosphere`, `researchingDistance`, `researchingMass` (which researches the
processor runs; **written to disk but read only from the network sync** — see the dead-key table),
`atmosphereProgress`/`distanceProgress`/
`massProgress`; reduction half — `reductionStatus` (the last Reduce press's verdict, lower-cased;
empty before the first press) and `reductionLines` (`NBTTagList` of the report's lines, one string
tag per line), persisted AND network-synced so an open screen keeps the readout (planetary-data
MECH-MBM-37). Observatory: `io`, `lb`/`ls`/`pb`/`ps`, `button`/`lastButton`, `printedButtons`,
`printedSetSeed`, `lastSeed`/`lastType`, `isOpen`/`openProgress`, `viewableDist`, `en`;
region-survey half — `regionScan` (a nested `RegionScan`: `distCells`/`stride`/`start`/
`stepDeadline`/`cellsDone`/`cellsPerStep`/`ticksPerStep`, plus EITHER `cone` — a nested `ConeWalk`
of `apex`/`dx`/`dy`/`dz`/`halfAngle`/`reachCells`/`stride` — OR the box radar's `min`/`max`; the two
shapes are exclusive and which key is present is what says which one it is), `scanDirection`,
`scanDistance` (in STEPS of one star's territory), `scanPassive`, `scanWholeSystem` (whether a
detection is followed to the system's bodies or only its address is written; ABSENT reads as true),
`lastScanDiscoveries`, `lastScanObscured` (how many of the last survey's looks a
cloud stood in the way of — the crystal still gained their coordinates, and the operator is told
which), plus network-only `scanStepLy` (what
one step is worth in light years — derived server-side and synced, never persisted to disk).
`distCells`+`stride`: a survey's reach is a length and its stride is a territory, and a sweep in
flight must come back looking at the same region. `cone` persists because the survey is a POINTING
rather than a box: a reloaded survey that had forgotten where it was aimed FROM would quietly
resume over other sky.
Orbital-laser-drill — persisted (`TileOrbitalLaserDrill#writeToNBT`/`#readFromNBT`,
`TileOrbitalLaserDrill.java:618-660`): `laserX`, `laserZ` (the beam head's current column, X and Z),
`CenterX`, `CenterY` (the pattern's centre), `mode`, `jammed`, `radius`, `numSteps`, `prevDir`,
`voidCobble`. Its other names are wire decode keys that never reach disk:
`readDataFromNetwork` builds them into a scratch tag from the packet's raw ints and
`useNetworkData` reads them back — the beam head's live column (`currentX`, `currentZ`), the
pattern centre a screen just asked for (`newX`, `newZ` — the request the persisted `CenterX`/`CenterY`
then records), the running and terraforming flags (`isRunning`, `terraformingstatus`)
(`TileOrbitalLaserDrill.java:239-262`, `:280-339`) `[V]`. Terraformer/elevator:
`selected`, `oofluid`, `tether`, `dstDimId`, `dstPos`, `mode`, `radius`. Chemical reactor:
`display`, `Lore`.

**atmosphere-oxygen** — `TileOxygenVent`: `state`, `redstoneState`, `isSealed`, `trace`,
`allowtrace`, `airState` (compound of `n2`/`o2`/`co2`/`airK`, the zone's gas contents and its
TEMPERATURE in thousandths of a kelvin, written by the shared `SealedZone` — the zone's shape is
rebuilt from the world on load but its contents are not derivable from blocks; absent `airState` = the
zone starts with the air around it, and an absent `airK` inside one reads as AMBIENT rather than
as zero).
`TileVentilationPort`: `airState` (the same compound, through the same `SealedZone`), `zonePriority`
(the zone's network priority, clamped to -1..1 on read), `isSealed` (update tag only, as the vent's).
`TileCO2Scrubber`: `co2Unpaid` (a LONG — CO2 absorbed since the cartridge last paid a charge, below one
charge's worth; saved so a reload neither forgives nor double-charges it; absent = 0).
`TileAirRecirculator`: `carbonBuffer` (a LONG — sub-item carbon owed; persisted so an unload neither rounds
the machine's output up nor drops it), `opTicks` (ticks since it last acted — its own cadence, not
a world-clock modulo).
`TileHeatChiller`: `heatStored` (the machine's own share of its hot loop's energy — a chiller is a lump
of metal in contact with the coolant, so it carries thermal mass without being a network member).
`TileHeatLoopBlock` (pipe, accumulator, radiator): `heatStored` (`long`, this block's share of its loop's
energy — a loop has no durable name to be saved under, so the energy is written down per block and
a split divides it correctly for free).
`TileHeatRadiator` adds `heatSinkClosed` (`boolean`, whether this cell has been shut for silent
running — a ship left dark comes back dark, because a state the pilot chose and is paying thermal
mass for may not be undone by a chunk reload).
**Zone air** (`AirState`, written by `TileOxygenVent` under `airState`): `gases` — an NBTTagCompound of SUBSTANCE NAME → partial pressure, written as a LONG in billionths of an atmosphere — plus `airK` (temperature, milli-kelvin). A gas the running game does not know is DROPPED on read rather than mapped to a substitute — a pack that removed a substance did not mean "replace it". Gas names are registry ids and are permanent (C3).
`TileGasSeparator`: `combining` (direction of the mode toggle), `opTicks`. `TileAtmosphereDetector`: `assertion` (the STATEMENT about the air it watches, by enum name so that inserting one in the middle cannot re-point every detector already placed; an unknown one reads as "is it breathable", the harmless default a fresh detector starts on); a statement rather than an atmosphere name, so a player's wiring is not a function of the mod's vocabulary. `ItemSpaceArmor`/`ItemSpaceChest`
(stack, **shared-stack-tag**): `display`, `color`, `air` (dead).

**shields** — the vendored AFFS shield network (`20-subsystems/shields.md`). Every tile writes its own
private compound, and most keys are REPLICATED rather than merely saved: each tile's `getUpdateTag`
returns its own `writeToNBT` output, so the save keys double as the client-sync wire format
(`TileEntityShieldConsole.java:491-499`, `TileEntityShieldCable.java:277-291`,
`TileEntityFieldGenerator.java:932-940`, `TileEntityShieldGenerator.java:236-244`,
`TileEntityContourInjector.java:566-580`, `TileEntityAdminEnergySource.java:86-95`) [V].
`TileEntityFieldGenerator` (the emitter): `effectiveRadius` (the PROJECTED radius — the declared
radius scaled by the emitter block's damage stage, shields MECH-SHD-21; replicated because the client
cannot derive the shrink itself, read back clamped between the minimum and the declared radius, absent
= the declared radius), `fieldPowered` (the hysteretic lit state, MECH-SHD-07), `shieldDrainPhase`
(where in the 20-tick maintenance cycle the emitter is, clamped 0..19 on read),
`shieldReceivedThisTick`, `shieldConsumedThisTick` (per-tick telemetry, floored at 0 on read)
`TileEntityFieldGenerator.java:898-930` [V]. `TileEntityShieldGenerator`: `feReceivedThisTick`,
`feConsumedThisTick` (raw-FE intake and conversion per tick), `shieldProducedThisTick`,
`shieldExtractedThisTick` (shield energy produced into the generator's small buffer and pulled out of
it by the solve) — all floored at 0 on read `TileEntityShieldGenerator.java:212-234` [V].
`TileEntityShieldConsole`: the mirrored last-solve readout — `networkConnected`, `cableCount`,
`generatorCount`, `sourceAvailable`, `sinkRequested`, `cableCapacity`, `deliveredFlow`,
`saturatedCables`, `consumptionPerTick`, `bottleneckUtilizationPermille` — plus
`shieldEnergyResistanceBias`, which is NOT a readout but this console's own setting: persisted here,
re-seeded into the network on every rebuild (`ShieldNetworkManager.java:26-38`), read back clamped to
0..1 with the config default when absent, and deliberately kept when the network goes away — every
other field describes a network that is gone, while the bias must survive to seed the next one
(`TileEntityShieldConsole.java:162-204`). `networkConnected` is asserted through the
key itself by `ShieldConsoleReportsCollapseTest#aConsoleStopsReportingANetworkThatLostItsLastSource`
(its `console-info` probe reads the tile's `writeToNBT` output, `CombatVerbs.java:1010-1019`) [T]; the
rest `TileEntityShieldConsole.java:431-489` [V]. `TileEntityShieldCable`: the same solve report from the
cable's side, `component`-prefixed — `componentConnected`, `componentStatus` (a status CODE, 0..5:
disconnected / source-limited / sink-limited / cable-limited / balanced), `componentCableCount`,
`componentSourceCount`, `componentSinkCount`, `componentSourceAvailable`, `componentSinkRequested`,
`componentCableCapacity`, `componentDeliveredFlow`, `componentSaturatedCables`,
`componentBottleneckUtilizationPermille`, `componentAnchorX`, `componentAnchorY`, `componentAnchorZ`
(the solve's root; the ORIGIN sentinel when the network has none, `TileEntityShieldCable.java:126-128`)
and `componentBottleneckX`,
`componentBottleneckY`, `componentBottleneckZ` (the busiest cable). Unpacked into fields rather than
kept as the state object because the client half of this tile has no network to read — only the
fields it was sent. `TileEntityShieldCable.java:232-275` [V]. `TileEntityContourInjector` (the contour
field — a closed frame of contour blocks around its own interior, not an emitter network):
`shieldBuffer` (the injector's own shield-energy store, clamped to its 200 000 maximum on read),
`fieldActive` (the contour field is up), `shieldReceivedThisTick`, `shieldConsumedThisTick` (per-tick
telemetry — the same key names as the emitter's, in a different private compound)
`TileEntityContourInjector.java:537-564` [V]. `TileEntityAdminEnergySource` (the creative FE source):
`feTransferredThisTick` (how much it pushed into adjacent receivers this tick, floored at 0 on read)
`TileEntityAdminEnergySource.java:73-84` [V]. The network topology itself is persisted nowhere — it is
rebuilt from the world's blocks each session (shields, State & persistence) [V].

**satellite** — `SatelliteData`: `data`, `maxData`, `lastActionTime`.
`SatelliteBiomeChanger`: `biomeId`, `biomeList`, `posList`. `SatelliteWeatherController`/
`ItemWeatherController` (**shared-stack-tag** stack): `floodlevel`, `mode_id`, `last_mode_id`.
`SatelliteMicrowaveEnergy`: `teir`. `TileTerraformingTerminal`: `blockpertick`, `powergen`,
`sat_power_per_tick`, `randomblocks_per_tick`, `was_enabled_last_tick`. `TileSatelliteTerminal`: `data`,
`outcome` (byte, the ordinal of its last try's outcome), `readout` {`satellite`, `journalNext`, `readingsNext`, `differentialNext` (long all-time differential cursor,
`TerminalReadout.java:513` / `TerminalReadout.java:627`), `dropped`,
`rows` [{`tick`, `phase`, `kind` (byte ordinal; `DIFFERENTIAL` = 4), `count`, `slot`, `rate` — absent for a
failure or absent dose, `mode` - byte, a reading's instrument mode, absent for a failure (C35 SEG-2),
`protonRate`, `electronRate` — present together for measured components, `north`, `east` — radians, the place
under the satellite at `tick` (satellite INV-SAT-41); on `DIFFERENTIAL` rows also `residual`, `rangeLimit`,
`uncertainty`, `xG`, `xE` (doubles: s^-2, s^-2, s^-2, s^-4 m^-2, T^2 m^-2) and `overrange`, `rescued` (booleans),
`TerminalReadout.java:531-564`, read by `TerminalReadout.java:574-587`}], `probeRows`
[the same row shape read back with `fromProbe` true, holding a held flight recorder's journal, dose and
differential rows whole including `rescued` and `overrange`, placed by `holdRecord` (`TerminalReadout.java:325-358`),
round-tripped together with `rows` and `differentialNext` on both save and routine updates
(`TileSatelliteTerminal.java:606-623`, `TileSatelliteTerminal.java:634-644`)], `aggregates` and
`probeAggregates` [{`region`, `mode`, `n`, `sum`, `squares`} — one source's never-sliding per-region folds,
the satellite's and the probe's each (readout C35 SEG-3)], `last` {`received`, `lost`,
`parts`, `readings`, `missed`, `power`, `aboard`, `capacity`}}.
The terminal also holds `equipment` from its last valid contact: `satellite`, `confirmed`,
`body`, `bodyName` when known, `orbit`, `stepTicks`, `since` when known, `shielded` when known and `parts`
[{`slot`, `item`, `meta`, `count`}]. Its `archive` holds `identityMost`/`identityLeast`,
`nextId`, `version`, `series` [{`id`, `savedAt`, `satellite`, `readout` (active rows only),
`equipment`}]. `archiveVersion`, `archiveIdentityMost`/`archiveIdentityLeast` and
`archiveResult` accompany live state. Routine chunk/update packets omit the archive body;
explicit viewer requests return it in update type 1. An unreceived/stale client body
is unknown (`archivePending` when serialised), not an empty archive. `[V]`
`TileSatelliteTerminal#writeToNBT/getUpdateTag/onDataPacket`, `SatelliteSeriesArchive#writeToNBT/readFromNBT`.
The builder's twelve logical positions still persist through its five-slot backing
inventory plus the chassis' seven-slot `inv`; the inaccessible pending position is
not exposed to sided automation. Preparation frames are transient update type 2,
not world state: `request`, `capturedTick`, `readiness`, `requested` (stack), optional
`chassis`/`parts` [{`slot`, `stack`, `functioning`}], `occupiedModules`, configured
`massKg`/`shieldMassKg`, `shielded`, `protonFactor`/`electronFactor`, the assembled hardware's
budgets `generationFePerTick` and `dataCapacity` (power generation and data capacity), `storageFe`
(the FE-storage budget, `ProbePreparation.java:65`) and `workingDrawFePerTick` (the known operating draw — upkeep plus the
payload's own, written only when the assembled satellite type is known); `matches`, `unindexed`,
`selectedRecipe`, `recipe`.
A recipe contains `kind`, `draws`, optional `controller`/`timeTicks`/`powerFePerTick`/`gridWidth`/
`gridHeight` (a shaped recipe's grid; the ABSENCE of `gridWidth` is what says shapeless)/`batches`/`surplus`, `inputs` [{`emptySlot`?, `variants` [{`stack`, `matchTags`,
`stockKnown`, `owned` when known, `needed` for a fixed-output request}]}], `fluids`,
`outputs` [{`stack`, `probabilityPerDraw`?}], and an optional static crafting `recipe` id.
Missing unknown quantities are not encoded as zero.
Only replies matching the client's current request are applied. Inspection failure
is an explicit `error` key. `[V]` `ProbePreparation#capture`, `ProductionRecipeQuery#find/Process#snapshot`,
`TileSatelliteBuilder#useNetworkData/onDataPacket`.
`SatelliteDosimeter`: `readings` {`readings` [{`tick`, `phase`, `rate`?, `protonRate`?,
`electronRate`?}], `dropped`} and `differential` {`entries` [{`tick` (long), `phase` (double radians),
`overrange` (boolean), `residual`, `uncertainty`, `rangeLimit`, `xG`, `xE` (doubles), `control` (string),
optional `record` (measurement record compound, written only when `record != null` and absent on overrange),
`dropped` (long), `tripped` (boolean)}. The dose sum is derived from the two measured components when
they are present. A total-only probe observation does not assert a component ratio; zero-valued measured
components remain distinct from absence. An absent `differential` compound reads as an empty untripped stream;
`DifferentialReadings.readFromNBT` clears retained entries first and appends stored entries directly,
restoring stored `dropped` and `tripped` rather than recomputing them (`SatelliteDosimeter.java:80-88`,
`SatelliteDosimeter.java:91-95`, `DifferentialReadings.java:120-143`, `DifferentialReadings.java:150-162`). `[V]`
`DoseReadings.writeToNBT` `DoseReadings.java:97-114` (writers; readers reconstruct the same observation).

**first-probe** — the record (`ProbeRecord`): `orbit` {the satellite orbit's keys}, `sidereal`,
`turnAtZero`, `journal`, `readings` (the satellite journal's and readings' keys), `diedAt` (absent while the
probe outlived its record), optional `differential` {the differential stream compound above} and `rescued`
(boolean `true`) — written only when non-null / true on snapshot rescue records and omitted by `lived` records,
reading back as `differential == null` and `rescued == false` when absent (`ProbeRecord.java:166-191`, `ProbeRecord.java:193-207`, `ProbeRecord.java:141-164`) — and beside it `pack`
{`notes` [string], `readings` [{`tick`, `rate`}]}. Held as `record` by `TileProbeWreck` and by a flight
recorder's stack. `ProbeFall` (global storage, name
`stellurgyFirstProbe`): `firstLogin`, `phase` (byte ordinal), `laid`, `fall` {`dim`, `entry`, `landing`
(packed `BlockPos`), `heading`, `radius`, `gravity`, `atmosphere`, `line`, `player`, `record`}.
`TransmitterRegistry` (per world, `stellurgyTransmitters`): `transmitters` [long, packed `BlockPos`].

**api-public** — `StatsRocket` (`rocketStats` sub-tag): `thrust` (newtons, a LONG — one nuclear core rates
4.9e7 N, so an int saturated at a few dozen cores), `mass` (kg), `drillingPower`,
`passengerSeats`, `dynStats`, `engineLoc`, `workingFluid`, `fuelFluid`, `oxidizerFluid`,
`playerXPos`, `playerYPos`, `playerZPos` (the pilot seat's position in the rocket,
`StatsRocket.java:881-882`, `:962-963`) `[V]`, the counted propellant pools `fuelMonopropellant`,
`fuelBipropellant`, `fuelOxidizer`, `fuelNuclearWorkingFluid`, `fuelIon`, `fuelWarp`,
`fuelImpulse` (mB of each tank role's propellant aboard) with the capacity twin of each —
`fuelCapacityMonopropellant`, `fuelCapacityBipropellant`, `fuelCapacityOxidizer`,
`fuelCapacityNuclearWorkingFluid`, `fuelCapacityIon`, `fuelCapacityWarp`,
`fuelCapacityImpulse` (mB; one int pair per `FuelType` tank role, so both the fill a fuelling
station pours and the burn's drain of C10 STAT-33 are kept per role — this compound is where a
tier-1 rocket's propellant lives, while a SHIP burns from its physical tanks instead, C10
STAT-44) `[V]` (`StatsRocket.java:846-860` writes, `StatsRocket.java:924-938` reads), and the
engines: `engineFeed`, `exhaustVelocityFactor`, `coreThermalPower`, `coreTemperature`,
`nuclearJetEfficiency`.
`TileNuclearCore`: `fuel` (an item-handler compound). `ItemNuclearFuelElement` (stack): `burnupJoules`. `SatelliteProperties`/`SatelliteRegistry`: `satId`, `dataType`,
`maxData`, `weight`, `powerGeneration`, `powerStorage`, `satelliteId`, `satelliteName`.
`DataStorage`: `Data`, `maxData`, `DataType`, `locked`. `SatelliteBase`: `dataType`, `item`,
`properties`, `dimId`, `equipmentSince` (space-clock tick, only when known), and `orbit` once released — `radius` (m), `inclination` (rad), `node` (rad), `mu`
(m³/s²), `epoch` (tick), `u0` (rad, the argument of latitude at the epoch, only when not zero — C34-3);
absent means no orbit; and `life` — `segments`, `energyCarry`, `collectionCarry`,
`journal` {`entries` [{`tick`, `phase`, `kind`, `count`, `slot`}], `dropped`}. `SatelliteDosimeter`:
`readings` {`readings` [{`tick`, `phase`, `rate`?, `protonRate`?, `electronRate`?}], `dropped`}, `differential` (differential stream compound above),
with the measured-channel/absence convention stated above. A satellite part's
item: `radiationDose` (Gy), once it has taken any. `TileGuidanceComputer`: `releaseAltitude` (m, only when
set) and `releaseInclination` (degrees); `TileAdvancedFlightComputer`: `releaseInclination` (degrees, only
while its release tab's box holds a number — C34-8). `EntitySatellite` is never saved. `StellarBody`: `id`, `name`, `posX`/`Y`/`Z`, `size`, `temperature`,
`seperation`, `diskAngle`, `isBlackHole`, `subStars`, `companionTheta`.

**items** — `ItemStationChip` (stack): `name`, `dimid`, `x`/`y`/`z` (float).
`ItemSatelliteIdentificationChip` (stack): `dimId`, `name`, `satelliteId`, `satelliteName`,
`satId`, `weight`. `ItemJetpack` (stack): `mode`, `modeSwitch`, `enabled`, `height`.
`ItemSatellite`: `inv`. `ItemBiomeChanger`: `biome`. `ItemData`/`ItemPressureTank` (lang only).
`ItemOreScanner`: `id`. `ItemPackedStructure`: `chunk`. `ItemWeatherController`: `floodlevel`,
`last_mode_id`, `mode_id`. `ItemIdWithName`: `name`.
`ItemLinker` (libVulpes linker, stack): the `MasterPos` compound holding `MasterX`, `MasterY`,
`MasterZ` — the position of the machine a link was STARTED on. Every `ILinkableTile#onLinkStart`
stamps its own position into the linker through `setMasterCoords`, and the machine the player
completes the link on reads it back as its master; sneak-use zeroes the compound
(`libvulpes/items/ItemLinker.java:133-148`, reset `:165-174`) `[V]`.
`ItemProjector` (stack, libvulpes): `yOffset` — the cross-section layer of the registered machine
prototype the projector previews (`-1` = every layer, `0..layers-1` = that y-slice; the scroll wraps
at both ends). Written by accessors named `get/setYLevel`: the KEY name and the accessor name
disagree, and the spelling is contractual. `items/ItemProjector.java:587` (write), `:593`
(read) `[V]`.

**mission** — `MissionResourceCollection`: `loc`, `duration`, `persist`, `rocketStats`,
`rocketStorage`, `startDimid`, `launchDim`, `startWorldTime`, `launchPosX`, `launchPosY`,
`launchPosZ` (where the mission's rocket lifted off from, captured at creation and read back into
the record — `MissionResourceCollection.java:198-200` write, `:226-228` read) `[V]`,
`plannedHarvestMb`. `MissionGasCollection`: `gas`, `plannedHarvestMb`. `MissionOreMining`:
`asteroidType`, `asteroidUUID`.

**world-gen** — `PlanetWeatherState`/`Manager`/`SavedData` (**global-SavedData**): `raining`, `thundering`,
`rainTime`, `thunderTime`, `cleanWeatherTime`, `clearWeatherTime`, `worldTime`, `worldTotalTime`,
`dim`, `dimensions`, `doWeatherCycle`.

**wirelessdata** — `WirelessNetworkSavedData` (**global-SavedData**): `nextNetworkId`, `redirects`.
`TileWirelessTransceiver`: `state`, `mode`, `enabled`, `priority`, `networkID`, `recordCarrier`.

**util-core** — `ItemAirUtils` (**shared-stack-tag** stack): `air`. `SpacePosition`: `x`/`y`/`z`, `pitch`/
`yaw`/`roll`, `star`, `world`, `spacePosition`, `isInInterplanetarySpace`. `NBTHelper` (generic
helpers): `name`, `meta`, `minX`/`minY`/`minZ`, `maxX`/`maxY`/`maxZ` (the AABB serializer,
`NBTHelper.java:209-213` write, `:221-225` read). `NBTStorableListList`: `list`, `dim`, `loc`.

**libvulpes** — the vendored machine library's own tiles; the Stellurgy machines extending them add
their keys under their own subsystems above. The multiblock base makes one writer serve disk AND
wire: `TileMultiBlock#writeToNBT`/`#readFromNBT` call `writeNetworkData`/`readNetworkData`, and the
update packet carries the same payload, so a subclass's keys are one format on both paths
(`TileMultiBlock.java:585-596`, `:132-161`). `TileMultiPowerConsumer` (the controller under every
multiblock machine): `completionTime` (the current operation's total ticks — also the running flag,
`> 0` means a batch is in flight), `currentTime` (ticks of it done so far), `timeMult` (the
structure's speed multiplier, written only when ≠ 1 and read only when present), with
`powerPerTick` and `enabled` on the same payload (`TileMultiPowerConsumer.java:316-341`). The
single-block `TileInventoriedForgePowerMachine` (the coal generator, the solar panel) keeps its own
operation in `timeRemaining` (the operation's TOTAL ticks — named as a countdown; the progress bar
shows `timeRemaining − currentTime`) and `currentTime` again, the same key name in a different
private compound (`TileInventoriedForgePowerMachine.java:68-83`). `TileSchematic` (a holo-projector
ghost, placed by `BlockPhantom`) ages in `timeAlive`, so a ghost whose chunk reloaded still fades
on its own countdown (`TileSchematic.java:85-111`), and the same phantom persists
`blockIds`/`blockMetas` — parallel int arrays of the vanilla block ids and metadata the projection
cycles through (`TileSchematic.java:99-100` write, `:113-115` read) `[V]`. An `EmbeddedInventory`
(the backing of every item hatch) persists its per-slot permission flags as the byte arrays
`slotInsert` and `slotExtract`, one byte per slot — the flags its capability path enforces —
beside `size` and its `outputItems` stack list (`EmbeddedInventory.java:40-104`); `outputItems`
has a second shape there — each entry carries a `Slot` byte and the size rides a separate key —
same name, different compound, different shape; a reader that expects one shape silently
mishandles the other (`EmbeddedInventory.java:57` write, `:83` read) `[V]`.
`TileMultiblockMachine` (each machine's own compound): `inputItems`, `outputItems`,
`inputFluids`, `outputFluids` — the mid-process batch buffers, `NBTTagList`s of vanilla `ItemStack`/`FluidStack`
compounds, each written only when its collection is non-null (`outputItems` `:641`, `inputItems` `:654`,
`outputFluids` `:666`, `inputFluids` `:678`); `readFromNBT` first sets all four collections to null and
then loads each key behind `hasKey` (`:688-736`), so an absent key always means no held list — a reload
neither loses a partly-produced batch nor invents one, and a tag without batch keys clears lists the
reader tile previously held. The client tile update packet and update tag are built from `writeToNBT`
and applied through `readFromNBT` (`TileMultiblockMachine.java:76-108,628-737`) `[V]`; `hadPowerLastTick` — the power gate's client-visible half, added
beside the built flag to the update tag and the update packet and read back on both client paths,
so a client keeps advancing a machine's progress only while the machine still had power at the
last sync (`TileMultiblockMachine.java:76-108`); never disk-persisted — the server re-derives it
every tick, and it also crosses the GUI `POWERERROR` `PacketMachine` channel as the NBT half of
its boolean payload (`TileMultiPowerConsumer.java:345-379`) `[V]`. The shared `UniversalBattery`
writes `energy` and `maxEnergy` (the buffer's capacity) into every compound its owner saves — a
satellite's own compound (`SatelliteBase.java:283,308`) and the power tiles' TE compounds
(`TileEntityPowerMachine.java:20`, `TileEntityForgeProducer.java:102`, `TileEntityRFConsumer.java:81`);
read with no `hasKey` guard, so an absent key reads as an empty, zero-capacity battery rather than
being refused. `TileFluidHatch`: `outputOnly` — which side of the machine this hatch is: an output
hatch refuses an external `fill` entirely (`TileFluidHatch.java:98-106`), persisted with the tank
it belongs to (`:227-245`) `[V]`.

**misc / TE-misc** — `TileForceFieldProjector`: `ext`. `TilePump`: `tank`. `TileWearable`:
`stage`, `maxStage`, `transitionProb`. `TileFuelTank` (a `TileWearable`, C10 STAT-44): `role` (its
`FuelType` name), `capacity` (mB), `tank` (Forge `FluidTank` compound). `TileStationAssembler`: `storedID`. `TileDockingPort`:
`myId`, `targetId`. `TileSpaceElevator`: `dstDimId`, `dstPos`, `tether`. `TilePlanetSelector`:
`visiblePlanets`. `TileHolographicPlanetSelector`: `state`, `scale`. `Stellurgy` root:
`ResetOnlyOnce`, `resetPlanetsFromXML`.

**shields** — `ShieldControlData` (overworld per-world `WorldSavedData` `affsShieldControl`):
`domains`, an `NBTTagList` of per-domain config compounds (`ShieldControlData.java:90` write,
`:75` read) `[V]`. Each entry is keyed by `domainId` — `ship:<durable craft id>` for a hull's
blocks, `world:<dim>` for everything else (`ShieldDomains.forBlock`) — and an empty id refuses the
whole entry on read rather than loading a domain nothing can address (`ShieldDomainConfig.java:91`
write, `:104` read) `[V]`. The mechanic — consoles are stateless editors of one domain-level
config — is MECH-SHD-18 ([shields](../20-subsystems/shields.md)), pinned by INV-SHD-10.
`TileEntityShieldConsole` (tile compound): `mapMarkers`, the network-map snapshot the console's
screen draws — one compound per network member (kind, position, and for field/contour markers an
area bound; `NetworkMapMarker#writeToNBT` owns the row shape). Rebuilt from the live network state,
then saved and REPLICATED through the update tag (`getUpdateTag` is `writeToNBT`) because the
client cannot compute it. `TileEntityShieldConsole.java:452-456` (write), `:482-488` (read) `[V]`.

**integration / non-owned** — `waila/*` and `theoneprobe/*` read foreign compounds
(`stellurgy_data`, `stellurgy_transceiver`, `fuelType`, `dest`, `landing`, `stack`, `linked`, `extracting`,
`networkId`, `nbt` fields) for HUD only — no independent persistence.

## Collisions & risks

### Genuine same-compound key overloads

| key(s) | compound | owners | verdict |
|--------|----------|--------|---------|
| `dataType` | satellite props / base (CMP adjacency) | `SatelliteBase` (type discriminator) **and** `SatelliteProperties` (type string); `DataStorage` writes capital `DataType` for its enum | **overload** — same lowercase key, two meanings in adjacent satellite compounds; capital/lowercase split is a rename trap |
| `status` vs `statuses` | guidance hatch | `TileGuidanceComputerAccessHatch` persists the 4-bit auto-eject mask as `statuses` but transmits it on the wire as `status` | naming SSOT hazard, harmless today (distinct paths) |
| `air` | space-suit chest ItemStack (shared-stack-tag) | `ItemAirUtils` (util-core, **live**) vs `ItemSpaceChest` (armor, **commented-out/dead**) | not a live clash — only one writer live; the dead side is the unused `ItemSpaceChest` path |
| `dimId` vs `dimid` | satellite/elevator/chip stacks | casing differs by owner (`SatelliteBase`/`ItemSatelliteIdentificationChip` use `dimId`; `EntityElevatorCapsule`/`ItemStationChip` use `dimid`) | distinct compounds → no data clash, but a cross-read would silently miss; SSOT smell |
| `satId` vs `satelliteId` | satellite domain | `SatelliteProperties`/`SatelliteRegistry` write `satId`; chip/registry also use `satelliteId` | two keys for one concept across related owners — SSOT smell, no compound clash |

**No new cross-subsystem collision found.** The one structurally dangerous merge — the delegated-co-write
`SpaceStationObject.writeToNBT → properties.writeToNBT(nbt)` co-write — was checked
key-by-key: `DimensionProperties` owns top-level `name`; the station's own `name`
writes are list-sub-tag scoped, and no station key (`posX`, `altitude`, `rotationX…`)
collides with a `DimensionProperties` key (`orbitalDistance`≠`orbitalDist`, `rotationX`≠
`rotationalPhi`). Delegation, single owner per key. Safe but wide.

### Keys read with no default / no `hasKey` guard

| key | owner | risk |
|-----|-------|------|
| `redstoneState` | `TileOxygenVent` | `getByte` defaults 0 → `RedstoneState.values()[0]`; enum reorder silently remaps saved state |
| `diskAngle` | `StellarBody` | no `hasKey`; legacy stars load `0f` instead of ctor default `70` |
| `networkID` | `TileWirelessTransceiver` | `getInteger` defaults 0, not the `-1` unlinked sentinel → missing key treated as linked network 0 |
| `rocketStats` | `MissionResourceCollection` | read with no default/guard (vs guarded `rocketStorage`); malformed compound skips abandon path |
| `status` (ErrorCodes) | `TileRocketAssemblingMachine` | missing key reads back ordinal 0 = `SUCCESS`; enum reorder reassigns verdicts |

### Keys written but never (effectively) read

| key(s) | owner | note |
|--------|-------|------|
| `researchingAtmosphere`/`researchingDistance`/`researchingMass` | `TileAstrobodyDataProcessor` | `readFromNBT` omits them (only `readNetworkData` reads, `TileAstrobodyDataProcessor.java:658-669`) → research toggles reset on restart |
| `peakInsolationMultiplier`(+`WithoutAtmosphere`) | `DimensionProperties` | written+read but both getters recompute+overwrite → dead-on-read |
| `target_sea_level` | `DimensionProperties` | both read and write fully commented — a dead key |
| `seatShip` | `EntityDummy` | UUID of the ship a pilot-seat dummy was bound under; read back as saved, never re-derived — an orphan loaded with its old chunk must not claim the ship given that claim since |
| `plannedHarvestMb` | `EntityStationDeployedRocket` | `readMissionPersistentNBT` never reads it (harmless — entity `setDead()`s) |
| `centerPos` / `claimedChunks` | `VSChunkClaim` (vendored VS) | the NBT write method has no caller anywhere in the compiled roots — a claim persists through the per-world ship-data JSON, where the same two names are Jackson constructor properties, so this NBT pair never reaches disk (`VSChunkClaim.java:52-63`; the only `.writeToNBT(` call sites in the vendored tree are tile-entity ones) |
| `pitch`/`roll` | `SpacePosition` | `readFromNBT` writes them back into the tag it is reading (dead writes) |
| `air` | `ItemSpaceChest` | all `air` int logic commented out; a test still pins an `air` key production never writes |
| `fuelTime`, `maxFuelTime` | `TileEntityItemFueledMachine` | the abstract base has no subclass in any compiled root — no tile instantiates it, so no save ever carries these keys (`TileEntityItemFueledMachine.java:38-39`) |

### Migration / drift hazards (contractual keys, no version gate)

- **Enum-ordinal persistence, no migration:** `status`=`ErrorCodes.ordinal()`,
  `redstoneState`=`RedstoneState.values()[ordinal]`. Reordering either enum
  silently reinterprets every saved value.
- **Float in persisted physics** (Free-Flight v2 watch-list): `StorageChunk` blob `mass`
  (low — recomputed on scan), `ItemStationChip` landing `x`/`y`/`z`,
  `SpaceStationObject.orbitalDistance` float.
- **Keys the coverage checker may not list:** `assemblerPoses`/`partsProcessing`/`statesProcessing`
  (`TileRocketServiceStation`) are written via `NBTHelper.writeCollection`, which a plain
  `getTag`/`setTag` scan does not see. They belong to infrastructure-tiles.

The delegated-co-write station/properties `name` co-write was verified safe at `SpaceStationObject.java`
vs `DimensionProperties.java`.

## Navigation keys

All in private compounds — no collision with the tables above.

| key | compound | meaning |
|---|---|---|
| `navAddresses` | memory-crystal item stack | `NBTTagList` of address entries; each entry = the `galacticCoord` sub-tag + `name` + `kind` + `detail` (InfoTier name) + `observedTick`. The item is traded between players, so this is a same-version wire contract as well as a save one. |
| `navSeeded` | memory-crystal item stack | the crystal has already been given its starter addresses; a deliberately blanked crystal must stay blank |
| `navTarget` / `navHasTarget` | `TileNavigationComputer` | the coordinate the ship is aimed at (absent flag = no target) |
| `afcOffset` | `TileNavigationComputer` | RELATIVE offset to the ship's flight computer (a long-packed `BlockPos`); relative because a ship's blocks move as a body |
| `syncChannel` | `TileNavigationComputer` | which channel this computer syncs its crystal on; 0 = none |
| `navSkyLabels` | `TileNavigationComputer` | whether this console's sky shows the body labels; an ABSENT key reads as ON — the label is a diagnostic before it is a player affordance (`TileNavigationComputer.java:898` write, `:920` read; rides the update tag, which is the whole wire for the toggle) `[V]` |
| `navForecastData` | `TileNavigationComputer` | the forecast SNAPSHOT — one compound the console's server tick rebuilds (`TileNavigationComputer#computeForecastSnapshot`, `TileNavigationComputer.java:480`), persisted (`:899` write, `:926` read) and synced to the client through the same update tag. Sub-keys: `hasShipCoord` + `shipCoord` (the ship's own coordinate; `syncedShipCoord` reads them at `:868`), `linked`; when linked, the machine's own numbers — `drivePower`, `capCharge`, `burstCost`, `capCount`, `capCapacity`, `hasCooldown` + `cooldownSec`, `hasTarget`, `directCrossing`, `hasEta` + `etaSec`, `hasFlightCost` + `storedEnergy` + `flightCost`, `hasHullExposed` + `uncoveredBlocks` — and the verdict `verdictKey` (a lang key, never a formed string: the client localises) + `verdictTone` (0 ready / 1 advisory / 2 hard). Every number rides behind its own has-key, so an absent key IS the fact that the number does not exist — never a silent zero `[V]` |

## Held-measurement keys

All in the carrier item stack's ROOT compound — beside `navAddresses` on a crystal and beside the
count keys on a data stick, never inside either (owned by `held-measurements.md`). The carriers are
traded between players, so this is a same-version wire contract as well as a save one.

| key | compound | meaning |
|---|---|---|
| `heldMeasurements` | memory-crystal / data-stick item stack | `NBTTagList` of measurement records; a missing key is an empty holder |
| `quantity` / `unit` / `staleness` | record tag | the measured quantity's identity; `staleness` is the staleness-class `name()` (GEOMETRIC / CYCLIC / STOCHASTIC), never an ordinal |
| `kind` | record tag | RAW_READING or DERIVED_COEFFICIENT, as `name()` |
| `value` / `uncertainty` | record tag | the reading and its stated uncertainty, in the quantity's unit |
| `observedTick` | record tag | the tick of the observation — the record's freshness measure |
| `origin` | record tag | what produced the record; written only when stated |
| `conditions` | record tag | `NBTTagList` of condition tags, written only when non-empty |
| `key` / `unit` / `value` / `uncertainty` | condition tag | the condition's identity and stated value; `value`/`uncertainty` are written ONLY when present, so an absent `value` is the none-here fact and an absent `uncertainty` is unstated — never zero (read through `hasKey`) |

The precision assembler's controller carries **`gateEvidenceRefusals`** (`NBTTagList` in the tile's
ROOT compound): the evidence gate's last refusal as compact display lines, one tag per missing row
holding a single `line` string, written only while a refusal stands and dropped entirely when an
ask is admitted, so a missing key is an admitted machine (C36). It is the synced state the
machine's screen reads — never a cache the gate consults.

## Comparator controller keys

Root compound of `TileComparatorController` (`StellurgyComparatorController`). Key string constants
are declared at `TileComparatorController.java:134-162`; writes are `writeToNBT`
(`TileComparatorController.java:1972-2008`) and reads `readFromNBT` (`TileComparatorController.java:2010-2060`). All 27 keys are
symmetric in place (0.1.0 schema; no legacy migration). Carrier records inside the docked stack obey
the **Held-measurement keys** table above, never a second record layout.

| key | NBT type | written | read / absent-key behaviour |
|---|---|---|---|
| `comparatorCarrier` | `NBTTagCompound` (`ItemStack.writeToNBT`: `id`, `Count`, `Damage`, optional `tag` holding `heldMeasurements`) | only while dock is non-empty; `removeTag` when empty | `hasKey` guard: builds `new ItemStack(nbt.getCompoundTag(...))` when present, else `ItemStack.EMPTY` (`TileComparatorController.java:2013-2014`) — reload never fabricates or drops a docked carrier |
| `comparatorEnabled` | `boolean` | `machineEnabled` | `getBoolean` (absent = `false`); reloaded enabled tile resumes only after a fresh anchor on its next tick |
| `comparatorPlanMode` | `String` | `planMode.name()` (`MANUAL` / `PLAN` / `TRIGGERED`) | `parsePlanModeOr` — a valid `PlanMode` name, else `MANUAL` (`TileComparatorController.java:2016-2017,2062-2071`) |
| `comparatorDwellTicks` | `long` | `dwellTicks` | `hasKey` guard: `max(1L, read)` when present, else `max(1L, cfg.comparatorDefaultDwellTicks)` (`TileComparatorController.java:2019-2021`) |
| `comparatorTargetUncertainty` | `double` | `targetUncertaintyS2` | `getDouble` (absent = `0.0` = fixed-dwell mode, C37 `CMP-5`) |
| `comparatorManualControl` | `String` | `manualControl.name()` | `parseControlOr` — valid `ControlConfiguration` enum name, else `NOMINAL` (`TileComparatorController.java:2023-2024,2073-2082`) |
| `comparatorPlanControls` | `NBTTagList` of `NBTTagString` (id 8) | each `planControls` element's `name()` | reads `getTagList(..., 8)`, parses known names, removes nulls; if list ends empty refills `[NOMINAL, FIELD_OFF]` (`TileComparatorController.java:2025-2034`) |
| `comparatorPlanStep` | `int` | `planStep` | `getInt` (`getInteger`) (absent = `0`; used via `Math.floorMod` in window control selection) |
| `comparatorStoredFe` | `int` | `batteries.getUniversalEnergyStored()` — also the network-data display twin, written as the SAME `int` tag (`writeNetworkData`, `:1685`) so the save and the update tag never disagree on the tag type | `batteries.clear()`, new `UniversalBattery(cfg.comparatorBatteryCapacityRF)` added, `setEnergyStored(nbt.getInteger(...))` (`TileComparatorController.java:2036-2039`); the client's `readNetworkData` reads the twin into `displayStoredFe` (`:1702`) |
| `comparatorLastWindowStatus` | `String` | `lastWindowStatus` (`""` before first window) | `getString` |
| `comparatorLastWindowReason` | `String` | `lastWindowReason` (`""` before first window) | `getString` |
| `comparatorLastWindowOverrange` | `boolean` | `lastWindowOverrange` | `getBoolean` |
| `comparatorLastWindowEndTick` | `long` | `lastWindowEndTick` (`-1` before first window) | `getLong` |
| `comparatorLastRecordedValue` | `double` | `lastRecordedValue` | `getDouble`; meaningful only when `comparatorLastRecordedTick ≥ 0` (C37 `CMP-12`) |
| `comparatorLastRecordedUncertainty` | `double` | `lastRecordedUncertainty` | `getDouble` (same tick condition) |
| `comparatorLastRecordedSignal` | `String` | `lastRecordedSignal` (`SignalState.name()`) | `getString`; empty string maps back to `NO_READING` (`TileComparatorController.java:2046-2047`) |
| `comparatorLastRecordedTick` | `long` | `lastRecordedTick` (`-1` before first recorded window) | `getLong` |
| `comparatorRecordsWritten` | `long` | `recordsWritten` | `getLong` |
| `comparatorIntegrationTicks` | `long` | `integrationTicksTotal` | `getLong` |
| `comparatorOverrangeRefusals` | `long` | `overrangeRefusals` | `getLong` |
| `comparatorLastSystematicFloor` | `double` | `lastSystematicFloorS2` | `getDouble` (live ticks recompute it each `integratePoweredTick`) |
| `comparatorLastWindowResidual` | `double` | `lastWindowResidualS2` (`NaN` before first completed window) | `hasKey` guard: `getDouble` when present, else `Double.NaN` (`TileComparatorController.java:2053-2054`); JSON probes report `NaN` as `null` |
| `comparatorOperatingStatus` | `String` | `operatingStatus` — network-data display twin (`writeNetworkData`, `TileComparatorController.java:1674`), which `writeToNBT` also calls, so it lands in the save inertly | read back by `readNetworkData` (`:1694`) and superseded on load: the first tick recomputes the status |
| `comparatorWindowElapsed` | `long` | `windowElapsedTicks` — same network-data twin (`:1675`) | read back (`:1695`) then cleared by `resetWindowProgress()` at the end of `readFromNBT` |
| `comparatorPlannedWindow` | `long` | `plannedWindowTicks` — same network-data twin (`:1676`) | read back (`:1696`) then cleared with window progress |
| `comparatorBaselineM` | `double` | `baselineM` — same network-data twin (`:1677`) | read back (`:1697`); the next structure check re-measures it from real blocks |
| `comparatorMaxFe` | `long` | `getMaxEnergyStored()` — same network-data twin, the console screen's FE capacity figure (`:1686`) | read back into the client display field (`:1703`); the server's modules read the live battery |

**Written only as inert display twins (network-data keys, superseded on load):** `windowElapsedTicks`,
`plannedWindowTicks`, `operatingStatus` and `baselineM` reach the save through `writeToNBT`'s call
into the network-data writer under their own twin keys (rows above), and `readFromNBT` reads them
back only to supersede them: `resetWindowProgress()` at its end clears both window figures
(`TileComparatorController.java:2057,668-672`), so an unloaded or offline interval is never credited as integration
(C37 `CMP-11`), the first tick recomputes the status, and the next structure check re-measures the
baseline. `lastIntegratedSpaceTick` is never written at all — and the TRIGGERED mode's whole trigger
state — `triggerRing`, `lastRingSpaceTick`, `triggeredWindowRunning`, `triggerReferenceB`,
`triggerStartSpaceTick`, `lastClosedSpaceTick` —
cleared by `resetTriggerState()` in the same place (`TileComparatorController.java:2058,680-686`): no saved ring is ever
replayed and no refractory survives a reload. Formation geometry (`referenceArmPos`, `measurementArmPos`,
`isolationUnits`, `rangeModules`, `partChunkAbsent`), `linkedHatches` and `ticksSinceStructureCheck` (set to `0` at `TileComparatorController.java:2059` to force a fresh
`attemptCompleteStructure` on the first `update`, `TileComparatorController.java:484-489`) are not persisted either: structure
state is re-measured from real blocks on load/first tick. `completeStructure` itself rides libVulpes
`TileMultiBlock`'s own NBT via `super.writeToNBT`/`super.readFromNBT`.

**Forge chunk-ticket `ModData` (not tile NBT):** while a controller holds its chunks,
`forceHoldChunks` writes `comparatorHold` (`boolean`, `true`), `dim`, `x`, `y`, `z` (the controller's
position) and the forced chunk box `minCx`/`maxCx`/`minCz`/`maxCz` into the `ForgeChunkManager`
ticket's `ModData` compound — the `forcedchunks.dat` store (`TileComparatorController.java:1231-1272`,
writes at `:1245-1253`). On a restart `WorldEvents#ticketsLoaded` re-forces the persisted box and
parks the ticket with `ServerState` for the controller to adopt once its own chunk loads
(`WorldEvents.java:18-52`); the tile's NBT never carries a hold.

## Wireless transceiver record slot

Root compound of `TileWirelessTransceiver`. Beside the data-buffer keys the wirelessdata bullet
above lists, one key carries the docked measurement carrier.

| key | NBT type | written | read / absent-key behaviour |
|---|---|---|---|
| `recordCarrier` | `NBTTagCompound` (`ItemStack.writeToNBT`: `id`, `Count`, `Damage`, optional `tag` holding `heldMeasurements`) | only while the slot is non-empty; `removeTag` when empty (`TileWirelessTransceiver.java:501-504`) | `hasKey` guard: `new ItemStack(nbt.getCompoundTag(...))` when present, else `ItemStack.EMPTY` (`TileWirelessTransceiver.java:485-486`) — reload never fabricates or drops a docked carrier |

## Ship thermal keys

- **`stellurgyHeatCharge`** (`long`, ITEM stack NBT) — how much heat a charged slug is carrying, written by
  `TileHeatDump`. On the STACK rather than the machine because the energy travels with the matter:
  the slug is ejected, may be picked up, and is a physical object that still holds what it took.
## Universe schema stamp

These keys live in the root `UniverseRegistry` compound (`stellurgy_universe.dat`). They are the
world-model STAMP, and the one place in this contract where an absent key is a state with a name of its
own rather than a default: `UNSTAMPED` (`-1`, `UniverseRegistry.java:71`) means "no stamp", and it is
resolved once at `populate` rather than guessed at read time.

| key | compound | meaning |
|---|---|---|
| `schemaVersion` | `UniverseRegistry` root | which released world model generated this save (`UniverseSchema.version()`). **ZERO IS A REAL VERSION** — the shipped alpha — so this key is read through `hasKey`, never through `getInteger`'s absent-value default, and the "no stamp" sentinel is `UNSTAMPED = -1`, a value no version can take. Reading the default would report every stampless save as alpha-generated and skip the adoption a fresh world is owed. **Deliberately NOT `version`**, which is this compound's tag LAYOUT (`NBT_VERSION`, `UniverseRegistry.java:63`): a save whose layout is a version behind still describes the same sky, a save whose schema is a version behind describes a different one. The value is an identifier — never renumbered, never reused. A stamp this build does not carry refuses the load |
| `universeLawsFingerprint` | `UniverseRegistry` root | 16 hex over `UniverseFingerprints.lawsFingerprintOf(schema.laws())` — what the world's OWN schema version measured when the world was made, taken by running the conversions rather than by listing constants (so it covers any implementation and catches an internal constant that moved). Kept APART from `galaxyConfigFingerprint`: that one is the pack author's knobs, this one is the version's laws, and a shared stamp would blame the wrong party. A mismatch means a RELEASED version was edited in place — a broken build, not a player's situation, and the one thing `upgrade` may not accept. Empty reads as "nothing to compare" rather than as a mismatch |
| `universeDerivationFingerprint` | `UniverseRegistry` root | 16 hex over `UniverseFingerprints.derivationFingerprintOf(schema.bodyDerivation())` — what this world's schema answered about BODIES when it was made, measured by running fixed seeds, cells and one sun-like star through the real `IBodyDerivation` and hashing the profiles. The sibling of `universeLawsFingerprint`, which measures `laws()` alone and is blind to a re-derivation of the planets, so this one is what guards a released version against an in-place edit of its bodies. **Empty means NEVER MEASURED**, not "mismatch": a save without the key is adopted rather than refused |
| `universeUpgradeArmed` | `UniverseRegistry` root | an operator's ONE-SHOT permission for the next load to accept a changed `galaxyConfigFingerprint`. It is persisted rather than held in memory because the load it authorises is in a different session by construction — a changed configuration refuses the boot, so the permission must be given by the session before it. Consumed only when the fingerprint actually differs; an unchanged boot leaves it standing |
| `galaxyConfigFingerprint` | `UniverseRegistry` root | 16 hex chars of SHA-256 over the effective `GalaxyGenConfig` (`GalaxyGenConfig.fingerprint()`), or over `"none"` for an authored-anchors-only universe (a pack's `<galaxyGen procedural="false"/>`; no `<galaxyGen>` at all is the shipped configuration's fingerprint, not `"none"`). Stable across JVMs by construction: no `hashCode` anywhere, doubles via `doubleToLongBits`, lists in declared order. A difference at load refuses it — a retuned knob is not balance, it is a different universe, and every unpinned system moves with it |
| `anchorsSeeded` | `UniverseRegistry` root | boolean: the authored galaxy anchors have been placed once. A load that finds it set does not place them again — re-placing would re-resolve each anchor's cell at the galaxy's CURRENT rotation angle and silently move every authored system. Absent reads as not seeded, so the anchors are placed and the flag written (`UniverseRegistry.java:1425-1440` the guarded placement, `:1965` read, `:2025` write) `[V]` |

## Planet generation keys

All in compounds this doc already covers; no new collision. **The bulk, albedo and terrain keys are
written only when non-default**, which keeps a catalogue that does not use them byte-identical
(see INV-DIM-19); the feature switches and the climate counter are always written.

| key | compound | meaning |
|---|---|---|
| `mass` / `radius` | `DimensionProperties` (per-dim; also delegated-co-write into a station) | the body's bulk in Earth units. PRIMARY — surface gravity is derived from them (MECH-DIM-19) |
| `gravityAuthored` | `DimensionProperties` | a gravity was STATED, so the mass/radius derivation must not touch it. Absent = derived. The single bit behind INV-DIM-18 |
| `tidallyLocked` | `DimensionProperties` | this world keeps one face to its star: no day/night cycle (MECH-DIM-20). An explicit flag because `rotationalPeriod = 0` maps back to a full day and so cannot say it |
| `metallicity` | `DimensionProperties` | the parent star's metal content relative to Sol; scales the metal fraction of the world's ore palette (MECH-DIM-21) |
| `orbitalDist` | `SystemBody` sub-tag (inside `UniverseRegistry`'s pinned-system store) | how far a universe-layer body orbits its primary, in Stellurgy distance units (100 km), as a LONG (`SystemBody, 371`, like the `DimensionProperties` key and `StellarBody`'s `companionOrbit`). Distinct compound from the `DimensionProperties` key of the same name — a pinned body is not a dimension. It travels WITH the body because a pinned system's worlds are re-derived from it, and a cell is too coarse to recover it from |
| `primaryKind` | pinned-system entry (`UniverseRegistry`'s `pinnedSystems` list) | the `SystemBodyKind` of what stands at this system's anchor. **Written only when it is NOT `STAR`**, so a stellar system's snapshot carries no key, and an absent key reads back as `STAR`. It is stored rather than inferred from a zero `temperature`: a cold star and a system with no star at all are different facts, and telling them apart by their arithmetic is exactly the confusion the kind exists to end. An unrecognised value reads back as `STAR` rather than throwing |
| `radiusEarths` | `SystemBody` sub-tag (inside `UniverseRegistry`'s pinned-system store) | how big the body is, in EARTH radii. Written only when stated, so a body with no size of its own (a belt, a station slot) carries no key at all and reads back as `RADIUS_UNKNOWN`. It travels with the body for the same reason `orbitalDist` does: a procedural world has no dimension to look it up in, and the render feed reaches a client with no registry to ask — without it the sky sized every body by DISTANCE alone |
| `albedo` | `DimensionProperties` | the fraction of incident light the surface reflects, `0..1` — the third input of the equilibrium-temperature derivation beside the star and the orbit, stated by a planet type's preset. Written only when it differs from Earth's `EARTH_ALBEDO`; an absent key reads back as that default, never as 0. `DimensionProperties.java:2038-2040` (write), `:1733` (read) `[V]` |
| `terrainSource` | `DimensionProperties` | which machinery produces this dimension's terrain: a `TerrainSource` NAME (`NATIVE`, `MOD_WORLDTYPE`, `TEMPLATE` — never an ordinal, so the constants may be reordered; an unknown name reads back `NATIVE` with a warning). Written only when not `NATIVE`; absent reads as `NATIVE`. Stated by the planet file (authored) or drawn from the planet's type at realization (procedural) — the save owns it from then on (world-gen MECH-WGEN-29/30). `DimensionProperties.java:2078-2079` (write), `:1767` (read) `[V]`; the no-key half of the write condition is pinned by `DimensionPropertiesTest#nativeTerrainSourceEmitsNoNbtKeys` |
| `terrainWorldType` / `terrainTemplate` / `terrainGeneratorOptions` | `DimensionProperties` | the `MOD_WORLDTYPE` source's foreign `WorldType` name, the `TEMPLATE` source's template folder, and the generator-options string the dimension publishes through its own `WorldInfo` (world-gen MECH-WGEN-28, INV-WGEN-22). Each written only when non-empty; each reads back as the empty string. `DimensionProperties.java:2080-2085` (write), `:1768-1770` (read) `[V]`; the published identity is pinned by `server/PlanetTerrainSourceTest` |
| `craterBiomeNames` | `DimensionProperties` | the crater biome palette as an `NBTTagList` of registry NAMES, paired with `craterWeights` (a missing weight entry reads 30); written only for a native surface dim with a non-empty palette. A name that no longer resolves is skipped, never carried as a null biome (INV-DIM-12). `DimensionProperties.java:1978-1985` (write), `:1660-1686` (read) `[T]` (`PlanetCatalogueRestartTest#savedBiomeNamesReachAnotherBootAndUnavailableReferencesNeverBecomeBiomes`, `#nativeSavesDoNotCarryNumericBiomeIdentityAlongsideTheirNames`) |
| `canGenerateCraters` / `canGenerateGeodes` / `canGenerateStructures` / `canGenerateVolcanos` / `canGenerateCaves` | `DimensionProperties` | the per-body feature switches for crater, geode, structure, volcano and cave generation. Always written; read unguarded, so an absent key reads as FALSE. Four of the five are defaulted from the body's climate by `initDefaultAttributes`, which delegates the gen-flag derivation to `BodyPassport#initDefaultGenFlags` (`DimensionProperties.java:1523-1529`, `BodyPassport.java:755-760`; caves is never defaulted). The volcano key drops the field's final 'e' (`canGenerateVolcanoes`) — the spelling is contractual. `DimensionProperties.java:2086-2090` (write), `:1771-1775` (read) `[T]` (INV-DIM-04, `PlanetPropertiesClientGroupTest#generationConfigurationSurvivesTheActualNbtRoundTrip`) |
| `climateChanges` | `DimensionProperties` | a monotonic LONG count of in-play atmosphere changes (every `atmosphereChanged()` increments it). The world's own `TerraformingRecord` keeps the count its progress was made under, and `load_terraforming_helper` retires that progress when the counts disagree — the counter lives with the body while the progress it dates lives with the world, so neither store's snapshot can bend the other's clock. Always written; read unguarded (absent = 0). `DimensionProperties.java:2069` (write), `:1757` (read), and `BodyPassport.java:564` (increment) `[T]` (`TerraformerPoweredCycleOnStellurgyPlanetTest#airChangedWhileThePlanetIsUnloadedRetiresItsTerraformingOnTheNextLoad`) |
| `companionTheta` | `StellarBody` (star catalogue compound, `starSystems`) | a companion star's angle on its orbit about its primary at tick zero, in radians — the phase half of the barycentric geometry `companionOrbit` is the distance half of (`offsetFromSystemAu`). Unstated until bound (a NaN sentinel; binding spreads unbound companions by the golden angle), but WRITTEN UNCONDITIONALLY through the accessor that reads an unstated phase as 0, so a saved star always carries the key and an unstated phase round-trips as a stated 0. Distinct compound from a planet's `orbitTheta`/`baseOrbitTheta`. `StellarBody.java:385` (write), `:417` (read) `[V]` |

## Projectile substrate keys

One new per-world `WorldSavedData`, `advancedRocketryShots` (`ShotRegistry`) — a private compound, no
collision with the tables above. Its `shots` list holds one compound per shot in flight.

| key | compound | meaning |
|---|---|---|
| `nextId` | `advancedRocketryShots` | the world's shot-id counter. On load it is raised past the highest id actually present, so a save whose counter is behind its own contents cannot hand out an id already in the air |
| `shots` | `advancedRocketryShots` | `NBTTagList` of shot compounds (below) |
| `id` | one shot | identity within this world |
| `posX`/`posY`/`posZ`, `velX`/`velY`/`velZ` | one shot | position, and velocity in blocks per **tick**, in the frame `hull` names — WORLD when it is absent |
| `hull` | one shot | the ship whose material this round is inside, when it is inside one (absent = free flight). It is what the coordinates above MEAN: without it a reloaded save reads a subspace triple as a world one and the round reappears in the shipyard |
| `radius`, `mass` | one shot | the body, for the layers that draw it and compute momentum; the crossing test is a ray |
| `kind` | one shot | `ImpactKind` NAME, not its ordinal — a save written by a build that knew a kind this one does not falls back to `KINETIC` rather than losing the shot |
| `energy` | one shot | what it is worth on arrival; a shell's short pay lowers it |
| `age` / `lifetime` | one shot | ticks flown, and the declared limit |
| `gravity` | one shot | the declared environment: downward acceleration in blocks/tick², `0` in vacuum |
| `guidance` | one shot | reserved; nothing steers today, but it round-trips so the layer that eventually does has somewhere to put its target |
| `nextImpactId` | `advancedRocketryShots` | the next identity an impact declared in this world will be remembered by. A registry-level counter, beside `nextId`, NOT a per-shot field: an identity built from a shot's own id plus a bounded counter overflows into the id field, and the round that inherits those identities has every impact refused as a duplicate — it crosses a wall spending nothing. Persisted so a restart does not re-mint identities the dedup memory is still holding |

**Not persisted, deliberately**: the recent end reasons (`ShotRegistry.endings`). They answer a
question asked seconds later, not world state, and a reason surviving a restart would be a claim about
a flight that no longer exists.

## `TileTurret` — a gun's own state

| key | meaning |
|---|---|
| `mount` | compound: `yaw`, `pitch`, `cmdYaw`, `cmdPitch`, `commanded`, `drive` (a `TurretDriveState` ORDINAL) |
| `energy` / `energyMax` | the FE buffer's contents and its size. The size is saved because it is derived from the build, and a reload that resized it to the default would silently dump a big gun's reserve |
| `heat` / `cooldown` | how hot it is, and ticks left before the next round |
| `beamRecharging` | boolean: a beam gun whose FE feed fell behind has gone dark and is saving up one full firing quantum before re-lighting, rather than sputtering tick by tick (`TileTurret.java:272-279`; persisted `:1067`, restored `:1095`) `[V]` |
| `shots` | how many rounds this gun has fired; diagnostics, and what the standalone tests read |
| `hasTarget` + `targetX/Y/Z` | the gun's OWN target (the linker's), absent when it has none. The network's target is not saved here — it belongs to the network, not to the gun |
| `targetEntity` | the entity this gun follows on its own (absent = none). The network's entity target is the network's, not saved here |
| `accessCode` | this gun's own credential, used when it is on no network or the network has none |
| `manual` | whether the gun is under a hand: no target is assigned to it and firing is explicit |
| `answersToConsole` | whether the gun has ever been in a network with a weapon console; such a gun holds fire while its network has none (weapons MECH-GUN-45). Absent = false, a standalone gun |

**The derived spec is NOT saved.** It is re-walked from the blocks on the tile's first tick after
load, so a save that recorded it could only ever disagree with the build it describes. A gun therefore
reads as un-built for exactly one tick after a chunk loads — the alternative is a cached number that
can be wrong for as long as nobody notices.

**`drive` is an ordinal.** `TurretDriveState` may be appended to; reordering it re-labels every saved
gun's failure. Same-version consistency only, per the 0.1.0 clean break.

## `TileFireControlSensor` — the battery's eyes

| key | meaning |
|---|---|
| `mode` | a `SensorMode` ORDINAL: listening or illuminating. Same append-only rule as `drive` above |
| `effMode` | NOT saved — the update tag's twin of `mode`: the ordinal of the mode the sensor is EFFECTIVELY in, a sensor set to illuminate but not powered for it reading PASSIVE. Written in `getUpdateTag`, read into the client readout (`TileFireControlSensor.java:685`, `:711`) `[V]` |
| `energy` | the FE buffer's contents. The SIZE is a constant here, unlike a gun's, because a sensor is not built out of parts |
| `accessCode` | this sensor's own credential, used when it is on no network or the network has none. The list-level friend/foe screen reads it |
| `underpowered` | update tag only, never disk-persisted: the sensor is set to illuminate and cannot afford to, so its readout reports the degradation. Written `TileFireControlSensor.java:686`, read into the client copy `:712`; the server re-derives it every tick (`isUnderpowered`, `:363-365`) `[V]` |

**Contacts are NOT saved.** A track is a statement about where something was a moment ago; a reloaded
world that came back holding a contact would be asserting a fact about an entity that may have died,
logged out or moved a chunk away while the chunk was unloaded. A sensor comes back seeing nothing and
sweeps within one interval, which is the only honest state to reload into.

## `TileHullTransponder` — a ship's credential holder

| key | meaning |
|---|---|
| `device` | the code device in the one slot, as vanilla's `ItemStack#writeToNBT` writes it — the device's own code rides inside it (`affs_code`, `CodeUtils.CODE_TAG`); absent when the slot is empty, read back as empty (`TileHullTransponder.java:231-244`) `[V]` |

**The code is NOT saved on the tile.** It lives on the device and is read off it at every screening
(`weapons`, the hull transponder), so a save holds one copy of the credential and a reload cannot
bring back a code the device no longer carries. The tile moves into a ship at assembly through this
same writer and reader, which is how a transponder put in before assembly is aboard after it.

## The contour injector's passage code

The AFFS contour injector persists the credential its field screens arrivals against:
`contourCode`, a code string normalized on both the apply and the read
(`affs/te/TileEntityContourInjector.java:540`, `:555`). An entity passes the contour field when it
carries a code device matching it (`isAuthorized` → `CodeUtils.entityHasMatchingCode`,
`affs/te/TileEntityContourInjector.java:213-215`) — the same credential family as the hull
transponder's device code, held here by the field rather than by a device `[V]`.

## The shield console and contour injector (AFFS)

Both tiles persist the network solve's own answers beside their state, and each syncs the very
compound it saves — its update tag is its `writeToNBT`.

| key | where | meaning |
|---|---|---|
| `injectorCount` | `TileEntityShieldConsole` | how many contour injectors the console's network counts (the solve's sink count; shown beside cable and generator counts) (`TileEntityShieldConsole.java:439` write, `:467` read) `[V]` |
| `generationPerTick` | `TileEntityShieldConsole` | the network's shield-energy generation per tick, as the last solve answered (`:445` write, `:473` read) `[V]` |
| `rootX`, `rootY`, `rootZ` | `TileEntityShieldConsole` | the network solve's root position, where the solve stands (`:449-451` write, `:479-481` read) `[V]` |
| `requestedShieldEnergy` | `TileEntityContourInjector` | the injector's declared shield-energy request — its free capacity, so the network knows what to feed it; clamped nonnegative on read (`TileEntityContourInjector.java:542` write, `:557` read) `[V]` |
| `interiorCount` | `TileEntityContourInjector` | how many blocks the contour field encloses; the field's maintenance bill is this times the per-block cost (`:546` write, `:561` read, `:367` the bill) `[V]` |
| `minY`, `minZ`, `maxY`, `maxZ` | each entry of the console's saved network-map marker list | an area marker's bounds, the box it highlights on the network map screen (a point marker writes the same keys collapsed onto its point; `NetworkMapMarker.java:159-164` write, `:175-179` read) `[V]` |

`outputItems` also appears in the vendored libVulpes inventory block above — same key, two
compounds, two entry shapes; see that block.

## Player-binding and moon-zone keys

| Key | Where | What |
|---|---|---|
| capability `stellurgy:player_bindings` | player (Forge capability) | `IPlayerBindings`, serialized by `PlayerBindings.serializeNBT` (`player/PlayerBindings.java:96-103`) and copied across a death on `PlayerEvent.Clone` (`CapabilityPlayerBindings.java:92`) `[V]`. Holds the two durable per-player facts below; C13 PRES-10/11 decide which facts those are. |
| `stellurgyShipAboard` | inside the capability's compound | the aboard record, written through `ShipAboardTag.write` (`space/ShipAboardTag.java`) — NOT under ForgeData; a record under ForgeData is not read `[V]`. |
| `graceUntil` | inside the capability's compound | a PLAYER's rocket-transfer suit grace deadline (`PlayerBindings.java:35`); written only when non-zero `[V]`. `stellurgyRocketTransferGrace` (the rocket-entity row above) survives only on NON-player entities' ForgeData (`RocketTransferGrace.java:39`) `[V]`. |
| `zone`, `cw` | `galacticCoord` sub-tag | the zone a coordinate is counted in and that zone's cell width in blocks; written only for a zoned coordinate (a moon's cell), so a galactic coordinate's tag is byte-identical to before; absent `cw` reads back as `WIDTH_UNKNOWN` (`space/GalacticCoord.java`) `[V]`. |
| `sx`, `sy`, `sz`, `lx`, `ly`, `lz` | `galacticCoord` sub-tag | the coordinate itself: the sector triple as LONGs and the in-cell local offsets as INTs. Every compound that stores a `GalacticCoord` — a memory-crystal address entry, a craft-lair site, a pinned body's name — holds these six (`space/GalacticCoord.java:456-469` writer, `:475-491` reader; the craft-lair read refuses a missing or non-canonical one, `ship/archetype/CraftLairData.java:201-227`) `[V]`. The same names `sx`/`sy`/`sz` also stage the navigation computer's typed-aim packet — wire only, a transient compound, never a save (`tile/TileNavigationComputer.java:819-829`) `[V]`. |
| `massEarths` | `SystemBody` sub-tag (pinned-system store) | the body's mass in Earth masses; written only when known, absent reads as `MASS_UNKNOWN` (`universe/SystemBody.java:354-373`) `[V]`. Every zone in a system is sized against its primary's mass. |
| `atmosphereLineY` | `SystemBody` sub-tag (pinned-system store) | the atmosphere line the body's world file states (`<orbitHeight>`, world Y); written only when stated, absent reads as `ATMOSPHERE_LINE_UNSTATED`, and it sets the body's descent shell (`universe/SystemBody.java`, `space/DescentShell.java`) `[V]`. |
| `bsx`, `bsy`, `bsz`, `blx`, `bly`, `blz` | `frame` sub-tag (a pinned body's `SystemBody` compound) | the cell frame's static base — the system anchor — as a sector triple plus in-cell offsets, both LONG. A `parent` sub-tag recurses for a nested frame (a moon's), and the frame's own motion law rides beside it as the `ephemeris` sub-tag (`universe/CellFrame.java:91-111` writer, `:126-132` reader; embedded by `universe/SystemBody.java:386`) `[V]`. |
| `fx`, `fy`, `fz` | `ephemeris` sub-tag (inside `frame`, and directly in a `SystemBody` compound for the body's own offset law) | the fixed point the orbital law is expressed from, absolute blocks as LONGs; the law's parameters (`d`, `th`, `phi`, `retro`, `period`, `unit`) ride in the same sub-tag (`universe/BodyEphemeris.java:182-194` writer, `:197-205` reader) `[V]`. |

## Ship flight model keys

| Key | Where | What |
|---|---|---|
| `storedMomentumX`, `storedMomentumY`, `storedMomentumZ` | `TileReactionWheel` | N·m·s the wheel has given the hull about each ship axis (`tile/TileReactionWheel.java:37-49`) `[V]`. Durable (C10 STAT-3): a full wheel stays full across a save, an unload and a crossing, or a relog would be a free desaturation. Absent reads as 0. The flight model, recipes and readout are derived and have NO key. |
| `motionSlot` {`state`, `refusal`, `declinedBy`, `advisoriesGoneThrough` (string list, absent when empty), `arrived`, `intent` {`kind`, `range`, `target` {`kind` `ship` + `ship` (durable id), or `surface` + `dim`, `x`, `z`, or `orbit` + `dim`}}} | `TileAdvancedFlightComputer` | the craft's motion slot (ship-guidance MECH-GDN-01): the one intent it flies, its state and refusal, what declined its jump (JUMP_DECLINED only) and the jump gate's advisories its latest jump went through (MECH-GDN-13). Rides tile NBT through every crossing, so an order outlives the cut and paste; a target is a THING named by identity (a ship) or by its world and column (a surface point), so the crossing does not change what it names. Absent = an empty slot; a slot that does not read back loads EMPTY and is logged `[V]`. |

## Ship ledger keys

| Key | Where | What |
|---|---|---|
| `hullRadius` | `stellurgy_shipledger` (`ShipLedgerData`, overworld MapStorage), in each `ships[]` compound | double, blocks: the radius of the smallest sphere about the ship's position holding its hull, as the ship last measured itself in its own world (space/hyperspace-and-persistence MECH-SPC-09). Written only for a ship that has measured itself; absent reads back as never measured, NaN. What a craft sent to that ship from beyond the next cell jumps out beside, whether or not the ship's world is loaded (ship-guidance MECH-GDN-08) `[V]`. |
| `arrivalFailed` | `stellurgy_shipledger`, in each `ships[]` compound | boolean: an abandoned arrival remains a settled occupant, but guidance reports its failure instead of waiting. Written and read for every settled row; a measured hull report clears the flag, an unmeasured report preserves it (`ShipLedgerData.java:177,239-240,269`; space/hyperspace-and-persistence MECH-SPC-09) `[V]`. |
| `cellVisits` | `stellurgy_shipledger`, root | a list of `{cell, visit}` compounds — each known cell's name with the space-clock tick it was last visited at. Persisted because without it every cell looks freshly visited after a restart and age-based GC never fires (`ShipLedgerData.java:245-252` read, `:279-286` write, handed to the subsystem by `loadVisits` `:183-189`) `[V]`. |
| `travelled`, `tgt`, `hyperAnchor` | `stellurgy_shipledger`, in each `transits[]` compound (one `TransitRecord` per in-flight jump) | the record's progress triple: `travelled` is blocks flown so far of the distance the flight was priced at; `tgt` is the target cell as a `GalacticCoord` sub-compound (with `org` naming the origin — a mid-flight state is origin name, target name and progress, never a raw absolute); `hyperAnchor` is the packed `BlockPos` long of where the ship's blocks landed in their hyperspace lane, the position every later lookup about this ship is keyed on, absent when the transit holds no physical ship (`TransitRecord.java:94,102,119` write, `:138-140,147` read) `[V]`. |

## Tactical observer memory

`TacticalPictureData` writes the overworld `WorldSavedData` named `stellurgy_tactical_memory`.
Its `installations` list contains `owner` and `memory`; ship owners use the durable craft id,
ground owners a private UUID. Every ground weapon-network member stores that UUID under
`ForgeData["stellurgy:tactical_memory_id"]`, written by `TacticalPictures#bind` [V]. This memento
allows a console-free or sensor-free surviving fragment to retain its identity after reload.

The memory's clock and policy fields are `tick`, `policyStamp`, `first`, `second`, `forgiveness`.
`subjects` contains qualified `subject` keys and remembered `damage`, `acted`, `unfriendlyLaunch`,
`lossRank`, optional `knowledgeClass`, and `knowledge` contributions (`source`, `value`).
`TacticalPicture#writeMemory` / `#readMemory` own the format. Geometry, held contacts and leases
are deliberately absent; a reload cannot claim an old measurement as current. Split inheritance
and maximum-on-merge are defined in fire-control-sensor INV-FCS-26.
`TacticalPictureData.java:46`, `TacticalPictureData.java:95`, `TacticalPicture.java:338` [V].

Shot NBT additionally carries `launchX`, `launchY`, `launchZ` in world coordinates. These preserve
the original muzzle separately from the moving position and from its current frame's coordinates;
`Shot.java:208` / `Shot.java:244` own both directions (projectile-substrate INV-SHOT-12) [V].

## Weapon-order keys

The order compound also carries `contactToleranceFirst`, `contactToleranceSecond` (fractions of
full installation strength), `contactForgivenessPerTick` (fraction per server tick),
`contactToleranceStamp` (overworld total tick) and `contactMemoryId` (ground installation UUID).
`WeaponNetworkState.java:377` (`writeOrders`) and `WeaponNetworkState.java:408` (`adoptOrders`)
own this symmetric format [V].

| Key | Where | What |
|---|---|---|
| `weaponOrders` | weapon console TE (`TileWeaponConsole#writeToNBT` / `#readFromNBT`) | compound: the battery's orders, written by `WeaponNetworkState#writeOrders`, read by `#adoptOrders` `[V]` |
| `accessCode`, `holdFire`, `hullAllegiance` | inside `weaponOrders` | string; boolean; `HullAllegianceRule` enum NAME (an unknown name logs a warning and reads as the default rule) `[V]` |
| `targetX` / `targetY` / `targetZ` | inside `weaponOrders` | doubles, only when a point target is set `[V]` |
| `targetEntityMost` / `targetEntityLeast` | inside `weaponOrders` | a creature target's UUID (`setUniqueId("targetEntity")`) `[V]` |
| `targetShip` | inside `weaponOrders` | a ship target's durable id `[V]` |
| `designatedContact` | inside `weaponOrders` | opaque held-picture key; geometry is not saved. A restored designation waits for a fresh measurement of that same key `[V]` |
| `weaponOrdersStamp` | weapon console TE | long: `World#getTotalWorldTime` of the orders' last write; the freshest console seeds a rebuilt network (weapons MECH-GUN-43) `[V]` |

The tactical readout's NBT is transient wire data, not another saved picture: `contacts` contains
`key`, `x/y/z`, `class`, `quality`, `age` and `designation`; `designationLost`, `sensors` and
`degraded` describe the instrument state. The console's own status readout on the same wire adds
`onTarget` — how many of the battery's guns are on their target, beside the totals for `guns` and
the out-of-arc `saturated` — and `toleranceFirstPercent`/`toleranceSecondPercent`, the network's
contact-tolerance steps written as percents for the screen's editable tolerance fields
(`TileWeaponConsole.java:546-547,553` write; `:623-628,655-657` read) `[V]`. The console's tolerance editor is seeded from the same
readout: `forgivenessPercentPerMinute` is the contact-tolerance policy's forgiveness rate converted to
percent per minute for display, written by `TileWeaponConsole#readoutTag` and read once into the
editor's fields (`TileWeaponConsole.java:548,658`) `[V]`. Its measured-only field boundary is owned by
`fire-control-sensor` INV-FCS-28. Only the order's `designatedContact` persists; no snapshot geometry
is restored from this readout.

## The repair bay (2026-10-06)



| Key | Where | What |
|---|---|---|
| `reserve` | repair bay TE (`TileRepairBay#writeToNBT` / `#readFromNBT`) | compound written by vanilla `ItemStackHelper.saveAllItems` (its `Items` list): the reserve of finished blocks `[V]` |
| `energy` | repair bay TE | int: the FE buffer's contents. The SIZE is not saved — it is the config's (`repairBayEnergyCapacity`), read live `[V]` |
| `credits` | repair bay TE, rocket service station TE | list of `{item, stages}`: stages paid for and not yet spent, keyed by `<item registry name>@<meta>`; only positive entries are written. Written by `BayEngine#writeTo` into the machine's own tag — for the station since 2026-10-06 `[V]` |
| `banked` | repair bay TE, rocket service station TE | int: energy already put toward the next step of work — what makes a bay (and the station's own repair) resumable (C20 REPAIR-8); `BayEngine#writeTo` `[V]` |

**Not saved, deliberately**: the bay's claimed position, its answer (`RepairOutcome`) and its size —
the claim is transient by C20 REPAIR-13 (the claim map in `BlockDamageSavedData` is an instance field
never written to NBT), and the answer and size are re-derived at the bay's first look after load.

## Physical autonomous drivers

The flight computer's `driverStations` is a list of packed long block offsets relative to that
computer, not absolute world positions. Pilot-seat and AI-core link writers register the offsets;
real destruction removes them. Rigid relocation preserves them. The AI core writes `afcLinked`
and `afcOffset` with the same relative-link meaning as other ship components, plus `aiCoreEnergy`
(stored FE). Paid operating time is runtime-only and is not restored from a save.

Crew use the ordinary entity UUID, equipment and persistence NBT supplied by `EntityCreature`.
There is no custom owner, faction or allegiance tag. The AI screen's split-word energy/capacity,
status and initial-reception mask are transient container data, not another saved authority.

Both physical hosts save their `DecisionBrain` doctrine, decision count, next permitted decision
time and positive hit timestamps. Doctrine is typed internal NBT: ordered rungs, closed predicates,
explicit command compositions, tolerance and own-part thresholds. Missing required fields refuse
the program with `INVALID_PROGRAM` and a diagnostic; they never select a substitute policy.
Snapshot/audit caches and subscriptions are transient. Observation coverage restarts after a gap;
remembered positive hits remain evidence, but a gap cannot prove that no hit happened.
Measured motion targets save their position, extent radius, expiry and logical cell alongside the
ordinary intent. A recycled dimension slot does not make a measurement valid in a different cell.

| Keys | Representation and meaning |
|---|---|
| `decisionDoctrine`, `decisionNotBefore`, `decisionCount`, `decisionHitTicks` | doctrine compound, absolute server-clock eligibility tick, completed selection count and list of positive hit ticks |
| `ladder`, `partThresholds` | ordered program compound and own-subsystem threshold list |
| `firstDamageFraction`, `secondDamageFraction`, `forgivenessFractionPerTick` | explicit contact-tolerance fractions and per-tick forgiveness |
| `subsystem`, `minimumIntactFractionForWorking`, `minimumFunctioningFraction` | subsystem enum and both archetype part-fraction thresholds |
| `minimumIntervalTicks`, `cadenceTicks`, `rungs` | bounded scheduling intervals and ordered rung compounds |
| `label`, `behaviour`, `predicates` | audit label, command composition and conjunction of typed terms; an absent predicate list is invalid |
| `kind`, `quantity`, `comparison`, `threshold`, `windowTicks`, `class`, `condition` | closed predicate encoding; hit thresholds are nonnegative whole counts, windows are ticks |
| `name`, `motion`, `rangeBlocks`, `weapons`, `classification`, `maximumContactAgeTicks`, `sensors`, `route` | namespaced behaviour and explicit ordinary command slots; absent sensors means retain, route is required exactly for ROUTE motion |
| `measuredX`, `measuredY`, `measuredZ`, `measuredRadius`, `measuredUntil`, `measuredCell` | held world geometry, observed envelope radius, inclusive expiry and optional logical space cell; region holding uses the same geometry representation |
| `designationProvenance` | PLAYER or AUTONOMOUS for a saved explicit weapon designation; unknown values refuse the designation |

## The vendored substrate's mountables

The vendored physics tree ships its own seat family beside Stellurgy's pilot seat: a passenger-chair
tile that spawns a mountable chair entity for its rider, and plain mountables that glue a body to a
ship. Both are registered and player-reachable (`ValkyrienSkiesMod.java:225,232` registers the chair
tile and block; `RegisterEvents.java:86,92` the entities), so their save keys are contractual here.

| Key | Where | What |
|---|---|---|
| `vs_mount_pos_x`, `vs_mount_pos_y`, `vs_mount_pos_z` | `EntityMountable` entity compound (vendored substrate) | where this mountable holds its rider — the mount position, meaningful only together with `vs_coord_type` (`valkyrienskies/…/EntityMountable.java:153-155` write, `:137-138` read) `[V]` |
| `vs_coord_type` | `EntityMountable` entity compound (vendored substrate) | which frame the mount-position triple is in: a `CoordinateSpaceType` ORDINAL, world-global or a ship's subspace. Ordinal-valued, so reordering the enum silently reinterprets every saved mount (`:157` write, `:139` read) `[V]` |
| `vs_ref_pos_present`, `vs_ref_pos_x`, `vs_ref_pos_y`, `vs_ref_pos_z` | `EntityMountable` entity compound (vendored substrate) | whether the mountable names a parent ship, and a block position inside that ship it resolves the ship by — for a chair, the chair block itself. The position keys are written only when present (`:159-163` write, `:141-143` read) `[V]` |
| `has_chair_entity`, `chair_entity_uuid` | `TileEntityPassengerChair` tile compound (vendored substrate) | whether the chair holds a mounting entity, and that entity's UUID — the chair re-finds the entity to decide emptiness and to remove it when the block breaks (`valkyrienskies/…/TileEntityPassengerChair.java:78,80` write, `:87-88` read) `[V]` |

## The AFFS contour injector's scan reading

| Key | Where | What |
|---|---|---|
| `frameCount` | `TileEntityContourInjector` tile compound | how many contour-frame blocks the injector's geometry scan last found (`affs/te/TileEntityContourInjector.java:85`); written `:545`, read back `:560`, and carried on the update tag (`getUpdateTag` → `writeToNBT`, `:567`) so a client's copy of the tile holds the same reading. The scan reruns every server tick; the saved value seeds the change test that decides whether the first post-load scan pushes a client update (`:55`, `:110-115`) `[V]` |
