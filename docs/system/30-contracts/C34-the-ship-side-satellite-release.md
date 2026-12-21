---
id: C34
covers: the ship-side satellite release — the sixth orbit element (the argument of latitude at the epoch), the orbit computed through where the acting craft stands, the inclination admissible from a latitude, the per-type want declaration, and the two acting surfaces (the flight computer's release tab and the satellite bay's own button)
confidence: BUILT — the pure laws are pinned by fast tests; the act and its refusals are pinned by a server mechanics test; the tab's client rendering is not pinned (no client leg)
owner-subsystem: satellite — the release lives in `satellite/SatelliteRelease.java` and `satellite/SatellitePlacement.java`; the acting surfaces on `tile/TileAdvancedFlightComputer.java` and `tile/hatch/TileSatelliteHatch.java` are cited, not co-owned
see-also: [C15 (the address a release displacement is measured from), C16 (the clock the release tick reads), C19 (the frame the released satellite stands still in), satellite.md MECH-SAT-14..16]
---

# C34 — The ship-side satellite release, clauses C34-1..C34-10

MECH-SAT-14..16 say what an orbit IS and how a ROCKET's hatch release chooses one: typed numbers
on the guidance computer, node under meridian 0, satellite started at the node — so every released
satellite's standing point lies over the equator. None of that says how a craft that HOLDS a place
in a cell releases through that place. This contract is that. **The code is a snapshot; this
document is the authority** (methodology §7b).

Ground, maintainer 2026-12-21, on the release having to compute from where things are:
«Ручной выпуск спутника (я честно говоря думаю как минимум о панели управления этим выпуском,
кроме кнопки в самом отсеке спутника) - это конечно хорошо, но у нас же есть разные орбиты для
разных назначений спутников. То есть нам надо вычислять динамические параметры сих спутников в
зависимости от того, где они находятся.» (a manual release with at least a control panel besides
the bay's own button is fine, but purposes have different orbits, so the parameters must be
computed from where the satellites are); and, on the equator-pinned standing point:
«Почему нельзя выпустить там, где стоит корабль? Твое обоснование выглядит как недоработка выше
по течению…» (why can it not release where the ship stands? — the equator pin is an upstream
deficiency, the fix is upstream).

## Terms

- **Release position** — metres from the body's centre, z along the spin axis, in the
  body-centred frame whose axes do not turn with the body: the frame the environment is asked in
  (MECH-SAT-14).
- **Acting tile** — the tile a player acts through: the flight computer for the tab, the hatch
  itself for the bay button. A tile aboard a craft has coordinates that are its shipyard address,
  not where the craft stands.
- **Want** — what a satellite type's purpose wants of the orbit it is released on: the quantity
  its function optimizes, and the inclination it prefers when it has one.

## Clauses

- **C34-1 [T][SYS] The sixth element: the argument of latitude at the epoch.** An orbit carries,
  beside radius, inclination, node, mu and epoch, the argument of latitude at the epoch `u0`
  (radians). The phase is the angle from the ascending node; at the epoch it is `u0`, and it
  advances at `√(μ/r³)`, one game tick standing for 3.6 s, wrapped into `[0, 2π)` — so a node-start
  release (u0 = 0, MECH-SAT-14's rule) is the u0 = 0 case of one law, not a separate one.
  REGIONS: `u0 = 0`, `u0 ≠ 0`, `wrap`, `one period`.
  Pinned by `SatelliteLawsTest#thePhaseIsTheClocksThroughItsEpochArgument`. FOR: the ground above
  — the parameters computed from where things are need a phase the position can set.

- **C34-2 [T][SYS] The orbit through a position: computed node and start, the ascending branch.**
  A release through a position is put on the plane inclined as asked that CONTAINS the position:
  the radius is the position's own distance (never a second, disagreeing number), the node and
  `u0` are computed so the satellite starts AT that position, and the branch is the ascending one
  (the satellite crosses the equator northbound at the node; at the release it sits on the rising
  half when the position admits both) — not a choice the caller makes. An equatorial inclination
  (exactly 0 or 180) keeps MECH-SAT-14's node rule (under the body's meridian 0 at the release
  tick) and carries the position's longitude in `u0`, so the two factories agree on the equator.
  The inclination must lie in `[0, 180°]` and be one the position's latitude admits
  (C34-4), or the factory REFUSES — an inclination the plane cannot hold is not representable in
  these elements, and the refusal names the admissible range and the latitude in degrees.
  REGIONS: `ascending branch`, `equatorial`, `retrograde equatorial`, `boundary i = |φ|`, `pole`,
  `both hemispheres`, `inadmissible`, `outside 0–180`.
  Pinned by `SatelliteLawsTest#aReleaseThroughAPositionStartsAtThatPosition`. FOR: the ground
  above — «выпустить там, где стоит корабль» needs the elements to express it.

- **C34-3 [T][SYS] The save: `u0` omitted at zero.** A u0 of zero writes NO `u0` key, so every
  node-start release — the rocket's whole release path — saves exactly the keys it saved before
  this element existed; a reader treats the absent key as zero. REGIONS: `u0 = 0`, `u0 ≠ 0`.
  Pinned by `SatelliteLawsTest#anOrbitSavesItsEpochArgumentOnlyWhenItHasOne`. FOR: the 0.1.0 save
  may change in place, but a change with no effect owes the proof of no effect.

- **C34-4 [T][SYS] The inclinations a latitude admits.** A release from latitude φ (north
  positive, the frame `Downlink.under` measures latitude in, where north is −z) is held only by
  planes inclined in `[|φ|, 180°−|φ|]`: the orbit plane must contain the release position, and its
  normal makes that angle with the spin axis. The two ends are the planes that graze the latitude
  — the release on the node — and every inclination between them has two planes through the point.
  REGIONS: `equator`, `pole`, `mid-latitude`, `both signs`.
  Pinned by `SatelliteLawsTest#theInclinationsALatitudeAdmits`. FOR: the ground above — parameters
  computed from where things are: a choice the player makes inside a range needs the range the place
  admits, computed and shown, never assumed.

- **C34-5 [T][SYS] The position a displacement realizes.** A displacement of `(dx, dy, dz)` BLOCKS
  from the body's address in its cell's slot world realizes the body-centred position
  `(dx, −dz, dy)` chart blocks — a chart block being `AstronomicalBodyHelper.METRES_PER_CHART_BLOCK`
  metres, the world's Y the spin axis, the world's Z the frame's −y, which keeps the turn proper.
  It is the inverse of the standing-point mapping (INV-SAT-12): a displacement in whole blocks
  round-trips exactly, so a craft's pose offset in whole blocks releases a satellite whose standing
  point is that same offset. REGIONS: `whole blocks`, `each axis`, `round trip`.
  Pinned by `SatelliteLawsTest#aDisplacementRealizesThePositionItsStandingPointReports`. FOR:
  the ground above — «Почему нельзя выпустить там, где стоит корабль?»: the standing point must BE
  the craft's place, and two mappings that disagree by a sign would put it somewhere mirrored.

- **C34-6 [T][SYS] The per-type want declaration.** Each satellite type declares what its purpose
  wants of the orbit it is released on — the quantity its function optimizes (coverage of
  latitudes, contact windows with a ground receiver, power, passes over a target, or none) and the
  inclination it prefers when it has one — derived from the type and never stored, the same form
  `payload()` and `instrumentSubject()` have (MECH-SAT-19). The body-survey scanners prefer a polar
  band; the dosimeter the belt band's mid inclination; the ore mapper wants power only; the
  microwave downlink windows; the biome changer and the weather controller their target's band;
  types with no positional want say none. REGIONS: `coverage`, `windows`, `power`, `over target`,
  `none`.
  Pinned by `SatelliteLawsTest#eachPurposeStatesTheOrbitItWants`. FOR: the ground above — «у нас
  же есть разные орбиты для разных назначений спутников»; a want nobody declares is a mismatch
  nobody can show.

- **C34-7 [T][BEH] Release where the craft stands.** A hatch's satellite released through an
  acting tile is put on the orbit through the ACTING CRAFT's place: the craft's pose when the tile
  rides one — a ship-aboard tile's own coordinates are its shipyard address, not where the craft
  stands — and the tile's own position when it rides none. The body is the one the tile's world's
  cell orbits; the release tick is resolved once; the standing point is the craft's displacement
  from the body's address (C34-5), at ANY latitude, not the equator's. A tile in a world bound to
  no cell — a craft below the line, a surface dimension — is refused with that reason. Speed is
  position only: nothing of the craft's motion is inherited, a parked ship being the release's
  natural subject. REGIONS: `aboard a craft`, `loose tile`, `off the equator`, `no cell`.
  Pinned by `ShipSideSatelliteReleaseGroupTest#aSatelliteReleasedWhereTheShipStandsAtItsLatitude`,
  `…#aSatelliteReleasedThroughALooseHatchStandsWhereTheHatchIs` and
  `…#aRefusedReleaseLeavesTheHatchHolding` (the no-cell refusal). FOR: the ground above —
  «Почему нельзя выпустить там, где стоит корабль?».

- **C34-8 [T][BEH] The inclination: the player's inside the computed range, defaulted by purpose,
  mismatch shown.** The flight computer's release tab states the inclination in degrees; a blank
  box means the purpose's default — the type's preferred inclination, or, when it states none, the
  flattest plane through the place. The bay's own button releases at that default and reads no
  flight computer. A preferred inclination the place cannot hold is SHOWN — the mismatch line
  beside what the place admits — never clamped and never a refusal: a type released onto an orbit
  its purpose did not want still works, it serves it worse, and that is the player's to see. Only
  the physical bounds refuse (MECH-SAT-16's altitude bounds, C34-2's admissibility). REGIONS:
  `typed inside`, `blank default`, `preferred unavailable`, `typed inadmissible`.
  Pinned by `ShipSideSatelliteReleaseGroupTest#aStatedInclinationIsHonouredAndAnInadmissibleOneRefuses`
  and `…#aBlankBoxReleasesAtThePurposesDefault`. FOR: the ground above — parameters computed from
  where things are; «unreasonable is not implemented as impossible».

- **C34-9 [T][BEH] A refusal keeps what the hatch holds.** On any refusal — no cell, a body with
  no world, an altitude outside the bounds, an inclination the latitude does not admit, a type
  that no longer resolves, a station chassis naming no station the manager holds — the hatch KEEPS
  its contents, the actor is told the reason, and the reason is logged; nothing is destroyed by a
  refused press. A station chassis that resolves unpacks into the frame body's world, the rocket's
  own station tail. REGIONS: `inadmissible inclination`, `unresolvable type`, `empty hatch`.
  Pinned by `ShipSideSatelliteReleaseGroupTest#aRefusedReleaseLeavesTheHatchHolding`,
  `…#aHatchHoldingNothingRefusesWithThatReason` and
  `…#aStatedInclinationIsHonouredAndAnInadmissibleOneRefuses` (the inadmissible-inclination
  refusal). FOR: MECH-SAT-16's refusal-and-stay, carried to
  the ship side; a silent press is a press nobody can trust.

- **C34-10 [V][BEH] One computation, two surfaces.** The flight computer's release tab and the
  satellite bay's own button call ONE release computation (`SatelliteRelease.releaseAt`) — the
  numbers are never computed twice. The tab shows, per hatch of the craft's own hull: what the
  hatch holds, the computed orbit from where the craft stands (altitude, period), the latitude and
  the admissible inclination range, the bounds, the want beside them, and confirms PER HATCH — the
  purposes differ, which is the point of the want; the server computes and the client is told,
  the guidance computer's own status pattern. A hull that cannot be surveyed is said so, not
  shown as empty. `[V]` `tile/TileAdvancedFlightComputer.java` (`getModules`, `computeReleasePlan`,
  `confirmRelease`, net ids 0–3), `tile/hatch/TileSatelliteHatch.java` (net id 0). FOR: the ground
  above — «как минимум о панели управления этим выпуском, кроме кнопки в самом отсеке спутника».

## Not built

- The contact-window preview over one period (sampling `Downlink.sees` per hatch) — cut from the
  panel; the want's optimand names the quantity, the number is not computed.
- A branch (prograde/retrograde) toggle in the panel — the ascending branch is computed (C34-2);
  the retrograde family stays reachable through a stated inclination above 90°, and whether any
  purpose wants it is open.
- Motion inheritance (the craft's velocity into the plane) — a release is a separation onto
  elements, not an integration; deferred with the port question it would need.

## Configuration

None. The release adds no config flag: it is the satellite path's own mechanic, and the bounds it
refuses on are MECH-SAT-16's, already owned by the placement law.
