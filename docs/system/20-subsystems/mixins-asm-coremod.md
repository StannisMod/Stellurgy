---
id: mixins-asm-coremod
owns: [mixin/, asm/]
entrypoints: [StellurgyPlugin#getMixinConfigs, StellurgyMixinPlugin#shouldApplyMixin]
depends-on: [dimension-planets, atmosphere-oxygen, world-gen, api-public, client-render, util-core]
depended-by: [rocket-entity, atmosphere-oxygen, world-gen, space-stations]
contracts: [C4, C6, C9, C31]
confidence: high
---

## Purpose

The whole-mod bytecode-weaving layer. A single Forge coremod (`asm/`) registers
one Mixin config (`mixins.stellurgy.json`); its common and client entries graft
Stellurgy behaviour onto vanilla `Entity`, `World`, `WorldServer(Multi)`, `PlayerList`,
`EntityPlayer(MP)`, `NetHandlerPlayClient` and `EntityRenderer`. One access
transformer widens `World.worldInfo`. Every mixin body is a thin delegation to a
handler that lives in another subsystem — this layer owns the *seam*, not the logic.

## Responsibility boundary

Owns: the coremod plugin, the Mixin config plugin (config-gated weaving), the
mixin classes, and `stellurgy_at.cfg`. **Does NOT own** the behaviour behind
each hook: gravity math (`util/GravityHandler`), atmosphere recompute
(`atmosphere/AtmosphereHandler`), GUI-bypass rules (`util/RocketInventoryHelper`),
per-dim weather/time (`world/weather/*`, `dimension/`), FF camera
(`client/KeyBindings`). The `asm/` package contains no `IClassTransformer`
— every hook is a mixin (see class javadocs).

## Key types

| class | role |
|-------|------|
| `asm/StellurgyPlugin` | `IFMLLoadingPlugin` + MixinBooter `IEarlyMixinLoader`; returns the one config name, no AT/transformer/ModContainer |
| `mixin/StellurgyMixinPlugin` | `IMixinConfigPlugin`; reads `.cfg` at `onLoad`, gates 3 WorldInfo mixins on `perDimWorldInfo` (`MixinWorldProvider` is deliberately not among them — terrain identity is not weather) |

> **No production mixin targets code this mod COMPILES.** The vendored engine and our own tiles are edited in place:
> `TileAdvancedFlightComputer` itself `implements IPhysicsBlockController` (its `onPhysicsTick` is the force controller), and
> `mixins.stellurgy.json` lists mixins over vanilla and Forge only. `StellurgyMixinPlugin` does not probe the classpath for VS
> (it is compiled in).
>
> **The flight recorder and the spawn diagnostics are test-side.** Production carries the control law and nothing that records; the
> per-physics-step sample is taken by the TEST mixin `MixinPhysicsCalculationsMotionSample` around the physics loop's own call into
> each controller (`src/test/.../test/mixin/`). The spawn diagnostics are `test/trace/SpawnMemory` (an instance of the server's
> `SideTrace`), fed by the test mixin `MixinWorldServerShipManagerDiag`, which reads the private `ShipSpawnDetector.blacklist` size
> reflectively (`MixinWorldServerShipManagerDiag.java:144-157`; there is no `blacklistSize()` accessor).
>
> **Valkyrien Skies statics (vendored tree, `valkyrienskies/`).** `ShipSpawnDetector.blacklist` and `BlockPhysicsDetails.blockToMass`
> are `volatile` IMMUTABLE collections, built whole by `syncWithConfig()` and swapped in — at the mod's `init` once every block is
> registered (`ValkyrienSkiesMod.java:197` → `VSConfig.rederive()`), and again on a config reload (`VSConfig.java:212-226`) — never
> edited in place, so an assembly or a physics step reads either the old table or the new, never a half-built one; a read before init
> throws (`ShipSpawnDetector.java:54-57`). `ValkyrienSkiesMod`'s pre-init and init throw on a SECOND run
> (`ValkyrienSkiesMod.java:140,192-194`) and `isSpongePresent()` throws before init rather than answering a default (`:278-285`).
>
> `mixins.stellurgy.json` owns the complete weaving list and side selection; C6 maps the injection
> contracts. The examples below explain seams rather than enumerate that configuration.

| `MixinEntityGravity` | `@Inject(HEAD)` `onUpdate` on `Entity`+3 non-super-calling subclasses → `GravityHandler.applyGravity` |
| `MixinEntityPlayerInventoryAccess` | `@Redirect` `canInteractWith` in `EntityPlayer.onUpdate` → keep rocket GUI open |
| `MixinEntityPlayerMPInventoryAccess` | server twin of the above (`EntityPlayerMP.onUpdate` re-checks independently) |
| `MixinWorldSetBlockState` | `@Inject(RETURN)` `setBlockState(BlockPos,IBlockState,int)Z` → `AtmosphereHandler.onBlockChange` |
| `MixinWorldProvider` | `@Inject(HEAD)` `setWorld` → install `StellurgyPlanetWorldInfo` before the provider caches world type / generator options; `@Inject(HEAD, cancellable)` Forge's `getWorldTime` → a body world's time of day from `TimeOfDay` (C16 CLOCK-6), both sides. NOT gated by `perDimWorldInfo` |
| `MixinWorldServerMulti` | `@Inject(RETURN)` `<init>` → swap `DerivedWorldInfo` for `StellurgyDimensionWorldInfo` |
| `MixinWorldServer` | `@Redirect` `setWorldTime` ordinal 0 in `tick()` → round sleep-wake to `rotationalPeriod` |
| `MixinPlayerList` | `@Redirect` the rain gate (`WorldServer.isRaining()`) + `@Inject(TAIL)` the stale-weather clear, in `updateTimeAndWeatherForPlayer`; both `require = 1`. **Never HEAD+cancel**: that form silently dropped vanilla's `SPacketSpawnPosition` and every client kept the placeholder spawn `(8,64,8)` after login and every dim transfer |
| `MixinAcidRainRender` (client) | `@Redirect` `GlStateManager.color` in `renderRainSnow`, `require=0` → green acid tint |
| `MixinNetHandlerFFCameraRepin` (client) | `@Inject(HEAD+RETURN)` `handlePlayerPosLook` → re-pin FF camera around the riding echo |
| `MixinEntityDeckHeld` | Connects the body's lifecycle to its own `DeckHeld` state; [C6](../30-contracts/C6-mixin-asm-at.md) owns the exact injection sites and C31 the control/request lifecycle |
| `MixinEntityMinecartDeckWrite` | `@Inject(HEAD)` `setPosition` on `EntityMinecart` — the base method's write admission on the one deck body whose override does not call super; [C6](../30-contracts/C6-mixin-asm-at.md) owns the exact site |
| `MixinEntityShipLocalMove` | `@Inject(HEAD)` `move`, cancellable, `priority = 0` — runs before the physics mod's own callback; a body a deck holds is replayed against the deck's blocks in the deck frame, otherwise inert unless armed through `ShipLocalMoveControl` (`MixinEntityShipLocalMove.java:31-44`) |
| `MixinChunkUnloadKeepsRiddenSeats` | `@Redirect` `World.unloadEntities(Collection)` in `Chunk.onUnload` (`require = 1`) → `EntityDummy.unloadChunkEntities`: keeps a ridden seat mount and its riders in the world and out of the unloading chunk's saved entity list (`MECH-MIX-11`) |
| `MixinEntityPlayerJetpackKeys` | Mixin onto `EntityPlayer` implementing `JetpackKeys` with `@Unique` per-player space and R-hold key flags (`MixinEntityPlayerJetpackKeys.java:15-39`); the R flag's key-sync edges and rescue consumer belong to `libvulpes` key sync and `MECH-SAT-36` |

## Mechanics

The server teleport counter distinguishes a new placement from vanilla's automatic movement
responses at their call sites (`MixinNetHandlerServerTeleportCount`, C31 HOLD-2). Its per-connection
scope is restored in `finally`; equal coordinates do not excuse a new external request. C6 guards
the complete automatic-call seam rather than silently counting an unmarked extra call.
The server's `sendPacket` hook emits `PacketTeleportOrigin` before a vanilla position-look. The
client's apply hook consumes its automatic flag by vanilla teleport id, so a second deliberate
request naming the same point is still counted. A missing origin record is explicitly reported
and cannot silently claim the automatic exemption; C2 owns the additional packet's wire shape.

The environment seams implement C30 ENT-9 `[V][BEH]`. `DeckFrameTick#worldFactPoint` supplies the
scope; `MixinWorldEnvironmentAtWorldPoint` redirects environmental reads on both sides while its
raw-query scope protects storage geometry and light propagation. Candidate spawn checks establish
the same scope before an entity exists. Entity-specific seams convert raw mob sky, snow-golem
column/temperature and despawn coordinates at their consumers. VSK's client precipitation query
already includes ship roofs; the server's raw world rain query does not (C30 ENT-9).

- **MECH-MIX-01 — coremod registration.** `getMixinConfigs()` returns the single
  `mixins.stellurgy.json`; MixinBooter (present in dev AND packaged) queues it
  on the `LaunchClassLoader`. The plugin deliberately references no `spongepowered.asm`
  class and returns null AT/ModContainer/setup. `asm/StellurgyPlugin.java:32-46`
- **MECH-MIX-02 — config-gated weaving.** `StellurgyMixinPlugin.shouldApply(perDim, allowSkipOnPlanets,
  allowSkipOnOverworld, name)` is a pure function: `MixinWorldServerMulti` and `MixinPlayerList`
  weave iff `perDimWorldInfo`; `MixinWorldServer` weaves iff EITHER the per-dim clock or a
  non-default time-skip policy needs it (it carries both seams); all others always weave. The instance
  `shouldApplyMixin` additionally skips the five Distant Horizons mixins when
  `Launch.classLoader.getClassBytes(targetClassName)` is null, and delegates the rest to `shouldApply`.
  The flags are read once at `onLoad` straight from the `.cfg` file (not `StellurgyConfiguration`,
  which is populated after the coremod phase), fail-open to the shipped defaults.
  `mixin/StellurgyMixinPlugin.java:65-153`
- **MECH-MIX-03 — per-dim gravity.** `onUpdate` HEAD-inject on `Entity` plus
  `EntityFallingBlock`/`EntityMinecart`/`EntityTNTPrimed` (they override `onUpdate`
  without `super`), delegating to `GravityHandler.applyGravity`. `mixin/MixinEntityGravity.java:26-32`
- **MECH-MIX-04 — rocket tile-screen reach.** Redirect of `Container.canInteractWith` inside both
  `EntityPlayer.onUpdate` and `EntityPlayerMP.onUpdate` to
  `RocketInventoryHelper.shouldAllowContainerInteract`, so storage-local tile coordinates are
  checked against their owning rocket. Other containers retain their own reach checks.
  `mixin/MixinEntityPlayerInventoryAccess.java:16-22`,
  `mixin/MixinEntityPlayerMPInventoryAccess.java:23-29`
- **MECH-MIX-05 — atmosphere recompute.** RETURN-inject on `World.setBlockState(...I)Z`
  → `AtmosphereHandler.onBlockChange`; the handler self-guards on `!world.isRemote` and
  chunk-loaded; no config flag guards it. `mixin/MixinWorldSetBlockState.java:27-33`,
  `atmosphere/AtmosphereHandler.java:124`
- **MECH-MIX-06 — WorldInfo wrapper install.** After each `WorldServerMulti` ctor,
  `PlanetWeatherManager.wrapWorldInfoIfNeeded` may replace `DerivedWorldInfo` with
  `StellurgyDimensionWorldInfo`; provider-not-ready is tolerated (WorldEvent.Load fallback in
  event-handlers). `mixin/MixinWorldServerMulti.java:29-41`
- **MECH-MIX-07 — sleep-wake rounding.** Redirect of the ordinal-0 `setWorldTime` in
  `WorldServer.tick()` (the sleep-skip, not the +1 increment); for `IPlanetaryProvider`
  dims rounds to `rotationalPeriod` via `StellurgyDimensionWorldInfo.computeSleepWakeTime`.
  Runtime re-checks `cfg.perDimWorldInfo` (belt-and-suspenders over MECH-MIX-02).
  `mixin/MixinWorldServer.java:32-49`
- **MECH-MIX-08 — weather-sync fix.** Redirects the single `WorldServer.isRaining()` call inside
  vanilla `updateTimeAndWeatherForPlayer` to the `WorldInfo` flag (not the lerped
  `getRainStrength`), so a joining / transitioning player sees rain immediately; a TAIL inject adds
  the "not raining" branch vanilla lacks, clearing a partial-rain state carried in from another dim.
  Rain codes: 1=start, 2=stop, 7=rainStrength, 8=thunderStrength.
  **It redirects rather than cancelling on purpose.** Cancelling at HEAD and
  re-issuing vanilla's packets from a copy silently drops
  `SPacketSpawnPosition(worldIn.getSpawnPoint())`, so no client learns the world spawn on login or
  on a cross-dim transfer. Redirecting the one call Stellurgy disagrees with leaves every other packet, present and
  future, owned by vanilla. Both injections carry `require = 1`: the config's `defaultRequire` is 0,
  so a selector that matched nothing would re-introduce the bug as a silent no-op.
  `mixin/MixinPlayerList.java` (the two injectors; line numbers deliberately dropped — this file has
  been rewritten twice by the same defect and a pinned range rots faster than the claim)
- **MECH-MIX-09 — acid-rain tint.** Client redirect of the single `GlStateManager.color`
  before `renderRainSnow`; multiplies by (0.45,0.95,0.30) when
  `DimensionProperties.isAcidicRain()`. `require=0` → silently skips if OptiFine rewrote
  the method. `mixin/MixinAcidRainRender.java:33-57`
- **MECH-MIX-10 — FF camera re-pin.** Client HEAD+RETURN inject on `handlePlayerPosLook`
  captures the pending mouse delta before, and re-pins the Free-Flight camera after, the
  server's riding-echo; all gating lives in `KeyBindings`. `mixin/MixinNetHandlerFFCameraRepin.java:26-36`
- **MECH-MIX-11 — ridden seat mount chunk-unload retention.** `[V][T]` Redirect of the single
  `World.unloadEntities(Collection)` call inside `Chunk.onUnload` (`require = 1`, common array,
  always woven, no config flag) delegates to `EntityDummy.unloadChunkEntities`, which removes every
  non-dead `EntityDummy` carrying passengers and every non-dead entity riding an `EntityDummy` from
  the chunk section's entity set (clearing `addedToChunk` on each) before calling
  `world.unloadEntities`. Those mounts and riders therefore never enter `unloadedEntityList` and are
  absent from the `entityLists` that `saveChunkData` serialises immediately after `onUnload`, so
  neither can a chunk unload leave a rider bound to a non-dead mount outside `loadedEntityList` nor
  can a later load rebuild a duplicate bound dummy from this chunk's NBT; riderless dummies unload
  normally. The redirect sits at the call itself rather than HEAD so vanilla keeps ownership of
  every other side of `onUnload`. Behaviour contract: C9 SHIPCTL-25.
  `mixin/MixinChunkUnloadKeepsRiddenSeats.java:28-34`, `entity/EntityDummy.java:623-648`

## State & persistence

No NBT owned. Reads config flag `Planet.perDimWorldInfo` (default true) directly from
`advRocketry/stellurgy.cfg` at coremod load; also reads the vanilla
`doDaylightCycle` game-rule when re-issuing the time packet (seam-nbt row, read-only).
`mixin/StellurgyMixinPlugin.java:55-61`, `mixin/MixinPlayerList.java` (the `@Redirect`)

## Invariants

- **INV-MIX-01 [T][BEH]** The 3 WorldInfo mixins weave iff `perDimWorldInfo` is on; all other
  mixins always weave. `StellurgyMixinPluginTest.java:46-69` Pinned by `StellurgyMixinPluginTest#worldInfoMixinsApplyWhenPerDimWorldInfoEnabled`, `StellurgyMixinPluginTest#worldInfoMixinsSkippedWhenPerDimWorldInfoDisabled`, `StellurgyMixinPluginTest#nonWorldInfoMixinsAlwaysApplyRegardlessOfFlag`.
- **INV-MIX-02** — retired.
- **INV-MIX-03** — retired.
- **INV-MIX-04 [V][BEH]** Gravity hook is woven on `Entity` and all three non-super-calling
  subclasses (`@Mixin({Entity, EntityFallingBlock, EntityMinecart, EntityTNTPrimed})`, `@Inject onUpdate`
  HEAD). `mixin/MixinEntityGravity.java:26-29`. The per-dimension behaviour (Stellurgy and vanilla dims) is unpinned.
- **INV-MIX-05** — retired.
- **INV-MIX-06** — retired.
- **INV-MIX-07 [T][BEH]** Sleep-wake redirect fires only on `IPlanetaryProvider` dims with
  `perDimWorldInfo`; non-Stellurgy worlds keep vanilla rounding. `mixin/MixinWorldServer.java:54-59`.
  Pinned by `PlanetBedSleepClientGroupTest#sleepingOnPlanetSkipsToPlanetaryDawnOnly` and
  `#vanillaDawnIsKeptOutsideTheEnabledPlanetaryClock`, observing the actual sleep-clock write on
  an enabled planet, a master-off planet and a vanilla world.
- **INV-MIX-08** — retired. It described a world-border initialisation that `MixinPlayerList` does not
  contain: the mixin redirects one weather call and appends a weather-clear at the tail (MECH-MIX-08), and
  every other packet of the method, the world border's included, is vanilla's.

## Failure modes & edge cases

- Fail-open config read: any error → `perDimWorldInfo=true`, i.e. WorldInfo mixins weave
  (pre-plugin behaviour). `mixin/StellurgyMixinPlugin.java:63-66`
- OptiFine/render mods rewrite `renderRainSnow` → acid tint silently absent (`require=0`),
  config still applies. `mixin/MixinAcidRainRender.java:38-40`
- `WorldServerMulti` ctor may return before its provider is ready → wrapper skipped,
  caught by the `WorldEvent.Load` fallback in event-handlers. `mixin/MixinWorldServerMulti.java:22-24`
- Dev vs prod: `@Inject`/`@Redirect` silently no-op under a wrong dev refmap; run dev with
  `-Dmixin.env.disableRefMap=true`. 

## Integration seams

- **C6 mixin/AT.** 9 mixins (`seam-mixin.tsv`), all `remap=true`; AT
  `stellurgy_at.cfg` = `public net.minecraft.world.World field_72986_A` (widens
  `worldInfo` for the async-weather wrapper swap). Registered via `FMLAT` +
  `FMLCorePlugin` manifest attrs (`build.gradle:219-229`, `gradle.properties:98,126`).
- Hooked vanilla targets: `Entity(+3)`, `World`, `WorldServer`, `WorldServerMulti`,
  `PlayerList`, `EntityPlayer`, `EntityPlayerMP`, `NetHandlerPlayClient`, `EntityRenderer`.
- Downstream handlers: `GravityHandler`, `AtmosphereHandler`, `RocketInventoryHelper`,
  `PlanetWeatherManager`, `StellurgyDimensionWorldInfo`, `KeyBindings`, `DimensionProperties`.

## Config surface

`Planet.perDimWorldInfo` (C4, default true) — master switch. Off → MECH-MIX-06/07/08
mixins are **not woven** (weave-time via MECH-MIX-02) and MECH-MIX-07 also re-checks at
runtime. Full-disable path verified by `PerDimWorldInfoMasterToggleTest`. No other config
gates this subsystem; gravity/atmosphere/GUI-bypass hooks are always woven.

## Test coverage

| invariant | test |
|-----------|------|
| INV-MIX-01 | `test/unit/StellurgyMixinPluginTest.java:46-69` |
| INV-MIX-04 | none — `[V]` above |
| INV-MIX-07 | `PlanetBedSleepClientGroupTest#sleepingOnPlanetSkipsToPlanetaryDawnOnly`, `#vanillaDawnIsKeptOutsideTheEnabledPlanetaryClock` |
| MECH-MIX-07 | `test/unit/SleepWakeTimeTest.java`, `test/client/PlanetBedSleepClientGroupTest.java` |
| MECH-MIX-08 | `test/client/PlanetWorldOnTheClientGroupTest.java`, `PlanetWorldOnTheClientGroupTest.java` |
| MECH-MIX-06 | `test/server/WeatherBaselineTest.java`, `WeatherCycleDisableTest.java` |
| MECH-MIX-11 | `test/server/VSPilotSeatDummyReuseTest.java#aRiddenSeatMountStaysWithItsRiderAcrossChunkUnload` |

## Open questions

- `StellurgyMixinPlugin` hardcodes the relative path `config/advRocketry/stellurgy.cfg`
  and the section/key `Planet.perDimWorldInfo`; if FML's mod-config dir differs from
  `./config` or the key is renamed in `StellurgyConfiguration`, the read silently fails-open.
  Behaviour under a custom `--gameDir`/config dir not verified (unconfirmed).
