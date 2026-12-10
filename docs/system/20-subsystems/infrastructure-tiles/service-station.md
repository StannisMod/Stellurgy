# infrastructure-tiles / service station

`TileRocketServiceStation` (730 sloc) — an RF-consuming station that repairs a linked
rocket's worn parts, either by handing broken parts to nearby `TilePrecisionAssembler`s
or, with no assembler, by consuming repair materials from its own six input slots.
`TileBrokenPart` (39 sloc) is the wear-host tile a worn rocket motor becomes.

## Key types

| class | role |
|-------|------|
| TileRocketServiceStation | RF consumer; repair-queue driver; standalone-repair fallback |
| TileBrokenPart | `TileWearable` subclass; renders breaking overlay; drops staged item |

## Mechanics

- **MECH-INFRA-08 — Repair-list scan.** On link (`updateRepairList`) or button-triggered
  `scanForAssemblers`, the station walks `rocket.storage.getTileEntityList()` collecting
  every `TileBrokenPart` with `getStage()>0` into `partsToRepair`/`statesToRepair`;
  `initialPartToRepairCount` snapshots the count for the progress bar.
  [V TileRocketServiceStation.java:129-171]
- **MECH-INFRA-09 — Assembler-backed repair.** `giveWorkToAssemblers` (throttled to
  every 20 game ticks via `canPerformFunction`) feeds one worn part per idle assembler:
  it inserts the worn item into the assembler's in-ports, removes the part from rocket
  storage, and on a finished "rocket" output stack resets the part `setStage(0)` and
  re-adds it. A vanished assembler re-queues its in-flight part. Changes call
  `syncRocket` (PacketEntity to nearby). [V TileRocketServiceStation.java:173-273, 445-462]
- **MECH-INFRA-10 — Standalone repair fallback.** With no valid assembler,
  `tryStandaloneRepair` finds the `TilePrecisionAssembler` recipe whose ingredients match
  the worn item, then consumes its *non-part* ingredients ×
  `serviceStationStandaloneRepairMultiplier` (C4, tunable) from the six-slot
  `repairInventory`, simulating first; success resets the part. Parts with no recipe are
  dropped from the queue so it advances. [V TileRocketServiceStation.java:355-443]
- **MECH-INFRA-11 — Repair-material capability.** The `repairInventory`
  (`EmbeddedInventory`, 6 slots) is exposed via `ITEM_HANDLER` capability on all sides so
  hoppers/pipes can feed it regardless of GUI layout. Worn-part counts (motors/seats/
  tanks) shown in GUI are computed via `CapabilityWear.get(te)`, not just
  `TileBrokenPart`. [V TileRocketServiceStation.java:316-338, 596-629]

## State & persistence

NBT keys: see `C1-nbt-persistence` (service-station). Notes: `repairInv` absent ⇒ empty; `assemblerPoses`, `partsProcessing` and
`statesProcessing` are lazily rehydrated on the next powered tick (`assemblerPoses` mapped to live TEs, then nulled); `was_powered` is
the rising-edge detector for assembler rescan (shared key name with the monitoring station); `TileBrokenPart` wear NBT
(`stage`/`maxStage`/`transitionProb`) is inherited from `TileWearable`. [V TileRocketServiceStation.java:522-551, 285-299]

## Invariants

- **INV-INFRA-06 [T][BEH]** `performFunction` on an unlinked, powered service station is a
  safe no-op: repair queue stays empty, no crash. Work requires a linked rocket; standalone repair
  also returns on an empty queue. [V TileRocketServiceStation.java:273-280, 351-353]
  Pinned by `ServiceStationStandaloneTransactionTest#unlinkedWorkIsSafeAndDisconnectReleasesAnExistingRepairQueue`:
  explicit work calls are safe both before linking and after releasing a worn craft; ordinary idle
  scheduling need not invoke the work callback.
- **INV-INFRA-07 [T][BEH]** An unlinked service station holds no linked rocket and an empty
  repair queue. The queue starts empty; disconnecting an already linked station clears both its
  rocket reference and repair statistics, including a queue populated from a worn craft.
  [V TileRocketServiceStation.java:71, 466-500]
  Pinned by `ServiceStationStandaloneTransactionTest#unlinkedWorkIsSafeAndDisconnectReleasesAnExistingRepairQueue`:
  the actual linker-start callback releases the previous rocket and its populated repair queue.
- **INV-INFRA-08 [T][BEH]** The broken-part scan collects exactly the worn parts of the linked
  rocket. [T ServiceStationBrokenPartScanContractTest.java] Pinned by `ServiceStationBrokenPartScanContractTest#injectedBrokenPartAppearsInPartsToRepairAfterLink`, `ServiceStationBrokenPartScanContractTest#multipleInjectionsAreAllScanned`.
- **INV-INFRA-09 [T][BEH]** Standalone repair simulates material consumption before committing;
  insufficient materials leave the part queued and consume nothing.
  [V TileRocketServiceStation.java:376-379]
  Pinned by `ServiceStationStandaloneTransactionTest#insufficientMaterialsStayUntouchedAndOnlyACompletePaymentRepairsThePart`:
  natural powered work with an actual registered worn-part recipe preserves every supplied material
  under partial payment, keeps the worn part queued, and consumes the full payment only when the part
  is actually repaired and removed from the queue.
- **INV-INFRA-10** — retired.

## Failure modes & edge cases

- Assembler in-port overflow on a repaired part is logged (`error`) and the part is lost —
  a `tunable` capacity assumption, not a crash. [V …:229]
- Only `EntityRocket` (not bare `EntityRocketBase`) is repairable; `linkRocket` guards
  `instanceof EntityRocket` before building the list. [V …:508-514]
- `canPerformFunction` clears the block's `STATE` visual when idle, sets it when work
  exists. [V …:446-462]

## Integration seams

RF: `TileEntityRFConsumer` (`getPowerPerOperation`=10, tunable). Caps: `ITEM_HANDLER`
(C5). Packets: `PacketEntity`/`PacketMachine` (C2). Depends on
`multiblock-machines.TilePrecisionAssembler` and the `recipe` registry
(`RecipesMachine.getRecipes(TilePrecisionAssembler.class)`).

## Config surface

Config: see `C4-config-surface`. Disabling assemblers falls back to standalone repair, so there is no full-disable path — repair is always possible if materials exist.

## Test coverage

The invariant entries name the dedicated tests. Unlinked callback safety and release of a populated
queue are distinct from the naturally scheduled standalone material transaction; the latter uses no
nearby assembler or fabricated assembler output.
