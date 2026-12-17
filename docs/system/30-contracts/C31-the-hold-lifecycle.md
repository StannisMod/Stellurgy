---
id: C31
covers: who owns a body's position at each tick when several mechanisms want it — the deck, a mount, and the intents that work to put a body on a deck (the dismount window, the pending seed, the declared hold) — what ends each of them, and what a foreign teleport does to an intent
confidence: DESIGN-STAGE — HOLD-2 (dismount window, pending seed, declared-hold presence validation), HOLD-6 and HOLD-7 built; HOLD-1, HOLD-3, HOLD-4, HOLD-5 partly realised
owner-subsystem: integration-vs — the code is `integration/vs/DeckFrameTick`, `integration/vs/DeckBoarding` (the pending seed), `integration/vs/DeckHold` (the declared hold), `entity/EntityDummy` (the dismount window), `network/PacketDeckCapture`
see-also: [C30 (what a deck does to a body it holds — ENT-4 result writes), C8 (CREW-C1 boarding by dismount, CREW-C4 release, CREW-C14 relog), C9 (SHIPCTL-1: whether a seated body pilots), C18 (a crossing carries its crew), C23 (deck motion across the wire)]
---

# C31 — The hold lifecycle, clauses HOLD-1..HOLD-7

C30 says what a deck does to a body it HOLDS; C8 what a crew member aboard experiences; C9 that a seated
pilot's input reaches his computer. None of them says who owns a body's position when more than one
mechanism wants it, or what ends a hold that is only INTENDED — and five mechanisms in the code do. This
contract is that. **The code is a snapshot; this document is the authority** (methodology §7b).

## Terms

- **Owner** of a body, on one side, at one tick — the one mechanism that decides its position:
  - **WORLD** — vanilla movement and the physics substrate (C30's M4);
  - **DECK(S)** — a deck episode on craft S (`DeckFrameTick.Episode`, one per side, on the `Entity`
    object — C30 HELD);
  - **MOUNT(m)** — the body rides m and m's rider glue places it; a pilot seat's mount is an
    `EntityDummy`.
- **Intent** — a mechanism that does not own the body but works to make DECK(S) own it:
  - **dismount window** — server, `EntityDummy.keepDismountedPilotOnDeck`: for `DISMOUNT_HOLD_TICKS`
    after a pilot leaves a linked seat it re-sends `PacketDeckCapture` to him every tick;
  - **pending seed** — client, `DeckBoarding.installPendingSeed`: the client half of that packet; waits
    `PENDING_SEED_TTL_TICKS` for the body to be capturable, then opens DECK(S) through
    `DeckFrameTick.holdSeeded`; a **restore** seed (`PacketDeckCapture.restore`) re-establishes a
    recorded state;
  - **declared hold** — server, `DeckHold.Holds`, armed by a relog, a crossing (`pinInPlace` at the
    departure, `holdOnDeck` at the arrival) or a pilot seat taken while its pilot was away; it re-sends
    a restore seed until DECK(S) holds the body on its own craft.

The pending-seed mechanism also receives an exact point for a locally controlled mount from
DeckMountHandoff in the vanilla passenger stream (C2). It is tied to that actual body, world and
controller; losing or replacing the controller voids it. Non-player seeds advance from the client
world tick even when their former mount stops updating. The server's handoff request belongs to
one controller/steerable interval on one deck episode; repeats preserve its sequence. This path
alone does not establish full vehicle movement convergence.
The server retains that actual driver weakly and rechecks the interval at passenger mutations,
so a loss and return within one body-update tick cannot reuse the old request. Its next eligible
handoff allocates a fresh sequence; an unchanged-controller refresh keeps that sequence. Native
same-tick and refresh proofs are in
`VSRiderKeepsHisMountAtCruiseTest#aNewServerControlIntervalGetsANewRequestButARefreshKeepsIt`. Account-UUID
reuse with a replacement body remains a separate behavioural evidence region.
The client compares the controller before and after each complete passenger packet, before applying
that packet's new handoff. A real change withdraws unfinished seeds and corrections immediately;
two packets in one tick cannot hide a loss by restoring the same driver before the next clock read.
Vanilla's remove/re-add inside a packet that preserves the controller is not a change. The queued
correction's loss/return case is pinned by
`VSRiderKeepsHisMountAtCruiseTest#losingAndRegainingTheSameDriverVoidsTheWaitingMountCorrection`.
A separate pending-seed native positive
now uses actual missing chunks at a real handoff: refresh preserves it, loss ends it once before
return, and original-packet re-delivery cannot reopen it. Removing the loss ending and allowing
repeated completion both reproduce the corresponding violations; other seed transitions remain owed.

Vehicle movement now declares its actual owner explicitly in CPacketVehicleMove (C2). The server
publishes it only after vanilla acceptance, remembering the actual controller weakly on the body
and only for the exact world where it was accepted. Accepted WORLD prevents immediate spatial
recapture during that controller's interval. A stale body id/UUID/dimension cannot target another
vehicle, and the receiver rechecks the validated object after chunk-watch callbacks. Native
replacement, rejected-input, delayed-control and correction-ending matrices remain incomplete.
The narrow distinct-mount correction region now passes a native test: a duplicate of the actual
server correction is delivered after another pig is locally controlled, and the replacement does
not move. Removing the recipient guard reproduces its jump. This is not proof for the same mount
after a new control interval, a replacement object reusing identity, another world, or pending data.
The written pending-correction path now belongs to the actual client world (DeckVehicleCorrections).
It retains body/controller/world weakly and shares server request ordering with mount seeds; a newer
seed or correction withdraws its predecessor. Unknown transform/field data waits for at most 40
client ticks, withholding that vehicle's own update while preserving the rider's acts. Death,
presence change, world unload or a later foreign result write ends the request; the applied request
ends only after the actual vanilla position-write. The individual native paths below do not
establish complete lifecycle coverage.
Native evidence now covers unknown field data, six observed waiting updates without S displacement,
actual chunk recovery and deferred application, and an ignored duplicate of a completed request on
the same body. The corresponding inversions reproduce. A native expiry case also observes one
EXPIRED while field data stays unknown, then real chunk recovery and an ignored late copy after a
distinct later placement; expiry, old-request and single-ending faults reproduce. Remaining
terminal variants, seed replacement and a new control interval remain separate evidence owed;
expiry alone does not prove convergence.
The pending correction's explicit foreign-placement case now has a native positive: a real engine
result ends the original request as VOID while field data remains unknown, and actual re-delivery
of that packet leaves the new position unchanged. This is a controlled position-write, not proof
for every teleport sender, replacement or long-term convergence. Removing the actual foreign-write
completion reproduces the missing terminal outcome.
The zero-health correction case has native first-clock evidence while the same body and driver
remain and isDead is still false: the actual health result invalidates the waiting request as
VOID. Removing its health predicate reproduces the missed first decision. This is client presence
validation, not proof for every server death sender or replacement transition.
Real client-manager unload/reload now also has native evidence: while the original correction waits
without a loaded physics object, six updates retain its WORLD point; after real floor snapshots and
loading return, it applies the server's exact S point and controlled contact resumes. Removing the
null-transform branch's awaitData reproduces movement while pose data stays absent. This is not
proof of every ending during that absence, the server sender's unload decision, or the interval
before a request arrives.
Successful deferred correction also has typed completion evidence: one TAKEN after the completed
application, preserved through same-packet delivery, different control and a newer real handoff on
the original body. Removing the completion or retaining the old pending slot reproduces missing
or repeated outcomes. This pins these successful recovery paths, not the full set of possible
endings.
The server stale-input baseline records an older CPacketVehicleMove losing a distinct 0.125-block
X result despite matching deck/body identity. The written repair distinguishes the client's
observed request from its resolved request and requires the current pair before replay. External
results publish a newer placement; stale observations repeat that request without renewing its
sequence or deadline. Native evidence now preserves that result through the old packet and six
subsequent accepted forward movements; allowing stale observations reproduces the original undo.
This narrow result-write case does not establish HOLD-3 for every server placement or control/world
replacement.
The written server result path also applies before a newly controlled WORLD body has any deck
episode or movement state. Its actual network driver, rather than a pre-existing cache, determines
the recipient. Native first-packet evidence preserves a separate result with both states absent,
then observes genuinely resumed WORLD steering; broader replacement cases remain separate.
- **Result write** — a position with no direction: `setPosition`, every teleport (C30). **Foreign**
  to an intent — made by anything but its owner, the intent itself, or the mechanism that ARMED the
  intent while it is still carrying the body (a crossing's own transfer of the crew it pinned: it pins
  its standing crew and THEN transfers them, so voiding there would drop the pin it just made).
- **Teleport** — a result write the other side must apply: on the server, every
  `NetHandlerPlayServer.setPlayerLocation`; on the client, every `handlePlayerPosLook`.

A temporary coordinate calculation that restores the body's original position is not a new
placement to publish to the other side. The substrate's transform-and-restore pair measures added
velocity; neither intermediate value may become an authoritative vehicle correction. This does
not exempt its subsequent physical movement or a distinct external result write.

## Clauses

- **HOLD-1 (one owner)** On each side, at every tick, a body has exactly one owner, and every change of
  owner is an edge recorded with `from`, `to` and the reason.
  **Overlapping field hosts** (craft/craft server `[T][BEH]`; remote-model evidence belongs to
  C8 CREW-C17; general world/craft `[PLANNED]`): an existing field host keeps ownership while it remains
  eligible when another field begins covering the body. When first acquisition has several eligible
  hosts, either may be chosen, but the choice is stable and retained while that host remains eligible;
  candidate iteration or competing updates must not make ownership oscillate. Mount ownership still
  follows HOLD-7. All covering fields continue contributing to the force sum under C25 HYPER-33.
- **HOLD-2 (an intent belongs to one presence)** An intent is made for the body as it was when the intent
  began. A foreign teleport, a dimension change the intent did not make, a death or a new mount VOIDS
  every intent the body has, on the side that sees it; the void is recorded, and a voided intent never
  applies. Ruled 2026-10-07: EVERY foreign teleport, not only one that leaves the craft's reach — an
  intent is a promise about where the body will be, made from where it was, and a teleport replaces the
  premise.
- **HOLD-3 (no teleport war)** No owner and no intent writes a body's position to undo a result write
  made after it began. A result write is adopted (C30 ENT-4) or, if it takes the body out of its owner's
  reach, ends that owner (C8 CREW-C4); it is never fought. **An intent teleports a body at most once** —
  to put it where the intent is for — and then waits.
- **HOLD-4 (an intent ends once)** Every intent ends exactly once — TAKEN (DECK(S) now holds the body),
  VOID (HOLD-2, or the caller withdraws/replaces the promise), REFUSED (the deck would not take it)
  or EXPIRED — and the end is recorded. A replacement ends the old promise before installing its
  successor; explicitly releasing an already-ended promise adds no second outcome. A window is
  a give-up, never a wait.
- **HOLD-5 (the sides converge)** For a player, whose movement his client owns, the server's owner
  follows the client's within one exchange. A server intent the client never takes ends by HOLD-4; it is
  never held open by re-sending.
- **HOLD-6 (holding does not disarm the player)** No owner and no intent makes the held player's own
  acts inert: a click, an item use or a seat right-click made while an intent runs is handled as it would
  be without it. While a restore seed waits for its craft the CLIENT keeps the body where the intent put
  it — the body is still, and the player is not. (A server write of a player's position reaches his client
  only as a teleport, so with the server pinning once, a returning player would fall on a client that has
  not streamed his craft yet unless the client holds him still.)
- **HOLD-7 (a mount ends the rest)** Mounting ends DECK(S) (C8 CREW-C4) and voids every intent
  (HOLD-2). Dismounting a linked pilot seat opens exactly one intent, the dismount window and the seed
  it sends (C8 CREW-C1(a)). Whether a seated body is piloting is C9's (SHIPCTL-1), not this contract's.

**Out of this contract**: what a deck does to a body it holds (C30); whether a seated body steers (C9);
a crossing's choice of where its crew lands (C18).

## How it is built

- **A teleport is counted on the body, per side** `[V]`: `DeckHeld.stellurgy$teleports`, raised by
  `MixinNetHandlerServerTeleportCount` counts a new placement request even at the current point.
  Vanilla's automatic calls from `processPlayer` are scoped at their call sites, not inferred from
  coordinates: a command can deliberately name the same point. The injection count is guarded in C6.
  The server sends `PacketTeleportOrigin` before the vanilla position-look, pairing its automatic
  flag with the vanilla teleport id. `MixinNetHandlerClientTeleportCount` consumes that record when
  the position actually applies; equal coordinates do not exempt a new request. Missing metadata
  counts as a new request and logs the unavailable automatic classification once per connection.
  *Measured 2026-10-07*: the declared hold's one
  teleport ten blocks up was followed, every run, by that correction (`moved too quickly! 3.0,12.1,3.0`),
  and counting it voided the hold a tick after it began.
- **Each intent remembers the count it began at** `[V]`: the dismount window
  (`EntityDummy.keepDismountedPilotOnDeck`, `dismountTeleports`), the pending seed
  (`PendingSeed.teleports`, plus the mount it was made on, `ridingAtInstall`), and a declared hold
  (`DeckHold.Hold.presenceTeleports`, taken at installation and advanced after its own one teleport).
  A declared hold also remembers the actual player body, world, dimension and mount; validity is
  checked before capture completion, unresolved fall protection or resolved placement. A different
  presence ends it as VOID; an invalid declared target is not offered to fresh admission.
- **An ended pending slot absorbs its re-sends** `[V]`: the server allocates an increasing request
  sequence on the actual player body. `PacketDeckCapture` carries that sequence and the recipient's
  entity id and dimension. Both senders retain the sequence for the whole declared/dismount intent;
  a packet for another entity id or dimension is discarded before it can install a client intent.
  The client's latest slot (`PendingSeed.ended`) stays for that body's lifetime in the world, including
  after EXPIRED. An equal sequence is a copy, an older one is obsolete, and only a larger one starts
  a new intent. Active copies keep the original epoch and streaming deadline, and may retry
  application with newly available data; neither reception nor repeated stale movement extends
  that deadline. Both server senders have bounded windows. A terminal slot is never reopened.
  Handled terminal
  decisions are reported through `DeckBoarding.noteSeedOutcome`; the window's through
  `EntityDummy.noteWindowEnded`.
  A zero-health body is voided before application, even before vanilla raises `isDead`. Its ended
  slot stays on that old body until the body goes away, so queued re-sends cannot create another
  terminal outcome. The world's slots hold weak body references and look up the exact object;
  `Entity.equals` compares the numeric id vanilla reuses on respawn and cannot identify a presence.
  A new request replacing an unfinished slot records its cancellation before installing the new one;
  `finishPendingSeed` marks those cancellations only if the old slot has not ended already.
  `DeckBoarding.onWorldUnload` handles the outgoing client world's Forge unload event and ends
  its still-active slots as VOID before that world is discarded. Already ended slots gain no
  second outcome; a request installed in the next world has its own lifetime.
- **The declared hold teleports once** `[V]` (`DeckHold.onPlayerTick`, `Hold.pinned`), and while the
  client's restore seed waits for its craft the client keeps the body still
  (`DeckBoarding.holdStillForRestore`, asked from `DeckFrameTick.updateLocalPlayerLiving`).
- **Accepted movement declares its actual owner** `[V]`: `DeckMovementPacket` carries nullable
  deck-owner UUID independently of substrate contact; null means WORLD for accepted unmounted
  movement, while vanilla's rider path retains MOUNT ownership. The client records it when
  handing any movement variant to its handler. The client body remembers its last sent declaration;
  MixinClientMovementOwnerReport makes the ordinary position report due on an ownership change,
  including a stationary body. `aStationaryDeckOwnerIsPublishedOnItsFirstMovementPass` measures
  unchanged position, look and ground with a fresh vanilla report age, then requires publication
  in the first ownership-change pass and the same owner at the matching server receipt. Dropping
  the report trigger reproduces its first-pass assertion; the along-deck teleport alone did not.
  `MixinNetHandlerDeckMovementBound` recognizes vanilla
  acceptance at its sole `lastGoodX` write and reconciles the owner only after the deck bound accepts.
  Rejected packets and packets waiting on a teleport acknowledgement cannot publish ownership.
  `aWildClientSideStepOnADeckNeverBecomesADeclaredPosition` also sends WORLD in the actual
  wild-step packet while the body belongs to its deck. The exact server receipt retains its
  previous accepted declaration and episode; publishing the rejected header reproduces its verdict.
  The actual body keeps the latest accepted declaration, so WORLD cannot be overwritten by spatial
  re-admission on the next server update. A named client deck is still checked against admission;
  an intent awaiting a different craft does not itself own the body. A declared hold reports TAKEN
  only when accepted client ownership and the server's actual episode both name its own craft.
- **A declared end names the request actually removed** `[V]`:
  ordinary terminal paths use `DeckHold.endHold`, which records only a nonempty removal;
  destruction records the iterator's removed hold through the same diagnostic endpoint.
  `Holds.install` removes and records the old request before publishing its successor;
  `Holds.releaseHold` records only a request it actually removed. Both use the removed hold's
  body-owned `captureIntentSequence`, so an old end cannot be mistaken for its successor's.
  `DeckHold.noteIntentStarted` / `noteIntentEnded` emit DEBUG diagnostics; the test observers read
  their typed arguments and the body's actual capture ship. An empty removal adds no end.

## Known violated

| clause | the distance to the design | where |
|---|---|---|
| HOLD-2 (remaining evidence) | declared holds validate presence before their first pin. Unresolved foreign-teleport, death, dimension and new-mount paths and the resolved pre-first-pin teleport window are pinned below; replacement body and a crossing's legitimate synchronous rearm after its own transfer still need native evidence | `DeckHold.Hold.stillFor`, `DeckHold.onPlayerTick` |
| HOLD-4 | declared endpoints record the removed request's identity through one diagnostic endpoint. Replacement/release, real/empty logout and unresolved declared expiry have native scenarios; full per-intent evidence across capture, excluded state, teleport and ship destruction is still incomplete | `DeckHold.endHold`, `DeckHold.noteIntentEnded`, `MixinDeckHoldEvents` `[V]` |
| HOLD-4 (pending-seed remainder) | death, request replacement, expiry/re-delivery and client world unload have native end-once evidence. Current game-thread senders validate the body before emission, and connection/task ordering places an earlier seed before respawn; a reused numeric entity id alone is not that guarantee. The remaining presence-transition matrix still needs native evidence | `DeckBoarding.PendingSeeds`, `PacketDeckCapture`, `DeckHold.onPlayerTick`, `EntityDummy.keepDismountedPilotOnDeck` |
| HOLD-4 (dismount window) | current-rider, lost-seat, direct death and world-removal callbacks close an active window through the same guarded endpoint, which records its request identity, outcome and reason. Presence invalidation is checked before expiry; the elapsed window reports TAKEN only for a capture by its own craft. Native end-once evidence across these terminal regions remains incomplete | `EntityDummy.keepDismountedPilotOnDeck`, `EntityDummy.endWindow`, `EntityDummy.setDead`, `EntityDummy.onRemovedFromWorld` `[V]` |
| HOLD-1 | owner edges are recorded for DECK (`deck_entered` / `deck_released`, test seams) and MOUNT (`mount` / `dismount`, test mixins); WORLD has no edge of its own (it is the absence of the other two), so an edge is complete only as a pair | `DeckFrameTick.noteEntered` / `noteReleased` `[V]` |
| HOLD-1 (overlapping fields) | an existing craft episode retains its ship id; fresh acquisition takes the first eligible candidate, with a declared craft tried first. Craft/craft server retention is pinned below. The general world/craft field-host selector and client overlap behaviour remain unpinned | `DeckFrameTick`, `DeckFrameTick.admissionFor`, `VSBridge.shipIdsAt` |
| HOLD-5 (first movement after pending expiry) | Explicit movement ownership replaces spatial inference, and accepted WORLD persists between packets. Late loading and old-copy completion are pinned below. The common block-cell field query is written; loaded-client refusal, pending restore across missing chunk data and first active/inactive emitter state have native positives and reproduced fault controls. Broader regression is pending; full geometric and host reconciliation is unfinished | `DeckFrameTick.acceptClientOwner`, `DeckFrameTick.updatePlayer`, `MixinNetHandlerDeckMovementBound`, `DeckBoarding.craftFieldReaches`, `DeckFrameTick.holdSeeded` |

Already realised, and the evidence the clauses are buildable: a deck adopts a result write and
re-derives its frame from it (C30 ENT-4, pinned by `aTeleportAlongTheDeckIsWhereTheDeckHoldsHimFromThen`);
a deck releases a body teleported out of its region (C8 CREW-C4, `leftShipRegion`); a seed already
taken is not re-applied by a re-send (`Episode.seedAnchored`); the declared hold ends when the body is
held on its OWN craft on both sides, established by accepted movement ownership and the actual
server episode (`DeckHold.onPlayerTick`).

## What pins it today

| clause | pinned by | tier |
|---|---|---|
| HOLD-1 (craft/craft overlap, incoming host) | `VSLivingBodyOnADeckTest#aSecondDeckAtTheSameFeetDoesNotStealAnExistingHold` — both floors support the same body; every held update retains its first host | server |
| HOLD-1 (craft/craft overlap, initial tie) | `VSLivingBodyOnADeckTest#aBodyFirstMeetingTwoDecksKeepsTheHostItInitiallyChose` — either initial host is allowed, then retained | server |
| HOLD-2 (dismount window + pending seed) | `VSDeckCaptureAndDismountTest#aPilotTeleportedAwayRightAfterStandingUpIsNotPutBackOnHisDeck` | client |
| HOLD-4 (dismount window, foreign teleport) | `VSDeckCaptureAndDismountTest#aPilotTeleportedAwayRightAfterStandingUpIsNotPutBackOnHisDeck` — one VOID outcome names the actual request delivered to the client; wrong classification and wrong identity are witnessed red. Its older physical no-retake verdict remains separately qualified by `NotYetRed` | client |
| HOLD-4 (dismount window, engine removal) | `VSDeckCaptureAndDismountTest#aRemovedMountEndsItsActiveDismountRequestOnce` — foreign engine removal on a live window, followed by actual world removal, records one VOID for the outgoing request; missing, duplicate and wrong-identity endings are witnessed red | client |
| HOLD-2, HOLD-4 (dismount window, same-pilot remount) | `VSDeckCaptureAndDismountTest#reoccupyingTheSeatVoidsItsOldDismountRequestOnce` — an engine remount during the active window ends the outgoing request once as VOID and preserves client mount ownership; missing/wrong/duplicate ends and cleanup undoing the mount are witnessed red | client |
| HOLD-4 (dismount window, another occupant) | `VSDeckCaptureAndDismountTest#anotherOccupantEndsTheFormerPilotsActiveWindowOnce` — an armour stand takes the empty seat during the active window; the old request ends once as VOID, the exact new passenger keeps the seat and the old client pilot remains unmounted; missing/duplicate endings and old-pilot reclamation are witnessed red | client |
| HOLD-4 (dismount window, successful capture) | `VSDeckCaptureAndDismountTest#aSuccessfulDismountWindowEndsItsDeliveredRequestOnceAsTaken` — one TAKEN names the delivered request and agrees with the body's actual same-craft deck owner; broken owner handoff, repeated end and wrong identity are witnessed red | client |
| HOLD-4 (dismount window, excluded state) | `VSDeckCaptureAndDismountTest#enteringElytraFlightEndsTheActiveDismountRequestOnceAsRefused` — vanilla's flight setter supplies an external state transition at a live step; one REFUSED/excluded names the delivered request and stays terminal for another full window; wrong outcome and repeated endings are witnessed red. This mechanics test does not prove the elytra input frontend | client |
| HOLD-4 (dismount window, expiry) | `VSDeckCaptureAndDismountTest#walkingOffTheDeckLetsTheDismountRequestExpireOnce` — ordinary forward input takes the client onto and off its deck; the server is unheld when the window ends, and one EXPIRED names the delivered request; falsely reporting TAKEN is witnessed red | client |
| HOLD-2 (unresolved declared hold) | `VSCrewRelogPersistenceTest#aForeignTeleportVoidsAnUnresolvedDeclaredHold` — a real foreign teleport ends the active unresolved intent as VOID | client |
| HOLD-2 (same-point foreign server request) | `VSCrewRelogPersistenceTest#aForeignTeleportToTheSamePointVoidsAnUnresolvedDeclaredHold` — vanilla teleport-to-self atomically names the same coordinates; the new request ends the old unresolved intent | client |
| HOLD-2 (same-target foreign client request) | `VSCrewRelogPersistenceTest#aForeignTeleportToThePreviousClientTargetVoidsAPendingRestore` — a stable world-floor target, an unresolved client restore and a second ordinary teleport to that target; the request ends as VOID | client |
| HOLD-2 (automatic-response exemption while restoring) | `VSCrewRelogPersistenceTest#aDeclaredHoldPutsHimOnItsDeckPointByOneTeleport` — the client still applies the restore under vanilla movement correction; witnessed with false automatic classification and a dropped origin record | client |
| HOLD-2, HOLD-7 (unresolved declared hold, new mount) | `VSCrewRelogPersistenceTest#aNewMountVoidsAnUnresolvedDeclaredHold` — the player remains on the actual boat with no surviving declared intent | client |
| HOLD-2 (unresolved declared hold, death) | `VSCrewRelogPersistenceTest#deathVoidsAnUnresolvedDeclaredHold` — zero health ends the intent as VOID; cleanup uses the real death screen's respawn and verifies a living body | client |
| HOLD-2 (unresolved declared hold, foreign dimension) | `VSCrewRelogPersistenceTest#aForeignDimensionTransferVoidsAnUnresolvedDeclaredHold` — a real dimension transfer ends the intent as VOID, with the destination body free of it | client |
| HOLD-2 (resolved declared hold, before first pin) | `VSCrewRelogPersistenceTest#aForeignTeleportBeforeItsFirstPinVoidsAResolvedDeclaredHold` — the actual resolved target is installed, then a foreign connection teleport occurs before the first player tick | client |
| HOLD-2, HOLD-4 (pending seed, death and re-send) | `VSCrewRelogPersistenceTest#aPendingRestoreSeedEndsOnceWhenItsPlayerDies` — a real request ends as VOID on zero health; copies do not duplicate its outcome; the respawned body opens and ends its own request independently | client |
| HOLD-4 (unfinished pending seed, replacement) | `VSCrewRelogPersistenceTest#aNewPendingRestoreEndsTheUnfinishedOneItReplaces` — the old request ends before its successor waits; a late copy of the old request cannot replace the successor | client |
| HOLD-4 (pending seed, expiry and re-delivery) | `VSCrewRelogPersistenceTest#anExpiredPendingRestoreDoesNotStartAgainWhenItsRequestIsDeliveredAgain` — an expired request stays ended after actual re-delivery; a new request for the same craft can wait and end separately | client |
| HOLD-4 (pending seed, world unload) | `VSCrewRelogPersistenceTest#aPendingRestoreEndsOnceWhenItsWorldUnloads` — a real reconnect ends the outgoing world's live request; after a fresh request expires, another reconnect cannot add a second terminal outcome | client |
| HOLD-4 (declared replacement and explicit release) | `VSCrewRelogPersistenceTest#aDeclaredIntentEndsOnceWhenReplacedAndWhenExplicitlyReleased` — the old request has one cancellation, its distinct successor remains live until released, and a repeated release adds no second outcome | client |
| HOLD-4 (declared logout, occupied and empty) | `VSCrewRelogPersistenceTest#aLogoutEndsOnlyTheDeclaredIntentItActuallyRemoves` — a real outgoing request ends once as VOID with its own identity; a second real logout without an intent records no imaginary end | client |
| HOLD-4 (declared expiry) | `VSCrewRelogPersistenceTest#anUnresolvedDeclaredIntentExpiresOnceAndIsNoLongerHeld` — the real window ends its own request as EXPIRED, removes the live intent, and a later release adds no second outcome | client |
| HOLD-2, HOLD-7 (the seed's law) | `DismountPendingSeedTest#aSeedWhoseBodyWasPutElsewhereOrMountedIsVoidAndNeverApplies` | unit |
| HOLD-5 (initial client loading, request still active) | `VSCrewRelogPersistenceTest#aDeclaredRestoreCapturesWhenItsClientCanFinallyLoadTheShip` — real declared hold, observed missing client craft, released initial load, applied restore and matching actual deck owners; delivery beyond expiry and permanent non-acceptance are not covered | client |
| HOLD-4, HOLD-5 (client loads only after expiry) | `VSCrewRelogPersistenceTest#aRestoreThatExpiresBeforeClientLoadingDoesNotLeaveAServerOnlyDeckOwner` — observes the first outgoing movement after expiry and its matching server receipt. Ordinary movement then clears the craft's capture region; after actual late loading, an old copy finishes handling without recapture or a second end. Dropped owner handoff and reopening an ended equal request are independently witnessed red. A legitimate new spatial capture on loading is not forbidden | client |
| HOLD-3 (server: one teleport; client: one application) | `VSCrewRelogPersistenceTest#aDeclaredHoldPutsHimOnItsDeckPointByOneTeleport` (the client's one application); `VSHeldBodyLeavesItsShipThroughAResultWriteTest#aResultWriteThatLeavesTheShipReleasesTheBodyWhereItLands` (server, an item); `VSNonLivingBodyOnADeckTest#aMinecartWrittenOffItsDeckByATeleportKeepsTheWrite` (server, a minecart through its own `setPosition` override) | server; client |
| HOLD-6 (the restore seed keeps the body still) | the relog scenarios of `VSCrewRelogPersistenceTest` (they read his position across the return) | client |

The complete HOLD-1 owner-edge stream, HOLD-5 beyond the initial-loading region above,
a voided RESOLVED declared hold and HOLD-6's first
sentence (a click during a hold) remain without direct behavioural pins.

## Rulings

- **2026-10-07**, on the draft that carried three questions with recommendations: *"Пиши контракт и делай
  фиксы от него"* (write the contract and make the fixes from it) — taken as the three recommendations:
  - **R1** HOLD-2 voids on EVERY foreign teleport;
  - **R2** the declared hold pins once and leaves the rest to the restore seed;
  - **R3** a mount is in this contract only as an owner (HOLD-7); "is he piloting" stays C9's.
