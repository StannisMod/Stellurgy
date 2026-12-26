---
id: test-suite-map
packages: [test, test/unit, test/server, test/client, test/integration]
files: 466            sloc: 102917  # both RECOUNTED live 2026-08-20 on the merged tree — never incremented, always re-taken
entrypoints: [MinecraftBootstrap#ensure, AbstractSharedServerTest#startSharedHarness, AbstractHeadlessServerTest (ext lib), AbstractOwnBootClientTest (ext lib)]
depends-on: [ALL — the suite is the second oracle for every gameplay subsystem]
depended-by: []
contracts: [C1, C2, C3, C4, C5, C6, C7]
source-sha: 71368140 (tier COUNTS re-measured 2026-08-17 against the tree; they had drifted
  far - unit 46->124, server 151->221, client 27->67 - so treat any other number here as of
  its own sha, not as current)
confidence: high
---

## Purpose

Client mechanics instruments are admitted by exact class and member in
`ClientInstruments#mechanicsRows`. Fixture arrangement and direct mechanic triggers are classified
there separately from readers and recorders. Player-path tests use `ClientInstruments#rows`, which
does not admit those fixture operations. `RocketEngineSoundWindow` owns an unspawned rocket and its
real engine sound; its update trigger reads the actual client world, including a native disconnect
and reconnect. It does not register a substitute sound implementation or simulate the audio mixer.
`OrbitalRegistryWriteWindow` owns a real, unplaced client registry tile and public inventory input.
Its raw persisted selection names a satellite delivered by the native server packet. It feeds the
public WRITE handler and captures both slots before and after in the same client call. This checks
client-side admission; the server registry matrix exercises native scan, selection and write packets.
Neither instrument claims to test the GUI input path.

`SkyFrameWindow` samples one completed native sky frame, including an unchanged frame, by its window
handle rather than by waiting for desired contents. `MixinBoundarySkyEvents` records submitted label
text, actual backdrop inputs and emitted cloud/star order; its classification observations leave the
native decision unchanged. The mechanics-only `SkyCloudInputWindow` owns a separate real `ServerView`
fed through `PacketSystemBodiesSync`'s writer and decoder. Its constructor invoker and renderer-input
redirect are classified as behaviour mixins and are excluded from player-path boots. An unarmed
renderer still reads the ordinary connection. This fixture isolates pass ordering and empty updates;
`BoundarySkyRendersInSlotCellTest` separately links a real generated cell's producer, received packet
and completed frame. `SkyLabelsStartupGroupTest` runs its sky-label startup configurations on fresh client
instances and observes its console packet, encoded NBT and client application at native returns. Pure
weave-gate flag decisions are pinned separately in `testUnit` (`INV-MIX-01`, `test/unit/StellurgyMixinPluginTest.java:48`).

The parked-viewer method advances the owned server's orbital clock, observes a changed body frame,
then compares submitted body identities across native frames after separate packet fences. The
clamp methods compare received body inputs with the actual size-law arguments and submitted vertex
extent; independent framebuffer comparisons check the minimum marker and maximum sky margin.
These checks cover nonzero bearings. Exact coincidence with a body's centre still needs an explicit
display rule and remains owed in CON-C14-16.

`HyperspaceSkyWindow` connects replicated world selection to real corridor submissions and pixels.
The sky-owner group arranges standing, crouching and vanilla-boat riding; this is a sky-selection
mechanics test; it does not exercise ship/deck physics or jump entry.

`GasHarvestClientGroupTest` observes a native station-rocket departure and the resulting mission
packet with real fluid hatches. Its inherited matrix also runs in `GasHarvestInfiniteBudgetClientTest`
under that class's infinite-budget startup configuration. The source hold distinguishes
compatible free space, full tanks, an incompatible gas and space beyond the finite budget. Planning
must leave those contents untouched. The timing-law input/output is compared with the constructor
and decoded client mission; the pure pressure curve remains in `GasHarvestTest`. This covers the
planning and packet joints, not rocket assembly, launch-menu input or mission completion.

Maps the 235-file / 39 607-LOC `src/test/java` tree — the second, independent
oracle for the mod's contracts (methodology §8). Every gameplay subsystem doc's
`Test coverage` section should point back here. This doc is a *coverage map*: it
groups the ~1040 `@Test` methods across 231 test classes (+4 infra/helper files)
by harness tier and by the subsystem/contract each pins. It does **not** restate
assertions — those live in the individual subsystem docs' `INV-* → test` rows.

## Responsibility boundary

Owns: the test-harness architecture (bootstrap, three lifecycle base classes,
the `/stellurgytest` probe as the sole world-mutation surface, the recipe kit,
fixtures), the tier taxonomy, and the `_documentsKnownBug` / `@Ignore` inventory.
Does NOT own: the `/stellurgytest` verb *catalogue* (that is `stellurgytest-probe-catalog`,
`command/test/` in `src/main`) — tests are its clients, not its definition.

## Key types (harness infrastructure)

| type | file | role |
|------|------|------|
| `MinecraftBootstrap` | `test/MinecraftBootstrap.java:26` | idempotent pure-JVM bootstrap: calls vanilla `Bootstrap.register()` only, synchronised on the class; no proxy, no galaxy, no mod state |
| `StellurgyTestConstants` | `test/StellurgyTestConstants.java:10` | stable seeds/dim-ids: `stellurgy.tests` gate, seed `0x4151544553544C`, dims 9001-9004 |
| `AbstractSharedServerTest` | `test/server/AbstractSharedServerTest.java:67` | class-scoped single dedicated-server JVM (`@BeforeClass`/`@AfterClass`); 172 subclasses |
| `AbstractHeadlessServerTest` | ext `com.github.stannismod.forge.testing.junit` | per-`@Test` fresh dedicated-server JVM; 26 direct subclasses (restart/isolation tests) |
| `AbstractOwnBootClientTest` | ext lib | boots server + real MC client bot, its game directory seeded by `startFiles()` when a test types one (a `GameDirSeed`); 25 subclasses (`client/`) |
| `RealDedicatedServerHarness` / `TestClient` | ext lib | server process + `/stellurgytest` command client (`client().execute(...)`) |
| `Events` | `test/Events.java` | waits for an EVENT instead of sampling a value: `mark()` before the action, then `await(type)` / `assertChain(A,B,C)` over the side's ordered log — the server's is `test/trace/ServerEventLog`, an instance field of that server's `SideTrace` (a test mixin puts the `SideTrace` on the `MinecraftServer`), fed by the stateless `ServerEventRecorder` and read through the probe's `invoke-static` (`ServerEventLog.markReply` / `sinceReply`); it replaced the production `command/test/TestEventLog`, now deleted, so a shipped game carries no log. `markInstrumented()` additionally asserts the test-only mixins were installed, without which a mixin-sourced absence means nothing |
| `TestTrace` / `test/mixin/` | `test/trace/TestTrace.java`, `test/mixin/*` | the test-only mixin tree and its side router. Queued in a harness-launched JVM only (`mixins.stellurgy.test.json`, named in the harness coremod's own code, `ForgeTestCoreMod.CONSUMER_CONFIG`), so an observation a test needs never becomes a line a shipped game runs |
| `TestBindingsCheck` | `test/contract/TestBindingsCheck.java:639` | reads clause introductions in topological Git order, including per-parent merge diffs, so a definition committed only by a merge still supplies an older `FOR:` source; unread history remains a failure [V] |
| `AssetBindingsCheck` | `test/contract/AssetBindingsCheck.java:54` | pure static judge of model/parent/texture/`missingno` resolution, blockstate model refs and expanded blockstate variant/format/texture-sprite checks (`blockstateVariantProblems`, `missingVariantKeysProblems`, `fluidModelRequiredVariants` covering JSON variants and `.mtl` OBJ material replacements), exact-case packaged asset paths under `ResourceLocation` lowercasing, `.obj` literal paths and `renderOnly`/`renderPart` groups of the bound model, holder item model bindings, recipe JSON `type`/shape/`_factories` bindings and the two-sided reasoned debt ratchet (`applyDebt`); exercised by `test/unit/AssetBindingsContractTest.java:52` in `testUnit` (no boot), pinning `INV-CLR-45`, `INV-CLR-46`, `INV-CLR-47`, `INV-BCMP-11`, `INV-RCP-07` (helpers also pinned under `INV-VSK-51` and `INV-LVP-43` in the same class) [T] |
| `LangPackCheck` | `test/contract/LangPackCheck.java:57` | pure static judge of lang pack `pack.mcmeta` `pack_format` 3, lowercase locale filenames and exact domain locale sets, literal (`getLocalizedString`/`I18n.format`/`translateToLocal`/`new TextComponentTranslation`/`tr`/`messagePilot`/`reportToCrew` plus `affs` key-prefixed literals) and derived `affs` display-key completeness, `ru_ru` coverage ceilings and two-way exemptions, plus vanilla glyph-width metrics; `main` also verifies source, processed and built-jar entries and runs a real `Locale` smoke over the unwrapped jar with a `LegacyV2Adapter` negative control. Invoked as Gradle `checkLangKeys` JavaExec (`build.gradle:608`, `dependsOn 'jar'`) and unit-tested in `testUnit` (`test/unit/LangPackContractTest.java:72`, no boot), pinning `INV-LANG-01`..`INV-LANG-04` [T] |
| `BlockFlagCheck` | `test/contract/BlockFlagCheck.java:52` | pure static judge of non-full-cube world model `Block` flags: resolves blockstate world model refs (JSON `elements` `parent` chains — rotated bounds, 64 subcell centres and six 16×16 face grids at `0.05`; `.obj` scaled bounds, `+X` ray parity at 64 subcell points and six 8×8 grids at `0.13`) and maps blockstates to `Block` classes across `StellurgyBlocks`/`LibVulpesBlocks`/AFFS/MaterialRegistry/VS `BaseBlock` registrations, resolving `isOpaqueCube`, `isFullCube`, `lightOpacity` (`Block` ctor virtual dispatch plus literal `setLightOpacity` rules) and `doesSideBlockRendering` over `extends` chains to `Block`, plus `forge:fluid` `isOpaqueCube=false`. Fails closed on unmapped non-fluid blockstates, broken/cyclic `extends` chains, non-constant returns, unresolved models, anonymous `new` bodies on non-cube sites and conflicting registry mappings; full-cube-only blockstates are exempt. Does not see TESR/renderer-drawn geometry, per-blockstate-value flags or `getRenderLayer`, and `.obj` checks use volume ray parity (blind spots stated in `INV-BLK-09`). Unit-tested in `testUnit` (`test/unit/BlockFlagContractTest.java:30`, no boot) with zero corpus offenders, pinning `INV-BLK-09` [T] |
| `MixinTargetCheck` | `test/contract/MixinTargetCheck.java:162` | offline ASM judge of mixin `method` selectors, `@Overwrite`, `@Shadow` and member-referencing `@At` targets on classpath bytecode, listing absent targets/owners separately from member mismatches; pinning `INV-TST-24` [T] |
| `ProbeVerbCheck` | `test/contract/ProbeVerbCheck.java:182` | offline judge of `stellurgytest` command literals in probe-executing call positions against `TestProbeCommand` top-level groups and `ProbeVerbKind.of`; pinning `INV-TST-24` [T] |
| `MachineRecipeEndToEndKit` | `test/server/MachineRecipeEndToEndKit.java:44` | generic recipe-pipeline fixture driver; parses `/stellurgytest` JSON hatch positions, no hardcoded item/fluid identities |
| `WorldCommandFixtures` | `test/server/WorldCommandFixtures.java` | shared `/stellurgytest world`/`dim` command fixtures (no `@Test`) |
| `ClientGuiTestSupport` | `test/client/ClientGuiTestSupport.java` | client GUI helper (no `@Test`) |

## Tier taxonomy

Client control scenarios drive device input through `PlayerInput`; `keyEdges` puts an ordered batch
in one keyboard poll, including the physical held state sampled while Escape opens a screen and
drains the queued edges (`PlayerInput.java:199-212`) [V]. `ClientBot.rebindKey` is a mechanics arrangement through the
controls setter and returns the previous code for restoration. `reportKeyBindings` reads registered
codes and context identities without evaluating their predicates. The bridge command kinds remain
owned by `BridgeCommand`, which refuses a rebind in an e2e child (`ClientBot.java:528-534`,
`BridgeCommand.java:49,118`) [V].

Model-window evidence belongs to one named body in its original client world. A neighbour's
render call can establish hook liveness, but cannot establish this body's rotation or maximum
angle (`test/trace/RemoteModelWindow.java:126`); the summary identifies the subject explicitly.
For field-boundary evidence, its named-craft mode counts known coverage, raw-AABB containment
and actual world-stone support on the same body's render samples. `CraftFieldReading` reads only
the addressed craft; unknown geometry or field data cannot count as a no-field premise. A window
opened before relocation also counts covered rotations and outside-field rotations separately,
with the client-tick gap from the last covered sample to the first outside sample. A later upright
sample cannot erase an earlier wrong frame during the transition.
For orientation during motion, the oracle is the addressed client's actual hull render transform,
not its tick pose or a duplicated interpolation formula. The same sample records their angular
gap, so a window on a settled hull cannot stand in for an observed inter-tick turn.
`RemoteModelWindow.inspectField` reads the addressed body's field without asking the render gate.
The late-observer arrangement looks away until both fields are known and both render counts are
still zero, so an earlier render cannot seed the correct host by accident. Two windows observe
the same body; the peer closes second and covers every frame in the host window.
Its ongoing-host phase uses `RemoteModelWindow.openWithTwoCraftFields` to read both field
premises on each same model call. The former field is withdrawn before the new capture, then
returned; it cannot overrule the already established new episode.

`FieldHostDataWindow` withholds provider data only inside its addressed remote body's actual
model call: unavailable enumeration, an omitted host physics object or missing host chunks.
It records the actual selected host and returned rotation on every call. After closing that
fault scope, the same call reads both genuine underlying fields and the published owner, so an
injected outage cannot silently replace a missing overlap premise. Unrelated game reads use the
real providers. Removing the window restores ordinary reads; recovery is judged by the normal
two-field model oracle.
Its emitter mode withholds the selected craft's published sources and reports its actual
emitter state as unresolved inside that model call, without changing the stored source or tile.
Separate counters show whether a real source was withheld and the readiness read was reached;
the underlying device fields are read normally after the scope closes. The device-only scenario
runs with built-in ship gravity off, so a built-in source cannot mask unknown emitter state.

The client state reader reports `playerEyeHeightBlocks` from the actual player beside its
position, so aiming an observer need not assume a fixed eye height.

`PlayConnectionPacketWindow` retains one actual decoded host-publication Runnable on its original
handler. It observes the real body-host setter after recipient validation. Releasing that job
after a real reconnect separates it from a fresh publication on the new connection. The real
disconnect's unload entry also exposes a closed channel while its handler and world are still
current; this distinguishes the open-channel guard from the connection-identity guard.
The observer is re-seated only after its actual support chunk arrives. Its zero velocity is
linked through `client_entity_velocity_applied`, whose components are the packet's integer
eight-thousandths of a block per tick, and position is checked across the model window. A
successful teleport alone cannot establish that a remote client has received its floor.

`CraftCandidateReadWindow` scopes provider failures to its own explicit synchronous client reads;
unrelated gameplay reads remain genuine. Its warning count observes the real port diagnostic call
after production's per-world suppression filter. `ClientCraftCandidateReadTest` owns a pristine
registry boot to distinguish a genuinely empty world, a real loaded craft, unavailable reads,
partial enumeration and recovery. A real reconnect establishes a replacement client World object
and its separate first-warning scope. `ServerCommands.through` gives own-boot instruments the same explicit command roles as
the project bases without private routing copies.

HUD observations record the result of the renderer's actual `freeFlightHudLines` call, returning it
unchanged; they do not compose another answer beside it. The `ff_hud` record carries the mount entity
id, and equal text on a different mount is a new observation (`MixinRocketEventHandlerViewState.java:68-72`,
`FlightCameraState.java:165-183`) [V].

| tier (dir) | harness | boots | side | typical role |
|------------|---------|-------|------|--------------|
| `unit/` | none / `MinecraftBootstrap` | JVM only | common | pure math, NBT round-trip, contract pins, static asset/model/recipe and lang-pack/lang-locale format-binding pins, no world |
| `integration/` | `MinecraftBootstrap` | static registries | common | packet wire round-trip, XML loader, atmosphere/dim logic; `[BEH]` pins whose exact production method/container/recipe/serializer runs on vanilla registries without a live ticking world or mod statics; soft-dependency adapter arms run in headless JUnit with the library on only the dedicated task's classpath (`integration/softdep/<mod>/` excluded from `testIntegration`/`test`), never global `testRuntimeOnly` (`build.gradle:399-433`) |
| `server/` | `AbstractSharedServerTest` / `AbstractHeadlessServerTest` | real dedicated server | server | probe-driven world scenarios, persistence-restart; `server/galacticraft/` runs only in `testServerGalacticraft` on its own `galacticraftTestJar` classpath (`build.gradle:1021,1046-1051`) |
| `client/` | `AbstractSharedClientTest` / `AbstractOwnBootClientTest` + helpers | server + client bot | both | cross-side replication, GUI, item right-click, keybind→packet |

The compiled bindings report is the source for current test methods and their contract associations;
the source directories determine the tier. This table describes their roles rather than their size.

Gating (tests `Assume.assumeTrue`, skip when off): server harness needs
`-D<AbstractHeadlessServerTest.PROP_HARNESS_ENABLED>=true`; client E2E additionally
needs `-Dforge.test.client.enabled=true` (a.k.a. `forge.test.client`); probe
commands need `stellurgy.tests`. Headless CI skips server+client tiers.

## Mechanics

Between-boots saved-file arrangements go through the vendored `ServerRoot`: `editWhileDown`
accepts typed text edits, and `editBinaryWhileDown` accepts a `BetweenBootsBinaryEdit` without
decoding its bytes as text. Both refuse live servers, pre-first-boot edits, missing files,
escaping paths and unchanged results (`ServerRoot#editWhileDown`, `#editBinaryWhileDown`,
`#resolve`) `[V]`. The mod's compressed-NBT adapter is `SavedWorldNbtEdit#craftLairs`; it reads
and writes the real compressed root while the harness alone touches the game-directory file.
`E2EConfinement#gameDirectoryTypeRefusal` admits this named adapter rather than arbitrary test
implementations `[V]`.

- **MECH-TST-01 — per-method dedicated-server harness.** `AbstractHeadlessServerTest`
  cold-starts a fresh server JVM per `@Test`; used by restart/isolation/pristine-registry
  tests that cannot tolerate shared state. `test/server/AbstractSharedServerTest.java:13`.
- **MECH-TST-02 — class-scoped shared harness.** `AbstractSharedServerTest` starts one
  server in `@BeforeClass`, shared by all methods; subclass contract = position-isolated,
  id-fresh, no cross-method state leak, probe-only mutations. One method crash fails the
  whole class. `test/server/AbstractSharedServerTest.java:67`.
- **MECH-TST-03 — real-client harness.** Shared client groups reuse a dedicated server/client pair;
  `AbstractOwnBootClientTest` reserves its own pair for scenarios requiring isolation. Tests observe
  the receiving side through its event log. For local server lifetimes within the same client,
  use the lifecycle operations and classifications described in
  [the probe catalog](stellurgytest-probe-catalog.md#integrated-server-lifecycle-observations).
- **MECH-TST-04 — pure-unit bootstrap.** `MinecraftBootstrap.ensure()` calls vanilla
  `Bootstrap.register()` inside a class-monitor `synchronized` block — nothing else (no mod proxy, no
  Sol, no server, no FML launch) — so unit and integration tests read vanilla static registries without
  a game boot. `test/MinecraftBootstrap.java:22-30`.
- **MECH-TST-05 — probe as sole world-mutation surface.** Server/client tiers mutate world
  state only through `/stellurgytest` (`client().execute(...)`), parsing JSON responses with regex;
  never via reflected Forge APIs. `test/server/AbstractSharedServerTest.java:71-72` .
- **MECH-TST-06 — recipe end-to-end kit.** Shared protocol for the 9 industrial machines:
  discovers the first registered recipe, computes hatch positions from the structure-probe
  JSON, feeds inputs, ticks, asserts output. `test/server/MachineRecipeEndToEndKit.java:44`.
- **MECH-TST-07 — `_documentsKnownBug` pinning.** A test whose assertions pin *current buggy*
  behaviour and are designed to fail when the bug is fixed (forcing a manual flip), so the
  contract violation stays visible. `test/unit/SatelliteRegistryFallbackTest.java` is not one: its two tests
  (`:40`, `:51`) assert the by-design `null` for an unknown type and that `createFromNBT` returns `null`
  instead of NPE-ing (the fix noted in the test's own comment), so they pin the FIXED behaviour.
  The pattern's surviving instance is `integration/PacketSerializationTest.java:126`.
- **MECH-TST-08 — positive-control guard.** Known-bug pairs ship a happy-path positive control
  so a registry-wide breakage can't make the bug test pass vacuously. The satellite registry's
  pair has no such control — an unregistered-everything registry would pass both `null` assertions
  (`test/unit/SatelliteRegistryFallbackTest.java:40-58`).
- **MECH-TST-09 — a mechanics class takes its boot from a group, or says why it takes its own.** The
  build (`TestBindingsCheck#checkBootDeclaration`) classes a concrete class of an own-boot base
  (`AbstractMechanicsTest`, `AbstractOwnBootClientTest`, `AbstractHeadlessServerTest`) as taking a boot
  of its own, owed an `@OwnBoot` reason; a class on a shared base declares nothing. A class of an
  own-boot base declaring `@RunWith(ClassScopeRunner.class)` and its own `@ClassScope` is judged as a group
  and must NOT carry `@OwnBoot` (`TestBindingsCheck.java:1125-1147`); declaring those two annotations is the
  group's declaration, while holding one pair for the class run is the scope's and its lifecycle hooks' job
  [V] [T `BootDeclarationTest#aClassThatSharesItsOwnPairIsAGroupAndOneThatDoesNotOwesAReason`].
- **MECH-TST-10 — what a red-witness record may name beyond a Java member, and what it may not
  replace with.** How a record addresses a Java member is INV-TST-11…14. Beyond that, `path#key` names
  a resource under `src/main/resources`: in a `.lang`/`.cfg`/`.properties` file the value of that key's
  line and no other line, in any other file the whole file, which must contain the key
  (`test/contract/WitnessReplay.java`, `resourceSpan`). A type whose file name more than one file bears
  is named led by its package (`dev.x.ClientProxy#m`), which keeps only the file in that package
  (`test/contract/WitnessReplay.java`, `typeFile`). A supplied `replacedBy` whose condition is the
  constant `true`/`false` is refused: javac drops the code it rules out (`TestBindingsCheck#recordProblem`,
  `test/contract/TestBindingsCheck.java:711-716`) [V]
  [T `RedWitnessRecordFormTest#aLangKeyIsItsOwnLinesValue`, `#aPackageLedTypeNamesTheOneInItsPackage`,
  `#aConstantConditionIsRefusedAndTheSameDecisionThroughBooleanTrueIsNot`].
- **MECH-TST-11 — what binds a witness record to a clause, what no gate proves, and where replays live.**
  A `[T]` clause is PINNED by `PinMap` when a named method carries `@Pins(anchor)` and at least one witness
  (`@RedWitness` or `@LegacyWitness`) and runs in a test task (`test/contract/PinMap.java:465`); neither
  witness type is debt and neither owes re-take when code moves (`test/contract/TestBindingsCheck.java:988-992`,
  `test/contract/TestBindingsCheck.java:1022-1024`). A `@RedWitness` in human form names its `member`, `note`
  (what change was made), `fails` and `on`; `at` is never required
  (`test/contract/TestBindingsCheck.java:695`). **On witness records**, `checkTestBindings` proves
  **binding and non-empty form only**: it checks pins and anchors, required form parts and the member's
  declaring type in production or a named judge (`test/contract/TestBindingsCheck.java:568-580`,
  `test/contract/TestBindingsCheck.java:525-538`), and writes the bindings dump
  (`test/contract/TestBindingsCheck.java:218-222`) — it does **not** locate witness `at` fragments or resolve
  overloads and never executes a record (INV-TST-21). Outside witness records `checkTestBindings` also
  checks confinement, wait-loop and offline mixin/probe-verb rules (INV-TST-24). No gate replays witnesses: `testUnit` and
  `testIntegration` have no replay finalizer and `check` runs none (`build.gradle:425-433`,
  `build.gradle:470-475`). `WitnessReplay` (`test/contract/WitnessReplay.java:37-42`) is a **manual
  diagnostic tool only**, invoked explicitly by task with a named target (`-PwitnessTest` or
  `-PwitnessMethods`), `-PallRecords=true` on the all-record tasks, or the explicit changed-records opt-in
  `-PwitnessChanged=true` on `replayFastWitnesses` (bare invocation refuses, `build.gradle:476-513`,
  `build.gradle:515-542`, `build.gradle:544-579`); it replays only records carrying a machine `at` and
  `replacedBy` (or historical `together` sites) and skips human `note` records
  (`test/contract/WitnessReplay.java:880-886`). In its manual in-process mode the replaced file compiles
  alone into a scratch class loader; in `--gradle` mode it writes files, runs the tier task and restores
  bytes (`test/contract/WitnessReplay.java:47-53`, `throughGradle` at
  `test/contract/WitnessReplay.java:1095`), forwarding client window/scale/FBO/language pins via
  `witness.*` properties (`test/contract/WitnessReplay.java:1122-1128`, `build.gradle:571-576`).
  Under `--changed` the wave base is `git merge-base HEAD <ref>` where `<ref>` is `--base` (default
  `origin/dev` in `WitnessReplay.DEFAULT_WAVE_BASE`, distinct from the debt ratchets' `origin/1.12`
  `TestBindingsCheck.MERGE_TARGET`, which replay never reads), overridable from Gradle with
  `-PwitnessBase=<ref>` (`test/contract/WitnessReplay.java:86-92`, `:638-643`, `:747-749`,
  `test/contract/TestBindingsCheck.java:368`, `build.gradle:505-511`) [V]. A record in scope is selected
  when its own test-method body span or a site `MemberAddress` span on a changed file changed between
  that merge base and the working tree; a span that cannot be resolved on a changed file falls back to
  conservative inclusion with counted and printed reasons (`test/contract/WitnessReplay.java:478`,
  `:504`, `:637-732`, `:814-827`) [V]. Whether a record describes a break that reaches this verdict first is
  judged by reading in review, never by a replay gate [V].

## Subsystem → test coverage map

Each row: the gameplay subsystem, then the test classes that pin it, grouped by tier
(u=unit, i=integration, s=server, c=client). Class basenames only; `*E2ETest`/`*Test` suffix implied.

**This map has a hole, and it is the largest subsystem in the suite** `[V, measured 2026-08-22]`:
there is **no row for tier 2** — the VS-backed craft, its flight computer, crew capture, cells,
crossings and transits. the `VS*` prefix alone is **49 classes** (20 server + 29 client, counted
2026-08-22), none of them listed below, and that is a LOWER BOUND — tier-2 pins that do not carry the
prefix (`SpaceLoginRestore*`, `ShipArrivalKeepsItsPilotSeat*`, `InterstellarJumpLeg*`) are not in it.
A reader asking "what pins ship control?" is told nothing rather than told little.
Do not read a missing row here as missing coverage. Filling it is its own pass; until then the
tier-2 oracles are C8-C22 and `stellurgytest-probe-catalog`.

| subsystem | tests |
|-----------|-------|
| rocket-entity / free-flight | u:FreeFlight{Assists,Attitude,Input,Physics}, RocketFlightModeNbt, RocketInventoryHelperRedirect, RocketLoaderRedstonePolarity, StatsRocket, GravityHandlerApi, PlanetaryTravelHelper · s:FreeFlight{AssistsE2E,Cycle,LaunchGate,NbtRoundTrip}, Rocket{DescentLanding,DimensionTransition,EventPayloadContract,FlightCycleDepth,FlightCycleIntegration,FlightFailureModes,LaunchDepth,PreLaunchEventCancellation,RequireFuelDisableAssembles,StationCauseEffect}, LowGravFallDamage, ElevatorCapsuleStateAndNbt, HovercraftEntitySmoke · c:FreeFlightMode, HovercraftRide, ItemHovercraftSpawn, GuidanceComputerGui, RocketBuilderGui, ElevatorCapsuleRide |
| rocket-assembly | s:RocketAssemblySmoke, RocketAssemblerMiningDrillStat, NuclearEngineRocketAssembly, UvAssembler{DivergesFromRocketAssembler,OutputEntityClass}, SatelliteBuilderPressBuildContract |
| rocket-infrastructure (fueling/service/monitoring/railgun/loaders) | s:FuelingStationFuelsAdjacentRocket, RocketInfrastructure{LinkPersistence,Smoke}, RocketItemUnloaderActiveTransfer, RocketServiceStationLinkAndState, RocketMonitoringStationLaunchTrigger, MonitoringStationComparatorOverride, ServiceStation{AssemblerScan,BrokenPartScanContract,FullRepairCycle,UnlinkedPerformFunction}, FluidLoaderActiveTransfer, Railgun{CargoReceiveContract,FiringContract,Multiblock} · c:RailgunCargoTransit |
| multiblock-machines | s:{ArcFurnace,Centrifuge,ChemicalReactor,Crystallizer,Electrolyser,Lathe,PlatePress,PrecisionAssembler,PrecisionLaserEtcher,RollingMachine}RecipeEndToEnd, MachineRecipe{EndToEndKit,Integration}, MachineDomainSmokeTest, AreaGravityController{Multiblock,FallDistanceReset}, Beacon{Multiblock,EnableCycle,LocationProbeSmoke}, BlackHoleGenerator{Multiblock,PoweredCycle}, MicrowaveReceiverMultiblock, Observatory Multiblock, OrbitalLaserDrill{ModeDispatch,Multiblock}, PlanetAnalyser{Multiblock,ResearchContract}, Solar{ArrayMultiblock,PanelInsolation}, WarpControllerDepth, MultiblockControllerPreAssembly, TileMachineDepth{,Round2}, Terraformer{MultiBlockCycle,Multiblock,PoweredCycleOnStellurgyPlanet,PoweredCycleOnOverworld}, Terraforming{Smoke,TerminalChipRecognition,TerminalSmoke} |
| infrastructure-tiles | s:FluidTank{NBTRoundTripsAcrossRestart,StackedFill}, ForceField{ProjectionSmoke,ProjectorProjectsAndRetracts}, TilePumpFillsFromAdjacentWaterSource, PipeNetwork{MultiBlock,Smoke}, CO2ScrubberComparatorOutput, OxygenVent{BoundedByBlobCap,RequiresFuelAndPower}, SpaceElevatorMultiblock, MicrowaveReceiverMultiblock · c:GasChargePadFillsPressureTank |
| space-stations | s:SpaceStation{Depth,DockUndock,LifecycleSmoke,PadPersistence}, StationControllers{Smoke,TickContract}, DockingPortNbtAndPacket, NonStellurgyDimensionIsolation · u:StationLandingLocation · c:SpaceDimGuard |
| atmosphere-oxygen | u:ArmorComponentContract, SpaceArmor{Contract,ProtectionContract}, SpaceBreathingEnchantmentContract, SpecialPurposeItemContract, AirState · i:SealableBlockHandler · s:AtmosphereOxygenSmoke, AtmospherePlayerEvent, OxygenVent{BoundedByBlobCap,RequiresFuelAndPower}, VacuumGuards, CO2ScrubberComparatorOutput, SealDetectorDispatch, SealCheckGroup, SuitWorkStationAssemblesSuit, LifeSupportZone, VentilationNetwork, BreachAndIsolation, SubsystemNetworkRestart, ShieldConsoleReportsCollapse · c:ItemAtmosphereAnalzerReadout, ItemSealDetectorPlayerMessages, ItemSpaceArmorUseFluid, OxygenSuitClientState, ItemSpaceChestSubInventoryDrain |
| ship-heat | the per-invariant scenario table lives in `ship-heat` (Test coverage) |
| ↳ *the pair worth knowing about*: `u:AirState` pins the gas arithmetic with no world at all; `s:LifeSupportZone` places the machines in one. Production defects in this subsystem are found by the second and invisible to the first — the arithmetic was never the part that was wrong. |
| dimension-planets | i:DimensionProperties, StellurgyDimensionWorldInfo, AstronomicalBodyHelperOrbitalTheta · u:AstronomicalBodyHelper, OreGenProperties · s:PlanetDimensionLoad, PlanetDefsFaultTolerance, PlanetXmlConfigIntegration, PerDimWorldInfoMasterToggle, LocalKnowledgeSurvivesARestart · c:PlanetBedSleepClientGroup, PlanetSelectorGui |
| world-gen / weather | s:Worldgen{DeterminismAndSampling,Smoke}, AsteroidDimensionContainsAsteroids, PerDimensionWeatherIsolation, PlanetWeatherGate, Weather{Baseline,CycleDisable,Persistence} · u:PlanetWeather{SavedData,State}, WeatherCommandRefusal · c:WeatherClientSync, WeatherCommandRedirect |
| util-core | u:WeightEngineUnit, SleepWakeTime, SpacePosition, XMLPlanetLoader · s:WeightSystem, WearSystem, WearAccrualDisable · i:XMLPlanetLoader |
| satellite | u:SatelliteProperties, SatelliteRegistryFallback, SatelliteWeatherAndMicrowaveNbt, ScanningSatelliteContract, ChipNBTRoundTrip, ItemDataCarrierNBTRoundTrip, BeaconFinderAndOreScannerContract, ScannerDetectorItemContract · i:ScanningSatelliteNameContract · s:SatelliteCoverageGaps, SatelliteIdChipPersistence, SatelliteLifecycleSmoke, SatelliteTerminalChipRecognition, SatelliteTickBehaviour, SatelliteTypeBehaviour, ScanningSatelliteTickContract · c:ItemBiomeChangerSatelliteAction, OreScannerRightClickClient |
| mission | u:MissionResourceCollectionContract · s:Mission{GasCompletion,InfrastructureLifecycle,LifecyclePyramid,OreCompletion,PersistenceRestart} |
| wirelessdata | s:WirelessTransceiver{Contract,Restart} |
| network-wire | i:PacketSerialization, DockingPortNbtAndPacket, ItemPackedStructureNbt · u:PacketSerialization, ItemPackedStructureNbtRoundTrip |
| commands-gameplay / world-cmd | s:CommandsSmoke, WorldCommand{GuardContract,PlanetLifecycleContract,PlanetSetGetContract,StarMiscContract}, SelectorServerSmoke · c:WorldCommand{Fetch,FetchModerator,PlayerEquipped} |
| event-handlers / advancements | s:EventHandlerWiring, PlayerEventHandlerWiring, AdvancementsTrigger · u:(via mixin) |
| mixins-asm-coremod | u:StellurgyMixinPlugin, StellurgyKeyConflictContext · c:InventoryBypassRedirect, PlanetBedSleepClientGroup (INV-MIX-07) |
| client drawing | Client-tier scope and test methods live in `client-render/sky-rendering.md`, `client-render/entity-armour-renderers.md` and `client-render/tile-renderers.md`; those owning docs distinguish complete clauses from partial pins |
| api-public / config | u:StellurgyConfiguration, FuelRegistry · s:PersistenceRestartSmoke |
| items | u:JackHammerContract, ItemUpgradeSlotEligibility(s) · c:Item*RightClick/Use E2E (see atmosphere/satellite rows) |
| projectile-substrate | u:SweptSegment · s:ShotSubstrateE2E, ShotHitsShipHullE2E, DiagonalBoreE2E (shared with structural-damage: the traversal is) — the swept-traversal properties are pinned as GEOMETRY at the unit tier (nothing skipped, steps face-adjacent, parameters ordered); the server tier pins what only a running world can show: a flight that loads no chunks, a stated end reason, a fast round stopped by a one-block wall, and per-world isolation. The e2e asserts position against the shot's OWN age rather than a tick count — the harness server really ticks, so how many steps a shot has taken is not something a test gets to decide. `ShotHitsShipHullE2E` is the ship-frame leg and is the one test here that has been FALSIFIED rather than merely observed green: with the mapping-back-out disabled it goes red at the end-point assertion alone, with every earlier assertion still passing |
| harness self-test | c:ClientConnectSmoke, ModCountParity. No test pins the harness's own seed, the flat dry ground the client tier's ground fixtures stand on, or the probe's reply shape: their subject is the harness or the world's terrain, not a decision of ours, so a change that breaks them is caught only by the e2e that stands on them. |
| instrument calibration | u:TestEventLogRing — a chatty event type must not evict a rare one, and order must survive the per-type split; it builds its own `ServerEventLog` (`test/trace/ServerEventLog`). u:TestTracePayloadKeys pins INV-TST-19 — the payload-key refusal at the record write is top-level only. Not pinned: that the timeline every crossing e2e reads stays silent on ordinary motion, and that it can NAME the code that moved a player |

## State & persistence (contract-oracle role)

Binary save inspection and edits go through `ServerRoot#readBytesWhileDown` and
`#editBinaryWhileDown`: the server must be stopped, an edit requires an existing
file from a previous boot, and a confined relative path never becomes a writable
path in the test. `BetweenBootsBinaryEdit` implementations are restricted by
`E2EConfinement#gameDirectoryTypeRefusal`; the galaxy-biome fixture changes native
compressed NBT references, not the loader's answer. Native shutdown/startup is the
save/load stimulus. The compressed NBT format reader can inspect what shutdown
actually wrote without invoking the mod's property writer again.

Tests independently exercise the same seams the contract docs own:
- **C1 NBT round-trip**: every `*NbtRoundTrip`/`*NBTRoundTrip`/`*Persistence`/`*Restart`
  test writes→reads→asserts equality (e.g. `unit/RocketFlightModeNbtTest`,
  `unit/ChipNBTRoundTripTest`). Restart scenarios retain one `ServerRoot` through
  native shutdown and subsequent startup, rather than reconstructing a new world
  or calling the property writer and reader directly in the test.
- **C2 packets**: `integration/PacketSerializationTest` + `unit/PacketSerializationTest`
  round-trip all wire packets and pin negative-input safety.
- **C3 registry**: `unit/FuelRegistryTest`, `unit/SatelliteRegistryFallbackTest`
- **C4 config**: `unit/StellurgyConfigurationTest`, plus `*DisableTest`/`*GateTest` pairs
  (`WearAccrualDisableTest`, `WeatherCycleDisableTest`, `RocketRequireFuelDisableAssemblesTest`,
  `PlanetWeatherGateTest`) — each pins what one flag changes.
- **C5 events**: `server/EventHandlerWiringTest`, `PlayerEventHandlerWiringTest`,
  `AdvancementsTriggerTest`.
- **C6 mixins/AT**: `unit/StellurgyMixinPluginTest`, `unit/StellurgyKeyConflictContextTest`,
  `client/InventoryBypassRedirectE2ETest`.

## Known-bug & disabled inventory

**The whole server tier, measured 2026-08-22**: 226 classes, 0 failures, **0 arrangement skips**, 2
parked (both `AdvancedFlightComputerTierGateTest`, deliberately retired 2026-08-21 on an unreachable
premise). Note what this kills: a `grep` for
`Assume.assumeFalse("No Stellurgy dimensions registered")` finds it in ten classes and reads as ten hidden
skips — none of them fire, because the harness does register Stellurgy dimensions. A guard's EXISTENCE says
nothing about whether it triggers.

`_documentsKnownBug` / bug-pinning tests (assert *current* behaviour, flip on fix):
- `unit/SatelliteRegistryFallbackTest.java:40,51` — not a bug-pin: `getNewSatellite` returns
  `null` by design and `createFromNBT` returns `null` rather than NPE-ing.
- `integration/PacketSerializationTest.java:126` `packetMoveRocketInSpaceDocumentsKnownBugs`
  — pins the unregistered `PacketMoveRocketInSpace`: `read()` NPEs on default-ctor instance;
  `hasWorld`/`hasStar` write inverted — of which the test pins the `read()` NPE only
  (`PacketSerializationTest.java:126-142`).

`@Ignore`d / superseded:
- `server/PlanetDimensionLoadTest.java:30` — `@Ignore` (hangs at suite scale,
  ~44th testServer class). **Live disabled coverage gap.**
- `client/InventoryBypassRedirectE2ETest.java:102` — un-ignored rewrite of an earlier ignored test.
- `server/ModRegistrationsAfterBootTest.java:23`,
  `TilePumpFillsFromAdjacentWaterSourceTest.java:27`, `unit/XMLPlanetLoaderTest.java:149` —
  each documents a former `@Ignore`d test now superseded by a discriminating server-tier version.

## Invariants

- **INV-TST-01** — retired.
- **INV-TST-02** — retired.
- **INV-TST-03** — retired.
- **INV-TST-04** — retired.
- **INV-TST-05** — retired.
- **INV-TST-06** — retired.
- **INV-TST-07** — retired.
- **INV-TST-08** — retired.
- **INV-TST-09 [T][SYS]** A clause names a test class by its simple name; where two compiled test
  classes share that name, the directory the clause cites it under (`integration/X`) picks the one
  whose package ends in that path, and a citation that picks none or both pins nothing
  (`test/contract/PinMap.java`, `oneClass`). Pinned by
  `PinMapTest#aSharedSimpleNameCitedUnderOneClasssDirectoryIsThatClass`. FOR: maintainer ruling
  2026-10-19, *"второе"* (gloss: of "rename one of the duplicate classes" or "teach PinMap the
  qualified name", the second).
- **INV-TST-10 [T][SYS]** Every anchor form the docs define is a clause of the map: a final segment of
  digits may open with one capital (`CREW-C1`) and close with one letter of either case (`MECH-ATM-16b`,
  `INV-STN-0A`) (`test/contract/PinMap.java`, `ANCHOR`). FOR: a clause outside the map is neither pinned,
  owed nor refused, so a `[T]` on it is unchecked — measured 2026-10-17, all of C8's crew clauses stood
  there; maintainer ruling 2026-10-17, *"да"* on widening it. Pinned by
  `PinMapTest#anAnchorWithALetterBeforeOrAfterItsDigitsIsAClause`.
- **INV-TST-11 [T][SYS]** A red-witness record whose `member` is an overloaded method name with no
  parameter list names no overload: the member locator refuses it and lists every overload's parameter
  types, never picking the first, while `checkTestBindings` checks only the member's shape and declaring
  type (`test/contract/MemberAddress.java`, `resolve`; `test/contract/TestBindingsCheck.java:568-585`). Pinned by
  `WitnessReplayTest#anOverloadedNameWithoutParametersIsRefusedNamingEachOverload`. FOR: maintainer ruling
  2026-10-19, *"оформляй"* (gloss: "file it" — said of the report that the replayer resolved an
  overloaded name to its first declaration without saying so, could not address a nested type's member and
  could not replay a field).
- **INV-TST-12 [T][SYS]** A parameter list in a record's `member` (`Type#m(double,boolean)` — simple
  type names, no generic arguments, `T...` as `T[]`) names exactly the overload whose declared
  parameters it matches, and the record's fragment is looked for in that overload alone
  (`test/contract/MemberAddress.java`, `resolve`). Pinned by `WitnessReplayTest#aParameterListNamesThatOverloadAlone`.
  FOR: maintainer ruling 2026-10-19, *"оформляй"* (gloss: "file it" — said of the report that the
  replayer resolved an overloaded name to its first declaration without saying so).
- **INV-TST-13 [T][SYS]** A record's member belongs to the innermost named type around its
  declaration: a nested type's method is that type's and never its outer type's, a nested type is named by
  its own name or by an `Outer.Inner` chain, an enum constant's body through its constant
  (`Enum.CONSTANT#m`), and a nested type name declared in more than one file is refused, naming the files
  (`test/contract/MemberAddress.java`, `memberLevelOf`; `test/contract/WitnessReplay.java`, `typeFile`).
  Pinned by `WitnessReplayTest#aMemberBelongsToTheInnermostNamedTypeAroundIt` and
  `WitnessReplayTest#aNestedTypeNameDeclaredInTwoFilesIsRefusedNamingThem`. FOR: maintainer ruling
  2026-10-19, *"оформляй"* (gloss: "file it" — said of the report that the replayer took the first
  same-named member anywhere in a file, so a nested type's member could not be addressed).
- **INV-TST-14 [T][SYS]** A record naming a FIELD (`Type#FIELD`) addresses the field's declaration from
  its name through the `;` that ends it, and only a field of the class body: a method's local variable
  of that name is not a member (`test/contract/MemberAddress.java`, `resolve`). Pinned by
  `WitnessReplayTest#aFieldIsItsDeclarationThroughItsSemicolon`. FOR: maintainer ruling 2026-09-30, *"Да,
  добавь форму для полей в правило и резолвер"* (gloss: "Yes, add the form for fields to the rule and to
  the resolver").
- **INV-TST-15 [T][SYS]** A red-witness record may name its replacements `together` — two or more
  sites, each a member, a fragment and its replacement under the single form's rules — and then names
  none at the top; a together record of one site, one that also names a site at the top, one that names
  the same fragment of the same member twice, and one whose sites overlap in a file are refused, the
  locator naming the site that does not locate (`test/contract/TestBindingsCheck.java`,
  `eitherFormProblem`; `test/contract/WitnessReplay.java`, `locateSites`). Pinned by
  `TogetherWitnessTest#aTogetherRecordHasTwoOrMoreWellFormedSitesSaidOnce` and
  `TogetherWitnessTest#overlappingSitesAreRefusedAndAMissingSiteIsNamed`. FOR: maintainer ruling
  2026-10-26, *"Многоподменная запись"* (gloss: "a multi-replacement record" — for a contract held by two
  independent defences with different jobs, one witness record may replace several sites at once).
- **INV-TST-16 [T][SYS]** A together record REPRODUCES only when its sites applied together fail the
  method with the record's quote AND each site applied alone leaves the method green; a site that reddens
  the method alone refuses the record, because one replacement is enough and that is a single record
  (`test/contract/WitnessReplay.java`, `judge`, `replay`). Pinned by
  `TogetherWitnessTest#aTogetherRecordReproducesOnlyRedTogetherAndGreenAlone`. FOR: the same ruling,
  2026-10-26 — the second condition is what keeps the form from being an easier way to write a witness.
- **INV-TST-17 [T][SYS]** A clause whose region list marks some regions PLANNED is PARTIAL only when
  every unmarked region is visited by a pinning, witnessed method, no PLANNED region is visited, and at
  least one region is unmarked; PINNED needs no PLANNED region left (`test/contract/PinMap.java`,
  `whyNotPinned`, `judgeOwn`). FOR: the coverage of a clause built part way is neither zero nor whole —
  maintainer ruling 2026-10-17, *"да"* on the PARTIAL state. Pinned by
  `test/unit/PinMapTest#aClauseWhoseBuiltRegionsAreVisitedAndWhoseRestIsPlannedIsPartial`,
  `…#aBuiltRegionNoMethodVisitsIsStillRefusedBesideAPlannedOne`,
  `…#aRegionMarkedPlannedThatAMethodVisitsIsRefusedAsBuilt`, `…#aClauseWhoseEveryRegionIsPlannedIsNotPartial`.
- **INV-TST-18 [T][SYS]** A witness naming a nested type selects that type before selecting its member.
  A same-named member in a sibling type cannot satisfy or receive that record's replacement.
  FOR: the `[T]` proof requirement in `00-methodology.md`; the replay must break the decision its
  record names. REGIONS: `nested target`, `sibling target`.
  Pinned by `WitnessMemberSelectionTest#aNestedTargetSelectsItsOwnMemberRatherThanItsSiblings`.

- **INV-TST-15** `[T][SYS]` A replayable witness names a decision of its declaring type: `Outer#member`
  cannot select a same-named method in a nested or neighbouring type. Nested types may be qualified as
  `Outer$Inner#member`; an unqualified nested name must resolve uniquely. The Java and Python locators
  reject absent owners or members. Pinned by
  `RedWitnessRecordFormTest#aWitnessLocatesTheMethodOfItsNamedDeclaringType` and the Python locator controls.
  REGIONS: `outer type`, `nested type`, `qualified nested type`, `other top-level type`.
  FOR: replay must invert the decision the witness actually names.

- **INV-TST-19 [T][SYS]** A record payload may DECLARE no envelope key (`seq`, `tick`, `side`, `type`) at
  its top level, and a key nested inside a payload object or array, or quoted inside a value string, is
  not a declaration: the ring renders the envelope and the payload's top level as one object, so a
  top-level restatement duplicates a key the reader resolves to the payload's and silently retypes the
  record, while a nested name cannot shadow anything (`test/trace/TestTrace.java`, `requireOwnKeys`).
  Pinned by `TestTracePayloadKeysTest#aTopLevelEnvelopeKeyIsRefusedAtTheWrite`,
  `…#aNestedEnvelopeNameIsNotADeclaration` and `…#anEnvelopeNameInsideAValueStringIsNotADeclaration`.
  FOR: the refusal is loud by design — measured 2026-10-16, a payload `"type"` silently retyped every
  record it touched — but it read the payload as a flat substring, and measured 2026-12-16 a survey
  dump's nested `entities[].type` refused every crewed preflight record and aborted its build.
- **INV-TST-20 [V][SYS]** A manual replay reads the bindings dump on disk as it stands, never the
  annotations: `WitnessReplay` reads `build/reports/test-bindings/test-bindings.json`
  (`test/contract/WitnessReplay.java:855`) and only `checkTestBindings` rewrites that dump
  (`test/contract/TestBindingsCheck.java:218-222`). The Gradle replay tasks all declare `dependsOn
  'checkTestBindings'` (`build.gradle:512, 541, 578`), so invoking them through Gradle refreshes the
  dump first; invoking `WitnessReplay`'s `main` directly without Gradle replays whatever dump was last
  written — an edited record replays in its old form and a removed one matches nothing, without the
  output naming the staleness. This matters only when someone deliberately runs the manual diagnostic
  tool; no gate or review step runs it.
  FOR: a manual replay measures records from a dump file, and a caller who bypasses Gradle's dependency
  on the writer can be measuring an older dump than the source they edited.
- **INV-TST-21 [V][SYS]** As to witness records, `checkTestBindings` proves binding and non-empty form only,
  never witness health or test sensitivity: it checks that a named pin method carries the anchor and a witness
  (`test/contract/PinMap.java:465`), that the record's required human or machine fields are non-empty
  (`test/contract/TestBindingsCheck.java:695-724`) and that its member's declaring type is production code or a
  named judge (`test/contract/TestBindingsCheck.java:568-580`, `:525`), and never locates a witness `at` or
  executes a record (`test/contract/TestBindingsCheck.java:218-222`). A record whose member has no
  live callers, or whose described break a scenario neutralizes, passes the checker green
  (`test bindings: OK`); a historical `at` fragment that no longer matches the source also passes
  green. Only reading the test and production path together in review judges whether the verdict
  guards the clause, and a green checker run is never cited as evidence that a test can fail.
  FOR: a green checker result is citable only for the property it measured — binding and form presence —
  never for sensitivity of a test to a broken decision.

- **INV-TST-22 [T][SYS]** A clause defined as a heading is a clause of the map: a markdown heading of
  any level whose text opens with the anchor followed by whitespace or the end of the line. The shape
  after the anchor is the definition's, not the anchor's — a heading whose anchor runs on into a longer
  token (`CLOCK-6..9`, a range; `CLOCK-5.1`, a sub-number) names no clause. The clause owns its whole
  section — every line to the next heading of any level or the next clause definition, blank lines
  included — and its tags are read from its definition line, wherever on that line they sit
  (`test/contract/PinMap.java`, `HEADING`, `parse`). REGIONS: `tag-led heading`, `title-led heading`,
  `runs on into a longer token`, `blank line inside the section`, `nested clause definition`.
  FOR: maintainer ruling 2026-12-20, staged: a clause form outside the map is neither pinned, owed nor
  refused, and 12% of the clause corpus stood there. Pinned by
  `PinMapTest#aHeadingThatOpensWithItsAnchorIsAClause`,
  `…#aHeadingWhoseAnchorRunsOnIntoALargerTokenIsNotAClause`, `…#aTagAtTheEndOfALongHeadingTitleIsRead`,
  `…#aHeadingClauseOwnsItsSectionThroughBlankLines` and `…#aHeadingSectionEndsAtANestedClauseDefinition`.
- **INV-TST-23 [T][SYS]** A `[T]` clause whose pin evidence is missing — it names no test, or no named
  method carries its anchor together with a witness — is BROKEN, unless its anchor is held by the
  carried list `src/test/bindings/carried-clauses.txt`, when it is CARRIED: debt, reported as its own
  state, never a failure. The refusal is carried only for a missing pin: a refusal about the SHAPE of
  the evidence (a class or method that is not there, a method no task runs, a region list that does not
  hold) stays BROKEN even for a held anchor, because carrying it would forgive a breakage, not a gap.
  The list only shrinks, and a list that cannot be read is a failure, never a skip (`test/contract/PinMap.java`,
  `judgeOwn`, `classify`; `test/contract/TestBindingsCheck.java`, `readCarriedClauses`,
  `checkCarriedClauses`). REGIONS: `held by the list`, `not held`.
  FOR: the same ruling's seeding clause — the extension that taught the map a definition form made a
  pre-existing gap honest at the cost of a one-time accounting, which the rebase carries so the growth
  gates read carried, not grown. Pinned by `PinMapTest#aCarriedClauseIsReportedDebtNotABrokenOne`.
- **INV-TST-24 [T][SYS]** `checkTestBindings` runs two offline checks beside its record checks, with zero game
  boots and zero class initialisation of mixin targets (`test/contract/TestBindingsCheck.java:164-165`).
  **Mixin members** (`test/contract/MixinTargetCheck.java:305` `inspect`, `:252` `methodSpecMatchesTarget`,
  `:281` `shadowMemberExists`): every `@Mixin` source in `src/main/java` and `src/test/java` is read from its
  `.class` resource via ASM (`:162`). Each handler `method` entry (string or array on an injection annotation)
  matches at least one present target, and each present target matches at least one entry of that handler;
  `name(desc)` validates the full descriptor and `<init>` matches only own constructors, never inherited ones.
  On every present target an `@Overwrite` name is a target method and each `@Shadow` method or field resolves
  against method names or field names respectively (`prefix` stripped, or an `aliases` entry), including
  members added by sibling mixins across the hierarchy (`:586-620`). Member-referencing `@At` (`INVOKE`/`FIELD`
  variants/`NEW` constructor descriptors), including `@At` arrays and `slice` endpoints (`:1068`), names a
  member on its `owner`. **Probe verbs** (`test/contract/ProbeVerbCheck.java:68` `topLevelCases`, `:103`
  `inspectSource`): top-level groups are the lowercased depth-1 `case "..."` labels of `TestProbeCommand`'s
  `switch (args[0].toLowerCase())` (token kinds separated from string literals of punctuation). `stellurgytest`
  concatenations directly in probe-executing call arguments must open with a top-level group; a pure literal
  command must classify via `ProbeVerbKind.of` to other than `UNCLASSIFIED`, and a dynamic-tail command is
  judged on its leading complete words. Skipped and counted honestly, never counted as passes of the skipped
  property: annotations/comments, non-command labels (`Reply.of` labels, assigned strings),
  `expectServerRefusal` arguments, absent target classes (listed by name), absent `@At` owners, positional
  `@At` kinds (`HEAD`/`RETURN`/`TAIL`/`CONSTANT`/`LOAD`) and unparseable `@At` syntax (`atUnparsed`). Commands in
  local variables and runtime-built verbs are not followed; neither check proves weave order, in-body
  instruction or local-variable matching, obfuscated remapping or other transformers.
  REGIONS: `method selector resolution`, `absent target accounting`, `shadow and overwrite members`, `at member targets`, `probe verb references`.
  FOR: maintainer ruling 2026-12-25, verbatim «принимаю» (gloss: accepted) on the harness and gate proposals
  block containing this check — offline member existence needs no game boot, while weave properties stay at
  the wave boundary. Pinned by `MixinTargetAndVerbCheckTest#aMethodSelectorMatchesOnlyItsTargetsMembers`,
  `…#aShadowOrOverwriteMemberMustExistOnItsTarget`, `…#anAtTargetMustNameAMemberOnItsOwner` and
  `…#probeCommandLiteralsMustNameRealGroupsAndVerbs`.
- **INV-TST-25 [T][SYS]** Manual `--changed` witness replay measures its own wave base and selects by member
  span, never by the debt ratchets' baseline. The wave base ref defaults to `origin/dev`
  (`test/contract/WitnessReplay.java:86-92`) and is distinct from `TestBindingsCheck`'s debt-ratchet merge
  target `origin/1.12` (`test/contract/TestBindingsCheck.java:368`), which replay never reads. `--base <ref>`
  overrides it through `waveBaseRef` (`test/contract/WitnessReplay.java:747-749`), reached from `--base`
  (`test/contract/WitnessReplay.java:172-173`) via `changeBase` at `:751`, with the ref passed to whole and
  slice runs at `:195` and `:200`; Gradle's `replayFastWitnesses` forwards `-PwitnessBase` only when the property is
  set (`build.gradle:509-511`). Selection computes `git merge-base HEAD <base>` and takes committed,
  working-tree and untracked changed files against that merge base (`test/contract/WitnessReplay.java:638-643`,
  `:814-827`); if the merge base or diff cannot be read it prints why and keeps every record in scope rather
  than selecting none (`:645-654`). A record is selected by `recordTouched` (`:478`, called at `:690`) iff
  `testFileChanged && testSpan.changed` or some site decision passed for a changed site file has `changed`;
  sites on unchanged files are skipped without a span decision (`:680-681`). `memberSpanChange` (`:504`)
  resolves a Java member span via `MemberAddress.resolve` (`:430`) or a resource key's span (the value line
  in `.lang`/`.cfg`/`.properties`, whole file otherwise, `:434-441`) and compares line-ending-normalised span
  text: equal span is `changed=false, fallback=false`; different span is `changed=true, fallback=false`; a
  new file (`baseSource == null`) or a member absent on base (`no ...` refusal on base) is `changed=true,
  fallback=false`; an unresolvable span on current source (removed member, overload named without parameter
  types), a non-`no ` refusal on base (ambiguous base span) or a malformed `memberSpec` is `changed=true,
  fallback=true` with a non-empty reason — a fallback never returns `changed=false`. Slice-0 runs print the
  base ref, merge base, changed-file count, records in scope, file-level match count, member-span selected
  count, narrowed-out count, conservative fallback record/span counts and up to 40 fallback reasons with any
  remainder counted (`:712-728`). REGIONS: `wave base separation`, `member body precision`, `at fragment span precision`, `conservative span fallback`, `record selection wiring`.
  FOR: maintainer ruling 2026-12-25, verbatim «принимаю» (gloss: accepted) on the wave-base and
  member-precision proposal for manual changed-record replay — a wave's replay scope is its own merge
  base's changed member spans, while debt ratchets keep their own baseline. Pinned by
  `WitnessReplayTest#aChangedReplayUsesItsOwnWaveBaseAndLeavesTheDebtBaselineAlone`,
  `…#aMemberInAChangedFileMatchesOnlyWhenItsOwnSpanChanged`,
  `…#anAtFragmentOrResourceKeyChangeIsMeasuredOnItsOwnSpan`,
  `…#anUnresolvableSpanFallsBackToChangedFileLoudlyNeverSilently` and
  `…#recordSelectionCombinesTestMethodAndSiteSpansWithoutUnchangedFiles`.

## Failure modes & edge cases

- Shared harness: one method's server-JVM crash cascades — JUnit reports all remaining
  methods in the class failed against the same root cause
  (`AbstractSharedServerTest.java:60-65`).
- `PlanetDimensionLoadTest` is silently absent from CI (`@Ignore`) — the non-Stellurgy
  dimension-isolation contract has no active gate at suite scale.
- Known-bug tests invert normal semantics: a *green* suite means the bugs still exist;
  a red `*DocumentsKnownBug` means someone fixed the bug without flipping the test.

- **Wire bug (confirmed by test)** `PacketMoveRocketInSpace` unregistered + `read()` NPE +
  inverted `hasWorld`/`hasStar` — the `read()` NPE is pinned by `PacketSerializationTest.java:126`.
- **Coverage gap** `PlanetDimensionLoadTest` `@Ignore`d for suite-scale hang;
  non-Stellurgy dimension isolation has no running gate. `server/PlanetDimensionLoadTest.java:30`.
- **SatelliteRegistry SSOT/null-contract bug** `getNewSatellite` returns `null` vs javadoc
  `SatelliteDefunct`, cascading to `createFromNBT` NPE — the `createFromNBT` half is FIXED (returns `null`,
  `SatelliteRegistryFallbackTest.java:51-58`); whether `getNewSatellite` should return `SatelliteDefunct`
  is still open.

## Config surface

Harness system properties (not `StellurgyConfiguration`): `stellurgy.tests` (probe gate,
`StellurgyTestConstants:13`), `<PROP_HARNESS_ENABLED>` (server harness),
`forge.test.client.enabled` / `forge.test.client` (client bot). All default off → tiers skip.

## Open questions

- Exact string value of `AbstractHeadlessServerTest.PROP_HARNESS_ENABLED` and the client
  gate lives in the external `com.github.stannismod.forge.testing` lib (not in-repo) —
  referenced but not readable here.
- Whether every one of the ~5 `*DisableTest`/`*GateTest` pairs asserts consequence-disable
  (not just accrual-disable) is sampled, not exhaustively verified.
- `SpecialPurposeItemContractTest`, `ItemUpgradeSlotEligibilityTest` subsystem assignment
  (items vs upgrades) inferred from name, not read.

## Weapons suites

| suite | tier | what it pins |
|---|---|---|
| `unit/GunSpecTest` (7) | unit | parts ADD UP; an empty build is not a gun; spread floors at true and the fire interval at one tick; a negative contribution is refused. The properties an addon's part relies on when it joins a build it knows nothing about |
| `unit/TurretMechanismTest` (8) | unit | the declared traverse rate is never exceeded; an out-of-arc command saturates VISIBLY instead of clamping silently; a jammed drive holds its bearing and still fires; a dead one does neither; the bearing survives a save |
| `server/TurretStandaloneTest` (7) | server | a gun with NO network fires at what it was pointed at; the round it fires is the one its build describes; a bare controller is not a gun; a dead drive stops it; a gun with its own hull in front of the barrel HOLDS (with the wall removed as a control); a gun in the shipyard that NO SHIP OWNS (a remnant) runs and counts its build, but is never commanded onto a world target and its trigger is refused at the launch — its coordinates are a shipyard address with no place in the world (weapons MECH-GUN-46; reshaped 2026-10-07 from "a gun aboard an unnamed ship does nothing", a state C11 PORT-14 shows does not occur). The last two were falsified against the unguarded build before being believed — both go red on their own assertions with the guards disabled |
| `server/UnsimulatedHullGroupTest` (1) | server | what a hull's blocks decide while it is named but NOT simulated. A shield emitter aboard a hull whose physics object the substrate dropped (no player near) is still framed on THAT hull — not ready, so it projects nothing — and still in the hull's shield domain, never the world frame at its shipyard address nor the dimension's domain (C11 PORT-16). The state is measured before the verdicts: the registry still names the block's ship and the substrate reports no physics object |
| `server/TurretOnAShipTest` (1) | server | a gun in the SHIPYARD fires into the world: the round is located afterwards and must not be at a shipyard address. Falsified by skipping the muzzle conversion — the round then appears at x=5 120 293, exactly where the defect predicts |
| `client/WeaponClientGroupTest` (16) | client | weapons as a real client sees and drives them, one shared client and one plot per scenario: a beam and a round are drawn by the player near them and not sent to one four kilometres away; a mirror's corner reaches the drawing; the bearing the server commands reaches the client's mount; a gun and a sensor spare a player carrying the installation's code and take him once the code does not match (only reachable on a client — the credential is carried by a PLAYER); the console's and the sensor's buttons and the console's readout cross the wire; the linker names a battery's target by line of sight; and a player's own hand places into a hole, breaks a damaged block and welds one. Each method names the clause it pins |
| `server/WeaponConsoleTest` (3) | server | one console points a whole battery; hold-fire stops the shooting and KEEPS the target (and releasing it resumes); losing the last console clears the target rather than leaving a battery firing at a point nobody can retract. Falsified twice: disabling the console-loss clear reddens only the third, and making guns ignore the network target reddens all three while leaving all six standalone tests green — which is the sharpest statement that the network is convenience and not capability |
| `unit/SignatureModelTest` (6) | unit | detection range and lock quality are two terms with two inputs: two targets shedding the SAME watts are noticed at the same distance and held sixteen-to-one differently; quality falls with the square of range; a cold target unresolvable by listening is held by illuminating; nothing is invisible. No constant is pinned — the SHAPE of each law is |
| `unit/TurretInterceptTest` (4) | unit | the lead's contract is a ARRIVAL, not a formula: the round and the target reach the aim point together, a still target is aimed at exactly, a receding one is led further out and an approaching one nearer, and a gun with no muzzle speed leads nothing instead of dividing by zero |
| `server/FireControlSensorTest` (2) | server | a battery nobody told anything engages a hostile its own sensor found — with acquisition DISABLED as the control in the same run, same battery, same zombie; and a cool target too far to hold by listening is tracked without being shot at until the sensor illuminates it. Falsified twice: forcing the lock gate open reddens only the second (six rounds into a contact held at 0.038), and disabling the sensor's publish reddens both |
| `server/ShieldConsoleReportsCollapseTest` (4) | server | native network collapse, endpoint absence and Forge world release. A cable's independent cached report exposes the publication handoff that a console's periodic pull can mask; energy is compared inside the same solve, excluding tile self-consumption |
| `unit/SubsystemNetworkWorldLifecycleTest` | unit | server authority and world release on owned managers and actual World constructors. Client lifecycle callbacks must stay outside the server's tables; domain-by-domain release preserves the other world |
| `server/TurretDamageDegradesTest` (1) | server | a gun shot through the damage engine's own entry point turns slowly, then seizes, and still fires down the bearing it stopped at — each rung asserted against the one before it. Falsified: with the condition read removed only this test reddens and all seven standalone gun tests stay green |
| `unit/TurretConditionTest` (5) · `unit/GunPartConditionTest` (5) | unit | the ladder goes one way and never improves; an explicit state outranks condition in both directions; a damaged part gives less of what it gives, negative contributions included |

The turret e2e polls rather than counting ticks (the harness server really runs), and its dead-drive
case waits for the gun to be assembled BEFORE killing the drive — an un-assembled gun is silent too,
and without that wait the test would pass without ever exercising its subject.
