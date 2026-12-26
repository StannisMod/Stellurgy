---
id: C9
covers: tier-2 ship pilot control — input delivery to the linked flight computer, seat binding & link lifecycle across assembly/placement/destruction/relog/crossing, FA autopilot state
confidence: high
owner-subsystem: none — tier-2 VS integration; code in block/BlockPilotSeat, tile/TilePilotSeat, tile/TileAdvancedFlightComputer, entity/EntityDummy, tile/TileRocketAssemblingMachine, client/KeyBindings, space/CrewTransfer, mixin
see-also: [C8 (crew any-attitude — boarding/aboard-ness; cross-referenced, never restated)]
---

# C9 — Ship control contract (tier-2 ships)

**RATIFIED by the maintainer 2026-07-20** after a clause-by-clause review (rulings R1-R22 are all
the maintainer's). `SHIPCTL-n` are permanent anchors: never renumber, never reuse. **Every fix to
this mechanic names the clause it restores.**

**Terms.** **seat block** = `stellurgy:pilotSeat` (`BlockPilotSeat` + `TilePilotSeat`).
**seat position** = the seat's `BlockPos` in the frame it occupies: WORLD while UNASSEMBLED, ship
SUBSPACE once ASSEMBLED. **mount dummy** = `EntityDummy`, the WORLD-frame entity the player rides.
**the binding** = dummy→seat: `SEAT_POS` via `EntityDummy.setSeatPos` `[V]`; frame is implicit —
whatever the seat had at bind time. The binding's persisted form on the dummy's entity NBT is the
`seatX`/`seatY`/`seatZ` triple — the bound seat's block position, written only while a seat is bound
and restored on load as it was saved, never re-derived from the coordinate
(`EntityDummy.java:590-592` write, `:578-581` read) `[V]`. **the link** = seat→computer: a relative
offset on the seat tile (`TilePilotSeat.linkToFlightComputer`, resolved by `getFlightComputerPos`)
`[V]`, written at assembly and by the build probe; its persisted form on the seat tile's own NBT is
the `afcDx`/`afcDy`/`afcDz` triple — the linked computer's position minus the seat's, recorded on
the pad and invariant under the rigid relocation a crossing applies
(`TilePilotSeat.java:380-382` write, `:390-392` read) `[V]`. **the linked computer** = the `TileAdvancedFlightComputer` at
`TilePilotSeat.getFlightComputerPos()` — the craft's sole command authority. ("The ticking computer"
is retired: ALL AFCs tick, so the phrase denotes nothing on a multi-AFC craft.) **boarding paths**:
P1 = world-frame right-click (`BlockPilotSeat.onBlockActivated`) `[V]`; P2 = probe/subspace
bind. **INPUT** = the momentary per-tick command (the AFC's `pilotInput`). **FA SETTING** =
{flight-assist mode, cruise setpoint} — see SHIPCTL-18. The craft's motion slot (ship-guidance) is
neither: it is an ORDER the pilot hands over and takes back (SHIPCTL-22, SHIPCTL-23) — one that may
carry the craft across worlds, up through the entry, through a jump to a place beyond the next cell and down through a
descent, with nobody at the controls (ship-guidance MECH-GDN-12, -13); the crossings themselves are
decided as for any craft, and the jump is committed through the same gate and key a pilot uses
(hyperdrive MECH-HYP-20) — going through the gate's advisories as a pilot who confirms them does, and
telling a seated pilot each one it went through. Taking the craft back also stops a jump wind-up the order started, and the
pilot's own jump key pressed anywhere on the JUMP leg takes the craft back (SHIPCTL-24).

## Clauses

**Delivery**
- **SHIPCTL-1** `[A][BEH]` On an ASSEMBLED, loaded ship, a seated pilot's input reaches **the computer
  his seat is LINKED to**, and that computer's next tick consumes it. The linked computer is the
  craft's **sole command authority**, and it coincides with the assembly anchor and the durable
  ship-id bearer (`TileRocketAssemblingMachine.java`) `[V]` — the coincidence is
  contractual. Delivery to any other computer, or to none, is a violation **even when a seat-side
  guard reports success while the linked computer's `pilotInput` stays null**.
- **SHIPCTL-2** `[A][BEH]` On an ASSEMBLED ship a non-zero pilot input produces motion **corresponding
  to the input in axis and sign**, within the input-latency window (*tunable*). **Control leg,
  mandatory**: a comparable zero-input window on an otherwise-at-rest ship with no retained FA
  setpoint shows no such motion. The axis +
  sign correspondence holds, but the per-axis MAGNITUDE is geometry+fuel-limited (C10 STAT-7b, a
  per-axis clean authority model); a build that cannot cleanly deliver an axis is WEAK on it, never
  forced to yaw when the pilot presses a linear axis. External ship-on-ship push (VS-level) is
  outside this clause. The magnitude is this hull's clean authority in
  the signed direction (`ship-flight-model` MECH-SFM-08), and a hull with no actuator for an axis
  answers that axis with NO motion — the "control leg" of this clause is then satisfied trivially,
  which is exactly why the clause's positive leg must be arranged on a hull that has the actuators.
- **SHIPCTL-3** `[A][SYS]` A diagnostic of the named instrument family (`[FF-TRACE/*]`, `/stellurgytest` probe
  JSON) reporting the chain "resolved" must compute that report **from the same resolution objects
  the delivery path uses** — never a parallel re-resolution. A resolved-looking report that cannot
  move the ship is a false instrument, itself a defect. FOR: SHIPCTL-2.

**Binding & link**
- **SHIPCTL-4** `[A][BEH]` After any boarding path completes, **exactly one dummy per (world, seat)** is
  bound — enforced at EVERY dummy spawn site (right-click reuse, probes, crew transfer). On an
  ASSEMBLED ship the chain dummy→seat→link resolves the linked computer of that same ship
  (SHIPCTL-7); on an unassembled craft resolution is legitimately absent (SHIPCTL-9). Seat identity
  = the `TilePilotSeat` tile the binding resolves to in the seat's CURRENT frame; a binding
  resolving no seat tile is itself a violation.
- **SHIPCTL-5** `[A][BEH]` The binding and the link name the seat **at the coordinates and in the frame
  it currently occupies**, across **EVERY craft relocation**: (i) the world→world lift-gap
  translation (`assembleRocket`) `[V]`, (ii) the world→subspace relocation in the same method `[V]`,
  (iii) any future disassembly (SHIPCTL-13). A PRE-lift binding re-expressed for (ii) alone is off
  by the lift — a violation. Re-expression may be achieved by REBINDING (the crossing does,
  `CrewTransfer.java` `[V]`) — the clause pins the OUTCOME, not the mechanism.
- **SHIPCTL-6** `[A][BEH]` At most one dummy is bound to a seat at a time, and a riderless dummy never
  writes a **non-null** input to a flight computer — the single sanctioned riderless write is the
  **one-shot release** (clearing its own linked computer's input on the dismount edge,
  `EntityDummy.java` `[V]`), and it never overrides input attributable to a currently-seated
  pilot of the same computer.
- **SHIPCTL-7** `[A][BEH]` The control chain never resolves a seat, dummy or computer of a **different
  ship**; ship identity is the **durable ship id**. A proximity reseat is a breach; **ruling
  R12: a world-distance fallback in `isPilotOf` is a breach** — the exact-binding leg
  (`TilePilotSeat.java`) is the only legitimate resolution.

**Assembly stage**
- **SHIPCTL-8** *(R1)* `[T][BEH]` A player who boards BEFORE assembly STAYS SEATED and controls the ship
  IMMEDIATELY after a successful assembly — no re-seat. "Immediately" runs from the physics object
  going live. Aboard-ness is CREW-C1/C4's; this clause owns delivery. Falsifier: the red repro
  `VSPreAssemblyBoardingPilotControlTest` (both cells). Pinned by `VSPreAssemblyBoardingPilotControlTest#aPilotWhoRightClickedTheSeatBeforeAssemblyCanFlyTheShip`, `VSPreAssemblyBoardingPilotControlTest#aPilotBoardedByProbeBeforeAssemblyCanFlyTheShip`
  (he flies it), and `…#aPilotWhoseRebindIsRefusedAMountIsReboundOnceTheWorldTakesOne` (he stays its pilot
  when the world refuses his new mount at first; that method does not fly the ship).
- **SHIPCTL-9** *(R2+R8)* `[T][BEH]` (`VSUnassembledCraftTakesNoOrdersTest`, client, both directions in
  one run) An UNASSEMBLED ship does NOT accept pilot input, and the refusal is
  SURFACED **server-side at mount time**: seating on an unassembled craft answers with an action-bar
  message ("ship not assembled — assemble it to fly"). Feedback for a pilot already seated when the
  craft becomes unassembled is SHIPCTL-13's. Pinned by `VSUnassembledCraftTakesNoOrdersTest#aCraftThatNeverBecameAShipTakesNoOrdersFromItsPilot`.
- **SHIPCTL-10** `[A][BEH]` Across any assembly-state transition (assembly, teardown by crossing,
  destruction, unload), a pilot INPUT tick is at worst **dropped** — no INPUT survives the
  transition or its rider. A non-zero INPUT still steering after key release + transition
  completion is a violation. Motion under a retained FA SETTING is NOT a violation (SHIPCTL-18).
  Pinned by `VSPilotStationDestructionTest#breakingTheOccupiedSeatDismountsThePilotAndHoldsTheShip` for the
  destruction transition only; assembly, crossing and unload have no test of this clause.

**Independence axes**
- **SHIPCTL-11** `[A][BEH]` Every clause holds at any attitude the ship can OCCUPY (upright through
  fully inverted; exactly-180° is arranged by free spin — the controller cannot be commanded into
  the axis-angle singularity) and at any velocity within the controllable envelope. Attitude and
  velocity are never legitimate discriminators.
- **SHIPCTL-12** `[A][BEH]` Every clause holds at any world position at which the ship is LOADED and
  physics-ticking in a flyable world — in particular **away from its assembly site** (where a bind-time coincidence would mask a defect)
  and **after arbitrary translation/rotation since binding time** (staleness across motion is the
  real second axis). Carve-outs by design: the hyperspace park ignores flight input (transit
  contract's domain); entry/descent trigger bands behave per their own contracts.

**Lifecycle**
- **SHIPCTL-13** `[PLANNED][BEH]` *(R3+R15; PRECONDITIONED — no tier-2 disassembly mechanic exists yet)*
  WHEN disassembly exists: disassembling with a seated pilot leaves him SEATED on the now-loose
  seat; at the disassembly moment he receives a message ("ship disassembled — controls offline");
  while unassembled his input is refused (SHIPCTL-9 semantics); re-assembly restores control with
  no re-seat. The binding follows the seat into the world frame (SHIPCTL-5 (iii)).
- **SHIPCTL-14** *(R4+R13+R14)* `[T][BEH]` Destroying an occupied pilot seat — or the linked computer —
  by any cause outside a crossing's own cut: the rider is dismounted (frame handling is CREW-Cn's),
  the seat's bound dummy is removed, and within a bounded window the computer's INPUT and the FA
  **setpoint** are zeroed — the ship reverts to unmanned station-hold (never a runaway). The FA **mode** is retained. On AFC destruction the pilot receives a
  "flight computer destroyed" message. Pinned by
  `VSPilotStationDestructionTest#breakingTheOccupiedSeatDismountsThePilotAndHoldsTheShip`,
  `VSPilotStationDestructionTest#breakingTheLinkedComputerDismountsThePilotAndNeverThrusts`.
- **SHIPCTL-15** *(R5+R16)* `[T][BEH]` Right-clicking a pilot seat whose dummy carries a DIFFERENT
  passenger does not mount and answers with an action-bar message naming the occupant. Occupied
  refusal takes precedence over the SHIPCTL-9 message — exactly one message per click. Self-click:
  silent no-op. Pinned by `VSPilotSeatMountMessagesTest#theSeatAnswersTheClickerInsteadOfFailingSilently`.
- **SHIPCTL-16** *(R6+R18+R19)* `[T][BEH]` A pilot who logs out seated logs back in SEATED (CREW-C14)
  **with a working control chain** — held input moves the ship within a bounded window, no re-board
  — on planet-side and slot-cell ships ALIKE. If the seat was TAKEN while offline, the occupant
  keeps it; the returner is restored STANDING aboard with a message — never two dummies on one
  seat. A mid-transit relog restores control ON ARRIVAL. Pinned by `VSPilotSeatRelogControlTest#aPilotWhoRelogsSeatedKeepsControlOfHisShip`, `VSPilotSeatTakenWhileOfflineTest#aSeatTakenWhileThePilotWasOfflineStaysWithTheOccupant`, `VSMidTransitRelogControlTest#aPilotWhoRelogsMidTransitRegainsControlOnArrival`.
- **SHIPCTL-17** *(R7+R17)* `[A][BEH]` Across any per-ship crossing with a seated pilot: a GRANTED
  crossing ends, after settle, with **exactly one** binding for that player to the SAME seat
  (re-identified by its AFC-link offset), expressed in the seat's current frame, and his still-held
  or next input reaches the arrived ship's linked computer. The pre-crossing binding OBJECT need
  not survive (outcome-pinned). A REFUSED crossing leaves the pilot SEATED with a message — capture
  only after the grant. The only permitted non-seated end state is the surfaced abandoned-settle.
- **SHIPCTL-18** *(R9 STRONG + R14 boundary)* `[V][BEH]` **FA state is a SETTING, not an INPUT, and it is
  the unmanned MODE SWITCH.** Pinned by
  `VSShipUnmannedCruiseTest#aDismountedPilotsShipKeepsCruisingAndSurvivesRemount` for FA ON (keeps cruising, the
  setting comes back on re-mount); the FA OFF fall has no test.
  On a VOLUNTARY dismount the INPUT is released (the SHIPCTL-6 one-shot)
  and the SETTING is retained **and keeps EXECUTING**:
  - **FA ON** — an unmanned ship with a non-zero retained setpoint KEEPS CRUISING at it; a zero
    setpoint degenerates to station-hold (hover). Only a craft whose hold is ARMED does either: the hold
    is armed by a pilot flying it (or a cruise commanded through its computer) and disarmed on touchdown
    (SHIPCTL-21), so a craft only built, or parked on the ground, is released like FA OFF.
  - **FA OFF** — the craft is **RELEASED and FALLS**. Only the linear command is dropped; attitude
    hold remains, so it falls flat rather than tumbling.

  A re-mounting pilot receives the saved SETTING back — never a reset-from-live-velocity. Destruction
  (SHIPCTL-14) zeroes the setpoint; the mode survives.

  > **FOR (maintainer ruling 2026-08-17):** *«Непилотируемый корабль в FA — висит… Без FA должен
  > падать»* (an unpiloted ship in FA hangs; without FA it must fall). FA is the discriminator: falling
  > with the assist off is the intended behaviour, not a coasting-hover defect. A craft nobody has
  > ever flown is simulated like any other: physics is enabled whether or not it has ever been flown
  > (a craft returning from its tick before physics is switched on would neither hold nor fall).
  >
  > `[V]`: `TierTwoCraftFlightModelGroupTest#flightAssistDecidesWhetherAnUnpilotedCraftHoldsOrFalls`
  > pins BOTH directions in one run — held with FA on (the control, asserted first), released with
  > FA off.
- **SHIPCTL-19** *(R20+R21; the placement door R10/R11 does not guard — repair when the slot is
  empty, refusal when it is filled)* `[A][BEH]` Control blocks placed on an ASSEMBLED ship: **(a)** an
  AFC placed on a ship with no live linked AFC is a REPAIR — connected, restoring the SHIPCTL-1
  coincidence invariant; placed while a live linked AFC exists — **refused with a message**. A
  second AFC aboard is an UNCONSTRUCTIBLE state. **(b)** a pilot seat
  placed on a ship with NO pilot seat **auto-links** (the replacement path after SHIPCTL-14); a
  second seat's placement is refused with a message. R10/R11 hold for the ship's LIFETIME. **(c)**
    Mid-flight building of non-control blocks is OUT of scope. A powered complete AI core occupies
    the same control-station slot; starving or destroying it permits seat replacement, and the new
    seat blocks that core from resuming merely because its power returns (ship-drivers MECH-DRV-04).
- **SHIPCTL-20** `[T][SYS]` A RIDERLESS mount dummy whose seat no longer stands removes itself, on the
  server, on its own tick — whatever took the seat away, including a discarded ship whose chunks are
  deleted and whose blocks are therefore never broken. Its seat stands while the bound seat position
  holds a seat block, or — that position not loaded — while it lies in the shipyard under a REGISTERED
  ship (unloaded, and coming back); an unbound dummy's seat is the block it sits in (`EntityDummy`).
  A RIDDEN dummy is not removed for a seat that no longer stands: across an assembly the pilot rides a
  stale mount bound to vacated coordinates until the rebind moves him off it
  (`CrewTransfer.rebindAcrossAssembly`; such a mount was bound under no ship). A dummy bound under a ship
  that has no live registry record IS removed, ridden or not, its rider set down where it stands: a
  discarded ship's claim goes to the next ship, whose seat can stand at the same coordinate, and the
  mount re-glued to it would carry the rider aboard a ship he never boarded. A crossing takes its crew
  off their mounts before it cuts (`CrewTransfer#capture`), so no live crew rides such a mount. The
  block's own `breakBlock` remains the immediate path for a broken seat (SHIPCTL-14). It is vanilla's
  idiom for an entity bound to a block: a hanging entity checks its surface (`EntityHanging.onUpdate`),
  a sleeping player his bed (`EntityPlayer.isInBed`). Pinned by
  `VSPilotSeatDummyReuseTest#aRiderlessDummyWhoseSeatWentWithItsShipRemovesItself` (the riderless mount)
  and `TierTwoCraftFlightModelGroupTest#aRiderOfADiscardedCraftIsNotCarriedIntoTheNextCraftOfItsClaim`
  (the ridden one, seen through the next craft's mass). FOR: maintainer ruling 2026-10-14, *"EntutyDummy
  рядом с игроком можно оставить как требование, но чистить надо как-то автоматически"* (the dummy near
  the player may stay a requirement, but it must be cleaned up automatically), and the choice of the
  dummy-side check the same day (*"1"*).
- **SHIPCTL-21** `[T][BEH]` **A craft resting on the ground asks nothing of its engines.** While the world
  carried the craft in the last physics step (a floor under it pushed, or held it standing within the step's
  skin while the craft moves with it by the rest bound — `valkyrienskies` MECH-VSK-17, INV-VSK-28), it
  moves no faster than two steps of free fall, and the command it flies asks for no velocity, no push and
  no turn (exact zeros — the hold's zero setpoint, a released craft's attitude hold, a seated pilot's idle
  input; a push carries no velocity — a throttle, not a speed — so idleness asks the thrust too),
  the controller applies no force and no torque, so a metered craft parked on its pad keeps its propellant —
  nobody aboard or a pilot seated with no throttle alike. That observation is also TOUCHDOWN: it disarms the
  unmanned hold (SHIPCTL-18), so a parked craft whose ground gives way falls instead of catching itself in
  mid-air; a seated pilot re-arms it. Any command that asks for motion is flown as before, and a probe's
  bring-up command is flown exactly as written. Pinned by
  `TierTwoCraftFlightModelGroupTest#aParkedCraftWithNobodyAboardKeepsItsPropellant`,
  `TierTwoCraftFlightModelGroupTest#aParkedCraftWithAnIdlePilotKeepsItsPropellant`,
  `TierTwoCraftFlightModelGroupTest#aParkedCraftToldToClimbSpendsPropellantAndLifts` (the velocity half of
  "asks for motion") and `TierTwoCraftFlightModelGroupTest#aCraftCarryingItsAscentBillCrossesTheLineAndOneShortOfItDoesNot`
  (its push half — Flight Assist off, a held throttle), and its substrate half by
  `CollisionLawsTest#aHullHeldAtItsSupportsSurfaceIsCarriedAndOneFallingOntoItIsNot`.
  REGIONS: `nobody aboard`, `pilot seated idle`, `climb`.

  > **FOR (maintainer ruling 2026-10-19)** — the hold arms at the pilot's first command and disarms on
  > touchdown; while a craft rests on support, Flight Assist asks for nothing (the ruled option, recorded as
  > given in English); and, on how a released ship is kept from creeping on the ground, *"И починку в VS
  > тогда"* (then the fix in VS too) — physics stays on, the substrate's terrain contact gets a resting
  > regime (`valkyrienskies` INV-VSK-14/15). Before it, a craft fuelled on its pad emptied its tanks holding
  > a hover against the ground: about 850 kg/s for a one-seat craft at one gee.
- **SHIPCTL-22** `[T][SYS]` A pilot input that ARRIVES at the flight computer takes the craft back
  from its motion slot (ship-guidance MECH-GDN-01): the slot empties, whatever it held — an active or a
  refused intent — and nothing in it resumes when he lets go; a pilot LEAVING (the null input of the
  one-shot release) takes nothing back (`TileAdvancedFlightComputer#setPilotInput`). FOR: maintainer
  2026-09-04, *"если пилот и ИИ пытаются писать в одну систему, значит ранее пилот отдал ИИ эту систему.
  теперь он вернулся и управление снова его, ИИ больше не должен пытаться управлять этой системой."*
  (if the pilot and the AI both try to write one system, the pilot handed it over earlier; now he is back
  and control is his again, and the AI must stop trying to control it). Pinned by
  `test/unit/MotionGuidanceLawsTest#aPilotsInputTakesTheCraftBackAndNothingResumes`, and in a running
  game mid-climb — the slot empties under the pilot's input and, when he lets go, stays empty while the
  craft stops climbing — by
  `test/server/VSShipAutoTakeoffTest#aPilotsInputMidClimbTakesTheCraftBackAndLettingGoResumesNothing`.
- **SHIPCTL-23** `[T][BEH]` The seated pilot's auto-takeoff key, on a craft on a planet's surface, hands
  its motion slot ONE order — `GO_TO` the orbit of the body whose surface that world is (ship-guidance
  MECH-GDN-11) — and nothing else climbs the craft: no branch of the flight computer flies a take-off of
  its own. Pressed while the slot flies that very order, it takes the craft back (the slot empties);
  pressed after it was refused, it issues it afresh; in space or hyperspace it does nothing
  (`TileAdvancedFlightComputer#toggleAutoTakeoff`). A take-off is therefore an order like any other: it
  rides a crossing, a pilot's input ends it for good (SHIPCTL-22), and it does not resume when he lets
  go — the climb that used to resume is gone. FOR: maintainer 2026-10-21, *"Авто-взлёт — это
  GO_TO(орбита) - да. Так это изначально и думалось"* (auto-takeoff is GO_TO(orbit), yes; that is how it
  was meant from the start). Pinned by
  `test/server/VSShipAutoTakeoffTest#theTakeoffKeyClimbsTheCraftIntoSpaceWhereItHoldsInOrbit`, and from
  the client's own key by
  `HelmControlsClientGroupTest#hisAutoTakeoffKeyHandsTheCraftTheOrbitOrderAndTakesItBack`.
- **SHIPCTL-24** `[T][BEH]` The jump key pressed anywhere on an order's JUMP leg takes the craft back
  as a pilot input does (SHIPCTL-22), including before a wind-up starts or after the gate declines:
  the slot empties, and the order asks for no jump again (`TileAdvancedFlightComputer#onJumpKey`).
  The press keeps its ordinary manual effect: a running wind-up stops; otherwise the manual gate is
  asked. A wind-up it starts belongs to the pilot. FOR: maintainer 2026-11-04, *"по рекомендациям"*,
  accepting reclaim throughout the jump leg; SHIPCTL-22 governs ownership. Tests:
  `test/server/MotionIntentGroupTest#thePilotsJumpKeyDuringTheOrdersWindUpTakesTheCraftBack` and
  `#thePilotsJumpKeyBeforeTheOrdersWindUpTakesTheCraftBack`; the manual effect from the client's own
  key by `HelmControlsClientGroupTest#hisJumpKeyWithNothingArmedIsRefusedAtTheHelm` (the gate asked,
  nothing armed) and `…#hisSecondJumpPressDuringTheWindUpAbortsIt` (a running wind-up stops).

- **SHIPCTL-25** `[T][SYS]` **A ridden seat mount is never surrendered to a terrain chunk's unload.**
  When a chunk unloads while a non-dead `EntityDummy` carrying passengers (or a non-dead entity riding
  a dummy) sits in one of that chunk's entity lists, the mount and its riders stay in the world's
  `loadedEntityList` and id lookup, are removed from the unloading chunk's own entity set before
  `world.unloadEntities` and before that chunk's NBT is saved, keep their `addedToChunk` set so the
  world's entity-loop tick and passenger gates still admit them while no chunk lists them (`SHIPCTL-27`),
  and keep their ride links and entity ids
  (`entity/EntityDummy.java:623-634`, `entity/EntityDummy.java:641-647` `[V]`). The chunk-unload
  hand-off is redirected to that filter with `require = 1`
  (`mixin/MixinChunkUnloadKeepsRiddenSeats.java:28-34` `[V]`), so neither vanilla's
  `unloadedEntityList` drain nor a Forge dormant-chunk reload before that drain can detach a rider
  from his mount or spawn a second bound dummy from the chunk's saved `Entities` NBT; a riderless
  dummy unloads normally. Pinned by
  `test/server/VSPilotSeatDummyReuseTest#aRiddenSeatMountStaysWithItsRiderAcrossChunkUnload`.

- **SHIPCTL-26** `[T][SYS]` **A seat mount dummy ticks on the world's entity loop even outside vanilla's
  loaded-area square.** On every side, a non-dead `EntityDummy` is admitted past
  `World.updateEntityWithOptionalForce`'s `canUpdate` gate through Forge's `EntityEvent.CanUpdate`
  (`event.setCanUpdate(true)`), so `isAreaLoaded(±32, 0, ±32)` failing never withholds its tick
  (`space/SpaceEventHandler.java:623-627` `[V]`; subscribed on `MinecraftForge.EVENT_BUS` at
  `Stellurgy.java:1752-1754` `[V]`). Because both vanilla player loops skip a riding player
  (`WorldServer.tickPlayers`, `World.updateEntities`), vanilla's passenger loop at the end of a mount's
  `updateEntityWithOptionalForce` is the only server path that reaches `EntityPlayer.updateRidden`, which
  is the only server dismount of a sneaking rider. With this admission the mount's `onUpdate` (seat-gone
  retirement, seat glue, dismount window, riderless input release and telemetry) and that passenger loop
  run on every server tick while `addedToChunk` holds. Dead dummies keep vanilla handling. Pinned by
  `test/server/VSPilotSeatDummyReuseTest#aSeatDummyTicksOnTheServerLoopWhenItsAreaIsNotLoaded`.

- **SHIPCTL-27** `[T][BEH]` **A ridden seat mount and its rider keep ticking on the client after their
  client chunk unloads.** On the client, unloading the chunk of a non-dead `EntityDummy` and its riding
  player through `WorldClient.doPreChunk(cx, cz, false)` (which removes the chunk from `chunkMapping`
  via `ChunkProviderClient.unloadChunk` after `chunk.onUnload`) leaves the pair in `loadedEntityList`
  under `SHIPCTL-25` with `addedToChunk` still set (`entity/EntityDummy.java:623-634` `[V]`). That flag
  is what admits both the mount's own `ticksExisted`/`onUpdate` and its passenger loop — the client's
  path to `EntityPlayerSP.updateRidden` and `CPacketInput` — on `World.updateEntityWithOptionalForce`
  (`World.java:2156`, `World.java:2221-2228` `[V]`, mount `canUpdate` admitted by `SHIPCTL-26`); the
  riding player is skipped by the outer loop (`World.java:1910-1915` `[V]`). Pinned by
  `VSRiderKeepsHisMountAtCruiseTest#aSeatedPilotAndHisMountKeepTickingWhenTheirClientChunkUnloads`.

- **SHIPCTL-28** `[T][BEH]` The seated pilot's flight-assist key (N) flips the linked computer's FA
  SETTING (SHIPCTL-18's), decided on the server: the key's edge is gated by the seat's pilot oracle
  (`KeyBindings.java:807-811` `[V]`), crosses as `TilePilotSeat.PACKET_FLIGHT_ASSIST_TOGGLE`
  (`TilePilotSeat.java:49` `[V]`), and the seat's handler inverts the setting on the linked computer
  (`TilePilotSeat.java:300-306` `[V]`). Pressed again it flips it back. The setting he now has
  reaches him as his own flight HUD's assist line — the seat's synced `afcFa` (`TilePilotSeat.java:44`
  `[V]`) rendered by `msg.ff.hud.active` with `msg.ff.hud.fa.on`/`msg.ff.hud.fa.off`
  (`KeyBindings.java:352-355` `[V]`) — so both flips are player-facing through his own screen.
  Pinned by `HelmControlsClientGroupTest#hisFlightAssistKeyFlipsTheShipsAssistSettingAndFlipsItBack`.

- **SHIPCTL-29** `[T][BEH]` A pilot seat linked to NO flight computer is no helm. The link is written
  at assembly or by the build probe only (Terms: `TilePilotSeat.linkToFlightComputer`), so a bare
  placed seat never has one; for its rider the client's pilot oracle answers closed on the LINK half
  (`TilePilotSeat.forShipPilot`, `TilePilotSeat.java:165-168` `[V]`), and none of the command keys
  (flight assist, auto-takeoff, jump) puts a command packet on the wire for it — the refusal
  SHIPCTL-9 pins for a linked-but-unassembled craft, on the gate's other half. The rider stays
  seated: the seat is deaf, not ejecting. Pinned by
  `HelmControlsClientGroupTest#aSeatThatIsNoShipsSeatIsNoHelmForTheCommandKeys`.

## Rulings index (R1-R22, all maintainer, 2026-07-19 / 2026-07-20)

R1 pre-assembly boarding survives (→8) · R2 unassembled refuses w/ feedback (→9) · R3 disassembly
keeps pilot (→13) · R4 seat destroyed: dismount+zero (→14) · R5 occupied: message (→15) · R6 relog
restores control everywhere (→16) · R7 crossing keeps binding (→17) · R8 feedback
server-side at mount (→9) · R9 FA persists, STRONG: unmanned keeps cruising (→18) · R10 multi-AFC
rejected at scan · R11 multi-seat rejected at scan · R12 isPilotOf fallback = breach to remove (→7)
· R13 AFC destroyed = R4 + message (→14) · R14 destruction zeroes input+setpoint, mode stays
(→14/18) · R15 disassembly-moment message (→13) · R16 self-click no-op (→15) · R17 refused crossing
leaves seated (→17) · R18 seat taken offline: occupant keeps (→16) · R19 mid-transit relog: control
on arrival (→16) · R20 AFC placement: repair-or-refuse, (→19) · R21 seat
placement: auto-link-or-refuse (→19) · R22 mid-flight building out of scope (→19c).

## Upstream limits we fly inside (physics mod)

Recorded because the numbers are load-bearing for tuning. The "moving too fast" freeze is not the
reason for the ship cruise cap, which sits five times below it: understand why an upstream limit
exists before treating it as a lever.

| Limit | Value | Where | What it actually binds |
| --- | --- | --- | --- |
| "moving too fast" freeze | `|ω|² > 50000` → **~223 rad/s**, or a non-finite linear or angular velocity; NO linear speed | `PhysicsCalculations.isPhysicsBroken` (vendored VS) `[T]` | Freezes the ship and ZEROES both velocities. A sanity guard on spin, not a speed limit: with Flight Assist off a craft passes 223 blocks/s and flies on (C10 STAT-7a). |
| ship altitude range | the world's `ShipAltitudeBand` (vendored VS): the configured `VSConfig.shipLowerLimit`/`shipUpperLimit` widened by what the server declared for that world, per physics step | `VSBridge.shipYPositionMaximum(World)` / `coverShipAltitudeBand` `[V]` | Hard clamp on pose Y at BOTH ends. Stellurgy declares the cell pose band on every server world as it loads (`SpaceSubsystemEvents.onWorldLoad`); a ship can never pass either end under thrust. Held by the WORLD, not by the config statics (which would outlive the server). The floor is load-bearing: the band is centred on the world origin, so half of every cell is below zero — a ceiling-only widen leaves a silent clamp under every descent. |
| player position packet | `\|x\|`, `\|y\|` or `\|z\|` > `3.0e7`, or non-finite | `NetHandlerPlayServer.isMovePlayerPacketInvalid` (vanilla) `[V]` | DISCONNECTS the player — it does not correct him, unlike the "moved too quickly" check beside it, which only snaps him back. It is why the cell pose band is centred rather than shifted. X/Z are additionally clamped by `Entity.setPositionAndRotation` one layer below; Y is not clamped anywhere else, so this is the only thing bounding it. |

**Stellurgy's own cap, for contrast** (`tunable`, not upstream): cruise speed
`TileAdvancedFlightComputer.SHIP_MAX_SPEED` (40 blocks/s, `TileAdvancedFlightComputer.java:244`) `[V]`.
Linear and angular authority are not constants of the computer: they are derived from the hull
(`ship-flight-model`, C10 STAT-1/2).

**What DOES scale with the cruise cap** is collision, not the freeze: the ship advances
`SHIP_MAX_SPEED/20` blocks per physics step. **Measured 2026-08-15, and the ceiling is far away.**
The physics mod runs no swept test at all — the narrow phase zeroes its own velocity term under a
performance TODO (`WorldPhysicsCollider.java`), so detection is instantaneous overlap of a block
CENTRE with the ship's AABB grown by 3, sampled once per physics step at a FIXED
1/60 s (`VSConfig.targetTps`; the loop sleeps to hold the rate, so the step never grows under lag).
A wall is therefore seen iff the ship advances no more than its own extent along the motion plus the
two 3-block margins:

> `v_max = 60·(L+6)` blocks/s = `3·(L+6)` blocks/tick, `L` = the ship's extent along its velocity.

**The ship's SIZE is the margin, and the obstacle's thickness contributes nothing** — the opposite of
the "thinner than a collider per tick" rule one expects. Today's 40 blocks/s is 54× under the bound
for a 30-block hull and 9× under even the degenerate `L→0` floor of 360 blocks/s, so collision is not
what is holding this constant down. Two other walls exist and are not speeds: the terrain the collider
reads comes from a cache that goes STALE rather than empty when a chunk is unloaded
(`SurroundingChunkCacheController`), and the pose-Y clamp in the row above.

For the TIER-1 rocket the equivalent question does not arise: a vanilla entity resolves collision
against the swept box (`Entity.move`), and free flight there is bounded by acceleration alone
(INV-RKT-23).

## Witnesses and open breaches

Which test pins which clause, and what is still violated.

- **SHIPCTL-8** `[T]`, **SHIPCTL-5** owed: the binding is re-expressed across assembly
  (`AssemblyCrewRebind` + `CrewTransfer.rebindAcrossAssembly`; `VSPreAssemblyBoardingPilotControlTest`,
  both cells). SHIPCTL-5 is not pinned there: a wrong re-expression surfaces as the arrangement
  failing (`arrangementFailed` on the REBOUND wait), not as a verdict. The
  rebind queue is the running server's `SpaceSubsystem.crewRebind`, ticked by `SpaceSubsystemEvents`,
  so a rebind pending at server stop dies with that server. Since 2026-10-07 an entry WAITS FOR THE
  CRAFT, not for a clock: it tries `rebindAcrossAssembly` only once the craft its durable id names has
  posted `ShipEvent.FlightComputerLiveEvent` in its dimension
  (`SpaceSubsystemEvents#onFlightComputerLive` → `AssemblyCrewRebind#onFlightComputerLive`); the
  1200-tick give-up still counts from the enqueue, because a refused assembly announces nothing.
- **SHIPCTL-10/14** `[T]`: seat/AFC destruction does not latch input. `BlockPilotSeat.breakBlock` +
  `BlockAdvancedFlightComputer.breakBlock` (dismount rider, remove dummy, message on AFC loss) +
  `TileAdvancedFlightComputer.onControlStationLost` (INPUT + setpoint zeroed, FA mode +
  stationKeeping retained) + `invalidate()` (channels die with the tile). Gated off during
  relocation cuts by `StorageChunk.isRelocationInProgress()`. Pinned by
  `VSPilotStationDestructionTest` (client, both targets).
- **SHIPCTL-18** owed: the unmanned branch EXECUTES the retained FA setting (FA-on + setpoint =
  cruise via `shipVelocityCommand` over an idle input; zero setpoint = station-hold; FA-off =
  released and falls); no zeroing, no re-capture. `VSShipUnmannedCruiseTest` (client) holds FA ON;
  the FA-OFF fall has no test. The hold is gated on `stationKeeping` (armed by a pilot or
  `commandCruise`, cleared on touchdown) — `TileAdvancedFlightComputer#update`, the unmanned branch.
- **SHIPCTL-4** owed: every dummy-producing path (right-click, probes, crossing reseat, assembly
  rebind) reuses the seat's single bound dummy via `BlockPilotSeat.boundDummyAt`.
  `VSPilotSeatDummyReuseTest` (server) observes the probe's own reuse decision, not a production
  spawn site, so it does not pin this.
- **SHIPCTL-7** owed at the harness tier: the world-distance fallback does not exist (exact binding
  only) and every reseat path filters candidate seats by the durable ship id
  (`CrewTransfer.matchSeat(..., expectedShipId, resolver)`). Asserted by `CrewTransferSeatMatchTest`
  (unit); its behavioural `[BEH]` pin is owed on a mechanics/e2e test (or `testIntegration` where the exact production method runs on vanilla registries without mod statics).
- **SHIPCTL-9/15** `[T]`: `BlockPilotSeat.onBlockActivated` — occupied refusal names the occupant
  (wins, one message per click), self-click silent, not-assembled action-bar notice on a successful
  sit (`msg.pilotseat.*`, en+ru). Pinned by `VSPilotSeatMountMessagesTest` (client).
- **SHIPCTL-9's "does NOT accept pilot input" half** `[T]`: the client condition exists once, as
  `TilePilotSeat.forShipPilot` (link AND a live ship resolve), and all eight client readers call it
  (`KeyBindings` ×6, `StellurgyKeyConflictContext`, `ShipFrameCamera`, `FreeFlightHudState`). A
  build-time `linked` flag would not do: a rejected assembly leaves it set forever, so an inert craft
  would be steered, commanded and camera-locked. Pinned by `VSUnassembledCraftTakesNoOrdersTest`
  (client), whose leg 1 is a REAL ship.
- **SHIPCTL-9's R10/R11 door** `[T]`: multi-AFC / multi-pilot-seat builds are REJECTED at scan
  (`MULTIPLEFLIGHTCOMPUTERS` / `MULTIPLEPILOTSEATS`, VS-gated) and again by the assembly itself, for
  every caller (`ShipAssembly#componentRefusal`, one rule). Pinned by
  `VSShipMultiControlScanTest` (server).
- **SHIPCTL-19 — placement implementation, runtime verification owed**: `ShipControlStations#placed`
  rejects duplicate flight computers/seats, links a replacement seat and relinks components after a
  flight-computer repair. The blocks call it from real placement. A powered AI core reserves the
  same slot. `ShipDriversGroupTest#loadedIdleCorePaysAndCanRecoverFromStarvation` exercises real
  seat placement against a live core, capture after starvation and reservation after recharge.
  The same method replaces the computer through real ItemBlock placement, retaining the exact hull
  identity and the captured seat's reservation. Duplicate-computer refusal remains a separate runtime region `[A]`.
- **SHIPCTL-17** `[T]`: capture runs AFTER the entry grant in BOTH crossings — entry
  (`ShipEntryController.requestEntry`: materialize → capture → cut) and descent
  (`DescentController.requestDescent`: landing-resolve → capture → cut). A refusal messages the crew
  through the read-only `Ops.peekCrew`/`CrewTransfer.peek` (no dismount), and a failed cut (null
  anchor, pre-cut) re-seats the already-captured crew back in the source world. Pinned:
  `ShipEntryControllerTest`/`DescentControllerTest` (order + reseat-back, unit) +
  `VSShipEntryClientGroupTest.aRefusedEntryLeavesThePilotSeatedWithAMessage` (client: real pool
  pressure, filled by MEASUREMENT through the `space occupy` probe until the pool answers exhausted;
  refusal message in the pilot's own chat, still seated, still in the launch dim, and its own entry
  ledgering nothing). **Its message leg is currently RED and cannot be reached**: the craft tips over
  and flies sideways, so the orbit line is never crossed and the refusal is never asked for.
- **SHIPCTL-16** `[T]`, all legs pinned: planet-side relog `VSPilotSeatRelogControlTest` (client) —
  held key lifts the ship post-relog; slot-cell post-RESTART control leg —
  `SpaceLoginRestoreClientE2ETest` holds the real vertical-up key on BOTH sides of the restart;
  **R18 seat-taken-while-offline**: `RelogDeckHold.reconcileSeatMount` (login-time dummy
  reconciliation: fold an empty resident, or occupant keeps + returner restored standing via the
  deck hold + `msg.pilotseat.taken` naming him; `CrewTransfer.reseat` occupied branch messages once) —
  pinned by `VSPilotSeatTakenWhileOfflineTest` (client, real offline window via the harness
  `disconnect`/`connect` split); **R19 mid-transit relog**: `CrewTransfer.reseat` re-resolves a
  disconnected rider by UUID — pinned by `VSMidTransitRelogControlTest` (client, incl. post-arrival
  held-key climb). Residual (unpinned): the slot-cell restart-with-taken-seat path's MESSAGE is
  code-shared with the pinned planet-side one but has no e2e of its own.

## Decision command surface

The resident physical driver chooses typed compositions from its own held picture; `ship-decisions`
owns their selection, cadence and audit contracts. The executor is shared with ordinary console
orders. Contact motion uses finite measured geometry and age rather than a live ship/entity query.
Weapon and sensor commands enter their existing console/mode APIs. Host eligibility is checked
again before each command family; an unavailable family is reported, never simulated as success.
The tactical console exposes the ordinary slot commands through its Orders page, including hold,
approach, sensor mode, engagement, classification and an explicitly held route. External archetype
files and additional intent families remain owned by their respective tasks.

Console motion respects the existing physical station reservation: an operator actually seated in
this ship's pilot seat submits through that seat; a ground operator cannot replace motion while a
seat or powered AI core reserves the helm. After starvation releases the core, the same ordinary
console order can be admitted.

The flight computer keeps the command writer per subsystem in `commandWriters`: a complete list
of `subsystem` / `writer` names, saved independently of the retained motion intent. A fresh
uncrewed computer admits its physical autonomous host; a pilot's input takes motion back. The
console's Control page explicitly hands each implemented slot to the pilot or the autonomous
process. Handover discards the previous motion/weapon/sensor command; taking motion back also
aborts that order's jump wind-up and discards its retained cruise input. Sensors become passive
and weapons cease fire. Other slots and the held tactical picture survive. The autonomous
executor reports `NOT_DELEGATED` for a pilot-held family and does not dispatch its writes.
Native console reach, current hardware, fully observed hull blocks and the physical helm
reservation are checked before handover. Weapon handover additionally requires each loaded
console's network command state to be registered: a loaded tile with only an old saved order
is not proof that the order was cleared. Thus the Control page cannot capture a live core's helm
or acknowledge clearing an unobserved weapon command cache.
The packet carries `controlSlot` then `controlWriter` as UTF-8 enum names, decoding bytes without
world access and applying the request on the game thread. The readout includes `commandWriters`
under `picture`, so clients display measured writer state rather than guessing from a sent request.
Implementation: `TileWeaponConsole#changeShipControl`, `TileAdvancedFlightComputer#handCommandTo`,
`ShipIntentCommands#issue`, `ModuleTacticalPicture#renderDelegation` `[V]`.
