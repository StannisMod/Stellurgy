---
id: ship-archetypes
owns: [ship/archetype/, api/event/CraftArchetypeRegisterEvent.java]
entrypoints: [CraftArchetype#read, CraftArchetypes#load, CraftArchetypes#register, CraftArchetypes#assemble, CraftConstruction#build, CraftPopulation#advance, CraftPopulation#readFromNBT, CraftLairRule#sites, CraftLairData#tick]
depends-on: [ship-decisions, ship-drivers, rocket-assembly, libvulpes, integration-vs, universe, space/00-overview]
depended-by: []
contracts: [C1, C4, C9, C25]
confidence: low
---

## Purpose and boundary

External craft descriptions supply generated structure, heterogeneous role/mount counts and the
same typed decision doctrine used by physical pilots and cores. A description is data, without
an allegiance, an owner or an executable target query. Construction uses ordinary blocks and
the shared physical assembly operation. Logical lair stock has a separate world-owned store;
parsing and construction do not themselves supply a reason for arrival.

## Format contracts

- **INV-CRAFT-01** [T][SYS] A JSON description supplies its namespaced id, generator shape and
  dimensions, explicit shell thickness/state, physical driver kind, counted role/mount entries
  and complete decision doctrine. Rung order, predicate quantities, contact tolerance, part
  thresholds and command parameters are preserved by typed construction. Unknown fields,
  malformed quantities or an unrepresentable program are refused rather than replaced by a
  default archetype or policy. REGIONS: `valid description`, `missing field`, `unknown field`,
  `invalid quantity`, `invalid program`.
  FOR: the maintainer's 2026-10-20 external JSON/registry and generated-structure rulings, and
  the 2026-09-04 same-vocabulary/snapshot-only decision rulings.
  Parser: `CraftArchetype#read`. Pinned by
  `CraftArchetypeTest#countedEquipmentAndOrderedDoctrineComeFromTheExternalDescription` and
  `CraftArchetypeTest#invalidInputsNeverTurnIntoAReplacementCraftOrPolicy`, with logical-cell rejection by
  `CraftArchetypeTest#malformedCellNamesDoNotEraseTheAuthoredReferenceFrame`. An explicit null route cell is an
  unframed physical-world region; a malformed non-null name is refused, never changed into null.
- **INV-CRAFT-02** [T][SYS] External JSON files and code registrations share one server-lifetime
  registry. Duplicate ids are refused. Loading a directory is atomic: malformed or duplicate
  descriptions install none of that directory's batch and leave earlier code registrations
  intact. A missing id remains absent; it never resolves to a substitute craft. REGIONS:
  `external file`, `code registration`, `duplicate id`, `malformed batch`, `missing id`.
  FOR: the maintainer's 2026-10-20 JSON-file/registry ruling and external-archetype extensibility
  requirement. Registry: `CraftArchetypes.java:23`. Pinned by
  `CraftArchetypeTest#codeAndAnExternalUtf8FileUseOneRegistryWithoutMissingIdFallbacks` and
  `CraftArchetypeTest#aBadLaterFileCannotPartiallyInstallTheDirectory`.

The server posts provisional `CraftArchetypeRegisterEvent` before loading UTF-8 `*.json` files
from `config/<configFolder>/craft-archetypes/`, where `configFolder` is the installation's
existing configuration directory name. Addons register typed descriptions into the event's
registry; file and code ids have no implicit precedence. Invalid files stop loading with the
file name and cause; no stock craft is silently substituted. The registry belongs to
`ServerState` and is replaced with each server lifetime (`Stellurgy#serverAboutToStart`) `[V]`.

## Physical construction

- **INV-CRAFT-04** [V][BEH] An installed external archetype builds an ordinary named physical hull
  retaining its authored shell material, counted equipment and physical driver. Seats and cores link to that hull's actual
  flight computer; a core's native structure must be formed and, where NPCs are enabled, a crewed
  hull retains its live pilot. Ordinary server NPC admission remains in force.
  No unlisted equipment or resource is supplied. Construction refusal removes the placed blocks and
  generated bodies without releasing their configured inventory as drops. Ordinary power transfer
  and weapon operation survive the handover: the same physical equipment and finite resource load
  provide the same capability as a hand-built hull, with no construction-only energy or firing path.
  REGIONS: `crewed`, `core`, `refused construction`, `powered effector`.
  FOR: the external-content and ordinary-hardware assembly requirements, including both physical
  driver kinds. Construction: `CraftConstruction#build`; common assembly: `ShipAssembly#build`.
  The `crewed` and `core` native joints are pinned by
  `CraftConstructionGroupTest#externalDescriptionsBecomeNamedHullsWithTheirPhysicalDrivers`,
  including live-body retention. `CraftConstructionGroupTest#lateRefusalRemovesBlocksCrewAndConfiguredCargo`
  exercises `refused construction` after core formation or crew seating, with configured cargo in
  an ordinary chest and a libVulpes item hatch. The hatch reaches
  [INV-LV-01](./libvulpes.md#mech-lvp-10--hatches-and-embedded-inventories) through its ordinary
  inventory delegation before block removal. This does not cover cargo hidden inside a formed
  multiblock placeholder.
  `exteriorHardwareRetainsItsFaceAndFiniteResourceLoad` and
  `generatedAndHandBuiltGunsSpendTheirFiniteSupplyIdentically` exercise `powered effector`: explicit
  roof mounts, a finite ordinary Forge output and a four-part gun, compared with separately placed
  hand-built hardware in a real weightless space cell. This is not flight/propulsion acceptance or
  the player's path through the assembler UI.

Physical block inspection uses `VSIntegration#visitShipBlocks`: the named hull's registered
block positions, rather than a scan of its reserved shipyard claim. Unoccupied claimed chunks are
not a part of the hull and are not loaded by this inspection. An unavailable survey reports false;
a successful empty survey describes a blockless remnant `[V]` (`VSBridge#visitShipBlocks`).

Operators can preview installed pack content with
`/stellurgy craft assemble <archetype> <dimension> <x> <y> <z>`. The destination world must already be
loaded and the complete footprint must be empty. This calls the same registry construction API an
addon uses; its reply reports queueing, while the ordinary ship-named lifecycle edge reports actual
appearance (`CraftCommand#execute`) `[V]`. This command neither creates a population nor supplies a
reason for an autonomous sortie.

Minimal pack descriptions are provided for an [idle core-driven hull](../../examples/craft-archetypes/idle-core.json)
and an [idle crewed hull](../../examples/craft-archetypes/idle-crew.json). Copy a file into
`config/advRocketry/craft-archetypes/` before server startup, then use its exact namespaced id in the
operator command. These examples describe physical construction with a computer and a driver.
Propulsion, a power network, stored energy, weapons, ammunition and crew equipment are further
ordinary hardware/resources to declare for the intended operation. In particular, a core requires
its ordinary operating energy and a crew body requires the equipment its environment demands.

- **INV-CRAFT-03** [T][SYS] The reusable box generator preserves each supplied module's complete
  relative footprint without overlapping another module, including cells reserved as air. Interior
  footprints stay wholly inside the shell and are packed in authored order, from the bottom layer.
  An exterior mount places its controller on its named hull face and may replace shell cells, while
  preserving every earlier module. A load which cannot fit is refused instead of dropping equipment.
  An empty load produces the described shell. REGIONS: `empty load`, `interior fit`, `full interior`,
  `insufficient interior`, `six hull faces`, `air reservation`.
  FOR: the maintainer's 2026-10-20 generated hull/size and counted role/mount ruling, requiring
  addon generators to assemble the same ordinary hardware as a player.
  Generator: `CraftConstruction#boxGenerator`, `CraftConstruction#box`. Pinned by
  `CraftArchetypeJointsTest#interiorPackingPreservesTheWholeLoadOrRefusesIt`,
  `CraftArchetypeJointsTest#exteriorModulesKeepTheirControllerOnEachNamedFace` and
  `CraftArchetypeJointsTest#reservedAirCannotBeOccupiedByLaterEquipment`.

The registry's `assemble(world, origin, id)` resolves the exact definition and queues a physical
craft through `ShipAssembly.build`; appearance is still the ordinary ship lifecycle's `ShipNamed`
edge, not the return from queueing. Addons may register generator and mount implementations
through the same server registry. The built-in box generator lays out an explicit-thickness shell
and counted modules, requiring connected physical blocks before touching the world. Interior
mounts pack in declared order, bottom layer first. Surface mounts use the block's facing and
replace shell cells on that hull face, permitting an ordinary exterior effector. `[V]`
(`CraftConstruction#build`, `#box`).
Generator inputs retain each module's original part specification, including its role and mount
class, so addon layout rules can use those declared roles without guessing them from block types.
`boxGenerator()` exposes the ordinary generator through the same `Generator` interface. Addon
generators can compose it with their own layouts or transformed `Equipment` geometry without
reimplementing packing or accessing world mutation.

`stellurgy:block` and `stellurgy:surface` mount single blocks; `stellurgy:multiblock` and
`stellurgy:surface_multiblock` use the actual controller's native structure requirements.
The six single-block mounts `stellurgy:surface_down`, `surface_up`, `surface_north`, `surface_south`,
`surface_west` and `surface_east` name the attachment face explicitly (each uses the `stellurgy:`
namespace). They accept blocks without a `facing` property, such as a rotating turret, and preserve
the block's own state independently of its hull attachment. `stellurgy:surface` continues to use
the supplied state's facing (`CraftConstruction#blockOnFace`) `[V]`.
Entries with mount class `stellurgy:material` are counted construction supply, consumed in
declared order against those requirements. No second multiblock geometry or palette is authored
in the generator, and unused or insufficient declared supply refuses construction. Registry
block ids/properties resolve only during construction. The same ordinary formation method
validates the resulting blocks. `[V]` (`CraftConstruction#multiblock`, `Materials#take`,
`TileMultiBlock#constructionRequirements`).

Part `tileNbt` is ordinary SNBT merged into a fresh tile's own saved shape, with identity,
position and driver-state keys refused. A `CREWED` definition additionally supplies `crewNbt`
for equipment/attributes. The real persistent creature uses the ordinary pilot-seat mount;
CORE installs the typed doctrine on its one formed physical core. No free power, ammunition,
vacuum immunity or substitute body is supplied. All target positions must be empty before
construction; a failed construction removes the blocks it placed. `[V]`
(`CraftConstruction#configureTile`, `#configuration`, `#build`). Native construction/arrival
acceptance is not implied by format tests.

## Logical population

- **INV-CRAFT-05** [T][SYS] An idle lair holds counted archetypes, not physical ships or loaded
  worlds. For every archetype, fresh stock + folded survivors + active sorties + losses awaiting
  refill equals its declared population. Reserving a sortie removes available stock, never creates
  a loss; no second departure may consume it. Cancelling an unbuilt departure restores that same
  stock. An untouched return folds once, preserving its caller-supplied physical/resource/history
  state; a lost or touched sortie leaves the population once and becomes eligible for replacement.
  Each departure has a new identity, including a folded survivor's next departure: late completion
  of an earlier sortie cannot consume the current one. Unknown or already completed sortie identities
  are refused. A fresh sortie has no survivor state;
  reserving a folded survivor returns its saved state, never full archetype resources.
  A physical association names the exact durable ship UUID and progresses from unbound to queued
  to named. Another ship or an earlier sortie cannot complete that handoff. A UUID belongs to at
  most one active/folded sortie, a resumed survivor retains it, and a named ship cannot be cancelled
  as an unbuilt departure. A queued ship cannot fold before its actual appearance. Saving preserves
  this association and phase; a malformed or duplicated physical identity refuses the save.
  Refill replaces one loss per configured number of server ticks, in loss order. Partial elapsed
  time survives calls and saves. Full populations bank no time; disabled populations and a zero
  refill period accrue nothing. Disabled populations cannot launch new sorties. Changing the refill
  period starts a new interval; disabling alone preserves already earned partial time but adds no
  disabled time. Time is monotonic, and counters cannot wrap. Persistence preserves the population
  partition, identities, order, survivor payload and partial interval; malformed or contradictory
  saves are refused rather than becoming a fresh population.
  REGIONS: `fresh and active`, `folded survivor`, `cancelled departure`, `partial interval`,
  `full interval`, `no banked time`, `disabled`, `zero refill`, `save continuation`, `invalid save`,
  `physical identity`, `queued appearance`, `named cancellation`, `survivor identity`.
  FOR: the maintainer's 2026-10-20 ruling that idle population is a record, raided lairs refill
  slowly with configurable zero meaning never, and only untouched sortie craft fold back.
  Law and codec: `CraftPopulation#advance`, `#reserveFresh`, `#foldUntouched`, `#readFromNBT`.
  Pinned by `CraftArchetypeTest#populationReservationsNeverDuplicateOrEraseStock`,
  `CraftArchetypeTest#populationRefillsOnlyActualLossesDuringEnabledTime` and
  `CraftArchetypeTest#populationSaveContinuesTheSameStockAndPartialInterval`.
  Physical association is pinned by `CraftArchetypeTest#physicalSortiesKeepTheirExactShipAndAppearancePhase`.
  The population-to-world codec handoff is also pinned by
  `CraftArchetypeJointsTest#savedLairHandsThePopulationItsSurvivorsAndPartialRefill`.
  This pure law does not claim world persistence, site discovery, physical realization, touch
  detection or caused-arrival wiring.

`CraftPopulation` is an instance owned by the server thread. Its constructor takes authored stock,
the current server tick, enablement and an explicit refill interval in ticks. `reserveFresh` selects
new stock by archetype; `reserveFolded` selects a saved survivor by identity. Either returns absence
when disabled; exhausted fresh stock also returns absence. A reservation is not proof of a physical
craft: the lifecycle owner cancels it if construction never happens. `foldUntouched` requires the
physical owner's complete survivor payload, and `releaseAsLoss` records destruction or the departure
of a touched craft from the lair population (`CraftPopulation#cancelDeparture`, `#foldUntouched`,
`#releaseAsLoss`) `[V]`. This component never judges touch status or assembles a hull itself.

The same-build NBT shape contains `stock` entries (`archetype`, `capacity`, `fresh`), `active` and
`folded` reservations (`serial`, `archetype`, `fresh`, and `state` for survivors), and ordered string
`losses`. `lastTick`, `refillTicks`, `partialTicks`, `nextSerial` and `enabled` retain the interval and
identity state. The reader requires typed fields, unique identities and conserved stock; no missing
field becomes a new population (`CraftPopulation#writeToNBT`, `#readFromNBT`) `[V]`.

## Lair sites and world storage

- **INV-CRAFT-06** [T][SYS] A lair site is derived from a system's actual asteroid belts, their
  stellar orbital distance and the illumination of their bound star. An explicit habitat rule
  supplies minimum stellar distance in distance units, maximum irradiance relative to Earth,
  and counted registered archetypes. No authored coordinates or faction/ownership enter it.
  Missing stellar identity, negative temperature/radius or nonfinite radius cannot qualify as a
  dark site. Explicitly known zero temperature or optical radius is valid zero-emission data,
  including a non-emitting companion; the system's total illumination still decides eligibility.
  A zero emission value never supplies a missing stellar binding. Site addresses
  retain the body's named frame and offset. A seeded density draw accepts each eligible belt
  independently; zero accepts none, one accepts all. The same system/seed/rule repeats exactly;
  changing world data can change the answer. Malformed rules and unknown archetypes are refused.
  REGIONS: `covered dark belt`, `wrong body`, `too near`, `too bright`, `unknown star`,
  `companion illumination`, `known dark star`, `zero density`, `full density`, `seeded density`, `invalid rule`.
  FOR: the maintainer's 2026-10-20 ruling that lairs are found by stellar distance/illumination
  and asteroid cover, with population expressed as data and configurable density.
  Predicate and selection: `CraftLairRule#accepts`, `#sites`, `#read`. Pinned by
  `CraftArchetypeTest#lairHabitatsUseActualBeltAndStellarData`,
  `CraftArchetypeTest#knownZeroEmissionDoesNotEraseAValidLairHabitat`,
  `CraftArchetypeTest#lairDensityUsesCanonicalSeededBeltDraws` and
  `CraftArchetypeTest#malformedLairStockCannotChooseAReplacementCraft`.
  The live selector-to-store seam at full density is pinned by
  `CraftLairPersistenceTest#generatedLairsUseNoExtraSlotAndSurviveARealRestartWithTheirLosses`.

- **INV-CRAFT-07** [T][SYS] The overworld owns lair records. Looking up an already discovered
  address never replaces its population, losses or survivors. Idle discovery allocates no space
  slot or physical ship. Saving and loading preserve each complete named address and the
  population partition; malformed or duplicate entries refuse the whole candidate load. Existing
  saved data which vanilla cannot decode must refuse access/startup, never become an
  empty replacement population after vanilla catches the original decoding exception. Existing
  records without configured stock are retained but disabled rather than silently replenished.
  Physical UUIDs cannot alias sorties in different lairs. A naming edge changes only its associated
  queued sortie; a terminal destruction consumes only its associated active sortie, once. Ordinary
  unrelated ships, unloads and departures do not consume lair stock. Physical association and phase
  survive the enclosing world codec, and conflicting physical identities refuse its whole load.
  REGIONS: `new site`, `repeat discovery`, `saved survivors and losses`, `zoned address`,
  `invalid record`, `unread disk`, `disabled stock`, `physical handoff`, `physical alias`.
  FOR: the maintainer's 2026-10-20 ruling that idle population is a persistent record, pins no
  cell, and distinguishes untouched returning craft from ordinary touched ships.
  Store/codec: `CraftLairData#discover`, `#readFromNBT`, `#writeToNBT`. Pinned by
  `CraftArchetypeTest#lairRecordsPreserveRaidStateAndRefusePartialReloads` and
  `CraftArchetypeJointsTest#savedLairHandsThePopulationItsSurvivorsAndPartialRefill`.
  The physical association handoff is pinned by
  `CraftArchetypeJointsTest#worldLairsRoutePhysicalEdgesOnlyToTheirAssociatedSortie`.
  The real overworld-save/restart and idle slot seam is pinned by
  `CraftLairPersistenceTest#generatedLairsUseNoExtraSlotAndSurviveARealRestartWithTheirLosses`.

The server loads `config/advRocketry/craft-lairs.json` after loading the craft registry. Its three
required fields are `minimumStellarDistanceUnits`, `maximumStellarIrradianceEarths` and `population`
(an object mapping registered archetype ids to positive counts). A missing file announces inactive
generation and retains saved stock disabled. An invalid file refuses startup; no registered craft
is selected as a substitute (`Stellurgy#serverStarted`, `CraftLairData#loadRule`) `[V]`.
An [example stock rule](../../examples/craft-lairs.json) uses the accompanying idle craft examples.

On the server's space tick, already bound cells identify systems to survey through
`UniverseRegistry#anchorForCell`, `#systemBodiesAt` and `#starAt`. Each system is surveyed once while
one of its cells remains bound; a density change invalidates that bounded cache. No survey materializes
a new cell. Eligible belt addresses come directly from
`SystemBody#addressAt`; the density draw is the canonical `CellHash#ofBody` with field salt
`0x4C414952`, in the universe catalogue's body order (`CraftLairRule#sites`) `[V]`.
The overworld's `stellurgy_craft_lairs` saved data stores a `lairs` list of canonical `galacticCoord`
and `population` compounds. Discovery never replaces an existing population. The load builds a
complete candidate before publication; an unread object returned after vanilla MapStorage catches
a decoding error is refused rather than accepted as empty (`CraftLairData#get`, `#readFromNBT`) `[V]`.

`craftLairDensity` is tunable in [C4](../30-contracts/C4-config-surface.md): zero stops discovery,
refill and new reservations. `craftLairRefillTicks` is an explicit server-tick interval, with zero
meaning no replacement. Rule removal or a stock id no longer configured disables the affected
record without deleting it (`CraftLairData#tick`) `[V]`. These records do not yet realize nearby
physical craft or decide a sortie; world wiring and actual disk-reload acceptance are distinct from
the fast rule/codec tests.

## Implementation boundary

Parsing is independent of block registration and world realization. It does not claim that a
named block exists, that a layout fits, that a multiblock is formed, or that a population has
been generated. Those are separate construction and population checks, not parser fallbacks.
