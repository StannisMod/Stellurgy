---
id: stellurgytest-probe-catalog
owns: [command/test/]
entrypoints: [TestProbeCommand#execute, TestProbeCommandRegistration#registerIfTestMode]
depends-on: [rocket-entity, rocket-assembly, dimension-planets, space-stations, satellite, atmosphere-oxygen, multiblock-machines, infrastructure-tiles, world-gen, wirelessdata, mission, event-handlers, api-public, util-core, network-wire]
depended-by: [test-suite-map]
contracts: [C1, C2, C3, C4, C37]
confidence: high
---

## Purpose

`craft-lair-reading [cell key]` is a READ of the live overworld's logical lairs: complete position
components, fresh/missing counts, active reservations and folded survivor SNBT, plus loaded-cell and
physical ledger counts. With a query cell, `fileCandidates` is the production selector's output for
the current external stock file and universe; it is explicitly independent of whether startup
installed that file into the live store (`CraftLairReading#read`) `[V]`.
`craft-lair-find <territory radius>` is a READ fixture finder over the universe's coarse territories:
it selects input by that same external habitat, reports `found` explicitly and loads no cell world.
Finding a landable world is not sufficient evidence that its system has a qualifying belt.
`craft-lair-fixture <cell> <local x y z> <archetype> <survivor SNBT>` is ARRANGE: consume two fresh
logical members to prepare one loss and one folded survivor for a subsequent save/restart. It
does not build or damage a physical craft and is not an act of a persistence test. The test-only
`craft-lair-queue-fixture <cell> <archetype> <x y z>` is ARRANGE: create one explicit logical fixture
record in that already bound cell, reserve one member, queue an actual registered archetype through
ordinary construction and bind its returned UUID in the same game-thread command. It stages the
input to lifecycle routing; it supplies no synthetic naming/destruction event, automatic proximity
trigger, decision-caused arrival or cell-claim handoff (`CraftLairReading#arrangeQueuedStock`) `[V]`.
`craft-lair-reading` additionally exposes active serial/phase/optional UUID directly from live
population objects in `activeShips`, independently of the NBT writer (`CraftLairReading#read`) `[V]`.

`craft_lair_tick` observation signals the completion of the actual server END callback for loaded
input cells; emission never depends on whether a lair was produced. These instruments are used by
`CraftLairPersistenceTest#generatedLairsUseNoExtraSlotAndSurviveARealRestartWithTheirLosses` `[T]`.

`craft-reading <dimension> <ship UUID>` is a READ of one named hull: actual block counts, driver
tile formation and computer links, and live crew mounted on its seats, returned in one observation.
Its equipment rows include all physical tiles; FE buffers and ordinary turret specification/shot
counts are read in the same snapshot, so a source's remaining reserve can be compared with the gun's.
It neither builds nor repairs a craft (`CraftReading#read`).
`surveyAvailable` distinguishes a complete physical survey from an unavailable one, which carries
an explicit error. Successful block counts are sparse: an omitted registry id has count zero.
An unloaded registered block makes the entire hull survey unavailable; this read never loads the
named hull's chunks to turn an unavailable observation into an apparently successful one.
`craft-site-reading <dimension> <min x y z> <max x y z>` reads an inclusive construction box:
standing non-air blocks, direct inventory item count, and entities within a one-block halo, each with its actual removed state.
It refuses an unloaded block rather than loading terrain and reporting apparent emptiness
(`CraftReading#site`). This observes rollback in place; it never clears the site.
The test-source `MixinCraftConstructionEvents` records that same declared-box survey at the real preflight
after formation/seating, so an empty site after refusal can be compared with its populated premise.
It records once per construction reaching admission, under `craft_construction_preflight`.
If a generator's declared box cannot be surveyed, the event reports an unavailable survey and its
error; observation does not refuse or change the construction decision.
`craft-built <dimension> <min x y z> <max x y z>` is an ARRANGE instrument: queue an already hand-built
inclusive region through ordinary `ShipAssembly.build`. It returns the queued identity, while actual
appearance is still the ordinary lifecycle event. It is for arranging an operating-hardware comparison;
it does not substitute for a player's assembly act in a test of assembly itself.
It first forms the region's native multiblock controllers; an incomplete controller refuses arrangement.
`/stellurgytest` is a **test-only** server command tree: a flat verb dispatcher that gives scenario tests in
`src/test/` deterministic, side-effect-controlled observability into (and manipulation of) server-side Stellurgy
state. It is not gameplay — it is a **contract surface**. Each verb reads or drives one subsystem and prints
a single-line JSON blob that `TestClient.read/arrange/act(...)` captures via the reusable framework's "say marker"
protocol. Registered only when the JVM carries `-Dstellurgy.tests=true`, `-Dforge.test.server=true` or
`-Dforge.test.client=true`; in normal play the command is never installed — its classes ship in the jar,
its registration is what is gated (`TestProbeCommandRegistration#isTestMode`).

## Responsibility boundary

`assembler build-attempt <dim> <x> <y> <z>` is a TRIGGER of the tile's native
`assembleRocket` callback. It neither discovers nor writes pad bounds, so a test can exercise
the callback's refusal after an actual command has invalidated the cached pad.
The rocket fixture's bipropellant tank arrangements are defined by
`FixtureVerbs#handleFixture`; the propellant and oxidizer rows can be omitted independently.
Their actual capacities are read through `assembler state`, not inferred from variant names.
`fixture multiblock biome-scanner <dim> <x> <y> <z>` (ARRANGE) builds the registered scanner's
own declared structure through `FixtureVerbs#handleFixtureGenericFromStructure`.

Native surface-generation fixtures are authored before their world loads:
`worldgen create-terrain-dim allocate <templateDim> NATIVE` (ARRANGE) chooses an unused representable
planet id and returns it; `worldgen configure-surface <dim> key=value...` (ARRANGE) changes only the
named inputs and refuses an already loaded or non-native-surface world. Its accepted keys are owned
by `CelestialVerbs#handleWorldgen`, not duplicated here. `worldgen load-chunk <dim> <chunkX> <chunkZ>`
(ACT) enters through the loaded world's vanilla chunk provider. Observation mixins separately record
actual generator invocations, crater passes, geode biome decisions and before/after geode-stage block
changes. A cached or disk-loaded chunk produces no native-generation completion; the action reply's
`generatedBefore` is fixture evidence, not a regeneration verdict. These instruments neither select
crater tiers nor answer the biome guard on behalf of production.

`worldgen load-and-hold-world <dim>` (ACT) activates a registered dimension through
Forge and explicitly holds it loaded until fixture cleanup. The reply reports the
runtime provider class obtained from the resulting world; the probe supplies no
provider or replacement instance. Crater material observations record actual native
primer writes separately from selected materials, so a choice never written cannot
prove an ore inlay. Geode observations expose raw before/after block histograms and
report a native generation exception before rethrowing it unchanged.

`dim catalogue` (READ) captures every registered body in one server-thread reply,
including metadata and gas giants that have no Forge world. Names, ids, native
flags, giant flags and parents are raw property inputs; this is not a filtered
list of loaded dimensions. `dim biome-lists <dim>` (READ) refuses an unregistered id and reports the live
property object's actual palette names, weights and null-entry count, without
loading a world. `dim saved-biome-loads` (READ) requires the harness observation
on the server-owned dimension manager. It reports raw property palettes returned
by the last native `loadDimensions` call at startup. These are separate subjects:
the saved catalogue determines live palettes, while the binary galaxy file is
first read into temporary properties. A live palette cannot prove that binary
reader skipped an unavailable biome. The startup observation retains its results
on that manager because this load precedes command/event-log registration.

`worldgen saving <dim> <true|false>` (ARRANGE) explicitly controls the fixture world's native saving
flag. `worldgen forget-unsaved-chunk <dim> <chunkX> <chunkZ>` (ARRANGE) discards only a loaded memory
chunk after refusing saved region data, player presence or a forced target chunk. It requires saving
disabled and never deletes a region file. The next native load must actually invoke its generator:
an independent completion observation prevents dormant-cache or disk reads from proving regeneration.
For explicitly unsaved worlds that observation includes all surface columns, with null for an absent
top rather than a substituted air block. `terraforming heavy-column <dim> <x> <z>` (ACT) enters
`BiomeHandler.terraform` in the explicitly named heavy mode using the actual helper's biome provider;
the helper itself requests its native primer. It does not invoke a generator in the probe.

Surface fixtures may author nitrogen, oxygen and carbon-dioxide quantities through the world's
native atmosphere-authoring API. All three must be stated together and cannot accompany a separate
density input: an inherited total pressure cannot establish that the air is breathable. Primer
completion exposes the actual construction gates so a disabled feature cannot impersonate a
successful terraforming exclusion.

Drill teardown observations retain the actual pre-call ticket identity through the callback and
read Forge's allocation registry afterwards; an empty forced-chunk set alone cannot establish that
the ticket quota was released. Reflection failure is reported explicitly rather than as absence.
Power-port pointer observations in `PowerPointerProbe` inspect the raw cache without resolving it:
resolution is a separate trigger, so reading a lazy pointer cannot satisfy the behavior under test.
The typed verb authority remains `ProbeVerbKind`; helpers arrange through the real port and pointer
APIs, while persistence tests use actual chunk unload/reload rather than editing NBT into a tile.

Natural drill-disposal mechanics use the world's actual block removal, chunk-provider unload or
Forge dimension-unload route. Chunk removal is followed by the world's real entity-update phase:
`Chunk.onUnload` queues tile removal, while `World.updateEntities` dispatches the tile callbacks.
Only the probe's own source-world fixture holds are released; the observed drill ticket belongs
to the orbited world and remains an independent verdict. Explicit strategy operations exercise
real terraforming work while a below-operation RF supply prevents automatic controller operations;
these are ticket-lifetime tests, not coverage of the controller's energy gate or the client wire path.

For partial cargo and standalone-repair arrangements, the typed verbs expose actual inventories:
`rocket storage-item-remove <rocketId> <item> <count>` (ARRANGE) removes up to the requested count
through the cargo inventories and reports `removed`; guidance and satellite hatches are excluded.
`infra service-repair-fill <dim> <x> <y> <z> <slot> <item> <count> <meta>` (ARRANGE) fills one repair
material slot, refusing stacks beyond its actual capacity. `infra service-repair-info <dim> <x> <y>
<z> <rocketId|none>` (READ) reports actual `slots`, redstone `powered`, and the explicitly named craft's
worn `parts` by storage position and stage; `none` explicitly requests no craft inspection.
`infra service-start-link <dim> <x> <y> <z>` (TRIGGER) invokes the station's real linker-start callback
with the headless player already ensured in that world, releasing its previous rocket and queue.
These verbs neither perform nor predict the transfer or material-consumption decision.

`infra monitor-owner-info <dim> <x> <y> <z>` reads the actual assembler association, linked rocket,
claim identity, claim expiry and world tick; unavailable fields are errors. `monitor-owner-master`
takes an additional `<mx> <my> <mz>` (ARRANGE), requiring a live rocket assembler, and
`monitor-owner-claim` takes `<rocketId>` (ARRANGE) through `markRocketFromAssembler`.
`monitor-owner-link` takes `<rocketId>` (TRIGGER) through the actual `linkRocket` callback, reporting
its acceptance and resulting ownership in one reply; `monitor-owner-unlink` (TRIGGER) calls the
actual unlink callback. These callback probes do not claim the player's complete linker workflow.

`rocket receive-flight-mode <rocketId> <CLASSIC_LAUNCH|FREE_FLIGHT>` (TRIGGER) supplies the connected
headless sender and named mode to the existing `EntityRocket.useNetworkData` entry. The entity's
passenger policy decides; this mechanics entry does not exercise PacketEntity's separate visibility
gate or byte decoding. `rocket legacy-rcs-input <rocketId> <true|false>` (ARRANGE) supplies only the
named `rcs_mode` save input through the native entity writer/loader before the scenario's act. It
neither exercises `toggleRCS` nor claims a world-restart persistence check.

`machine chemical-recipe-state` (READ) reports the chemical reactor's current recipe multiset:
ingredient alternatives, declared item outputs with their chances, fluids, time and power.
It reads declared chance outputs rather than sampling `getOutput`; an unsupported recipe type is
an explicit error. `machine chemical-special-reload` (TRIGGER) invokes `reloadRecipesSpecial`.

`infra elevator-link <dim> <x> <y> <z> <otherDim> <ox> <oy> <oz>` (TRIGGER) supplies an explicitly
programmed linker to the actual completion callback; it requires the connected headless player
already in the source world. `elevator-summon <dim> <x> <y> <z>` (TRIGGER) invokes the actual summon.
`elevator-line-info` takes both endpoint addresses (READ) and reports live capsules whose stored
source is either named endpoint, across loaded worlds, independently of the elevator's cached capsule
or spatial search box. `elevator-orbit <stationId> <orbitalDistance>` (ARRANGE) requests that distance
through the station's public setter and reports the actual resulting value, which can remain unchanged
for an anchored station.

Owns: the `stellurgytest` verb dispatch (`getName`→`"stellurgytest"`, permission level 4), the JSON envelope helpers, the
per-command (so per-server) `RocketEventRecorder`/`FakePlayerTicker`/chunk-ticket test fixtures, and the in-world structure
builders (`fixture …`). Does NOT own: any gameplay NBT key, packet, registry name, or config flag — every verb
**reads or drives state owned by another subsystem** (rocket-entity, satellite, atmosphere, …). It writes no
persistent state of its own; the NBT keys it touches (§State) are asserted through the owning class, not owned.

## Environment arrangement and reads

`block set-spawner-at-point <dim> <blockX> <blockY> <blockZ> <mob-id> <spawnX> <spawnY> <spawnZ>`
arranges a vanilla spawner with an explicit candidate point; normal spawner ticks perform spawning.
`entity remove <dim> <idOrUuid>` removes only the named entity, addressed by its current id or by the UUID that survives a chunk reload, and reports whether it was found; `found` is measured by a pass over the loaded entity list — the same pass a crew-mass read makes — not the world's uuid index.
`vs drop-living` accepts explicit `ai` / `no-ai`; omission preserves its no-AI arrangement.
Its reply reports `ok`, `found`, `dead`, `entityId`, not a separate spawn verdict.
`block biome-at` includes positional `biomeTemperature` in Minecraft biome units; `block light-at`
includes `brightness`. `block set-biome-and-sync` is the explicit client-delivery form of `set-biome`:
it sends each changed chunk once to its watchers and reports `chunksSent`. `weather set … now`
sets both server interpolation strengths and sends the ordinary weather states to that dimension's
players, so subsequent weather delivery is observable. These are arrangements, not environment verdicts.

## Named body frames

`vs to-ship <dim> id <shipId> <worldX> <worldY> <worldZ>` is a READ that converts one world point
through one transform of the named craft, returning `subX/subY/subZ` in blocks. It does not find a
craft by proximity. Missing world/craft and malformed or nonfinite coordinates return an explicit
failure, never a stand-in point. Use this when a saved body sample must be compared to a deck;
several `to-world` calls for an origin and three axes would mix independent pose reads.

For a server player, `vs deck-capture` also reports `clientOwnerKnown` and
`clientDeckOwnerShipId`: whether movement has published a declaration and which deck it named.
Known with a null deck means accepted WORLD; unknown is not that declaration. These are read with
the current episode and eligibility gates, so a missing report can be distinguished from refused
admission. A positive first-contact candidate alone does not say a deck actually holds the body.

`vs player-ship-data <dim> <entityId> <shipId> [otherShipId ...]` reads one body's state and its
coordinates in the explicitly named frames in one server-thread snapshot. With several ids, the
additional fields are `shipResolved:<id>` and `bodyShipFrameX/Y/Z:<id>`. An unresolved frame reports
false and omits coordinates. The original first-frame fields remain available. This reader does
not discover crafts or choose an owner.

## Declared holds

`player send-restore-seed <shipId> <subX> <subY> <subZ> [intentSequence]` is a TRIGGER: it sends the ordinary
server-to-client `PacketDeckCapture` through the real packet handler, with restore explicitly true.
It neither installs a server declared hold nor decides the client's pending-seed outcome. Client
lifecycle scenarios use it to deliver a request for an actual assembled craft before the client has
loaded that craft, then observe the client's own wait and terminal decisions.
Without the optional sequence it allocates a new request on the current server body and reports
`intent`; passing that value explicitly delivers another copy of the same request.

`player pin-in-place` arranges the unresolved declared hold used at a crossing departure; it reports
`ok` and `held` without resolving a craft. `player deck-hold` is a read of the server player's live
declared intent (`held`, nullable `heldFor`), teleport count, live/dead state (`alive`), dimension
(`dim`), mount (`ridingEntityId`, -1 when absent) and position in one snapshot. These
complement the arrival's resolved `player hold-on-deck` arrangement.

`player resolved-hold-then-teleport <shipId> <subX> <subY> <subZ> <worldX> <worldY> <worldZ>` is an
ARRANGE for the interval before the first pin. It requires the named ship to resolve, installs the
ordinary arrival hold, then performs a real server connection teleport before returning control to
the next player tick. It reports the live map slot and teleport counts before/after that write;
it does not run the hold's tick, choose its outcome or send its capture seed. Two separate bridge
requests cannot guarantee that no player tick occurred between these two independent operations.

## Shared pattern (read once, applies to every row)

The `driver` family instruments physical crew and AI-core hosts:

| subcommand | role and scope |
|---|---|
| `core dim x y z` | READ: formation, eligibility, energy, linked computer and non-minting hull identity |
| `crew dim entityId`, `crew-uuid dim uuid` | READ: exact body, equipment, mount and linked hull |
| `remember-core dim x y z handle`, `forget handle` | ARRANGE: retain/release a core reference in command-instance fixture state |
| `remembered handle` | READ: retained instance flags and eligibility; this getter does not perform an order |
| `drain dim x y z amount` | ARRANGE: extract core FE through its public capability |
| `allow-npcs boolean` | ARRANGE: change native spawn-npcs, returning its previous value for restoration |
| `health-and-fire dim entityId hp seconds`, `invulnerable dim entityId boolean` | ARRANGE: survival/transport inputs on an exact crew body |
| `name-computer dim x y z` | ARRANGE: name the fixture's AFC before the actual native build |
| `retain-orbit-order dim x y z handle planetDim` | ARRANGE, mechanics-only fixture mixin: capture public DriverOrders and a raw intent without submitting it |

The retained-port fixture consumes that staged request on a real player's stick-use packet, recording
`driver_retained_order` with raw instance flags and the actual admission result. It is explicitly a
mechanics addon API client, excluded from e2e/M1 children. The probe never performs that admission act.
Ordinary play and e2e children do not install the fixture's handler. `forget` clears both fixture stores.

`sensor picture <dim> <x> <y> <z>` and `weaponconsole picture <dim> <x> <y> <z>` are READ instruments
for the installation's complete situation. They report whether it is known, its tolerance policy,
optional measured full strength, classified contact snapshots and measured own subsystem conditions.
The legacy sensor `read`/`sees` view remains local and excludes credentialed contacts; use `picture`
for remembered classifications or shared sources. `CombatVerbs.java:335,456` [V].

`sensor drain <dim> <x> <y> <z>` is an ARRANGE operation: it empties the sensor through its existing
Forge Energy capability, reporting the remaining energy. `charge` fills it; neither accepts a
requested amount. This lets a mechanics test arrange a real power loss without editing tile NBT.

1. **Flat two-level dispatch.** `execute` lower-cases `args[0]` and `switch`es to a `handle*` method
   (`TestProbeCommand.java:83`); each handler dispatches its own **sub-verb** off the *next* token via
   `"x".equalsIgnoreCase(args[0])` / `.equals(sub)` / `case "x":`. `tail(args)` drops the consumed token
   between levels. Unknown verb → `{"error":"unknown subcommand","sub":"…"}`; unknown sub-verb → a
   per-handler `{"error":"unknown … subcommand — try …"}` usage blob.
2. **JSON envelope (contract).** Output is one line via `send`→`sender.sendMessage(TextComponentString)`
   (`:9926`). Success is `{"ok":true, …}` **or** a bespoke field map built by `jsonMap` (`:9939`); failure is
   `{"error":"<msg>"[, context…]}`. Strings pass `escapeJson` (`\`,`"`,`\n`,`\r` only — not a full JSON escaper)
   (`:9978`). `jsonMap` serialises Number/Boolean raw, int[]/List as arrays, **a nested `Map` as a nested
   JSON object**, everything else as a quoted string (a nested map rendered as a quoted `HashMap` string
   would claim to be JSON while being readable only by regex). `[V]`
3. **Uncaught-exception envelope.** `execute` wraps the whole switch in `catch(RuntimeException)` →
   `{"error":"<SimpleName>: <message>"}` (`:229`) so a probe never crashes the server thread.
4. **Arg parsing.** `parseIntOr(s, default)` — dim ids default to `Integer.MIN_VALUE` (the "invalid/absent"
   sentinel, rejected downstream), coordinates default to `0`. Positional, space-separated; no flags.
5. **World / dimension resolution.** Handlers fetch `server.getWorld(dim)` and emit
   `{"error":"world not loaded","dim":n}` on null. Several verbs (`tp`, `event dim-side-effects`,
   `chunk forceload`) actively `keepDimensionLoaded`+`initDimension` to bring a dim up — a deliberate
   chunk/dim load inside a command, acceptable only because this is a test harness.
6. **Reflection for private state.** `reflectInt(obj,field)` (`:9916`) and ad-hoc `getDeclaredField` reach
   `EntityRocket.destinationDimId`, `TileDockingPort.myIdStr`, etc. (The planet handler's tick count and delayed-transition count are read through the public accessors of `ServerState.planetEvents`, not by reflection, since the former statics were removed.) These
   probes are **coupled to private field names** and silently degrade (`Integer.MIN_VALUE` / error blob) if a
   field is renamed — a refactor hazard, not a runtime bug.
7. **Round-trip probes.** The `*-roundtrip` verbs write a real object to a fresh `NBTTagCompound` / `ByteBuf`
   via the production `writeToNBT`/`writeDataToNetwork`, decode into a **peer** instance, and report the
   observed fields + which keys were written — a live oracle for the C1/C2 save-and-wire contracts.

## Key types
| type | role |
|------|------|
| `TestProbeCommand` (`CommandBase`) | the `/stellurgytest` entry: usage, permission, tab completion, the `driver` verb and the dispatch into the verb families; the verb bodies live in the per-family `*Verbs` classes beside it |
| `*Verbs` per family (`FixtureVerbs`, `MachineVerbs`, `CombatVerbs`, ...) | the verb bodies the core dispatches to - one package-private class per verb family in `command/test`, holding that family's `handle*` methods and helpers |
| `ProbeShared` | shared JSON, reflection and block helpers every family reaches through |
| `TestProbeCommandRegistration` | conditional install gate keyed on `stellurgy.tests` / `forge.test.server` |
| `TestProbeCommand.RocketEventRecorder` | event-bus listener held by the command instance (`rocketEvents`, `TestProbeCommand.java:794`) — one per server, registered at most once and unregistered when that server's overworld unloads (`ServerScopedListener`, `:556`); per-`RocketEvent` counters + last entity/dim payload pins |
| `TestProbeCommand.FakePlayerTicker` | posts one `LivingUpdateEvent`/tick for the headless fake player while budget remains |
| `MachineVerbs.HatchOverride` / `MachineVerbs.WildcardConfig` | small structs backing `hatch` fill and `weight set-regex` |

## Verb catalogue

`fixture capital <dim> <x1> <y1> <z1> <x2> <y2> <z2>` is a READ of loaded block
states only: `blocks` counts registry-name/state-metadata pairs, and `uninspected`
names the amount not loaded. It neither loads chunks nor reads inventories.
The BUILD fixtures `machine precision-assembler-passive` and
`machine rolling-machine-passive` use ordinary power inputs; they supply no
creative energy. `machine fluid-stock <dim> <x> <y> <z> <fluid> <mB>` places a
finite native reservoir and refuses a stock that does not fit. These are initial
world arrangements, not player manufacturing or unlimited fluid sources.
`rocket info` reports `wet_mass_kg`, `dry_mass_kg` and the three selected liquid
identities (`fuelFluid`, `oxidizerFluid`, `workingFluid`) beside its quantity/rate
snapshot, so carried quantity can be distinguished from material actually weighed.
The client bridge's `report_slots` includes item `meta` beside `item` and `count`;
this is metadata observed from the existing stack, not an inventory mutation.
The same bridge's `report_buttons` answers, beside the vanilla button list, the controls of a screen
built on the gext component tree — such a screen keeps its buttons and text widgets outside
`GuiScreen.buttonList`, so the vanilla half of the report alone would read as a screen with no
controls. The gext half lists tagged `GButton`s and text widgets (visible and full line lists, scroll
state), sorted deterministically because the component map under a layout is a `HashMap`; a map screen
additionally answers a `navMap` geometry snapshot, and every other screen omits the member.
`weight item <id> [count] [meta]` weighs the requested metadata (zero when
omitted), reporting it beside the count; material products can alternatively be
resolved by the typed `weight stock` reader.
One row per top-level verb. "Sub-verbs" lists the second-token dispatch; "Drives / observes" states the
subsystem and effect. All share the §Shared envelope; only notable per-verb response fields are called out.
Balance/timing numbers in bodies are `tunable`, not pinned.

| verb | sub-verbs | args (after sub) | drives / observes |
|------|-----------|------------------|-------------------|
| `registry` | summary, has, sounds, lookup, recipes, ore | — ; `has block\|item <id>` / `has tile <className>`; `sounds <namespace>`; `lookup <domain:path>`; `recipes <domain:path> <meta>`; `ore <name> [<domain:path> <meta>]` | counts of Forge BLOCKS/ITEMS/ENTITIES/BIOMES/ENCHANTMENTS/RECIPES + fluids `:236`; `has` (READ) answers `registered` for one name in the live block or item registry, or for one tile-entity class (with the `key` it is registered under, `null` when it is not); `sounds` (READ) the live SoundEvent paths of one namespace after a real mod boot; `lookup` (READ) whether one frozen name still resolves in the block and item registries and a recipe still outputs it; `recipes` (READ) how many registered recipes output ONE metadata variant of an item and the stack size the first outputs — the meta-aware craftable a tier ladder needs, because `lookup` reads a tiered family as one item (`SpaceVerbs#handleRegistry`); `ore` (READ) how many members the dictionary holds under one name, or whether one exact stack is among them — the read that guards an ore-keyed recipe's provider, the vendored `circuitBasic` included |
| `dim` | list, time, info, celestial-angle, load | `<dim>` | Stellurgy vs Forge dim id sets; day-time; `DimensionProperties` fields; forces `initDimension` `:258` |
| `planet` | info, set-temp, moon-generate-catch | `<dim> …` | `DimensionProperties` planet fields (gravity, atmosphere density, parent star, `isMoon` — whether the id is the galaxy's one Moon id — and `isNative` — whether the body is the mod's own world, the two facts the atmosphere handler's registration asks besides a surface, `orbitalDistance` and the live `orbitTheta` in radians; `starIsRegistered` — whether the star OBJECT the body holds is the one registered under its `starId`, which the id alone cannot say; `gases` — the outdoor composition by gas name; `harvestable` — the gas names a harvester here is offered, the planet's own `getHarvestableGases` answer, not one rebuilt from `gases`); `set-temp <dim> <K>` AUTHORS the average temperature that picks a body's atmosphere band, which the generator will not roll on demand. **All three resolve through the LENIENT lookup**, which answers an unregistered id with EARTH's properties — so an id naming no body silently describes, or REWRITES, the overworld. The shipped `/ar planet set <dim> <field> <value>` does not share the hole (it gates on `isDimensionCreated`) and is the right way for a test to set an ordinary planet field: **check it before adding a probe that mutates one** `:5839` |
| `weather` | get, set, clear, rain, thunder, set-marker, tick-provider | `<dim> …` | world weather state + Stellurgy `IWeatherProvider`; set rain/thunder markers `:440`. `set <dim> <mode> <ticks> now` also puts the rain and thunder strength at full (or zero) at once, where vanilla fades it a hundredth a tick and answers "raining" only past a fifth |
| `crafts` | census | — | every registered ship of every loaded world (loaded or not) and every live rocket entity: the shared test bases' check after each scenario that it left no craft behind, and nobody else's — a build check refuses a test source that sends it (`CraftCensusConfinement`). Silent about unloaded worlds and unloaded chunks |
| `rocket` | remove `<entityId>` (a scenario's disposal of its own rocket: riders removed first, then the entity marked dead on the call; when the rocket came from `satellite rocket-with`, whose chunk ticket its spawn chunk holds, the removal also re-saves the chunk the rocket stands in - a dead entity is not written to chunk NBT, so nothing of the rocket stays behind on disk - drains that save before replying, and releases the ticket), info (its `cores` lists every nuclear core aboard by STORAGE address with the `item` its slot holds, `""` when empty, the element's `burnupJ` and the core's `powerW` — in the same reply as the stats' `corePowerW` and `thrust`, so a burn-out is judged on one read; the element's burn-up is ARRANGED by the typed `arrange core-burnup <rocketId> <x> <y> <z> <joules>`), assemble (its reply names no rocket: the id of the rocket a press made is the assembler's own `rocket_born` record, `MixinRocketBirthEvents`; for a ship it names `built` and the scan's `scanReadout{twrDESIGN(+Infinite),canHoverDESIGN,totalKg,reactionKg,gravity}` — the view the assembler gates on, the craft with its fuel tanks full, C10 STAT-12), launch, launch, fuel/fill-fuel/drain-fuel, set-destination/force-dest-dim, force-orbit-reached, dismantle, explode, tick, set-state, orbit, flight, storage-inventory/-fluid/-item-fill/-fluid-fill, find-by-uuid, override-landing, toggle-rcs, set-flight-mode, free-flight-input/-tick/start-free-flight/ff-prepare-launch/set-flight-assist, event-counts/-full, event-payloads, arm/disarm/prelaunch-cancel-counts, ticksExisted/posY/motionY | `<entityId> …` | `EntityRocket` lifecycle + Free-Flight physics; reads `RocketEventRecorder` counters; `set-state k=v…` reflective mutation `:563` |
| `vs` | permaload, ship-info `id <uuid>`, to-world `id`, ship-repack `id`, teleport-ship-by-id, park/unpark-by-id, break-subspace-block `id <uuid> <x> <y> <z>`, load-ship `<dim> <uuid>`, destroy-ship `<dim> <uuid>`, fa-by-id, deck-spot `id` … (the second `vs` row lists the rest) | varies | the tier-2 ship family. **`fa-by-id <dim> <shipUuid> <bool>`** sets Flight Assist on the flight computer of the ship NAMED by that uuid and reports `afcResolved` — FA is the unmanned mode switch (on = hold, off = released and falls), so a test that drives it must address the craft by identity. **`break-subspace-block <dim> id <uuid> <subX> <subY> <subZ>`** removes the block at a craft's own subspace address — the frame `find-seat`'s `afc*` fields answer in, where a ship's blocks physically live — and refuses an address no craft or another craft claims, so a wrong coordinate cannot punch a hole in the world; it is how a test removes one block of a live craft (e.g. a flight computer whose every-tick physics re-enable must not survive a parked arrangement). **Not verbs:** the motion flight recorder is `test/trace/MotionTrace`, an instance of each side's `SideTrace`, read by the test through the harness, and ship lifecycle and mass questions are event-log records — `ship_lifecycle` (`ServerEventRecorder`, off production's own `ShipLifecycleEvent`: `ship`, `durable`, `cause`, `edge`, `dim`), `ship_mass_measured` (`MixinShipMassTriggerEvents`: `ship`, `path` event/round, `cause`) and `ship_mass_compared` (`MixinShipInertiaWriterEvents`: `ship`, `agrees`, `drift`). **`deck-spot <dim> id <vsShipId> [at <offX> <offY> <offZ>]`**: a place on the craft's deck to put something down, as the world point on a cell's floor. The survey form finds a free cell beside the pilot seat by reading blocks — ask it where they are loaded (the pad, just after assembly) — and answers it also as an offset from the craft's block-region corner; the `at` form maps such an offset through the craft as it stands now, reading no block and loading no chunk, and reports `cellLoaded` / `floorSolid`. Both forms anchor offsets on the subspace region's minimum corner rounded with `Math.round` (`VsVerbs.java:235`), so float ULP noise on the region bound cannot shift the corner by one block between two reads. `handleVs` starts at `VsVerbs#handleVs` |
| `assembler` | bill, max-y, pad-bounds, state | `<dim> <x> <y> <z>` | `TileRocketAssemblingMachine` scan bounds `:1098`. `max-y` also answers the pad-bounds rule's floors, `rocketAssemblerMinXZ` and `rocketAssemblerMinY` (`Integer.MIN_VALUE` when the field cannot be read). **`state`** (READ) reads an assembler (rocket or unmanned) off its getters, calling nothing that decides: `status` by name, `canScan` (it holds a pad box), `isScanning` (a pass is running), the stats its screen shows — `thrust`, `mass`, `drillingPower`, `seats`, `engines`, per fuel type `fuel.<TYPE>.capacity`, and the screen's Δv line, `deltaVState` by name and `deltaV` in m/s as the scan solved it — every field in every state, so a stat no scan set reads 0. **`bill`** (READ) composes the flight law's own design bill of the craft the last scan walked — the same survey and tanks-full pieces the scan itself used, over that scan's own box, no body — reading no field the screen's Δv line is drawn from, and answers `metered`, `regimes` and `totalMetersPerSecond`, so a test can hold the screen's figure and the law's answer together. `pad-bounds` CALLS `getRocketPadBounds`, so it answers what the bounds rule says now, never what the machine holds |
| `drive` | build, info, charge, arm, press, hull | `<dim> <afcX> <afcY> <afcZ> …` | hyperdrive family: `build` stands a generator+coils / capacitor+cells+sinks / emitters / dampeners beside a flight computer and LINKS each one the way the assembler does; `info` reports production's own answers (scan stats, `CapacitorCharge`, coverage, speed, ETA, the `JumpGate` verdict); `press` calls the SAME `onJumpKey` the pilot seat calls, and answers `spooling` after it, plus what the press MET on the same tick — `spoolingBefore`, and the motion slot's `stateBefore` and `legBefore` (`null` for none) — and the slot's `state` after it. `info` also carries `driveCoolantMilliK` — what the thermal refusal actually READ off the loop bolted to the generator, in thousandths of a kelvin, reported beside the verdict because `allowed:false` alone cannot tell a drive that is too hot from a drive whose coolant the ship never found, and those are opposite bugs; `0` means nothing measured it |
| `station` | create, list, info, fuel, set-dest/-anchor/-parent, add-pad/remove-pad/pads, dock/undock, set-autoland, controller-set-target | varies | `SpaceObjectManager`/`SpaceStationObject` orbital registry + docking `:2023`. `info` carries `stationDim` — the space dimension the config names, the world its `spawnX/Y/Z` are block positions in |
| `satellite` | See `SatelliteVerbs.handleSatellite` for the verb list | varies | `SatelliteBase` + `SatelliteRegistry`; biome/weather changer satellites. `queue-biome-batch <dim> <id> <x> <y> <z> <count>` (ARRANGE) repeats the real queue insertion at one position; it does not write the queue cap. `perform-action <dim> <id> <x> <y> <z>` (TRIGGER) calls the addressed biome changer's public action in the loaded world and reports its return; other satellite types are refused. `data-store <dim> <id> <amount> <DataType>` (ARRANGE) fills an owned data satellite through its `DataStorage.setData`, reporting acceptance and the stored amount. `terminal-info` reads the actual terminal buffer through `terminalData`, `terminalDataType` and `terminalEnergy`. `RocketMissionVerbs.java:51,InfraVerbs.java:51` |
| `satellite` (its parts and the dose) | life, env-dose, repair; `rocket-with`'s extra parts | `life <satId>`; `env-dose <satId> <ticksAfterEpoch>`; `repair <satId> <slot> <part\|empty>`; parts are `shield`, `range`, `data`, `battery`, `primary:<meta>`, `power:<meta>` (`range` maps to the `comparatorrange` item in `satellitePart`, `SatelliteVerbs.java:1659-1660`) | `life` (READ) is a satellite's life as kept, not brought up to date: `segments`, `segmentTicks`, `energy`, `data`, `maxData`, `builtPower`, `currentPower`, `functioning`, `weight`, `parts` [{`slot`, `item`, `meta`, `dose`, `works`}], `journal` [{`tick`, `phase`, `kind`, `count`, `slot`}], `journalDropped`, and a dosimeter's `readings` [{`tick`, `phase`, `rate` or null}], plus `differentialRecorded`, `differentialDropped`, `differentialOverrange` (retained overrange entries) and `differentialTripped` (`SatelliteVerbs.java:1698-1701`). `env-dose` (READ) is `PlanetEnvironment#accruedDose` along the satellite's orbit from its epoch, of the environment the game derives for its body (it fills that derivation's cache, as the first production reader would), and `environment:false` where there is none. `repair` (TRIGGER) puts a part into a slot, or empties it, through the panel's own inventory on the server (`OrbitalPartsInventory`) — not through a window click — and answers what the slot holds. `rocket-with` takes further part words after `powerMeta`, each into the next slot from 2. `satellite create` builds its satellite on a chassis holding the type's registered primary function, as the builder would, so the satellite works; a type with none (a mission, the spy telescope) gets no chassis, and the answer carries `hasOrbit` — `false` for every verb-minted satellite, for the verb sets no orbit (the only orbit-setting production paths are the rocket's hatch release and the ship-side release through a hatch, C34); a test needing an orbit releases through `rocket-with` + `deploy` |
| `satellite` (the satellite on its orbit) | rocket-with, deploy, rocket-hatches, hatch-at, hatch-load, hatch-holds, place, leftovers, blow, prime-tnt | `rocket-with <dim> <x> <y> <z> <altitudeKm\|line> <inclinationDeg> <primaryMeta> [powerMeta] [part…]`; `deploy <rocketId>`; `rocket-hatches <rocketId>`; `place <satId>`; `leftovers <dim> <x> <y> <z>`; `blow <entityId> <count>`; `prime-tnt <dim> <x> <y> <z>`; `hatch-at <dim> <x> <y> <z> <primaryMeta\|unresolved\|empty> [powerMeta]`; `hatch-load` (same form); `hatch-holds <dim> <x> <y> <z>` | `rocket-with` (ARRANGE) lays a guidance computer and a satellite hatch, copies them into a rocket's storage and removes them, and holds the rocket's spawn chunk with a probe chunk ticket for the rocket's life (a parked rocket stands in a plot chunk nobody watches, and the vanilla autosave every 900 server ticks would otherwise unload it - persisting the live rocket into the chunk's entity NBT and removing it from the world, after which its disposal answers found:false for a rocket alive on disk; `rocket remove` releases the ticket with the rocket and `chunk release-all` sweeps any a scenario failed to dispose of, and a refused ticket refuses the verb loudly); the computer carries a planet chip for `dim` and the release orbit set through its own setters (`line` = unset), the hatch a chassis summed by the builder's own sum with a freshly minted id. `deploy` (TRIGGER) runs the production per-hatch deploy on every hatch. `place` (READ) is where production keeps a satellite: `present`, `dim`, `powerGeneration`, `hasOrbit` with `radiusM`/`inclinationRad`/`epoch`, its body's `bodyRadiusEarths` and `bodyMassEarths` as the universe states them (`null` where it names no body), the standing `point` (`cell`, sectors, local `x,y,z`) or `null`, the live `slotDim` or `null`, `chunkLoaded`, the satellite `entities` naming it within 1.5 blocks with the first one's `entityId`, `toStar`, `toBody`, and `itemsNear` (4 blocks). `leftovers` (READ) counts satellite entities of any id and loose items within 4 blocks. `blow` (TRIGGER) hands `count` attack packets from the headless test player to `NetHandlerPlayServer#processUseEntity` in one call. `prime-tnt` (ARRANGE) spawns vanilla primed TNT held where it is put. Server log: `explosion_detonated` (`x,y,z`, `dim`, `hit` — the classes the blast reaches). **`hatch-at`** (ARRANGE) stands a satellite hatch at the address holding what the mode names — a chassis of that primary function, a bare chassis no type resolves, or nothing — as the LOOSE-TILE arrangement (the block rides no craft), which the rocket fixtures cannot make because their assembly lifts the source blocks away. **`hatch-load`** puts the same into an EXISTING hatch's slot: the reload between one scenario's presses, so one hatch serves a release and the press that follows it. **`hatch-holds`** (READ) answers `occupied`, `satId`, `count` and `item` through the tile's own inventory — the observable of refuse-and-stay and of a release that took what it held |
| `telescope` | system, place, crystal, scan, abort, passive, info, handover | `<dim> <x> <y> <z> …`; `system <sx> <sy> <sz>`; `scan … <dx> <dy> <dz> <steps>` | `TileObservatory`'s survey: seat a findable system, stand an observatory with a blank crystal, aim it (depth in STEPS of one star's territory), read the sweep. `info` reports the horizon in BOTH forms (`reachLy`/`reachSteps`) plus `stepCells`, the APERTURE the horizon is derived from (`limitMagnitude`, `halfAngleDeg`) and what a detection is followed up with (`wholeSystem`), and a live scan's `min`/`max`/`cells`/`cellsDone`/`distanceLy`/`stride`/`pointing`/`shells` — so a survey that resolves nothing can say whether it is aimed at the wrong SCALE, is too dim to register anything, or is the wrong SHAPE. `handover` physically moves the crystal to a navigation computer `:2625` |
| `vs` | **permaload**, ship-info, push-ship-by-id, spin-ship-by-id, force-vel-by-id, **force-vel-pose-by-id** (`<dim> <shipId> <vx> <vy> <vz> <qw> <qx> <qy> <qz>`: a velocity in blocks per wall second AND an attitude held in one command, as the attitude hold flies a hover with a velocity in place of its zero — `force-vel-by-id` drops any attitude), force-rot-by-id, point-by-id, force-clear-by-id, ff-cruise-at, **ff-cruise-read-by-id**, force-vel-at, point-at, phys-diag, **physics-steps-by-id**, **seat-input-by-id**, seat-mount `id`, seat-occupy, **arrival-trace**, player-ship-data, deck-capture, subspace-census, frame-noise, drop-item, drop-living, **drop-entity** (`<dim> <entityName> <x> <y> <z>`: a registered NON-living entity at rest, by registry name; reports `nearestPlayer`, the distance from the spawn point to the nearest player or `null`, since an XP orb steers toward any player within 8 blocks; refuses a falling block), **drop-falling-block** (`<dim> <blockId> <x> <y> <z>`: a falling block of that block's default state, at rest and a tick into its fall — vanilla kills one on its first update unless its block stands in its cell) | varies; the `-by-id` forms take `<dim> <shipId> …`, the `-at` forms `<dim> <x> <y> <z> …` | the ship family. **No verb finds, lists or counts crafts.** A `-by-id` form names the craft; an `-at` form names ONE tile by its block address. The positional and "first loaded" forms that resolved whatever craft was nearest are gone, as are the counts and lists of a world's ships and rockets: a scenario holds the ids of the crafts it built, from the records of their assembly, and reads how many an act made off those records (`ship_lifecycle` cause `ASSEMBLED`, `rocket_born`). `seat-input-by-id` drives the ship through the SEAT→AFC path server-side (bisecting the pilot's keybind path from the force pipeline): the computer is resolved from the ship, then the seat LINKED to that computer, so the seat→AFC hop the verb exists to exercise is still under test. Both report `seatX/Y/Z` and `afcX/Y/Z` so a caller can tell a delivered command from a misdelivered one `:1282,:1296`. **`physics-steps-by-id <dim> <shipId>` is a ship's PHYSICS clock** (READ): `tick`, the physics steps that have reached that ship's flight computer, and `stepSeconds`, what one step simulates — the clock `GameTicks.physicsSteps` reads, because the physics loop runs on its own thread and how many steps fall in a game tick is a fact about the box; a quantity physics integrates is measured per step. It enables nothing, so a ship whose physics is off answers a clock that stands still; `afcResolved:false` for a ship with no flight computer. **`ff-cruise-read-by-id <dim> <shipId>` is the READ-ONLY twin of `ff-cruise-by-id`**: without it the only way to see a craft's cruise would be to SET it and read the reply — an observation that destroys its subject. **`velY` off `ship-info` is not a substitute**: that is the hull's actual velocity, it lags the setpoint, and it reads zero for a whole moment after a crossing rebuilds the body while the setpoint is alive (measured at a cell seam: `velY 0.0` at arrival, `0.667` shortly after). **Absence is emitted as `null`, never 0** — a zero cruise is the commonest REAL answer (it means hover), so a zero standing in for "no computer resolved" would be indistinguishable from the mechanic working; a consumer parsing a number gets NaN, one reading `afcResolved` gets the truth. **`push-ship-by-id` and `spin-ship-by-id` WRITE a setpoint; they do not DRIVE.** The substrate recomputes velocity from forces every physics step and overwrites the write, measured 2026-08-22: 25 linear setpoints of 10 b/s a tick apart moved a craft −0.6 blocks, and a re-applied 0.5 rad/s spin read back `omega=0.000` on all ten ticks because the flight computer drives it to zero. Anything that must MOVE goes through `force-vel-by-id` / `force-rot-by-id`, which the craft's own computer realizes as force once per physics tick and HOLDS. The setpoint forms keep their use as the control leg that tells a working drive from a broken one `[T, VSShipMotionServerTest]`. **`point-by-id` COMMANDS a target attitude held by torque — it is the attitude-hold interface, not a pose write**, so the craft SLEWS there (half a turn takes ~31 ticks at the observed 2 rad/s) and the command must stand while it does; commanded once and read 20 ticks later, a craft was still side-on at up.y=+0.038 with omega=2.0. Measured 2026-08-22 against the two alternatives on the same craft: `point-by-id` reaches inversion and HOLDS it after release (reached -0.928, held -0.893), `force-rot-by-id` reaches it and loses it (-0.902 -> +0.353, the unmanned auto-level rights the craft), and `spin-ship-by-id` never gets near (best +0.490) because the write is opposed as fast as it lands. **To arrange an inverted craft, command the attitude until it converges, then `force-clear-by-id`** `[T, VSDeckCaptureAndDismount.enteringAndLeavingTheSeatOnAnInvertedShipWorks]` |
| `vs player-ship-data` / `vs frame-noise` / `vs drop-item` (deck readings) | *(sub-verbs of `vs`)* | `player-ship-data <dim> <entityId> [shipId]`; `frame-noise <dim> <shipId>`; `drop-item <dim> <x> <y> <z> [mergeable]` | what an entity on a deck reads as. With a ship id, `player-ship-data` adds the entity's position in THAT craft's frame from the same read (`bodyShipFrameX/Y/Z`, absent when the craft does not resolve) and `deckHeldBy` (the craft whose deck holds it, `null` when nothing of ours does, in which case the substrate's own collision owns it); always `ticksExisted`, `updateAreaLoaded` and `chunkForced` — vanilla's own reason to tick a non-player entity or not, because a body nobody ticks reads "perfectly still". `frame-noise` is the worst deck→world→deck round trip over a 9³ grid of the craft's region, with the ulp at the largest coordinate. `drop-item … mergeable` keeps vanilla's pickup delay, without which two items can never merge |
| `space nebulae` / `space nebula-find` / `space extinction` | *(sub-verbs of `space`)* | `nebulae <sx> <sy> <sz>`; `nebula-find <steps> <stride>`; `extinction <sx> <sy> <sz> <sx2> <sy2> <sz2>` | the CLOUD half of a cell's sky as the server would send it — `seated` (how many are in reach) beside `drawn` (how many survive the level-of-detail filter), then each cloud's bearing, half-angle, appearance and thickness. `nebula-find` walks out from the origin for a cell that HAS one and reports the largest cloud's CENTRE and radius, because a cloud's position is a fact about the seed and a hard-coded cell would fail as an accusation against the renderer the first time the seed moved. `extinction` measures a sight line: the raw `column` (a fact about the generator) beside the `magnitudes` (a fact about the calibration), so a test can tell a world that seats no clouds from a calibration that reads them as transparent `:3349` |
| `space cell-info` | *(sub-verb of `space`)* | `cell-info <cellKey \| sx sy sz>` | read-only: which system the registry ATTRIBUTES the cell to — `anchor` (null = void) — beside `bodiesAt`, `systemBodies`, `hasOverride`, `bodies`, `cellBodies`. Lets a test check a cell is untouched before seating anything, and compare attribution against what a survey wrote |
| `space seam-carry` | *(sub-verb of `space`)* | `seam-carry <slotDim>` | drives the PRODUCTION cell-seam carry for the settled ship in that slot world: resolves the ship from the ledger, reads its LIVE pose (the ledger's copy is saturated once the ship is past the face, so a lookup from it misses by the whole overshoot), finds its flight computer and calls `CellCrossingController.requestCarry`. Reports `wouldCarry` — the controller's own `carryDestination` on that pose, asked before the carry acts, with `toCell`/`toCellBlocks` when it is non-null — beside `started`, so a test can tell “the ship never left” from “it left and the carry refused”. **`wouldCarry` is the sphere decision, not the CUBE predicate (`CellSeam.shouldCarry`)**, which inside a zone answers "stays" for a craft the sphere carries out; a refusal carries a `reason` and no decision was made. **Exists because the real trigger is not ticking by the time a test moves the craft**: a headless slot world has no player to keep the craft's chunk ticking. *Measured 2026-09-29*: the flight computer DOES tick for a moment after a paste — a craft jumped straight to a far cell of a moon's zone was carried out twice within a second of arriving, with no probe call (`[SPACE] cell-seam carry started` ×2; the only other caller of `requestCarry` is `TileAdvancedFlightComputer`'s tick) — and then leaves the list: the tick-loop census (`flight_computers_in_tick_loop`) of that slot read `tickables:0` for the whole 600 ticks after a later move. So an arrangement that puts the craft out of its cell AT ARRIVAL races the computer; one that moves it afterwards does not |
| `space assemble-box` | *(sub-verb of `space`)* | `assemble-box <dim> <x1> <y1> <z1> <x2> <y2> <z2>` | ARRANGEMENT: hands the blocks in that inclusive box to the production tier-2 assembly the way the rocket assembler does (cut, paste back, `VSIntegration.assembleTier2Ship`, anchored on the flight computer inside). Replies `ship` (the craft's name, `null` when production refused to take it) and `built` (non-air blocks in the box when handed over). Only QUEUES the spawn; the substrate decides on a later manager tick (`ship_spawned` / `ship_spawn_refused`) |
| `space yard-blocks` | *(sub-verb of `space`)* | `yard-blocks <dim> <shipUuid>` | read-only: non-air blocks physically standing in the chunks of that ship's claim (`yardBlocks`, `chunks`), or `known:false` when the registry has no such ship. The hull as the WORLD holds it — as against `vs ship-info`'s `blocks`, the registry's own position list, which a block can be in without having been copied |
| `space zone-planets` | *(sub-verb of `space`)* | `zone-planets` | star-lit planets with their sphere of influence by the law (`soi`) and the radius the zone crossing reads (`radius`). Read-only |
| `space zone-membership` | *(sub-verb of `space`)* | `zone-membership <cellKey> <offset>` | production's lattice address for that point and production's `zoneMembershipIn` answer. Read-only |
| `space zone-sphere` | *(sub-verb of `space`)* | `zone-sphere <zoneCellKey>` | the sphere a craft is carried OUT of the zone whose own cell is that key (`radius`, the uncapped extent), and the width that zone's cells are named on (`latticeBlocks`) — production's readings (`SpaceSubsystem.zoneSphereRadiusOf`, `latticeWidthOfZone`), so a test placing a craft against the boundary does not bring a radius of its own. Also `galacticCell` (the galactic cell the zone's system names its planet by) and `fromGalacticCell` — the zone body's position at `tick` as a pose in THAT cell's slot world (body absolute minus that cell's frame origin, both through the registry), which is where a craft fresh from the planet must be put to stand beside the moon. `found:false` when no body stands at the key. Read-only |
| `space jump-key` | *(sub-verb of `space`)* | `jump-key id <durableShipId> <cellKey> [slotDim] [speed]` | the `jump id` form aimed by KEY — the only way to name a cell inside a ZONE, where a sector triple is counted in the zone's own lattice. Re-attaches the zone's width through `latticeWidthOfZone` before any arithmetic and REFUSES (`began:false`, `reason`) where no body stands at the key's zone, because a guessed width renames the cell instead of failing. Keeps the origin's in-cell offsets |
| `space transit-name` | *(sub-verb of `space`)* | `transit-name <dim> <vsShipUuid>` | names the craft the next `transit-begin` is about, for a fixture the transit stack did not build: resolves the physics id's shipyard, the flight computer in it and that computer's durable id, and stores it where `transit-setup-piloted` stores its own. Reports `afcFound` and `durableId` so an arrangement can refuse a nameless jump. **Exists because `transit-begin` otherwise departs under the synthetic `t`**, a jump production never performs (its caller IS the computer): measured 2026-09-05, the nameless capture found no computer at the anchor, carried nobody, and the ledger — never told of `t` — sent a relogging pilot to spawn as `SHIP_UNKNOWN` [V] `TestProbeCommand` `transit-name` block |
| `vs force-spin-by-id` | *(sub-verb of `vs`, ARRANGE)* | `force-spin-by-id <dim> <shipId> <wx> <wy> <wz>` | feeds one flight computer a world-frame angular velocity (radians/second) through `TileAdvancedFlightComputer#commandProbeVelocity`, leaving linear motion uncommanded; arranges a turning free fall without the zero-linear-velocity hover selected by `force-rot-by-id`. Non-numeric and non-finite components are refused before publishing a command |
| `vs ship-bounds` | *(sub-verb of `vs`, READ)* | `ship-bounds <dim> <shipUuid>` | the NAMED ship's world bounds, UNgrown (`VSIntegration#shipWorldBoundsOf`) — the extent a sensor measures a hull's range to; `known:false` and no box for an id the registry does not know |
| `vs ship-contains` / `vs ship-registered` | *(sub-verbs of `vs`, READ)* | `ship-contains <dim> <shipUuid> <x> <y> <z>`; `ship-registered <dim> <shipUuid>` | questions about ONE named craft, never about which or how many others: `contains` is whether that loaded ship's grown world box holds the point — the containment test production's aboard decision makes (`VSBridge#shipIdsAt`), asked of the one id; `registered` is whether the world's ship registry holds that id, loaded or not, and resolves and loads nothing (unlike `ship-uuid`, whose index repair force-loads shipyards) |
| `vs strand-blockless-record` | *(sub-verb of `vs`, ARRANGE)* | `strand-blockless-record <dim> <x> <y> <z>` | test-only fault injection: registers a blockless, unloaded ship record and answers its `uuid` and `registered` — whether the registry holds THAT record, read on the planting call itself, before any tick could collect it. The registry SIZE it used to answer is gone with every other count of a world's ships |
| `space reload` | *(sub-verb of `space`, ARRANGE)* | `reload <slot> <cell> [<shipUuid>]` | synchronous unload and reload of one pool slot bound to a cell; `present` is whether the slot came back. Given a uuid, `shipRegistered` says whether the reloaded world's registry holds THAT ship, read inside the same call before any tick can auto-unload the world. The world-wide ship count it used to answer is gone |
| `space bodies` | *(sub-verb of `space`, READ)* | `bodies [id <shipId>]` | the ledger rows (`ships`, each with its cell's `cellBodies`) and the sky `feed`; with `id`, the `ships` array holds that one craft's row or nothing, so a caller reads its own craft without walking everyone's. The row count is no longer reported |
| `space transit-status` / `transit-tick` | *(sub-verbs of `space`)* | — | the transit report: `inTransit`, `crossing`, `targetDim`, the target pose `poseX/Y/Z`, `crewDim`, `hyperDim`, `reseating`, and `craftPos` — where THIS transit's own craft stands in the target world, resolved by the durable id the transit departed under and read off its registry record (loaded or not), `x,y,z` as whole blocks, `""` when that world registers no craft of the name. It answers about no other craft: the list of every ship pose in the world and the nearest-ship readings (`ships`, `shipY`, `poseDist`) are gone |
| `server wait` | *(sub-verb of `server`)* | `wait <dim> <ticks>` | **NOT a tick wait, whatever the name says.** Its poll runs on the server thread that advances the clock, so it watches a stopped clock and returns on a wall-clock budget — measured 2026-08-17 as 0 elapsed ticks even on the overworld. It now reports `advanced` and, when false, a hint; read that field before believing any test that says “N ticks passed”. |
| *(family gap)* | — | — | the rest of the `space` sub-verbs (entry-setup, entry-status, descent-begin, ledger-get/-settle/-transit, transit-*, jump, occupy/release, frame, …) are NOT catalogued here yet; read them off `SpaceVerbs.handleSpace`. Recorded so the omission is a known gap rather than a silent claim of coverage |
| `events` (not a verb) | mark, since | — | **The ordered event log is not a probe command.** The log (the only instrument that lets a test wait for something that HAPPENED rather than sample a value) is `ServerEventLog`, a TEST-source class that is an instance field of the server's `SideTrace` (`src/test/.../test/trace/`), and it is read through `invoke-static` on its static reply methods: `invoke-static dev.stannismod.stellurgy.test.trace.ServerEventLog markReply` (taken BEFORE the action; returns the sequence to read from, which removes a poll's start race) and `… sinceReply <seq> [type]` (everything at or after it, in order, so a CHAIN and its order are assertable). There is no `reset`: a log belongs to its server, so a new server starts empty and a scenario reads a window since its own mark. Every reply carries two honesty flags that fail independently: `recording` (the bus recorder was attached at this server's start) and `mixins` — now STRUCTURAL: true exactly when the server carries a log at all, so a server without the test mixin configuration answers `recording:false, mixins:false` and no `seq` instead of an empty window. `dropped` / `droppedByType` name WHICH type lost records — the rings are PER TYPE (4096 each, `ServerEventLog.CAPACITY_PER_TYPE`) so a chatty type cannot evict a rare one. The log is silent about events before the recorder attached at `registerIfTestMode` and about a server with no test configuration. An ABSENCE is a first-class answer: a right-click rejected on the server's reach check never fires its event at all. Reader: `Events` (`src/test/.../test/Events.java:156-161`, `MARK_COMMAND` / `sinceCommand`); `ServerEventLog.java:339-363` |
| `vs arrival-trace` | *(sub-verb of `vs`)* | — | the crosser's own census of the LAST arrival, read-only and with no waits: `{"ok":true, reseatBlock, arrivalCut, departLane}` — why the re-seat stopped short of seating everyone (`""` after a full success, a real answer), what the arrival cut was about to take, and what already sat in the lane the last departure used. **It carries ONLY those three fields**: the position-writer timeline (`pos_jump`/`mount`/`dismount`, each naming the writer) is not here — it is in the server's ordered event log, read through `ServerEventLog` (see the `events` row). It answers `{"error":"production ledger not live"}` when there is no live space stack. `CombatVerbs.java:1209` |
| `satellite-builder` | press-build, build | `<dim> <x> <y> <z>` | satellite assembler tile build cycle `:3276` |
| `satellite-terminal` | info, load-chip, press-erase | `<dim> <x> <y> <z>` | satellite ID-chip terminal read/erase; `info` also answers `powerPerOperation`, the price a contact ask pays, and each entry of `rows` carries `fromProbe`, `rescued`, `overrange`, `residual`, `rangeLimit`, `uncertainty`, `xG` and `xE` (`null` when not present on that row, `kind` may be `DIFFERENTIAL`; `SatelliteVerbs.java:2337-2344`; differential row rules in C35 `SEG-6`) |
| `pipe` | wireless-pair, wireless-info, wireless-load, wireless-set-mode, wireless-set-enabled, wireless-role-on-network, wireless-move-held-carrier | `<dim> <x> <y> <z> …` | `wirelessdata` transceiver pairing/role `:3940`. **`wireless-pair` and `wireless-set-mode` re-implement production's link and mode flip** (they choose the id and register the role themselves); a test whose subject is either links with `vulpes link` and flips through `client machine`. `wireless-info` carries `priority` and `data` — the buffer per data type, read off the buffer, because the tile's own `extractData` answers 0 for a disabled transceiver; `wireless-load <type> <amount>` (ARRANGE) puts data in through the tile's own `addData`, as a wired neighbour does, and answers `added`; `wireless-move-held-carrier <dim> <x> <y> <z>` (ARRANGE, `EnvironmentVerbs.java:363-408`) moves the first `IMeasurementCarrier` stack out of the first connected player's `mainInventory` (a FakePlayer when no player is online) into the transceiver's slot 0 via `setInventorySlotContents` and clears it from the inventory only if `getRecordCarrierStack()` returns that same stack — answers `ok:true,moved,count`, or `ok:true,moved:false,reason:"no carrier in player inventory"` when none is held; a missing world or non-transceiver tile answers `error` |
| `atmosphere` | get, set-density, detector-output, detector-force-sample/-set-mode, for-player, extinguish-at, torch-block-add/-clear | `<dim> …` | `AtmosphereHandler` density + atmosphere detector tile `:4190`. `get` carries `worldLoaded`, asked without loading the world: an unloaded world has no handler either, and `source:"dimension-default"` alone cannot tell the two apart. **`for-player`** asks the per-entity gate, live, about the first connected player — and for a player a craft's deck holds, at the cell of his DECK POINT (`DeckFrameTick.heldDeckPoint`, the gate's own floor/ceil/floor rounding), because that is the cell his living update and every effect path ask while the deck's frame is installed; asked at his world position it would answer about the air outside the hull (measured 2026-10-05: `VSShipAtmosphereFrameSpikeTest` RESULT-3 read `air` while the gate's own `player_atmosphere_changed` record, from inside the update, said `PressurizedAir`). The reply's `deckFrame` says which cell was asked |
| `oxygen` | player | `<name>` | per-player breathable-air / suit-oxygen state `:4481` |
| `nav` | See `TelescopeDriveNavVerbs#handleNav` for the verb list | `<verb> <dim> <x> <y> <z> …` | `lookup` reads `ShipNavigation#findNavComputer` for an actual flight-computer block without evaluating the jump gate or creating an id. It reports `found` and, when found, the chosen console's actual `linkedTo` coordinates. `status` addresses a console and also reports its actual `flightComputer` link, or null when unlinked. Neither reader substitutes a nearby console or synthesizes a matching link. `modules` builds the console's own container exactly the way `GuiHandler#getServerGuiElement` does — a GUI that fails to open leaves no trace a test can read, so the verb turns that silence into an answer: `built:false` names the construction failure, `slots` counts the built container's real slot list, and `modules` keeps the legacy key (the module grid is gone; the interface answers 0). |
| `sky-fixture` | See `SkyFixtureProbe#handle` for the verb list and arguments | Read or arrange the named sky fixture | Readers report the console's actual label choice/native NBT flag or the live server's registered hyperspace dimension, refusing missing state. Cleanup releases only the named cell's authored POIs or the named vanilla boat; it refuses a different entity type. |
| `gas-harvest-fixture` | See `GasHarvestFixtureProbe#handle` for operations and arguments | Read the station site or author/dispose the named fixture | Uses registered gas resources, real copied fluid hatches and an actual station rocket. Arming sets departure inputs; the world tick performs planning. Cleanup withdraws the authored body and station from both sides and removes only its named rocket. |
| `machine` | See `MachineVerbs.handleMachine` for the verb list; comparator sub-verbs `comparator-info`, `comparator-bodies`, `comparator-tailpose`, `comparator-fieldsample`, `comparator-config` are dispatched to `ComparatorVerbs` and specified in the comparator section below | `<dim> <x> <y> <z> …` | Multiblock/controller state and recipe execution. `analyser-reduction <dim> <x> <y> <z>` (READ) answers a planet analyser's reduction state in one reply — `reductionStatus`, `reductionLines` (the same lines the machine's screen shows) and, for each carrier slot 1..3, the `item`, `measurementCount` and every record's `quantity`, `kind`, `value`, `uncertainty`, `origin`, `tick`; nothing is written, ticked or reduced. `stored-energy <dim> <x> <y> <z> <energy>` changes the addressed consumer through `IUniversalEnergy.setEnergyStored`, without sending a tile update: use it to isolate window-property transport from whole-tile NBT synchronization. It returns the stored value and refuses a missing/non-energy tile. `consumer-info` reads a multiblock consumer's raw base FE cost, startup multiplier, base work counters and formed/enabled state. `consumer-update-with-energy <dim> <x> <y> <z> <initialStoredFe>` charges its actual battery ports, dispatches one virtual `update`, and reports before/after FE and work ticks; an astrobody processor also reports its separate composition-research ticks. This trigger does not resolve a scaled expected cost for the test. `recirculator-cycle-with-energy <dim> <x> <y> <z> <initialStoredFe> <updateCount>` dispatches exactly the requested local updates and reports actual stored FE and served-zone CO2/O2 in native `AirState` partial-pressure units; it refuses an absent zone instead of supplying stand-in gases. `recipe-info <dim> <x> <y> <z>` (READ) answers the machine's registered recipes — slot indexes, item/fluid inputs, outputs — with `gated` per recipe asked of the tile's own hyperdrive-construction predicate, so a test selects a gated recipe by the production fact, never a parallel list. `recipe-readout <dim> <x> <y> <z>` returns one snapshot of the machine's `recipeReadoutTag()` on the server thread (`active`, item input/output id/meta/count, `fluidInputs` array of `{fluid, amount}` and `fluidInputCount`, `timeTicks`, `tankAmount`, `tankCapacity`). `batch-nbt-codec <dim> <x> <y> <z>` is a READ that runs `writeToNBT`/`writeDataToNetwork` on the live tile and `readDataFromNetwork` (decoding into throwaway NBT maps) and `readFromNBT`/`useNetworkData` on fresh detached peers of the same class, reporting round-trip key/item/fluid preservation, clearing of all four batch lists when a batchless tag is loaded over a batch-bearing peer, wire `readout` tag equality with the live readout, and the base power-error packet codec. |
| `config` | get, set | `<flag> [value]` | reflective read/write of `StellurgyConfiguration` fields (C4) — get returns value, set mutates `:5162`. WHITELISTED keys only; the failure ladder's three thresholds (`shipHeatCrewVeryHotKelvin`, `shipHeatCrewSuperheatedKelvin`, `shipHeatDriveRefusalKelvin`) are on it so a rung test arranges its room or its loop on the far side of a threshold it READ, instead of restating a tuned number. `overrideGCAir` is on it because the atmosphere handler's registration reads it when a world LOADS: turned off before a world first loads, that world is registered by the rule's other legs alone |
| `star` | get, set-blackhole | `<starId> …` | `DimensionManager` star / black-hole flag `:5266`. **`get` answers a system's COMPOSITION, and the three counts are deliberately separate**: `planets` is what is attached to the star object (what `SystemContent.bodiesOf` walks, hence what the cell sky and the navigation crystal see), `dimsNamingThisStar` is how many registered dimensions carry that starId, and `maxRetinue` is how many bodies the procedural retinue may derive. They answer different failures — attached-but-unnamed, named-but-unattached, and a system that is simply empty — and only reading them side by side tells those apart. A saved `maxRetinue` of 0 shows as a seven-star galaxy with three bodies, and nothing else says why. `planetDims` lists the attached ids. `planetBodies[{dim,name}]` names WHICH body the star holds under each id, so a registry and a star that disagree about one id can be told apart from one that agree |
| `terraforming` | info, set-density, terminal-info, terminal-load-chip | `<dim> …` | terraformer atmosphere-density ramp + terminal chip `:5304` |
| `worldgen` | create-asteroid-dim, sample, ore-stats, column, clear-biomes | varies | asteroid dim creation; block/ore sampling of generated chunks `:5458`. **`column <dim> <x> <z> <blockId>`** (READ) generates and populates the column's chunk (its positive neighbours are loaded, which is what makes vanilla populate it) and answers `ys`, every height at which that one block stands in that one column, beside `populated` and `top` — for a structure a decorator lays at a fixed column, which `sample` (the top of a chunk's centre column) cannot see; an empty `ys` from a chunk that was never populated is told apart by `populated:false`. **`clear-biomes <dim>`** (ARRANGE) empties a registered planet's allowed-biome list through its own setter before its world is built — the state a planet file whose biome names all fail to resolve leaves — and refuses a world already loaded, whose biome layers are built; answers `biomeCount` read back |
| `hatch` | fill, carrier-fill, read | `fill <dim> <x> <y> <z> <slot> <itemId> [count] [meta]`; `carrier-fill <dim> <x> <y> <z> <slot> <itemId> <json records>`; `read <dim> <x> <y> <z> [nbt]` | generic `IInventory` slot write and read-back on any tile implementing `IInventory` (`TileDriverEnergyVerbs.handleHatch`, `TileDriverEnergyVerbs.java:69-289`) — includes libVulpes item hatches and a comparator controller's own carrier slot. `fill` (ARRANGE) writes a fresh `ItemStack` via `setInventorySlotContents` and replies `ok:true,slot,item,count` without checking `isItemValidForSlot` acceptance — verify placement with `read`. `carrier-fill` (ARRANGE) is `fill` for a measurement carrier: each record of the JSON array — its quantity key and unit (optional staleness, `STOCHASTIC` by default), optional kind (`RAW_READING` by default), value, uncertainty, optional tick and origin, and its conditions as `key, unit, value` with optional uncertainty — is handed to the carrier's own `recordMeasurement`, so the stack lands holding evidence exactly as a producer's write leaves it: the same merge laws, the same NBT shape, never a hand-built tag. Replies `ok:true,slot,item,recordsGiven,measurementCount`; refuses a non-carrier item. `read` (READ) replies `{"size":N,"slots":[...]}` with **no `ok` field** (`"error"` only on failure), skipping empty stacks and listing `{slot,item,count,meta}`; `item` is `registryName` (lowercased path). Optional literal `nbt` adds `"nbt"` (escaped `NBTTagCompound.toString()`). For `IMeasurementCarrier` stacks each slot entry also carries `measurementCount` (all held records, `MeasurementLog.size()`) and `rawGradientCount` (held samples of `gravityGradient`) |
| `selector` | info, simulate-click | `<dim> <x> <y> <z> …` | `TilePlanetSelector` selection (+ `distanceGauge`, the tile's own distance-bar total for it) + synthetic GUI click `:5746` |
| `tile` | force-tick, force-tick-clock, init-modules, warp-state, multiblock-state, warp-trigger, warp-search, warp-trigger-debug, data-add, **gravity-field** | `<dim> <x> <y> <z> …`; `data-add … <TYPE> <amount>` | generic tile: force `ITickable.update`, module init, warp-controller state/trigger `:5832`. `warp-state` (READ) also answers the planet search's inputs in every state — `dataComposition`, `dataDistance`, `dataMass`, each asked of the controller's own `extractData` without committing — and `searchProgress` (-1 when no search runs). **`warp-search`** (TRIGGER) is the planet-search button as the server receives it: packet SEARCH into the controller's `useNetworkData` from an operator holding its screen open; whether a search starts is the controller's decision. **`data-add`** (ARRANGE) hands data to any tile that takes it through the tile's own `addData`, as a wired neighbour does, and answers `added`. **`gravity-field`** READS an area gravity block's target, ramp, face selectors, shape, blend and reach out of its own save writer; its typed twin `arrange gravity-field … <face> <hundredths> [radius [shape]]` sets them through the block's GUI handler. The field those blocks make is READ at a world point by `gravity field-at <dim> <x> <y> <z>` (production's resolution, g on world axes) |
| `commands` | list | — | dumps the server command registry (wiring smoke) `:6168` |
| `energy` | See `TileDriverEnergyVerbs.handleEnergy` for the verb list | `<dim> <x> <y> <z> …` | Energy readback and arrangement. `capabilities <dim> <x> <y> <z>` (READ) reports whether each energy API is registered, then the tile's actual `hasCapability` and non-null `getCapability` answers, atomically, for the unsided query followed by `EnumFacing.values()` order. An absent API is reported separately from a registered API the tile hides. `TileDriverEnergyVerbs.java:1045-1073` |
| `infra` | See `InfraVerbs.handleInfra` for the verb list | varies | Infrastructure and station service tiles. `railgun-prepare-cargo <srcDim> <sx> <sy> <sz> <destDim> <dx> <dy> <dz> <itemId> [count]` programs the actual linker and loads the source's integrated input without firing; ordinary powered ticking can then be tested independently of the direct `railgun-fire` transfer control. `service-state` also reports the station's own repair (added 2026-10-06), read without reflection: `outcome` (through the screen's `IDataSync`, `"none"` for no answer), `reserve`, `energy`, and the bay law at the station's size — `size`, `rate`, `energyPerStage`, `lookIntervalTicks`. `part-wear <entityId> <x y z>` (added the same day) reads `stage`/`maxStage`/`block` of the part at that position of a rocket's own storage — the position `inject-broken-part` answers. |
| `invoke-static` | *(direct)* | `<class> <method> [arg...]` | calls a static method whose parameters are `int`, `long` or `String` on the SERVER thread and replies `{"ok":true,"returned":"…"}`; the server twin of the client harness's `invoke_static_int`. The method is found by name and argument COUNT and each argument converted to its declared parameter type; the all-`int` signature is tried first (the only form the verb took until the event log needed a `long` sequence and a `String` type), and **two candidates that both accept the arguments are refused as ambiguous** (an error reply naming both), never one picked. A parameter of any other type is refused (`invoke-static carries int, long and String only`); no such class/method, or a method that threw, is an error reply, never an empty `ok`. Names no test class itself — the caller does. Exists so a test can open, read and release a server-side trace WINDOW (`SeatDeliveryWindow`, `SideTrace.discardServerWindows`) and read the ordered event log (`ServerEventLog markReply` / `sinceReply`); replaced `diag reset` and the `vs seat-delivery` read (2026-09-23). `SatelliteVerbs.java:1723` |
| `place` | *(direct)* | `<dim> <x> <y> <z> <block-id> [meta]` | `world.setBlockState` one block; force-loads chunk first `:7378` |
| `fill` | *(direct)* | `<dim> <x1 y1 z1 x2 y2 z2> <block-id> [meta]` | volume fill (≤ 32768 cap), pre-loads all spanned chunks `:7412`. REFUSES a region holding any position outside the build height, naming the range the world holds and the asked region's y bounds — `setBlockState` answers false per position there, so filling it would place nothing over that part and still answer `ok` (MECH-ART-12) |
| `galacticraft` | suffocate | — | (TRIGGER) GalactiCraft's `GCCoreOxygenSuffocationEvent.Pre` posted on the Forge bus for the headless player (`ensure-fake` first), as GalactiCraft's oxygen tick posts it; answers `cancelled` — whoever subscribed decided. Reached only when `galacticraftcore` is loaded (`command/test/GalacticraftProbe.java` holds every GalactiCraft type), else an ERROR with `loaded:false`; GalactiCraft is on the classpath of `testServerGalacticraft` alone |
| `fixture` | See `FixtureVerbs.handleFixture` for the verb list | `<dim> <x> <y> <z> [variant]` | Builds runtime structures and reports their actual coordinates. Generic machine fixtures include `oreCells[{ore,pos}]` for the resolved string-valued structure cells, so a test can select real material variants without guessing coordinates or metadata. `machine first-ore-block <oreName>` reads the first registered placeable block for that ore and refuses a missing entry without registering one. `core fuel <dim> <x> <y> <z>` loads one fresh fuel element
into the nuclear core at that position through the core's own fuel slot — the same
insert the rocket fixture's nuclear variants make — and refuses a tile that is not a
nuclear core or a slot that already holds an element, so a mis-aimed call cannot
silently load nothing or double a stack. `rocket … with-cargo` also answers `cargoPos`, where its chest stands (`null` for every other variant). A `rocket` reply also names `fuelTanks` — the world positions the six rocket fuel tanks were laid at, `[]` for a variant with none (a later variant step may replace one, so ask the block); `flightComputer` the world position of the Advanced Flight Computer (`null` for a variant with none), so a block laid beside the build is found aboard at the same offset from the computer's address; `tankFromFlightComputer` names the deck tank of `with-pilot-deck-and-tank` (an EMPTY liquid tank) and of `with-pilot-deck-and-fuel-tank` (an EMPTY monopropellant rocket fuel tank) |
| `item` | check | `<item-id> [capability]` | registry presence, unlocalized name, capability probe on a fresh stack `:9991` |
| `weight` | reset, item, fluid, set, set-regex, content-scale, te `<dim> <x> <y> <z>` (`content` = held mass, `total` = block + content) | varies | the weight/mass engine, ISOLATED: the verbs run on the PROBE's own `WeightEngine` — built from the shipped defaults plus what `set` / `set-regex` added (`probeWeightOverrides` / `probeWeightRegex`, rebuilt after every addition, stamped with the engine's `FORMAT_VERSION` so it is not refused as another schema) — never on the game's engine (`Stellurgy.weights()`), whose file is written back at server stop. `content-scale` DOES write the running config (`contentMassScale`) but parks its prior value on first change, and `reset` puts it back and drops the probe engine, so a scenario leaves neither tables nor scales behind. There is no `material-scale`: the material table is kilograms and nothing scales it. `ItemFluidVerbs#handleWeight` |
| `wear` | *(direct)* | `<name> <slot> <item-id>` | equips an armor piece on a player and reports the worn stack `:10116`. *(The part-wear `wear` verbs — get/set/station-load/rocket-status/damage-parts — share the name; `station-load <dim> <x y z> <slot> <ore:name|item-id[#damage]> <count>` sets a service station's reserve slot, `#damage` stocking a worn spare (added 2026-10-06), and reports `loaded`, `damage`, `count`.)* |
| `enchant` | check, validates-as-airsuit | `<enchant-id>` / `<item-id>` | enchantment registry + air-suit validation predicate `:10274` |
| `scrubber` | consume | `<dim> <x> <y> <z> …` | CO₂ scrubber cartridge consumption `:10333` |
| `gascharge` | fill-suit | `<name> …` | charges a wearable suit's gas tank `:10380` |
| `arrange flight-recorder` | — | `<player>` | ARRANGE: a flight recorder holding the save's first-probe record — the one its wreck holds — through `ItemFlightRecorder#holding`, into the player's inventory: the item the wreck drops when broken, without the breaking. Refuses a save with no fall `ArrangeVerbs#handleTypedArrangement` |
| `first-probe` | fall | — | the save's one first-probe fall as its global storage holds it: `phase`, `firstLoginTick`, `laid`, and from the entry on `fall` (`dim`, `entryTick`, landing `x`/`y`/`z`, `player`, `ticks`, and `record`: `orbit`, `readings`, `journal`, `packReadings`, `packNotes` counted). READ: loaded through the storage, never `ProbeFall.get`, which creates the data; `stored:false` when the save has none `CelestialVerbs#handleFirstProbe` |
| `fluid` | stored, inject | `<dim> <x> <y> <z> …` | `IFluidHandler` read + creative inject `:10479` |
| `vent` | See `EnvironmentVerbs#handleVent` for the verb list | `<dim> <x> <y> <z>` (+ explicit gas inputs for composition writes) | atmosphere vent reseal + state. `info` also reports the zone's gas partial pressures (`airN2`/`airO2`/`airCO2`, **billionths** of an atm — the composition's own unit; a config file is written in millionths, and the two differ by 1000) and `airPressure` (hundredths); **-1 on all four means the position is in no zone**, while `airSource` names WHERE the answer came from — `zone` (a live zone at that position), `vent` (the graph is empty but the vent still holds gases: a breached room in the act of losing them, zeros included once it is empty), `none`, which is how a test tells "unmaintained" from "stale". Composition writes are described below; they distinguish supplying a derived state from supplying only the inputs to a native update |
| `beacon` | list | `<dim>` | landing-beacon registry for a dim `:10810` |
| `entity` | spawn, info, near, **interact** (`<dim> <entityId>`: a right-click with an empty main hand by a Forge fake player through `Entity#processInitialInteract` — for ARRANGING what an entity's click leads to, e.g. centring a hologram; replies `consumed`), tick, set-fall-distance, set-no-gravity, set-pos, scan-items, **stamp-fluid** (`<dim> <entityId> <key> <fluid> <amount>`, ARRANGE: EDITS an item entity's stack, writing a fluid stack under `<key>` of its NBT — for a stack no play produces, a hand-edited one; replies the item as `block harvest` reports a drop), capsule-state/-set-motion/-set-dst/-set-src/-nbt-roundtrip, rocket-nbt-roundtrip | `<entityId|type> …` | generic entity + `EntityElevatorCapsule` NBT round-trip (C1) `:10855`. `info` carries `ticksExisted`: the only way to tell an entity that SURVIVED its updates from one whose world never updated it; `uuid` names that exact live entity for identity-based disposal and relocation — `remove` and `set-pos` both resolve the id OR the uuid, because an id is reassigned when its chunk reloads. `scan-items` reports per item its `entityId`, `item`, `count`, `meta` and `tagged` — whether the stack carries an NBT compound at all, which is what decides whether it stacks with a fresh one |
| `player` | ensure-fake, tick-living, inv-bypass, add/remove/status, open-chest/-container, health/set-health, held-air/-component-route, set/get-fall-distance, try-fall/-sleep/-ignite/-seal-detect/-orescanner-rclick/-biomechanger-rclick/-hovercraft/-atm-analyze, equip-orescanner/-biomechanger/-airsuit/give-suit-chest/equip-space-chest/give-held/clear-armor, advancement/-trigger-direct, last-chat/chat-clear, mount-entity/dismount/riding-entity/drive-ridden-entity/set-move-forward, exec-as-player/-named, position-of, op-named/op-self/deop-self, inventory-contains, equip-slot, fake-gamemode, **hold-on-deck** | varies | headless fake-player driver: equip, interact, mount, advancements, run sub-commands as the player `:11411`. **`equip-slot <head|chest|legs|feet> <itemId|empty>`** (ARRANGE) puts a fresh, untagged stack of one item in ONE armour slot, so a protection predicate can be shown exactly the slots a case names. **`fake-gamemode <mode>`** (ARRANGE) sets the headless test player's game mode through his own interaction manager — the half of `EntityPlayerMP#setGameType` that writes to no connection — and re-applies his invulnerability, so what changes is the mode's flags (`creative`, `spectator`, both reported) and never whether a hurt lands. **`dismount`** lends the headless player a connection that goes nowhere for the one call when he has none — vanilla's dismount ends in `setPositionAndUpdate`, which writes to it — and takes it away again; it reports `wasRidingId` and `ridingEntityIdNow`. **`hold-on-deck <shipUuid> <subX> <subY> <subZ>`** arms the server's declared deck hold for the player on that SUBSPACE point — the call a crossing makes at its arrival (`DeckHold.Holds#holdOnDeck`) — and reads it back (`held`, `heldFor`). An arrangement: what the hold does from the next tick is production's, which is what C31's HOLD-3 scenario reads. **`ensure-fake <dim> <x> <y> <z> [connected] [in-world]`** (opt-in, the flags in any order) gives the headless player a RECORDING connection for as long as he keeps it (`SentPacketRecorder`): a real play handler over a network manager whose channel is a Netty `EmbeddedChannel`, FML's server dispatcher on it, and at its head a sink that counts every outbound packet by kind and delivers none — so code that writes to his connection (a chat line, a dismount's position update, a mod's `sendTo`) runs instead of NPE-ing, and what it sent is data. Every `ensure-fake` without the flag takes such a connection away again, so a scenario never inherits one. **`in-world`** (opt-in) also spawns him into that world's entity lists, so a scan of `playerEntities` — a machine's evidence pocket, an area's player set — sees him standing at the position; it implies `connected` (the entity tracker's self-send on spawn goes through his connection), and the next `ensure-fake` without the flag retracts him from the lists he was spawned into, so a scenario never inherits a standing player either; the reply carries `connected` and `inWorld`. **`sent [clear]`** (READ) answers `total` and `byKind` (a vanilla packet by its class, a mod's as `fml:<channel>#<discriminator>`) since he was connected or last cleared, and is an ERROR with `connected:false` when he has no recording connection — never zero counts. `last-chat` reads the same channel. Not a client: nothing is decoded or answered, he is not in the player list (a broadcast does not reach him), and a disconnect is no logout |
| `block` | at, biome-at, biomes-around, light-at, setmeta, activate, place, place-picked, break, harvest | `<dim> <x> <y> <z>` (+ `[sneak] [itemId\|empty]` for activate, `<blockId> <meta>` for setmeta); `biomes-around <dim> <x> <z> <inner> <outer> <rings> <perRing>`; + `<itemId> <yaw> <pitch>` for place) | block-state + biome at a position (`WorldAdminVerbs.handleBlock`, `WorldAdminVerbs.java:471-489`). `at` reports `pos,block,meta,isAir,properties` with **no `ok` field** (`:943-948`); `properties` names the state's properties beside its `meta`, since two states saving to one meta differ only there. **`setmeta <dim> <x> <y> <z> <blockId> <meta>`** (ARRANGE, `ProbeVerbKind` ARRANGE): sets `block.getStateFromMeta(meta)` at `(x,y,z)` via `world.setBlockState(pos, state, 3)` and re-reads the standing state, replying `ok` (true iff standing block and meta equal requested), `set`, `block` (standing registry id), `meta` (standing meta); refuses unknown block id (`ok:false,error:"unknown block"`) or outside build height (`WorldAdminVerbs.java:472-502`). Stages blocks and metadata (e.g. `libvulpes:hatch` meta `0`/`1`, or a SOUTH-facing controller meta `0`) without going through a tile's own placement logic. `biomes-around` reads the biome and its dictionary `types` at `rings × perRing` points spread over the band between two radii about a column, through the world's biome lookup, which generates nothing for a chunk nobody made — so a test can look for a coast thousands of blocks out without loading it. **`light-at`** is the world's own environment at a point as vanilla answers it outside any update: sky and block light, `canSeeSky`, `isRainingAt`, the height map and precipitation height, `isDaytime` (READ). **`place` and `break` (TRIGGER) are a player's own entries**: Forge's fake player of that world, entered at `PlayerInteractionManager#processRightClickBlock` (place: sneaking, holding one of the item, looking along `yaw`/`pitch`, clicking the top face of the block under the target, so the item's placement and the block's `onBlockPlacedBy` run) and at `PlayerInteractionManager#tryHarvestBlock` (break: in survival, holding a fresh diamond pickaxe, so `removedByPlayer` and `harvestBlock` run). Hand, look and sneak are put back. `place` reports the click's `result` and the `block` now standing; `break` reports `harvested` and the `block` now standing, and REFUSES a block with no tile entity, because Forge then sends the breaker a packet and this one has no connection. Neither reports what the block decided — read the world (`at`, `entity scan-items`). Not seen: the packets and the reach check that admit them. `activate` (TRIGGER) drives the block's own `onBlockActivated` directly (`targetState.getBlock().onBlockActivated(world, pos, state, clicker, MAIN_HAND, UP, 0.5, 0.5, 0.5)`, `WorldAdminVerbs.java:628-631`) — NOT `processRightClickBlock` (so no reach check, no sneak-bypass gate and no item `onItemUse` fallback). With no client connected the clicker is Forge's own `FakePlayer` (`FakePlayerFactory.getMinecraft(world)`), reported as `fakePlayer:true`; `sneak` (default `false`) is restored after the call. Optional seventh token (`args[6]`) equips a fresh 1-item stack of `<itemId>` in main hand (or `ItemStack.EMPTY` for literal `empty`) BEFORE the click and leaves the hand as the click left it (`:607-623`); replies `ok,pos,block,sneaking,handled,heldCountAfter,carriedTotalAfter,carriedItemAfter,player,fakePlayer` where `carriedTotalAfter` sums ALL non-empty `mainInventory` stack counts and `carriedItemAfter` is the FIRST non-empty main-inventory stack's registry id (or JSON `null` when inventory is empty — `:489-640`). **`harvest`** (TRIGGER): the same fake player, not creative, a diamond pickaxe in hand, breaks the block through `PlayerInteractionManager#tryHarvestBlock` — the call a player's finished dig makes, so `removedByPlayer` / `harvestBlock` / `getDrops` run in production's order; replies `harvested`, `airAfter` and `drops[{entityId,item,count,nbtFluids[{key,fluid,amount}]}]` — the item entities that joined within a block of the cell during the call, each with every top-level NBT compound that reads as a fluid stack, by key; a different question from `break`, which reports the cell, not the drops. **`place-picked <dim> <itemEntityId> <x> <y> <z> <face>`** (TRIGGER): the same player picks the item entity up through `EntityItem#onCollideWithPlayer` (its pickup delay cleared — time, not a decision) and right-clicks that face through `PlayerInteractionManager#processRightClickBlock`, so the item's placement and the placed block's `onBlockPlacedBy` run; replies `pickedUp`, `result`, `placedAt`, `blockThere`. The fake player's inventory is emptied before and after each — a different question from `place`, which clicks a registry item held in hand |

| `atmosphere` / `entity` | `atmosphere get` (where a handler exists) reports `statements`: every `AtmosphereAssertion` production holds at the position, asked of `AtmosphereAssertions.holdsAt` — indoors or out, so it sees a poisonous PLANET. `entity info` on a living entity adds `health` and `lastDamageType` (vanilla's `getLastDamageSource`, which forgets a hit after 40 ticks — `none` means no hit in two seconds, not none ever) | `<dim> …` | `CelestialVerbs#livingFields` |
| `atmosphere` (fire) | `get` reports BOTH answers about fire: `labelCombustible` (the atmosphere type's own hand-assigned flag) and `combustible` (what the AIR says, which is what every ignition path obeys). They disagree until the types are deleted, and a test about which one a mechanic follows can only be written if it can see both. Beside them, where a zone exists: `breathableAir`, `toxic`, `corrosionMilli` and `gases` — the composition as a nested object, substance name to partial pressure. |
| `heat` | set, read, cycle, material, item, dump, signature, silent | `set|read <dim> <x> <y> <z> [amount]` | the energy written down on ONE block of a coolant loop, where `subnet info heat` answers per LOOP. That split is the design: a loop is the thing with a temperature, a block is the thing with a name and therefore the thing that gets saved, so a persistence test has to address the side that persists. `set` goes through the tile's own `setStoredHeat` — the same call the per-tick physics makes. `isLoopBlock:false` with zeros beside it is a value, not a dropped key. The loop readout reports both ends of a chiller from the COLD loop's own tick (`pumpedOut`, `delivered`, `work`), because a heat pump's defect is that the second is not larger than the first by the third — and reading one loop's tick against the other's would measure the solver's visit order as much as the physics. `pumpedIn` on the receiving loop is a per-tick inbox drain and is therefore only meaningful INSIDE the same probe call: a test that reads it with a second command legitimately sees zero, and must witness the arrival by the hot loop's stored energy instead. **`cycle <dim> <x> <y> <z> <charge> [ticks]` charges a whole loop and advances it in ONE call**, and it has to be one: a probe holds the server thread while it runs, but BETWEEN calls the world ticks normally and the heat domain ticks with it, so charging in one command and measuring in the next measures whatever survived some natural ticks. Two loops with different radiating area lose different amounts in that gap — which corrupts precisely the ratio an area test exists to measure, and reads exactly like a broken area law (measured 2026-08-17). Both readouts carry `incidentFluxMilli` — what the outside delivers to ONE cell per tick, in thousandths, BEFORE any shield. Per cell so it compares directly against what a cell radiates, and unshielded so a shielded ship and a ship parked somewhere cold stay distinguishable. `rejected` is SIGNED: negative is a surface running backwards, which is what a radiator under a star does. Both readouts also carry `airTaken` — heat pulled out of compartment AIR this tick, the third figure a conservation check across the air/coolant boundary needs beside `delivered` and `work`. **`heat cycle` zeroes BOLTED machines as well as members**: a chiller is part of a loop's thermal mass without being in its graph, so a members-only sweep left it holding whatever the ticks between two probe calls had given it, and the loop then started at `charge` plus that (measured 2026-08-17: 10700 where 0 was asked). **`heat material <dim> <x> <y> <z>`** answers what the block at a position IS thermally: which substance the table resolved, how much of it stands there (`volumeMilliLitres`, summed from the block's own COLLISION boxes, so a slab is half a cubic metre and a staircase three quarters), and the capacity those two give. Volume and capacity are separate fields on purpose — a block whose substance nobody described still has a size, and one number could not tell "nothing there" from "unknown metal". **`heat item <item-id> [meta]`** asks the same of an ITEM, which is the path with no collision boxes to read: it falls back to the shape of the block the item would place, so a stone slab in the hand reports the same half cubic metre as one on the ground. **`heat signature <dim> <x> <y> <z> [sensorRange]`** answers what a passive sensor sees of the whole SHIP that block belongs to, and reports the two terms separately because that is the clause: `radiatedPowerMilli` drives the range a ship is detected from, `radianceMilli` drives how well a seeker can lock it, and a probe that reported one number could not tell a compact hot array from a large cool one. `sensorRange` is the range at which the ASKING sensor would find the reference ship (default 2000) - it is an argument because sensor quality belongs to the sensor, not to the thermal model, and `referencePowerMilli` is reported beside it so a test can see what the range is quoted against. `skinMilliK` and `cabinMilliK` are reported as a pair: the hull's floor is the enclosed air seen through insulation, and one number could not tell a cold ship from a well-insulated one. `isBody:false` with zeros means the block is in no coolant loop at all, which is a different answer from a signature of zero. **`heat silent <dim> <x> <y> <z> <on|off>`** shuts every sink on that ship in ONE call, or opens them again, and reports how many cells changed hands. It is ship-wide because that is what the control IS - a pilot decides to go dark, not to shut cell 34 - and it exists because the station that will carry that control is unbuilt while the mechanic is: a test may not wait on a GUI to pin what closing the sinks does. `vent info` additionally carries `airTempMilliK` and `airHeatCapacity` — the zone air read as a heat reservoir — and `vent setair` takes an optional trailing temperature in thousandths of a kelvin, because no production path sets a compartment's temperature directly and a mixing test has to arrange two sides that genuinely differ |
| `subnet` | info, solve | `info <domain> <dim> <x> <y> <z>` / `solve <domain> <dim> <ticks>` | the shared subsystem-network primitive, per domain (`lifesupport`, `shield`, `heat`). `info` reports membership and the last solve (status, counts, delivered flow) plus the coolant loop's reservoir (`heatStored`/`heatCapacity`/`heatGeneration`/`temperatureMilliK`, zero in every other domain, emitted in every state so a loop holding nothing parses like one that is) — naming the domain is how a test asks whether two subsystems laid through one wall stayed apart. `solve` drives `SubsystemNetworkManager.tick` N times: a probe runs ON the server thread and holds the tick loop, so anything solved in a `WorldTickEvent` is otherwise unreachable — measured, 300 ticks of waiting bought four solves. **`solve all` ticks EVERY domain once per tick, which is what the game does**: solving one domain to completion and then the next is a different experiment wherever two subsystems feed each other within a tick — a machine hands its waste heat to a coolant loop and sheds the rest to the air, so a loop that turns up 300 ticks late finds almost nothing |
| `jettison` | load, info | `load <dim> <x> <y> <z> <itemId> <count>` / `info <dim> <x> <y> <z>` | the jettison port: what it holds, whether its exit is clear, and how many loose item entities are beside it. `ejected` is the field that carries the contract — an emptied slot is equally consistent with a port that VOIDED its cargo, so the assertion has to be about the world. `obstruction` is a DISTANCE, not a flag, so a red test names the block to go and look at |
| `separator` | info | `<dim> <x> <y> <z>` | `TileGasSeparator` direction (`combining`), tank and the air cell it resolved. `hasServedCell` separates "walled in, found no room" from "found the room and declined to act" — the two look identical in the gas numbers, and the second is what the governor doing its job looks like |
| `field` | info, info-now, tick | `<dim> <x> <y> <z>` | force-field generator state / tick `:13606` |
| `seal-detector` | add-block-ban, remove-block-ban, check | `<dim> <x> <y> <z> …` | atmosphere seal-detector ban list + seal check. **`add-block-ban` / `remove-block-ban` are a RESTORING pair**: the first add per block parks whether it was on the handler's ban list and on its allow list (`parkedSealLists`), and `remove-block-ban` puts it back on exactly those lists (`removed:false` for a block never added) — so a ban added by one scenario does not leak into the next on a shared server. `WorldAdminVerbs.java:55,973-1035` |
| `mission` | start-gas, start-ore, state, advance, complete-now, rocket-cargo, link-infra, infra-state | varies; `rocket-cargo <rocketEntityId>` | `mission/` gas/ore collection lifecycle + infra link `:12990`. `complete-now`'s reply names no rocket: the craft a completion returns is named by its own `rocket_born` record (`mission` = the mission id). `rocket-cargo` reads ONE rocket by that id — its class, tank and inventory contents, and the infrastructure it considers linked; no verb looks for the returned rocket by place or class |
| `tp` | *(direct)* | `<dim> [player]` | transfers player to a dim via `TeleporterSeekBlock`; force-loads the dim `:13688` |
| `event` | tick-counter, handlers, dim-side-effects, transitions | `[dim]` | `PlanetEventHandler` tick wiring (`tick-counter` reads `Stellurgy.serverState().planetEvents.ticks()`, per server), handler-class presence, dim join side-effects, delayed-transition count (`planetEvents.pendingTransitions()`) `FixtureVerbs.java:51` |
| `clock` | (none) | — | what time it is IN THE GAME: the server's own tick counter plus the overworld's total world time. Exists so a test can budget its waiting in TICKS rather than seconds — a busy machine runs fewer ticks per second, so a wall-clock budget silently buys the mechanic less world and turns load into a red. The two clocks are reported separately because they can disagree: the tick counter advances whatever the worlds are doing, a world's time only while that world ticks. A waiter reads `tick` |
| `chunk` | forceload, cycle, loaded, release, release-all, list, warmup | `<dim> <cx> <cz>` | Stellurgy-namespaced `ForgeChunkManager` ticket per (dim,cx,cz) to keep test chunks hot `:13887`; `loaded <dim> [cx cz]` is the READ-ONLY counterpart — `getLoadedChunk`-style map lookup, never `provideChunk`, because "did this cause a load" cannot be answered by an instrument that loads. `forceload` and `release` are ARRANGE (`ProbeVerbKind`), keeping one `ForgeChunkManager` ticket per `(dim,cx,cz)` in a map on `WorldAdminVerbs` (releasing only removes that map's ticket — neighbours already unloaded stay unloaded until asked for, and re-`forceload` after release re-tickets). **`cycle <dim> <cx> <cz>`** (ARRANGE) saves all chunks (`world.saveAllChunks(true, null)`), queues `(cx,cz)` for unload, drains `provider.tick()` up to 8 times checking `id2ChunkMap` directly, then reloads with `provider.provideChunk(cx,cz)`, replying `ok,wasLoaded,dropped,reloaded,sameInstance` (`WorldAdminVerbs.java:1370-1444`) — a REAL disk round-trip for a chunk no ticket holds any more (release tickets BEFORE calling `cycle`, since `queueUnload` respects an active ticket). Every step is bracketed by a file-IO drain (`drainChunkFileIo`, `WorldAdminVerbs.java:1266-1320`): the anvil loader answers a load from the pending map first and the region file second, and DROPS a save queued while the chunk is being written, so an unbracketed cycle can reload pre-save state and redden a pin that round-tripped correctly; a drain that cannot go quiet within its 10 s deadline refuses the verb with an `error` naming what was still held, instead of cycling on stale bytes. `release-all` also drops the rocket-parked tickets (its reply adds `rocketsReleased`) and `list` names them back (`rocketTickets`), so a leaked hold stays one query away |
| `server` | wait | `<dim> <ticks>` | busy-waits up to `ticks` world-ticks (≤6000), wall-budget ≈200 ms/tick capped 30 s; reports elapsed `:14061` |
| `docking-port` | set-ids, info, nbt-roundtrip, packet-roundtrip | `<dim> <x> <y> <z> …` | `TileDockingPort` myId/targetId via reflective set + C1/C2 round-trip against a peer tile `:14229` |
| `damage` | impact, impact-memory, stage, records, weld, clear-impacts, guard, unguard-all | `<dim> …` | structural damage: `impact <dim> <x y z> <dx dy dz> <budget> [kind] [impactId]` declares one impact through the production service and reports its whole report (outcome, stopReason, spent/left, staged/destroyed, depth, entry/exit — every field in every state). **A declared `impactId` is moved into a band production never mints**, and the reply carries both `declaredId` (what was asked for) and `impactId` (what the service was given): production mints 1, 2, 3 … from the world's counter, so a test picking a round number picks one that counter reaches on a long-lived shared server, and its impact is then refused as a repeat of a shot's — it spends nothing and reads as a weapon that did no damage. The offset is injective, so a repeated declaration is still a repeat; `stage` is the unified stage reader plus what a stage costs there; `records <dim> <min x y z> <max x y z>` lists every damage record in a box (count + sorted entries, emitted as 0 and `[]` when empty) — the only way to ask what a whole STRUCTURE carries, which is what a relocation can lose; `weld <dim> <x y z> <charge> <material[#meta]|none> [count]` (the `#meta` suffix lets a test hand the player one ore-dict variant) runs one use of the repair welder by a player carrying exactly that, through production's own silent decision (`ItemRepairWelder.weld`), reporting outcome plus stage/energy/material before and after — the probe's player is connectionless, so it must NOT be sent a message, which is why the decision and its wording are separate; `impact-memory <dim> <impactId>` answers whether that identity is already spent and on which tick (`remembered`, `at`, `now`, `size`, every field in every state) — a refusal reports only THAT an id was seen, and when it was seen is what names the other caller; `clear-impacts` resets the dedup memory, which is server-lifetime state on a shared server `:273`; `guard <dim> <x y z> <true|false>` stands in for the protection mod nobody wants to install — it registers an ORDINARY `BreakEvent` subscriber that cancels for those positions, which is exactly what a claim mod registers, so the refusal path weapon fire takes is driven by a real listener rather than by a seam built for the test; `unguard-all` drops the set, which is server-lifetime state |
| `chunk` | forceload, cycle, loaded, release, release-all, list, warmup | `<dim> <cx> <cz>` | Stellurgy-namespaced `ForgeChunkManager` ticket per (dim,cx,cz) to keep test chunks hot `:13568`; `loaded <dim> [cx cz]` is the READ-ONLY counterpart — `getLoadedChunk`-style map lookup, never `provideChunk`, because "did this cause a load" cannot be answered by an instrument that loads. `forceload` and `release` are ARRANGE (`ProbeVerbKind`), keeping one `ForgeChunkManager` ticket per `(dim,cx,cz)` in a map on `WorldAdminVerbs` (releasing only removes that map's ticket — neighbours already unloaded stay unloaded until asked for, and re-`forceload` after release re-tickets). **`cycle <dim> <cx> <cz>`** (ARRANGE) saves all chunks (`world.saveAllChunks(true, null)`), queues `(cx,cz)` for unload, drains `provider.tick()` up to 8 times checking `id2ChunkMap` directly, then reloads with `provider.provideChunk(cx,cz)`, replying `ok,wasLoaded,dropped,reloaded,sameInstance` (`WorldAdminVerbs.java:1370-1444`) — a REAL disk round-trip for a chunk no ticket holds any more (release tickets BEFORE calling `cycle`, since `queueUnload` respects an active ticket). Every step is bracketed by a file-IO drain (`drainChunkFileIo`, `WorldAdminVerbs.java:1266-1320`): the anvil loader answers a load from the pending map first and the region file second, and DROPS a save queued while the chunk is being written, so an unbracketed cycle can reload pre-save state and redden a pin that round-tripped correctly; a drain that cannot go quiet within its 10 s deadline refuses the verb with an `error` naming what was still held, instead of cycling on stale bytes. `release-all` also drops the rocket-parked tickets (its reply adds `rocketsReleased`) and `list` names them back (`rocketTickets`), so a leaked hold stays one query away |
| `server` | wait | `<dim> <ticks>` | busy-waits up to `ticks` world-ticks (≤6000), wall-budget ≈200 ms/tick capped 30 s; reports elapsed `:13742` |
| `docking-port` | set-ids, info, nbt-roundtrip, packet-roundtrip | `<dim> <x> <y> <z> …` | `TileDockingPort` myId/targetId via reflective set + C1/C2 round-trip against a peer tile `:13910` |
| `damage` | impact, impact-memory, stage, records, weld, clear-impacts, guard, unguard-all | `<dim> …` | structural damage: `impact <dim> <x y z> <dx dy dz> <budget> [kind] [impactId]` declares one impact through the production service and reports its whole report (outcome, stopReason, spent/left, staged/destroyed, depth, entry/exit — every field in every state). **A declared `impactId` is moved into a band production never mints**, and the reply carries both `declaredId` (what was asked for) and `impactId` (what the service was given): production mints 1, 2, 3 … from the world's counter, so a test picking a round number picks one that counter reaches on a long-lived shared server, and its impact is then refused as a repeat of a shot's — it spends nothing and reads as a weapon that did no damage. The offset is injective, so a repeated declaration is still a repeat; `stage` is the unified stage reader plus what a stage costs there; `records <dim> <min x y z> <max x y z>` lists every damage record in a box (count + sorted entries, emitted as 0 and `[]` when empty) — the only way to ask what a whole STRUCTURE carries, which is what a relocation can lose; `weld <dim> <x y z> <charge> <material[#meta]|none> [count]` (the `#meta` suffix lets a test hand the player one ore-dict variant) runs one use of the repair welder by a player carrying exactly that, through production's own silent decision (`ItemRepairWelder.weld`), reporting outcome plus stage/energy/material before and after — the probe's player is connectionless, so it must NOT be sent a message, which is why the decision and its wording are separate; `impact-memory <dim> <impactId>` answers whether that identity is already spent and on which tick (`remembered`, `at`, `now`, `size`, every field in every state) — a refusal reports only THAT an id was seen, and when it was seen is what names the other caller; `clear-impacts` resets the dedup memory, which is server-lifetime state on a shared server `:270`; `guard <dim> <x y z> <true|false>` stands in for the protection mod nobody wants to install — it registers an ORDINARY `BreakEvent` subscriber that cancels for those positions, which is exactly what a claim mod registers, so the refusal path weapon fire takes is driven by a real listener rather than by a seam built for the test; `unguard-all` drops the set, which is server-lifetime state |
| `damage forge-provenance` | — | `<dim> <x y z> <registryName>` | (added 2026-10-06) rewrites the recorded block of the hole at that position to a name — the state a save is in after the mod whose block it named was removed, unreachable inside one install. Reached the way a load reaches it: the map's own `writeToNBT`, the name changed in the written tag, the map's own `readFromNBT`. `ok:false` with a `reason` when there is no destroyed-block record there. An ARRANGEMENT verb: what a bay does with the hole is production's |
| `repairbay` | read, stock | `<dim> <x y z> …` | (added 2026-10-06) the T1 repair bay. `read` reports the bay's own answer (`outcome`, `"none"` before its first look), `energy`, `reserve` (items held), and the size law as production computes it for the bay built there — `size` from `RepairBaySize#of`, `rate` from `#powerPerTick` at that size, `ceiling`, `maxSize` — plus `energyPerStage` and `lookIntervalTicks`, so a test sizes its waits from production's numbers. `stock <item[#meta]> <count>` inserts through the bay's own item handler, the way a hopper would, and reports `inserted` |
| `fill` | — | `<dim> <x1 y1 z1> <x2 y2 z2> <block> [meta]` | sets a box of block states AND clears the recorded damage stage at every position in it. The second half is not a convenience: a stage is keyed by POSITION and lives outside the block, and production clears it through the place/break EVENTS, which setting a state directly never fires — so without it a scenario rebuilding a wall over an earlier scenario's crater arrives pre-damaged and reads it as its own doing |
| `damage stage` | — | `<dim> <x y z>` | one block's damage state, and BOTH prices it can be charged: `stageCost` is what a slug pays per stage, `stageCostBeam` what a beam pays for the same stage out of the ablation column. Two columns reported rather than one inferred from a depth — a depth is a conclusion, and reading it off a destroyed block (toughness zero, where both columns agree trivially) proves nothing about either |
| `shot` | fire, list, read, clear, trace, traceclear, crossing | `<dim> …` | the projectile substrate: `fire <dim> <x y z> <vx vy vz> <energy> [lifetime] [kind] [radius] [mass]` admits one shot through production's own `ShotSubstrate.launch` and reports the id it got (`-1` = REFUSED, a real answer and not an error); `list` / `read <id>` report position, velocity and speed **in WORLD terms whichever frame the shot is being kept in**, plus remaining energy and age; a round drilling a hull also reports `hull` (the ship's id, else `null`) and `hullX/hullY/hullZ`, its place in that hull's OWN frame — the two answer different questions, and "did it stay put in the plate while the ship manoeuvred" can only be asked in the second — and once a shot is gone, `read` reports `present:false` plus the `ended` reason AND the WORLD point it ended at (`endX/endY/endZ`), so a test can tell a hit from a timeout and can catch a crossing point that was never mapped out of a ship's frame; `clear` drops that world's shots and its remembered endings (scenario isolation on a shared server). There is deliberately NO step verb: shots advance through the real world tick, driven by `shield tick <dim>`, so nothing here can prove that the integrator works when the probe calls it. `trace <dim> [id] [limit]` reports what each STEP decided — the shield distance and the structure distance as the step itself saw them, `-1` for "that layer answered nothing", plus the damage report each declared impact came back with; earliest entries first (a round that flew through something did so in its first few ticks and then travelled a thousand more) and `matched` says how many there were. It is what separates "the wall was never found" from "the impact was refused", which are one picture from outside — an unmarked wall and a whole budget either way. `traceclear` gives one scenario a clean instrument: the ring is server-lifetime state. `crossing <dim> <x0 y0 z0> <x1 y1 z1>` is the control query — production's own `StructureCrossing.isBlocked` over that segment, plus each voxel's loaded/block/structure, so "nothing is there" and "I am asking about the wrong place" cannot be confused |
| `turret` | read, target, target-player, cleartarget, charge, drive, code, manual, bearing, fire | `<dim> <x y z> …` | a built gun, as it sees itself: `read` reports the DERIVED spec (operable, parts, muzzle speed, impact energy, fire interval, FE/shot, spread, traverse rate), the mount (yaw, pitch, saturated, onTarget, drive) and the gun's live state (heat, buffered energy, shots fired, last shot id, effective target); `target` sets the gun's OWN target, the way a linker does — deliberately not routed through a network, because the no-network path is the one that has to work; `charge` fills the buffer for a scenario that is about firing rather than wiring; `drive` puts the traverse into one of the failure states without breaking blocks. A gun re-walks its build on the tick AFTER a part changes, so a `read` taken in the same tick as the last placement legitimately reports `operable:false` — poll it |
| `weaponconsole` | read, target, target-player, cleartarget, holdfire, code | `<dim> <x y z> …` | the weapons network as a console sees it: `read` gives the network status, how many guns it commands, the shared target and hold-fire; `target` points every gun on the network; `holdfire <true|false>` makes them track without shooting. Each answers `applied:false` when the console is on no network — a real answer (a console alone commands nothing), not an error. **`read`'s `status` is a machine TOKEN** — `balanced`, `powerLimited`, `cableLimited`, `idle`, `disconnected`, `noNetwork` — not the console's display line, which is a translated sentence and would come back as a raw lang key on a dedicated server |
| `sensor` | read, mode, code, charge, sees | `<dim> <x y z> …` | a fire-control sensor: `read` gives the mode it is SET to and the mode it is actually managing (an unpowered illuminator falls back to listening), whether it is emitting, how many contacts it holds and the best one's quality, distance, radiance (`null` for a hull, which has no signature a sensor can read) and whether that is a LOCK, and `contactShip`, the best contact's ship id or `null` for a creature; `mode passive|active` switches the channel; `code` sets the credential that keeps a friend out of the list entirely; `sees <player>` answers whether ONE named player is a contact — asked by name because a count cannot distinguish "this player was excluded" from "something else was found instead" |
| `transponder` | read (READ); put, take, recode (ARRANGE) | `<dim> <x y z> [code]` | a hull transponder's one slot: `read` answers `hasDevice` and the `code` the held device carries; `put <code>` puts a fresh code device into an EMPTY slot through the slot's own admission and setter; `take` takes it out; `recode <code>` gives the device IN the slot another code through `CodeUtils#setCode`, on the same stack, which is the case that tells a credential read live from one copied onto the tile |
| `shield` | tick, read, explode, zone, emitters, charge, priority, strike, group, rotate-code, console-info, console-bias | varies | the vendored AFFS shield network: emitter/coil state, per-zone throughput, priority groups, access-code rotation, and the cooperative strike seam. `strike <dim> <ox oy oz> <dx dy dz> <maxDist> <impactEnergy> <kind> [bvx bvy bvz]` — the optional trailing triple DECLARES a travelling body, and the reply's `reflected` + `newV*` report whether the shell mirrored it (MECH-SHD-20). `read` separates the three numbers a damaged emitter pulls apart — `radius` (projected), `declaredRadius` (the setting) and `cycleCost` (billed against the setting) — and reports `conversionPerTick` / `throughput` / `shieldMaxEffective` for the scalar nodes; `zone` answers ownership and COVERAGE side by side (`covered` from the emitter's own predicate, `hullDistance` signed: negative inside the field), which is the pair that comes apart when a field shrinks `:273` |
| `vs destroy-ship` | *(sub-verb of `vs`)* | `destroy-ship <dim> <shipUuid>` | marks ONE registered ship finished by its substrate id, so the substrate collects it on its next tick — record removed and shipyard claim given back on the one path that writes `ship_removed`. `marked:false` when no live ship has that id. The per-ship twin of `destroy-ships`, which takes every ship of the world |
| `space nav-body-view` | *(sub-verb of `space`)* | `nav-body-view <dimId>` | read-only: the navigation readout `NavBodyView.of` builds, UNREDACTED, for the body that IS that dimension — every `PlanetInfoField` it fills, with absence left absent. Lets a test read what a crystal entry WOULD show without standing an observatory `:5371` |
| `vulpes` | chunk-drop, recipe-claim, link | `chunk-drop <dim> <cx> <cz>`; `recipe-claim <dim> <x> <y> <z> <itemId> <perIngredient> <ingredients> <consume>`; `link <dim> <x1> <y1> <z1> <x2> <y2> <z2>` | the vendored machine library at the methods that decide. `link` (TRIGGER) is a player binding the first block to the second with a fresh linker: two sneaking right-clicks by Forge's fake player of that world, each entered at `PlayerInteractionManager#processRightClickBlock`; it reports each click's result and whether the linker held a binding between them, never what the blocks decided. `chunk-drop` queues ONE chunk for unload and drains it through the provider's own unload (saved, tiles marked for removal) and leaves it out — unlike `chunk cycle`, which reloads at once; it refuses a chunk a ticket holds, and `dropped:false` means it was still in memory after the drain. It replies only once the file IO thread has written every pending save: that thread takes a chunk off the pending map before writing it, and a load in between reads the region file's older state (measured 2026-10-26: a controller read back at once was gone). **The tiles' `onChunkUnload` runs on the world's NEXT tick (`World#updateEntities`), not inside the verb** — measured 2026-10-07: a check made in the same breath read a controller still complete; wait for the record the unload produces. `recipe-claim` hands the recipe machine at that controller a recipe built on the spot (identical item ingredients, no output, no fluid; registered nowhere — no shipped recipe repeats an item) and reports `canProcess`, then with `consume` true starts it through `consumeItems`: the verb sees how ingredients are matched to slots, not the machine's recipe list `:26984` |
| `packet` | sender, machine, entity, item, hold, held, sees, ghosts | `machine <dim> <x> <y> <z> <packetId> [int …]`; `entity <dim> <entityId> <packetId> [bool:<k>=<v> …]`; `item <packetId> [dim=<n>] [int …]`; `hold <itemId>`; `held <intKey>`; `sees <entityId>`; `ghosts <dim> <box>` | hands the server a packet of the mod's channel AS the sending player's client would — the connected player, else the headless test player — through the packet class's own decoder and `executeServer`, on the server thread. **It does not cover Netty framing or FML's dispatch by discriminator.** The bytes a client chooses (a machine address and payload, a held-item header) are written by the verb; an entity packet is encoded by the entity's own writer when the entity exists. `sees` reports the tracker's raw facts (`tracked`, `riding`), not the channel's verdict; `ghosts` counts holo-projector phantom blocks in a box `:27097` |

**`vs permaload <bool>` is the precondition of the entire server tier — and it is ON BY DEFAULT and the TEST's, not the shipped game's.** A headless server has nobody standing near a freshly assembled craft, so without a hold it UNLOADS between probe calls: the craft stays registered while it is not loaded, and every later question about it is asked of something that is not resident. `load-ship` is a one-shot REQUEST for one craft and does not hold it. The hold is a boolean field of the `MinecraftServer` object (`ShipLoadHold`, added by the test mixin `MixinMinecraftServerShipLoadHold`, default `true`), read at the substrate's load decision by the test mixin `MixinShipLoadingHold` OR-ed with the player's own `permanentlyLoaded` setting — so it is created with the server and dies with it, a second server in one JVM starts from the default again, **the VS config is never written**, and a released jar carries no switch. The verb reaches `ShipLoadHold.set` by name (`CombatVerbs.java:193`) and answers `{"ok":false,"reason":"no test-side ship load hold: …"}` when the test classes are absent; `permaload false` is for a scenario whose SUBJECT is an unloaded ship, which turns it off for itself; the shared VS client base does not reset it between scenarios (`AbstractSharedVsClientTest.java:38-47`). A VS ship does become loaded on a headless server once the hold is on `[V, 2026-08-22]`.

**And its opposite is NOT a verb, because it does not need to be** `[V, 2026-08-22]`. There is no
`unload-ships`: the substrate's own loading controller queues an unload every tick for any ship with
no player inside its unload distance (`WorldShipLoadingController.determineLoadAndUnload`), and
`permanentlyLoaded` is the single override. So releasing the hold IS the unload, deterministically,
and waiting for one is not waiting on chance. One was written and then removed the same hour: with
the hold on, the ship reloads before the queued unload lands; with it off, the substrate has already
unloaded before a probe round-trip can ask. There is no window in which such a verb demonstrably does
anything, so there is no way to pin it — and an unpinnable probe is worse than none. If this comes up
again, the answer is `permaload false` plus a poll.


`fixture` second-level types (`:7506`+): `rocket [simple|invalid-no-engine|invalid-no-fuel-tank|invalid-no-seat|invalid-no-guidance|with-cargo|with-fluid-cargo|with-nuclear-stack|with-nuclear-misplaced|with-mining-drill]`;
`machine <cutting|blackhole-gen|…>` where cutting sub-types = `rolling-machine, lathe, precision-assembler, electrolyser, chemical-reactor, crystallizer, arc-furnace, centrifuge, precision-laser-etcher`;
`multiblock <beacon|observatory|railgun|gravity-controller|planet-analyser|space-elevator|microwave-receiver|solar-array|plate-press|…>` (unrecognised → generic-from-structure builder `:7829`).

## Mechanics
- **MECH-ART-01 — Conditional install gate.** `registerIfTestMode` installs the command **iff**
  `Boolean.getBoolean("stellurgy.tests") || Boolean.getBoolean("forge.test.server")` (or
  `forge.test.client`); else no-op. Every server start builds a NEW command instance, so its fixtures
  (recorder, canceller, fake player, tickets, parked generator / weights / seal lists) are that server's. On
  install it registers the command, calls `rocketEvents.ensureRegistered()`, attaches the test event recorder
  of that server (`attachTestEventRecorder` → `ServerEventRecorder.attach`, by class name — a no-op when the
  test source set is absent) and boots the harness bridge. `TestProbeCommandRegistration.java:48-60`
- **MECH-ART-02 — Verb → handler dispatch.** `execute` maps `args[0]` to one of ~50 handlers; missing token →
  usage error; unknown → error blob; every handler runs inside the RuntimeException catch. `TestProbeCommand.java:79`
- **MECH-ART-03 — JSON envelope emission.** All output is one `TextComponentString` line, `{"ok":…}` or
  `{"error":…}`, strings via the minimal `escapeJson`. `:9926`,`:9978`
- **MECH-ART-04 — NBT round-trip oracle.** `docking-port nbt-roundtrip` / `entity capsule-nbt-roundtrip` /
  `entity rocket-nbt-roundtrip` write real NBT then decode into a peer, reporting `has<Key>Key` + peer field
  values — pins C1 without a world save. `:14273`
- **MECH-ART-05 — Packet round-trip oracle.** `docking-port packet-roundtrip <packetId>` drives
  `writeDataToNetwork`→`readDataFromNetwork` (id 0=myId, 1=targetId), reporting byte count + decoded id. `:14299`
- **MECH-ART-06 — Rocket-event recorder.** A bus listener owned by the command instance (so by that server;
  registered once, unregistered when its overworld unloads) counts the six
  `RocketEvent` types and pins `last<Event>EntityId`/`Dim`; surfaced by `rocket event-counts[-full]`/`event-payloads`. `FixtureVerbs.java:1004,SpaceVerbs.java:205`
- **MECH-ART-07 — Prelaunch-cancel probe.** `arm-prelaunch-cancel` registers a listener that cancels
  `RocketPreLaunchEvent` and zeroes its two counters; `disarm` unregisters; tests MUST disarm in `@After`. `:775`
- **MECH-ART-08 — Deterministic tick control.** `server wait <dim> <ticks>` blocks on `getTotalWorldTime`
  advancing (wall-budget guarded); `chunk forceload` holds a `ForgeChunkManager` ticket so the natural tick
  loop keeps driving entity/tile updates in a player-less harness. `:14061`,`:13880`
- **MECH-ART-09 — Headless fake player.** `player ensure-fake` builds a bare `EntityPlayerMP` (deliberately not
  a Forge `FakePlayer`, so advancement grants pass); `FakePlayerTicker` posts one `LivingUpdateEvent`/tick while
  `tick-living` budget remains. `:14123`,`:14130`. With `connected` he carries a recording connection
  (`command/test/SentPacketRecorder.java`) that counts what is sent to him (`player sent`); without it he has
  none, as before. With `in-world` he is also spawned into the world's entity lists, so a scan of
  `playerEntities` — a machine's evidence pocket, an area's player set — sees him standing at his position;
  the flag implies `connected` (the entity tracker's self-send on spawn goes through his connection), and the
  next `ensure-fake` without the flag retracts him (`removeEntityDangerously`, which clears both the player
  list and the entity list in one call), so a scenario never inherits a standing player. The reply carries
  `connected` and `inWorld`.
- **MECH-ART-10 — In-world fixture builder.** `fixture …` assembles a full rocket/multiblock/machine structure
  from registry blocks in one command (chunk-preloaded), returning coordinates + scan outcome, replacing 40+
  `place` calls. `:7487`
- **MECH-ART-11 — Reflective state mutation.** `rocket set-state k=v…`, `docking-port set-ids`, `config set`,
  (and `reflectInt`) reach private fields reflectively to set up or read state no production API exposes
  server-side. (`event transitions` reads `planetEvents.pendingTransitions()` instead.) `FixtureVerbs.java:51`
- **MECH-ART-12 [V] — Fill refuses an unrepresentable region.** `fill` refuses a region holding any
  position outside the build height — below y 0 or at the world's height — before a single block is
  placed, naming the held range in its error and the asked region's `minY`/`maxY` as fields:
  `World#setBlockState` answers false for exactly those positions, so a fill over such a region would
  place nothing there and still reply `ok` with a `placed` count — an arrangement over a region that
  never existed reading as arranged. Placed 0 over air stays the success it always was
  (`FixtureSite#requireClear` measures with it): the refusal is the region's shape, never the count. A
  scenario whose floor is load-bearing reads the placed count back against the region's volume — the
  satellite aim scenario asserts its standing floor's. `ArrangeVerbs#handleFill`

## Invariants
- **INV-ART-01 [V][SYS]** Command is installed only under the two system-property flags; unset ⇒ never registered,
  never visible in gameplay. `TestProbeCommandRegistration.java:34` FOR: INV-CMD-01.
- **INV-ART-02 [V][SYS]** `getRequiredPermissionLevel()==4` — op/server-console only. `TestProbeCommand.java:127` FOR: INV-CMD-01.
- **INV-ART-03** — retired.
- **INV-ART-04** — retired.
- **INV-ART-05** — retired.
- **INV-ART-06** — retired.
- **INV-ART-07** — retired.
- **INV-ART-08** — retired.
- **INV-ART-09** — retired.
- **INV-ART-10 [T]** Every harness child is launched in a MODE (`-Dforge.test.mode=e2e|mechanics`), and a
  harness server child with none does not start (`E2EModeGate#launchedMode`). Every probe verb has a kind in
  `ProbeVerbKind` — READ, BUILD, ARRANGE, TRIGGER (calls the production entry a player, a tick or a packet
  reaches), DECIDE (writes a decision's outcome), STATIC_CALL (an `invoke-static` admitted only on a named
  instrument — `E2EInstrument` on an e2e server, `MechanicsInstrument` on a mechanics one), and the
  e2e-only WALK / START_ITEM — matched on
  its leading one to three words; a verb with no row is UNCLASSIFIED and refused in BOTH modes. Every command
  the harness bridge carries is sent in a ROLE (`CommandRole`: `read` admits READ and a named instrument,
  `arrange` admits ARRANGE / BUILD / DECIDE and the e2e's walk and start item, `act` admits TRIGGER), carried in
  the bridge sender's name after a slash. A probe call has ONE kind too: a SPLIT row, whose later word or
  argument picks between two forms, is judged on the form THIS call takes, read as its handler reads it
  (`ProbeVerbKind#formOf`; the SPLIT rows and the word that picks each form are the cases of
  `ProbeVerbKind#splitForm`), so the read form of such a verb is refused in `arrange` and its writing form in
  `read`;
  in either mode a bridge command with no role, or of a kind its role does not admit, is refused at the call
  (`E2EModeGate#roleRefusalOf`, kinds `NO_ROLE`, `ROLE`) before the mode's own judgement, and on a mechanics
  server so is a bridge command whose form has no kind (`E2EModeGate#rootKind`, kind `UNCLASSIFIED`). A command
  that is not a probe verb has exactly ONE kind, judged on its arguments where they choose between a read and a
  write: `time query …` is READ and `time set|add …` ARRANGE; `gamerule` with no word or a rule's name is READ
  and with a value ARRANGE; the mod's own tree (`stellurgy`, aliases `ar` / `advrocketry`) is resolved word by
  word to the leaf that will run, as Forge's tree resolves it, and judged by that leaf's row
  (`E2EModeGate#modLeafKind`) — a tree given no further word and the help tree are READ, and a word no tree
  knows, like a leaf with no row, is `UNCLASSIFIED`. An e2e server
  admits READ, BUILD (judged further by place) and the named exceptions. On a MECHANICS server the gate
  refuses at the call an unclassified verb, a static call (`invoke-static`) on anything but a row of
  `MechanicsInstrument`, and
  tile, entity or item NBT written by command (`blockdata`, `entitydata`, a `{` in `give` / `summon` / `fill` /
  `clear` / `replaceitem`); a typed `arrange …` verb sets such state through production's own setter instead
  (`ArrangeVerbs#handleTypedArrangement`). Everything else is admitted and tallied per server
  (`E2EModeGate#mechanicsRefusalOf`, `E2EModeGate.Tally`). The harness's client bridge refuses, in the same
  mode, a static chain, a static field read and a static call on no row of its mechanics table.
  `DismountWindowInput` supplies scenario-owned foreign input staging; its permitted bridge entry
  points are the `MechanicsInstrument` ARMING rows, sent through read. They change only the scenario's
  test state. The separately declared BEHAVIOUR mixin applies the selected engine operation once
  after the selected mount's real active window
  step; it does not invoke the window's end decision. The native scenario can therefore observe
  death followed by world removal without racing a command round trip against the short window.
  This staging is excluded from e2e children and does not establish the explosion frontend's wiring.
  `GravitySampleWindow` records the named body's actual gravity reads, including both sampling
  points, source hosts, completeness and the real substrate pose. Its bridge entry points only
  open/close test-owned state. The BEHAVIOUR input can withhold one named craft's identity or pose only
  during that body's read in the original world; the actual craft and registered emitters remain
  present. It stops at the declared sample count and is absent from e2e children. This observes
  field resolution and recovery, not generalised host admission or locomotion.
  `WorldBodyMoveWindow` observes a named body's actual WORLD-framed move: requested and resolved
  body displacement, WORLD bounds/position, native body clock and actual chunk/block callback
  snapshots. `WorldBodyMoveHistory.capture` opens a finite window, waits for its addressed completion
  record and closes it in finally; it does not move the body or select its frame. This catches
  temporary wrong callback coordinates that a return-only observation misses. `WorldGravityDevice`
  is the shared mechanics arrangement for a real formed, powered WORLD device; field settings go
  through its GUI server handler and the ramp through its actual tile updates. Neither instrument
  proves player input, camera orientation or the radial walking path.
  `VehicleCorrectionChunkGap.cycleController` arms controlled passenger packets at the next
  client tick return: a same-driver refresh, no passengers, then the same local driver. Each is decoded through the real
  packet codec and dispatched through its handler; neither carries a new deck handoff. Its record
  checks the actual intermediate loss, final controller identity and unchanged correction-clock
  count, including completion immediately after loss and before return. It observes completion
  publication without ending the request itself. This isolates the
  client receiver's control-presence boundary; it does not prove the server's passenger sender.
  `PendingMountSeedWindow` retains an actual mount-handoff packet and unloads real client field
  chunks before production consumes it. After observing the actual pending-field-data publication,
  its BEHAVIOUR tick input sends a refresh, loss, return and the retained original packet. The seed
  publisher is observed for the original body and request order, including the loss boundary before
  return. The shared stateless `PassengerPacketInput` decodes the controlled metadata for this and
  the correction scenario. This instrumentation does not install or finish a seed itself.
  `VehicleCorrectionChunkGap.openWithMissingPose` stages a real client manager unload before
  delivering the retained correction. It waits for the physics object to disappear, then samples
  WORLD displacement while no transform exists. `restorePoseAfterFloorData` arms a real load once
  both retained floor chunks are present. The world/S measurement frame is explicit in each record;
  no transform or coverage query is overridden. This controls the client lifecycle, not the server
  sender's unload/reload decision.
  `MountControlIntervalWindow` stages an armed server passenger loss/return at a real body-update
  entry, after observing the body's first actual handoff declaration. Its independent update-return
  observer records the latest declaration even when no new packet was constructed. It next sends
  an actual unchanged-controller passenger refresh to distinguish a new interval from a resend.
  The window records actual controller identity and world-clock boundaries; it never allocates or
  resets the production request counter. Its bridge factories are ARMING; the engine inputs live in
  the separately declared `MixinServerMountControlCycleInput` BEHAVIOUR mixin.
  `VehicleForeignResultWindow.openAfterAcceptedMoves` arms a real server result write after the
  requested number of actual accepted S moves. The original next packet is untouched. The
  BEHAVIOUR input runs after thread handoff at a distinct controller-check instruction before
  movement decoding; caller RETURN observes completion even after a cancelled handler. It records
  actual before/written/after S coordinates, immutable claim X and vanilla acceptance. The caller
  supplies the nonzero X offset explicitly in blocks. This isolates stale movement across a result
  write; it does not forge a large claim or bypass vanilla collision checks.
  Its flight-state input runs at the next live step's entry, using vanilla's elytra-flight setter
  before the window reads that state. It neither calls the refusal nor changes the intent.
  `ShoveArming.openWithWorldDeclaration` stages a hostile movement header together with its wild
  step. `MixinClientShoveDeclaration` substitutes WORLD after production has stamped the packet
  and before NetworkManager queues it. This is BEHAVIOUR, excluded from e2e children; the server's
  acceptance and ownership decisions are untouched. `MovementExchangeWindow` correlates the wire
  metadata with the immediate server receipt, including actual episode and accepted declaration,
  so a later correct packet cannot conceal a rejected packet's ownership effect.
  `ClientChunkArrivalHold` delays the actual incoming chunk packets of a scenario-selected region
  after vanilla's client-thread handoff, while its ship object can load. The factory and release
  change only owned test state; the separately classified BEHAVIOUR mixin defers application, and
  the ship-manager tick applies released packets through the original handler. This stages absent
  field data, without changing production's coverage query or refusal decision. It is excluded
  from e2e children.
  `MechanicsModeRefusesAtTheCallTest#aMechanicsPairRefusesStaticCallsAndTagWritesAtTheCallAndAnswersItsArrangements`
  [V] In either mode a command the gate admitted at `HIGHEST` (`E2EModeGate.java:244`) is judged again at
  `LOWEST`, cancelled events included (`E2EModeGate.java:274`), on the command the handler resolved before the
  event and the argument array as it will run — a listener between the two that wrote into that array (the
  handler runs it as is) is refused there, the refusal object carrying `judgedAsItWillRun:true`; an admitted
  command's console verdict is printed at `LOWEST`. A test-source subscriber never takes the array
  (`getParameters`), which the build refuses, so none can write it after that last word.

## State & persistence — asserted, not owned
This subsystem owns **no** NBT key. It drives/asserts keys owned elsewhere (C1); they must appear here for
coverage. Docking-port keys `myId`/`targetId` (`TileDockingPort`, driven by `set-ids`/round-trips `:14293`);
capsule keys `dstDimid`,`srcDimid`,`dstLoc`,`srcLoc`,`motionDir` (`EntityElevatorCapsule`, via
`entity capsule-*` `:10855`); satellite keys `satId`,`satelliteId`,`satelliteName`,`dimId`,`posList`
(`SatelliteRegistry`/changer sats, via `satellite …` `:2432`). Test fixture state (`rocketEvents`' counters,
`chunkTickets`, `fakePlayer`, the parked generator / weight engine / seal lists) is held by the command
INSTANCE — memory of one server, gone with it — and is not static (`VsVerbs.java:51,FixtureVerbs.java:51,FixtureVerbs.java:1004`).

## Integration seams
- **Packets (C2):** `docking-port packet-roundtrip` exercises `TileDockingPort.writeDataToNetwork`/
  `readDataFromNetwork` (packet id 0=myId, 1=targetId). `:14312`
- **Events (C5):** subscribes `RocketEventRecorder` (six `RocketEvent` subtypes) and `FakePlayerTicker`
  (`ServerTickEvent`) to `MinecraftForge.EVENT_BUS`; reads the planet handler's tick count and pending-transition
  count through `ServerState.planetEvents`. `FixtureVerbs.java:1004,51`
- **Registry (C3):** `registry summary`, `item check`, `enchant check` read Forge registries read-only. `:236`
- **Chunk loading:** holds `ForgeChunkManager` tickets (Stellurgy namespace) — piggybacks on Stellurgy's existing
  `LoadingCallback`. `:13880`
- **Class-presence probe:** `event handlers` uses a classloader resource lookup to confirm client-only
  `RocketEventHandler` is shipped without loading it server-side (avoids `NoClassDefFoundError`). `:13796`

## Config surface
`config get <flag>` / `config set <flag> <value>` reflectively read/write `StellurgyConfiguration` fields (C4), for
keys in `WorldAdminVerbs.configWhitelist` only. The verb itself is gated by MECH-ART-01, so the whole probe surface is fully
disabled outside test mode; no gameplay config flag gates it (`WorldAdminVerbs.handleConfig`).

A whitelisted key is also how a test states a tuned threshold WITHOUT restating it: the life-support e2e reads
`lifeSupportMaxPartialO2` to assert that oxygen stops exactly there, so retuning the band moves the test's
expectation with it instead of turning the test red.

`crystalliserMaximumGravity` is read live by the crystallizer's powered tick. A test may set it on
either side of the dimension's actual gravity, or to zero to disable that gate; it restores the
original value after observing progress. Changing this setting does not supply a recipe or power.

`terraformSpeed` is sampled when a terraformer is constructed, enabled or completes a cycle. A
short test cycle still reaches `processComplete` through natural powered ticks. The arrangement
verb `machine terraformer-mode <dim> <x> <y> <z> increase|decrease` states the tile's saved `selected`
radio option through its own NBT round-trip; use it before enabling the fixture, since the normal
disk-read reset of the out-of-fluid flag applies. It does not finish a cycle or change the
atmosphere. Tests restore the speed and other changed configuration values.

`dataBusBigMultiplier` is sampled by a big data bus on construction and each NBT load, bounded to
1..20. Tests can change it between saving and loading a chunk to distinguish a fresh capacity
calculation from retaining the saved maximum; the original setting must be restored.

## Administrative command observations

For administrative commands, READ `commands inspect` exposes the live dispatcher's registration
keys (aliases included), body/star registry ids and the currently loaded world ids. TRIGGER
`commands invoke <permissionLevel> <ar|stellurgy|advrocketry> ...` enters the real server command
manager with a call-owned, non-player sender. The rank is explicit input to vanilla permission
checking; this does not impersonate a connected player. Only those roots are accepted, and e2e mode
refuses this trigger. Replies include the manager's `result`, raw serialized `ITextComponent`
`messages`, the requested permission levels and `loadedBefore`/`loadedAfter` from the same synchronous
dispatch. It does not parse messages into success/refusal verdicts or initialize worlds while reading
the sets. A normal console-shaped command failure remains `result:0` with its actual messages;
`ok:true` means the instrument ran, not that the inner command succeeded.

ARRANGE `dim unload <dim>` releases a loaded target's keep-loaded hold and requests Forge's normal
unload queue. It reports whether a world was loaded, whether a hold was released and the configured
queue delay in server ticks. A refused queue is an error with its player/ticket/spawn conditions,
and restores a hold it released. The caller observes `world_unloaded` through the existing bus
recorder, rather than invoking the server's sweep or polling; a released pre-existing hold is restored
by the caller. No world is initialized to read or queue this arrangement.

## Subsystem network observations

The server mechanics instruments in `MechanicsInstrument` route network recordings to the test-only
`SubsystemSolveWindow` and `NetworkWorldUnloadWindow`. Their factories open scenario-owned windows;
they do not create a manager, load a world, call the solver or perform a release.

A solve window selects a shield cable by dimension and position and records the next completed native
component solve, including a disconnected return. Its before/after samples read actual generator and
emitter shield buffers and the cable's separately cached report. `unknownEndpoints` announces an
endpoint the energy reader cannot interpret; a fixture must reject that sample. It cannot see energy
changes outside the solve, client rendering or player placement input. Entry and return instruments
have separate names, so silence is distinguishable from an unapplied observation point.

An unload window holds an already loaded world and the current session's manager. It snapshots stored
dimension keys and that world's nodes before the stimulus and after `SubsystemNetworkEvents` returns
from the actual Forge unload callback. It records the event's dimension even when the release handoff
was dropped. Reading stored keys creates no replacement state. The window does not measure save-file
persistence or a later server session; use the restart fixture for those questions.

`SubsystemTickWindow` records a caller-sized span of complete server frames. It holds an already
registered cable by identity and captures actual world-time advancement and completed component solves
inside each frame. A frame with no component handoff is still recorded with zero completions. This is
the scheduling joint, distinct from energy accounting inside a solve. The server trace's entry/return
hooks only observe; they do not advance a clock or call the network. The recorded frame span is the
experiment, not a wait for a desired flow or status.

## Planet NBT wire observations

`PlanetNbtWireWindow` records the actual source properties at `PacketDimInfo#write` entry and the
independently decoded object at `executeClient` return. Its subject selection belongs to the window,
not a shared accumulator; the named recorder operations are declared by the side's instrument table.
Neither observation calls NBT serialization or deserialization. A mechanics scenario arranges authored
properties, disconnects to clear prior messages, opens its client window, and reconnects to trigger
production login synchronization. The producer and receiver records are read from different logs.
Connection clocks keep waits meaningful while no client world exists. These observations cover the
populated-format requirements in `dimension-planets.md`; they do not measure disk saves or rendering.

## Integrated-server lifecycle observations

`ClientBot` can create, reopen and leave an integrated world in the same client process. These
operations use Minecraft's native launcher and unload path, bypassing the menus: their classification
is BYPASS in `BridgeCommand`, so an e2e cannot use them to change its server. Creation carries the
caller's complete `WorldSettings`; opening uses the save's settings and refuses an unreadable save.
The remote address remembered by disconnect remains available for the scenario's final reconnect.

`IntegratedNetworkSessionWindow` belongs to `SideTrace.client()`, so it survives the local server
whose lifetime it observes. It records the actual module identities at begin, selected real node
registration, and end; no world is loaded and no network is solved by those callbacks. A separate
release observation reads whether this connection's supplied slot ids remain registered with Forge.
Use connection events and client ticks for these transitions: there is deliberately no world at the
main menu. `ClientInstruments` owns the callable operations and their classification; those calls
only open and close the recorder. A probe must never invoke the decision it is supposed to observe.

## Gas-pad wearable observations

`player pad-chest <mode> <airAmount> <moduleFluid|none> <moduleAmount>`
is ARRANGE for a connected player. Mode spellings and validation are owned by
`PlayerChatVerbs#handlePlayer`'s `pad-chest` branch. Ordinary presets state the enchantments and
their order explicitly; for example, `space-protection 0 none 0` equips an empty reserve protected
by the space enchant. Ordinary air is in native scalar reserve units. These presets require `none 0` for the absent
component. Modular mode uses the real space chest and pressure-tank components: oxygen in slot 0,
the explicitly named fluid in externally fillable slot 2, with declared amounts in mB. Both tanks
must accept their whole declared load; zero leaves a real empty tank without a fluid identity.
The verb neither calls the pad nor decides container validity. Its ordinary
armour capacity readout is the configured wrapper capacity, not the modular chest's capacity.

`MixinGasPadDecisionEvents` records `gas_pad_evaluated` after a native `canPerformFunction` call
that passed the production throttle. Before/after pad contents and worn scalar air, enchantments
and component tank properties belong to that one call. Player intersection with the pad's work
box is measured; an explicit two-block observation halo includes a player who stepped off without
recording unrelated distant plots. An evaluated refusal is a record, not an absent fill event.
Client scenarios read the actual synchronised armour NBT and compare the settled copy after the
player leaves the work box; several fill ticks can precede the client's copy.
`gascharge fill-suit` resolves and refills equipment inside the probe; it does not invoke
`TileGasChargePad#canPerformFunction` and cannot witness the pad's native dispatch.

## Atmosphere readout and chest-protection observations

`player clear-poison-dose` is ARRANGE: it removes the native `Poisoning.DOSE_KEY` from the addressed
test player and reports the before/after dose in limit-seconds. It resets a fixture input when the subject is suit
immunity, not dose accumulation, so a shared player does not carry poison into the next scenario.
It does not ask the suit gate or change the room's gases.

`player set-poison-dose <limitSeconds>` is ARRANGE: it writes an explicitly supplied finite dose
to the addressed player's native dose key. It does not run poisoning or grant protection.
`atmosphere poison-model` is READ: it reflects the native dose threshold and period, reporting
an error if either cannot be resolved. It supplies no duplicate threshold or fallback period.
`vent info` adds `airGasPartialPressureUnits`, the actual zone's registered gas quantities in
nano-atmospheres. An empty map with `airSource:none` is absence of a zone, not clean air.

`MixinPoisoningEvents` records `poison_clock_sampled` before each server-player tick invocation
and `poison_tick_completed` at every return, including early returns. The former reads the native
period independently of the tick guard and includes the carried dose; the latter records the
resulting dose. `poison_damage_attempted` forwards each actual attack once and records source,
amount, acceptance and health before/after. A completed native opportunity permits a zero-request
verdict. Requests do not by themselves prove a health decrease; vanilla may reject them.

`MixinAtmosphereNeedsSuitEvents` records `suit_immunity_sampled` at every server-player return of
`AtmosphereHazards#isImmune`, including repeated answers. The record contains the actual result,
exposure requirements and occupied armour slots. It does not ask protection a second time.
The separate `suit_immunity_decided` event records only changed answers and cannot establish a
decision that kept its previous value.

`MixinAtmosphereTickCompletionEvents` records every return from a server player's native
`Atmosphere#onTick`, including early returns without effects. Its due-row description comes from
the input rows' clocks; it does not depend on the aggregate firing gate or on applying damage.
`MixinAtmosphereDamageApplicationEvents` records and forwards each actual damage request in
`HazardExposure#applyTo` once, including requests vanilla rejects through hurt resistance.
Requests within a completed tick can therefore be counted even when the answer is zero.

`MixinAtmosphereNonDamageApplicationEvents` forwards actual potion and ignition operations once,
recording their arguments and the body's state after the call. These are new applications, not an
inventory of effects that may still be active from earlier ticks. The tick-completion record's
`rows` describes raw native inputs and eligibility, independently of applying them or aggregating
potions. `MixinAtmosphereTickCompletionEvents` also observes oxygen packets at the real packet
handler call, after the disconnected-player guard; this proves dispatch, not client rendering.

The existing `config get|set` fixture surface admits `enableNausea` for runtime setting changes.
`player clear-effects` is ARRANGE cleanup: it removes active potions and extinguishes the addressed
test player, reporting counts and burning state before/after. Clearing effects does not exercise
atmosphere immunity or prove that an atmosphere stopped applying them.
The completion's source descriptions are inputs, not evidence that any injury was applied.
These observations do not report potion, ignition or oxygen-state announcement operations.

`vent setair-input <dim> <x> <y> <z> <n2> <o2> <co2> [milliK]` is ARRANGE: it stores only the
native zone's input gas state through `AtmosphereHandler#setAirState`. It does not refresh the
published atmosphere. `vent setair` takes the same inputs and refreshes that label immediately,
which is suitable when the atmosphere is a fixture for another subject, but supplies the answer
when the subject is classification itself. Temperature is in milli-kelvin; omission uses the
native ambient temperature. A fixed-temperature scenario passes its measured temperature explicitly.

The native player tick reclassifies a managed zone before its periodic readout when oxygen-dependent
breathing is enabled. Holding the respiration rate at zero preserves exact gas boundaries without
disabling that update. A vent without gas and a room without scrubbers have no independent supplier
or scrubber refresh to mask a missing tick update.

`MixinAtmosphereReadoutEvents` publishes `client_atmosphere_accepted` after `PacketAtmSync#executeClient`:
the pressure, breathing flag, warning and assertion names are read from the actual `ClientAtmosphere`
copy, with its player's name and dimension. It does not derive a second atmosphere client-side.
When a scenario needs a fresh packet independently of its verdict, distinct declared input pressures
can identify its phases; matching the expected breathing answer would hide a classification failure.
Before marking the next readout, `AbstractSharedClientTest#armChatObservation` fences prior native
packets by TCP order and clears chat. The fence is independent of oxygen verdicts, including when
two regions have the same displayed pressure.

`MixinSuitProtectionDecisionEvents` observes the chest invocation already made by
`AtmosphereHazards#immune`. That invocation is forwarded once with the same arguments and return
value. `suit_chest_evaluated` carries the living entity's name/dimension, item, commit flag, the exposure's oxygen
requirement and hazards, actual protection result, and the native wearable reserve before and after.
A wearable without `IFillableArmor` reports null reserves rather than a synthetic zero. The record
includes refusals and free protection opportunities, which a drain-only instrument cannot show.

`config get lifeSupportCombustionMinPartialO2` exposes the loaded ignition boundary in the same
internal pressure unit as the oxygen-band config readouts. A scenario between ignition and breathing
uses the two measured boundaries instead of assuming their defaults. Exact room-boundary scenarios
must also account for native respiration and vent supply, either measuring their changes or holding
those independent inputs fixed for the classification being tested.

## Station navigation observations

Station navigation also has a test-only `station_packet_encoded` observation at
`PacketHandler$Codec#encodeInto` RETURN. It copies the actual completed StationUpdate bytes and the
FML outbound target; it never calls a packet writer itself. An independent fuel packet can establish
that this observation runs before examining a destination broadcast. It proves server encoding and
the requested recipient class, not delivery to a receiving client.

`selector hologram-place <dim> <x> <y> <z> <bodyDim>` is ARRANGE: at an empty controller cell (or
an existing holographic selector), place the real tile and an actual `EntityUIPlanet` for a registered
body, returning `entityId` and its `body`. It does not select a destination. Existing TRIGGER
`entity interact` enters the hologram's actual right-click callback. ARRANGE `selector hologram-clear`
takes the same position and an entity id, releases that entity and the tile. ARRANGE
`station forget <id>` removes a fixture station through `SpaceObjectManager#forgetSpaceObject`;
it does not exercise the obsolete station-deletion broadcast path.

## Station module and registry mechanics inputs

`station ports <id>` is READ: actual `(x,y,z,portId)` tuples from the station's NBT writer.
TRIGGER `docking-port set-id <dim> <x> <y> <z> <own|target> <text>` feeds the native text packet
handler. TRIGGER `station unpack-copy <id> <sourceDim> <x1> <y1> <z1> <x2> <y2> <z2>` copies the
inclusive source box through `StorageChunk.copyWorldBB` and calls `onModuleUnpack`; it does not
choose a matching port or compute an expected paste position.

`OrbitalRegistryProbe` owns the `orbital-registry` namespace. READ `state <dim> <x> <y> <z>` reports
real inventory slots, selected ids and caches from the native NBT writer; it also names the available
headless actor. ARRANGE `slot <dim> <x> <y> <z> <slot> <item> <count>` uses the public inventory setter.
ARRANGE `create-pending <body>` registers a real station without unpacking it; `forget-satellite
<body> <id>` removes a fixture satellite from its real host. TRIGGER `packet <dim> <x> <y> <z>
<actor> <operation> [value]` feeds native `useNetworkData`; operations and packet constants are
resolved by the helper. The returned `callReturned` and `failure` distinguish a normal refusal from
an exception; successful observation alone does not establish a successful mechanic.

## Navigation crystal observations

`nav body-view <dim> <x> <y> <z> <bodyDim>` is READ: the registered body's current address,
durable cell, the body's durable NAME coordinates (`nameCoord`, the six components of `body.name()`
beside the moving `coord` address, so a record seeded from them carries the cell the console will
look up rather than where the body happens to orbit at seeding time), full `NavBodyView`, actual
observer cell and frame-aware distance at one space-clock
tick. A missing body/address is an explicit error. This reader does not compute an earned tier or
redacted expectation. `nav flight-computer` is ARRANGE: its trailing three coordinates place and
name an actual flight computer and link the console to it; `shipId` names the fixture ledger row.
The caller owns ledger settlement, forgetting and cell release.

`player sent` additionally reports `lastPayloadByKind`: the last raw FML payload of each observed
kind, Base64 encoded, discriminator included. Counts and payload snapshots are taken under the
same recorder lock and reset together on `clear`; an absent recording connection remains an error.
Bytes are copied at the outbound connection without invoking a packet's reader. This can observe
server encoding, not receipt or execution on a real client. `lastChat` is the last chat line's
component as the wire carries it — its JSON, translation key and `with` arguments verbatim —
because a server resolves no mod translations, so a player-facing REASON rides the arguments, the
half no unformatted-text read reaches; reading a chat packet's component goes through a reflective
ladder (`getChatComponent` / `func_148915_a` / the field), as the getter is `@SideOnly(CLIENT)` and
a direct call compiles but throws on a dedicated server. `writeError` is the recorder's own failure
when recording one packet threw, recorded and logged instead of escaping — a recorder that throws
is killed by the pipeline's exceptionCaught, which would close the very connection it records.

`nav crystal-records <dim> <x> <y> <z> <slot> <JSON array>` arranges a fresh registered memory
crystal through its production writer and the console's inventory setter. `TelescopeDriveNavVerbs#handleNav`
owns the record schema: identity is explicitly body or point, a body names a registered dimension,
the coordinate carries three sector indices and three local block offsets, and the caller supplies
the observation tick, label, kind and detail. The records describe observations, not a lookup of where
a body is now. The fixture marks the new crystal already seeded so starter addresses do not alter
the declared observations; it does not edit the galaxy or any content registry.

`nav evidence <dim> <x> <y> <z> <slot> [fine|coarse]` is ARRANGE: it writes a fresh memory crystal
into the addressed navigation computer's slot through the carrier's own production writer, holding
BOTH response couplings as DERIVED_COEFFICIENT records — the values are the universe calibration's
own, the uncertainty exactly the requirement's derived precision (`fine`) or five times too coarse
(`coarse`, the refused one), so the probe states nothing a second time. `nav evidence-clear <dim>
<x> <y> <z> <slot>` empties the same slot. They arrange the site's database the way a reduction
will; neither performs a craft or asks the evidence gate.

`nav memories <dim> <x> <y> <z>` reads both actual item stacks in one command. Its source/ship arrays
carry the stored record quantities, while `sourceCrystal` and `shipCrystal` distinguish an absent
crystal from an empty one. The reader neither computes an identity key for the assertion nor predicts
the result of a merge. Copy and channel-sync actions can enter through `packet machine` (see its row):
the real decoder and server executor reach the console callback; GUI input and Netty/FML dispatch
remain outside that instrument.

## Comparator probes and observation instruments

Five `machine` sub-verbs are handled by `ComparatorVerbs` (`command/test/ComparatorVerbs.java`,
hooked from `MachineVerbs.handleMachine` when `args[0]` starts with `comparator-`, `MachineVerbs.java:360-363` and
`ComparatorVerbs.java:56-105`; `comparator-tailpose` and `comparator-fieldsample` are `ProbeVerbKind` READ).
None of them integrates a window, samples `ComparatorModel.read` or
picks a control result: measurement happens only on `TileComparatorController`'s own powered server
ticks. Verbs listed as `(none on failure)` or returning `ok:false` are stated per verb below.

### `machine comparator-info <dim> <x> <y> <z>` — READ

(`ProbeVerbKind` READ, `ComparatorVerbs.java:107-229`, `baseInfoMap` `ComparatorVerbs.java:232-307`.) Always replies `ok:true`.
When no `TileComparatorController` stands at `(x,y,z)`, `present:false` and every field below is present
filled with its absent default (`status:"ABSENT"`, `planMode:"MANUAL"`, `control`/`manualControl`
`"NOMINAL"`, zeros/false/nulls per `baseInfoMap`). When present (`present:true`):

- Formation & geometry: `formed`, `baselineM`, `isolationUnits`, `rangeModules`, `rangeLimitS2`
  (computed live via `installedRangeLimitS2(cfg)`), plus config echoes `baseRangeS2`, `rangePerModuleS2`,
  `leakFractionBase`, `armMassKg`, `powerPerTickRF`.
- Energy & run state: `enabled`, `storedFe`, `maxFe`, `planMode`, `dwellTicks`, `targetUncertaintyS2`,
  `manualControl`, `planControls` (string array), `planStep`, `control` (the CURRENT window control's
  enum name from `currentWindowControl()`), `status` (`operatingStatus`), `windowElapsedTicks`,
  `plannedWindowTicks`, `systematicFloorS2` (`lastSystematicFloorS2`, live-recomputed on powered ticks
  and reset to `0` on non-integrating ticks).
- Last window & refusal counters: `lastWindowStatus`, `lastWindowReason`, `overrange`
  (`lastWindowOverrange`), `lastWindowEndTick`, `lastWindowResidualS2` (refused residual on
  `OVER_RANGE`; JSON `null` when the field is NaN, e.g. before the first completed window),
  `overrangeRefusals`.
- Last RECORDED readout: `lastRecordedValue` and `lastRecordedUncertainty` (both JSON `null` whenever
  `lastRecordedTick < 0`, else the finite value — never `0` standing in for "none"),
  `lastRecordedSignal` (`SignalState.name()`), `lastRecordedTick`, `recordsWritten`,
  `integrationTicksTotal`.
- Carrier & its series: `hasCarrier`, `carrierItem` (registry id string or JSON `null`), `heldRecords`
  (`MeasurementLog.size()` — ALL quantities on the stick), `heldRawCount` (`rawRecords.size()` —
  `gravityGradient` samples only), `rawRecords`: array of `{quantity,unit,kind,value,uncertainty,tick,origin,conditions}`
  where `tick` is `record.observedTick()` and `conditions` is a list of `{key,unit,value,uncertainty}`
  with JSON `null` where that value or uncertainty is absent (`unquantified` → `uncertainty:null`,
  `exact` → `uncertainty:0.0`). Note `tick` is the space tick (`observedTick`), and a red test should
  compare `value`/`uncertainty` against the handoff instrument, not parse text.
- Live one-sample site preview (`sitePreview()`, `ComparatorVerbs.java:198-204` — samples the
  environment once NOW, never integrates): `environmentAvailable` (`preview.available`), `saddleQualifies`,
  `tailPresent`, `tailQualifies`, `magneticFieldPresent`, `localFieldT` (`null` unless `preview.available`),
  `tAxialS2`, `tidalMagnitudeS2`, `pullMagnitudeMS2` (last three
  JSON `null` when non-finite — `finite()` turns NaN/Inf into JSON `null`).
  None of `saddleQualifies`/`tailPresent` gates `ComparatorModel.read` (C37 `CMP-12`).
- Holds, trigger state and tail model (`ComparatorVerbs.java:209-226`): `spaceTick` (`SpaceSubsystem.spaceClock()`),
  `holdActive` (`isAnyHoldActive()`), `holdChunkTicket`, `holdSlotRef`, `holdShipLoad` (`getHeldShipId() != null`
  — the tile's tracked ship-hold reference, NOT a direct read of VS's `loadHeldShips` set), `holdShipId`,
  `triggerRingSize`, `triggeredWindowRunning`, `triggerReferenceB` (`null` unless a triggered window is
  running), `triggerStartSpaceTick`, `lastClosedSpaceTick`, `readout` (last readout line), and the site's
  `TailEventModel` parameters `tailEventSeed`, `tailEventRatePerSecond`, `tailEventDurationS`,
  `tailEventSecondsPerTick` (all `null` when `siteTailEventModel()` is `null` or non-finite).

### `machine comparator-bodies <cellKey>` — READ

(`ProbeVerbKind` READ, `ComparatorVerbs.java:309-347`.) Given any `GalacticCoord` cell key, replies
`ok,cellKey,sx,sy,sz,tick,bodies` where `sx,sy,sz` are `cell.sectorX()/sectorY()/sectorZ()` (`space load`
binds via `ofSectorLocal(sx,sy,sz,0,0,0)` — galactic lattice keys without `.` reload to the exact same
cell), `tick` is `SpaceSubsystem.spaceClock()`, and each entry of `bodies` (for `reg.bodiesAt(cell)`) is
`{dim,kind,massEarths,radiusEarths,definesFrame,cellKey,lx,ly,lz}` with `lx,ly,lz` = `positionInCell`
offset from `absoluteOf(cell.cellCentre(), tick)` in chart blocks. On a malformed key or absent universe
registry answers `ok:false,error:"malformed cell key"` or `"universe registry unavailable"` (no
`bodies`). A slot world is loaded onto a cell with `space load <dim> <sx> <sy> <sz>` (ARRANGE, replies
`ok,present,folder,lodIdentity,cellKey` where `cellKey` is the store key bound on that slot; on a
scratch store `space load <dim> <name>` binds store name `<name>` and `SpaceSlotPool.cellCoordFor(dim)`
stays null — `ComparatorVerbs` reports `environmentAvailable:false` there). Cleanup after releasing any
`chunk forceload` tickets (`chunk release`) is `space unload <dim>` (ARRANGE, `ok:true`, `SpaceVerbs.java:3657-3661`, saving all chunks via `SpaceSlotPool.unload` at `SpaceSlotPool.java:351-364` into `advRocketry/spacepool/cell_<store>` — `SpaceSlotPool.java:533-536`) followed by `space delete-store <storeName>` (ARRANGE, `ok:true`, `SpaceVerbs.java:3652-3656`, `SpaceSlotPool.deleteStore` at `SpaceSlotPool.java:401-407`): `space unload` alone leaves the saved blocks and
tile NBT on disk for the next `space load` of that store.

### `machine comparator-tailpose <cellKey> <alongFraction> <verticalBlocks>` — READ

(`ProbeVerbKind` READ, `ComparatorVerbs.java:435-585`.) Pure computation on the cell's magnetotail
model at `SpaceSubsystem.spaceClock()` — places, enables and writes nothing. Pose site is
`nose + alongFraction·length` metres along the anti-sunward tail axis (`alongFraction` outside `[0,1]`
refuses with an `error`) plus `verticalBlocks` world blocks of vertical offset; when `round(wy)`
leaves the buildable band `[6,246]` it retries the mirrored offset `-verticalBlocks` (`mirrored:true`,
`verticalBlocks` in the reply is the effective one), and if still outside it sends `error` (no `ok`).
A pose whose round-trip through `CellWorldMapper` and back differs from the requested position by
more than 300 m, or whose nearest event-free ring window within `q + ring + 10` ticks is absent, also
answers `error` without `ok`. Success replies `ok:true` with `cellKey,tick,alongFraction,verticalBlocks,mirrored,primaryDim,primaryKind`,
`noseM,lengthM` (env metres), `wx,wy,wz` (requested world position, chart blocks) and `qx,qy,qz`
(`Math.round` of `wx/wy/wz`), `lx,ly,lz` (primary's position in the cell), `ex,ey,ez` (env metres),
`tailPresent,magneticFieldPresent` (whether `env.sample` at the quiet tick carries a tail and a
field), `densityPerCm3,variability` (`null` when no tail), `localFieldT,quietTick,quietFieldT,quietFieldTAfterRing`,
`previewEventStart` (first event start in `[tick+50, tick+5q+50)`, JSON `null` if none), `peakTick`,
`peakFieldT` (`null` when `previewEventStart` is `null`), `quietFieldTAfterEvent` (`null` when not
sampled) and the `TailEventModel` parameters `tailEventSeed,tailEventRatePerSecond,tailEventDurationS,tailEventSecondsPerTick,durationTicks`.
The preview's field samples sit at `positionM` derived at `tick`; they are pose observations, not the
per-tick future series a parked machine's own ring reads as the orbital sweep moves its site.

### `machine comparator-fieldsample <dim> <x> <y> <z> [tickOffset [sampleCount]]` — READ

(`ProbeVerbKind` READ, `ComparatorVerbs.java:601-662`.) Pure read of the local field at one slot-world
position mapped through `CellWorldMapper.coordOfPoseWithin(cell, x+0.5, y+0.5, z+0.5)` and re-derived
at every sampled tick (`reg.absoluteOf(coord, tick)` — so the orbital sweep enters per sample). Tick
offset `tickOffset` (default `0`) is relative to `SpaceSubsystem.spaceClock()` and may be negative;
`sampleCount` (default `1`) is clamped to at least `1`. Replies `ok:true,cellKey,tick` (`firstTick`,
the space clock of the first sample), `fieldT` (magnitude of the first sample, `|B|` in tesla or `0` with no
field), `magneticFieldPresent,tailPresent` (at the first sample only), and `samples`: an array of
`{tick,fieldT}` for `sampleCount` consecutive ticks. Refuses with `error` (no `ok`) when the dim is
not a cell slot world, the universe registry is absent, the cell names no primary with properties, or
no environment is derived. For a machine aboard a VS ship its own site is the live world position of
its arms' midpoint (`siteContext` maps arm block centres through the ship's transform), so sampling
at raw subspace block coordinates reads the wrong position once the hull has moved from them.

### `machine comparator-config <dim> <x> <y> <z> <key> <value>` — ARRANGE

(`ProbeVerbKind` ARRANGE, `ComparatorVerbs.java:349-418`.) Calls the controller's production setters
only. Missing controller tile replies `{"error":"no comparator controller at this address"}` (no
`"ok"`). Keys (`key` matched case-insensitively; enum values case-insensitive):

| key | production setter called | notes |
|---|---|---|
| `mode` | `setPlanMode(MANUAL\|PLAN\|TRIGGERED)` | `value` `manual`, `plan` or `triggered` (case-insensitive); otherwise `error:"mode must be manual, plan or triggered"` |
| `dwellticks` | `setDwellTicks` | long `≥ 1`; `< 1` refused by setter → `ok:false,error:"refused config value",detail` |
| `targetuncertaintys2` | `setTargetUncertaintyS2` | finite `≥ 0`; `0` selects fixed dwell |
| `control` | `setManualControl` | `ControlConfiguration` enum name (`NOMINAL`, `FIELD_OFF`, `REVERSED_CURRENT`, `DUMMY_LOAD`); unknown name → `ok:false,error:"refused config value"` |
| `plancontrols` | `setPlanControls` | comma-separated enum names (blank parts skipped); non-empty valid list resets `planStep` to `0`; empty list refused by setter |
| `enabled` | `setMachineEnabled` | `Boolean.parseBoolean(value)` (`true`/`false`) |

Success reply: `ok:true,mode,dwellTicks,targetUncertaintyS2,control,enabled` (`control` here is
`getManualControl()` — read `comparator-info`'s `control` for `currentWindowControl()`!). Whole-tile
field `machine set-enabled <dim> <x> <y> <z> <bool>` also reaches `setMachineEnabled` through
reflection on `getMethod("setMachineEnabled", boolean.class)` (`MachineVerbs.java:688-716`) and replies
`ok,enabled` read back via `getMachineEnabled`; `machine try-complete <dim> <x> <y> <z>` (TRIGGER)
invokes `attemptCompleteStructure` reflectively and replies `ok,attempted,isComplete,tileClass`
(`MachineVerbs.java:717-753`); `machine stored-energy` calls `IUniversalEnergy.setEnergyStored` (`MachineVerbs.java:486-499`).

### Observation instruments (test mixins, OBSERVATION class)

Five mixins sit in the common `"mixins"` array (NOT `"client"` — a `client`-only entry never applies
on a dedicated server) of `src/test/resources/mixins.stellurgy.test.json` (`mixins.stellurgy.test.json:240-244`)
and are listed in `StellurgyTestMixinPlugin.OBSERVATION` (`src/test/java/dev/stannismod/stellurgy/test/trace/StellurgyTestMixinPlugin.java:164-165`)
— observation-only, queued only on harness test JVMs, never in production. They write through
`TestTrace` into `ServerEventLog` (`mark` before the act; `Events.assertInstrumentRan` checks the
instrument actually fired over a non-empty window):

| mixin | instrument | record type | target seam & when | payload fields |
|---|---|---|---|---|
| `MixinComparatorWindowDecision` | `comparator_window_events` | `comparator_window_decided` | `@Inject` at RETURN of `TileComparatorController#finishWindow` — fires once per completed window, BEFORE `pumpPorts` can move the carrier (`MixinComparatorWindowDecision.java:29-57`) | `dim,x,y,z` (controller pos), `status` (`lastWindowStatus`), `overrange` (`lastWindowOverrange`), `control` (enum name of control this window ran), `windowTicks` (actual integrated ticks passed to `finishWindow`), `endTick` (`endSpaceTick`), `recordTick` (`lastRecordedTick` AFTER this window — equals `endTick` on `RECORDED`), `value`, `uncertainty`, `signal`, `recordsWritten` (controller total AFTER this window's increment), `overrangeRefusals` (controller total AFTER this window) |
| `MixinComparatorStatusEdge` | `comparator_status_events` | `comparator_status` | `@Inject` at HEAD of `setOperatingStatus` ONLY when `status` differs from `c.getOperatingStatus()` and world is server-side — never repeats an unchanged status per tick (`MixinComparatorStatusEdge.java:25-42`) | `dim,x,y,z`, `status` (the new status string) |
| `MixinComparatorRecordHandoff` | `comparator_handoff_events` | `comparator_record_handed` | `@Redirect` on `IMeasurementCarrier.recordMeasurement(stack, record)` inside `finishWindow`: performs the ORIGINAL call with ORIGINAL args, records AFTER it returns and emits the returned outcome's `name()` (`MixinComparatorRecordHandoff.java:29-55`) | `dim,x,y,z`, `value`, `uncertainty` (from `record` handed over — exact `Double.toString` via `TestTrace.fmt`, round-trips exactly), `observedTick`, `origin`, `kind`, `quantity` (`quantity.key()`), `holderOutcome` (`NEW` / `IMPROVED` / `NO_IMPROVEMENT` as returned by `recordMeasurement`) |
| `MixinComparatorPlayerUse` | `comparator_player_use_events` | `comparator_player_use` | `@Inject` at RETURN of `TileComparatorController#handlePlayerUse` on the server side, after the click's own state write (`MixinComparatorPlayerUse.java:28-47`) | `dim,x,y,z` (controller pos in its world), `handled` (`handlePlayerUse`'s return value), `mode` (plan mode AFTER the click), `enabled` (after the click), `hasCarrier` (after the click — so a dock press reports `true` and a retrieval press reports `false`) |
| `MixinDataNetworkRecordCopy` | `wireless_record_copy_events` | `wireless_record_copied` | `@Inject` at RETURN of `DataNetwork#exchangeMeasurementRecords` on the server side (`remap = false`), after any sink write is committed (`MixinDataNetworkRecordCopy.java:30-52`) | `dim`, `srcX,srcY,srcZ` (source transceiver), `dstX,dstY,dstZ` (sink transceiver), `changed` (return value — records changed on the sink, `0` included), `sinkRecords` (sink carrier's total record count after the exchange) |

**Read `comparator_window_decided` carefully on a refusal:** `value`, `uncertainty` and `signal` come
from the controller's `lastRecorded*` fields, which on `OVER_RANGE` (or any refusal) keep the LAST
RECORDED reading's numbers (`NO_READING` and `0.0` before any recording) — they are NOT the refused
window's residual or uncertainty. Read `status` and `overrange` on the window record, match recorded
windows to `comparator_record_handed` / stick records by `recordTick` (= `observedTick`), and read a
refused residual from `comparator-info.lastWindowResidualS2`. Also note: when a red-witness replaces
the `holder.recordMeasurement(...)` statement, a guarded replacement that skips the call at runtime
skips the redirected instruction too, so `comparator_record_handed` events do not fire in that red run
even though `comparator_window_decided` still does.

### Mechanics-only cut window (stages an orphaned controller tile)

For `INV-MBM-34` scenarios that need a still-valid, still-ticking controller tile on a cell already
holding `air` without relying on a chunk-cache race: `OrphanTileCutWindow` is a server trace window
whose `open`/`close` pair is registered as `Kind.ARMING` mechanics instruments (`MechanicsInstrument.java:88-89`),
and `MixinWorldOrphanTileCut` is a `BEHAVIOUR` mixin (`StellurgyTestMixinPlugin.java:249-250`,
`mixins.stellurgy.test.json:245`) injecting at HEAD of `World.removeTileEntity` — mechanics children only,
never applied in e2e mode, and inert whenever no window is open. Its `open` arms suppression at one
exact dimension and block position (`OrphanTileCutWindow.java:40-42`); while the window is open,
removal calls at that position are refused and counted (`OrphanTileCutWindow.java:59-72`), so a
`block setmeta … minecraft:air 0` writes `air` into chunk storage before tile removal and leaves the
tile un-invalidated in `tickableTileEntities`. Its `close` removes the window and writes one
`orphan_tile_cut` record with fields `dim,x,y,z,suppressed,tilePresent,ticking`
(`OrphanTileCutWindow.java:45-56`); closing restores normal removal everywhere before the scenario
advances observation ticks.

## Data-bus and guidance-hatch instruments

`hatch data-info <dim> <x> <y> <z>` reads the actual bus data, capacity and type, plus each inventory
slot's presence, item count and data storage. Its slots are JSON objects. `hatch insert-data-chip
<dim> <x> <y> <z> <slot> <item> <amount> <type> <meta>` is a TRIGGER: it prepares the explicitly named
data item, then calls the bus's normal slot setter, including its automatic load/store decision.
The reply states the chip's actual supplied data and capacity before insertion; use `data-info`
afterwards to observe both endpoints. It refuses an occupied or missing target slot.

The `infra guidance-*` verbs are implemented in `TileDriverEnergyVerbs.handleGuidanceHatch`.
`guidance-info <dim> <x> <y> <z> <rocketId> <item>` reads the proxy slot, the named rocket's independent
computer slot, and both admission predicates for the offered item. `guidance-write` and
`guidance-take` enter the hatch's actual inventory methods; they do not write the rocket's slot
directly. Their arguments after the coordinates are an item, or `decrement|remove|clear` respectively.
`guidance-rocket-chip <rocketId> <item>` is the separate ARRANGE setter for that computer's input.
`guidance-settings <dim> <x> <y> <z> <mask>` states the saved toggle mask before linking.
`guidance-start-link <dim> <x> <y> <z>` enters the hatch's real linker-start callback, which disconnects
both sides and resets the ejection lifetime; it requires the explicitly supplied headless player
in that world. The general `infra unlink` verb only removes the rocket's list entry and is not
a substitute for this two-sided lifecycle action.

## Planet generation verbs

The `space` verb group as a whole is **not** enumerated above; these
rows cover only the planet-generation verbs. They exist because the questions they
answer are impossible to write down as literals: which cell holds an unrealized landable body depends
on the seed, and what that body IS depends on a derivation nobody has run yet.

| sub-verb | args | drives / observes |
|---|---|---|
| `gen-install` | `<density> <minSpacing> [seed]` | installs a `ClusteredGalaxyGenerator` (built over the server's own report-once latch, `serverDimensions().reports()`) on the SAVE's `UniverseRegistry` and binds a seed (default: the registry's world seed); the generator and seed it replaced are parked on the probe command until `gen-reset`. A world with no `<galaxyGen>` runs authored-anchors-only, so without this a procedural-generation test measures an empty universe. **Per-server, not JVM-global**: the generator is an instance field of that server's registry and the park is the command's, so a second server never sees it; a shared-server class still MUST pair it with `gen-reset` because the next CLASS on the same server would. `TelescopeDriveNavVerbs.java:1129` |
| `gen-empty` | — | installs `EmptyGalaxyGenerator` (`UniverseRegistry#detachGenerator`) — the void a pack's `<galaxyGen procedural="false"/>` has — parking what was in force exactly as `gen-install` does, so `gen-reset` restores it; replies `{"ok":true,"generator":"EmptyGalaxyGenerator"}`. For a scenario whose count of bodies or clouds must be its own: a save's own sky is procedural, so `gen-reset` alone does not leave an empty one. |
| `gen-reset` | — | puts back the generator and seed the save had before the FIRST `gen-install` or `gen-empty`, and replies `{"ok":true,"restored":<bool>}` — `restored:false` means nothing was installed (a reset with nothing to restore is a value, not an error). `TelescopeDriveNavVerbs.java:1129` |
| `find-procedural` | `<radius>` | the first cell in a box holding a body a ship could land on that has **no dimension yet** — the precondition of every realization test |
| `derived` | `<sx> <sy> <sz>` | what the DERIVATION says about that body, without realizing anything: the answer a telescope gives from across the system. Its purpose is to be compared against the realized world, so neither side is a literal the test wrote itself |
| `planet knowledge` | `<standingDim> <targetDim>` | what a TIER-1 pad standing on one world may be aimed at, asked of the production gate: a real rocket in the standing world answers `IPlanetDefiner.isPlanetKnown`. Reports `known` beside its two halves, `global` (the pack's authored floor) and `local` (what this body has learned), so a red test says WHICH source moved |
| `telescope crystal` | `<dim> <x> <y> <z> [namedDim]` | (existing verb, extended) puts a blank crystal in the machine, or - with `namedDim` - one holding exactly one address that NAMES that world. The extension exists because a survey teaches the world it is made from as it goes, so a crystal filled by sweeping here holds only what this world already knows: a test of the deposit needs an address no survey could have taught |
| `telescope starter` | `<dim>` | what a brand-new crystal knows, through production's own `ItemMemoryCrystal.ensureSeeded` (the navigation computer's insert path) on a fresh stack in that world; answers `addresses` and `crystalDims`. Needs no observatory - it is the baseline a survey is compared against |
| `telescope observable-distance` | `<dim> <x> <y> <z>` | READ: the reach the observatory's screen shows (`observableDistance`, `TileObservatory#getMaxDistance`) beside `complete`, whether the machine is formed — one reply |
| `telescope info` | `<dim> <x> <y> <z>` | (existing verb, extended) now also reports `crystalDims` - WHICH worlds the crystal in the machine names, read without touching anything. A test that had to call `deposit` to learn them would have performed the very act it was trying to observe |
| `telescope deposit` | `<dim> <x> <y> <z>` | presses the Deposit path on that observatory: the crystal in the machine is read into the KNOWN-SET OF THAT WORLD. Reports `landed`, `total` and the `dims` themselves - a test that could only read a count would have to guess which worlds a pad there may now aim at |
| `find-moon` | `<radius> [giant]` | the first cell in a box whose family holds a MOON, reported by `moonVariant` + `parentVariant` — the identity `realize` takes, so a test can mint a chosen member of a family instead of whatever the cell offers first. With the literal `giant` only a GAS GIANT parent is accepted: that kind is never a descent target, so "the parent has no world yet" is permanent for its moons rather than an ordering accident |
| `find-giant` | `<radius> [unrealized]` | the first GAS GIANT in a box of `radius` minimum spacings each way: `cellKey`, `variant`, `dim` (`INVALID_PLANET` while it is not a place) and `family`. With the literal `unrealized` a giant that already holds a dim is passed over — on a shared server an earlier scenario may have made the first one a place |
| `ledger-settle` | `<shipUuid> <galacticCellKey>` | materializes the cell and records the ship SETTLED at its centre through `ShipLedger#settle` — the call every way into a cell ends in, so production's settle observer (a giant becomes a place, MECH-UNI-13) runs as for a flown craft. A ZONED key is refused (`not a galactic cell key`): a key carries no lattice width. Given back by `ledger-forget` + `release <key>`; `CraftInZone` (test package) does all three |
| `client screen` / `close-screen` | `<guiId> <dim> x y z` / — | builds the server half of a GUI through production's GUI handler and makes it the sender's open container, or closes it — the state `PacketSenderCheck#hasScreenOpen` reads. A probe-opened screen, not a click |
| `client cursor` / `click` / `slots` | `<itemId> <count> [meta]` / `<slot> <button> <ClickType>` / — | the sender's open screen, slot by slot: `cursor` (ARRANGE) puts a fresh stack on his cursor (`minecraft:air` empties it); `click` (TRIGGER) hands one click to the open container's own `slotClick`, the call `NetHandlerPlayServer#processClickWindow` makes, so the slots' admission and stack limits decide what moves; `slots` (READ) answers the cursor (`cursorItem`, `cursorCount`) and every slot (`slot` number, `index` in its own inventory, the `inventory` class, `stackItem`, `stackCount`) in one reply. Not seen: the click packet's window id and transaction checks |
| `client can-interact` / `accept-info` | — / `<index> <coordCellOrDash> <tier> [mutate]` | the open nav console's dossier seam: `can-interact` (READ) answers the open container's own `canInteractWith` for the sender, so the reach gate is observable without moving a stack; `accept-info` (TRIGGER) selects crystal entry `<index>` for inspection and hands the container a body-info map the way the client's packet handler delivers it — `COORDINATE` set to the given cell key (`-` omits the key entirely), `ATMOSPHERE_DENSITY` fixed at `95`, tier read from the name — then answers what the dossier now holds (`fieldsNull`, `pressure`, `coord`, `tier`). `mutate` rewrites the caller-side map after the container has answered, so a reply that tracks it names a missing defensive copy. Any other open container is an explicit error |
| `client rocket-tile-screen` | `<dim> x y z` | copies a source tile through `StorageChunk.copyWorldBB`, spawns its owning rocket and builds its modular storage GUI through the GUI handler or an inventory's vanilla chest container; binds that exact screen through `RocketInventoryHelper`. Does not exercise the rocket's GUI-button packet |
| `client check-screen` | — | calls `RocketInventoryHelper.shouldAllowContainerInteract` for the sender's current container and returns `allowed`; exercises the access decision, not the player tick or the close-window packet |
| `client machine` / `entity` / `slider` | `<dim> x y z <id> [typed payload]` / `<dim> <eid> <id> [words]` / `<dim> x y z <id>` | a machine or entity packet, or a slider value, delivered to the server AS FROM the sender, with a typed payload (`byte:`/`short:`/`int:`/`bool:`/`double:`) |
| `client tile-byte` / `entity-state` / `machine-state` / `space-dim` | — | read-only: a tile's NBT key through `writeToNBT`; an entity's / machine's own writer read back by its own reader; the space dimension id |
| `client vs-index` | `<dim> load\|unload <uuid>` | a VS ship-index message to the client for that world |
| `client affs` | `radius\|bias\|open …` | the force-field C→S handlers called for the sender; the headless player gets a throwaway connection for that one call |
| `vulpes recipe-take` | `<dim> x y z <consume> <itemId> <count> [...]` | a recipe with one item and count per ingredient, started on that machine through the production claim |
| `vent info` | `<dim> x y z` | `powerPerOperation`: the price the vent asks its store per tick — the fan plus each scrubber that absorbed at its last scrub; `-1` for a port that is not an oxygen vent. Its scrubs themselves are the server log's `vent_scrubbed` (working, stored, price and `co2` — the zone's CO2 after the scrub, `-1` with no zone — so `working:0` can be told apart as "nothing to take" or "left CO2 it could have taken") |
| `config set oxygenVentPowerMultiplier` / `config get lifeSupportBreachVentRate` | `<value>` / — | whitelisted: the vent's power price, raised so two scrubbers cost more than its store can hold, whichever tick the vent scrubs on; and the breach rate, read so a test that must tell a breach from a room that kept its air knows a breach could show at all |
| `terraforming mark` / `load-helper` | `<dim> <cx> <cz>` / `<dim>` | records a chunk terraformed in the world's own record; calls production `load_terraforming_helper(false)` as a terminal or drill does. Loaded worlds only |
| `release` | `<galacticCellKey>` | removes one occupant from that galactic cell, as the sector-triple form does; no `drop-hold` in this form |
| `realize` | `<sx> <sy> <sz> [variant]` | mints the dimension for that body through the production `PlanetRealizer` and reports the world's own properties + whether the body is now a descent target. **`variant` names WHICH body of the cell** — a cell holds a planet and the moons sharing its address; `0` (the default) is the planet, and a test that wants a moon must say so, exactly as a descent does. Also reports **`moon`** and **`parent`**: a moon realized before its parent would be written down as a plain planet at the parent's own orbit, and without those two fields the probe would answer `ok` for a world that is wrong in the one way that matters |

## Ship flight model verbs

`vs flight-model-with-mass-frame-by-id <dim> <shipId>` reads the same cached model as
`flight-model-by-id` and separately measures `measuredMass`; its field schema is emitted by
`ProbeShared.massFrameMap` (`ProbeShared.java:492`) [V]. Geometry is in ship-frame metres;
inertia is about that centre in kg·m², ordered by columns. No current hull yields `null`, without
substituting that measurement for the cached model. The separate reading distinguishes an asymmetric
hull from a stale model while leaving the ordinary model read cheap.
`vs mass-with-chunk-reload <dim> <shipUuid> <cx> <cz> <y> <drop>` exercises the full mass source
against a saved armor-stand chunk and a living body at its boundary (`MassReloadProbe.java:19`).
Use `drop=false` as the already-loaded control and `drop=true` to unload the saved chunk before
reading the frame. The query's own lava check can reload it and add its saved entity during the
crew walk. `completed`/`hasFrame` distinguish a computed answer from `thrown`; `loadedBefore`,
`loadedAfter` and `markerReloaded` establish that the stimulus actually fired. The observed caller
chain is `crew_mass_entity_loaded`, armed only around the mass read in the test world. This invokes
the source directly, not `ShipMassTrigger`, so the trigger's catch cannot conceal its failure.
Preparation uses the normal chunk save/unload and entity-unload sweep and removes both fixture
entities afterward; it does not edit the entity list or inject a mutation into the mass loop.

| sub-verb | args | drives / observes |
|---|---|---|
| `vs flight-model` | `<dim> <afcX> <afcY> <afcZ>` | READS the flight model the flight computer at that block address holds: `found` (a computer is there), `model` (`null` before its first survey or off a ship) with `mass{structuralKg,contentKg,crewKg,reactionKg,totalKg}`, `propellantKg{<fluid>:kg}` (the pool aboard as last measured; empty when unmetered), `starvedFor[...]` (propellants idle drives wait for), `gravity` m/s², `twrLIVE`/`twrDESIGN` (+ `…Infinite`), `canHoverLIVE/DESIGN`, and `directions.<DIR>.{design,live}.{sustained,burst,sustainedAccel,burstAccel,burstSeconds(+Infinite)}`, and `bill` (C10 STAT-25: `metered`, `regimes[{propellant,exhaustVelocity,usableKg,deltaV}]`, `noBody` — null, or why there is no body below — then `startY`, `lineY`, `surfaceY`, `ascent`/`landing`/`climbBack` `{outcome,deltaV,propellantKg,altitude,speed}` (`climbBack` null when the landing does not stop) and `canClimbBackOut`; `null` when the readout carries none); plus the live `saturated` and `wheelFill`. An infinite figure is `null` with its flag, because JSON has no infinity. Keyed on an address, which names one tile. |

| `vs motion-go-to-ship-by-id` / `vs motion-hold-ship-by-id` / `vs motion-go-to-surface-by-id` | *(ARRANGE)* `<dim> <shipId> <targetShipId>` / `… <targetShipId> <range>` / `<dim> <shipId> <surfaceDim> <x> <z>` | hand the motion slot of the flight computer of the ship NAMED by its physics id a `GO_TO` a ship (by its durable id), a `HOLD` within range of one, or a `GO_TO` a point of a planet's surface, through the computer's own `issueMotion` (ship-guidance MECH-GDN-01). Flies nothing itself: the craft's guidance does, on its own ticks. Answers as `motion-read-by-id`. `afcResolved:false` = no computer for that name here; a target id that is not a uuid answers `error` and issues nothing |
| `vs motion-read-by-id` | *(READ)* `<dim> <shipId>` | what that slot holds: `state` (`EMPTY`/`ACTIVE`/`REFUSED`), `kind`, `target` (`ship <id>`, `surface <dim> (<x>,<z>)` or `orbit <dim>`), `refusal`, `declinedBy` (for `JUMP_DECLINED`, the lang key of what declined the jump, ship-guidance MECH-GDN-13), `advisoriesGoneThrough` (always an array: the lang keys of the jump gate's advisories the intent's latest jump went through, empty for none, MECH-GDN-13), `arrived`, `leg` (`TO_THE_TARGET`/`CLIMB_TO_SPACE`/`INTO_THE_SHELL`/`JUMP`/`WAITING_FOR_THE_TARGET`, ship-guidance MECH-GDN-12, -15) — each `null` where it does not apply — and `worldTick`, the craft's world clock at the reply, the clock its `motion_arrived` / `motion_refused` / `motion_jump_advised` records are stamped on; the records carry the intent's `target` in the same form, and `motion_jump_advised` the advisories gone through as a JSON array `advisories` |
| `space auto-takeoff` | *(TRIGGER; `status` form READ)* `<dim> id <shipId> [toggle\|status]` | presses the take-off key of the pilot seat in that ship's shipyard — the flight computer's own entry the seat's packet calls, which hands the motion slot `GO_TO` the orbit (or, pressed while it flies that order, empties it) — and answers `seatFound`, `afcResolved`, the slot's `state` and `target`. Does not see the client keybind or the seat's pilot guard |

The `fixture rocket` variant **`no-reverse-hull`** is the `with-pilot-seat` hull without the pushers that
drive it backward along its helm's forward axis — forward, sideways, up, down and every turn kept. The
variant **`heave-only-hull`** is the same hull without any horizontal pusher: its main engines and four
lifters at the corners beside them lift it, the pushers under the column's ends press it down, and nothing
pushes it forward or sideways.

**Stale by construction**: the rates quoted in the `vs` row above (the slew at "the
observed 2 rad/s", 21 blocks flown aboard) were measured under the flat 40 blocks/s² / 4 rad/s²
authority of the old model; a craft gets what its actuators give.

## Launch gate, planetDefs authoring and telescope photometry verbs

Every row below is READ-ONLY except `telescope whole-system`, which presses a machine button the way a
GUI click does. Names are code symbols in `command/test` classes; no line numbers (they move).

| verb | args | drives / observes |
|---|---|---|
| `config set rocketThrustMultiplier` | `<value>` | whitelist entry added. `StatsRocket.getThrust` reads it on every call, so a runtime flip reaches the next launch — the launch-gate tests drive one craft across the threshold by the multiplier alone |
| `config set firstProbeDelayTicks` | `<value>` | whitelist entry added. The probe driver reads it on every tick it waits, so a test sets zero and the first night decides alone, on a server that runs no day of play |
| `config set telescopeResolveMarginMagnitudes` | `<value>` | whitelist entry added. Read at every detection; a test states the shipped margin instead of inheriting an earlier scenario's, and can take it to zero |
| `config set terminalReadoutTailRows` | `<value>` | whitelist entry added. The satellite terminal states its configuration's value live at each contact, so a booted test can shrink the raw tail mid-run and the next contact re-asserts the bound while the map keeps its aggregates. No test drives it yet; the entry exists so that booted leg can be added without touching production again |
| `config set satelliteDifferentialBaseRangeS2` | `<value>` | whitelist entry in `WorldAdminVerbs`; server-local (`needsSync=false`) base differential range limit in s^-2 read by satellite bring-up — flipped per scenario and restored by the caller (C4, satellite `MECH-SAT-35`) |
| `config set satelliteDifferentialRangePerModuleS2` | `<value>` | whitelist entry in `WorldAdminVerbs`; server-local per-`RANGE`-module range addition in s^-2 (`< 0` disables the channel via guard, `0` is base-only, C4, satellite `MECH-SAT-35`) |
| `config set satelliteRescueRadiusBlocks` | `<value>` | whitelist entry in `WorldAdminVerbs`; server-local proximity rescue reach in blocks (`<= 0` disables rescue entirely, C4, satellite `MECH-SAT-36`) |
| `config set satelliteRescueHoldSeconds` | `<value>` | whitelist entry in `WorldAdminVerbs`; server-local continuous R-hold duration in real seconds converted to `max(1, round(s*20))` server ticks (C4, satellite `MECH-SAT-36`) |
| `space gen-config` | — | the generator the save's `UniverseRegistry` has in force (simple class name) and, for a procedural one, the `GalaxyGenConfig` it was BUILT from — scalars, `starTypes`, `galaxyTypes`, `reservedGalaxies` — read off the generator, past `populate`, not off the pack's staging field. `config:null` for a generator that carries none (authored-only), as a value |
| `space anchor` | `<starId>` | the galactic anchor the registry holds as DECLARED for a star: `declared`, `galaxy` (`home` or `gx,gy,gz`), `local`. `declared:false` for a star that declared none — it then has a fallback coordinate, not a declaration. Both forms carry `cell`: the absolute cell the registry PLACED the star at (`coordForSystem`), declared or fallback, `null` with no placement — what `space cell-info` is then asked about |
| `planet authored` | `<dim>` | STRICT lookup (an unknown id answers `found:false`, unlike `planet info`, which describes the overworld): the fields the XML loader DECIDES — `parent` and `children` (both halves of the link), clamped atmosphere and gravity beside `mass` and `radius` (one read, so a stated gravity can be compared with the bulk stated after it), `gasGiant`, `orbitalDistance` (as stated, from what the body orbits) beside `solarOrbitalDistance` (what production answers as its distance from the STAR — a moon's parent's), `terrainSource`, `terrainWorldType`, `usesCustomWorldInfo`, `laserDrillOres[{item,meta,count}]` as resolved stacks |
| `planet named` | `<name>` | every REGISTERED dim whose body carries exactly this name — a list, never "the first" — so a body whose id the allocator chose can be found by what the pack stated |
| `planet orbit-line` | `<dim>` | READS a world's atmosphere↔orbit line as production reads it (`DimensionManager.orbitLineOf`, STRICT lookup): `line` (world Y; `null` for a world with no radius and no stated line), `stated` (whether the planet file's `<orbitHeight>` is set), `radius`, `loaded`, and `entryCeiling` — the line capped below the physics clamp, the number a ship's takeoff actually fires above (`null` when there is no line or the world is not loaded). A second argument is refused: stating is the verb below |
| `planet state-orbit-line` | `<dim> <blocks>\|unset` | STATES the planet file's `<orbitHeight>` for that world (`unset` clears it), then answers as `planet orbit-line` — the arrangement a mechanics test uses for a low line, since the config key that did that is gone. A setter: a shared-server scenario that states one clears it. A separate verb so a read and a write differ by name |
| `oredict get` | `<name>` | Forge's ore dictionary through the NON-creating lookup (`getOres(name,false)` — the plain overload reserves the name by being asked): `exists`, `entries`, and `first` {item, meta, count}; the count is reported because handed-out stacks are the dictionary's own prototypes. Not in the tab-completion list |
| `oredict empty` | — | every name reserved but holding no stack — what a pack can reference that resolves to nothing |
| `star get` | `<starId>` | also reports `planetBodies[{dim,name}]` — the BODY the star holds under each id. The star keys its bodies by id, so it can hold a different body under an id than the dimension registry does (C29 DIMID-1); `planetDims` alone cannot show that |
| `telescope system` | `<sx> <sy> <sz> [name] [retinue] [size] [temperature]` | (existing verb, extended) `retinue` asks the generator in force to derive that many worlds around the minted star (only under a deriving generator; the reply's `retinue` is what was ASKED); `size` (Suns) and `temperature` (hundredths of Sol) set the star's bulk, and the reply now carries `size`, `temperature`, `retinue` — what its brightness is made of |
| `telescope whole-system` | `<dim> <x> <y> <z> <true\|false>` | the operator's choice of following a detection to its bodies, PRESSED through the machine's own `useNetworkData` with the toggle's packet id (read off the tile by the constant's name) as a `FakePlayer`; pressed only when the current choice differs. Replies `wholeSystem` as the machine reports it after, and `pressed` |
| `telescope entries` | `<dim> <x> <y> <z> <sx> <sy> <sz>` | what the crystal holds about ONE system: `bodies` (distinct records the system's bodies make, by production's `TelescopeScan.entryFor(..).identityKey()`), `held` (how many of those the crystal has), `atAnchor` (the bare-address record `entryForSystem` writes), `beyondAddress`, `namedDims`, and `foreign`/`foreignCells` (other records the registry attributes to this system). Bodies made out ⇒ `held == bodies`; address alone ⇒ `atAnchor` with `beyondAddress == 0`. `ok:false` + `reason` when no system owns the cell or no crystal is present |
| `telescope sees` | `<dim> <x> <y> <z> <sx> <sy> <sz>` | production's photometry (`TelescopeScan.detect` asked with no aperture) for every system that look holds, FROM this observatory: `anchor`, `apparentMagnitude` (dust included; non-finite ⇒ `null`), `distanceLy`, `extinction`; beside them the configured `limit`, `resolveLimit` and `obscuredAt`. It does NOT say what registers — that comparison is the survey's decision, and a caller wanting it runs the survey |

## Test coverage
`SkyOwnerWindow` is a client-owned recorder opened through `ClientInstruments#mechanicsRows`.
It observes the real world-load listener's base-field assignments and the renderer selected and
invoked by the native sky pass. Its base-field accessor does not call the provider's lazy selector.
Every completed listener invocation is reported, including zero assignments; a completed vanilla
sky pass reports an explicit absent custom renderer. Closing the window releases its world references.

`HyperspaceSkyWindow` observes one completed native sky pass, including a false selection and zero
corridor submissions. Its world identity comes from the replicated client state; the server dimension
is read separately through `sky-fixture`. Actual ring draws and ordinary cell backdrop calls are
counted within that pass, alongside the local player's posture. Its key-code reader reads the current
sneak binding. The vanilla passenger-packet observer reports the applied result even if the client
could not resolve the vehicle; waiting for that packet does not wait for successful mounting.

`SkyFrameWindow` publishes one completed native sky frame, bracketed by pure-recording insertions
in the live boundary-sky mixin: frame begin clears the window's arrays, every `drawBody` attempt
appends the identity production drew it under (`dimId`, `kindOrdinal`, the source position and
radius in chart blocks), appearance classification appends its ordinal and dark verdict, and frame
completion writes the `sky_frame_sample` record — the frame's counts and details, the
classifications, and the `drawnBodies` array, empty when nothing was attempted, so missing
geometry remains observable.

`GasHarvestWindow` records one completed native flight update for its selected rocket, including
absence of a timing call or mission. The law redirect calls the original once on unchanged inputs;
the constructor observer reads the real mission and its input duration. Native packet application
reports the literal encoded gas key and the actual resolved fluid, including null resolution, so a
missing gas remains a verdict input. It does not manufacture a mission or force the orbit handler.

This file **is** the test-support layer; it is exercised transitively by `src/test/` scenario suites
(subsystem `test-suite-map`) rather than by unit tests of its own. Round-trip verbs (MECH-ART-04/05) act as
in-harness assertions of the C1/C2 contracts.

## Failure modes & edge cases
- Reflective coupling to private field names (`destinationDimId`, `myIdStr`,
  `targetIdStr`, `set-state` keys) — a rename in the owning class silently degrades the probe
  to `Integer.MIN_VALUE` / an `{"error":…}` blob instead of failing loudly. `:9916`,`:14243`
- `RocketEventRecorder` counters are never reset within a server; a test that
  reads absolute `event-counts` (rather than a delta) on a shared server can see counts leaked from a prior scenario
  (they do not leak across SERVERS). `FixtureVerbs.java:1004`
- `escapeJson` is not a complete JSON string escaper (no `\t`/`\b`/`\f`/`\u00xx`);
  a probe echoing arbitrary text (e.g. a mod block-id or exception message containing a tab/control char)
  emits invalid JSON that the harness parser may reject. `:9978`
- The `getUsage` string (`:65`) lists ~20 verbs but ~50 are registered (missing
  `assembler`, `satellite-builder`, `config`, `star`, `entity`, `player`, `mission`, `docking-port`, …) —
  stale help text; cosmetic, test-only.

## Open questions

Decision mechanics instruments are declared in `MixinDecisionFixtureArrangement` and classified
in `ProbeVerbKind`. They install typed doctrine or controlled sensor receipts and read host audit;
they never evaluate the selector, submit its commands or create authoritative target bodies.
The mixin is explicitly behavioural and is excluded from e2e/M1 children.
- Exact success-field schema of the largest handlers (`rocket`, `player`, `infra`, `satellite`) was mapped at
  the sub-verb level, not field-by-field for every branch; individual response keys beyond those cited were not
  each read.
- Whether any scenario relies on absolute (not delta) `event-counts` — would turn the never-reset-counter hazard from a
  latent one into a real cross-test flake; not verified against `src/test/`.
