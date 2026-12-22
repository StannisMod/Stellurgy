---
id: C14
covers: which sky a world draws, what it shows of the surrounding system, and when a cell's bodies are fed to it
confidence: medium (01..11 mapped; 12..17 implemented, tags below)
owner-subsystem: none — the movable-ship space subsystem; render code in client/render/planet/
see-also: [C13 (space presence — cell is ITS term), C15 (the address/frame model this doc renders)]
---

# C14 — The cell sky and the body feed, clauses CON-C14-01..20

The cell sky is a statement about the player's situation. A starfield with no sun and no moon plus a
light-blue band around the horizon, drawn over ordinary forest terrain, tells the player he can begin
a descent on a world he has already descended to. The body FEED half is "the sky belongs to the cell,
not to a ship" (`SystemBodiesProducer`) and is keyed only to a live cell's slot world. The RENDERER half
says which provider may answer with which sky.

> **There is no descent-boundary ring in the cell sky.** A camera-frame band at a constant radius,
> unconditional for any cell, cannot express a boundary and asserts one even where none exists. A
> boundary belongs to a BODY and is drawn around that body's bearing at the angle its shell subtends
> (`space/DescentShell`, C2 `PacketSystemBodiesSync`).

## Terms

Layer-1 terms (**cell**, **slot dimension**) keep their C13 meanings and are not redefined.

- **cell sky** — `BoundarySky`: a starfield and every fed body drawn as what it is — a sphere, a belt's
  ring, a station's label (CON-C14-16). "Billboard" below means that drawn body. It replaces the ENTIRE
  sky `[V]`, so nothing it omits is drawn.
- **slot world** — a world whose CLIENT-side provider is `WorldProviderSpaceSlot`.
- **sky owner** — the `WorldProvider` instance the CLIENT holds for a dimension. Forge consults
  exactly one selector, `WorldProvider.getSkyRenderer()`, so the sky owner is the only thing that
  decides what a player sees `[V]`.
- **body feed** — the `PacketSystemBodiesSync` server→client channel, a map keyed by dimension id.

## Clauses — the renderer

- **CON-C14-01 (one owner)** `[T][SYS]` A world's sky is chosen by its client-side provider and by
  nothing else. Two mechanisms feed that choice and they are NOT equivalent: a provider that
  overrides `getSkyRenderer()` answers from its own state; one that does not answers from the
  `skyRenderer` FIELD, which `setSkyRenderer` writes. `WorldProviderSpaceSlot.getSkyRenderer():30`
  overrides and never reads the field; vanilla `WorldProviderSurface` (dim 0) has only the field.
  `WorldProviderPlanet#getSkyRenderer:103` uses the base field only after its own configuration gate.
  Pinned by `SkyLabelsStartupGroupTest#overworldOverrideLeavesEveryOtherSkyWithItsProvider`, observing
  the selector's return and the instance invoked in the native sky pass. FOR: CON-C14-02.
- **CON-C14-02 (the cell sky is for cells)** `[T][BEH]` The cell sky is drawn **iff** the world is a slot
  world. Everything it draws is a claim about the player's situation — drawing it anywhere else
  states a falsehood. `BoundarySky` is constructed at exactly one site
  (`WorldProviderSpaceSlot.getSkyRenderer():32`) `[V]`, so any other world showing it means the
  world resolved to the wrong provider, not that a renderer leaked. Pinned by
  `SkyOwnershipClientGroupTest#onlySlotWorldsInvokeAndPaintTheCellSky`: actual sky dispatch across
  provider families and a starfield capture in an independently verified empty cell.
- **CON-C14-03 (a planet is never a cell)** `[T][BEH]` A world with terrain — the overworld, a Stellurgy
  planet, an asteroid — never draws the cell sky, whatever the space subsystem's state. Pinned by
  `SkyOwnershipClientGroupTest#onlySlotWorldsInvokeAndPaintTheCellSky`, before and after a slot is bound.
- **CON-C14-04 (no silent field write)** `[T][SYS]` A change to a world's sky must go through its owner
  (CON-C14-01). The world-load listener writes the base `skyRenderer` field only for the overworld;
  it leaves other providers untouched (`PlanetEventHandler#worldLoadEvent:425`). In particular, a slot
  provider ignores that field, while a planet provider uses it behind its own gate. Overriding
  `getSkyRenderer()` alone does not imply that a base-field write has no effect. Pinned by
  `SkyLabelsStartupGroupTest#overworldOverrideLeavesEveryOtherSkyWithItsProvider`, counting assignments
  during the completed listener invocation. FOR: CON-C14-02.
- **CON-C14-05 (the flag means what it says)** `[T][BEH]` `overworldSkyOverride` controls Stellurgy's
  custom skybox only in the overworld (`StellurgyConfiguration.java:1029`,
  `PlanetEventHandler#worldLoadEvent:433`). With the flag off the overworld keeps its vanilla sky.
  Other worlds retain the sky chosen by their providers, with either value of this flag. Pinned by
  `SkyLabelsStartupGroupTest#overworldOverrideLeavesEveryOtherSkyWithItsProvider`, with fresh clients
  seeded with opposite flag values and actual loads and sky passes across the provider families.
- **CON-C14-18 (hyperspace's backdrop belongs to the WORLD, not to a chair)** `[T][BEH]` One slot world is
  the transit host, and it draws the CORRIDOR in place of everything CON-C14-02 draws — a cell's sky
  would be a false statement there (no cell is loaded, so no body is ever synced, and a starfield alone
  says "parked" to a ship that is in a jump). The branch is taken on the client's OWN dimension,
  compared against the hyperspace dim id the server names in `PacketSlotDimSync` (C2), so it holds for
  every occupant of that world in every posture. `BoundarySky.render` →
  `HyperspaceWorld.isHyperspace(World)`. Pinned by
  `SkyOwnershipClientGroupTest#theCorridorBelongsToTheReplicatedWorldEvenWhileCrouching`, comparing
  the separately read server id with the client's selected sky, submitted rings and native pixels.
  It samples an ordinary empty cell, then hyperspace standing, crouching and riding a vanilla boat;
  hyperspace submits no ordinary cell backdrop. This is a sky-selection test, not a ship/deck or
  jump-entry test.
  The branch must not read the jump phase published on the SEAT entity: that answers 0 for anybody
  riding nothing, so a crew member who stood up mid-flight would get an empty, motionless sky and
  read his own jump as having stopped. Server world membership, replicated by `PacketSlotDimSync`,
  is the posture-blind input to this branch (`HyperspaceWorld.java:159-164`).

## Clauses — the feed

These state, as numbered clauses, the rules implemented in `SystemBodiesProducer`, so a later change
cannot quietly drop them.

- **CON-C14-06 (cell-keyed, not ship-keyed)** `[T][SYS]` The feed is built from the cell→slot bindings
  (`SpaceManager.loadedCells`), never from a ship's lifecycle state
  (`SystemBodiesProducer.java, 87-92`; pinned by `SystemBodiesFeedFollowsTheCellTest`).
  Everyone in a live cell sees that cell's surroundings: a pilot mid-jump, a passenger, a crew
  member who walked off the hull, someone a departing ship left behind. Pinned by `SystemBodiesFeedFollowsTheCellTest#aLiveCellWithNoShipInItIsStillToldWhatIsAroundIt`, `SystemBodiesFeedFollowsTheCellTest#aLiveCellWhoseOnlyShipIsMidJumpIsStillToldWhatIsAroundIt`, `SystemBodiesProducerTest#aLiveCellWhoseOnlyShipIsMidJumpStillShowsItsBodies`. FOR: CON-C14-14.
- **CON-C14-07 (only cells are keyed)** `[T][SYS]` A dimension that is not a live cell is keyed by
  nothing. A cell bound to no slot keys nothing, because there is no world whose sky it would be
  (`SystemBodiesProducer.java`). Pinned by `SystemBodiesProducerTest#aShipWhoseCellIsInNoSlotContributesNothing`, `SystemBodiesProducerTest#anUnboundOrMalformedBindingIsNeverKeyed`. FOR: CON-C14-14.
- **CON-C14-08 (an empty cell is keyed empty)** `[T][SYS]` A live cell holding no body still gets a
  present-but-empty entry, so the client clears stale bodies and draws bare sky
  (`SystemBodiesProducer.java, 108`). "Present and empty" and "absent" are different states
  and must not be collapsed. Pinned by
  `SystemBodiesProducerTest#aLiveCellThatHoldsNothingIsKeyedPresentAndEmpty`. FOR: CON-C14-13.
- **CON-C14-09 (direction, not position)** `[T][SYS]` A body's `localX/Y/Z` is the **observer→body**
  vector, sector-aware (`SystemBodiesProducer.java`). A body's own in-cell offset is not that
  vector: a planet sits at its own cell centre, so sending the offset yields a zero vector and
  `BoundarySky.drawBody` bails at `|dir| < 1e-6` (`BoundarySky.java`) — the descend target
  renders nothing. (A ship block's `BlockPos` is subspace and entities are world-frame: the vector is
  computed in the universe frame, never from either.) Pinned by `SystemBodiesProducerTest#aBodyAtTheCellCentreIsCarriedAsTheDirectionFromTheShipThatIsThere`, `SystemBodiesProducerTest#crossCellBodyDirectionIncludesTheSectorTerm`. FOR: CON-C14-14.
- **CON-C14-10 (one observer per cell)** `[T][SYS]` The observer point is a ship the ship registry places
  in the cell, preferring `SETTLED`, else the cell centre (`SystemBodiesProducer.java`). It is
  one direction set per dimension — the sky is camera-centred, so every viewer in the cell shares it.
  Pinned by `SystemBodiesProducerTest#eachCellIsSeenFromOneObserverPreferringItsSettledShip`. FOR: CON-C14-14.
- **CON-C14-11 (the highlight means "you can land here", not "a world already exists")** `[V][BEH]`
  The feed's `descendTarget` flag is `body.kind().canDescend()` — a render HINT about the KIND of
  body — and not `isDescendTarget()`, which additionally requires a realized dimension
  (`SystemBodiesProducer.java`, the `RenderBody` construction). A procedural planet has no dimension
  until a descent mints one, so keying the highlight on the dimension would hide the descent boundary
  of every world nobody had visited yet — exactly the set a pilot is out there looking for. Logic that
  genuinely needs a world — the jump resolver, the arrival — still asks `isDescendTarget()`.
  The highlight half is pinned by `UnvisitedWorldSkyGroupTest#aLandableWorldNobodyHasVisitedIsHighlightedInItsSky`
  (an unrealized landable body in a live cell's feed, read off the production packet); the last sentence —
  what the jump resolver and the arrival ask — has no test.

## Clauses — what a cell CONTAINS

Both clauses below are OWNED BY C15 (ADDR-1 "a name, not a place" and ADDR-13 "the geometry the
player feels stays live"); the anchors are permanent.

- **CON-C14-12 (a body's cell is durable)** `[T][SYS]` A body owns ONE cell; orbital motion moves it
  WITHIN its cell and never BETWEEN cells. See C15 ADDR-1. Scale, for why this is not a corner case:
  a cell is 32 000 000 blocks (`GalacticCoord.CELL`) and one AU is about 6·10⁸ chart blocks
  (`AstronomicalBodyHelper.BLOCKS_PER_AU`), so a body crosses a cell boundary within a few percent of an
  orbit `[V]`;
  an address derived from the LIVE ephemeris (`positionOf(planet, NOW)` →
  `DimensionProperties.getPlanetPosition()` → `positionFor(this.orbitTheta)`, with `orbitTheta`
  rewritten every tick by `updateOrbit():1147-1150`) would make `bodiesAt` (which filters
  `b.address().sameCell(cell)`, `UniverseRegistry.java`) drop a body out of the cell it was in.
  Pinned by `SystemContentTest#aBodysCellIsTheSameCellHalfAnOrbitLater`. FOR: ADDR-11.
- **CON-C14-13 (what the sky shows is what the cell holds)** `[T][BEH]` A viewer parked in a cell sees a
  body appear or disappear only when something really changed about that body — never because time
  passed while he sat still. This is the player-facing form of CON-C14-12 and C15 ADDR-13. Pinned by
  `SkyLabelsStartupGroupTest#aParkedViewerKeepsTheBodiesWhileTheirOrbitsAdvance`: a native viewer
  remains in one cell while the owned server advances the actual orbit across a galactic cell face;
  the submitted identities before and after remain the authored star and both planets. The frame
  reader independently confirms physical motion, and each completed frame follows a fresh packet
  fence, including an empty update.

## Clauses — what the sky SHOWS (maintainer-ratified 2026-08-01)

These are the render half of C15's model: C15 supplies durable names and moving frames, and these say
what the player is shown of them. A sky's content is the SYSTEM's bodies (CON-C14-14), not only the
cell's own occupants as CON-C14-08/09 describe the empty and vector cases; CON-C14-15 is the live form
of CON-C14-09's vector.

- **CON-C14-14 (the sky shows the SYSTEM, not the cell)** `[T][BEH]`
  Built by `UniverseRegistry.skyBodiesAt` + `SystemBodiesProducer.currentByDim`; pinned by
  `UniverseRegistryTest.theSkyFeedUnionsTheSystemWithTheObserversOwnCell` (whose control is that the
  system read ALONE drops the station) and `...interstellarVoidIsFedNothing`. The feed for a
  live cell is `systemBodiesAt(cell)` **unioned with** `bodiesAt(cell)` — the system's bodies, plus
  whatever is keyed at the observer's own cell. This holds for a **body cell and a void cell
  alike**: standing in interplanetary void you still see your star and your system's planets.
  **Interstellar void — a cell no anchor attributes — yields the union's empty case and is fed
  present-and-empty** (CON-C14-08 keeps its meaning there, and that emptiness is the point: the
  space between stars is black).
  *The union is not decoration.* `systemBodiesAt` (`UniverseRegistry.java`) `[V]` returns
  empty for an unattributed cell and aggregates POIs of BODY cells only — its own javadoc says a
  void cell's own POIs are readable via `bodiesAt`/`poisAt` (`:344-353`) `[V]` — so a straight
  swap would erase an orbital station standing in the observer's own void cell. Pinned by `UniverseRegistryTest#theSkyFeedUnionsTheSystemWithTheObserversOwnCell`, `UniverseRegistryTest#interstellarVoidIsFedNothing`.
- **CON-C14-15 (direction AND distance, evaluated live)** `[T][SYS]` The vector is
  `body.absoluteAt(tick)` minus `frames.absoluteOf(observer, tick)`; pinned by
  `SystemBodiesProducerTest.aBodyInAMovingCellIsFedFromWhereItIsNotFromWhereItsNameSays` and
  `...aBodyInTheObserversOwnMovingCellDoesNotDriftAwayFromHim`. Each fed body
  carries the observer→body vector computed through BOTH frames' origins at the broadcast tick
  (C15 ADDR-9), so its magnitude is the true distance at that moment. The wire needs no change: the
  payload is three `long`s per body (`PacketSystemBodiesSync`, C2) `[V]`.
  CON-C14-09's vector is therefore never computed over the static grid. Pinned by `SystemBodiesProducerTest#aBodyInAMovingCellIsFedFromWhereItIsNotFromWhereItsNameSays`, `SystemBodiesProducerTest#aBodyInTheObserversOwnMovingCellDoesNotDriftAwayFromHim`. FOR: CON-C14-14.
- **CON-C14-16 (a world is a sphere at the angle it truly subtends)** `[V][BEH]` A body with a radius
  is drawn as a SPHERE whose silhouette subtends `asin(r / d)` — the true angle, with no ceiling below
  the truth: a world a ship orbits fills half its sky, because it does. The one departure is a FLOOR of
  `ApparentSize.MARKER_DIAMETER_PIXELS` (2) screen pixels, computed each frame from the player's vertical
  field of view over the frame's height, so a real body too far to resolve is still a visible marker
  while anything a few pixels wide — the Sun seen from Earth is about ten — is drawn at its truth;
  and the representation stops at 89°, where the sphere degenerates — a ship never gets there, the
  descent fires at the shell. No body is drawn as a flat quad: a BELT is drawn as its ring round the
  star it rings (the feed's `parentIndex` names that star), a STATION as its label alone, and a sphere
  that arrived WITHOUT its radius as its label alone plus a client log line — never as a marker that
  would pass for a distant world (`ApparentSize#halfAngleFor` refuses a non-positive radius). The rule
  lives in `client/render/planet/ApparentSize`, a pure GL-free function; `BoundarySky.drawBody` draws
  the camera-facing hemisphere with the body's picture projected onto it, and a STAR also carries short
  rays in its own colour, alternately long and short and at least six pixels long, which is what tells it
  from a planet at any size. Pinned by `ApparentSizeTest#theSunSeenFromEarthIsADiscAtItsTrueAngleNotAMarker`,
  `ApparentSizeTest#aBodyNearEnoughToShowItsSizeIsDrawnAtItsTrueAngle`,
  `ApparentSizeTest#aBodyTooFarToSeeIsStillDrawnAtTheFloor` and, in PIXELS off the real client, by
  `BoundarySkyRendersInSlotCellTest`'s size leg, which compares two bodies of the SAME kind.
- **CON-C14-17 (a body says what it is and how far)** `[V][BEH]` `BoundarySky` writes
  the name + `ApparentSize.formatDistance` under each billboard, gated on
  `client/render/planet/SkyLabels` = the `skyBodyLabels` CONFIG flag AND the navigation computer's
  own toggle (default ON, persisted, applied client-side off the console's existing state sync - so
  no separate channel is needed).
  `SkyLabelsStartupGroupTest#labelsRespectBothStartupConfigurationsTheConsoleAndItsSavedChoice`
  observes the actual submitted text and completed sky frames under both
  startup flag values. Its console presses enter the native GUI, and its sync links compare the
  owner's choice with the encoded tile packet and the flag that actually reached the client.
  Native chunk save/reload and a console-free new client world distinguish persistence from the
  world-local default. `BoundarySkyRendersInSlotCellTest` also checks the default label count beside
  the actual bodies in its framebuffer fixture.
  `ApparentSizeTest` checks printed ranges against their physical lengths by independently interpreting
  the SI unit, within that unit's rounding interval; the expected value does not call the formatter.
  The sky labels a body at its centre with its NAME and its DISTANCE. The label is a toggle on the
  navigation computer, **default ON** — it is a diagnostic first (it is how a human confirms
  CON-C14-15/16 without a probe) and a player affordance second. The toggle must remove the label
  entirely, not merely dim it.
  *Ruling (2026-08-01), with its cost stated:* the feed and the client store are per-DIMENSION
  (`ServerView.skyBodies`, keyed by slot dim; the client's view of the server replaces it whole on
  every broadcast — `ServerView.java`) `[V]` while the toggle is per-SHIP; the label is a
  CLIENT-side render decision defaulted ON, and the navigation computer's toggle sets it for the
  players aboard that ship. The cost is that the render decision is per-CLIENT while the console is
  per-SHIP - so in a cell holding two ships the last console to sync wins for everyone in that
  world, and CON-C14-06's audience (a passenger, a crew member on the hull, a tier-1 craft, none of
  which owns a navigation computer) has only the default. A per-player channel is a bigger change
  than the affordance is worth.
  The toggle is held by the CLIENT WORLD the console synced into (`WorldRuntime` part,
  `SkyLabels.enabled(World)` / `setConsoleEnabled(World, boolean)`) `[V]`, so it ends with that
  world — a disconnect, a dimension change or a new server starts from the default.
- **CON-C14-19 (the sky shows the CLOUDS around the cell, as directions and nothing else)** `[T][BEH]`
  A star cluster is invisible from outside it — it is
  identifiable only by counting stars — so the nebula wrapping it is the one landmark the universe
  layer has, and a cell's sky draws the ones within reach.
  What crosses the wire is a **unit direction, a half-angle, an appearance and a thickness**, and
  never a position (C2). That asymmetry against the bodies beside it is the clause: a body is a
  destination and needs a range; a cloud has no cell name by design (attribution reads names, not
  matter), has no parallax across a cell — a cloud is hundreds of light years off, a cell is
  under a millionth of one across (`GalacticCoord.CELL` chart blocks) — and is deliberately not a place anything can be flown to. Sending a
  position for one would invent the address the universe layer refuses to give it.
  Consequences that follow and are therefore contract, not appearance:
  - The bearing is computed from the **CELL**, not from a ship inside it (unlike CON-C14-15's
    bodies), because at cloud range the two are the same answer.
  - A cell with no cloud gets a **present-and-EMPTY** list, exactly as CON-C14-08 requires of the
    bodies: the packet explicitly describes that occupied cell's empty sky instead of omitting it.
  - A **DARK** cloud draws AFTER the starfield and the other two before it — a molecular cloud is
    visible because it blots out what is behind it, so drawn behind the stars one of the three
    appearances would silently render as nothing.
  - The feed **drops clouds too small to be a landmark and caps what is left, largest first**; the
    probe reports `seated` beside `drawn` so a working filter cannot be misread as a missing cloud.
  `SkyNebulaeProducerTest` exercises the geometric laws, sub-float-quantum LOD boundary, cell-local
  invariance and largest-first selection. `PacketSystemBodiesSyncTest` checks the declared wire shape
  with an independent reader as well as the native decoder, including a present-empty entry and the
  absence of a cloud address. Its darkness classification law requires no rendered world.
  `BoundarySkyRendersInSlotCellTest#aPilotNearACloudSeesIt` compares the native occupied-cell producer
  with the decoded packet, then the packet with the actual renderer input and emitted clouds. It also
  transfers the same client to an occupied cloud-free cell and checks the actual server packet's
  present-empty cloud entry beside the completed empty frame. A different cell key avoids treating a
  generator swap as invalidation of the populated cell's legitimate cached sky. The
  group's `BoundarySkyRendersInSlotCellTest#cloudAppearancesStraddleStarsAndEmptyUpdatesClearTheBackdrop`
  records every appearance's native classification and its emitted
  position around the starfield, then a populated/empty/populated sequence. That fixture owns a separate
  real replicated-data component; it does not claim server delivery. The live-cloud scenario owns that
  connection. Pixel appearance and text readability still require visual acceptance.

## The invariant the sky must keep

- **CON-C14-20** — retired. It stated the reason behind CON-C14-02/03 and observes nothing of its own;
  the reason stands: every element the cell sky draws is an assertion the player is entitled to act on: a highlighted billboard says "this is the body you
  will descend into", a boundary drawn around it says "this is where you cross". A world that draws
  them while they are not true is not a cosmetic defect — it is the sky lying about where the player
  is. This is why CON-C14-02/03 are contract clauses and not render-appearance preferences, and why
  they belong in a client e2e rather than in a playtest.

  The clause is satisfiable by construction only for elements that are per-body and therefore
  falsifiable: a billboard exists iff a body was fed, a boundary is drawn iff that body is a descend
  target. A clause whose example is a decoration (a camera-fixed band) cannot be enforced, and reads
  as coverage anyway.
- **CON-C14-21 (a nearer body is drawn over a farther one)** `[V][BEH]` The cell sky has no depth, so
  the billboards are drawn farthest first by their distance from the ship (`BoundarySky.render`): a body
  that overlaps another on the screen covers it exactly when it is nearer. In the feed's own order a
  moon behind its planet was painted over it. Unpinned: the order is visible only on screen, and no
  client record carries it.
- **CON-C14-22 (every body is drawn as what it is)** `[V][BEH]` The server chooses each fed body's
  picture and tint (`space/BodyAppearance#of`, carried as `RenderBody.texture` / `tint`), because it alone
  knows every body: a star is the sun picture in its own colour (`StellarBody#getColor`), a black hole its
  own picture; a realized world its properties' icon (`DimensionProperties#getPlanetIcon`); a belt the
  asteroid picture; and a world nobody has landed on the icon of the profile a descent would materialize
  (`UniverseRegistry#profileOf`), by the same rule (`PlanetIcons#forClimate`), so it looks in the sky as it
  will once somebody has. A body its system cannot place is drawn with the unknown-world picture and the
  server log says which. The client draws what it is sent; it no longer looks a picture up through a
  dimension, which found none for a star or an unvisited world and drew a bare quad for almost every body.
  Unpinned: no test reads the pictures the feed carries.

## Open — do not read as settled

- **A cell sky over a planet was reported once and has not been reproduced.** The SERVER-side world was
  the honest overworld and the feed was not keyed to it (both measured). Not established: which dimension
  the report was taken in, and what the CLIENT's provider for it was at that moment — the probe reads the
  server world, so it cannot answer either.
- **CON-C14-14..17 are implemented and pinned at unit AND e2e level**, except
  the label's toggle-off leg (above). `ParkedShipKeepsItsBodiesTest` is the server e2e for the
  feed's content surviving a long dwell, and it carries a control that REMOVES the recorded name -
  without which the whole test stayed green against a derivation re-pointed at the live
  clock. `BoundarySkyRendersInSlotCellTest` carries the size and label legs on the real client.
- **A trap for every client-facing config flag:** a `StellurgyConfiguration` field
  without `@ConfigProperty` is not copied by the config-sync copy constructor, so it reverts to its
  Java default for as long as the player is connected to a server. `skyBodyLabels` defaults ON and
  carries the annotation for exactly this reason.
- **The broadcast is per-player.** Sending every live cell's sky to everyone once a second would
  multiply under CON-C14-14, where an entry is a whole system. A player can only see one
  sky, so `SystemBodiesProducer.broadcastTo` sends him only the dimension he is in - and a
  present-and-EMPTY entry when he is in a slot world with no bodies, because CON-C14-08's distinction
  between "empty" and "absent" is what clears a stale sky.
- **The visibility horizon is the SYSTEM, and that is a ruling, not a tunable.** A radius in blocks
  was considered and rejected: it has no defensible value (small ⇒ the sky is empty, large ⇒ a
  neighbouring system leaks in), whereas the neighbourhood bound already bounds a system. What
  remains tunable is only how apparent size maps to distance (CON-C14-16).
