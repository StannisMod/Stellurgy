---
id: ship-archetypes
owns: [ship/archetype/, api/event/CraftArchetypeRegisterEvent.java]
entrypoints: [CraftArchetype#read, CraftArchetypes#load, CraftArchetypes#register, CraftArchetypes#assemble, CraftConstruction#build]
depends-on: [ship-decisions, ship-drivers, rocket-assembly, libvulpes, integration-vs]
depended-by: []
contracts: [C1, C4, C9, C25]
confidence: low
---

## Purpose and boundary

External craft descriptions supply generated structure, heterogeneous role/mount counts and the
same typed decision doctrine used by physical pilots and cores. A description is data, without
an allegiance, an owner or an executable target query. Construction uses ordinary blocks and
the shared physical assembly operation. Population generation and arrival are outside the
parser/construction implementation described here.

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
  an ordinary chest. It does not cover cargo hidden inside a formed multiblock placeholder.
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

## Implementation boundary

Parsing is independent of block registration and world realization. It does not claim that a
named block exists, that a layout fits, that a multiblock is formed, or that a population has
been generated. Those are separate construction and population checks, not parser fallbacks.
