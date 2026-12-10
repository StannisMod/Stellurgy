---
id: ship-decisions
owns: [ship/decision/, api/event/DecisionEvent.java]
entrypoints: [DecisionProcess#tick, DecisionProcess#observe]
depends-on: [fire-control-sensor, ship-drivers, ship-guidance]
depended-by: []
contracts: [C9, C5]
confidence: medium — pure selection laws and native host/console mechanics; external encounter authoring is a separate layer
---

## Purpose

The autonomous driver chooses an ordered set of ordinary commands from the installation's own
measured situation. It does not acquire targets or execute flight, weapon or sensor physics.
Policy authoring is a typed data API; an external archetype-file format is a separate concern.

## Contracts

- **INV-DEC-01** [T][SYS] The selector holds only immutable measurement snapshots and policy data.
  Its closed predicates have no identity literal, owner, faction, entity, world or target lookup.
  An opaque contact key may accompany a selected order, but cannot be a predicate operand.
  Authored autonomous routes cannot follow a live subject: fixed destinations and held measurements
  are allowed, while a live-ship route is rejected before the ladder can run, including on load.
  Pinned by `DecisionProcessTest#predicateFactoriesCannotAuthorAnIdentityLiteral`.
  Route boundary pinned by `DecisionProcessTest#authoredRoutesCannotSmuggleLiveTargetTruth` and
  `DecisionProcessTest#savedRoutesCannotBypassTheAuthoringBoundary`.
- **MECH-DEC-01** [T][BEH] A ladder evaluates rungs in authored order; the first matching rung
  selects its named behaviour and commands. Behaviours are named command compositions, so another
  named behaviour needs no selector-code change. Contact selection is deterministic.
  Pinned by `DecisionProcessTest#authoredOrderWinsAndDifferentDataProducesDifferentBehaviour`.
- **MECH-DEC-02** [T][BEH] Unknown quantities do not satisfy comparisons. Contact loss, poor quality
  and stale measurements can therefore withdraw an attack rather than invent target information.
  Class alone never commands attack; the ladder must explicitly request it.
  Pinned by `DecisionProcessTest#poorResolutionWithholdsAttackAndAuditExplainsWhy`,
  `DecisionProcessTest#missingOwnMeasurementsDoNotInventFailure` and
  `DecisionProcessTest#historyGapsAreUnknownRatherThanZero`.
- **INV-DEC-02** [T][SYS] Waking dependencies come from each used predicate, not a second subscriber
  list. Public picture/condition events mark relevant processes dirty. Events in a burst coalesce;
  the current command holds between decisions. A slow cadence also refreshes time predicates.
  Pinned by `DecisionProcessTest#addingAConditionPredicateAddsItsWakeWithoutASecondRegistration`.
- **MECH-DEC-03** [T][BEH] A process never selects twice within its explicitly configured minimum
  interval. With interval 20 ticks, 12 craft and 128 contacts each over ticks 0..1000, each process
  makes at most 51 decisions, including the initial decision. A relevant event wakes within 20 ticks
  for that interval. Sender-derived phases spread both event bursts and the periodic cadence,
  without changing their periods. Twelve distinct phase seeds 0..11, cadence 100 and no events
  select at most one craft on any tick 0..1000, including initial activation.
  Pinned by `DecisionProcessTest#twelveCraftWith128ContactsStayWithinTheDeclaredBound` and
  `DecisionProcessTest#cadenceAndInitialSelectionDoNotShareOneGlobalPhase`.
- **MECH-DEC-04** [T][BEH] Every selection emits an immutable audit record: held picture, authored
  rung, predicate results, selected contact, ordinary commands and their admission outcome. It is
  published as a provisional server-side DecisionEvent, after selection, not cancellable.
  Pinned by `DecisionProcessTest#poorResolutionWithholdsAttackAndAuditExplainsWhy`.
- **INV-DEC-03** [T][SYS] Destroyed, unloaded, unpowered or unseated physical hosts stop decisions.
  Admission is checked again on every issued set. Policy grants no direct force/input or private
  weapon path; every resulting order has the same player command surface.
  Pinned by `ShipDriversGroupTest#decisionDataChangesTheSameHullWithoutLiveTargetTruth`; the
  power stop/resume and live-core console reservation are native regions, and host destruction/
  unload/unseating release their subscriptions through the physical host lifecycle.
- **MECH-DEC-05** [T][BEH] Archetype condition thresholds use measured own-part fractions: working
  requires the stated intact-part fraction; loss occurs below the stated functioning-part fraction
  or when no functioning part remains; otherwise it is degraded. An absent survey is unknown.
  Which subsystems matter and both thresholds are explicit doctrine data, not mass-based integrity.
  Pinned by `DecisionProcessTest#conditionThresholdsComeFromDataOverTheSameParts`.

## Evidence and boundary

`DecisionProcessTest` pins the grammar (`predicateFactoriesCannotAuthorAnIdentityLiteral`),
first-match/data differences (`authoredOrderWinsAndDifferentDataProducesDifferentBehaviour`),
degradation and held audit values (`poorResolutionWithholdsAttackAndAuditExplainsWhy`), unknown
own state (`missingOwnMeasurementsDoNotInventFailure`) and observation gaps
(`historyGapsAreUnknownRatherThanZero`). `addingAConditionPredicateAddsItsWakeWithoutASecondRegistration`
pins derived dependencies. `twelveCraftWith128ContactsStayWithinTheDeclaredBound` and
`cadenceAndInitialSelectionDoNotShareOneGlobalPhase` pin the stated load/peak bounds;
`conditionThresholdsComeFromDataOverTheSameParts` pins archetype part assessment.

`ShipDriversGroupTest#decisionDataChangesTheSameHullWithoutLiveTargetTruth` observes native host
ticks, ordinary guidance arrival over a phantom measurement, different ladders on the same hull,
power stop/resume and all ordinary console slot commands through the actual GUI/packet path.
Its sensor receipts are controlled inputs and its hostile stimulus is a real short-lived launch;
it does not claim native acquisition, firing at a live target, a survival build or spawned encounters.
`GuidanceMeasurementTest#heldGeometryHasAnInclusiveExpiryAndNeverLooksUpItsSubject` separately
pins placement after serialization, expiry and logical-frame refusal without any live target query.
External archetype-file formats, bodies/spawning and additional intent families remain outside
this selector's scope. Native semantic inversions cover event forwarding, power admission,
operator scan handoff, live-core console reservation and retained explicit designation display.
