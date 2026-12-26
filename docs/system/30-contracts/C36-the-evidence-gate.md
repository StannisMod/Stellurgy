---
id: C36
covers: the evidence gate — how a making of the first hyperdrive construction is admitted or refused by the measurements an operator and a crafting site can reach, the requirement objects that price it, the union they are checked over, and the refusal the holder sees
confidence: BUILT — the requirement verdicts are pinned by fast tests (`MeasurementRequirementTest`); the machine path (resolve → gate → refuse or craft) by the booted evidence-gate group test; the player-path e2e through the real reduction chain is owed by that chain's producers, the same deferral its task records
owner-subsystem: hyperdrive — the requirement lives in `src/pure/java/dev/stannismod/stellurgy/hyperdrive/` and `measurement/`; the gate, the union and the visible refusal in `src/main/java/dev/stannismod/stellurgy/tile/multiblock/machine/TilePrecisionAssembler.java`
see-also: [C33 (DIFF-1/4: the response law and the couplings the gate prices), C31 (the hold lifecycle — the carriers the union reads), C21 (INV-MSR-06: a transfer never costs evidence)]
---

# C36 — The evidence gate, clauses EVID-1..EVID-7

C33 says what a differential instrument reads and what a record series can tell; C31 says how a
holder carries a record. Neither says what a CONSUMER may demand before it makes. This contract
is that: the gate that stands between held measurements and the first hyperdrive construction.
**The code is a snapshot; this document is the authority** (methodology §7b).

## Terms

- **The gate** — the check `TilePrecisionAssembler.evidenceAdmitted`, asked by the machine's own
  craft path after the recipe resolves (`libvulpes/tile/multiblock/TileMultiblockMachine.java`, the
  `evidenceAdmitted` seam).
- **A requirement** — `measurement/MeasurementRequirement`: rows of (quantity, record kind,
  required fractional standard uncertainty σ/|value|) and the verdict computed over a union of
  holders; the same object a reduction's sufficiency report answers through.
- **The first drive's requirement** — `hyperdrive/DriveEvidenceRequirement.FIRST_DRIVE`: both
  response couplings of C33, as DERIVED_COEFFICIENT records.
- **The knowledge network** — `hyperdrive/KnowledgeNetworkDomain` over the shipped subsystem
  network primitive: navigation computers (the installed databases) and precision assemblers
  (the consumers) as plain nodes — no flow role — so the domain opts its components into spanning
  every registered node, and a node marks the topology dirty when it joins or leaves the world.
- **The site** — the connected component of that domain a machine stands in.

## Clauses

- **EVID-1 (the gate runs after resolution, and refusal precedes consumption)** The craft path
  resolves the recipe, finds its ingredients, and only then asks `evidenceAdmitted`; a refusal
  leaves every ingredient where it is and names what is missing. The gate is never a matching
  filter — a gated recipe still resolves, still appears, and the machine says WHY it stands
  refused. `[T]`
- **EVID-2 (a requirement is a predicate, never a place or a stored unlock)** A row states WHAT
  must be measured (the quantity, with its unit), WHICH KIND of record carries it, and HOW WELL
  (the required fractional precision). Nothing names a body, a coordinate, a research stage or a
  permission; the holder learns the requirement by being refused against it, and the refusal
  repeats the predicate. `[T]`
- **EVID-3 (reachability is a union)** What a craft can reach is the operator's pocket — every
  carrier item in the inventory of a player whose open screen is that machine — together with
  every crystal every navigation computer in the machine's knowledge-network component holds.
  Never a choice between the two: a crystal in a pocket works off-network, and a base with a
  database gates nothing for anyone working in it. `[T]`
- **EVID-4 (the required precision is derived from the device's own ratings)** The first drive
  holds its window solution with `DriveTuning.FOLD_MARGIN_FRACTION` of the commanded drive, at
  `DriveTuning.CERTIFICATION_CONFIDENCE_SIGMA` standard deviations of the propagated coefficient
  uncertainty, so each coupling must be held to σ/|A| ≤ margin∕confidence — COMPUTED from those
  ratings on every ask (`DriveEvidenceRequirement.requiredFractionalUncertainty`), existing
  nowhere as a constant. A tighter rating tightens the requirement; no research percentage is
  asserted from anywhere. `[T]`
- **EVID-5 (the verdict reads the best matching record the union holds)** Among records matching
  the row's quantity AND kind, the smallest fractional uncertainty is the answer; verdicts are
  SATISFIED, TOO_COARSE (held, too imprecise — with held and required named), WRONG_KIND (records
  of the quantity exist, but only of the wrong kind — the reduction is the missing step), and
  MISSING (nothing of the quantity is held). A zero estimate fails any fractional requirement —
  a relative precision is meaningless against a magnitude the holder claims is absent. The
  verdict is computed fresh each ask: evidence appearing or disappearing between two asks is
  answered by the second ask, never by a cached decision. `[T]`
- **EVID-6 (what is gated is the first construction, and the recipes stay visible)** The gate
  prices the seven family blocks of the first hyperdrive construction — generator, coil, field
  emitter, capacitor, capacitor cell, heat sink, gravity dampener — and nothing else this machine
  makes: a component craftable by hand stays craftable, and an ungated recipe of the same machine
  is unaffected. The gated recipes appear in the recipe view with their requirement rows beside
  them (`PrecisionAssemblerWrapper`); a recipe the player cannot yet make is known and blocked,
  never unknown and blank. `[T]`
- **EVID-7 (a refusal is visible, and the requirement is one object for everyone)** The machine's
  own screen carries the compact refusal lines (one per missing measurement, quantity with its
  numbers), refreshed from the tile's synced state while the window is open, and the log carries
  the full statement with the numbers. The gate, the machine's screen, the recipe view and the
  reduction's sufficiency report all price the SAME requirement object — there is no second
  statement of what is needed to drift from the first. `[T]`

## Where the boundary runs

Making only, never using: a drive already built flies whatever its maker's evidence has since
become — losing the evidence stops growth, it does not brick the fleet. The workbench is not
gated: the gate stands in Stellurgy's machines, and no rung of the progression terminates at a
hand craft. The producer of DERIVED_COEFFICIENT records is the reduction, not the gate: the gate
prices what the reduction produces (`C37` CMP-31–CMP-33). The reduction is a pure law over whatever
records a carrier holds, so the gate's tests synthesise a satisfying record through the carrier API
to isolate the gate's own contract; the machine that hosts the reduction is built and pinned — the
analyser's Reduce press (planetary-data `MECH-MBM-37`) — and the player-path e2e through it is the
chain's later link.
