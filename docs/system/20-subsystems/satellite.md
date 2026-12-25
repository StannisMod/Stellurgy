---
id: satellite
owns: [satellite/, tile/satellite/, api/satellite/, entity/EntitySatellite, client/render/entity/RenderSatellite]
entrypoints: [SatelliteBase#bringUpToNow, SatelliteLife#bringUpTo, SatelliteWeatherController#tickEntity, TileSatelliteBuilder#assembleSatellite, TileSatelliteTerminal#performFunction, TileTerraformingTerminal#update, EntityRocket#deploySatelliteFromHatch, SatelliteRelease#releaseAt, SatelliteMaterializer#onChunkLoad, EntitySatellite#onUpdate]
depends-on: [api-public, dimension-planets, network-wire, items, util-core, world-gen, wirelessdata, space, universe, environment]
depended-by: [misc-oddities, blocks, items, commands-gameplay]
contracts: [C1, C2, C3, C4, C19, C34]
confidence: high
---

## Purpose

Concrete satellite *types* (the orbital devices a player builds and launches), the three
ground-side tiles that build, query and drive them, and the satellite as a **physical object on
its orbit**. Each satellite is a record in a planet's `DimensionProperties` satellite list: its
type's behaviour (`tickEntity`, `performAction`, NBT), the parts it was built from, and — once a
rocket has released it — its orbit. Where its body's space cell is live, the record is also
**present**: a block-sized entity standing at its point, oriented by its parts, clickable for a
repair in orbit and destructible. The cell's frame flies the orbit (C19 FRAME-5), so the satellite
stands still in the cell as a parked ship does; its phase is computed from its orbit and the clock,
and changes only its relation to what does not fly with the frame — the body's field, the turning
surface, the star. The abstract base (`SatelliteBase`, `SatelliteProperties`, `SatelliteRegistry`,
`DataStorage`) lives in `api-public`; the orbit value (`SatelliteOrbit`) and the instrument subject
(`InstrumentSubject`) beside it are owned here.

## Responsibility boundary

Owns: every concrete `SatelliteBase` subclass under `satellite/`; the `SatelliteData`
data-satellite family; the builder / control-center / terraforming-terminal tiles under
`tile/satellite/`. Owns their per-type NBT keys and tick logic.
Types here that need neither registration nor the mod's bootstrap live in the mod's pure root (`src/pure/java`),
keeping their packages; the `checkModuleBoundary` build task holds that line.
Does NOT own: `SatelliteBase`/`SatelliteProperties`/`SatelliteRegistry`/`DataStorage`
(api-public), the satellite ID-chip / biome-changer / ore-scanner *items* (items), the
satellite list persistence on `DimensionProperties` (dimension-planets), the
`nextSatelliteId` counter (`DimensionManager`, dimension-planets), the particle/machine
packets (network-wire), `BiomeHandler`/`TerraformingHelper`/`WeightEngine`/
`PlanetaryTravelHelper` (util-core).

## Key types

| class | role |
|-------|------|
| `SatelliteData` (abstract) | data-collecting satellite: buffers `DataStorage`; collects with power on its orbit's grid (MECH-SAT-24); base for the four scanners `satellite/SatelliteData.java:23` |
| `SatelliteComposition` / `SatelliteDensity` / `SatelliteMassScanner` / `SatelliteOptical` | `SatelliteData` subclasses locked to one `DataType` (COMPOSITION / ATMOSPHEREDENSITY / MASS / DISTANCE) `SatelliteComposition.java:10`. ⚠️ `SatelliteDensity` is registered but **UNREACHABLE** — bound to no `itemSatellitePrimaryFunction` metadata (0-4 = optical/composition/mass/microwave/oreMapping) and no recipe ships |
| `SatelliteOreMapping` | on-demand chunk ore scanner; opens GUI 100, no data buffer `SatelliteOreMapping.java:68` |
| `SatelliteMicrowaveEnergy` | `IUniversalEnergyTransmitter`; beams stored power down, scaled by config `SatelliteMicrowaveEnergy.java:16` |
| `SatelliteBiomeChanger` | terraform-by-radius: queues block positions, rewrites biomes on tick `SatelliteBiomeChanger.java:23` |
| `SatelliteWeatherController` | three-mode hydrology/weather driver (rain / drain / flood) `SatelliteWeatherController.java:45` |
| `SatelliteSpyTelescope` | stub — all bodies empty / commented `SatelliteSpyTelescope.java:9` |
| `SatelliteDefunct` | placeholder returned for unresolved satellites (no-op) `SatelliteDefunct.java:9` |
| `TileSatelliteBuilder` | multiblock: assembles a satellite item from part slots; copies chips `TileSatelliteBuilder.java:31` |
| `TileSatelliteTerminal` | Satellite Control Center: chip → link → data download + erase button `TileSatelliteTerminal.java:56` |
| `TileTerraformingTerminal` | redstone-gated tile that drives a biome-changer chip's terraform loop `TileTerraformingTerminal.java:49` |
| `SatelliteOrbit` | a circular orbit's elements — radius, inclination, node, the body's gravitational parameter, the release tick — and the phase and position computed from them; a `Trajectory` for the environment `api/satellite/SatelliteOrbit.java:18` |
| `InstrumentSubject` | what a primary function looks at: the body, or space `api/satellite/InstrumentSubject.java:7` |
| `SatelliteAssembly` | the one sum of a chassis' parts into properties, read by assembly and by repair `satellite/SatelliteAssembly.java:13` |
| `SatellitePlacement` | the altitudes a body admits, the orbit a release gets, the point a satellite stands at `satellite/SatellitePlacement.java:26` |
| `SatelliteRelease` | the ship-side release: the site an acting craft's tile releases from, and the one computation both surfaces call `satellite/SatelliteRelease.java:47` |
| `ReleaseWant` | what a type's purpose wants of its orbit — the quantity it optimizes and the inclination it prefers, derived from the type, never stored `api/satellite/ReleaseWant.java:15` |
| `SatelliteAttitude` | which way the parts face at a tick: the nearest star, the body `satellite/SatelliteAttitude.java:26` |
| `SatelliteMaterializer` | stands a satellite's entity up where its live cell's chunk loads, or at release `satellite/SatelliteMaterializer.java:33` |
| `OrbitalPartsInventory` | a satellite's parts as the builder panel's seven slots, for a repair in orbit `satellite/OrbitalPartsInventory.java:24` |
| `EntitySatellite` | the satellite's presence in a live cell: kinematic, never saved, clickable, destructible `entity/EntitySatellite.java:47` |
| `RenderSatellite` | draws the chassis, its dish and antennas, and each part facing by rule `client/render/entity/RenderSatellite.java:34` |
| `SatelliteAccrual` | a satellite's power, data, part wear, data losses and readings over whole segments of its orbit — pure, never ticked `satellite/SatelliteAccrual.java` |
| `SatelliteLife` | brings a satellite up to a tick: its body, field, star and chassis parts into the accrual, the doses back onto the parts `satellite/SatelliteLife.java` |
| `RadiationWear` | the measured laws: shield factors, electronics budget, panel curve, memory upsets `satellite/RadiationWear.java` |
| `FailureJournal` | a satellite's dated record of what failed aboard, bounded `satellite/FailureJournal.java` |
| `DoseReadings` / `SatelliteDosimeter` | a dosimeter's dated readings, "absent here" over a fieldless body; the satellite type that takes them `satellite/DoseReadings.java`, `satellite/SatelliteDosimeter.java` |
| `Downlink` | the terminal's place on its turning body and the line of sight from it — pure `satellite/Downlink.java` |
| `OrbitalRegistryList` | the orbital registry's list rule: id order, the never-listed mission keys, a rescan's selection survival — pure; the registry mechanic is `space-stations` MECH-STN-20 `satellite/OrbitalRegistryList.java` |
| `GroundContact` | hands a terminal, a satellite and the bodies between them to `Downlink` at a tick `satellite/GroundContact.java` |
| `TerminalReadout` | what a terminal has downloaded: rows by entry number since its last contact, and that contact's summary `tile/satellite/TerminalReadout.java` |
| `ModuleSatelliteTerminal` / `ModuleSatelliteReadout` | the terminal's two pages, drawn from its client copy `inventory/modules/` |

## Mechanics

- **MECH-SAT-01** — retired.
- **MECH-SAT-02 Data offload.** `SatelliteData.performAction` pushes the whole buffer into an
  adjacent `IDataHandler` tile via `addData` and removes what was accepted. [V] `SatelliteData.java:62`
- **MECH-SAT-03** — retired.
- **MECH-SAT-04 Ore scan.** `SatelliteOreMapping.scanChunk` charges 1000 RF base + `zoom·(250|375)`
  RF, columns the world, and returns an ore-vs-other density grid; filtered scan requires
  `maxDataStorage==3000`. [V] `SatelliteOreMapping.java:77,142,221`
- **MECH-SAT-05 Microwave transmit.** `transmitEnergy` sends `round(microwaveRecieverMulitplier ·
  (powerPerTick-1))` RF from the battery per pull. [V] `SatelliteMicrowaveEnergy.java:61`
- **MECH-SAT-06 Biome change.** `SatelliteBiomeChanger.performAction` floods a noisy square of
  `(radius+noise)` around the target into `toChangeList` (y forced to 0); `tickEntity` drains
  120 RF per block and calls `BiomeHandler.terraform`, up to 10 blocks/tick. [V] `SatelliteBiomeChanger.java:88,120`
- **MECH-SAT-07 Weather modes.** `mode_id` 0=rain, 1=drain, 2=flood. On mode change
  `applyWeatherMode` sets the planet's rain marker (+1/-1) and toggles `WorldInfo` raining;
  `performAction` recomputes `viable_positions` per mode; `tickEntity` mutates one water/air
  block per tick with particle packets. `setDead` releases the rain marker (rain/drain only).
  [V] `SatelliteWeatherController.java:98,174,283,200`
- **MECH-SAT-08 Satellite assembly.** `TileSatelliteBuilder.assembleSatellite` reads power/data from
  part slots 1-6 and complete configured hardware mass (chassis + primary + modules) through
  `SatelliteAssembly.assembledPropertiesOf` (720 RF of base buffer on top
  of the batteries) — the parts stay in the chassis' own `inv`, so a launched satellite carries
  them — mints `SatelliteProperties` with a fresh id from
  `DimensionManager.getNextSatelliteId()`, stamps the chassis (`ItemSatellite`) and the id
  chip via `sat.getControllerItemStack`, then moves chassis→holding→(output after
  `completionTime`). Gated by `canAssembleSatellite` (needs primary function, a power gen,
  and an acceptable controller chip). [V] `TileSatelliteBuilder.java:98,69` [T] `SatelliteBuilderPressBuildContractTest.java:76,133`
- **MECH-SAT-09 Chip copy.** Button 1 copies a satellite/planet/station/ore-scanner chip into
  a blank second chip (holding slot), decrementing the source. [V] `TileSatelliteBuilder.java:144,160`
- **MECH-SAT-10 Terminal link + download.** A try resolves the satellite from the slot-0 id chip and
  comes to the first refusal that holds — no satellite, no power, out of the terminal's planetary
  system, not in orbit, no place to see from, out of sight of its dish, in sight but silent
  (INV-SAT-07); in contact a `SatelliteData` transfers its buffer via `performAction` and every type
  sends its journal and readings (INV-SAT-08). Button 0 asks for a contact now (packet id 100) and
  pays the try's power whether the satellite answers or not; button 1 = erase (id 101) which removes
  the satellite from its dim and blanks the chip; a chip put in is tried at once.
  [V] `TileSatelliteTerminal.java:172,182,425` [T] `SatelliteTerminalChipRecognitionTest.java:87,133`,
  `SatelliteClientGroupTest#aDownloadRequiresADataSatelliteInRangeAndEnoughTerminalPower`
- **MECH-SAT-11 The terminal's own poll.** With a chip in slot 0 the terminal tries the same contact
  every 16 ticks on its own phase (`Math.floorMod(pos.hashCode(), POLL_PERIOD_TICKS)` — N terminals
  spread N tries over the period instead of stacking them on one tick); the machine framework spends
  the try's power before the poll's body runs, and a poll the store cannot pay for settles `NO_POWER`
  without spending. Nothing else gates the poll — no plug, adjacency or backoff.
  [V] `TileSatelliteTerminal.java:64,146` `TileEntityRFConsumer.java:115`
  [T] `SatelliteClientGroupTest#aDownloadRequiresADataSatelliteInRangeAndEnoughTerminalPower`
- **MECH-SAT-12 Terraforming terminal.** `TileTerraformingTerminal.update`: if a valid
  biome-changer chip is present and the block is redstone-powered, sets the visual `STATE`,
  syncs power/rate to nearby clients (packet id 22), and — when `enableTerraforming` — runs up
  to 1000 iterations draining the chip battery (80 RF each) and terraforming the next planet
  position via `TerraformingHelper`. [V] `TileTerraformingTerminal.java:132,172`
- **MECH-SAT-13 Data item transfer (terminal).** `loadData`/`storeData` move data between the
  terminal buffer and an `IDataItem` in slot 1, moving only what the receiver accepts.
  [V] `TileSatelliteTerminal.java:440,476`

### The satellite on its orbit

- **MECH-SAT-14 [V][SYS] An orbit is its elements; the phase is computed.** A released satellite holds
  a circular orbit: radius from the body's centre, inclination, the longitude of the ascending node, the
  argument of latitude at the epoch, the body's gravitational parameter (Earth's, 3.986 004 418e14 m³/s²,
  times the body's mass in Earth masses) and the release tick. Its phase — the angle from the node —
  starts at the epoch's argument of latitude and advances at `√(μ/r³)`, one game
  tick standing for 3.6 s, and its position is computed in the body-centred frame whose axes do not turn
  with the body, z along the spin axis: the frame the environment is asked in. Nothing ticks. At a
  node-start release (u0 = 0, the rocket's path) the node lies under the body's meridian 0 and the
  satellite is at the node; meridian 0 is where `BodyRotation` puts it — the sidereal turn the body's
  solar day implies (`environment` MECH-ENV-07), angle zero at tick zero — the same rule the field turns
  by. A release through a position computes node and argument to start at that position (C34-1, C34-2).
  `SatelliteOrbit.java:63-128,151-160`, `BodyRotation.java:27-30`, `SatellitePlacement.java:142-211`.
  FOR: maintainer 2026-10-20, asked *"фазу считать по времени из элементов орбиты"*, answered *"этот"*.
- **MECH-SAT-15 [V][BEH] Where it stands.** The cell's frame flies the orbit, so the satellite stands
  still in its body's cell: at the body's address displaced by its place on the orbit at release — for a
  node-start release the node, for a release through a position that position itself (C34-7) — in
  chart blocks along the cell's axes — x stays x, the spin axis is Y, y is −Z. Two node-start releases
  at different ticks stand at different points; a release through a position stands at that position
  whatever the tick. A satellite with no orbit, a body the universe does not name,
  or a cell with no lattice gives no point. `SatellitePlacement.java:249-277`, `SatelliteOrbit.java:162-191`.
  FOR: maintainer 2026-10-20: *"У нас и корабль "стоит" на орбите. Спутник будет так же стоять"*.
- **MECH-SAT-16 [V][BEH] Release: the orbit is chosen on the guidance computer.** When a rocket deploys
  a hatch's satellite, the orbit is the body's at the altitude and inclination set on its guidance
  computer — with no altitude set, the body's orbit line (its line's world Y is its altitude, a world
  block being a metre); with no inclination, equatorial; a rocket with no guidance computer releases at
  both defaults. A body admits altitudes from its descent shell (below it there is no cell to stand in)
  to its sphere of influence (beyond it the satellite is no longer in its frame). Outside them, or about
  a body with no size, mass or sphere, no orbit exists: the satellite stays in the hatch and the pilot is
  told. The guidance computer's screen shows the range and whether the setting is inside it — the server
  computes it, the client is told. A release through a craft that holds a place — the flight computer's
  release tab or the satellite bay's own button — computes the orbit from where the craft stands instead:
  radius, node and start phase from the place, the inclination the player's inside the admissible range
  or the purpose's default (C34-7..C34-10, MECH-SAT-34). `EntityRocket.java:2608-2650`, `SatellitePlacement.java:114-211`,
  `TileGuidanceComputer.java` (`statedReleaseAltitudeM`, `computeReleaseStatus`). FOR: maintainer
  2026-10-20, choosing how a satellite gets its orbit: the altitude and inclination set at launch on the
  rocket's guidance computer, the planet's orbit line by default; 2026-10-21 on the bounds: *"да"*.
- **MECH-SAT-17 [V][BEH] Presence in a live cell.** A satellite's entity exists only in a loaded chunk
  of the live cell that holds its point: it is stood up when that chunk loads, and at release when it is
  already loaded. It is never saved with the cell — the record is the satellite — so a reload or a
  re-bound slot cannot duplicate it, and it dies once its record has left its body's list. It is
  kinematic: it integrates nothing, never moves, and is no physics ship. With no live cell the subsystem
  does no work for it. `SatelliteMaterializer.java:40-99`, `EntitySatellite.java` (`onUpdate`,
  `writeToNBTOptional`). FOR: maintainer 2026-10-20 on the satellite as an entity rather than a one-block
  ship: *"её можно уничтожить, и она кликабельна"*; 2026-10-21 on where it is while nobody sees it:
  *"ок"*.
- **MECH-SAT-18 [V][BEH] Attitude.** Its power generation faces the nearest star of its system and its
  dish its body, along the vectors the cell's sky is drawn along: the star's position at the tick minus
  the satellite's point, through the frames. Recomputed every 20 ticks — the sky feed's cadence — on a
  phase smeared by satellite id, and at once on its first update; the satellite's own phase is not
  applied, because the cell does not draw it. `SatelliteAttitude.java:51-82`, `EntitySatellite.java`
  (`onUpdate`). FOR: maintainer 2026-10-20: *"солнечные панели - к ближайшей звезде … тарелка для
  передачи данных - к планете"*; 2026-10-21 on the star of the cell's sky: *"согласен"*.
- **MECH-SAT-19 [V][BEH] Instruments face what the primary function surveys.** A data satellite's
  instruments face by the quantity it collects — distance is read across space, so away from the body;
  every other quantity is the body's, so toward it; a device that acts on its world faces it. Derived
  from the type, never stored. `DataStorage.java` (`DataType#subject`), `SatelliteData.java`
  (`instrumentSubject`), `SatelliteBase.java` (`instrumentSubject`). FOR: maintainer 2026-10-20:
  *"всякие измерительные приборы, если он исследует космос - от планеты, если исследует планету - к
  планете"*.
- **MECH-SAT-20 [V][BEH] Repair in orbit.** Right-click opens the builder's part panel on the satellite's
  own chassis: its seven slots at the builder's places. The primary function (slot 0) may be taken out and
  takes only a primary function of the satellite's own type — another type would make another satellite
  with another controller — so one the dose has stopped can be renewed. Before any change the satellite's
  life is brought to the present with the parts it had; every change re-sums the properties through the
  one sum assembly uses, keeps the satellite's id and type, and is sent to every client.
  `OrbitalPartsInventory.java` (`sameTypePrimary`, `partsBeforeChange`, `store`), `SatelliteAssembly.java`,
  `EntitySatellite.java` (`processInitialInteract`, `getModules`). FOR: maintainer 2026-10-20: *"По клику
  открывается... ну пока что пусть такая же панель, что и в сборнике. Это интерактивный ремонт"*; on a dead
  satellite being repairable this way; 2026-10-21 on slot 0 never changing the type: *"ок"*.
- **MECH-SAT-21 [V][BEH] Destruction leaves nothing.** An explosion or a projectile destroys a satellite,
  and so do two blows from a player within 5 ticks — the first is taken for a missed click. Its record
  leaves its body's list, a zero-strength explosion plays (sound and particles, no damage), and nothing
  drops. `EntitySatellite.java` (`attackEntityFrom`, `destroy`). FOR: maintainer 2026-10-20: *"При
  разрушении, по сути взрыве, спутника ничего не остаётся. Только анимашка взрыва"*; 2026-10-21 on the
  two blows: *"ок"*.

### The dose on its parts

- **MECH-SAT-22 [V][SYS] Its life is computed when asked, on a fixed grid.** A released satellite's power,
  data, wear and failure journal are not ticked: they are brought up to the space clock's present when
  something reads or spends them — a terminal's download, its own status, a repair, a microwave receiver's
  pull, an ore scan, and every 20 ticks while its entity stands in a live cell. Time is cut into segments
  of a 64th of its orbital period counted from the orbit's epoch; only whole segments are taken, each is
  evaluated at its middle, and its chance is drawn from a generator seeded by the satellite and the
  segment's index. A type that acts on its world every tick (the biome changer, the weather controller,
  missions) is still ticked, and brings its life up to date first. A satellite with no orbit is not in
  space and accrues nothing. `SatelliteAccrual.java` (`advance`), `SatelliteLife.java` (`bringUpTo`),
  `SatelliteBase.java` (`canTick`, `bringUpToNow`). FOR: maintainer 2026-10-21, on making the per-tick
  accrual lazy: *"ок"*; and on the grid, taken *"по рекомендациям"*.
- **MECH-SAT-23 [V][SYS] Power comes from the star, and the body hides it.** Its panels give power only
  while the point on its orbit is outside the body's cylindrical shadow along the direction to the nearest
  star; the star's direction is read on a fixed grid of a tenth of a day. Every satellite spends 1 power
  unit per tick on upkeep; the battery holds between empty and its capacity. `SatelliteAccrual.java`
  (`sunlit`, `advance`), `SatelliteLife.java` (`starDirection`). FOR: maintainer 2026-10-21, on the
  body's shadow belonging to the dose's computation: *"согласен"*, and including it, *"по
  рекомендациям"*.
- **MECH-SAT-24 [V][SYS] An instrument works when its power is covered, and only then.** The draw of an
  instrument and its ticks of work per data point are the instrument's own — its primary function's type
  states them, however large the panels: a data instrument draws 2 per tick and takes 316 ticks per point,
  the dosimeter draws 1 (the basic build's balance, a 4-unit panel, kept). Segment by segment, the
  instrument runs the whole segment when what the battery holds plus what the panels give over it, after
  upkeep, covers its draw; otherwise it does nothing that segment and spends nothing. A data instrument
  with its buffer full does not run. So worn panels and long eclipses on a small battery mean fewer points,
  with nothing lost. `SatelliteAccrual.java` (`advance`), `SatelliteData.java`, `SatelliteDosimeter.java`
  (`payload`). FOR: maintainer 2026-10-20, on the next contact window showing *"that less arrived than the
  power allowed"*; 2026-10-22 on the draw and the rate being the instrument's, *"да, оба на прибор"*, on an
  instrument short of power stopping, *"прибор перестает производить то, что он производит, то есть
  работать"*, and on the battery powering it and the figures, *"Да, норм"*.
- **MECH-SAT-25 [V][SYS] The dose reaches each part as it is placed.** From the body's field along its
  orbit, each segment gives a dose per belt (inner-belt protons, outer-belt electrons, Gy(Si) behind the
  reference shield, times the configured scale). The panels take the whole of it. What sits inside the
  chassis — the primary function and the data units — takes it thinned by a shield part if one is
  installed: protons by 117/64.7, electrons by 1266/1.5 (Shields-1, SHIELDOSE-2 for an aluminium sphere,
  0.535 → 3.00 g/cm²); the shield part weighs that step of aluminium over a block-sized satellite's six
  square metres, nominally 148 kg. The part is an ordinary aluminium sheet, whose mass follows the
  shared material/shape model; there is no separately manufactured screen item. The battery and the
  sheet take none. The dose is held on each part's own item, so
  a part carries its wear wherever it goes. `SatelliteAccrual.java` (`advance`), `RadiationWear.java`,
  `SatelliteLife.java` (`partOf`, `DOSE_KEY`). FOR: maintainer 2026-10-20, *"и то и другое в зависимости
  от дозы"* and the per-part rule, *"да"*; 2026-10-21, the shield covers what is inside
  the chassis and thins each belt by its own factor, *"по рекомендациям"*.
- **MECH-SAT-26 [V][SYS] Each part has a budget.** Electronics stop at 50 Gy (5 krad — NASA's SmallSat note:
  most commercial components tolerate 5 krad). A panel gives `1 − 0.2·log10(1 + D/316 Gy)` of its power —
  the triple-junction datasheet curve, carried onto our dose by the 15-year geostationary design point —
  and nothing once that reaches zero. A part that stops is journalled with its slot; it adds nothing to
  the satellite's sum but its mass. A stopped primary function is a dead satellite: it collects, reads,
  transmits and scans nothing but its journal — what it recorded up to and including its own failure still
  goes out at the next contact — and stays in its body's list and in orbit. A stopped data unit takes its
  capacity with it, and the points over the new capacity are lost and journalled.
  `RadiationWear.java`, `SatelliteAccrual.java`, `SatelliteAssembly.java`, `SatelliteLife.java`
  (`functioning`). FOR: maintainer 2026-10-20, a part past its budget stops; 2026-10-21 on the
  figures, *"по рекомендациям"*.
- **MECH-SAT-27 [V][SYS] Memory upsets destroy data.** Each buffered point is lost in a segment with
  probability `1 − exp(−k·D_p)`, `D_p` the protons reaching the memory and `k` = 1.5e-14 cm²/bit (a
  commercial 65 nm SRAM) × 1.08e9 protons/cm² per Gy × 8·2²⁰ bits (a 1 MB point — a choice). Each
  segment's losses are one journal entry with their count. `RadiationWear.java`
  (`pointLossProbability`), `SatelliteAccrual.java` (`binomial`). FOR: maintainer 2026-10-20, data points
  dropped with a probability proportional to the dose rate, each loss journalled.
- **MECH-SAT-28 [V][BEH] The failure journal.** A satellite keeps its own dated record: data lost, a part
  stopped, data that no longer fit — each with its tick and its phase on the orbit. It holds 256 entries;
  older ones are dropped and counted. It is evidence about the device, never a measurement of the place.
  `FailureJournal.java`. FOR: maintainer 2026-10-20, the device's own dated journal, *"да"*.
- **MECH-SAT-29 [V][BEH] The dosimeter.** A primary function (`satellitePrimaryFunction` metadata 7, type
  `dosimeter`) that reads the trapped dose rate at the satellite's point once per segment, while its
  electronics work and its power is covered (MECH-SAT-24), with the tick and the phase; over a body with no field the reading is "absent here".
  1024 readings are held, older ones dropped and counted. The quantity is `DataType.RADIATION_DOSE_RATE`,
  Gy/s. `SatelliteDosimeter.java`, `DoseReadings.java`. FOR: maintainer 2026-10-20 on the quantity,
  *"Я бы взял то, что по си"*; 2026-10-21 on the dosimeter, *"по рекомендациям"*.
- **MECH-SAT-30 [V][BEH] The wear can be switched off.** With `satelliteRadiationWear` off no part takes
  dose, no point is lost, no part is stopped by its dose and nothing of that kind is journalled; power,
  eclipses and a dosimeter's readings go on. `satelliteRadiationWearScale` multiplies the dose the parts
  and the memory take. `SatelliteAccrual.java` (`Part#works`, `advance`), `SatelliteLife.java` (`rules`).
  FOR: maintainer 2026-10-21: *"Износ можно отключить, да. Но рядом с флагом надо написать, что это
  отключает и часть геймплея."*

### The downlink

- **MECH-SAT-31 [V][BEH] Contact windows.** A terminal stands on its body's turning surface where its block
  falls: a world block is a metre on the sphere, world x running east along the equator from meridian 0
  and z along the meridian, north being −z, from the world's origin. The dish sees the terminal while the
  satellite is not below the terminal's horizon and the satellite's own body does not stand between them;
  a satellite of another body of the system is placed by where the two bodies stand at that tick. Both
  turn with the space clock. A satellite on no orbit is not reached; a terminal on no body's surface — the
  universe names no body for its world, or the body has no size or does not turn — has no place to see
  from, says so, and logs why once. `Downlink.java`, `GroundContact.java`, `TileSatelliteTerminal.java`
  (`tryContact`). FOR: maintainer 2026-10-20 on a geometric downlink (*"угу"*); 2026-10-21 on the terminal's place, *"Блок
  = метр на сфере"*, and on the line of sight, *"Прямая видимость"*.
- **MECH-SAT-32 [V][BEH] The readout.** The terminal's first page says what its last try came to and what
  its last contact brought — the satellite's power and the points still aboard as it sent them, the
  points received, those lost aboard since the contact before, and the parts that failed. Its second
  page, opened by Journal, is a full-screen **segmented picture** of the band the satellite has crossed:
  each segment a block of region cells coloured by what the readings held there expect (MECH-SAT-33),
  the cells inside the band the satellite has not read tinted by the orbit field and announcing it; the
  raw log — the tail's rows, newest first, the last contact's summary and the coverage count — is pinned
  to the picture's RIGHT edge as an addition to it, never a second scene, and a tooltip on a segment
  says what the scanner saw there: the place, the readings behind it by source and mode, the
  expectation with its uncertainty, and the tail's recent rows of that place. The tail holds at most the
  configuration's `terminalReadoutTailRows` rows (default 256, today's table demoted from "the table" to
  "the detail window"; 0 holds the aggregates only — the map loses nothing, the log keeps the summary and
  the coverage, the tooltip and the series page's exposure estimate lose their rows), the oldest dropped
  and counted; the aggregates the picture is drawn from never slide (INV-SAT-40). A chip of another
  satellite starts the readout afresh. A flight recorder in the data slot adds the first probe's record
  beside the satellite's, whole, on the same time axis, each of its rows marked as the probe's and placed
  under the probe on its own orbit, its aggregates folded under its own key; a probe reading's
  expectation is drawn from the probe's readings only; taken out, the recorder takes its rows with it
  (first-probe MECH-PRB-07; `TerminalReadout.java`, `holdRecord`). The readout contract is **C35**
  (SEG-1..SEG-6). Satellite differential entries join its rows as `DIFFERENTIAL` rows brought once per
  entry by `take` under their own cursor (`differentialNext`), never folded into dose expectations, and
  formatted with the `s^-2` unit and the `OVER_RANGE` marker on overload (`TerminalReadout.java:303-309`,
  `TerminalReadout.java:381-386`, `ModuleSatelliteReadout.java:488-495`).
  Readings, never a conclusion. The client draws both pages from the
  terminal's own copy, which the server sends whenever the outcome changes or a contact brings anything;
  after each update the copy holds the outcome, the last contact, the rows and the aggregates the
  server's terminal held when it sent it (`TileSatelliteTerminal.java`, `getUpdatePacket` /
  `onDataPacket`; [T], pinned by
  `SatelliteClientGroupTest#theTerminalsCopyOnTheClientIsWhatTheServerSentForIt`).
  `TerminalReadout.java`, `ModuleSatelliteTerminal.java`, `ModuleSatelliteReadout.java`. FOR: maintainer
  2026-10-20 — on the next contact the terminal shows the failures since the last one and that
  less arrived than the power allowed; 2026-10-21 on where the table lives, *"Вторая страница
  терминала"*; 2026-12-21 on the picture itself, *"Увеличивать не надо, это костыль. И вообще, как по
  мне, не надо изображение мапить в строки терминала - надо сегментированное изображение мапить в
  показания. То есть, грубо говоря, для 256 строк это будет квадрат 8 на 8 с метками того режима, в
  котором сейчас работает сканер. И в такой концепции может и увеличить можно... а справа от картинки
  можно лог. И тултип по наведении на элемент таблицы с пояснением, что же сканер там увидел"*, on the
  tail's handle, *"сырой хвост - это тот лог справа, в дополнение к графике? Да, сделай ручку"*, and on
  the log's place, *"вот я и думал что лог будет справа. Компактно, узко и ёмко, но все же исключительно
  в дополнение к графике"*.

## State & persistence

NBT keys: see `C1-nbt-persistence` (satellite). Notes: `data` is a nested `DataStorage` in distinct scopes (the satellite
object vs the terminal tile), so the two never collide (`SatelliteData.java`, `TileSatelliteTerminal.java`);
`lastActionTime` is also GUI-synced
through `sendChanges` window props. `TileTerraformingTerminal.writeToNBT`/`readFromNBT` are **no-ops** — its state is
re-derived each tick from redstone + chip, and `powergen`/`blockpertick` exist only as packet-22 wire fields (transient).
`SatelliteSpyTelescope` NBT bodies are empty. [V] `TileTerraformingTerminal.java:301,349`

A released satellite writes `orbit` {`radius`, `inclination`, `node`, `mu`, `epoch`, `u0`} beside its
other keys — `u0`, the argument of latitude at the epoch (radians), only when it is not zero, so a
node-start release saves exactly the keys it always did (C34-3); absent means no orbit (not yet released, or a mission). Its parts are the chassis item's `inv`, inside `item`;
each part that has taken dose carries `radiationDose` (Gy) on its own item. Every satellite writes `life`
{`segments`, `energyCarry`, `collectionCarry`, `journal` {`entries` [{`tick`, `phase`, `kind`, `count`,
`slot`}], `dropped`}}; a dosimeter adds `readings` {`readings` [{`tick`, `phase`, `rate`?,
`protonRate`?, `electronRate`?}], `dropped`} and a `differential` stream compound {`entries`
[{`tick`, `phase`, `overrange`, `residual`, `uncertainty`, `rangeLimit`, `xG`, `xE`, `control`, optional `record`}],
`dropped`, `tripped`} (`SatelliteDosimeter.java:80-88`, `DifferentialReadings.java:120-143`), a
missing `rate` being absent dose (`C1`). `equipmentSince` dates deployment or a real part change;
absence remains unknown. The parts' doses and the bounded dated journal/readings are retained.
The terminal writes `outcome` and `readout` beside its `data` (keys in `C1-nbt-persistence`): its last try
(with `differentialNext` and `DIFFERENTIAL` rows carrying `residual`, `rangeLimit`, `uncertainty`, `xG`, `xE`,
`overrange`, `rescued` — `C1`, C35 `SEG-6`),
how far into its satellite's journal and readings it has read, by entry number, its rows (each reading
row carrying its `mode` byte), both sources' aggregates — `aggregates` and `probeAggregates`, lists of
{`region`, `mode`, `n`, `sum`, `squares`}, the per-region folds the picture is drawn from (C35 SEG-3) -
its dropped-row count and its last contact. A series window's save drops the probe's two halves, keeping
the satellite's own. Live state and archive identity/version ride routine updates; the bounded saved-series
archive is fetched explicitly by its viewer. Its snapshots hold active observations and equipment
confirmed by actual contact; first-probe rows are not attributed to that satellite. Where measured components
exist, `protonRate` and `electronRate` travel with their row and its total is derived from them.
A found total-only record leaves the components unknown; it is not split.
The guidance computer writes `releaseAltitude` (metres, only when one is set) and `releaseInclination`
(degrees); the flight computer writes `releaseInclination` (degrees, only while its release tab's box
holds a number — a blank box is the purpose's default, C34-8). `EntitySatellite` writes nothing: it is never saved. Its attitude rides two synced data
parameters (unit vectors as `Rotations`); its satellite id rides the spawn data.

## Invariants

- **INV-SAT-01** — retired.
- **INV-SAT-02** — retired.
- **INV-SAT-03** [V][SYS] Weather `mode_id`/`last_mode_id`/`floodlevel` round-trip through NBT; the
  `floodlevel==-1` sentinel must survive so the lazy sea-level fallback fires.
  `SatelliteWeatherController.java:372-374` write, `:379-381` read; the fallback `:52-53`. FOR: save format: satellite survives reload.
  Pinned by `SatelliteSaveTest#aWeatherControllerKeepsItsModesAndFloodLevelAcrossASave` (the round trip and
  the sentinel; the fallback itself reads a running server's galaxy and is not pinned here).
- **INV-SAT-04** [T][SYS] Microwave `teir` byte round-trips through NBT. `SatelliteMicrowaveEnergy.java:78` write, `:84` read. FOR: save format: satellite survives reload.
  Pinned by `SatelliteSaveTest#aMicrowaveSatelliteKeepsItsTierAcrossASave`.
- **INV-SAT-05** [T][BEH] Builder stamps the *same* fresh `satelliteId` into both the chassis item
  (`satId`) and the id chip (`satelliteId`); chassis slot is consumed, output stays empty until
  `completionTime`. `SatelliteBuilderPressBuildContractTest.java:76` Pinned by `SatelliteBuilderPressBuildContractTest#pressBuildAssemblesOpticalSatellite`.
- **INV-SAT-06** [T][BEH] A chip-overriding type (weatherController) rejects the default id chip in
  `canAssembleSatellite`. `SatelliteBuilderPressBuildContractTest.java:133` Pinned by `SatelliteBuilderPressBuildContractTest#pressBuildRejectsDefaultChipForChipOverridingType`.
- **INV-SAT-07** [T][BEH] What the terminal's screen says is why nothing came, or that something did. A
  try comes to the first of these that holds: no satellite on the chip; no power; the satellite outside
  the terminal's planetary system; the satellite on no orbit; the terminal with no place to see from; the
  satellite out of sight; in sight but silent, its primary function stopped — it still sends its journal, so
  the contact that finds it silent brings the failure that silenced it, and the clients are told of those rows
  though the outcome did not change; in contact with nothing new; received. "Out of sight" and "silent" are
  different outcomes, so out of contact is never read as loss.
  A chip put in is tried at once. Erase removes the satellite from its world's list and blanks the chip.
  REGIONS: `no satellite`, `no power`, `not in orbit`, `no place`, `silent`, `erase`. Out of sight and
  received are pinned as INV-SAT-38, out of range is INV-SAT-39. Pinned by
  `SatelliteTerminalChipRecognitionTest#aTerminalWhoseChipNamesNoSatelliteSaysSo`,
  `SatelliteTerminalChipRecognitionTest#aTerminalWithoutPowerSaysSo`,
  `SatelliteTerminalChipRecognitionTest#aSatelliteStillOnTheGroundIsNotInOrbit`,
  `SatelliteTerminalChipRecognitionTest#aTerminalOnAStationHasNoPlaceToSeeFrom`,
  `SatelliteTerminalChipRecognitionTest#aDeadSatelliteIsSilentInItsWindow`,
  `SatelliteTerminalChipRecognitionTest#pressEraseRemovesSatelliteFromDimAndBlanksChip`. FOR: maintainer
  2026-10-20 — "data lost because out of contact" is an honest false hypothesis beside the dose,
  so the terminal must tell the two apart.
- **INV-SAT-08** [T][BEH] Data reaches the terminal only from a data satellite; a satellite of any type
  sends its journal and readings. `TileSatelliteTerminal.java` (`tryContact`). Pinned by
  `SatelliteClientGroupTest#aDownloadRequiresADataSatelliteInRangeAndEnoughTerminalPower`. FOR: MECH-SAT-28,
  MECH-SAT-29 — the journal and the dosimeter's readings are read through the terminal.
- **INV-SAT-09** [T][BEH] `TileTerraformingTerminal` hides its Forge-Energy / Tesla capability so
  probes/pipes see no energy handler. `TileTerraformingTerminal.java:330-345`
  Pinned by `TerraformingTerminalSmokeTest#energyPipesCannotSeeAnyTerminalEnergyCapabilityOnAnyFace`:
  with the energy APIs registered, both capability discovery and handler retrieval are hidden for
  the unsided query and every face, including Tesla consumer, producer and holder interfaces.
- **INV-SAT-10** [T][BEH] `maxQueuedBlocks` bounds a biome changer's `toChangeList` PER SATELLITE: 1 024
  until that satellite's first `performAction`, which raises its own cap to 8 000. The cap is per satellite, never a
  mutable static that one satellite's action would raise for every changer.
  `SatelliteBiomeChanger.java:24,114,125`
  Pinned by `SatelliteCoverageGapsTest#aBiomeChangersFirstActionRaisesOnlyItsOwnQueueLimit`:
  two registered changers stop at the ordinary limit, then only the one acted on accepts the
  expanded queue; further requests cannot exceed either limit.
- **INV-SAT-11 [T][SYS] The phase is the clock's.** At every tick a released satellite's position lies at
  its orbit's radius from the body; one period of `2π√(r³/μ)` later it is where it was; at a node-start
  release it lies at the node under the body's meridian 0, at a release through a position at that
  position; a quarter period after the node it stands at the latitude of
  its inclination. REGIONS: `equatorial`, `inclined`, `polar`, `retrograde`, `u0 ≠ 0`. Pinned by
  `SatelliteLawsTest#thePhaseIsTheClocks` — every region, `u0 ≠ 0` through its epoch-argument legs; the
  epoch argument's own clause is C34-1, pinned by
  `SatelliteLawsTest#thePhaseIsTheClocksThroughItsEpochArgument`. FOR: maintainer
  2026-10-20, asked *"фазу считать по времени из элементов орбиты"*, answered *"этот"*.
- **INV-SAT-12 [T][SYS] Standing still is orbiting.** A satellite's standing point lies at its orbit's
  radius from the body, along its place on the orbit at release; carried onto the cell's axes, every
  length is kept and the frame's handedness with it. A release through a position stands at that
  position, and the position a displacement realizes round-trips this mapping (C34-5). Pinned by
  `SatelliteLawsTest#standingStillIsOrbiting`; the round-trip half is C34-5's, pinned by
  `SatelliteLawsTest#aDisplacementRealizesThePositionItsStandingPointReports`. FOR:
  maintainer 2026-10-20: *"Спутник будет так же стоять. Это некоторое приближение понятия "на орбите""*.
- **INV-SAT-13 [T][SYS] Releases at different ticks stand apart.** Two satellites released onto the same
  altitude and inclination at different ticks of one rotation stand at different points; released at the
  same tick, at the same point — a node-start release; two releases through one position stand at that
  position whatever the tick (C34-2). Pinned by `SatelliteLawsTest#releasesAtDifferentTicksStandApart`. FOR:
  maintainer 2026-10-21, on the point taken from the place on the orbit at release: *"ок"*.
- **INV-SAT-14 [T][SYS] The attitude is computed from the tick.** The power-generation direction is the
  unit vector from the satellite's point to the NEAREST star at that tick, the dish's the unit vector to
  its body; when the star has moved between two ticks the attitude has followed it; with no star there is
  none. REGIONS: `one star`, `two stars`, `moved star`, `no star`. Pinned by
  `SatelliteLawsTest#theAttitudeIsComputedFromTheTick`. FOR: maintainer 2026-10-21, on facing the star of
  the cell's sky: *"согласен"*.
- **INV-SAT-15 [T][SYS] The quantity decides the instruments.** Distance faces space; humidity,
  temperature, composition, atmosphere density and mass face the body; an undefined quantity faces
  neither; a data satellite faces as the quantity it collects does.
  REGIONS: `space survey`, `body survey`, `undefined`. Pinned by
  `SatelliteLawsTest#theQuantityDecidesTheInstruments`. FOR: maintainer 2026-10-20: *"если он исследует
  космос - от планеты, если исследует планету - к планете"*.
- **INV-SAT-16 [T][BEH] Present only where its cell is live, and there at its point.** A released satellite
  stands up nowhere while its cell is not live; once the chunk of its live cell that holds its point loads,
  it stands up there, at exactly that point. Pinned by
  `SatelliteOnItsOrbitGroupTest#aSatelliteStandsAtItsPointOnlyWhereItsCellIsLive`.
- **INV-SAT-17 [T][BEH] A click opens its panel, and a swapped part takes effect.** A player's right-click on a
  standing satellite opens the builder's part panel on it; a power part put into it raises the satellite's
  generation by that part's own. Pinned by
  `SatelliteClientGroupTest#aClickOpensTheSatellitesPanelAndASwappedPartTakesEffect`.
- **INV-SAT-18 [T][BEH] Destroyed, it leaves nothing.** One blow from a player leaves it standing; two in a row
  destroy it, and so does an explosion; destroyed, its record is gone, nothing stands or lies where it stood,
  and only its own explosion is seen. Pinned by `SatelliteOnItsOrbitGroupTest#aSatelliteDestroyedLeavesNothing`.
- **INV-SAT-20 [T][BEH] Its panels face the star its sky draws.** The star direction a standing satellite
  carries and the star vector its cell's sky feed sends name one direction, to within the angle the
  satellite's offset from the sky's observer subtends and the star's motion over either side's cadence.
  Pinned by `SatelliteOnItsOrbitGroupTest#theStarASatelliteFacesIsTheStarItsSkyDraws`.
- **INV-SAT-19 [T][BEH] The guidance computer chooses the orbit.** A release goes to the altitude and
  inclination its rocket's guidance computer sets; with no altitude set, to the body's orbit line; where the
  body admits no orbit at the altitude set, the satellite stays in the hatch and nothing is released. Pinned
  by `SatelliteOnItsOrbitGroupTest#aSatelliteGoesToTheOrbitItsGuidanceComputerSets`.
- **INV-SAT-21 [T][SYS] Asking does not change the answer.** A satellite's state at a tick is the same
  whether it was brought there in one catch-up or in any number of pieces, irregular ones included: its
  data, its journal and the ticks of its readings exactly; its energy, the dose on every part and the
  rates it read to within the rounding of the arithmetic — the platform's transcendental functions may
  differ in their last bit between an interpreted and a compiled call, and nothing else may differ. REGIONS: `one catch-up`, `per segment`,
  `irregular pieces`. Pinned by `SatelliteLawsTest#askingDoesNotChangeTheAnswer`. FOR: maintainer 2026-10-20, *"an unloaded orbit costs nothing per tick … and on load
  the wear equals what was accrued over the interval"*, and making the per-tick accrual lazy, *"ок"*.
- **INV-SAT-22 [T][SYS] Failures follow the place.** Of two identical satellites on one low orbit at
  different phases, over a window in which only one of them crosses the high-dose segment, that one
  journals data lost and the other journals none; and over a whole day the losses, weighted by their
  count, sit at the dose rate that losses in proportion to the dose predict — `Σr²/Σr` over the day's
  segments, within a quarter — so the journal, correlated with phase, reproduces the region. Pinned by `SatelliteJointsTest#failuresFollowThePlace`. FOR: maintainer 2026-10-20 — *"Сбой зависит от поля в точке, где спутник
  сейчас"* — so that two satellites on one orbit at different phases tell the region apart by their journals.
- **INV-SAT-23 [T][SYS] Each part answers to its own dose.** An unscreened satellite crossing the inner
  belt's low segment loses data while its generation stays within a thousandth of what it was built for; a
  shielded satellite in the outer belt loses generation while no point is lost.
  REGIONS: `electronics exposed`, `panels exposed`. Pinned by `SatelliteLawsTest#eachPartAnswersToItsOwnDose`. FOR: maintainer 2026-10-20, the per-part rule, *"да"*, which is what tells data loss from a power fault, and
  acceptance 3.
- **INV-SAT-24 [T][SYS] A shield thins what is inside, not the panels.** The same satellite on the same
  orbit over the same interval takes less dose on its primary function and data units with a shield part
  than without, by each belt's factor, and the same dose on its panels.
  REGIONS: `inner belt`, `outer belt`. Pinned by `SatelliteLawsTest#aShieldThinsWhatIsInsideNotThePanels`. FOR: maintainer 2026-10-21, a shield covering what is inside the chassis, thinning each belt by its own factor, *"по рекомендациям"*.
- **INV-SAT-25 [T][SYS] Past its budget a part stops, and the satellite with it.** Electronics work below
  their budget and stop at it, and the stop is journalled once with the slot; a stopped primary function
  collects and reads nothing more; the same satellite with that part renewed works again; a stopped data
  unit's capacity is gone and the points over it are journalled as overflowed. REGIONS: `below budget`,
  `at budget`, `renewed`, `data unit`. Pinned by `SatelliteLawsTest#pastItsBudgetAPartStops`. FOR: maintainer 2026-10-20, a part past its budget stops, and dead electronics make a dead satellite.
- **INV-SAT-26 [T][SYS] The dosimeter reads the place.** Each reading equals the trapped dose rate the body's
  environment gives at the satellite's point at that reading's tick; over a body with no field every
  reading is "absent here". REGIONS: `field`, `no field`. Pinned by `SatelliteJointsTest#theDosimeterReadsThePlace`. FOR: maintainer 2026-10-20 on the dose quantity,
  *"Я бы взял то, что по си"*, and a body with no field read as "absent here", never as zero.
- **INV-SAT-27 [T][SYS] Power decides whether the instrument works.** The battery holds between empty and its
  capacity; in the body's shadow nothing is generated; a working data instrument brings one point per its
  own time of work, never past the buffer's capacity, and a full buffer does not run it; two satellites
  that differ only in panels both large enough collect the same points; and a segment whose battery and
  panels after upkeep cannot cover the draw brings no point and costs the battery nothing — the
  instrument stops rather than collect a share; a dosimeter so short of power records no reading. REGIONS:
  `light`, `shadow`, `full buffer`, `larger panels`, `short of power`, `unpowered dosimeter`. Pinned by
  `SatelliteLawsTest#powerBoundsWhatIsCollected`. FOR: maintainer 2026-10-20, a contact window
  showing *"that less arrived than the power allowed"*; 2026-10-22, the instrument's own draw and rate and
  its stopping when short of power.
- **INV-SAT-28 [T][SYS] Nothing records where it has been.** What a satellite persists of its life is its
  progress along the grid, the carries below one unit, its journal, its readings and its parts' doses — no
  region, no flag of having been somewhere. Pinned by `SatelliteLawsTest#nothingRecordsWhereItHasBeen`. FOR: the design of the satellite on its orbit, *"Nothing stores 'was in the
  region'"*.
- **INV-SAT-29 [T][SYS] Switched off, the dose does nothing.** With the wear off the same satellite on the same
  orbit takes no dose on any part, loses no point and journals nothing, its panels give what they were
  built to, and its dosimeter reads what it reads with the wear on. REGIONS: `wear on`, `wear off`. Pinned by `SatelliteLawsTest#switchedOffTheDoseDoesNothing`. FOR:
  maintainer 2026-10-21, *"Износ можно отключить, да"*.
- **INV-SAT-31 [T][SYS] A shield part weighs its aluminium.** An ordinary aluminium sheet's mass is its areal density,
  2.465 g/cm² of aluminium, over the six square metres of a block-sized satellite's faces, so a
  satellite built with it is that much heavier. The stock profile is rounded to one millilitre;
  mass is nominally 147.9 kg rather than a separate item-specific override. FOR: maintainer 2026-10-20, a shield part that *"adds
  mass (a heavier payload)"*.
  Its stock-profile law is pinned by `SatelliteLawsTest#aShieldPartWeighsItsAluminium`; actual metadata
  resolution by `WeightSystemTest#stockMassUsesItsSubstanceAndKeepsExplicitOverrides`.
- **INV-SAT-32 [A][BEH] On its orbit, its parts take its body's field.** While the server ticks, a satellite
  released onto an orbit inside its body's belts carries on its panel the dose the environment the game
  derives for that body gives along that orbit over the segments taken; with the wear switched off, its
  parts take no more. FOR: maintainer 2026-10-20, the dose acts on the satellite's parts, part by part,
  and 2026-10-21, *"Износ можно отключить, да"*.
- **INV-SAT-33 [A][BEH] A dead satellite stays on its orbit, and a renewed part revives it.** A satellite whose
  primary function the dose has stopped is still recorded on its orbit, journalled with the slot that
  stopped; its panel takes a primary function of its own type, which makes it work again, and refuses one
  of another type. FOR: maintainer 2026-10-20, *"dead electronics make a dead satellite, which stays in
  orbit as an object (and can be repaired in orbit)"*.
- **INV-SAT-30 [T][SYS] The budgets are the measured ones.** A panel keeps 0.91, 0.87 and 0.73 of its power,
  within 0.02, at the doses that stand for 5e14, 1e15 and 5e15 e/cm² of 1 MeV electrons on the
  geostationary design point (1e15 e/cm² for 15 years of our geostationary dose); electronics work below
  5 krad(Si) and stop at it. Pinned by `SatelliteLawsTest#theBudgetsAreTheMeasuredOnes`. FOR: maintainer 2026-10-21 on the figures, *"по рекомендациям"*.
- **INV-SAT-34 [T][SYS] Each data satellite collects its one quantity.** The optical telescope collects
  distance, the density scanner atmosphere density, the mass scanner mass and the composition scanner
  composition (`satellite/SatelliteOptical.java:12`, and the same line of the other three); its buffer
  refuses a point of any other quantity and takes one of its own. The ore scanner is no data satellite: its
  payload is the base one, which collects nothing (`api/satellite/SatelliteBase.java:145`, read in code, not
  pinned) — it scans when its player asks. REGIONS: `distance`, `atmosphere density`, `mass`, `composition`, `one quantity`. Pinned
  by `SatelliteLawsTest#eachDataSatelliteCollectsItsOneQuantity`. FOR: a storage takes a point only of its
  own quantity (`DataStorage#addData`), so a scanner that changed its quantity would hand every reader of
  its data the wrong one.
- **INV-SAT-43 [T][BEH] Measured dose channels survive contact.** A dosimeter reports the proton and
  electron contributions separately, with their time and place, and derives their total as their sum.
  Two observations with the same total and different contributions remain distinguishable in the
  terminal. A total-only found record does not assert either component; absence of a field is not a
  zero-valued observation. The terminal's persisted/client copy preserves those distinctions.
  `[V]` `satellite/DoseReadings.java` (Reading and its component accessors),
  `tile/satellite/TerminalReadout.java` (placedReading and row persistence).
  FOR: maintainer 2026-11-04: *"Два канала того же дозиметра — рекомендую"*, so screen comparison uses
  measured contributions rather than inventing their ratio from a sum. Wiring and persistence are
  implementation requirements; the clause does not assert exact instrument precision or future life.
  The contact/record law and terminal format are pinned by
  `SatelliteLawsTest#equalTotalsDoNotEraseTheMeasuredParticleChannels`, the environment/accrual joint by
  `SatelliteJointsTest#theDosimeterReadsThePlace`; Minecraft's real terminal-to-client
  path and rendered layout need their separate wiring verification.
- **INV-SAT-44 [T][BEH] A saved series is independent of its live source.** Explicit saving copies the
  active satellite's held rows and dated contact equipment. Later contacts, chip changes and repairs
  do not mutate it. A first-probe record displayed alongside the satellite is not attributed to that
  satellite. Save/load retains source identity and the copy; deleting a series never deletes a satellite.
  FOR: maintainer 2026-11-04 chose saved terminal series with time, orbit, equipment and held observations.
  Pinned at the domain boundary by `SatelliteSeriesArchiveTest#changingTheLiveSourceCannotRewriteASavedSeries`.
  The real contact/repair/Save/client-copy joint is pinned by
  `SatelliteClientGroupTest#terminalSeriesKeepTheContactEquipmentAfterARepair`.
- **INV-SAT-45 [T][BEH] Estimates use only confirmed covered intervals.** An internal-dose estimate
  requires measured proton/electron channels, confirmed shielding state and equipment epoch, and the
  instrument's confirmed cadence. Integrate only adjacent valid channel samples after that epoch,
  at most one sample step apart, with the simulation's seconds per tick. Missing intervals and
  total-only records cannot become zero or invented components. Zero measured dose remains a value.
  The estimate is over that coverage, not private damage telemetry or a future lifetime.
  FOR: the user's comparison model leaves the conclusion to the player and requires held evidence;
  an apparently smaller dose from a shorter or incomplete record is not proof of improved protection.
  Pinned by `SatelliteSeriesArchiveTest#anEstimateCannotFillGapsOrApplyNewEquipmentToOldReadings`.
  The same real-client scenario verifies separate equipment epochs and channel-based estimates.
- **INV-SAT-50 [T][BEH] Preparation reports the supplied assembly and an explicitly scoped recipe view.**
  The existing builder distinguishes missing chassis, primary, generation, controller and busy output,
  using the same admission decision as Build. Its preparation view reports actual supplied parts,
  configured complete hardware mass, nominal generation, storage, operating draw and shielding effect.
  It identifies failed equipment and does not promise a future lifetime or a rocket's range. Recipe
  routes come from server declarations, with personal-inventory counts and unknown uninspected fluids.
  Ingredient navigation does not consume items. A dated read-only snapshot is refreshed explicitly.
  FOR: maintainer 2026-11-04 ratified the preparation/native-recipe interface; no mandatory new workshop.
  Pinned by `SatelliteClientGroupTest#bPreparationReadsNativeRecipesAndDatedPersonalStock`, comparing
  actual registered producer objects with the received client frame, including ingredient navigation,
  explicit refresh, own stock versus a nearby chest, hardware admission and the actual Build result.
- **INV-SAT-51 [T][SYS] The differential channel latches only itself on overload and resumes on latch clear without losing held entries**
  Within range, each differential-reading segment appends one entry with `overrange == false`, a
  non-null raw-reading record (`kind` `RAW_READING`, `observedTick` equal to the entry's `tick`,
  `origin` `gradiometer`) whose `value` bits equal the entry's residual bits, finite residual,
  uncertainty and regressors, the installed range limit and `NOMINAL` control, leaves `tripped()` false
  and advances segment count and dose readings equally; `since(first)` returns the retained entries from
  that all-time position without mutating `recorded()` (`DifferentialReadings.java:114-118`,
  `SatelliteAccrual.java:342-353`). An interval above the installed range limit appends one entry with
  `overrange == true`, `record == null`, finite residual with `|residual| > rangeLimitS2`, finite
  `xG`/`xE` and the installed limit, and sets `tripped` (`DifferentialReadings.java:75-83`). Once
  tripped, further segments still advance segment count and dose recordings and leave the primary
  functioning with no `PART_FAILED` journal entry when wear is off, while the differential retained
  count and `recorded()` stay frozen. `clearProtectiveLatch()` sets `tripped` false; afterwards, under a
  limit that admits the residual again, recording resumes with new non-overrange entries carrying
  non-null records appended after the retained entries, whose prior tuples and `dropped()` are
  unchanged.
  FOR: maintainer ratification of 2026-12-12 «Одобряю пудинги, делаем» (gloss: approve the puddings,
  let's do it) of the first-expedition package carrying the differential channel and overrange on the
  baseline stated 2026-11-26 for physical servicing of range overload
  Pinned by `SatelliteLawsTest#differentialAccrualLatchesOnlyItsOwnStreamAndLeavesDoseAlone` and
  `SatelliteLawsTest#aLatchedDifferentialStreamResumesAfterResetWithoutLosingEntries`.
- **INV-SAT-49 [T][BEH] The first assigned identity is an assembly too.** Native satellite identity
  0 is assigned, not an unassembled sentinel. An actual assembled item's tooltip identifies it and
  does not display the unassembled warning merely because its assigned id is zero. Negative ids
  remain unassigned. Unrelated NBT does not assign an identity: the actual long id field must be
  present. Pinned by `SatelliteClientGroupTest#aBuilderBudgetsTheChassisAndPrimaryAsWellAsItsModules`
  through the actual powered output and its client-side production tooltip.
  The absent/malformed/zero/positive decoding boundary is pinned by
  `SatelliteRegistryFallbackTest#identityZeroRequiresAnActualIdentityField`.
- **INV-SAT-48 [T][BEH] The builder exposes its complete logical inventory.** Its public inventory
  includes primary + six part positions + output + chip + chip-copy + pending assembly + chassis:
  twelve positions. A valid visible position must not disappear from generic inventory access
  because embedded parts and backing storage use different coordinates. Empty part positions
  without a chassis remain empty. The internal pending position remains inaccessible to automation;
  exposing the complete logical inventory must not bypass the powered completion of a chassis. Pinned by
  `SatelliteClientGroupTest#aBuilderBudgetsTheChassisAndPrimaryAsWellAsItsModules`.
- **INV-SAT-47 [T][BEH] Hardware mass includes every installed item.** The configured assembled
  mass is the bare chassis plus its primary function plus all six part positions, each resolved
  through the same weight authority. A failed or inactive part keeps its mass. Preview, build,
  orbital replacement and post-failure re-summing must agree; the hatch's launcher budget reads
  that assembled mass. This is the configured weight convention, not a claim that every component
  already has a calibrated substance-level manufacturing balance.
  FOR: the ratified preparation view promises the assembled hardware mass and the cost of installing
  an ordinary shielding sheet. The native builder/powered-output/client handoff is pinned by
  `SatelliteClientGroupTest#aBuilderBudgetsTheChassisAndPrimaryAsWellAsItsModules`.
  Orbital repair and post-failure handoffs are pinned by
  `SatelliteOnItsOrbitGroupTest#aDeadSatelliteStaysOnItsOrbitAndARenewedPartRevivesIt`, comparing
  stored mass with independently weighed chassis/parts after a real failure and after renewal.
- **INV-SAT-46 [T][SYS] A rejected archive save is atomic.** The holder has a bounded memory budget
  measured in vanilla NBT reader allocation charges. If the candidate does not fit, keep all saved
  series, their identities and the next identity unchanged. Deletion frees storage without reusing
  an identity. A fresh holder's identity and revision bind change requests to the viewed archive.
  FOR: saved observations must not be silently evicted or confused when the player switches sources.
  The capacity/identity-sequence law is pinned by `SatelliteSeriesArchiveTest#aFullArchiveKeepsItsRecordsAndIdentitySequence`.
  Real contact telemetry, archive UI and request-context wiring require their own verification;
  these domain tests do not claim to exercise a Minecraft client.
- **INV-SAT-35 [T][SYS] A terminal stands where its block falls on its turning body.** At the world's origin
  it stands on the equator under meridian 0; a block x metres east stands x/R further round the equator, R
  the body's radius; z metres north (−z) stands z/R up the meridian, and a walk past the pole comes down
  the far side; and the place turns with the body, a whole turn per sidereal period. East is the way the
  body turns (`environment` MECH-ENV-06: clockwise about the frame's z) and north the pole that turn looks
  anticlockwise from, the frame's −z, so east, north and up are right-handed as the world's x, −z and y are.
  REGIONS: `origin`, `east`, `north`, `over the pole`, `turning`. Pinned by
  `SatelliteLawsTest#aTerminalStandsWhereItsBlockFallsOnItsTurningBody`. FOR: maintainer 2026-10-21, on the
  terminal's place, *"Блок = метр на сфере"*; 2026-10-24, bodies turn with their orbits, *"этот"*.
- **INV-SAT-36 [T][SYS] The dish sees the terminal only above its horizon and past every body between.** A
  satellite overhead is seen, one on the terminal's horizon is seen, one below it is not; a satellite
  behind another body is not seen, one beside that body is. REGIONS: `overhead`, `on the horizon`,
  `below the horizon`, `behind a body`, `beside a body`. Pinned by
  `SatelliteLawsTest#theDishSeesTheTerminalOnlyAboveItsHorizonAndPastEveryBody`. FOR: maintainer 2026-10-21,
  on the line of sight, *"Прямая видимость"*.
- **INV-SAT-37 [T][SYS] Each contact brings what was recorded since the one before, once.** The first
  contact with a satellite brings its whole journal and every reading, in the order of their ticks; the next brings only what was
  recorded since, counting the points lost aboard and the parts that failed; a contact with nothing
  recorded since brings nothing; entries the satellite had already dropped are counted as missed, never
  passed off as none; and another satellite's contact replaces the table. REGIONS: `first contact`,
  `nothing new`, `new failures`, `journal overran`, `another satellite`. Pinned by
  `SatelliteLawsTest#eachContactBringsWhatWasRecordedSinceTheOneBefore`. FOR: maintainer 2026-10-20 —
  on the next contact the terminal shows the failures since the last one.
- **INV-SAT-38 [T][BEH] A terminal receives only while the dish sees it.** A terminal beneath a satellite
  released over it is in contact; it loses sight when the satellite drops below its horizon and regains it
  when the satellite next rises, each at the first try after the moment the orbit's geometry gives, and
  nothing reaches it in between while the satellite's buffer fills. REGIONS: `in sight`, `loses sight`,
  `nothing while hidden`, `regains sight`. Pinned by
  `SatelliteTerminalChipRecognitionTest#aTerminalReceivesOnlyWhileTheDishSeesIt`. FOR: maintainer
  2026-10-20 — the terminal receives only while the dish can see it, *"угу"*.
- **INV-SAT-39 [T][BEH] A satellite outside the terminal's planetary system is out of range.** A try for a
  satellite of a body that is neither the terminal's world's planet nor one of its moons comes to "out of
  range" before anything is asked of the satellite's orbit (`TileSatelliteTerminal.java`, `tryContact`).
  A terminal on a station stands in the system of the planet the station orbits; a terminal in a world
  that is no registered body (the Nether, another mod's world) stands in no system at all, so every
  satellite is out of range of it (`DimensionManager.java`, `getEffectiveBodyOrNull`). Pinned by
  `SatelliteTerminalChipRecognitionTest#aTerminalInAWorldOutsideEverySystemIsOutOfRange` (a world with no body)
  and `SatelliteOutsideItsSystemTest#aSatelliteOfAnotherSystemIsOutOfRange` (a satellite of a planet of another
  star, in a galaxy of two systems declared for that class). FOR:
  maintainer 2026-10-20 — the terminal's screen tells out of contact apart from loss, and out of range is a
  reason no window cures; maintainer 2026-10-22 — a world with no body answers "out of system", *"Будем
  отдавать такому "вне системы""*.
- **INV-SAT-40 [T][SYS] The readout's tail and its never-sliding aggregates.** Each reading the
  terminal takes is held two ways, and only one of them slides. The raw tail holds at most the capacity
  the contact stated — the rows past it are the oldest, dropped and counted in `droppedRows`, and a
  capacity of zero holds no row at all, counting every row dropped — while the per-region aggregates
  never slide: readings an early contact folded in still shape their region's aggregate after later
  contacts pushed the tail past its bound many times over. The capacity the terminal states is the
  configuration's `terminalReadoutTailRows`, read live at each contact (C35 SEG-4; a shrunken knob
  re-asserts itself on the next contact, and a loaded save is trusted as it stands until then).
  REGIONS: `zero capacity`, `past the bound`, `exactly the bound`, `ample`. Pinned by
  `SatelliteLawsTest#theTailIsBoundedAndTheAggregatesNeverSlide`. FOR: MECH-SAT-32 — the raw tail is
  the log beside the picture, and its bound is the maintainer's handle, *"Да, сделай ручку"* (2026-12-21).

- **INV-SAT-41 [T][SYS] A row's region.** Every row a terminal takes carries the place straight under its
  satellite at the row's tick, on the satellite's turning body: north from the equator and east from
  meridian 0 by the same convention a block's place has (MECH-SAT-31) — a satellite over a block's place
  is under that block's north and east (`Downlink#under`, the inverse of `Downlink#surfacePoint`). The
  place falls in a region: a cell of `2π/64` of latitude by `2π/64` of longitude, the arc one segment of
  the orbit spans, which is as fine as one reading tells places apart; its rows are centred on the
  equator, so an equatorial orbit — a release with no orbit stated — flies along the middle of one row
  (`HeldModel#regionOf`). A terminal
  whose satellite's body has no properties has no place to read its rows at: it answers no place and logs
  why once (`GroundContact#sightOf`). Pinned by
  `SatelliteLawsTest#aSatelliteOverABlocksPlaceIsUnderThatPlace`. FOR: maintainer 2026-10-25, a region is a
  cell of the body's surface under the satellite, not a stretch of its orbit (*"рекомендации принимаю"*);
  serves MECH-SAT-33.
- **INV-SAT-42 [T][SYS] The expectation of a reading.** A reading's expectation is the mean of the OTHER
  measurement readings the terminal holds in its region, of its own source; with none there, the mean of
  every other measurement reading of that source (the uniform field); none when nothing else is held.
  Its uncertainty is the standard error of that mean, given behind two readings or more; its residual is
  the reading less the expectation. The reading judged is never among the readings that judge it, and
  "absent here" readings are not readings of a value; a reading taken in calibration or transfer never
  enters an expectation, its own or another's (C35 SEG-2). The mean and its error are computed from the
  region's tally — count, sum and sum of squares — so the fold is exact whatever order or contact split
  the readings arrived in (`HeldModel#expect`, `HeldModel#meanOf`, `TerminalReadout#expectationOf`).
  Pinned by
  `SatelliteLawsTest#aReadingIsExpectedFromTheOtherReadingsOfItsRegion`; where it meets the field it models —
  four orbits of a real derived field, the held readings expecting each reading better than the uniform field
  does — by `SatelliteJointsTest#readingARegionAgainClosesWhatTheUniformFieldLeftThere`. FOR: maintainer 2026-10-25, the
  expectation is the region's mean or, while the region holds nothing, the orbit's, with the standard error
  (*"рекомендации принимаю"*);
  serves MECH-SAT-33.
- **MECH-SAT-33 [A][BEH] The held model as a picture.** The readout's picture colours each segment of
  the crossed band by what the readings held there expect — the mean of the segment's measurement
  readings, blended reading-weighted when the focus is coarser than one region — over a blue-green-red
  axis; a field that is not uniform is noticed as one colour standing out, and reading there again moves
  the segment toward the region's own mean. The residual view, a toggle over the same picture (never a
  second scene), colours each segment by its mean less the mean of every OTHER reading — the field the
  segment is judged against never contains the segment itself — over a symmetric axis, a segment with
  nothing else to differ from announcing that instead of showing a value; the cells inside the band the
  satellite has not read are tinted by the orbit field and never value-coloured. Failures, carrying their
  regions too, show in the tooltip's rows without any dosimeter. Nothing stores an explanation: the held
  readings are the model. `ModuleSatelliteReadout.java`, `TerminalReadout.java`, `HeldModel.java`. FOR:
  maintainer 2026-10-20, the held measurements are the model's term (*"по рекомендациям"*); 2026-10-25,
  a region is a cell under the satellite, the held readings are the terminal's, the expectation is the
  region's mean or the orbit's, shown on the reading's row (*"рекомендации принимаю"*); 2026-12-21 — the
  segmented picture maps to readings and the log sits right of it (*"Увеличивать не надо, это костыль"*;
  the full ruling is quoted verbatim in MECH-SAT-32), and the residual view is a toggle because
  everything the terminal shows beside the picture is an addition to it, never a second scene
  (*"исключительно в дополнение к графике"*).
- **MECH-SAT-34 [V][BEH] Release through where the craft stands.** The flight computer's release tab
  and the satellite bay's own button put a hatch's satellite on the orbit computed through the acting
  craft's place: the site — the craft's pose when the tile rides one (a ship-aboard tile's own
  coordinates being its shipyard address), its own position when it rides none, the body its world's
  cell orbits, the clock read once — is resolved by one computation both surfaces call; the inclination
  is the player's stated inside the admissible range, else the purpose's default; the want is shown
  beside what the place admits; a refusal keeps what the hatch holds. The clauses are C34-7..C34-10's.
  `satellite/SatelliteRelease.java:82-198`, `satellite/SatellitePlacement.java:176-239`
  (`tile/TileAdvancedFlightComputer.java` `getModules`/`confirmRelease`, net ids 0–3;
  `tile/hatch/TileSatelliteHatch.java` `useNetworkData`, net id 0). FOR: maintainer 2026-12-21, «Почему
  нельзя выпустить там, где стоит корабль?» — the equator-pinned standing point is an upstream
  deficiency, the fix is upstream.

- **MECH-SAT-35 [V][BEH] Orbital differential range from RANGE modules, protective overload latch and physical servicing**
  The already-registered `comparatorrange` block item carries `Property.RANGE` through `setRange(true)`
  in `SatelliteRegistry` and is admitted into chassis module slots 1..6 and refused in core slot 0
  (`Stellurgy.java:916`, `SatelliteProperties.java:66-69`, `ItemSatellite.java:59-78`).
  On bring-up to the space clock `SatelliteLife` counts `RANGE` parts in slots 1..6 and computes
  `rangeLimitS2` by `ComparatorModel.rangeLimitS2(rangeModules, base, perModule)` only when base is
  positive and per-module is non-negative; otherwise `rangeLimitS2` is 0, which skips the differential
  block in `SatelliteAccrual` while dose recording and segments continue. Per-module `0` is therefore a
  base-only range law, not a channel switch (`SatelliteLife.java:209-220`,
  `SatelliteAccrual.java:342-353`). Each working segment with a non-null stream and `tripped() == false`
  evaluates `ComparatorModel.read` along the radial position axis (`axis` normalized by `read` itself,
  `ComparatorModel.java:244`) with baseline `DIFFERENTIAL_BASELINE_M` (10 m), `0` isolation and arm
  mass, `ORBITAL_DIFFERENTIAL_LEAK_FRACTION` (0.01), `NOMINAL` control and `gradiometer` origin;
  `RECORDED` stores the residual, uncertainty, limit, regressors and measurement record, `OVER_RANGE`
  stores the residual and regressors with `record` null and latches `tripped`
  (`SatelliteAccrual.java:39`, `SatelliteAccrual.java:41`, `SatelliteAccrual.java:343-347`,
  `SatelliteAccrual.java:348-352`).
  The stream keeps at most `CAPACITY` (1024) retained entries and counts evictions in `dropped`;
  `tripped` clears only via `clearProtectiveLatch()` and is never cleared by reading or by leaving
  range. `SatelliteDosimeter` persists the stream as `differential` beside `readings` (NBT keys in C1).
  Servicing policy: a server write to `OrbitalPartsInventory.store` that actually changes any slot
  clears only the protective latch and keeps retained entries, `dropped` and `recorded()`; writing an
  unchanged stack does not clear it (`DifferentialReadings.java:28`, `DifferentialReadings.java:75-83`,
  `DifferentialReadings.java:94-96`, `SatelliteDosimeter.java:80-88`, `SatelliteDosimeter.java:91-95`,
  `OrbitalPartsInventory.java:58-79`). Satellite `life` also reports `differentialRecorded`,
  `differentialDropped`, `differentialOverrange` (retained overrange count) and `differentialTripped`
  without bringing the satellite up to date (`SatelliteVerbs.java:1698-1701`). Four `SATELLITE` knobs
  (`C4`) govern base range, per-module range, rescue radius and rescue hold seconds. [V]
  Pinned by `SatelliteOnItsOrbitGroupTest#installedRangeModulesRaiseTheOrbitDifferentialRangeLimit` and
  `SatelliteOnItsOrbitGroupTest#overrangeLatchStopsOnlyDifferentialEvenWithWearDisabled` and
  `SatelliteClientGroupTest#physicalServicingInSatelliteContainerClearsOverrangeLatchAndResumesDifferential`.
- **MECH-SAT-36 [V][BEH] Proximity R-hold rescue copies a satellite's retained record into a physical flight recorder**
  On every client tick Phase.END before the steering GUI return, the client samples
  `rDownNow = Keyboard.isKeyDown(Keyboard.KEY_R) && currentScreen == null` (`Keyboard.KEY_R` = 19);
  when `rDownNow` differs from the local `JetpackKeys` R flag it calls `InputSyncHandler.updateKeyPress`
  (which sets that local flag) and sends `PacketChangeKeyState` (`KeyBindings.java:470-474`). Sampling
  per tick means opening a GUI while R is physically held also clears the server flag on the next
  client tick, and the R state packet never leaves `onKeyInput`. The server relay's `case 19` sets the player's
  `@Unique` `stellurgy$rDown` field on `EntityPlayer` and a dimension change clears it
  (`InputSyncHandler.java:17-19`, `InputSyncHandler.java:74-76`, `InputSyncHandler.java:85-88`,
  `MixinEntityPlayerJetpackKeys.java:28-39`).
  Every server tick's Phase.END — before the `spaceSubsystem()` stack lookup and independent of whether
  the space stack is up, on real server ticks rather than `spaceClock` — calls
  `ServerState.tickSatelliteRescue` (`SpaceSubsystemEvents.java:106-155`). Required hold is
  `max(1, round(satelliteRescueHoldSeconds * 20))` real server ticks (`ServerState.java:241`). A player
  qualifies on a tick when R is down server-side and `openContainer == inventoryContainer` (no GUI open,
  so an open screen never progresses rescue). Reach is squared Euclidean distance `<= radiusBlocks²`
  within the player's bounding box grown by `radiusBlocks` to a live `EntitySatellite` in `player.world`
  whose satellite has an orbit; the nearest qualifying entity wins, with no hull-tier or docking lock
  (`ServerState.java:243-263`).
  Per-player state (`heldTicks`, `targetSatelliteId`, `delivered`) lives in the server-lifetime instance
  map `satelliteRescueHolds` on `ServerState` (written on the server thread only, removed on logout and
  cleared on `release()`). Releasing R or opening a GUI zeroes `heldTicks` without setting `delivered`;
  reaching the hold delivers once and sets `delivered` true so further holding in the same visit
  delivers no second copy. `delivered` and `heldTicks` reset on leaving reach (entry removed), target
  satellite change, logout or server release. `satelliteRescueRadiusBlocks <= 0` disables rescue
  entirely (entry removed, no hold progresses) (`ServerState.java:107`, `ServerState.java:239-297`,
  `ServerState.java:337-341`, `ServerState.java:344-354`).
  Delivery builds a non-consuming deep copy with `ProbeRecord.snapshot` (`journal`, dose `readings` and
  `differential` copied into fresh instances through NBT, source counts and latch untouched, `rescued`
  true, `diedAt` empty; null differential stays null), packs it into an `ItemFlightRecorder` stack under
  `record`, and tries main-inventory insertion verified by an inventory item-count delta; on a full
  inventory it spawns a fresh `EntityItem` at the player's position and logs a warning
  (`ProbeRecord.java:141-164`, `ItemFlightRecorder.java:29-35`, `ServerState.java:299-324`). The source
  satellite's retained stream and operation are not consumed or stopped by rescue. On the readout screen
  itself R still toggles the local residual view via `keyTyped` and cannot progress rescue while that
  GUI is open (`ModuleSatelliteReadout.java:93-102`). [V]
  Pinned by `SatelliteClientGroupTest#holdingRTurnsASatellitesRetainedRecordIntoOneNonConsumingRescueCopy` and
  `SatelliteClientGroupTest#releasedBeforeTheHoldTimeDeliversNoRescueCopy`.

## Failure modes & edge cases

- `SatelliteWeatherController.tickEntity` looks up `world` then dereferences it inside the
  `mode_id` branches without a null guard when `viable_positions` is non-empty → potential NPE
  if the dimension is unloaded mid-run. `SatelliteWeatherController.java:112,117`
- `SatelliteSpyTelescope.getInfo` returns `null`; any UI that renders info would NPE. It is
  `canTick()==false` and `performAction` no-ops, so effectively inert. `SatelliteSpyTelescope.java:13`
- `TileTerraformingTerminal.update` performs up to 1000 terraform iterations per tick and lazily
  loads/creates the `TerraformingHelper` (chunk-scoped work) inside the tick; it catches
  `NoClassDefFoundError` and prints stacktrace. `TileTerraformingTerminal.java:178,208`
- A satellite's life is taken only when something reads or spends it; a satellite nobody asks about for
  a long time is brought up in one catch-up, whose cost grows with the segments missed (a low orbit has
  64 of them in about 1 540 ticks) and never with the tick rate.

## Integration seams

- **Packets (C2):** `PacketMachine` id 22 (terraforming terminal power/rate sync),
  ids 100/101 (terminal connect/erase), id -1/-2 (store/load data); `PacketAirParticle` /
  `PacketFluidParticle` (weather visuals) — all owned by network-wire, consumed here.
  The ship-side release rides the same channel: the flight computer's tab ids 0 (tab switch),
  1 (stated inclination), 2 (confirm, naming the hatch by its position), 3 (the computed plan,
  server→client), and the satellite hatch's own release id 0 (C34-10).
  `TileTerraformingTerminal.java:145`, `TileSatelliteTerminal.java:323`, `SatelliteWeatherController.java:120`,
  `TileAdvancedFlightComputer.java:96-99`, `TileSatelliteHatch.java:40`
- **GUI sync:** `SatelliteData` overrides `numberChangesToSend`/`sendChanges`/`onChangeReceived`
  to stream `lastActionTime` as four 16-bit window properties. `SatelliteData.java:156`
- **Registry (C3):** satellite *types* keyed via `SatelliteRegistry.getKey(class)` in
  `SatelliteBase` ctor (`dataType` NBT); blocks/items `satelliteBuilder`,
  `satelliteControlCenter`, `weatherController`, `biomeChanger`, `satelliteIdChip`,
  `satellitePowerSource`, `satellitePrimaryFunction` (metadata 7 the dosimeter), `satelliteShield`
  registered from `Stellurgy.java` (misc-oddities), referenced here; satellite type `dosimeter`.
  `satelliteShield` and the dosimeter have no recipe.
- **Entity (C3):** `stellurgy:satellite` (`EntitySatellite`), declared last in `EntityNetworkIds`; tracking
  range 256, update every 20 ticks, no velocity. Its attitude rides the entity's own synced data
  parameters, its satellite id the spawn data — no packet of its own.
- **Space and universe:** the standing point is the body's `addressAt` plus the place on the orbit
  (`GalacticCoord.plusLocal`); a live cell's slot is `SpaceManager.slotDimOf`; bounds read
  `DescentShell.orbitLineWorldY` and `SpaceSubsystem.zoneSphereRadiusOf`; the attitude reads the system's
  stars through `UniverseRegistry.systemBodiesAt` at the space clock, as the sky feed (C14) does.
- **Environment:** `SatelliteOrbit` is a `Trajectory`; meridian 0 is `BodyRotation`'s, the same rule the
  field turns by.
- **Capabilities:** `SatelliteMicrowaveEnergy implements IUniversalEnergyTransmitter`
  (libVulpes); terminals extend libVulpes `TileInventoriedRFConsumer` / `TileMultiPowerConsumer`.
- **Cross-subsystem:** `DimensionProperties.add_water_locked_pos` / rain marker
  (dimension-planets), `PlanetWeatherManager.syncToPlayersInWorld` + `ChunkManagerPlanet`
  (world-gen), `TileWirelessTransceiver` extract-plug detection (wirelessdata).

## Config surface

Config: see `C4-config-surface` (`enableTerraforming` false ⇒ the terminal still detects chip + redstone and syncs the GUI but runs **no** terraform loop, `TileTerraformingTerminal.java:175`).
Differential channel and rescue knobs (category `SATELLITE`, `needsSync=false`, defaults and disable paths in C4):
`satelliteDifferentialBaseRangeS2` and `satelliteDifferentialRangePerModuleS2` gate the differential channel (`MECH-SAT-35`);
`satelliteRescueRadiusBlocks` (`<= 0` full disable) and `satelliteRescueHoldSeconds` govern proximity rescue (`MECH-SAT-36`) (
`StellurgyConfiguration.java:281`, `StellurgyConfiguration.java:1131-1134`).

## Test coverage

INV-SAT-11..15 → `SatelliteLawsTest` (unit); INV-SAT-16, -18, -19, -20 → `SatelliteOnItsOrbitGroupTest` (server);
INV-SAT-17 → `SatelliteClientGroupTest` (client). Not pinned: the render's appearance (how the parts look),
and the guidance computer's screen fields. "Never a physics ship" holds by construction — the materializer
spawns a plain entity and nothing on its path reaches the physics substrate.
The dose on its parts: INV-SAT-21, -23..-25, -27..-31 → `SatelliteLawsTest` (unit); INV-SAT-22, -26 →
`SatelliteJointsTest` (integration, the joint with `environment`); INV-SAT-32, -33 → `SatelliteOnItsOrbitGroupTest`
(server). A player's path to a failure on his terminal — built, launched, skipped, read on his client's copy — →
`E1SatelliteFailureOnTheTerminalExpeditionE2ETest` (expedition E1). Not pinned: the renewal through a window click (INV-SAT-33 enters the
panel's inventory on the server).
INV-SAT-03/04 are storage round trips, read in code, not tested;
INV-SAT-05/06 → `SatelliteBuilderPressBuildContractTest`; INV-SAT-07 → `SatelliteTerminalChipRecognitionTest`;
terraforming chip recognition → `TerraformingTerminalChipRecognitionTest`,
`TerraformingTerminalSmokeTest`; the quantity each data satellite collects, INV-SAT-34 →
`SatelliteLawsTest` (unit); the downlink: INV-SAT-35..37 → `SatelliteLawsTest` (unit), the readout's tail
and never-sliding aggregates, INV-SAT-40 → `SatelliteLawsTest`
(unit), a row's region and a reading's expectation, INV-SAT-41, -42 → `SatelliteLawsTest` (unit; the readout
contract's store clauses, C35 SEG-1..3 → `SatelliteLawsTest` (unit); MECH-SAT-33's screen is walked by
`SatelliteClientGroupTest` (client — the Journal button opens the picture page), its colouring is render
appearance, not pinned), INV-SAT-07, -38 →
`SatelliteTerminalChipRecognitionTest` (server); INV-SAT-39 → `SatelliteTerminalChipRecognitionTest`
(server, a terminal in a world with no body) and `SatelliteOutsideItsSystemTest` (server, a satellite of
another system); the terminal's client copy, MECH-SAT-32 →
`SatelliteClientGroupTest` (client, the update packet's hand-off), and its state at the end of a player's own path
→ `E1SatelliteFailureOnTheTerminalExpeditionE2ETest` (expedition E1). Not pinned: the text the pages draw from that copy (render); scanning types → `ScanningSatelliteTickContractTest`,
`SatelliteTypeBehaviourTest`, `ScanningSatelliteContractTest`; lifecycle →
`SatelliteLifecycleSmokeTest`, `SatelliteCoverageGapsTest`.
The ship-side release: C34-1..C34-6 → `SatelliteLawsTest` (unit); C34-7..C34-9 →
`ShipSideSatelliteReleaseGroupTest` (server, both surfaces driven through the real packet path);
C34-10's wiring is read in code, its client rendering not pinned (no client leg — the panel's
strings and layout are the screen's, and the act it confirms is pinned server-side).

## Open questions

- Does `SatelliteWeatherController.viable_positions` (never persisted) leaving stale positions
  across a mode toggle vs a reload matter for players? Cleared on mode change only.
- Is `teir` (`SatelliteMicrowaveEnergy`) ever set to a non-zero value in production? No writer
  found in this subsystem — appears write-0/read-0 today (future-reserved).
