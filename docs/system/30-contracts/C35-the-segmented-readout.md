---
id: C35
covers: the segmented readout — the two ways a terminal holds what it downloaded (never-sliding per-region aggregates and a config-bounded raw tail), the mode split that keeps controls out of expectations, the save that carries both halves and the series window that carries one, and the full-screen page that draws the band as a picture with the log pinned right
confidence: BUILT — the store clauses (SEG-1..3) and differential clause (SEG-6) are pinned by tests; the wiring clause (SEG-4) is read in code and exercised end-to-end at the default knob (`SatelliteClientGroupTest`, E1); the page clause (SEG-5) is render appearance, walked by the client group test, its colouring left to human acceptance
owner-subsystem: satellite — the store, the terminal tile and the page live in `src/main/java/dev/stannismod/stellurgy/tile/satellite/` and `.../inventory/modules/`; the fold and the expectation live in `src/main/java/dev/stannismod/stellurgy/satellite/HeldModel.java`
see-also: [C4 (terminalReadoutTailRows — the tail's knob in the config surface), satellite.md (INV-SAT-40 the tail law, INV-SAT-42 the expectation, MECH-SAT-32/33 the terminal's pages), C22 (the series archive the window save feeds)]
---

# C35 - The segmented readout, clauses SEG-1..SEG-6

satellite.md's INV-SAT-40 states the tail's bound and INV-SAT-42 the expectation a held reading
earns. Neither states what the terminal DOES with them: how a contact's readings persist into a map
that never slides, what keeps a control reading out of an expectation, what a save carries and a
series window drops, or what the page shows beside the picture. This contract is that. **The code is a
snapshot; this document is the authority** (methodology §7b).

## Terms

- **The aggregates** — per (region, source, mode): a tally of count, sum and sum of squares
  (`HeldModel.Tally`, `satellite/HeldModel.java:37`), the exact inputs a mean and its standard error are
  computed from (`HeldModel#meanOf`, `satellite/HeldModel.java:210`). Never sliding: what a contact
  folded in, no later contact unfolds.
- **The raw tail** — the rows themselves, newest kept, oldest dropped past the stated capacity and
  counted (`TerminalReadout#hold`, `tile/satellite/TerminalReadout.java:417`). A bound on storage, not a
  physical quantity.
- **A source** — the satellite whose chip is in the terminal, or the first probe whose flight recorder
  sits in the data slot; the two fly different paths, so their aggregates are folded under separate
  keys (`TerminalReadout#fold`, `tile/satellite/TerminalReadout.java:432`).
- **A mode** — the state an instrument controller's plan would state for its reading:
  `MEASUREMENT` (quiet observation), `CALIBRATION` (against a known reference), `TRANSFER`
  (telemetering, not observing) (`TerminalReadout.Mode`). A failure row carries none — it is not a
  reading. Today every live reading is a `MEASUREMENT` (the dosimeter has one state,
  `TerminalReadout#placedReading`); the other modes exist so a future instrument's plan has a key to
  arrive under.
- **The window save** — `TerminalReadout#writeActiveToNBT`: the save a series window is written from,
  which drops the probe's halves (`tile/satellite/TerminalReadout.java:499`).

## Clauses

- **SEG-1 (each reading is held two ways, and a contact folds into what the contacts before it built)**
  Every reading a contact brings is folded into its source's aggregate for its region and its mode,
  and kept in the raw tail; the fold is the terminal's accumulation — a second contact adds to the
  first's aggregates rather than replacing them — and it is exact whatever order or contact split the
  readings arrived in, per region and over the orbit, because the tally's terms are count, sum and sum
  of squares and nothing else. A region holds `Tally.EMPTY` semantics by absence, never a zero
  (`TerminalReadout#fold`, `tile/satellite/TerminalReadout.java:432`). `[T]`
- **SEG-2 (modes fold their own key and never judge)** A reading's mode is part of its aggregate's
  key — calibration and transfer readings fold their own aggregates and are visible there — but only
  measurement readings enter an expectation: a calibration reading is not expected, and a measurement
  reading is not expected from calibration readings (`TerminalReadout#expectationOf`,
  `tile/satellite/TerminalReadout.java:394`; the leave-one-out itself in `HeldModel#expect`,
  `satellite/HeldModel.java:200`). A control reading is never silently treated as an observation of
  the field. `[T]`
- **SEG-3 (the save keeps both halves; the window keeps one)** The terminal's save round-trips both
  ways of holding exactly — the tail's rows with their modes, both sources' aggregates as lists of
  {`region`, `mode`, `n`, `sum`, `squares`}, the orbit-wide folds, the dropped count and the last
  contact — and a loaded save is trusted as it stands: reading it back does not trim the tail, so a
  shrunken knob re-asserts itself only on the next contact. The window save drops the probe's rows and
  the probe's aggregates, keeping the satellite's own halves, so a saved window never carries another
  source's readings (`TerminalReadout#writeToNBT` / `readFromNBT` /
  `writeActiveToNBT`, `tile/satellite/TerminalReadout.java:509-529`, `tile/satellite/TerminalReadout.java:623-637`, `tile/satellite/TerminalReadout.java:499-503`). `[T]`
- **SEG-4 (the tail's capacity is the configuration's, stated live at each contact)** The terminal
  states its configuration's `terminalReadoutTailRows` as the tail's capacity at every contact —
  read live, never cached, so turning the knob takes effect on the next contact without a reload
  (`TileSatelliteTerminal#tailRows`, `tile/satellite/TileSatelliteTerminal.java:183`; the knob itself
  `api/StellurgyConfiguration.java:268,1130`). Zero holds the aggregates only: the map and its
  expectations lose nothing, the log keeps the last contact's summary and the coverage count, and the
  tooltip and the series page's exposure estimate — which reads adjacent raw rows — lose their rows.
  The default is the old table's 256, demoted from "the table" to "the detail window"; the number is
  the maintainer's to rebalance (C4's `terminalReadoutTailRows` row). `[V]`
- **SEG-5 (the page is a picture, and everything beside it is an addition to it)** The Journal button
  opens the readout full screen: the crossed band as a segmented picture — each segment a block of
  region cells coloured by the mean of its measurement readings, blended reading-weighted when the
  focus is coarser than one region, the unmeasured cells inside the band tinted by the orbit field and
  never value-coloured — with the raw log pinned to the picture's right edge (the last contact's
  summary, the coverage count, the tail's rows newest first, and a count of the rows not shown), a
  residual view as a TOGGLE over the same picture — each segment's mean less the mean of every other
  reading, the field judged against never containing the segment itself, a segment with nothing else
  to differ from announcing that — and a focus that doubles and halves k×k regions per segment by key
  (R, arrows). Every placement is an anchor plus offsets from the screen, computed by the drawing code
  each frame and stored nowhere; the tooltip on a segment is computed at hover time from the same
  store (`inventory/modules/ModuleSatelliteReadout.java:93,207,368,384,478,505`). `[V]`
- **SEG-6 [SYS][T] Differential rows cross once under their own cursor, survive codec and hold beside satellite rows, with residual and s^-2 unit on screen**
  Satellite differential entries enter `rows()` as `Kind.DIFFERENTIAL` (ordinal 4 in `Kind`) rows with
  `mode` `MEASUREMENT`, `count` 0, `slot` -1, `fromProbe` false and `rescued()` false, with residual and
  range limit present and `(tick, phase, residual, rangeLimit, overrange)` tuples matching the stream's
  `entries()`, and are not folded into `totalOf(false, MEASUREMENT)` and yield no `expectationOf`
  (`TerminalReadout.java:70`, `TerminalReadout.java:303-309`, `TerminalReadout.java:381-386`,
  `TerminalReadout.java:432-444`). `take` brings each new differential entry once: a second `take` with
  no new entries adds none, one further entry adds one, switching satellite id clears them, and
  switching back to the first satellite re-reads the stream from cursor 0
  (`TerminalReadout.java:268-318`).
  Differential entries of a held `rescued` record placed by `holdRecord` appear in `rows()` with
  `fromProbe` true and `rescued()` true and their
  `(tick, phase, residual, rangeLimit, overrange, fromProbe, rescued)` tuples round-trip
  `writeToNBT`/`readFromNBT` unchanged (overrange rows included), while `writeActiveToNBT` omits
  `probeRows` (`TerminalReadout.java:325-358`, `TerminalReadout.java:531-564`,
  `TerminalReadout.java:574-587`, `TerminalReadout.java:499-503`). `differentialNext` is a root save key
  advancing to `differential.recorded()`; after `readFromNBT` a further `take` on the same stream
  re-brings none of the already-fetched rows (`TerminalReadout.java:513`, `TerminalReadout.java:627`).
  On a terminal holding a rescued flight recorder's `nItem` differential entries in its data slot,
  server `satellite-terminal info` reports `nItem` `DIFFERENTIAL` rows with `fromProbe` and `rescued`
  true and the client-applied copy holds `nItem` in each of its `diffRows`, `probeDiffRows` and
  `rescuedDiffRows` fields (copy path `TileSatelliteTerminal.writeTerminalData` and `readTerminalData`,
  `TerminalReadout.writeToNBT` and `readFromNBT`, `TileSatelliteTerminal.java:606-623`,
  `TileSatelliteTerminal.java:634-644`). `Row.valueText()` formats the residual as `%.2e` in
  `Locale.ROOT` followed by `s^-2` and never `Gy/s` (`TerminalReadout.java:184-187`), and the open
  readout page draws at least one log row containing both `OVER_RANGE` and `s^-2` for an overloaded
  differential channel (`ModuleSatelliteReadout.java:478-499`, `ModuleSatelliteReadout.java:424-426`).
  FOR: maintainer direction of 2026-11-26 «Вторая экспедиция - разделение в записях данных, полученных
  из первой экспедиции.» (gloss: the second expedition separates the contributions in the data obtained
  in the first expedition) and ratification of 2026-12-12 «Одобряю пудинги, делаем» (gloss: approve the
  puddings, let's do it) for showing the differential channel and overrange in the first-expedition
  records
  Pinned by `SatelliteJointsTest#eachNewDifferentialEntryCrossesIntoTheReadoutOnce` and
  `SatelliteJointsTest#aRescuedRecorderDiffRowsHoldBesideSatelliteRowsAndSurviveCodec` and
  `SatelliteLawsTest#aDifferentialRowFormatsItsResidualWithUnits` and
  `SatelliteClientGroupTest#aRescuedFlightRecorderShowsItsDiffRowsOnTheTerminal` and
  `SatelliteClientGroupTest#theReadoutPageDrawsTheOverrangeChannelWithItsUnits`.

## Status — BUILT 2026-12-21

| clause | state today |
|---|---|
| SEG-1..3 | **written and pinned** — `TerminalReadout` + `HeldModel`'s tally forms, pinned by `SatelliteLawsTest#contactsAccumulateIntoTheSameAggregates`, `#calibrationReadingsFoldTheirOwnAggregateAndNeverJudge`, `#theSaveKeepsBothHalvesAndTheWindowKeepsOnlyTheSatellites` |
| SEG-4 | **written, read in code** — the knob rides the SATELLITE config category and is passed live at both contact sites; the store's zero-capacity and bound behaviour is pinned by INV-SAT-40's law, the default-knob path end-to-end by the client group test and E1 |
| SEG-5 | **written, walked not colour-pinned** — the client group test opens the page through the Journal button and returns; the colouring, the toggle and the focus are render appearance, left to human acceptance |
| SEG-6 | **written and pinned** — cursor/store/codec by `SatelliteJointsTest`, residual unit format by `SatelliteLawsTest`, rescued recorder into terminal slot and drawn `OVER_RANGE s^-2` log row by `SatelliteClientGroupTest` (methods named in the clause's `Pinned by`); drawn colours/layout still left to human acceptance as for SEG-5 |

FOR (the whole contract): maintainer 2026-12-21 — the segmented picture over the row table, the log
right of the picture, the tooltip per segment (*"Увеличивать не надо, это костыль. И вообще, как по мне,
не надо изображение мапить в строки терминала - надо сегментированное изображение мапить в показания.
То есть, грубо говоря, для 256 строк это будет квадрат 8 на 8 с метками того режима, в котором сейчас
работает сканер. И в такой концепции может и увеличить можно... а справа от картинки можно лог. И
тултип по наведении на элемент таблицы с пояснением, что же сканер там увидел"*); the tail's handle
(*"сырой хвост - это тот лог справа, в дополнение к графике? Да, сделай ручку"* — a handle exists, the
number stays his to rebalance); the residual view as a toggle because everything beside the picture is
an addition to it (*"вот я и думал что лог будет справа. Компактно, узко и ёмко, но все же исключительно
в дополнение к графике"*).
