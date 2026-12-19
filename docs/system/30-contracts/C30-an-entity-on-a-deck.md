---
id: C30
covers: what holding an entity on a craft's deck means for EVERY entity, not only the crew — who may be held, that every displacement of a held body is collided once in its mode's frame, that its own kinematics act on the deck's axes, that writes and impulses are adopted, how a foreign push is framed, that one mechanism moves a body per tick, that its seat follows the craft, in which frame its environment is read, and that no relative motion takes it into a world block
confidence: DESIGN-STAGE — ENT-3/4/5/10 pinned; ENT-6, ENT-8 pinned; ENT-1 admission by state pinned, its field region violated, listed below; ENT-9 environment consumers built, targeted pins listed below
owner-subsystem: integration-vs — the deck frame is `integration/vs/DeckFrameTick`, its admission predicates and seeds `integration/vs/DeckBoarding`
see-also: [C8 (crew at any attitude — the LIVING-body clauses this generalises; CREW-C17 the field), C23 (deck motion across the wire), C31 (the hold lifecycle), C11 (physics substrate port), C19 (reference frames)]
---

# C30 — An entity on a deck, clauses ENT-1..ENT-9

C8 says what a LIVING body aboard experiences; this contract says what the DECK does to any entity it
holds, and who may displace one. **The code is a snapshot; this document is the authority**
(methodology §7b).

## Terms

- **craft S**, **subspace**, **deck** — as C8.
- **HELD(e, S)** — S owns e's movement: this tick e's movement is resolved in S's frame and nowhere
  else. It has ONE mode, **ABOARD** — the deck frame (`DeckFrameTick`) runs e's own unmodified update
  in subspace. A body on S's outer, world-facing surface is NOT held: it is the substrate's (ENT-7, C8
  CREW-C11).
- **Own movement** — the entity moving itself: `MoverType.SELF`, and `PLAYER` (the server replaying
  what the player's own client already resolved).
- **Foreign push** — the world displacing the entity with a direction: `PISTON`, `SHULKER`,
  `SHULKER_BOX`.
- **Result write** — a position with no direction: `setPosition` and every teleport.
- **Impulse** — a velocity written into the entity: knockback, explosion, `addVelocity`.
- **Carry / held carry** — as C23 and the subspace/world-frame rule (a ship block's `BlockPos` is
  SUBSPACE, entities are WORLD-frame, an aboard body's own math is SHIP-frame).
- **The substrate (M4)** — the physics mod's own world-frame collision and entity drag, which moves
  every entity no deck holds.

## Clauses

- **ENT-1 (population) — who may be held is decided by STATE, never by CLASS.** Any `Entity` may be
  HELD; C8 CREW-C4's excluded states exclude for every class they apply to. Its SPATIAL half is C8
  CREW-C17: a body may be held only while its FEET are in S's artificial-gravity field (interim: the
  field is always on and is a coarse SDF of the hull, R = 2 blocks). The deck's hold IS the craft's
  artificial gravity (lore ruling 2026-09-30), so a gravity switch, when it exists, ends HELD for every
  body on that craft. Projectiles are in (ruled 2026-10-29): they never call `move` and advance by their
  own raytrace (`EntityArrow:297`, `EntityThrowable:269`, `EntityFireball:107`), and run in S's frame that
  raytrace meets S's blocks and the bodies S holds; their interaction ACROSS the hull is out of this
  contract (below). Two bodies are not S's to hold: one a mechanism of the mod's or the substrate's own
  moves (a rocket, a hovercraft, an elevator capsule, a seat's mount, a laser node, an abducted item, the
  planet selector's bodies, the substrate's mountables) — two movers would fight over it; and, on a client,
  one the client INTERPOLATES, which the server alone holds. A vehicle controlled by this client's
  own rider executes local physics (`canPassengerSteer`) and is eligible, as are the client's own
  player, items, XP orbs, falling blocks and primed TNT `[V]` (`DeckFrameTick#admissible`,
  `#movedByItsOwnMechanism`, `#placedByTheClient`).
  **Which states end HELD — ruled 2026-10-17 (R4), for every class.** Only a state that hands the body
  to ANOTHER owner ends it: riding (its vehicle places it; a ridden MOUNT stays held, ENT-8), elytra flight, creative flight outside
  a claim (C8 CREW-C4). A MEDIUM aboard is the craft's: S's own water, lava and ladders act on the body
  in S's frame through its own update, and it stays held; the world's medium acts on a held body only
  where S does not ENCLOSE it (ENT-9's boundary). Levitation and no-gravity stay held too — they run in
  S's frame, so the body keeps the deck's orientation and view even on a craft with no gravity.
  `[T]` As built: the excluded states are riding, elytra and creative flight outside a claim
  (`DeckBoarding.excludedStateOf`); the world's medium is world water or lava in the body's box at its
  WORLD position where S does not cover the body — no sky over the middle of its height at its subspace
  point (`DeckBoarding.worldMediumReaches`, `DeckFrameTick.craftCovers`, the one cover predicate acid rain
  uses too). A held body it reaches is let go (`worldMedium`), and no deck it reaches takes it. A world
  ladder is not a medium for a held body: its own update runs in subspace, where the ladder is not.

- **ENT-2 (one resolution per mode) — while HELD, every displacement that carries a direction, own
  movement or foreign push, is resolved by the one collision of the body's MODE, in S's frame.**
  ABOARD: vanilla `move` run in subspace against S's axis-aligned blocks. No displacement of a HELD
  entity is ever applied without collision. **World collision (C8 CREW-C17's amendment, folded in)**:
  the displacement is also resolved against the WORLD's collision boxes wherever the body's own swept
  world box meets them, asked per body; seen from S a world block is an oriented box, so this is a
  swept SAT of a box against oriented boxes. That a body never ends up inside a world block by either
  its own movement or the craft's is ENT-10.

- **ENT-3 (kinematics on deck axes) — while HELD ABOARD, the entity's own kinematics — gravity, drag,
  input basis — act along S's axes with the magnitudes vanilla gives THAT CLASS** (an item falls toward
  the deck at 0.04, a living body at 0.08). Deck gravity is the craft's, never the dimension's.
  Generalises CREW-C5/C6. A body on the outer hull is not held and keeps world kinematics (C8
  CREW-C11).

- **ENT-4 (results are adopted) — a result write sets the position; the deck re-derives its frame from
  it and never compares it against a held copy.** A position mapped in from the world is lifted out of
  any block it overlaps by no more than the deck's own motion at that point over one tick — its DECLARED
  velocity there on the deck's axes (`DeckFrameTick.deckMotionSinceTheWriter:1411`) plus the transform's
  own error (8 ulps of the largest coordinate, `DeckFrameTick.MAPPING_NOISE_ULPS`) plus the worst
  precision a surface writer has been measured to leave (`DeckFrameTick.SEATING_EMBED_TOLERANCE:1349`,
  1e-4 blocks - the mount seating's capture point measured 3.66e-5..4.03e-5 below the floor top across
  seven seatings; vanilla's collision rest cannot fire from below the top at any depth, so an unlifted
  seating embed is a one-way sink): every writer on the
  surface — vanilla's collision rest, the substrate's drag, the deck's own mapOut — writes at tick
  granularity through the pose as it stood, and the read goes through the pose as it stands now, so
  what the arrival carries is the deck's motion between the two poses; a deeper overlap is the writer's.
  A result write that set the
  VELOCITY as well — a teleport zeroes it — is adopted for the velocity too: the body's motion relative to
  the craft is re-measured against what the craft DECLARES (C23 DECKSYNC-6), as a body arriving from the
  world is, never read as `written − shown carry` (ENT-5's addition is for an impulse, which leaves the
  position to the update). Pinned on the client by
  `VSDeckCaptureAndDismountTest#aHeldPlayerTeleportedWhileHisClientRetiresAPoseErrorLandsOnTheDeckInsteadOfRisingOffIt`.

- **ENT-5 (impulses survive) — an impulse is a world-frame vector and the held-carry subtraction
  preserves it exactly.** Velocity is held in the deck's frame between updates, and what the world adds
  is the difference from the motion the deck itself wrote — added, never arbitrated.

- **ENT-6 (a foreign push is expressed in the PUSHER's frame) [T][BEH]** — ruled 2026-09-29. A pusher that is
  part of or HELD by craft S pushes along S's deck coordinates; a pusher in the world pushes a
  world-frame displacement, projected into S's frame and collided there, so the deck stops it; a pusher
  on another craft T is mapped from T's frame into S's. Either way the result goes through ENT-2's one
  collision. `MoverType` names the KIND of pusher, never where it stands, so the frame is recovered
  where the pusher FINDS the body: **an entity query asked in S's frame answers with S's held bodies in
  S's frame** (ruled 2026-10-27) — each at its deck point for as long as the asker computes, answered
  where its box there meets the query's — so every pusher aboard, and every other asker aboard (a
  body's collision with its neighbour, a lid, a hopper), measures the body in its own frame, and its
  `move` runs in the deck frame against S's blocks. `[V]` `DeckFrameTick#answerInDeckFrame` at the
  return of `World.getEntitiesInAABBexcluding` / `getEntitiesWithinAABB` (the substrate answers such a
  query with the world's bodies at their WORLD positions, `valkyrienskies/…/MixinWorld`), woven by
  `MixinWorldDeckFrameQueries` — `@Inject` HEAD and RETURN on both methods at `priority = 2100`, above
  the substrate's replaced body (2018), so the HEAD takes the box the caller ASKED before the substrate
  reassigns it to the translated world box and the RETURN splices the craft's held bodies into the
  answer at their deck points
  (`src/main/java/dev/stannismod/stellurgy/mixin/MixinWorldDeckFrameQueries.java:31-57`); the bodies go
  back to the world, cut at its blocks (ENT-10) and mapped out, at every point after which world-side
  code may read them (`DeckFrameTick#returnToWorld`: after each entity's and each ticking tile's update,
  before the entity loop, before any query in the world, before a held body's own update, and before
  `followShipPoses` at the tick's end). A pusher in the world reaches the held body at its world point
  and its `move` is replayed in S's frame (`DeckFrameTick#moveHeld`, every mover type), its result taken
  as the body's deck point (`#pushHeld`). A piston's push is replayed without vanilla's per-axis piston
  budget (0.51 an axis a tick across pistons): vanilla moves a piston push along its first non-zero
  axis only, and a world push in S's frame has two. A push, aboard or from the world, moves where the
  body's last update left it in the world by the push alone, so the next update's carry (ENT-10) is the
  craft's and not the push. **A pusher on another craft T** is the exception: T's query is answered with
  S's held bodies where the world has them, as the substrate answers it, and the two frames are not
  reconciled. REGIONS: `pusher aboard`, `pusher in the world`. Pinned:
  `VSLivingBodyOnADeckTest#aPistonOnARolledDeckPushesAStandItHoldsAlongTheDeck`,
  `VSLivingBodyOnADeckTest#aShulkerBoxOnARolledDeckLiftsAStandItHoldsOnItsLidAlongTheDeck`,
  `VSLivingBodyOnADeckTest#aPistonInTheWorldPushesAStandADeckHoldsAlongTheDeck`.

- **ENT-7 (no split) — an entity is moved by exactly one mechanism per tick.** An entity no deck holds
  is the substrate's until it is admitted; nothing is resolved by the deck AND by the substrate in the
  same tick. Selection among overlapping field hosts follows C31 HOLD-1. The same exclusion is woven
  for a body a WORLD field frames: the substrate's own entity-move injection
  (`EntityMoveInjectionMethods.handleMove`) is cancelled at its head for the duration of the frame's
  move resolution (`MixinBodyFrameSubstrateMove`, the generalised frame's counterpart of the deck's
  claim on `Entity.move`) `[V]`
  `src/main/java/dev/stannismod/stellurgy/mixin/MixinBodyFrameSubstrateMove.java:13-17`.
  **A rider is placed by his vehicle alone**: the substrate's carry of a body that touched a
  hull never moves the rider of a seat bound to a craft. **One gravity resolution per body** (ruled
  2026-10-06 as "one source", widened 2026-10-19): every gravity source — the craft's own device, an area
  gravity block on the craft or in the world — is a FIELD in one resolution; the body feels their
  coverage-weighted resultant (`C25` HYPER-33), applied by the frame that holds it, and no source writes its
  motion besides. **The outer hull is the substrate's**: a body
  standing on S's world-facing surface is no deck's; the substrate collides it with S
  (`EntityCollisionInjector`), and it stands on a face within ~40.4° of level and slides off a steeper
  one (`VSMath.STANDING_TOLERANCE = 0.42`, the substrate's own limit).

- **ENT-8 (the seat is current, for every held entity) — every HELD entity is re-imaged through S's
  current pose at the end of each tick**, `[T]` so it stands where its deck is and not where the deck was a
  tick ago (CREW-C15 for every class). This includes an entity that another RIDES: a HELD mount is
  re-imaged like any held body, and vanilla's rider glue positions its rider. A SEAT bound to S is held
  by no deck and is current all the same: after S's pose advances it is re-glued to its seat block through
  that pose, and its riders are placed on it again. `[V]` A ridden body is admitted like any other
  (`DeckFrameTick#admissible`; the rider stays excluded, C8 CREW-C4's riding state), and after the
  end-of-tick re-image its riders are placed on it again by vanilla's glue (`Entity#updatePassenger`,
  through `DeckFrameTick#placeRiders`), so a rider is never a tick behind its mount. REGIONS: `held body`,
  `bound seat`, `held mount`. Pinned by `VSItemOnADeckTest#anItemLyingOnADeckStaysOnItWhileTheCraftRollsOver`,
  `VSLivingBodyOnADeckTest#anArmorStandOnADeckStaysOnItWhileTheCraftRollsOver` (held body),
  `VSRiderKeepsHisMountAtCruiseTest#aSeatedPilotIsShownOnHisSeatOnEveryTickOfAFlight` (bound seat, client
  and server), `VSLivingBodyOnADeckTest#aCowAStandRidesStaysOnADeckRolledTo60DegreesAndTheStandOnIt` and
  `VSLivingBodyOnADeckTest#aStandRidingACowADeckHoldsIsOnTheCowWhereItStandsWhileTheCraftRolls`,
  `VSRiderKeepsHisMountAtCruiseTest#aPlayerRidingAPigADeckHoldsRidesItOnTheDeckWhileTheDeckRolls` (held
  mount). Initial local steering is measured below; continuous control and server convergence
  remain unverified.

  **Local-control evidence:** the client admits actual local vehicle physics independently of
  remote interpolation. `VSRiderKeepsHisMountAtCruiseTest#aPlayerSteeringAPigOnARolledDeckKeepsItsFeetOnTheDeck`
  checks every one of the first six completed travel results and forward progress. A measured
  client body-pose discrepancy after vanilla riding is restored from the actual S handoff. Its
  physical result is read at the packet caller's return, after the complete handler and before a
  later correction can rescue it. Dropping handoff application reproduces the point failure.
  An accepted server point must match the client's S point within representation error; removing
  server-pose decoding reproduces that joint's failure. C31 describes the delayed-input and
  correction lifecycle evidence and its remaining regions.

  Loaded-data correction is now measured through one actual excessive wire claim, vanilla refusal
  and actual client position-write. Retaining a displaced legacy world target while preserving the
  real S declaration makes the frame condition explicit; the S-point decoder passes, and disabling
  it reproduces the wrong client point. This test stimulus is not a claim of a measured live ship
  pose offset. A duplicate of the actual correction after
  changing to another locally steered pig leaves the new recipient unmoved; removing the recipient
  guard reproduces a jump to the old target. A terminal same-body duplicate also leaves its later
  position unchanged; removing request-order rejection reproduces another application.
  With both relevant client floor chunks absent, the old decoder still wrote immediately despite
  unknown field data. The bounded queue is now measured with no immediate
  write, two real server chunks replayed, known covering field at the actual deferred write, the
  same canonical point, maximum displacement over every waiting update, and foot contact at every
  one of six completed post-correction results. Its readiness, movement-hold and deferred-delivery
  controls reproduce. C31 describes the individual missing-pose and terminal-path evidence.
  Replacement objects with reused identities, the full terminal-sender matrix and WORLD
  collision/control transitions remain unproven.

- **ENT-9 (environment is read in both frames, each for its own fact)** — ruled 2026-09-30. Whether a
  WORLD fact holds (weather, biome, the dimension's own atmosphere, sky light) is read at the body's
  world point; whether S ENCLOSES the body (under its roof, inside a sealed room) is read at its
  shipyard point. Neither frame alone is right. A spawn candidate at a craft's subspace point is
  checked under the same rule BEFORE it can be spawned or held: its complete `getCanSpawnHere`
  check reads world facts at the carried point and enclosure in the craft.
  **How** `[V][BEH]`: a World-owned, thread-local scope identifies the craft during a held update or a
  candidate's complete spawn check. `DeckFrameTick#worldFactPoint` maps only that craft's subspace.
  `MixinWorldEnvironmentAtWorldPoint` combines raw craft enclosure with world rain and direct sky
  visibility. Ambient sky is the smaller of craft and world sky; block light stays the craft's. A
  world torch beside a moving deck is not read. `EntityMob.isValidLightLevel` explicitly reads this
  environmental sky through `MixinEntityMobSpawnLight`; raw `World.getLightFor` remains storage-facing.
  The light engine's `getRawLight` and `DeckFrameTick#craftCovers` explicitly use raw geometry, even
  inside a held update: environmental roofs must never be written into the craft's light arrays.
  On the client, VSK's precipitation-height query also includes ship roofs before held-body mapping.
  `MixinSnowmanWorldClimate` interprets the snow golem's biome-column query at body height before
  projection and reads altitude-dependent temperature at the world point, including the snow trail.
  `MixinLivingDespawnWorldPoint` supplies continuous world coordinates to vanilla's distance despawn;
  holding a body does not make it persistent. Day/night remain world-wide. `isInWater` / `isInLava`
  describe the body's medium under ENT-1, not a world weather fact. Outside these scopes, or for a
  different craft, queries retain their ordinary coordinates. Spawn location selection is unchanged;
  the spawn adapter governs candidates that already name a craft point.

- **ENT-10 (no way into a world block) [T][BEH] — while HELD, a body never ends a tick inside a world block
  it was outside of when the tick began.** An overlap arises only from RELATIVE motion between the body
  and the world, and both sources of it count: the body's own movement in S's frame, and the craft's
  motion, which carries every world block across S's frame while the deck keeps the body still in it.
  Whichever produced it, the body is placed where that relative path FIRST brought it into contact:
  - **its own movement** is cut at the contact, whatever path vanilla's `move` took to get there — a
    step up included;
  - **a carried block pushes it**: the body is moved along with the block, in S's frame, by as much as
    the block came into it, and its velocity into the block is removed as a collision removes it. The
    push is itself a displacement of a held body, so ENT-2 collides it against S's own blocks.
  The contact is found along the path, never by the shortest way out, so a block crossing the body
  faster than the body is deep pushes it ahead and never passes through it: a craft at any speed
  bulldozes what stands in its way.
  - **squeezed** — a push that S's own blocks stop short of clearing leaves the body between the world
    and the craft: it is let go (`crushed`), and the world then has a body inside its block, with
    whatever vanilla does to one (a living body suffocates; an item is pushed out).
  - **an overlap the tick did not produce** — a block placed into a held body, a result write (ENT-4
    lifts only the deck's own per-tick motion and the mapping's error) — is not resolved: vanilla's own rule holds, a body inside a block
    is not stopped by it, as for any entity in the world.
  - **no deck takes a body that is inside a world block**: it stays the world's, so a crushed body is not
    taken back while the block is still in it, and whatever vanilla does to a body in a block reaches it.
  This is ENT-2's "no displacement of a HELD entity is ever applied without collision" kept at the one place
  the per-axis collision cannot keep it — a turned world block. REGIONS: `own movement`, `carried block`,
  `squeezed`, `inside a world block`. `[V]` `DeckWorldCollision#afterCarry` (the carried block and the squeeze, run before a held
  body's update from where its last update put it in the world, `DeckFrameTick#runInDeckFrame`; the box keeps the deck's
  axes while a turn — or a hold's hunting in attitude — rotates the world under it, so a block the body is inside now
  but its box as it stood in the world at its last update, turned about its feet, was not is one the tick brought in, and
  pushes it out the way it came, `#enteredByTheTurn`) and
  `#cutAtWorldContact` (its own movement, after its update and after a replayed player step,
  `DeckFrameTick#moveHeld`); admission declines a body whose world box meets a world block
  (`DeckFrameTick#admissionFor`, `insideWorldBlock`); a body is put half of `OrientedBox.CONTACT` short of the face, because one put
  exactly on it is left inside by the rounding of a shipyard coordinate. Pinned:
  `VSLivingBodyOnADeckTest#aStandSlidingUnderAWorldBlocksOverhangOnARolledDeckStopsAtIt`,
  `VSLivingBodyOnADeckTest#aWorldBlockACraftCarriesIntoAStandOnItsDeckPushesTheStandAhead`,
  `VSLivingBodyOnADeckTest#aStandAWorldBlockPressesIntoTheDeckIsLetGoCrushed`,
  `VSLivingBodyOnADeckTest#aWorldBlockACraftsTurnCarriesIntoAStandOnItsDeckPushesTheStandAhead`,
  `VSLivingBodyOnADeckTest#aStandAWorldBlockPressesAgainstAChestOnTheDeckIsLetGoCrushed`,
  `VSHeldPlayerMeetsTheWorldTest#aPlayerWalkingUnderAWorldBlocksOverhangOnARolledDeckStopsAtIt`.

**Out of this contract**: interaction ACROSS the hull — an arrow from outside hitting a mob inside, and
the reverse (a raytrace through subspace both ways).

## Known violated

| clause | what the code does instead | where |
|---|---|---|
| ENT-1 | the common field query and its incomplete-data handling exist, but admission and retention still add geometric contact, enclosure and bounding-region gates; FIELD(S) alone is not yet the eligibility region | `GravityResolution.java:85`, `DeckFrameTick.java:1407`, `DeckBoarding.java:789` `[V]` |

The substrate's `move` HEAD (priority 1) still runs inside the deck frame's swap for a held body's own
`move`, and it is inert there by construction: it asks for the ships whose world box meets the body's own
box (`EntityCollisionInjector.alterEntityMovement:78`, through `EntityMoveInjectionMethods.handleMove:53`),
and during a held body's update that box stands at its SUBSPACE point, in the shipyard, where no craft's
world box reaches. Measured 2026-10-25 at the substrate's decision itself: over a quarter turn of a craft
under a held stand it altered none of the stand's moves, and before the deck took the same stand it
altered them (ENT-7) `[V]`. No test pins it: the one decision of ours it rests on is the swap into
subspace, and breaking that ends the scenario before the reading.

## What pins it today

| clause | pinned by | tier |
|---|---|---|
| ENT-2 (player, ABOARD) | `VSCrewRidesRollingDeckTest` — the server's verdict over every replay of the roll (no pin: its record predates the deck frame and no longer reproduces). The server's replay of a held player's step in the deck frame (`DeckFrameTick#moveHeld`) has no consequence a test could see as measured 2026-10-26: switched off, a walk into a world block's overhang on a 30° deck and a walk along a 60° deck drew no correction from the server and left him held — so no test pins it | client |
| ENT-7 (the outer hull is the substrate's) | `VSCrewCaptureContractTest#aPlayerOnTheOuterHull…` (still, flying, spinning, keeps world semantics), `#aPlayerOnASteepOuterHullFace…` (38°), `#aPlayerFallingFastOntoTheOuterHullLandsOnIt`, `#aPlayerWalkingOnTheOuterHullStaysOnIt`; `VSLivingBodyOnADeckTest#anArmorStandOnTheOuterHull…` (still, flying) | client; server |
| ENT-3 | `VSItemOnADeckTest`, `VSLivingBodyOnADeckTest` — item, armor stand, cow; rolls, slews, gravity 0 | server |
| ENT-1 (which states end HELD) | `VSLivingBodyOnADeckTest`: held in the craft's own water (`#anArmorStandInAPoolAboardStaysHeld`), on its ladder (`#anArmorStandOnALadderAboardStaysHeld`, unwitnessed: the old exclusion read the ladder at the world position and never fired), levitating (`#aCowLevitatingOnADeckStaysHeld`), with no gravity (`#anArmorStandWithNoGravityOnADeckStaysHeld`), under the roof where the world has water (`#anArmorStandUnderTheCraftsRoofWhereTheWorldHasWaterStaysHeld`); let go to the world's water on an open deck and not taken back (`#anArmorStandOnAnOpenDeckInTheWorldsWaterIsLetGoToTheWorld`). Not visited: lava, an item, a player, the client | server |
| ENT-1 (by class: XP orb) | an XP orb dropped on a level deck is taken by it, lands on its top face and stays where it landed, along and across, while the deck rolls to 60° (`VSNonLivingBodyOnADeckTest#anXpOrbDroppedOnADeckIsHeldAndStaysWhereItLandedWhileTheDeckRollsTo60Degrees`, witnessed against admission refusing every non-living body on the server: it lands on the deck through the substrate and nothing holds it; the rest verdict is unwitnessed). Not visited: the orb steering toward a held player, the client | server |
| ENT-1 (by class: falling block) | sand falling onto a deck rolled 30° lands as a block of the craft, in the deck cell it fell into (`VSNonLivingBodyOnADeckTest#sandFallingOntoADeckRolled30DegreesBecomesABlockOfTheCraft`, witnessed against admission refusing every non-living body on the server: the deck cell stays air). Not visited: the client | server |
| ENT-1 (by class: primed TNT) | primed TNT on a deck explodes aboard: a world stone standing two blocks above the deck survives it, and the craft's block under the TNT is broken (`VSNonLivingBodyOnADeckTest#primedTntOnADeckExplodesAboardAndLeavesTheWorldsStoneAboveItStanding`, the world verdict witnessed against admission refusing every non-living body on the server: the stone broken. The craft verdict is not red under that break — the substrate repeats every world explosion in the subspace of the crafts near it, `EventsCommon#onExplosionStart`). Not visited: the held bodies the explosion hurts | server |
| ENT-1 (by class: minecart) | an empty minecart dropped on a level deck, off rails, is taken by it and stays where it landed while the deck rolls to 60° (`VSNonLivingBodyOnADeckTest#aMinecartDroppedOnADeckIsHeldAndStaysWhereItLandedWhileTheDeckRollsTo60Degrees`, witnessed against admission refusing every non-living body on the server: held by none; the rest verdict is unwitnessed). Held on the server only: a client moves a minecart by interpolating toward the server's world positions (`EntityMinecart#setPositionAndRotationDirect`), as it moves a mob. The substrate carries its own railed-minecart handling beside the deck, config-gated and off by default (`MixinEntityMinecart`: with `VSConfig.minecartsOnShips` on, a minecart inside a loaded ship's AABB runs its `onUpdate` in subspace and returns to world coordinates before its block-collision and derailed phases, so rail physics meets the ship's axis-aligned blocks — `valkyrienskies/src/main/java/org/valkyrienskies/mixin/entity/MixinEntityMinecart.java:25-80` `[V]`). Not visited: a minecart on the craft's rails, one carrying a rider | server |
| ENT-1 (by class: boat) | an empty boat dropped on a level deck, on dry land, is taken by it and stays where it landed while the deck rolls to 60° (`VSNonLivingBodyOnADeckTest#aBoatDroppedOnADeckIsHeldAndStaysWhereItLandedWhileTheDeckRollsTo60Degrees`, witnessed against admission refusing every non-living body on the server: held by none; the rest verdict is unwitnessed). Held on the server only, as the minecart (`EntityBoat#setPositionAndRotationDirect`). Not visited: a boat in the craft's water, one its rider steers | server |
| ENT-1 (by state: a projectile) | an arrow falling onto a level deck sticks in it 0.05 above the face (vanilla's back-off from its hit point), is taken by it and stays where it stuck while the deck rolls to 60° (`VSNonLivingBodyOnADeckTest#anArrowFallingOntoADeckIsHeldAndStaysWhereItStuckWhileTheDeckRollsTo60Degrees`). Every non-living row above and this one witnessed together against admission refusing every non-living body on the server (2026-10-29: all six red, each with its own message). Not visited: an arrow shot along the deck, one stuck in a wall of the hull (the deck lets a body go with no deck below it), the client | server |
| ENT-4 | `VSItemOnADeckTest#anItemPlacedElsewhereOnTheDeckStaysWhereItWasPut`; `VSCrewCaptureContractTest#aTeleportAlongTheDeckIsWhereTheDeckHoldsHimFromThen`; `VSHeldBodyLeavesItsShipThroughAResultWriteTest#aResultWriteThatLeavesTheShipReleasesTheBodyWhereItLands` (an item written past the stay region, released where the write landed); `VSNonLivingBodyOnADeckTest#aMinecartWrittenOffItsDeckByATeleportKeepsTheWrite` (a minecart — the one deck body whose `setPosition` override skips the base method; its admission is `MixinEntityMinecartDeckWrite` on the override itself, `MixinEntityMinecartDeckWrite.java:37-47` `[V]`) | server; client |
| ENT-5 | `VSItemOnADeckTest#aPushMovesAnItemAlongTheDeckAndFrictionStopsIt` (0.7282 against a predicted 0.728) | server |
| ENT-7 | client and server census `heldBy=deckFrame` in `VSCrewInteriorBoardingTest` (printed, not asserted); a seat's rider never carried by the substrate, on a seat over a deck his box meets, `VSRiderKeepsHisMountAtCruiseTest#aSeatedPilotIsShownOnHisSeatOnEveryTickOfAFlight` (a pilot over open air never arms the carry, so only a deck can redden it) | client |
| ENT-7 (no split, a non-player body) | the substrate's carry never moves a body the deck holds: `VSLivingBodyOnADeckTest#anArmorStandTheDeckTakesFromAWorldSupportIsNeverCarriedByTheSubstrate` — a stand jumping off a deck's edge, where the substrate had collided it with the hull, taken by the deck in the air on a flying craft. The only state that can redden it: the substrate forgets a hull whenever a body's own update ends on something (`MixinEntityIntrinsic#onEntityPostMove` `[V]`), which a held body's update on the deck does every tick it lies there, and a body lowered onto a deck is taken before it touches and is never associated (measured 2026-10-17); so the decision (`DeckFrameTick#mapOut`, `suppressShipDrag`) carries weight only for a body taken in the air within the substrate's 20 ticks | server |
| ENT-7 (one gravity resolution) | gravity-field INV-GRV-04: a world field moves a free body by one field's worth and nothing beyond its box (`GravityFieldSourceTest#aWorldFieldPushesAFreeBodyAlongItsDirectionOnlyInsideIt`, witnessed against the application dropped and doubled); a field aboard moves a body the deck holds along the deck by one field's worth (`GravityFieldSourceTest#aFieldAboardPushesAHeldBodyAlongTheDeck`, witnessed against the frame mapping dropped); a WORLD field moves a body the deck of a craft turned a quarter holds along the deck axis the world direction maps to (`GravityFieldSourceTest#aWorldFieldReachesAHeldBodyOnTheDecksAxes`, witnessed against the rotation onto the deck dropped) | server |
| ENT-8 | the roll scenarios of `VSItemOnADeckTest` / `VSLivingBodyOnADeckTest`; the rider, `VSFlightSmoothnessAcrossJumpTest` (C23 DECKSYNC-5); a seat's rider on his seat every tick of a climb, on the client AND the server, `VSRiderKeepsHisMountAtCruiseTest#aSeatedPilotIsShownOnHisSeatOnEveryTickOfAFlight` | server; client |
| ENT-8 (held mount) | a cow a stand rides stays held on the deck's top face while the deck rolls to 60° and the stand stays on it (`VSLivingBodyOnADeckTest#aCowAStandRidesStaysOnADeckRolledTo60DegreesAndTheStandOnIt`, witnessed against admission refusing a ridden body: the cow let go and fell off the craft); the stand is over the cow where the cow stands NOW on a craft rolling at 0.5 rad/s (`#aStandRidingACowADeckHoldsIsOnTheCowWhereItStandsWhileTheCraftRolls`, witnessed against the riders not placed again after the re-image: 0.045 behind on Z) | server |
| ENT-8 (held mount, a player) | a player riding a pig the deck holds keeps riding it while the deck rolls to 60°, and his own client shows the pig on the deck's top face (`VSRiderKeepsHisMountAtCruiseTest#aPlayerRidingAPigADeckHoldsRidesItOnTheDeckWhileTheDeckRolls`, witnessed against admission refusing a ridden body: the pig let go, shown 2.27 off the deck's face) | client |
| ENT-6 (pusher aboard) | a piston on a deck rolled 30° pushes a stand the deck holds along the deck's own Z by its stroke, to 0.01 past the head's face, and the deck keeps it (`VSLivingBodyOnADeckTest#aPistonOnARolledDeckPushesAStandItHoldsAlongTheDeck`, witnessed against the held body left out of the query's answer). Before the query answered in the deck's frame the stand did not move at all: the piston found it at its world point and its subspace stroke never met that box | server |
| ENT-6 (pusher aboard) | a shulker box facing the deck's up on a deck rolled 30° lifts a stand the deck holds on its lid as it opens, onto the open lid (deck top + 1.5), neither across the lid nor out of the deck's hold (`VSLivingBodyOnADeckTest#aShulkerBoxOnARolledDeckLiftsAStandItHoldsOnItsLidAlongTheDeck`, witnessed against the held body left out of the query's answer: the lid overtakes the stand and it falls through the box to the deck's top) | server |
| ENT-6 (pusher in the world) | a world piston pushing horizontally toward the side where a 30°-rolled deck rises moves the stand along the deck by the push's part along the deck — computed by running vanilla's stroke rule over its two ticks with the stand's world box advancing by `(u·deckZ)²` of each push — the part into the deck stopped by its floor, and the deck keeps it (`VSLivingBodyOnADeckTest#aPistonInTheWorldPushesAStandADeckHoldsAlongTheDeck`, witnessed against the world pusher's move left to the world pipeline: 0.68 along the deck against 0.847) | server |
| ENT-9 | `VSShipAtmosphereFrameSpikeTest#aSealedShipCabinReachesItsOwnCrew` (enclosure half) | client |
| ENT-9 (sky light) | a zombie held on an open deck in daylight catches fire (`VSLivingBodyOnADeckTest#aZombieOnAnOpenDeckCatchesFireInDaylight`, the control); under the WORLD's stone laid five blocks over the deck, sky light 3 at its world point, it does not over 300 ticks (`#aZombieOnADeckUnderTheWorldsStoneDoesNotCatchFireInDaylight`, witnessed against sky light read at the shipyard point alone: it catches fire) | server |
| ENT-9 (rain) | `VSLivingBodyOnADeckTest` open/world-roof/craft-roof snow-golem cases; `VSEnvironmentOnADeckTest` corresponding held-client wet checks after actual chunk and weather delivery | server; client |
| ENT-9 (spawn and despawn) | `VSEnvironmentOnADeckTest` real spawners: open craft under a world roof, closed craft under open world sky; spawned body survives beside a player, normal hard-distance despawn still applies beyond 128 world blocks | client with server |
| ENT-9 (climate and acid) | `VSLivingBodyOnADeckTest` rolled desert/plains and world-altitude temperature; `VSAcidRainOnADeckTest` unsuited cow exposed, protected by world roof, protected by craft roof | server |
| ENT-9 (direct sun and engine isolation) | `VSLivingBodyOnADeckTest#aSmallWorldRoofStopsDirectSunEvenWhenAmbientSkyLightIsBright`; `VSNonLivingBodyOnADeckTest#primedTntOnADeckExplodesAboardAndLeavesTheWorldsStoneAboveItStanding` checks raw sky during explosion relighting | server |
| ENT-10 | `VSLivingBodyOnADeckTest`: own movement — a stand sliding under a turned world block's overhang on a 30° deck stops at it, held (`#aStandSlidingUnderAWorldBlocksOverhangOnARolledDeckStopsAtIt`, witnessed against the cut dropped); carried block — a block the craft's travel carries into a stand on a level deck pushes it ahead (`#aWorldBlockACraftCarriesIntoAStandOnItsDeckPushesTheStandAhead`, witnessed against the carry dropped); squeezed — a block the craft's climb brings down presses a stand into the deck, which lets it go `crushed` and does not take it back while the block is in it (`#aStandAWorldBlockPressesIntoTheDeckIsLetGoCrushed`, witnessed against the squeeze read as cleared, and against admission ignoring the world block); squeezed against a block standing on the deck — a block the craft's travel brings in presses a stand into the hold's chest, which lets it go `crushed` (`#aStandAWorldBlockPressesAgainstAChestOnTheDeckIsLetGoCrushed`, witnessed against the craft's own blocks left out of the push); a block the craft's TURNING carries — a 26.6° yaw sweeps a stone into a resting stand, which it pushes ahead along the arc (`#aWorldBlockACraftsTurnCarriesIntoAStandOnItsDeckPushesTheStandAhead`, witnessed against the turn's entry dropped). A PLAYER, on his own client: walking into a world block's overhang on a 30° deck he stops at it and stays held, the craft hunting in attitude under him (`VSHeldPlayerMeetsTheWorldTest#aPlayerWalkingUnderAWorldBlocksOverhangOnARolledDeckStopsAtIt`, witnessed against the cut dropped and against the box as it stood turned about its middle instead of its feet) | server; client |

Nothing pins the two bodies ENT-1 refuses (a body its own mechanism moves, a body a client interpolates)
— the second is the reason measured for the cow on 2026-09-29 —, a class no test drops (a hanging entity,
an ender crystal, an area effect cloud), or a shulker aboard (it reaches the body through the same
query as the piston and the shulker box).

## Rulings

- **R1** (2026-09-29) the deck ticks a held body in its own frame, after a spike.
- **R2** (2026-09-29) foreign pushes in the pusher's frame — ENT-6.
- **R3** (2026-10-07) the outer hull is the substrate's for every class (ENT-7): the substrate held an item,
  an armor stand and the player on the outer hull of an inverted craft — still, flying, spinning, after a
  20-block fall, walking. Its stand-or-slide limit is its own (`VSMath.STANDING_TOLERANCE = 0.42`, ~40.4°),
  by the ruling *"давай вернем допуск на старый VS-овский. Это чуть более логично, да и разница
  небольшая"*; a 43° face sheds a body.
- **R4** (opened 2026-09-29, RULED 2026-10-17) which states end HELD — ENT-1: only another owner; a
  medium aboard is the craft's, the world's only where S does not enclose the body; levitation and
  no-gravity stay held. On the last point, verbatim: *"Эти двое - в системе корабля все равно (ибо без
  захвата игрок не будет повернут, и смотреть в кадре корабля не будет, что полезно, даже если на
  корабле нет гравитации)"* — without the hold the player is not turned with the craft and does not
  look in its frame, which is useful even on a craft without gravity.
- **2026-10-06**: ENT-2 is per mode with CREW-C17's world collision; the held mount is a known violation
  (ENT-8); one gravity source per body (the controller skips a held body).
- **2026-10-19**: superseded and widened — the area gravity block is a field source in one gravity
  resolution, of arbitrary shape (uniform, radial, toward a line or a plane), in its own frame (on a craft or
  in the world); the resultant is the coverage-weighted vector sum (`C25` HYPER-33 amended); a body is held
  wherever any field acts, and a world field gives it a frame of its own (C8 CREW-C17 widened). Verbatim:
  *"Площадной встраивай в общий расчёт гравитации, как источник поля. Причём, на самом деле, нам стоит
  поддержать эту механику выставления направления, дав блоку возможность выдавать гравитацию произвольной
  формы. Тогда SDF не только объединяет области, но ещё и считает равнодействующую гравитации в каждой
  точке, чтобы переход между областями с разной гравитацией был плавным"*.
- **2026-10-29 (ENT-1 by state)**: admission is no longer a list of classes — any body is S's but one a
  mechanism of the mod's or the substrate's own moves and, on a client, one the client interpolates;
  verbatim, on that recommendation: *"да, по рекомендации"*. Projectiles were moved in by the same ruling,
  verbatim: *"Хотя вот стрелы и прочие снаряды все же хочется поддерживать"* (arrows and other projectiles
  should be supported after all).
- **2026-10-28 (ENT-1 by class, ratified 2026-10-25, *"утверждаю, по рекомендациям"*)**: a non-living body's
  own update acts in the deck's frame — a falling block that lands on a deck becomes a block of the craft,
  primed TNT aboard is an explosion aboard. Admitted class by class after a measurement of its own update
  on a rolled deck; the XP orb first.
- **2026-10-28**: the held mount (ENT-8) is built as the plan ratified 2026-10-25 (*"утверждаю, по
  рекомендациям"*) wrote it: a ridden body is admitted, its rider is placed by vanilla's glue and is not
  held. The rider's re-placement after the end-of-tick re-image was added in implementation: without it the
  rider is a tick behind a moving mount.
- **2026-10-27**: ENT-6's frame is recovered at the QUERY, for every asker in S's frame, not at each
  pusher's `move`: a query asked in S's frame answers with S's held bodies at their deck points. Chosen
  over a swap around the three pushers alone and over world pushers alone; a pusher on another craft
  stays the named exception. Verbatim, on the design: *"угу"*.
- **2026-10-24**: ENT-10 as proposed — the contact along the relative path, never the shortest way out; an
  overlap the tick did not produce is not resolved; a squeezed body is let go (`crushed`) to the world.
  Verbatim: *"по рекомендациям"* (as recommended). On 2026-10-25, asked whether a deck should refuse a body that is
  already inside a world block — since a crushed body was being taken back the next tick — *"да"* (yes).
