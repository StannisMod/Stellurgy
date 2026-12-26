---
id: ship-drivers
owns: [entity/EntityCrewMember.java, client/render/RenderCrewMember.java, ship/driver/, ship/intent/, tile/multiblock/TileShipAiCore.java, block/BlockShipAiCore.java]
entrypoints: [EntityCrewMember#orders, TileShipAiCore#orders, ShipControlStations#placed]
depends-on: [ship-guidance, hyperdrive, integration-vs, libvulpes, fire-control-sensor, shields]
depended-by: []
contracts: [C1, C3, C4, C7, C9, C13]
confidence: medium
---

## Purpose and boundary

`ShipVerb` defines the shared command words and their subsystem. Motion uses `GO_TO`, `HOLD`
and `BREAK_OFF`; destination scale does not introduce another verb. `DecisionBehaviour#verbs`
projects a composition into those words for the production decision audit. Classification edits
are knowledge changes, not ship commands. The vocabulary also names power, shield, thermal,
communications and crew commands; naming them does not supply effectors for those families. `[V]`
(`ShipVerb.java:6`, `DecisionBehaviour#verbs`, `DecisionAuditJson#write`).

Physical hosts of autonomous intent, not the policy that chooses an intent. A real crew member
occupies the ordinary pilot seat. An uncrewed ship carries a powered libVulpes AI multiblock.
Both offer the same restricted `DriverOrders` port to the decision layer: existing motion intents,
never direct forces, raw pilot input, a target world or a target entity. The flight computer owns
execution. No owner/faction field or authorization system is introduced.

The first crew version stands or sits. Walking, base defence, hiring and damage-control jobs are
not implemented here. Both hosts accept explicit doctrine; neither invents a default behaviour ladder.
Unloading a world stops its hosts under ordinary Minecraft lifecycle rules.

## Contracts

- **MECH-DRV-01** [A][BEH] A living crew member can occupy the player's existing pilot seat with
  no additional control block. It is a real persistent creature, rendered with a player model and
  skin, subject to ordinary damage, fire and atmosphere. Destroying the seat releases its rider.
  Assembly rebind retains an already boarded NPC; crossings preserve its entity and seat-relative
  binding through the server-owned body carry (`AssemblyCrewRebind.java:126`, `AboardBodies.java:98`).
  An installed doctrine travels with that persistent body. Once an observer loads the destination
  chunk, the restored pilot resumes its program through its bound seat; an unloaded chunk owes no ticks.
  The program-restoration region is pinned by `ShipDriversGroupTest#ledCrewBoardsTheOrdinarySeatAndKeepsItAcrossAssembly`.
  Boarding and rendering: `BlockPilotSeat.java:69`, `RenderCrewMember.java:16`.
- **MECH-DRV-02** [A][BEH] The crew's motion port admits an intent only while that same live body
  occupies its linked seat on a loaded assembled ship. Dismount, death or a missing control chain
  refuses NEW commands. Dismount alone does not erase the flight computer's retained execution.
  Admission: `EntityCrewMember.java:30`, `TilePilotSeat.java:195`.
- **MECH-DRV-03** [A][BEH] An AI core admits commands only as a complete powered multiblock on its
  own assembled ship, linked to that ship's flight computer, with no competing control station.
  It spends its configured FE for loaded operating time, including idle time; insufficient energy
  refuses new commands without destroying the hull. Restored power restores eligibility. A core that
  loads back complete does not consume its first-tick re-bind while a part's chunk is absent from
  memory — the re-ask repeats until the walk can see every cell, so a chunk-cycled replacement
  re-forms instead of stranding complete:false on MECH-LVP-03's NOT-KNOWN verdict
  [V] `TileShipAiCore.java:151-160`.
  Operation: `TileShipAiCore.java:96`. The loaded-idle/starvation/recharge region is exercised by
  `ShipDriversGroupTest#loadedIdleCorePaysAndCanRecoverFromStarvation`, including live-core refusal,
  seat capture after starvation, reservation after recharge and a real saved chunk reload.
  Full motion-port admission remains a separate test region.
- **MECH-DRV-04** [A][BEH] A live AI core occupies the control-station slot. A pilot seat placed on
  that hull is refused with feedback. Destroying or starving the core permits a replacement seat
  to link to the existing flight computer. A seat present afterwards prevents the core from taking
  control again merely because power returns. No stored allegiance participates in capture.
  A starved core may remain physically aboard when a hull with an ordinary pilot seat is assembled;
  the scan does not mistake that inert hardware for a second pilot seat. Eligibility is decided
  by the physical station arbitration, including when power returns.
  Hardware placement: `ShipControlStations.java:82`.
- **MECH-DRV-05** [A][BEH] Replacing a missing flight computer on an assembled hull repairs the links
  of its own components and adopts the existing hull's exact identity instead of minting another
  ship. The captured pilot seat continues to reserve control after that repair. A second live flight
  computer or pilot seat is refused with feedback.
  The rule applies after assembly as well as at the assembler scan (C9 SHIPCTL-19).
  Repair and refusal: `ShipControlStations.java:82`.
- **MECH-DRV-06** [A][BEH] A crew member carrying the installation's physical code device in held
  or equipped slots is credentialed just as a player is. Removing it withdraws that credential;
  ordinary death drops the equipped device under vanilla equipment-loot rules. A player's backpack
  credential continues to work. A crew body without a credential is a yellow intent-capable contact,
  not white scenery. Drone hull credentials continue to use existing hull rules.
  Carrier read and handover: `CodeUtils.java:43`, `EntityCrewMember.java:37`.
  Real client handover and cross-world equipment carry are exercised by
  `ShipDriversGroupTest#ledCrewBoardsTheOrdinarySeatAndKeepsItAcrossAssembly`; ordinary fire-death
  equipment loot by `ShipDriversGroupTest#crewDeathDropsTheEquippedCredential`. Installation
  classification of that credential remains a distinct region.
- **INV-DRV-01** [A][SYS] A `DriverOrders` reference exposes only submission of an existing motion
  intent and its admission result. It exposes no entity, world, target lookup or force/input writer.
  FOR: the maintainer's 2026-09-04 same-command-surface ruling and 2026-10-20 physical-driver rulings;
  the decision layer must not obtain authoritative target state through its command capability.
  Capability surface: `ship/driver/DriverOrders.java:7`.
- **INV-DRV-02** [A][SYS] Driver-to-computer links are component-relative offsets, never world-frame
  proximity guesses. Admission checks the current physical ship and current loaded host, so a stale
  port from an unloaded or destroyed host cannot command its replacement.
  FOR: the same 2026-10-20 physical-driver ruling and C9's exact control binding.
  Physical resolution: `ship/driver/ShipControlStations.java:69`.
- **INV-DRV-03** [T][SYS] A subsystem has exactly one command writer. A handover changes only that
  subsystem, clears its retained command before returning, and blocks the previous writer before
  the clear callback runs. Submitting through a revoked writer does not execute the command;
  other subsystems retain their writers. Repeated handovers do not retain a suspended command
  to resume. Ordinary client chunk tags carry identity and position, not the saved writer map;
  receiving one must not enter the complete-save decoder or reset delegation. REGIONS:
  `player to autonomous`, `autonomous to player`, `same writer`, `revoked writer`, `client chunk tag`.
  FOR: the maintainer's 2026-09-04 subsystem-delegation ruling: *"управление снова его, ИИ больше
  не должен пытаться управлять этой системой"*.
  Model: `CommandDelegation.java:13`; physical reach and station admission remain separate
  requirements on the control endpoint. Native control-surface integration is not implied by
  the model's law. Pinned by `CommandDelegationTest#handoversDiscardCommandsAndIsolateEveryOtherChannel`
  and `CommandDelegationTest#oldWriterIsAlreadyRevokedWhileItsCommandIsBeingCleared`, with the
  client packet boundary pinned by `CommandDelegationTest#clientChunkTagsDoNotRequireOrResetSavedDelegation`.

## Physical operation

The AI multiblock is a controller plus two structure casings in a row, relative to its facing.
It owns a Forge Energy battery; no new network domain or global cache is needed. Capacity and
operating FE per tick are configuration inputs, not final balance numbers. Its own screen reports
energy and why admission is unavailable. The screen uses server-synchronized machine state.

A crew member can be led to the seat with the ordinary lead. Using that lead on the seat boards
the nearby leashed crew member through the same bound dummy a player uses. This is physical boarding,
not an additional decision language. Code devices can be handed to an empty equipment slot by
interaction; they remain equipment, never an ownership flag.
Crew implement vanilla `INpc`, so the server's `spawn-npcs` setting applies to them. A server with
that setting disabled removes them on its ordinary entity update; the powered block host is separate.
The `BlockShipAiCore` block's non-cube render/light flags follow [blocks](blocks.md) `INV-BLK-09` (`BlockShipAiCore.java:25`) [V]; ship AI control and handover rules above are unchanged.

## Evidence boundary

`DecisionBrain` is the world-facing adapter owned by each physical host. It snapshots its own
installation and passes only immutable values and a restricted command port to `DecisionProcess`.
The server-owned `DecisionWakes` registry routes public picture/condition events by the observer's
installation; host unload/destruction releases that subscription. Admission is rechecked for each
command family. The selector and its data vocabulary are owned by `ship-decisions`.

Admission and control-station placement depend on real world state and are mechanics-test subjects,
not fast tests with hand-built mod registries. The v1 player journey is physical boarding and capture
with prepared hardware. Behaviour selection is separately owned and verified in `ship-decisions`.
A survival build/power-supply journey and the walking base-defender role remain separate mechanics.
