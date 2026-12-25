---
id: navigation
owns: [navigation/]
entrypoints: [TileNavigationComputer#refreshTarget, TileNavigationComputer#answerBodyInfo, TileNavigationComputer#syncOnChannel, ItemMemoryCrystal#ensureSeeded, JumpTrigger (builds ShipNavigation)]
depends-on: [space-model, universe-model, dimension-planets, hyperdrive, items]
depended-by: [hyperdrive, multiblock-machines (observatory survey), client-render]
contracts: [C1, C2, C4, C15, C16]
confidence: high
---

## Purpose

What a tier-2 ship KNOWS about where it can go, and how it points at it. Knowledge lives in an item, the
**memory crystal**: a list of one-record-per-body addresses that merge by freshness, copy add-only, sync
between ships, and are seeded once. Around that sit the pure rules for aiming at a moving body, for
deciding how much about a body the pilot has earned, and the adapter that lets the jump gate ask one real
ship about its navigation.

## Responsibility boundary

**Owns**: the crystal's data model and merge laws (`CrystalEntry`, `CrystalMemory`, `CrystalSync`), the
starter set (`CrystalSeeding`), the aim-lead iteration (`TargetPrediction`), the info-tier rule and its
field filter (`NavInfoRedaction`), the unredacted body readout (`NavBodyView`), and the ship-side
answers to the jump gate (`ShipNavigation`).

**Does NOT own**: the gate's clauses and refusal text (`JumpGate` — [hyperdrive](./hyperdrive.md)); the
console tile that holds the slots, the target and the buttons (`TileNavigationComputer`, mapped in
hyperdrive.md); the item shell (`ItemMemoryCrystal`, [items](./items.md)); the observatory survey that
WRITES entries ([planetary-data](./multiblock-machines/planetary-data.md), `TelescopeScan`); the
cell/name/frame model ([C15](../30-contracts/C15-cell-address-and-frame.md),
[space-model](../space-model.md)); the clock ([C16](../30-contracts/C16-space-clock.md)); the
`InfoTier` / `PlanetInfoField` ladder (universe layer, [universe-model](../universe-model.md)). The
older Advanced-Rocketry `SpacePosition` navigation is [space-nav](./util-core/space-nav.md) (`MECH-NAV-*`)
and shares nothing with this package.

## Key types

| type | role |
|---|---|
| `CrystalEntry` | immutable address: coord, name, kind, `InfoTier`, `observedTick`, `dimId`; freshness merge; NBT |
| `CrystalMemory` | insertion-ordered map identity-key → entry; `record`, `copyFrom`, NBT under `navAddresses` |
| `CrystalSync` | symmetric union of two `CrystalMemory` |
| `CrystalSeeding` | `starterFor(World)` → the first-use address set |
| `TargetPrediction` | `aimAt(dim, origin, now, Ephemeris, Flight, CellFrames)` bounded fixed-point lead |
| `NavInfoRedaction` | `tierFor(...)` and `redact(map, tier)` |
| `NavBodyView` | `of(SystemBody, CrystalEntry)` → ordered `PlanetInfoField → String` |
| `ShipNavigation` | `JumpGate.ShipContext` for one ship: nav-computer lookup, ledger position, drive answers, planned transit |
| `NavInputValidation`, `NavWireMap`, `NavButtonLayout` | the console's strict typed-input law; the one button-tag → wire-id table, inspect id outside it; the pure window-relative button rectangles (`INV-IVC-10`) |
| `NavMapProjection`, `NavMapClusters`, `NavLabelPlacement` | the star map's camera/projection algebra and its exact inverse; pin clustering; label placement |
| `NavClickLogic`, `NavSearch`, `NavTextFit` | the map's click-gesture decision; name search and the find cycle; code-point-safe width trim |
| `NavLineSpec`, `NavForecastLines`, `NavDossierLines`, `NavCardFormat` | the right panel's pure line decisions: forecast, dossier, card — each a key, a mode, pre-formatted args |
| `NavScrollModel`, `NavScaleFormat`, `NavPhase` | the panel's bottom-pinned scroll law; the scale readout's formatting; the position-derived work-smear phase |

## Mechanics

### MECH-NVG-01 — An entry names a body, not a point
An entry's identity is `dim:<dimId>` when it carries a dimension, else `cell:<cellKey>` for a hand-noted
bare coordinate. The coordinate it carries is the observation, never the identity; so one planet seen at
two orbital positions is one entry, and a body and a bare point at the same coordinate are two. [V]
`CrystalEntry.java:89-94`, `CrystalMemory.java:48-52`. [T] `CrystalMemoryTest.java:35`, `:55`.

### MECH-NVG-02 — Merge by freshness
Same identity: the larger `observedTick` wins outright; on equal ticks the entry whose detail tier is
`atLeast` the other's wins (the incoming one on an exact tier tie). Merging different identities throws.
`record` returns whether the crystal changed. [V] `CrystalEntry.java:124-139`, `CrystalMemory.java:48-64`.
[T] `CrystalMemoryTest.java:78`, `:90`.

### MECH-NVG-03 — Copy is add-only; sync is the symmetric union
`copyFrom` records every source entry into the target (never removes, never mutates the source); `sync`
copies B into A, then a snapshot of A's pre-merge state into B, so both end as the union with the
fresher record of each shared body. Returns the number of entries changed (0 = already in step). [V]
`CrystalMemory.java:71-82`, `CrystalSync.java:23-33`. [T] `CrystalMemoryTest.java:101`, `:119`;
`NavRedactionAndSyncTest.java:136`, `:151`, `:165`. Exception to "already in step": see Failure modes.

### MECH-NVG-04 — Unlimited capacity, wholesale blanking only
No size cap. In production a crystal is emptied only by the console's "erase source" writing a fresh
`CrystalMemory` onto the source slot; the ship slot is never touched by it. `erase(coord)`, `eraseAll`,
`knows` and `forBody` have no production caller (tests only). [V] `CrystalMemory.java:34-35,79-87,103-109`,
`TileNavigationComputer.java:409-416`; callers by Grep over `src/main` (2026-10-06).

### MECH-NVG-05 — Seeded once, on first use, server side
`ItemMemoryCrystal.ensureSeeded` sets `navSeeded` BEFORE seeding and merges `starterFor` into whatever the
stack already holds; a flagged crystal is never re-seeded, so a blanked one stays blank. Skipped on the
client and with no world. The console calls it when a crystal is inserted. [V]
`ItemMemoryCrystal.java:29,65-78`, `TileNavigationComputer.java:379-384` (`setInventorySlotContents`).

### MECH-NVG-06 — What the starter set contains
Empty if there is no world, no server or no `UniverseRegistry`. Otherwise: the home world (dim 0) when the
registry can name it, plus candidate bodies from the discovery flag — `planetsMustBeDiscovered` OFF (the
config default) → every registered dimension; ON → only `knownPlanets`. Dim 0 and any body whose cell is
the home body's cell or inside its zone (moons) are skipped; a body the registry cannot name is skipped.
Everything is stamped `InfoTier.TELESCOPE` and with the SPACE clock, with `dimId` as identity. [V]
`CrystalSeeding.java:42-103` (flag `:73-76`, skips `:81-96`, clock `:58`, zone test `:109-113`),
`StellurgyConfiguration.java:929`. [T] only at milestone level, not pinned per clause: the moon-skip
and home-record are red-witnessed in `M1PlanetToPlanetMilestoneE2ETest.java:296-302` (a witness recorded
in a javadoc, not an assertion this author located and read).

### MECH-NVG-07 — Aim at where the body will be when the flight ends
`aimAt` starts from the body's address now, then up to `MAX_PASSES` times: price the flight to the
current aim through the cell frames at (now + previous flight ticks), re-ask the ephemeris for the body at
(now + new ticks), and stop when both the ticks and the point repeat. A body that cannot be located at
the start returns `null` (never a coordinate); one that vanishes mid-pass keeps the best aim so far; a
null origin or flight law returns the present address; null frames means the static reading. The cell is
the body's durable name at every tick; only the in-cell point leads. [V] `TargetPrediction.java:38,64-91`.
[T] `TargetPredictionTest.java:78`, `:98`, `:109`, `:124`, `:148`, `:169`, `:177`.

### MECH-NVG-08 — The console re-aims on the server, with the space clock
`refreshTarget` runs only server-side and only for a body target (not a hand-typed cell). It feeds
`aimAt` a STRICT dimension lookup (unknown dim → no answer, never the overworld), the body's full address
(not just its cell), `JumpSpeed.transitTicks` at the ship's planned speed, and the registry as frames.
Unlocatable → the last known target is kept and `targetResolved` goes false (the gate then refuses). [V]
`TileNavigationComputer.java:207-258` (clock `:213`, strict `:221-225`, keep-last `:247-250`). Owned
by hyperdrive; recorded here because it is `TargetPrediction`'s only production caller.

### MECH-NVG-09 — Information is earned by proximity; memory counts too
`tierFor`: ORBIT when the measured distance ≤ `ORBIT_ZONE_BLOCKS` (= the entry ring); else APPROACH when
the ship's cell key equals the body's name's cell key; else TELESCOPE. The result is the better of that and
the crystal's recorded tier. Distance is an INPUT measured by the caller through both frames at one tick;
the cell test needs no tick. `redact` keeps only fields visible at the tier, preserving order. [V]
`NavInfoRedaction.java:28-29,50-64,70-81`. [T] `NavRedactionAndSyncTest.java:49`, `:58`, `:66`, `:74`,
`:82`, `:97` (ORBIT follows the metre, not the cell name), `:110`, `:124`. Sanctioned by
[C15](../30-contracts/C15-cell-address-and-frame.md) ADDR-15 (maintainer ruling 2026-08-01).

### MECH-NVG-10 — The redacted answer is built on the server
On a pick the console aims at the entry's body, finds the `SystemBody` (by `dimId` at the target's
address when the entry names a body; by shared cell for a bare coordinate), computes the tier from the
ship's ledger coordinate, the measured registry distance at the space clock and the entry's detail, then
sends `PacketNavBodyInfo` of `redact(NavBodyView.of(body, entry), tier)` to that player only. No body at
the address → silence. On the client the reply is delivered into the player's open
`ContainerNavigationComputer`, and only when the reply's `PlanetInfoField.COORDINATE` equals the cell the
container already inspected, so a reply racing a re-selection or a closed screen changes nothing ([C2](../30-contracts/C2-network-wire.md)
row `PacketNavBodyInfo`). An inspect whose payload names an index outside the ship's crystal list is
refused the same silent way — no packet, no state change — and a payload too short to carry the index
never reaches the console at all: the machine packet's decode step refuses it before the command branch
runs. [V]
`TileNavigationComputer.java:63,633-635,689-695,818`, `ContainerNavigationComputer.java:125-135`, `PacketMachine.java:176-185`.
The inspect answer and its refusals on the real server: [T]
`NavigationComputerTest#inspectPacketAnswersPinANotTargetAndKeepsCommitment`,
`NavigationComputerTest#inspectPacketOutOfRangeAndShortPayloadAreRefusedSafely`,
`NavigationComputerTest#acceptBodyInfoAcceptsOnlyMatchingCoordinateAndNeverMutatesOnStale`.
The aiming path a pilot walks — search, select, Set target on the chosen body — reaches the same answer
through the player's own input: [T] `NavStarMapPilotE2ETest#navStarMapPilotInspectNeverDisarmsAndSetTargetAims`.
The reply's fields become dossier lines by a pure law on the displaying side: pressure, temperature,
mass, biomes — each only when the reply carries it AND the tier ladder shows it at the reply's tier (a
forged reply smuggles nothing past a telescope-tier selection), each skipped cleanly when its value does
not parse, at most four lines with no holes between them; pressure is stored in hundredths of an
atmosphere and shown in atmospheres. [V] `NavDossierLines.java:38-81`. [T]
`NavForecastAndCardUnitTest#dossierLinesRespectTheTierLadderAndSkipMalformedValues`.

### MECH-NVG-11 — The unredacted readout
`NavBodyView.of` always carries COORDINATE (the body's durable name cell key, never an offset), NAME
(crystal's name, else the dimension's, else the kind) and TOPOLOGY (kind). For a body with a dimension
(not stars/belts/slots; landability irrelevant) it adds atmosphere density and presence, average
temperature, the body's mass in Earth masses under `MASS` — absent when nobody stated one, never its surface gravity
under that label — and biome count. A field nobody can supply is absent, not blank. [V][T]
`NavBodyView.java:27-55`; `NavigationReadoutServerTest.java:42`.

### MECH-NVG-12 — A ship answers the gate from its own console and ledger
`ShipNavigation` is a thin per-call view: the nav computer is the loaded `TileNavigationComputer` whose own
flight-computer link equals this ship's flight-computer block (no region/position filter); position and
"known" come from the durable ledger; drive answers are read fresh from `ShipDrive` each call. An
unmeasured hull raises no coverage objection (0). The in-flight energy cost is draw × planned transit
ticks (0 with no drive); the "direct crossing?" answer is delegated to
`ShipTransitManager.jumpsDirect` (short enough AND the target cell can get a slot), the predicate departure
itself reads; `plannedJumpIsDirect` is read by the console's forecast snapshot (`directCrossing`), so the
pilot's "direct crossing" line is the same predicate the jump gate would apply. [V]
`ShipNavigation.java:51-54,109-115,128-139,149-158,168-178,181-188,194-212`;
`ShipTransitManager.java:1055-1057`; `TileNavigationComputer.java:515`. [T] the lookup's per-ship identity under two craft:
`NavLookupNamesItsOwnShipTest`, methods named at INV-NVG-09.

### MECH-NVG-13 — Sync across consoles is opt-in by channel, server-only
`syncOnChannel` does nothing on the client or at channel 0; otherwise it syncs this console's ship crystal
with every other loaded console (all dimensions) on the same channel that holds a crystal, writing back
only the sides that changed. Copy-source-into-ship is likewise server-side. [V]
`TileNavigationComputer.java:727-767` (channel-0 guard `:728`), `:640-644`, `:395-407`.

## State & persistence

| key | owner | note |
|---|---|---|
| `navAddresses` | crystal item NBT | list of entry compounds, insertion order = learned order |
| entry: coord tags, `name`, `kind`, `detail`, `observedTick`, `dim` | `CrystalEntry` | `kind`/`detail` stored by enum NAME; `dim` absent reads as "no body" |
| `navSeeded` | crystal item NBT | one-shot seeding flag |

Read is forgiving: an unreadable `kind` → `PLANET`, an unreadable `detail` → `TELESCOPE`, a missing tag →
empty crystal, a null entry skipped; entries re-enter through `record`, so duplicate identities in stored
NBT merge on load. [V] `CrystalEntry.java:33-37,141-188`, `CrystalMemory.java:131-157`,
`ItemMemoryCrystal.java:29`. No test asserts the round trip of name/kind/detail/tick/coord/`dim`. The item is stack-size 1
(`ItemMemoryCrystal.java:32`). Persisted `observedTick` is a SPACE-clock value (C16); nothing here reconciles
a rolled-back clock.

## Invariants

- **INV-NVG-01** `[T][BEH]` A `CrystalMemory` holds at most one entry per identity key; the key is the body's
  `dimId` when it has one, else the coordinate's cell. `CrystalMemory.java:48-64`; `CrystalEntry.java:89`.
  Pinned in game by `NavigationComputerTest#copyPacketsKeepBodyIdentitiesDistinctAndRefreshEachOnlyOnce`,
  `…#aCopyPacketKeepsNewerPointObservationsAndUnrelatedAddresses` and
  `…#aCopyPacketRefreshesOnePointWithoutDuplicatingItOrTakingItsSource`. Recorded positions can
  share a cell across different bodies or change for one body without conflating or duplicating
  destinations; point observations at different local positions in one cell merge. Pure laws:
  `CrystalMemoryTest#twoSightingsOfOneBodyAreOneRecord`, `…#oneAddressIsHeldOnce`.
- **INV-NVG-02** `[T][BEH]` `record`/`copyFrom`/`sync` never remove an address and never replace a record with
  an older observation. `CrystalMemory.java:71-82`, `CrystalEntry.java:132-137`; unit `CrystalMemoryTest.java:90`, `:101`.
  Pinned by `NavigationComputerTest#aCopyPacketKeepsNewerPointObservationsAndUnrelatedAddresses`,
  `…#aCopyPacketRefreshesOnePointWithoutDuplicatingItOrTakingItsSource` and
  `…#syncPacketsKeepBothCrystalsHoldingTheirUnionAndFreshestObservation`. Actual packet decoding
  reaches the server callback; item-record snapshots verify retained addresses, refused stale
  observations even with greater detail, accepted fresh ones even with lower detail, and unchanged
  copy sources. Sync retains both sides' distinct
  knowledge and their freshest shared observation, with independent handoff/writeback witnesses.
- **INV-NVG-03** — retired.
- **INV-NVG-04** — retired.
- **INV-NVG-05** `[V][SYS]` Starter entries are stamped at `TELESCOPE` and with the space clock, never a world's
  own, so seeded stamps are comparable with each other. `CrystalSeeding.java:58-62,99-100`. FOR: INV-NVG-02.
- **INV-NVG-06** `[T][BEH]` The redaction is applied by the server before the packet is built; an unearned field
  is never written to the wire. `TileNavigationComputer#answerBodyInfo`; `NavInfoRedaction#redact`.
  `NavigationComputerTest#selectedBodyFieldsAreRedactedBeforeTheyReachTheConnection` observes the
  actual outbound FML bytes for all three recorded tiers and compares every supplied field/value
  against the full server view and the declared visibility schema. It does not rely on the client
  packet reader to discard secrets. The frame count must disclose all bytes, including trailing fields.
- **INV-NVG-07** `[T][BEH]` The tier is never lower than the crystal's recorded tier and never lower than
  proximity gives. `NavInfoRedaction.java:60-63`. `[T]` `NavRedactionAndSyncTest.java:74`, `:82`.
  `NavigationComputerTest#selectedBodyAnswersKeepTheBetterOfMemoryAndShipProximity` reads the
  encoded answer for distant observers with each recorded tier, and for telescope memories in the
  body's neighbourhood and orbit. Actual frame-aware distance and cell identity establish each
  premise. The unlinked-observer case independently checks all recorded tiers in
  `…#selectedBodyFieldsAreRedactedBeforeTheyReachTheConnection`. Neither scenario claims GUI display.
- **INV-NVG-08** `[V][BEH]` `TargetPrediction.aimAt` returns `null` only when the body has no address at the
  start; never an invented coordinate; it runs at most `MAX_PASSES` refinement passes.
  `TargetPrediction.java:64-91`. `[T]` `TargetPredictionTest.java:169`.
- **INV-NVG-09** `[T][BEH]` A ship's navigation computer is found by the console's link to THIS ship's flight
  computer block, and by nothing else. `ShipNavigation.java:220-237`. Pinned by
  `NavLookupNamesItsOwnShipTest#eachShipsNavigationLookupAnswersForItsOwnShip` and
  `…#aConsoleLinkedElsewhereCannotNavigateForItsFormerShip`. With two actual ships loaded,
  changing a console's link makes it unavailable to its former flight computer and usable by the
  new one, even while the console remains physically on its former ship. The latter method reads
  the chosen console's link and has independent refusal and successful-lookup witnesses.
- **INV-NVG-10** `[V][SYS]` Crystal mutation requests are honoured on the server only. `TileNavigationComputer.java:639-648`. FOR: INV-NVG-02.
- **INV-NVG-11** `[T][BEH]` The readout's MASS line carries the body's mass in Earth masses, never its surface
  gravity, and a body nobody stated a mass for has no MASS line (`NavBodyView.java:47-52`; MECH-NVG-11). Pinned by
  `NavigationReadoutServerTest#theMassLineCarriesTheBodysMassNotItsGravity`.
- **INV-NVG-12** `[T][V]` `NavInputValidation.parseLongStrict`/`parseChannelStrict` return present exact
  Java `Long.parseLong`/`Integer.parseInt` trimmed values or `OptionalLong.empty()`/`OptionalInt.empty()` —
  never a `0` stand-in — and `sectorErrorMask` sets exactly the offending coordinate bits.
  `NavInputValidation.java:26-52,59-71`. Pinned by `NavWireAndInputUnitTest#strictSectorParserNeverFallsBackToZero`
  and `NavWireAndInputUnitTest#strictChannelParserNeverFallsBackToZero` (each `@Pins` + `@RedWitness`, run by
  `testUnit`). The same refusal through the real screen: invalid sector or channel text sends zero wire packets,
  shows the red hint (`Invalid integer` / `Invalid channel: integer needed`) and leaves the server's target and
  channel untouched, while valid text up to the full negative int range parses and sends. [T]
  `NavigationComputerGuiClientGroupTest#strictSectorAndChannelValidationZeroPacketsAndRedHints`.
- **INV-NVG-13** `[T][V]` `NavWireMap.wireIdForButtonTag` maps widget tags to machine packet ids
  (`0→0, 1→1, 2→2, 3→4, 4→5, 5→6, 6→7, 25→3`, `OptionalInt.empty()` for local-only tags `20..24` and unknown
  tags), keeping tag `6` (`sky_labels` → wire `7`) and tag `25` (`Set target` → wire `3`) from colliding with
  `NET_ARM` (`6`), and `NET_INSPECT` uses wire id `8` distinct from all button wire ids.
  `NavWireMap.java:31-48,55-57`. [T] `NavWireAndInputUnitTest#wireIdMappingSeparatesGuiTagsFromWireIds`.
- **INV-NVG-14** `[T][V]` A `NET_INSPECT` (`8`) inspection answers the selected crystal entry's body
  info without changing the server target and without disarming an armed console
  (`answerSelectedBodyInfo` reads the entry's own coordinate, never the console's `target`, and never
  calls `disarm()`); aiming happens only through `NET_PICK` (`3`, `Set target` or double-click) via
  `setTargetBody` and its re-aim-disarms rule. `TileNavigationComputer.java:151-168,649-658,689-695,818-845`. [T]
  `NavigationComputerTest#inspectPacketAnswersPinANotTargetAndKeepsCommitment`. On the armed console through
  the real screen — a single click on a map pin inspects while the armed flag and the aim survive it, and the
  `Set target` press re-aims: [T] `NavigationComputerGuiClientGroupTest#mapInspectNeverDisarmsDoubleClickAndSetTargetAim`
  (`@Pins` + `@RedWitness` on the inspect's server branch). The pilot's whole walk — crystal in by his own
  slot clicks, aim by Set target, arm, inspect the pin again, re-aim at a typed coordinate, close — holds
  the same rule: [T]
  `NavStarMapPilotE2ETest#navStarMapPilotInspectNeverDisarmsAndSetTargetAims` (`@Pins` + `@RedWitness`).
- **INV-NVG-15** `[T][V]` `ContainerNavigationComputer.acceptBodyInfo` stores incoming body-info fields
  only when `fields.get(PlanetInfoField.COORDINATE)` equals the currently inspected entry's
  `entry.coord().cellKey()` — on mismatch `navInfoFields` is left untouched, whether previously empty
  or holding the last accepted dossier — and it stores a defensive copy
  (`new java.util.LinkedHashMap<>(fields)`), while `selectForInspection` clears
  `navInfoFields`/`navInfoTier` only when the selected crystal index actually changes.
  `ContainerNavigationComputer.java:110-135`. [T]
  `NavigationComputerTest#acceptBodyInfoAcceptsOnlyMatchingCoordinateAndNeverMutatesOnStale`.
- **INV-NVG-16** `[T][V]` The map's release decision (`NavClickLogic.decideOnRelease`) returns `ACTION_NONE`
  keeping prior selection and resetting click memory when `!clickEligible` (pan drag or release outside plot),
  returns `ACTION_INSPECT` recording release time and entry index for an ordinary click, and returns
  `ACTION_PICK` (resetting click memory to `-1/-1` so a third click starts a fresh cycle) only when the
  release-time delta `nowMs - lastClickReleaseMs` is in `0L..250L` inclusive AND
  `lastClickIndex == hitLabelIndex == selectedBefore`. `NavClickLogic.java:22,39-41,50-63`. [T]
  `NavStarMapMathUnitTest#clickDecisionSeparatesInspectPanAndDoubleClick`. Feeding the real screen's mouse
  gestures: [T] `NavigationComputerGuiClientGroupTest#mapInspectNeverDisarmsDoubleClickAndSetTargetAim`.
- **INV-NVG-17** `[T][V]` The star map's projection is exact linear algebra over a fractional-sector camera that
  is never rounded: a plotted coordinate named in any zone lattice is first mapped through its static cell
  frame into fractional galactic sectors, the camera and the pan and zoom deltas are galactic sectors
  already, and the screen's camera setters — a fresh open, the ship button and Find — all set it from a
  coordinate's fractional galactic sectors; the flat planes centre at (194, 98) and D3 at (200, 94), XY and
  YZ draw up as up, XZ draws south as down, and pan and zoom are built on one shared exact inverse so the
  point under the cursor stays under it through both. `NavMapProjection.java:69-90,100-113,120-127,136-146,149-161,163-174`;
  `GuiNavigationComputer.java:188-190,481-483,577-579`. [T]
  `NavStarMapMathUnitTest#projectionGoldenCentresAndCursorAnchoredZoom`,
  `NavStarMapMathUnitTest#projectionPlotsZonedPinsThroughTheirStaticCellFrame`.
- **INV-NVG-18** `[T][V]` Pins whose projected points fall within six pixels of a cluster's anchor merge into it,
  and a release hits an inside-plot anchor within eight; a primary star (or rogue planet) joining later takes
  the cluster's label and anchor; every entry is in exactly one cluster, and a cluster whose anchor left the
  plot is not drawn, placed or hit but still exists, so a pan back needs no re-clustering. A companion named
  in its star's zone lattice plots through that frame a few pixels from the star and merges under the star's
  label. `NavMapClusters.java:67-112,119-138,144-148`. [T]
  `NavStarMapMathUnitTest#clustersMergeAtSixPixelsAndNameByPrimaryStar`,
  `NavStarMapMathUnitTest#projectionPlotsZonedPinsThroughTheirStaticCellFrame`.
- **INV-NVG-19** `[T][V]` A map label takes the first of its eight candidate offsets that lies inside the safe
  rect, overlaps no placed or declared rectangle, and keeps three pixels clear of every pin; a job with no
  such candidate is culled — its pin stays drawn and hit-testable — and placement never mutates what it is
  given. `NavLabelPlacement.java:29-32,128-183`. [T]
  `NavStarMapMathUnitTest#labelPlacementSkipsUnsafeAndOccupiedCandidates`.
- **INV-NVG-20** `[T][V]` Name search matches recorded names case-folded with `Locale.ROOT` whatever the
  machine's locale, trims the query's edges and preserves its interior, and matches nothing for a blank
  query; the find cycle wraps, resets on a changed query or match set, and a no-match carries
  `selectedIndex` -1 so it can never pose as match zero. `NavSearch.java:27-40,50-89`. [T]
  `NavStarMapMathUnitTest#searchMatchesTrimmedQueriesAndCyclesMatches`.
- **INV-NVG-21** `[T][V]` A panel line that already fits its pixel width is unchanged; one that does not is cut
  by whole code points — a surrogate pair is never split — and marked with an ellipsis; a box too narrow for
  the marker alone carries the empty string. `NavTextFit.java:17,30-54`. [T]
  `NavStarMapMathUnitTest#textFitCutsWholeCodePointsAndMarksTheCut`.
- **INV-NVG-22** `[T][V]` The selection card's distance line switches to light-years at exactly one light-year
  of separation, so the AU form never rounds to zero; without a ship coordinate it says unknown, never zero;
  the separation is the static-frame distance through both cells' frames (`CellFrames.STATIC`), so a galactic
  ship coordinate and a zoned body entry always yield a number that counts the entry's zone width and local
  offset; the kind and tier keys cover every body kind and tier, and the numbers are formatted under
  `Locale.ROOT` by the line's law, not the machine's locale. `NavCardFormat.java:28-42,48-58,67-79`. [T]
  `NavForecastAndCardUnitTest#cardDistanceSwitchesToLightYearsAtOneLy`,
  `NavForecastAndCardUnitTest#cardDistanceMeasuresCrossLatticePairsThroughCellFrames`.
- **INV-NVG-23** `[T][V]` A console's periodic server work fires at a phase fixed by its block position —
  `floorMod(31x + 17y + 13z, period)`, always inside `[0, period)` — so neighbouring consoles do not fire on
  the same tick of a cycle and a console's rhythm survives a restart unchanged. `NavPhase.java:24-26`. [T]
  `NavForecastAndCardUnitTest#phaseSmearKeepsNeighbouringConsolesOffTheSameTick`.
- **INV-NVG-24** `[T][V]` `btn_system` (`tag 21`) sets `ScaleMode.SYSTEM` and keeps `systemPxPerAu`; when
  the map's `plane` is `D3` it also switches `plane` to `XZ` so AU scale sits on an orthographic plane,
  while an already flat plane (`XZ`, `XY` or `YZ`) is kept unchanged, and it marks `btn_system` `SELECTED`
  (`btn_chart` not `SELECTED`) with the `plane` button caption matching the resulting plane. Like
  `btn_chart` (`tag 20`, which sets `ScaleMode.CHART` keeping `chartPxPerLy`), it is local-only and sends
  zero machine packets. `GuiNavigationComputer.java:474,327-329`; `NavWireMap.java:31-48`. [T]
  `NavigationComputerGuiClientGroupTest#geometryWidgetsSlotsAt1280Scale2`.

## Failure modes & edge cases

- **No universe registry / no world at seeding**: empty (blank, not broken) crystal; with `ensureSeeded`
  the `navSeeded` flag is already set, so such a crystal is never re-seeded (`ItemMemoryCrystal.java:73` before
  `:76`). A crystal first used before the registry is up stays blank for good unless filled by copy/sync/survey.
  [V]
- **Equal tick, equal tier, different content for one body**: the incoming record always wins, so
  `sync` swaps the two records instead of converging (`CrystalEntry.java:138`, `CrystalSync.java:29-31`);
  repeated syncs flip them each time. Rare (needs identical stamps). [V] reasoned from the code; not tested.
- **Aim target vanishes**: `targetResolved=false`, last coordinate kept; the jump gate refuses. [V]
- **Typed coordinate**: aimed without vetting, by design; not a body, so not followed. `TileNavigationComputer.java:663-667`. [V]
- **Body lookup at pick** uses the console's current target address as the search point; correct only
  because the pick sets the target immediately before (`:858` before `:859`). [V]

## Integration seams

- **Packet**: `PacketNavBodyInfo` S→C (C2). **Item NBT**: `navAddresses`, `navSeeded` (C1:296-297 — see
  Contradictions). **Writers of entries besides seeding**: the observatory survey (`TelescopeScan.entryFor`
  `:429-447`) through `ItemMemoryCrystal.record` (`:81`). **Readers**: console, observatory
  (`TileObservatory.java:1246`), `UniverseUpgradeCommand.java:85`.
- **Gate**: `JumpTrigger` builds a `ShipNavigation` per press/commit (`JumpTrigger.java:146,198`);
  `TileAdvancedFlightComputer.java:950` builds one too.
- **Clock**: stamps and aims read `SpaceSubsystem.spaceClock()` ([C16](../30-contracts/C16-space-clock.md)).

## Config surface

| flag | effect here | full-disable |
|---|---|---|
| `planetsMustBeDiscovered` | which bodies the starter crystal carries (all registered vs known only) | n/a |
| `ORBIT_ZONE_BLOCKS` | `tunable`, derived from `ShipEntryController.ENTRY_RING_BLOCKS` | not a flag |
| `TargetPrediction.MAX_PASSES` | `tunable` bound | not a flag |

## Test coverage

`CrystalMemoryTest` (store, merge, copy, NBT), `NavRedactionAndSyncTest` (tier, redact, sync),
`TargetPredictionTest` (aim), `NavLookupNamesItsOwnShipTest` (server; ship lookup). No test found for:
`NavBodyView`, `ShipNavigation`'s drive/transit answers, `CrystalSeeding` as a clause (only the milestone's
red-witness notes), `dim` NBT round-trip, `ensureSeeded`, the equal-tick sync case.

## Contradictions with existing docs (code wins; not edited here)

- C16 says `CrystalEntry.mergedWith` (`C16-space-clock.md:136`); the method is `mergeWith`
  (`CrystalEntry.java:124`). C16 `:157-159` says nothing but the seeding writes a crystal entry; the
  survey writes entries too (`TelescopeScan.java:429-447`).
- C1 `:296` lists the entry as coord + `name` + `kind` + `detail` + `observedTick`; the entry also writes `dim`
  (`CrystalEntry.java:37,148`).
- C15's status table (`:517,:521,:523`) cites `ShipNavigation.java:136`, `TargetPrediction.java:66` and
  `NavInfoRedaction.java:45` as static-grid / no-name-check sites; the code measures through
  `SpaceSubsystem.frames()` (`ShipNavigation.java:156,176`) and the injected `CellFrames`
  (`TargetPrediction.java:73,79`), and `NavInfoRedaction` takes the measured distance as a parameter
  (`:50-54`). ADDR-14's `next.sameCell(aim)` note (`C15:373-377`) is likewise already replaced by the
  point test (`TargetPrediction.java:84`). `C15:355-356` line cites `CrystalEntry.java:65-96` are stale.

## Open questions

- Whether `getRegisteredDimensions` (`CrystalSeeding.java:76`) can hold non-planet dimensions that
  `coordForPlanet` would still name was not established.
