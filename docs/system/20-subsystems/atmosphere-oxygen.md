---
id: atmosphere-oxygen
owns: [atmosphere/, tile/atmosphere/, armor/, api/atmosphere/, api/armor/, tile/TileSuitWorkStation.java, tile/TileWearable.java, subsystem/ejection/]
entrypoints: [AtmosphereHandler#onTick, AtmosphereHandler#onBlockChange, TileOxygenVent#performFunction, AtmosphereHazards#isImmune]
depends-on: [dimension-planets, api-public, network-wire, util-core, client-render]
depended-by: [rocket-entity, event-handlers, blocks, items]
contracts: [C1, C2, C3, C4, C5]
confidence: high
---

## Purpose

Models breathable vs. hostile air on a per-dimension basis, applies per-tick damage/potion
effects to unprotected entities, and provides the machines (oxygen vent, CO2 scrubber, gas
charge pad, atmosphere detector) and worn gear (space suit / chest) that let a player survive
and pressurise a sealed room. The unit of "air" is an `AreaBlob` flood-fill anchored on a vent;
the unit of "type" is a named `Atmosphere` constant (`api/atmosphere/`) carried as the blob's data,
and what that air does to a body is one table, `atmosphere/hazard/AtmosphereHazards`.

## Responsibility boundary

**Owns:** the named `Atmosphere` constants and the hazard table that decides their tick effects
(`atmosphere/hazard/`); the per-dimension
`AtmosphereHandler` registry and blob bookkeeping; the four atmosphere machines
(`tile/atmosphere/*`); the space-suit armor items (`armor/*`) and their protection contract;
the suit workstation and the generic wear tile.
**Does NOT own:** the flood-fill graph engine `AreaBlob`/`AtmosphereBlob` and
`SealableBlockHandler` (util-core / api-public — described here only at the seam);
`DimensionProperties.getAtmosphere()` and the density/pressure fields (dimension-planets);
`ItemAirUtils` wrapper for third-party air containers (util-core); the packet classes
themselves (network-wire); `CapabilitySpaceArmor`/`CapabilityWear` declarations (api-public).

## Key types

| type | role |
|------|------|
| `AtmosphereHandler` | Per-dimension singleton; holds `IBlobHandler→AreaBlob` map; Forge-event ticker for entity effects; block-change reactor. |
| `AtmosphereAssertion` (`api/atmosphere/`) | What a detector can watch for: a statement about the air, not a name. Eleven of them, two of which — poisonous, corrosive — no named atmosphere ever expressed. |
| `AtmosphereAssertions` | Evaluates a statement at a position: the AIR answers wherever there is a zone, the published atmosphere answers outdoors, and the two questions a name cannot answer read NO there rather than guessing. |
| `Atmosphere` (`api/atmosphere/`) | The concrete named atmosphere; flags `canTick / isBreathable / allowsCombustion`; fourteen named constants, registered nowhere. A pure value in the pure root: what the air DOES to a body is asked of `AtmosphereHazards` (`tick`, `isImmune`), and its class-immunity check takes the configured bypass set from the caller rather than reading the boot. |
| `AtmosphereHazards` (`atmosphere/hazard/`) | The table: which hazard rows each named atmosphere raises (`exposureOf`), what they do under the current config (`effectOn`), and the one immunity question — grace, android, creative/spectator, riding, then the suit (`isImmune` / `wouldBeImmune`). |
| `HazardEffect` / `HazardExposure` | One row (period, damage source, amount, potions, ignition, narcosis, message) / the merged set of rows one atmosphere raises. |
| `Poisoning` | A poison carried as a DOSE on the entity, ticked from the air around it — not a row of the table. |
| `TileOxygenVent` | T1 zone port: RF consumer holding a `SealedZone`, plus an O2 tank that is one SUPPLY — it tops the room up to sea level, paying only for what it admits; drives adjacent scrubbers. Not a ventilation-network member. |
| `TileVentilationPort` | T4 zone port: holds a `SealedZone`, is the ventilation network's sink, has no tank; powered by the plants on its network through the ducts (MECH-ATM-34). |
| `SealedZone` (`tile/atmosphere/`) | one zone's keeping, shared by both ports: seal cadence, breach detection and drain, the air a new zone starts with, its save. |
| `TileCO2Scrubber` | T2: inventory hatch holding a cartridge; it absorbs its vent's room's CO2 and pays in charges (MECH-ATM-08); comparator reports charge. |
| `TileLifeSupportPlant` | T4 central regeneration; a network source, carbon into its own slot. |
| `TileVentilationDuct` | the two-channel duct: a throughput and nothing else — no gas is stored in a pipe. |
| `TileJettisonPort` | the carbon's exit: an unpowered airlock that throws its slot overboard when the way ahead is clear. |
| `EjectionPort` (`subsystem/ejection/`) | the shared act of throwing an item out of a hull — clearance walk, world-frame spawn, ship carry. Life support's only caller today; the thermal dump is the second. |
| `LifeSupportNetwork` | the ventilation domain, its unit (ppm×blocks/tick), and the conversion between that and the composition's finer unit; holds no graph code of its own. |
| `TileGasChargePad` | Refills worn suit O2 (and armor-module H2) from its tank for players standing on it. |
| `TileAtmosphereDetector` | Emits redstone when an adjacent cell matches a player-selected atmosphere. |
| `TileSeal` | Fires `BlockSeal` seal-checks on its neighbours once per placement. |
| `ItemSpaceArmor` | Modular armor (`EmbeddedInventory` in stack NBT); `protectsFromSubstance` whitelists hostile types. |
| `ItemSpaceChest` | `ItemSpaceArmor` + `IFillableArmor`; O2 stored in inner fluid-tank component stacks. |
| `TileSuitWorkStation` | GUI proxy inventory mapping slots onto the held armor's component slots. |
| `TileWearable` | Generic part-wear staging tile (`stage`/`maxStage`/`transitionProb`) via `CapabilityWear`. |

## Mechanics

- **MECH-ATM-01 handler lifecycle** — `registerWorld(world)` on world load creates one
  `AtmosphereHandler` and subscribes it to the event bus, *iff* oxygen enabled, dim has a
  surface, and it is not the (non-native, non-override) Moon; `unregisterWorld(world)` clears its
  blobs and unsubscribes it. **The handler is a PART OF THE WORLD (`WorldRuntime`)**:
  it is held in the world object's own `WorldAtmosphere` part (with the world's structure-paste
  depth), so there is no static dimension-to-handler map; it dies with the world, a second
  `registerWorld` on the same world releases the first handler before building the new one, and a
  client world never has one (`hasAtmosphereHandler`). `AtmosphereHandler.java:46-55,73-110`.
- **MECH-ATM-02 blob seal flood-fill** — a vent's `AreaBlob` (`AtmosphereBlob`) does a BFS from
  the root cell over non-sealed, non-overlapping cells; radius mode vs. threaded-volume mode
  chosen by `atmosphereHandleBitMask`; on reaching a cell past the cap it `clearBlob()`s the
  *whole* blob rather than partial-filling. `util/AtmosphereBlob.java:73-170` (seam).
- **MECH-ATM-03 block-change reaction** — `onBlockChange` (called from `World.setBlock`) ignites
  flammable blocks in `SUPERHEATED`, vaporises gaseous fluid blocks in `VACUUM`, and
  adds/removes the changed cell from nearby blobs. Server-only, chunk-loaded-guarded.
  `AtmosphereHandler.java:120-223`.
- **MECH-ATM-04 entity tick effects** — `onTick(LivingUpdateEvent)` resolves the entity's
  atmosphere; if `canTick()` and not in lava/water, posts a cancellable `AtmosphereTickEvent`
  then calls `AtmosphereHazards.tick(atmosType, entity)` unless the type is immune to that entity
  class (the handler passes the configured bypass set; the atmosphere value reads no configuration).
  The tick asks the hazard table what the air does (`AtmosphereHazards.effectOn`), returns
  if no row fires on this tick, asks immunity only then (asking spends suit air), and applies the
  merged rows (MECH-ATM-16c). `AtmosphereHandler.java:287-337`; `atmosphere/hazard/AtmosphereHazards.java:197-215`.
- **MECH-ATM-05 suit / immunity check** — `AtmosphereHazards.isImmune(exposure, entity)` returns true
  for the rocket-transfer grace window, MatterOverdrive androids, creative/spectator, riding a
  rocket/elevator capsule, or wearing protection: hazards that act on what you BREATHE need
  helm+chest, hazards that act on the whole body additionally need legs+feet, and where several are
  present the strictest decides (MECH-ATM-16d). Protection resolved via `ItemAirUtils` wrapper or
  `CapabilitySpaceArmor.PROTECTIVEARMOR`, and asked about HAZARDS rather than named air.
  `AtmosphereHazards.java`.
- **MECH-ATM-06 client sync** — once a second per player, phased on the player's own age
  (`AtmosphereHandler.isSyncTick`), the handler sends `PacketAtmSync` carrying a READOUT: pressure,
  breathable, a warning lang key, and the statements true of the air. Hostile ticks additionally send
  `PacketOxygenState`. The client mirrors it into `currentSummary` and decides nothing with it.
  Periodic rather than edge-triggered because a composition has no edge — the old packet fired when a
  coarse LABEL changed, which only worked while the answer was one of fourteen names. **Nothing is
  remembered between sends**: the edge needed the previous answer and kept a per-player map to hold
  it, and when the edge went the map lost its only reader and went with it.
  `AtmosphereHandler.java:292-294`; `libvulpes/network/PacketHandler.java:120-128` (the packet-safe
send — a player with no live connection is skipped, not NPE'd — moved there from the atmosphere
value type).
- **MECH-ATM-07 vent operating cycle** — while turned on, fuelled and powered, the vent
  periodically `addBlock`s to seal (every 100t), activates adjacent scrubbers, then runs its
  scrubbers (MECH-ATM-08) and its supply (MECH-ATM-33). Loss of power/seal clears the blob; a loss of
  power is not a breach, so the gases stay with the vent until the seal is retaken. There is
  no other mode: a vent never burns a running cost every tick nor DECLARES its room's atmosphere —
  life support is a core system, not a switchable one (maintainer ruling 2026-10-06).
  `TileOxygenVent#performFunction`.
- **MECH-ATM-08 scrubber: T2 absorbs CO2 and pays in charges** — once a second each scrubber beside a sealed vent draws up to
  `lifeSupportScrubberRate` of gas (÷ zone volume as partial pressure) of the room's CO2, and the
  CO2 is GONE: no oxygen comes back, which is what separates T2 from T3. Each charge of its cartridge
  pays for `lifeSupportScrubberCo2PerCharge` of what it took; the remainder below one charge is kept
  (`co2Unpaid`, saved), so the cartridge pays exactly for its draw, and the draw is capped at what the
  remaining charges cover, so nothing is taken unpaid. No cartridge ⇒ nothing drawn, unless
  `scrubberRequiresCartrige` is false. The vent powers each scrubber that drew that second
  (`10 × OxygenVentPowerMultiplier` per tick), and a scrubber absorbs only if the vent's store already
  holds the tick's price WITH it — so a vent short of power leaves scrubbers idle instead of paying for
  them out of the fan's share (`LifeSupportZoneTest#aVentScrubsOnlyWhatItsStoreCanPayFor`) [T]; its oxygen supply does not read the scrubbers at
  all. Not affected by `breathingRequiresO2` or `enableToxicity`: the machines run whatever
  the air does to living things. `getComparatorOverride()` maps
  remaining charge to a 0..15 redstone level. `TileCO2Scrubber#absorb`, `TileOxygenVent#scrub`.
  Pinned by `server/LifeSupportZoneTest` (`aScrubberTakes…`, `aVentWithTwoScrubbers…`,
  `withBothChemistrySettingsOffTheMachinesStillMoveGas`). [T]
- **MECH-ATM-09 gas charge pad** — for each player standing in its 1×2×1 box, tops up a fillable
  chest with tank O2, or fills H2 into fillable armor-module component stacks; O2 and H2 paths
  are mutually gated on tank fluid type. Runs every 2 ticks. `tile/atmosphere/TileGasChargePad.java:94-174`.
- **MECH-ATM-10 atmosphere detector** — every 10t on the server (`world.getTotalWorldTime() % 10 == 0`)
  `update()` recomputes `statementHolds()` and writes the `BlockRedstoneEmitter` state when it differs
  (`TileAtmosphereDetector.java:50-63`) [V]. The watched statement is the player-selected `assertionToDetect`
  (`AtmosphereAssertion.BREATHABLE` by default at `TileAtmosphereDetector.java:45`; button selection at
  `TileAtmosphereDetector.java:144-152`, persisted under NBT key `"assertion"` at `TileAtmosphereDetector.java:230-242`).
  `statementHolds()` loops all six `EnumFacing` neighbours and returns true on the first neighbour whose state has
  `!isOpaqueCube()` and where `AtmosphereAssertions.holdsAt(handler, neighbourPos, assertionToDetect)` is true
  (`TileAtmosphereDetector.java:74-88`) [V]. When the dimension has no `AtmosphereHandler`, only `BREATHABLE` holds
  (`TileAtmosphereDetector.java:76-79`). `holdsAt` (`AtmosphereAssertions.java:24-60`) reads three handler views at that
  neighbour cell: `air` = `getAirStateAt` (non-null only when the cell belongs to an `AtmosphereBlob` graph —
  `AtmosphereHandler.java:355-371`, `api/AreaBlob.java:108-114`), `around` = `getAirAround`
  (`AtmosphereHandler.java:395-402`), and `published` = `getAtmosphereType` (`AtmosphereHandler.java:675-688`).
  Where the cell is not a member of an atmosphere blob (`air == null`), `getAirAround` falls back to the planet's
  outdoor `DimensionProperties.getAir()` (`AtmosphereHandler.java:400-401`) and `getAtmosphereType` falls back to
  `getDefaultAtmosphereType()` (`AtmosphereHandler.java:687`): `BREATHABLE`/`NOT_BREATHABLE` judge
  `published.isBreathable()` (`AtmosphereAssertions.java:62-67`), substance and combustion questions judge outdoor
  `around`/`allowsCombustionAt` (`AtmosphereAssertions.java:38,46,48`, `AtmosphereHandler.java:385-386`), hazard
  questions judge `published` (`AtmosphereAssertions.java:49-56,69-72`), and `VACUUM` reads
  `published == Atmosphere.VACUUM` (`AtmosphereAssertions.java:41-44`) [V]. The `!isOpaqueCube()` neighbour gate does
  not distinguish room air from a non-opaque solid block cell, so any `isOpaqueCube=false` cell that is not in the
  room's blob graph (glass, single slabs, and non-cube machine blocks following `INV-BLK-09` in [Blocks](blocks.md)) is sampled
  through this outdoor fallback rather than room air: on a toxic, unbreathable or combustible planet,
  `TOXIC`/`NOT_BREATHABLE`/`COMBUSTIBLE` can latch true from a face touching such a cell inside a clean sealed room,
  and `BREATHABLE` can stay true via that face after the room's own air turns unbreathable. Hull sealing itself is
  untouched because it reads collision boxes, not `isOpaqueCube` (`SealableBlockHandler.java:96-110`). Existing server
  tests cover sealed rooms and `oxygenVent` neighbours
  (`src/test/java/dev/stannismod/stellurgy/test/server/AtmosphereDetectorWatchesAStatementTest.java:73`,
  `src/test/java/dev/stannismod/stellurgy/test/server/AtmosphereOxygenSmokeTest.java:74`) and do not pin the
  machine-neighbour case [V].
  FOR: maintainer ruling 2026-12-26 option selection «A — только флаги, правила кислорода не трогать (рекомендую)» (gloss: option A — change block flags only, leave oxygen rules untouched, and document this neighbour/fallback behaviour — chosen on 2026-12-26 after the consumer sweep report and measured server test results) and maintainer instruction 2026-12-26 «Заведи задачу дополнительно на этот косяк» (gloss: file an additional task for this defect — the detector's non-blob outdoor fallback is deferred to a separate tracked task rather than changed in the flag fix).
- **MECH-ATM-11 modular space armor** — `EmbeddedInventory` of components serialised into stack
  NBT; `onArmorTick`/`damageArmor` dispatch to each `IArmorComponent`; `protectsFromSubstance`
  whitelists all hostile atmosphere singletons. `armor/ItemSpaceArmor.java:119-245`.
- **MECH-ATM-12 fillable chest O2** — air is the sum of oxygen held in inner fluid-tank
  components; `decrementAir`/`increment`/`getMaxAir` iterate the embedded inventory's fluid
  capabilities; `protectsFrom` consumes 1 mB O2 per protection commit when the exposure requires
  supplied oxygen. The caller supplies that requirement; the chest does not infer it from a
  combustion flag. `armor/ItemSpaceChest.java:56-292`.
- **MECH-ATM-13 suit workstation** — slot 0 holds the armor; slots 1..N proxy onto the armor's
  component slots via `IModularArmor`, enabling/disabling textured slot modules on insert.
  `tile/TileSuitWorkStation.java:56-128`.
- **MECH-ATM-14 pipe seal tile** — on first server tick fires `BlockSeal.fireCheckAllDirections`
  on all 6 neighbours; removes the seal on chunk-unload. `tile/atmosphere/TileSeal.java:13-27`.
- **MECH-ATM-15 part-wear staging** — `transition()` probabilistically advances `stage` toward
  `maxStage` using `transitionProb`-derived per-stage odds; exposed via `CapabilityWear`.
  `tile/TileWearable.java:64-89`.
- **MECH-ATM-16 zone gas contents** — an `AtmosphereBlob` carries an `AirState`: a partial pressure
  per substance, held in **nano-atmospheres in a `long`** (`ONE_ATM = 1_000_000_000`). `getPressure()`
  is derived from their sum instead of the constant `100` it returned before; `AirState.earthLike()`
  totals exactly one atmosphere, so an untouched zone reports the same figure as before. Nitrogen is
  inert — nothing produces or consumes it — and exists to make the oxygen FRACTION a governable
  quantity. `atmosphere/AirState.java`; `util/AtmosphereBlob.java:41-56`. [V]
- **MECH-ATM-16c what an atmosphere DOES is a table of hazards, not a class per kind of air** —
  six hazards in `api/atmosphere/AtmosphereHazard` (decompression, suffocation, oxygen toxicity,
  pressure, heat, poison — poison is applied as a carried dose by `hazard/Poisoning`, NOT as a row of
  the table; corrosion is a detector statement only, with no hazard behind it) with rows carrying
  `(period, damage source, amount, potions, ignition, narcosis, whether the client is told)`. A named
  atmosphere maps to the SET of rows it raises, and the rows that fire on a tick are MERGED — the
  strongest amplifier per potion, applied once — so a room that is two kinds of dangerous is not
  noisier than a room that is one. Replaces eleven per-class `onTick` methods (deleted, with their
  `AtmosphereType` base and `AtmosphereNeedsSuit`, in the life-support merge `45cdb0b3b`) that were the cells of one
  product (an oxygen rung × a hot-or-dense rung) written out by hand.
  <b>Four places where those cells disagreed with what composing their hazards produces are PRESERVED
  as named rows</b> — heat ignites only where the air was breathable; the deepest pressure rung
  injures only where it is breathable and adds narcosis only where it is not; suffocation is more
  nauseating under pressure. Each says in its own comment what it is preserving.
  `atmosphere/hazard/AtmosphereHazards.java`; `atmosphere/hazard/HazardExposure.java`. [V/T]
- **MECH-ATM-16d immunity is keyed by HAZARD, and spending is keyed by what the air lacks** — what a
  suit is asked is "do you stop this kind of harm", never "do you recognise this named atmosphere";
  the piece requirement is the STRICTEST among the active hazards, which reproduces every one of the
  eleven hand-written mask-or-full-suit answers. The exposure explicitly requires a supply or lets
  the suit use outside oxidiser: thin air can be concentrated without spending the tank, whereas
  poison requires an isolated supply (MECH-ATM-32). The chest does not infer this requirement from
  the label's hand-assigned combustion flag, which is the wrong source.
  <b>Immunity remains all-or-nothing per ZONE</b>: an entity that meets the strictest requirement is
  untouched, one that does not takes everything. Per-hazard protection is a live behavioural change
  for a partially suited player and is deliberately not taken here.
  `api/armor/IProtectiveArmor.java`; `atmosphere/hazard/AtmosphereHazards.java`. [V/T]
- **MECH-ATM-16b the unit a person writes is not the unit the model stores** — thresholds, rates and
  a gas's hazard limit are AUTHORED in parts per million of an atmosphere, because that is what an
  oxygen fraction and a real exposure limit are quoted in; the state is a thousand times finer so a
  trace still has digits left (Mars's 0.13% oxygen at 6 mbar is eight whole units in ppm and four
  significant digits here). `AirState.PER_PPM` is the ONLY bridge, and it is crossed at exactly two
  boundaries: the config loader (`StellurgyConfiguration.partialPressure`) and the gas registry's
  constructor. What falls below one unit is zero everywhere — it is not breathable, not harvestable
  and not a hazard, which is the honest reading of an exosphere that thin.
  `atmosphere/AirState.java`; `api/StellurgyConfiguration.java`; `atmosphere/gas/Gas.java`. [V/T]
- **MECH-ATM-17 respiration** — once a second, phased on `entity.ticksExisted` rather than world
  time so that living things do not all breathe on the same tick (jitter the
  phase, keep the period), a living entity inside a zone the vent has declared breathable converts `lifeSupportRespirationRate / blobSize` of the zone's oxygen into CO2, and
  the blob's data is then set to `AirState.deriveAtmosphere()`. Total pressure is unchanged:
  breathing rearranges air rather than consuming it. Dividing by the zone volume is what makes a
  bigger cabin last proportionally longer on the same crew. Nobody breathes with `breathingRequiresO2`
  off (MECH-ATM-35). `AtmosphereHandler.java:respire`. [V/T]
- **MECH-ATM-18 the derived atmosphere** — the gas state is the model, the named `Atmosphere`
  constants stay the interface: `deriveAtmosphere()` maps a zone to `VACUUM`
  (no gas), `NOO2` (no oxygen at all), `LOWOXYGEN` (below the band), `HIGHOXYGEN` (above it) or
  `PRESSURIZEDAIR`. Nothing downstream — damage, suit immunity, `PacketAtmSync`, the detector —
  learns about partial pressures. An unconfigured band (`max <= min`) governs nothing rather than
  reading as universally toxic. `atmosphere/AirState.java:deriveAtmosphere`. [T]
- **MECH-ATM-18b heat is asked FIRST, and it answers with the same singletons** — since the thermal
  system's crew rung, the derivation reads the air's TEMPERATURE before any question about oxygen and
  returns `VERYHOT`/`SUPERHEATED` (or their `NoO2` variants) above the configured thresholds. This
  subsystem gains no new damage path from it: the hostile types, their tick and the suit chain are the
  ones a scorching planet already used. The gases only choose which variant, and an unusable oxygen
  band still governs nothing — a missing config may not invent a second hazard on top of the heat. The
  thresholds and the reason they are not the planet ladder's belong to `ship-heat`
  (MECH-HEAT-25, 25b). `atmosphere/AirState.java:deriveAtmosphere`. [V/T]
- **MECH-ATM-20 T3 recirculator** — `TileAirRecirculator` is a powered block serving the zone it
  **touches**: it resolves its air cell by scanning its six neighbours, because a machine occupies a
  solid block and a zone is made of AIR cells, so its own position is never in one. Measured: with
  the machine reading its own position it never ran at all, in any placement. Once a second — on its
  OWN tick counter, never `world.getTotalWorldTime() % 20`, which would wake every recirculator in
  the world together and is invisible to a force-ticking harness — it converts `lifeSupportRecirculatorRate` of that zone's
  CO2 back into oxygen (`AirState.regenerate`, the net Bosch result) and buffers the carbon that
  left the air until a whole `lifeSupportCarbonPerDust` is owed, then emits `itemCarbonDust` into
  its single output slot. No fluid I/O and no pipes — the whole-ship ventilation belongs to T4
  (maintainer ruling). A full output slot **stops** conversion rather than voiding
  the carbon, so a blocked machine backs up. `tile/atmosphere/TileAirRecirculator.java`. [V/T]
- **MECH-ATM-19 oxygen-rich hazard** — `AtmosphereHighOxygen` is a needs-suit type applying
  `oxygenToxicityDamage` every 40t and deliberately keeping `allowsCombustion() == true`: the
  flammability IS the hazard. It needs only a mask, the danger being what is breathed rather than
  pressure or heat. `atmosphere/AtmosphereHighOxygen.java`. [T]
- **MECH-ATM-21 gas separator** — `TileGasSeparator` is one block with a direction, flipped by
  **shift-right-click** (`BlockGasSeparator.onBlockActivated`; a plain click still opens the GUI).
  *Split* draws gas from the zone it touches into its tank — CO2 first, nitrogen only once the air
  is clean, so a separator left running never strips the oxygen the crew are breathing. *Combine*
  pushes tank gas back, and is the loop's **safety governor**: oxygen enters only up to
  `AirState.oxygenHeadroom()`, the toxicity ceiling, while nitrogen (inert) is uncapped. Two
  instances are what an automated loop needs, one per direction — the mode exists for the manual
  utility case. Room↔tank conversion is `lifeSupportFluidPerAtmBlock` millibuckets per
  atmosphere per block of zone volume, so a bigger cabin costs proportionally more gas to fill.
  Like the recirculator it serves a NEIGHBOURING cell and runs on its own tick counter.
  `tile/atmosphere/TileGasSeparator.java`. [V/T]
- **MECH-ATM-22 T4 ventilation network** — the centralised tier. `TileLifeSupportPlant` is a
  network SOURCE of regeneration work, `TileVentilationDuct` a CABLE with a throughput and no
  contents, and **`TileVentilationPort` is its zone's SINK** — a port without a tank, because the
  network carries AIR WORK and no oxygen (ruling 2026-10-05: *"сеть вообще не передаёт кислород, она
  передает воздух"*). The T1 oxygen vent is not a member, so the T4 plant is not tied to T1
  bottles. All of the
  graph, the solve and the limits are the shared [subsystem-network](./subsystem-network.md)
  primitive; ventilation is a domain over it, which is why a duct and a shield cable laid through
  one wall never join (INV-NET-01). The plant serves rooms it does not stand in and takes the carbon
  into its OWN slot; a full slot backs it up rather than deleting carbon, as one tier down.
  `atmosphere/LifeSupportNetwork.java`, `tile/atmosphere/TileLifeSupportPlant.java`,
  `TileVentilationDuct.java`, `TileVentilationPort#getRequested/receive`. [V/T]
- **MECH-ATM-25 a breach LOSES the air, it does not delete it** — when a hull is opened the
  flood-fill drops the room's cells, but the gases are not the cells: `AreaBlob.clearBlob()` empties
  the GRAPH while `AtmosphereBlob.airState` survives, and the handler hands that state back keyed by
  VENT rather than by membership. So the zone EXCHANGES with the outdoors (`AtmosphereHandler#getOutdoorAir`,
  the world's own air): every gas moves toward the outdoors' partial pressure of it by at most
  `lifeSupportBreachVentRate` a second, in whichever direction it differs, on its own tick counter and
  regardless of power (a hole needs no electricity); what comes in arrives at the outdoors' temperature.
  In space that is a drain to vacuum; on a breathable world the room becomes that world's air, so a room
  patched after a breach holds what is outside (CON-C21-29). In space a hull breach therefore costs a tankful, paid
  when the hull is patched and the vent refills (a lost seal does not make the zone and its gases
  cease in the same tick). `SealedZone#ventBreachedAir`, shared by both ports. [V/T]
  **Only a fill that ANSWERED can breach a zone.** With the default `atmosphereHandleBitMask` the
  flood fill runs off-thread and a check that starts one gets an empty zone back; `SealedZone#checkSeal`
  takes that as "not yet" (`awaitingFill`), leaves the zone neither sealed nor breached, and asks
  again every tick, reading the fill's own answer (`AtmosphereHandler#lastFillClosed`, null once the
  zone has been cleared, so an answer about a zone that has since been emptied is never taken). A
  sealed room that LOADS — a new zone is unsealed and its first check is due at once — therefore keeps
  its air across the reload. Pinned by `server/LifeSupportZoneTest.aSealedRoomKeepsItsAirAcrossAChunkReload`. [T]
  A fill the pool REJECTS is no answer either: the check asks again after the normal interval, not
  every tick. [V] — not pinned; a rejection needs the pool saturated, which no instrument can do on
  demand.
- **MECH-ATM-26 a breached zone stops asking the plant for air** — the automatic isolation,
  under the 2026-08-15 ruling that "cutting" a zone means DISCONNECTION FROM THE NETWORK: the zone
  keeps its air, its vent and its degradation, it simply stops requesting. It falls out of the sink
  contract rather than being a mechanism of its own — `getRequested()` returns 0 whenever the port's
  zone is not sealed — which is why the ship answers a hole by not pumping its reserves into space.
  The MANUAL half is older than life support: `SealableBlockHandler:133` counts a closed airlock door
  as a sealing block, so closing a bulkhead divides the hull into separately-maintained zones.
  `TileVentilationPort#getRequested`, `SealableBlockHandler.java:133`. [V/T]
- **MECH-ATM-33 a zone lives while it is sealed; gas comes only from a supply** (CON-C21-19..21,
  2026-10-05) — one `SealedZone` per port decides it. A zone's air is live exactly while the zone is
  sealed: respiration, regeneration, separation, a recirculator and the republished atmosphere all act
  on it whatever any supply is doing (`isMaintainingAtmosphere()` = `isSealed()`). A NEW zone holds
  the air that was around its anchor — the planet's outdoors, vacuum in space — and publishes the
  atmosphere derived from it from registration on, because the flood fill runs off-thread and the room
  would otherwise read as pressurised while still being measured. Restored saved air wins over that.
  The T1 vent's tank tops the room's oxygen up to sea level at no more than its old rate,
  `ceil(volume × 0.01 × oxygenVentConsumptionMult)` mB a tick, paying only for oxygen it admits — a
  room that lacks nothing costs nothing. Scrubbers do not touch that rate (MECH-ATM-08). A dry tank
  does not freeze the room breathable, a new zone does not start as 1 atm of Earth air out of
  nothing, and the vent burns no running cost while idle. `tile/atmosphere/SealedZone.java`,
  `TileOxygenVent#supplyOxygen`. Pinned by `server/LifeSupportZoneTest` (`aRoomWhoseVentHasNoOxygen…`,
  `aVentSpendsNothing…`, `aRoomSealedOnAnAirlessWorld…`). [T]
- **MECH-ATM-34 a ventilation port is powered through its ducts** (ruling 2026-10-05: *"порт
  потребляет энергию, но немного и подается она через воздуховод от T4"*) — a port draws
  `lifeSupportPortFePerTick` (default 1) and is not wired to anything: the life-support domain's
  per-tick hook (`LifeSupportNetwork#payPortUpkeep`, called from `onComponentTicked` on every publish
  path) has each plant in a component pay each port in it from the plant's buffer. A port paid this
  world tick or the last can hold its zone (`TileVentilationPort#isPowered`); one nobody paid holds
  none, as an unpowered vent holds none. The upkeep is spent energy and goes to the plant's
  `WasteHeat` like the regeneration (`TileLifeSupportPlant#payUpkeep`), and a 1-FE payment after the
  tick's regeneration does not discard that heat (ship-heat MECH-HEAT-07). Pinned by
  `server/VentilationNetworkTest.aPortIsPoweredThroughItsDuctsByAPlant`. [T]
- **MECH-ATM-35 two settings govern what the air's chemistry does to living things; neither stops a
  system** (maintainer ruling 2026-10-06: *"При отключенных обоих системы все еще работают
  … но эффекты от химии атмосферы и земли больше не оказывают влияния на сущности"*).
  `breathingRequiresO2` off: no respiration (`AtmosphereHandler#respire`), no SUFFOCATION or
  OXYGEN_TOXICITY harm and no suit tank spent — `AtmosphereHazards#effectOn` / `#asConfigured` hand
  every entity-facing path the exposure `HazardExposure#withoutOxygenNeed`, which drops those rows and
  asks no suit to supply oxygen; the enchanted-armour chest stops spending air too
  (`ItemAirUtils.ItemAirWrapper#protectsFrom`). `enableToxicity` off: no dose taken, no poison harm,
  no `msg.poison` warning (`Poisoning#tick`, `AtmosphereSummary#of`). DECOMPRESSION, PRESSURE and
  HEAT are physics and answer to neither. `AtmosphereHazards#exposureOf` stays the air's own
  description, so a detector still reports air that lacks oxygen. Zones, vents, scrubbers,
  separators, recirculators and the network run either way. Pinned by `server/LifeSupportZoneTest`
  (`withBreathingNotNeedingOxygen…` ×2, `withToxicityOffPoisonHurtsNobody`,
  `withBothChemistrySettingsOffTheMachinesStillMoveGas`), each off half red-witnessed against the
  setting ignored and each on half against the effect removed. A suit's tank in vacuum with breathing
  off — judged protected, spending nothing, on both chest routes — is pinned on the client by
  `client/VacuumAndSuitClientGroupTest.withBreathingNotNeedingOxygen…SpendsNoAir` (×2). Water is not
  air: the in-water breath top-up (event-handlers MECH-EVT-05) does not follow this setting, so a
  diver breathes from his chest's tank and drowns with it empty — an enchanted ordinary chestpiece
  reads its tank whenever the question needs oxygen supplied, whatever this setting says
  (`ItemAirWrapper#protectsFrom`) [T]
  `VacuumAndSuitClientGroupTest#withBreathingNotNeedingOxygenADiverBreathesFromHisChestAndDrownsWhenItIsEmpty`.
- **MECH-ATM-29 the air is a COMPOSITION, keyed by substance** — a zone holds a sparse map of
  partial pressures over `GasRegistry`'s eleven substances rather than three named fields, so a room
  can contain something the old vocabulary could not name. Sparse on purpose: a vacuum holds an empty
  map. The key is the SUBSTANCE, and a substance carries the fluid it becomes when it is extracted, so
  what is here and what can be collected here are one object. A gas the running game no longer knows
  is dropped on load (C1, zone air). `AirState.java`,
  `atmosphere/gas/` `[V][T]`
- **MECH-ATM-30 what air IS, everything else is derived from** — breathability, combustion, how
  poisonous the air is and how hard it is working on metal are PREDICATES over that map plus the
  temperature. `deriveAtmosphere` now answers from them rather than from fields, so the label a zone
  presents and the facts it reports come from one place. Poison is a SUM, Σ pp/limit over the TOXIC
  gases (the standard mixture rule), and toxic means the sum ≥ 1; CO2 is TOXIC past its 5 % limit
  (ruled 2026-10-04). `AirState.allowsCombustion/isBreathableAir/toxicIndex/corrosionIndex`
  (`:452`) `[V][T]`
- **MECH-ATM-32 poisoning is a DOSE the entity carries** — once a second (`AtmosphereHandler:312`)
  every living entity not on the bypass list adds the toxic index of the air it breathes to a dose
  kept in its own persistent data (`Poisoning.DOSE_KEY`), when the index is ≥ 1; any other second
  (clean air, under water, in lava, or kept out by a suit) clears it with a 300 s half-life. Past
  30 limit-seconds it does dose/30 damage per second, damage type `Poison`. Only a whole suit
  breathing its own supply keeps it out (`AtmosphereHazard.POISON`, full suit, supplied oxygen — it
  spends the chest's air while the air is poisoned). The air breathed is the zone's or, outdoors,
  the planet's (`getAirAround`, `:382`). With `enableToxicity` off nothing is taken in and nothing
  harms — a carried dose clears as in clean air — while the air still holds and reports its poison.
  With `breathingRequiresO2` off the suit keeps poison out without spending its chest's air. The
  readout warns `msg.poison` when nothing worse is wrong and toxicity is on (`AtmosphereSummary`).
  Rulings 2026-10-04.
  The own-limit behaviour across pressure and oxygen is pinned by
  `VacuumAndSuitClientGroupTest#everyToxicGasUsesItsOwnLimitAcrossPressureAndOxygen` (native dose
  and injury requests), together with `PoisonedAirTest` (actual health lost in breathable air).
  `Poisoning.java` `[T]` — `unit/PoisoningTest`, `server/PoisonedAirTest`; the whole suit keeping
  it out by `client/VacuumAndSuitClientGroupTest.aSealedSuitKeepsPoisonedAirOut` (outdoors, on the test mixin's `poison_breathed` record), and a helmet and a chest without legs and
  boots NOT keeping it out by `…aHelmetAndTankWithoutTheRestOfTheSuitDoNotKeepPoisonedAirOut`. NOT
  pinned: poison inside a sealed zone
- **MECH-ATM-31 fire asks the OXIDISER, and it is a different question from breathing** — combustion
  has its own config band (`lifeSupportCombustionMinPartialO2`) and asks for a ROLE rather than for
  oxygen, so an atmosphere whose oxidiser is not oxygen needs no code. Every ignition path goes
  through `AtmosphereHandler.allowsCombustionAt`, which reads the zone's air and, where there is no
  zone, the PLANET's air by the same predicate (there is no label fallback: a thin
  oxygen world whose label says `lowO2` and "combustible" burns only if its oxidiser clears the
  combustion band). **The type's own combustion flag survives and still disagrees**: the suit
  (`ItemSpaceChest:279`) and the blob default still read it, which is the seam the type-deletion slice
  closes. `AtmosphereHandler.allowsCombustionAt`, `BlockTorchUnlit:67`, `PlanetEventHandler:262,281`
  `[V][T]`
- **MECH-ATM-27 the carbon LEAVES, through a port that refuses rather than voids** — regeneration
  buffers carbon into an output slot and a full slot backs the machine up, so a closed air loop is
  only closed while the dust has an exit. `TileJettisonPort` is that exit: unpowered, one slot,
  fires on its own counter when `jettisonPortClearance` blocks ahead of its facing are empty. A
  blocked port HOLDS its cargo — voiding it would be indistinguishable, from inside the ship, from
  the port working. The accounting stays honest: that carbon entered the air as exhaled CO2 whose
  carbon came from imported food, so venting exports imported mass rather than opening the oxygen
  loop. `tile/infrastructure/TileJettisonPort.java`, `subsystem/ejection/EjectionPort.java`. [V/T]
- **MECH-ATM-28 the clearance walk is block-frame, the ejection is not** — a ship's blocks live in a
  stationary subspace and that is where the world stores them, so "are the next blocks along my
  facing empty?" is ordinary block arithmetic and is right on a flying hull with no transform. The
  item ENTITY is world-frame, so its spawn point, its direction and the ship's own velocity all
  cross the seam. The direction is taken as the difference of two SUBSPACE points mapped through the
  same transform, which needs no ship identity and degrades to the plain facing vector off a ship,
  by construction. The carry matters as much as the aim: an item released without the hull's motion
  simply reappears inside it a tick later. The carry is the hull's motion at the port in blocks per
  TICK (`VSIntegration#shipVelocityAtPointFor`), never the substrate's per-second velocity.
  `subsystem/ejection/EjectionPort.java`. [V; T
  `VSShipMotionServerTest#anItemEjectedFromAMovingHullCarriesTheHullsMotionPerTick`]
- **MECH-ATM-24 zone priority is set per ventilation port, from its own screen** — maintainer ruling
  2026-08-15: assignment through the GUI, and **every zone equal by default**, so a ship nobody has
  configured gets a plant that simply shares what it has. Three steps (low / normal / high) cycled by
  one button; the value rides the port's `INetworkMachine` packet channel, is clamped SERVER-side
  rather than trusted, and persists in the port's NBT (`zonePriority`). Under a deficit the network
  fills the higher tier completely before the next one gets anything — that is MECH-NET-04 acting
  through this domain, not a second mechanism. (On the oxygen vent until 2026-10-05, when the network
  got its own port.) `tile/atmosphere/TileVentilationPort.java`. [V/T]
- **MECH-ATM-23 the ventilation commodity is ABSOLUTE, not a partial pressure** — the network moves
  *regeneration work* in **ppm·blocks per tick**: a partial pressure describes one room, so a plant
  quoting one could not say what it is worth to a ship of rooms, and a large cabin would be scrubbed
  as fast as a cupboard on the same number. The vent multiplies by its zone volume when it asks and
  divides when it receives. This is what makes a duct's capacity mean "supports this much crew".
  The commodity keeps the COARSER unit on purpose: the shared network primitive carries an `int`, and
  a real cabin's carbon dioxide across a real volume would saturate one in the composition's own
  unit, so `LifeSupportNetwork` converts in both directions and is the single place the two meet.
  `atmosphere/LifeSupportNetwork.java`. [V]

## State & persistence

The persisted and wire-only NBT keys of the vent, the ventilation port, the scrubber, the recirculator,
detector, wearable and suit tiles and items are inventoried in `C1-nbt-persistence`. Not in C1: `Items`
(EmbeddedInventory, `ItemSpaceArmor`/`ItemSpaceChest`) — the modular component slots, the entire suit
persistence surface. The zone's gas contents (`airState`, written by `SealedZone` for both ports) are held
in `pendingAirState` until the zone registers on the first tick and then applied once (the zone's SHAPE is
rebuilt from the world on load, but its contents are not derivable from blocks — without them a half-used
cabin would reload full of fresh air); absent, the zone starts with the air around it (MECH-ATM-33).

Registry names (C3): blocks `oxygenVent`, `oxygenScrubber` (unlocalized `scrubber`),
`airRecirculator`, `oxygenCharger`, `oxygenDetection`, `suitWorkStation`; item `carbonDust`
(ore-dictionary `dustCarbon`, joined on purpose so tech-mod carbon and ours are one thing);
TE id `ARairRecirculator`. No atmosphere is registered by name any more: there is no name registry.

## Invariants

- **INV-ATM-01 [V][BEH]** A handler exists for a dim only when `hasSurface() &&
  (overrideGCAir || dimId!=getMoonId() || isNativeDimension)` (the galaxy's Moon id).
  `AtmosphereHandler#registerWorld`.
- **INV-ATM-02** — retired.
- **INV-ATM-03 [T][SYS]** Breathable types (`AIR`,`PRESSURIZEDAIR`) do not tick; hostile types
  (`VACUUM`,`LOWOXYGEN`,`HIGHPRESSURE`,`VERYHOT`,…) do — by the `canTick` constructor argument of each
  built-in. `api/atmosphere/Atmosphere.java:41-56,64-73`. FOR: INV-ATM-05. Pinned by
  `AtmospherePredicatesTest#aBuiltInAtmosphereTicksExactlyWhenItIsHostile`.
- **INV-ATM-04 [T][SYS]** `AIR`/`PRESSURIZEDAIR` breathable; `VACUUM` and all `*NOO2` not breathable —
  the `isBreathable` constructor argument of each built-in; the constructor keeps the given name.
  `api/atmosphere/Atmosphere.java:41-56,64-73`. FOR: INV-ATM-05. Pinned (the breathability table; the
  name kept is storage and no subject) by
  `AtmospherePredicatesTest#theAirsAreBreathableAndVacuumAndEveryNoOxygenRowAreNot`.
- **INV-ATM-05 [V][BEH]** Unprotected entities are affected; immunity requires creative/spectator, a
  rocket/capsule ride, the grace window, or helm+chest (+legs+feet where a hazard acts on the whole
  body rather than on what is breathed). All of it or none of it: an entity that fails the strictest
  requirement takes every active hazard. `AtmosphereHazards.java`. The suit case is exercised by
  `VacuumAndSuitClientGroupTest#aHelmetAndTankWithoutTheRestOfTheSuitDoNotKeepPoisonedAirOut`;
  the creative, spectator and unprotected survival cases by
  `VacuumAndSuitClientGroupTest#creativeAndSpectatorProtectWithoutArmourButSurvivalDoesNot`;
  protection while riding either vehicle and its loss after dismounting by
  `VacuumAndSuitClientGroupTest#rocketAndCapsuleProtectOnlyWhileThePlayerRidesThem`;
  the arrival grace window by
  `VacuumAndSuitClientGroupTest#anActiveArrivalWindowProtectsAnUnsuitedPlayerFromPoison`.
  `VacuumAndSuitClientGroupTest#everyArmourSubsetFacesTheWholeBodyPoisonRequirement` exercises every
  armour subset against whole-body poison; the breathing-only head/chest requirement is exercised by
  `VacuumAndSuitClientGroupTest#headAndChestAloneProtectBreathingButEitherMissingPieceDoesNot`.
  Joint injury requests for heat and suffocation, including the different row-clock phases, are
  exercised by `VacuumAndSuitClientGroupTest#aMixedHeatAndSuffocationExposureAppliesAllRowsOrNone`.
  The observation distinguishes a row's damage request from vanilla accepting that injury.
  Non-damage application is exercised by
  `VacuumAndSuitClientGroupTest#nonDamageEffectsFollowTheWholeExposureAcrossClocksAndNauseaSettings`:
  hot breathable/airless, vacuum and deep airless profiles; both nausea settings; full and partial
  armour; every reachable row-clock phase. It observes the actual merged potion applications,
  ignition and oxygen-packet dispatch, rather than effects lingering from previous ticks. For
  narcosis this covers delivery of the jump-effect kind, not its amplifier or subsequent jump motion.
  Arrival-window expiry remains a separate question.
  The pure strongest-request merge is checked separately by `HazardPotionMergeTest`; the declared
  input rows are checked by `AtmosphereHazardTableTest`.
- **INV-ATM-06 [V][SYS]** Tick effects are suppressed when `AtmosphereTickEvent` is cancelled or the
  type is immune to the entity class. `AtmosphereHandler.java:329-332`. FOR: INV-ATM-05.
- **INV-ATM-07 [T][BEH]** A vent holds its room only while it is powered: without power there is no seal
  and no zone for life support to act on, however much oxygen its tank holds. The tank is a supply and
  never gates the seal (INV-ATM-09, MECH-ATM-33). `TileOxygenVent#keepZone`. Pinned by
  `LifeSupportZoneTest#anUnpoweredRoomHasNoZoneForLifeSupportToTouch`.
- **INV-ATM-08 [T][BEH]** The blob is bounded by `oxygenVentSize`: a sealed volume within the cap
  pressurises, one past it voids to the dim baseline (binary, no partial fill).
  `OxygenVentBoundedByBlobCapTest.java:88-109`. Pinned by `OxygenVentBoundedByBlobCapTest#ventSealsWithinCapButNotBeyondIt`.
- **INV-ATM-09 [T][BEH]** A dry tank changes nothing about the zone — the room keeps its air and the
  crew breathe it down (MECH-ATM-33); the tank is a supply, not the zone's life. Pinned by
  `LifeSupportZoneTest#aRoomWhoseVentHasNoOxygenIsStillBreathedDown`. `TileOxygenVent#isMaintainingAtmosphere`.
- **INV-ATM-10 [T][BEH]** Empty scrubber → comparator 0; fresh cartridge → comparator > 0.
  `CO2ScrubberComparatorOutputTest.java:41-74`. Pinned by `CO2ScrubberComparatorOutputTest#emptyScrubberReportsZeroComparatorOutput`, `CO2ScrubberComparatorOutputTest#freshCartridgeReportsNonZeroComparatorOutput`.
- **INV-ATM-11 [T][BEH]** Gas pad transfers O2 only when tank fluid is oxygen and H2 only when it is
  not, never both in one tick. `TileGasChargePad.java:95-174`. Pinned by
  `VacuumAndSuitClientGroupTest#thePadRoutesOxygenAndHydrogenToDifferentWearableTanks`: real pad
  opportunities fill an empty breathing tank with O2 or an empty externally fillable component with
  H2. The other gas reserve stays unchanged, the delivered fluid keeps its identity, and the
  transferred amount is conserved. Both the native inventories and the synchronised client armour
  copy are observed after the player steps off; no armour component consumes gas in these windows.
- **INV-ATM-12 [V][SYS]** Blob membership excludes cells that are sealed or already owned by another
  blob. `AtmosphereBlob.java:64-71` (seam). FOR: INV-ATM-08.
- **INV-ATM-13 [T][BEH]** Chest protection costs 1 mB O2 per commit when the exposure requires supplied
  oxygen; an empty reserve then refuses protection. Without that requirement protection is free,
  even with an empty reserve. Thin air can supply the suit even below the independent combustion
  threshold (MECH-ATM-16d). `ItemSpaceChest.java:279-292`. Pinned by
  `VacuumAndSuitClientGroupTest#oxygenBearingAirProtectsForFreeButNitrogenSpendsTheLastTwoQuanta`.
- **INV-ATM-14** — retired.
- **INV-ATM-15** — retired.
- **INV-ATM-16 [T][SYS]** Breathing conserves zone pressure: oxygen falls by exactly the amount that
  appears as CO2, and never below zero. `AirStateTest`. Pinned by `AirStateTest#breathingConvertsOxygenIntoCarbonDioxideWithoutChangingPressure`, `AirStateTest#breathingCannotTakeOxygenThatIsNotThere`. FOR: INV-ATM-18.
- **INV-ATM-17 [T][SYS]** An untouched zone reports 100 (= 1.00 atm), the figure the analyser and
  `PacketAtmSync` carried when zone pressure was a constant. `AirStateTest`. Pinned by `AirStateTest#breathableAirReadsAsOneAtmosphere`. FOR: INV-ATM-18.
- **INV-ATM-18 [T][BEH]** Oxygen inside the configured band is breathable; below it `LOWOXYGEN` (or
  `NOO2` at exactly zero), above it `HIGHOXYGEN`; no gas at all is `VACUUM` whatever the
  composition (`AirState.java:506-507`, `oxygenRung` at `:544-557`). Pinned by
  `VacuumAndSuitClientGroupTest#theOxygenBandIncludesBothBoundsAndItsHazardsReachTheClient`:
  the loaded band, including both endpoints, is classified by the native player tick and reaches
  the actual client readout.
- **INV-ATM-19 [V][SYS]** Life support acts on a zone exactly while the MACHINE holding it says it is
  maintaining the air — `IBlobHandler.isMaintainingAtmosphere()`, which both zone ports answer as
  "my zone is sealed" (`SealedZone#isSealed`) and every other handler leaves at its `false` default.
  A planet's own atmosphere is therefore excluded because nothing is maintaining it, not because of
  anything about its type. `AtmosphereHandler.isLifeSupportManaged`. The SUPPLY is not the zone's life
  (MECH-ATM-33): a room whose tank runs dry is still maintained.
  The test is deliberately not against the atmosphere the zone PUBLISHES: that agrees with the gases
  only in the one case a refresh is not for, and would latch the zone on the first hazard it reached. FOR: INV-ATM-09.
- **INV-ATM-21 [T][BEH]** Fire and lungs are two different questions about the same gas: in the band
  BETWEEN the two thresholds a room burns and cannot be breathed, and far below both it does neither.
  `test/server/CombustionFollowsTheOxidiserTest` (no unit pin of the in-between band: it needs a loaded
  configuration) Pinned by `CombustionFollowsTheOxidiserTest#aRoomTooThinToBurnRefusesFireWhileItsLabelStillSaysOtherwise`, `LifeSupportZoneTest#theCombinerRefusesToPushOxygenPastTheSafeCeiling`.
- **INV-ATM-22 [T][A][SYS]** A strictly better atmosphere never reads as worse — adding oxidiser never takes
  breathability or combustion away, and removing a poison never leaves the room toxic. The poison half
  `[T]`: `test/unit/AtmospherePredicatesTest#aPoisonMakesAirToxicAndDrawingItOffClearsIt`. The oxidiser
  half `[A]`, unpinned: the classification sweep in
  `VacuumAndSuitClientGroupTest#theOxygenBandIncludesBothBoundsAndItsHazardsReachTheClient` pins
  the named oxygen rungs, not a monotonicity promise across the upper bound. FOR: INV-ATM-18.
- **INV-ATM-23 [T][SYS]** A poison is judged against ITS OWN limit, so the same amount of two different
  gases is not the same hazard, and good air is no defence.
  `test/unit/AtmospherePredicatesTest#aPoisonIsJudgedAgainstItsOwnLimitAndNotAgainstTheAirAroundIt` FOR: INV-ATM-18.
- **INV-ATM-24 [T][SYS]** A composition survives a save including a substance the three old keys could not
  name `[V]` (one key per gas each way, `AirState.java:571-591`), and a substance this game no longer knows is dropped rather than guessed at.
  `test/unit/AtmospherePredicatesTest#aCompositionSurvivesASaveAndAnUnknownGasIsDropped` FOR: INV-ATM-18.
- **INV-ATM-25 [T][BEH]** A stack an ejection port throws from a moving hull leaves with the hull's motion
  at the port, per TICK, plus the port's own push — neither left behind (it would be back inside the
  hull a tick later) nor carried twenty times over (the per-second velocity read as per tick).
  `EjectionPort#eject`. Pinned by `VSShipMotionServerTest#anItemEjectedFromAMovingHullCarriesTheHullsMotionPerTick`.
- **INV-ATM-20 [T][SYS]** Regeneration is respiration run backwards: CO2 becomes oxygen one for one,
  total pressure is unchanged (the solid carbon never held any), and it cannot process CO2 that is
  not there. A zone driven out of the band by breathing can be brought back into it. `AirStateTest`. Pinned by `AirStateTest#regenerationIsBreathingRunBackwards`, `AirStateTest#regenerationCannotInventCarbonDioxide`. FOR: INV-ATM-18.

## Failure modes & edge cases

- Vent `firstRun` deliberately starts `isSealed=true` to count scrubbers, then forces a reseal;
  a blob of size 0 or an off/underpowered vent immediately clears the blob and deactivates
  scrubbers. `TileOxygenVent.java:221-253,362-372`.
- `onBlockChange` runs a nearby-blob scan on *every* server block edit; the source comment admits
  the reaction paths "were NEVER tested" and several are commented out for prior stack-overflows.
  `AtmosphereHandler.java:122,162-202`.
- Threaded blob fill (`atmosphereHandleBitMask & 1`) drops calculations on an oversized queue with
  only a warning; the executor is `ServerState.atmosphereFillPool` (per server, shut down on release),
  not a class-load static. `AtmosphereBlob.java:34,92-98`, `ServerState.java:56,121`.
- `TileGasChargePad` performs all its side-effects inside `canPerformFunction()` (a predicate);
  `performFunction()` is empty. `TileGasChargePad.java:94-179`.
- **The entity gate is world-keyed while a ship's blob is subspace-keyed [T]** — the three `Entity`
  overloads build the key from `entity.posX/Y/Z` (`AtmosphereHandler.java:348,694,711,725`), but a vent on
  an assembled VS ship seeds its blob at the vent's SUBSPACE `BlockPos` (`TileOxygenVent.java:243`).
  Measured 2026-07-26: the aboard vent seals identically to a ground control (`blobSize=28`), the
  subspace cell reads `PressurizedAir`, and a player standing inside that same pressurised cabin
  resolved the dimension default (`air`). **A body the DECK HOLDS reads its cabin**: its whole living
  update — this `LivingUpdateEvent` included — runs in the craft's frame (`DeckFrameTick`: mobs and a
  server player alike), so the three overloads see its SUBSPACE position and a sealed cabin reaches it
  [T] (`VSShipAtmosphereFrameSpikeTest.aSealedShipCabinReachesItsOwnCrew`). A body the deck does NOT
  hold (a flyer inside the cabin, a body on the outer hull) is still keyed by its world position and
  reads the default. Blob-anchored conversion at the three overloads is what would cover that
  remainder (not built); overlapping-blob precedence is `HashMap` order today
  (`AtmosphereHandler.java:353`).

## Integration seams

- **Events (C5):** subscribes `LivingUpdateEvent`, `PlayerChangedDimensionEvent`,
  `PlayerLoggedOutEvent`; posts `AtmosphereEvent.AtmosphereTickEvent` (cancellable).
- **Capabilities (C5):** `CapabilitySpaceArmor.PROTECTIVEARMOR` (armor items provide themselves),
  `CapabilityWear.PART_WEAR` (`TileWearable`), consumes `CapabilityFluidHandler` on inner stacks.
- **Packets (C2):** `PacketAtmSync`, `PacketOxygenState`, `PacketAirParticle` (from blob trace),
  `PacketMachine` (vent redstone/trace + detector selection), `SPacketUpdateTileEntity` (vent seal).
- **Damage sources:** `Vacuum`, `LowOxygen`, `Heat`, `OxygenToxicity` (all bypass armor, absolute).
- **Cross-subsystem:** `DimensionProperties.getAtmosphere()` supplies the default type;
  `stellurgyRocketTransferGrace` written by rocket-entity/event-handlers; `BlockSeal`,
  `BlockRedstoneEmitter`, `SealableBlockHandler` from blocks/util.

## Config surface

Every `breathingRequiresO2`, `enableToxicity`, `lifeSupport*` (the scrubber's rate and charge cost
included), `oxygenVent*`, `jettisonPort*`, `atmosphereHandleBitMask`, `vacuumDamage`, `enableNausea` and
`scrubberRequiresCartrige` flag is specified in `C4-config-surface` with the mechanic that reads it and its
full-disable path. Only two entries are not there: `bypassEntity` / `entityAtmBypass` (MECH-ATM-04) —
entity classes immune to all effects — and `spaceSuitOxygenTime`, which is legacy and referenced only in a
commented-out `getMaxAir` path.

## Test coverage

| invariant | test |
|-----------|------|
| INV-ATM-03/04 | none — `[V]` above |
| INV-ATM-07/09 | `test/server/LifeSupportZoneTest.java` |
| INV-ATM-08 | `test/server/OxygenVentBoundedByBlobCapTest.java` |
| INV-ATM-10 | `test/server/CO2ScrubberComparatorOutputTest.java` |
| MECH-ATM-08 (T2) | `test/server/LifeSupportZoneTest.java` — no cartridge draws nothing; charged scrubbers take CO2 and their cartridges spend exactly the charges the measured draw is worth (bounded by a read either side), each cartridge its own share; two scrubbers leave the vent's supply alone. |
| MECH-ATM-35 | `test/server/LifeSupportZoneTest.java` — with `breathingRequiresO2` off a golem in a sealed room breathes nothing and does not suffocate, and does both once it is back on; with `enableToxicity` off poisoned air does not hurt it, and does once it is back on; with both off a charged scrubber still takes CO2. `test/client/VacuumAndSuitClientGroupTest.java` — a whole suit in vacuum with breathing off spends no air on either chest route, and does once it is back on. |
| INV-ATM-16/17/18/20 | `test/unit/AirStateTest.java` |
| INV-ATM-21 | `test/unit/AirStateTest.java` — the governor's ceiling, an already-enriched room getting nothing, and splitting leaving oxygen alone. |
| MECH-ATM-21 (both paths) | `test/server/LifeSupportZoneTest.java` — a placed separator draws its room's CO2 into its own tank and leaves the oxygen alone; flipped to combine by a real sneak-click it gives that oxygen back and the room reads breathable again. |
| INV-ATM-21 (governor, e2e) | `test/server/LifeSupportZoneTest.java` — oxygen climbs to `lifeSupportMaxPartialO2` **exactly** and stops there with gas still in the tank, so a machine that merely did nothing cannot pass. The ceiling is read from the server's config, not restated. |
| INV-ATM-19, MECH-ATM-16/20 | `test/server/LifeSupportZoneTest.java` — a maintained room holds sea-level air at 1 atm; an unpowered one has no zone at all (`airO2 == -1`); a powered recirculator clears its room's CO2, returns the oxygen, holds pressure, drops dust, **and the zone publishes a breathable atmosphere afterwards**. |
| MECH-ATM-22/23, INV-NET-01 | `test/server/VentilationNetworkTest.java` — a plant three duct-blocks away clears a room's CO2 and takes the carbon into its own slot; and the same run with a shield cable in place of one duct moves no air at all, with the first scenario as its positive control. |
| MECH-ATM-27/28 | `test/server/LifeSupportZoneTest.aJettisonPortThrowsItsCargoOverboard` and `.aBlockedJettisonPortHoldsItsCargo` — the pair, because an emptied slot alone is what VOIDING the cargo also looks like: the green asserts a loose item entity beside the port, and the counter-test walls the port in on every side so the outcome cannot depend on which way it was placed. |
| MECH-ATM-25/26 | `test/server/BreachAndIsolationTest` — a breached room's air is still reachable from its vent and becomes the outdoors' air — gas leaving and gas coming in, on the overworld — instead of vanishing; a breached zone stops requesting from the plant; a closed bulkhead divides one hall into two zones. The converse, that a DROPPED zone is not a breach: `test/server/LifeSupportZoneTest.aRoomWhoseVentBrownsOutKeepsItsAir`. |
| MECH-ATM-24 zone priority | `test/server/VentilationNetworkTest.underADeficitTheHigherPriorityZoneIsServedFirst` — two rooms on one plant with the supply deliberately cut below what either alone could absorb: the prioritised room is served and the other gets NOTHING, which is what separates a priority from a share-out. Measured against a snapshot taken immediately before the solve, because the server ticks between commands. |
| MECH-ATM-29/30/31, INV-ATM-21..24 | `test/unit/AtmospherePredicatesTest` (7 scenarios) and `test/server/CombustionFollowsTheOxidiserTest`. Falsified both ways: tying the combustion band back to breathing left ONLY the between-bands assertion red, and making the handler obey the label again turned the server room combustible with `combustible:true` beside `breathableAir:false` in one readout. The save scenario found a real defect in the implementation — an unknown substance was being stored under a null key and counted toward the pressure. |
| MECH-ATM-20 (partly) | **not pinned**: the full-output back-up and the dust-buffer rounding are still unverified — the e2e proves dust appears, not that a jammed slot stops conversion. |
| (suit NBT round-trip) | none — no test pins the suit capability's NBT round trip; the legacy `air` key production no longer writes is dead `[V]`. |
| entity-effect wiring | `test/server/AtmospherePlayerEventTest.java`, `AtmosphereOxygenSmokeTest.java` |
| suit fluid/drain | `test/client/ItemSpaceArmorUseFluidE2ETest.java`, `ItemSpaceChestSubInventoryDrainE2ETest.java`, `GasChargePadFillsPressureTankE2ETest.java`, `OxygenSuitClientStateE2ETest.java` |

## Open questions

- Does any live caller depend on `ItemSpaceChest.setAirRemaining` actually storing air? It is a
  no-op stub; the `/stellurgytest` harness calls it.
- Is `enableNausea`'s class-load capture reached before or after config parse at real launch?
  Determines whether the config flag has any effect.

## The vent supplies GAS, not a label

`TileOxygenVent.replenishOxygen` puts the oxygen the vent has just paid for into the zone's
`AirState`, at the one exchange rate the rest of life support uses and up to the same safe band the
separator obeys. Without it the machine would drain its tank, publish `PRESSURIZEDAIR` and leave
the composition untouched — so a question asked of the GAS rather than of the name
would answer "unbreathable", inside a sealed, powered, fuelled room.

The same entry's other half is `TileOxygenVent.breached`. Venting a zone's air must not fire merely
because the vent is not `isSealed && hasFluid`, which is true on the first tick after every load (the seal is
deliberately dropped so it gets re-checked), while the machine is switched off, and during a brownout.
None of those is a hole in the hull. The flag is set only where the room is actually gone — a seal
that HELD and then found its zone empty, or a seal check that ran and failed — and is deliberately not
persisted, because after a load the check answers for itself within a hundred ticks.

**A zone its owner DROPS is not a zone that found itself empty**. The drop on a
brownout or a switch-off empties the zone's graph, and for a tick or more that emptiness looked exactly
like "a seal that held and then found its zone empty": `SealedZone#tick` set `breached`, and since only a
seal check clears it and no check runs while the owner cannot hold the zone, a browned-out room vented at
the breach rate until power came back — measured, 1 atm to 0.69 in three seconds with its CO2 gone.
`SealedZone#drop` now clears `everSealed` with the zone it empties [V]; the air waits in the vent and the
next seal check, once the owner can hold the zone again, answers for a hull that opened meanwhile. So a
hole opened DURING a brownout vents only after power returns and that check fails — nothing measures a
hull while its owner cannot hold the zone. Pinned by `LifeSupportZoneTest#aRoomWhoseVentBrownsOutKeepsItsAir`,
both halves: the air is kept while browned out, and is the room's again when the seal is retaken. [T]
