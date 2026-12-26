---
id: client-render/socket-fragments
parent: client-render
files: [client/render/socket/SocketFragment.java, client/render/socket/SocketFragmentLibrary.java, client/render/socket/VisualSpecCodec.java]
contracts: [C7]
confidence: high
---

## Purpose

Socket JSON fragments are the shared, resource-pack-overridable declaration of detail `PartDescriptor`s
and detail slot interfaces consumed by both the fixed-template TESR socket path and the variable
composition path. P2 tooling authors and offline-validates them; the client loads them once through
`ResourceManager`-backed readers, validates them with one pure-Java loader and one JSON codec, and
realises them on host cells supplied by machine visual specs (fixed) or gameplay member walks
(variable). Fragments never declare a host template, member cell or machine socket list.

## Responsibility boundary

**Owns**: the fragment JSON schema (`fragments/<id>.json`) and index (`socket_fragments.json` under
`assets/stellurgy/machine_visuals/`), `SocketFragment` slot instantiation, `SocketFragmentLibrary`
load/validation/refusal law and role lookup, and fragment loading/consumption seams in
`SocketRenderContext` and `VariableCompositionWorldPart`.

**Does NOT own**: fixed socket instance placement (`id`, `cell`, `translation`, `frame`, `forward`,
`up`, `sizeClass`, `envelope` in machine `machine_visuals/<machine>.json`, `MECH-CLR-51`/`INV-CLR-51`),
gameplay member connectivity or scans (`weapons`, `hyperdrive`), `PartVisualResolver` matching
(`INV-CLR-49`), `VariableDetailCatalogue.auditModel` OBJ/MTL/palette/budget audit (`MECH-CLR-40`), or
offline P2 mesh generation (external asset tooling). No NBT key, packet, config flag or crafting
recipe belongs to fragments.

## Key types

| type | role |
|------|------|
| `VisualSpecCodec` | Single Gson parser for machine visual specs, part descriptor lists, socket fragments (`parseSocketFragment`) and fragment index (`parseSocketFragmentIndex`), sharing private `parseSockets`/`parseSocket` and `parseParts`/`parsePart` (`VisualSpecCodec.java:20-139`) `[V]` |
| `SocketFragment` | Immutable triple of `name`, slot `SocketSpec` and unmodifiable defensive `parts` list with `instantiate` deriving an instance `SocketSpec` at explicit caller coordinates (`SocketFragment.java:18-92`) `[V]` |
| `SocketFragmentLibrary` | Immutable load result mapping accepted fragment names to fragments, concatenated `parts`, `fragmentForRoles` and `Refusal` list, with `INDEX_ASSET` and `FRAGMENT_ASSET_DIR` compile-time string constants (`SocketFragmentLibrary.java:27-31,36-57,76-163`) `[V]` |

## Mechanics

- **MECH-CLR-41 [V]** Socket JSON fragment schema, loading and runtime realisation. A fragment file at
  `assets/stellurgy/machine_visuals/fragments/<id>.json` is `{version: 1, fragment: "<id>", sockets: [<one socket>], parts: [<non-empty PartDescriptor list>]}`:
  it uses the exact `sockets` and `parts` element shapes of `machine_visuals` parsed by
  `VisualSpecCodec`'s shared `parseSocket`/`parsePart` entry points (`VisualSpecCodec.java:20-56,91-139`),
  and is wrapped by `SocketFragment` (`SocketFragment.java:18-31`). Its single `socket` is a slot
  interface, not a placed machine socket: `cell` must be `[0,0,0]`, `sizeClass` is `CELL`/`RUN`/`ASSEMBLY`
  (`SocketSpec` `SizeClass`), `frame` is `CHASSIS`/`YAW`/`PITCH`/`CAPTURE_NORMALIZED`, `forward`/`up` obey
  `SocketSpec` orthonormal-basis tolerances without re-orthogonalisation, and `envelope` is the union
  local AABB of its parts' OBJ vertices in shipped files, with runtime vertex containment checked (`SocketFragmentLibrary.java:173-178,314-335`, `SocketSpec.java:41-93`).
  `index` `socket_fragments.json` is `{version: 1, fragments: [<unique [a-z0-9_]+ ids>]}` read by
  `VisualSpecCodec.parseSocketFragmentIndex` so resource packs can override or extend the fragment set
  with no Java name list (`VisualSpecCodec.java:59-89`). `SocketFragmentLibrary.load` reads each id's JSON
  from `FRAGMENT_ASSET_DIR + id + ".json"` via an `AssetTextLookup`, parses only through
  `VisualSpecCodec.parseSocketFragment`, runs slot/part checks and `VariableDetailCatalogue.auditModel`
  for each part, checks OBJ envelope vertex containment and named group structure, and checks
  self- and cross-fragment `PartVisualResolver` resolution (`SocketFragmentLibrary.java:76-123,165-345`).
  Part `role` and slot `acceptsVisualRoles` entries must belong to the closed visual role vocabulary
  `motor`, `barrel`, `muzzle`, `feed`, `cooling`, `emitter`, `hatch`, `coil`, `cell`, `sink`
  (`SocketFragmentLibrary.java:182-187,209-221,348-366`). A refused fragment is recorded as a `Refusal`
  (fragment id, reason code, summary naming both fragment id and cause) and never enters `getFragment`,
  `fragmentForRoles` or `getParts`; valid fragments in the same load remain accepted, and `getParts()`
  concatenates accepted `parts` in index order (`SocketFragmentLibrary.java:86-123,131-163`).
  Fixed runtime: `SocketRenderContext` loads index and fragments in its constructor via `readAssetText`
  (`openAsset` asks `Minecraft.getResourceManager().getResource` first and falls back to classpath
  only when the resource manager lacks or fails the asset), logs each refusal once per
  `(fragmentId, reasonCode)` on instance `reportedOnceKeys`, and builds `partResolver` from
  `library.getParts()` (`SocketRenderContext.java:50-51,60-64,520-556,600-650,652-662`). In `renderSockets`
  a machine socket resolves its occupant only when `fragmentInterfaceFailure` finds a unique fragment
  for the machine socket's `acceptsVisualRoles` whose `sizeClass` equals the machine socket's and whose
  `envelope` lies inside the machine socket's envelope (±`1e-6`); otherwise `outcomes` gets a failed
  `SocketPartOutcome` with reason `FRAGMENT_UNAVAILABLE`, `FRAGMENT_SIZE_CLASS_MISMATCH` or
  `FRAGMENT_ENVELOPE_MISMATCH`, which enters the host `SocketSnapshot` via `state.tracker.advance`, is
  reported once per revision by `CompositionFailureReporter`, draws no detail (`drawSocketDetail`
  early-returns on `!outcome.isSuccess()`), and leaves `Hull` and world blocks unchanged
  (`SocketRenderContext.java:107-145,162-189,558-579`, `MECH-CLR-35` `INV-CLR-50`/`INV-CLR-55`).
  Variable runtime: `VariableCompositionWorldPart` stores instance `fragmentsLibrary` beside
  `catalogue`/`generator` and loads the index plus fragments in `ensureCatalogue` on the client game
  thread via `assetLookup` → `readAssetText` (`Minecraft.getResourceManager().getResource`), logging each
  refused fragment once per `(fragmentId, reasonCode)` on instance `reportedFragmentRefusals`
  (`VariableCompositionWorldPart.java:78-91,288-290,405-431,994-1021`). `catalogue` wraps `lib.getParts()`
  and `generator` receives `(catalogue, lib)`. On `TextureStitchEvent.Post` `reloadCachesKeepingNotices`
  invalidates active hosts keeping their last notice, deletes detail lists, clears `fragmentsLibrary`,
  `catalogue`, `generator`, `details` and `catalogueFailed`, and resets `failedForCurrentNotice` on all
  hosts so fragment JSON and model updates re-load and failed hosts re-bake (`VariableCompositionWorldPart.java:813-837`,
  `VariableCompositionClientEvents.java:73-83`). The generator asks `fragments.fragmentForRoles` for each
  non-barrel detail role and instantiates `SocketFragment.instantiate(instanceId, [dx,dy,dz], [dx,dy,dz], forward)`:
  `instantiate` sets instance `id`, `cell`, explicit `forward`, fragment `up`/`frame`/`sizeClass`/envelope/
  `acceptsVisualRoles` and `translation = anchor - 0.5*(right + up + forward) + fragment.translation`
  where `right = up × forward`, so `mapLocal(0.5,0.5,0.5) = anchor + fragment.translation`
  (`SocketFragment.java:50-71`, `VariableCompositionGenerator.java:67-74,286-308,322-344,377-397`).
  `forward` is `fragment.forward` for `emitter` and otherwise `(dx/r, 0, dz/r)` for `r = hypot(dx,dz) > 1e-9`
  or `fragment.forward` on-axis (`VariableCompositionGenerator.java:487-497`). A role with no unique
  loaded fragment aborts generation atomically with `FRAGMENT_UNAVAILABLE` (summary names family,
  revision, role and refusal summaries/codes, `composition == null`), and an `instantiate` refusal aborts
  with `FRAGMENT_INVALID` (`VariableCompositionGenerator.java:287-299,323-335,378-390,460-485`).
  `bakeCandidate` routes any failed `GeneratedCompositionResult` into `applyBake` with null `composition`
  and the generator's reason code, where `REJECTED_INVALID` clears active lists and `composition`, sets
  `failedForCurrentNotice`, rebuilds suppression and logs one `WARN` per `(forRevision, reasonCode)` saying
  `fell back to real blocks`, leaving member blocks unsuppressed and turret rendering on its legacy loop
  (`VariableCompositionWorldPart.java:344-370,220-236`, `MECH-CLR-39`). If the fragment index itself is
  missing or invalid, `catalogueFailed` becomes true and due hosts fail with `CATALOGUE_UNAVAILABLE`
  through the same `applyBake` fallback (`VariableCompositionWorldPart.java:334-339,405-431`).

## State & persistence

No NBT key, save file, network packet, crafting recipe or config flag is read or written by socket
fragments (`config-flag` surface empty). `INDEX_ASSET` and `FRAGMENT_ASSET_DIR` are compile-time
constant strings (`SocketFragmentLibrary.java:27-31`). Runtime fragment libraries, derived
catalogues/generators and refusal dedup sets live only on `SocketRenderContext` or per-client-world
`VariableCompositionWorldPart` instances (`SocketRenderContext.java:50-54,60-64`,
`VariableCompositionWorldPart.java:86-91`); nothing static is mutated. Fragment data is immutable and
replaced whole on reload.

## Invariants

- **INV-CLR-56 [T][SYS]** Fragment codec and slot instantiation law: `VisualSpecCodec.parseSocketFragment` and `parseMachineVisualSpec` produce `SocketSpec` objects with equal `id`, `frame`, `cell`, `translation`, `forward`, `up`, `sizeClass`, envelope `min`/`max` and `acceptsVisualRoles` for the same socket JSON object, and `parseSocketFragment` `getParts()` equals `parsePartDescriptors` output field-for-field (`id`, `variants`, `role`, `band`, `sizeClass`, `model`, `expectedTriangles`) for the same descriptor objects; `parseSocketFragment` returns a `SocketFragment` whose `getName()` is `fragment`, `getSocket()` is `sockets[0]` and `getParts()` is an unmodifiable list (calling `add` on it throws `UnsupportedOperationException`), and throws `IllegalArgumentException` on non-object JSON root, `version != 1`, missing or blank `fragment`, `sockets` absent/not an array/empty/having `2` entries, non-object `sockets` entry, unknown `frame`, `sizeClass` outside `CELL`/`RUN`/`ASSEMBLY` (including `"fragment"`), non-unit or non-orthogonal `forward`/`up`, non-finite `translation`, envelope with non-finite bound or `min[i] >= max[i]`, empty `acceptsVisualRoles`, missing or non-array `parts`, non-object `parts` entry, `band` outside `V0`–`V3`, or `expectedTriangles <= 0` (`VisualSpecCodec.java:42-56,91-139`, `SocketFragment.java:18-31`, `SocketSpec.java:41-73`, `PartDescriptor.java:18-49`). `parseSocketFragmentIndex` returns an unmodifiable `List<String>` in input order for version `1` with unique `[a-z0-9_]+` ids and throws `IllegalArgumentException` on `version != 1`, missing/non-array/empty `fragments`, duplicate id, an id not matching `[a-z0-9_]+` (uppercase, space or empty) or a non-string entry (`VisualSpecCodec.java:59-89`). `SocketFragment.instantiate(instanceId, instanceCell, anchor, forward)` returns a `SocketSpec` with `getId()` equal to `instanceId`, `getCell()` equal to `instanceCell` as an independent copy, fragment slot `frame`, `up`, `sizeClass`, envelope `min`/`max` and `acceptsVisualRoles`, `getForward()` equal to explicit `forward`, and `mapLocal(0.5,0.5,0.5)` equal to `anchor + fragment.translation` within `1e-9` for both zero and non-zero `fragment.translation` and non-axis `forward`, and throws `IllegalArgumentException` on null or length-`2` `instanceCell`, null or `NaN`/`Infinity` `anchor`, and null, non-finite or non-unit `forward` (`SocketFragment.java:50-92`, `SocketSpec.java:41-73`). Pinned by `SocketSpecValidatorLawsTest#fragmentCodecAndSlotInstantiationLaws`. FOR: maintainer ruling 2026-12-21, verbatim: «F1-F8 выглядят нормально» (gloss: F1-F8 look fine), ratifying F1 fragment non-competition with host templates, and maintainer ruling 2026-12-25, verbatim: «Окэй погнали по этому плану» (gloss: OK, go with this plan), ratifying one shared fragment schema and codec.
- **INV-CLR-57 [T][SYS]** Fragment library validation, isolation and refusal codes: `SocketFragmentLibrary.load(null, lookup)`, `load(ids, null)` and a null or blank entry in `fragmentIds` throw `IllegalArgumentException`; `SocketFragmentLibrary.empty()` has null `getFragment`/`fragmentForRoles`, empty `getParts()` and empty `getRefusals()`; `load` over valid fragments accepts them so `getFragment` returns each by name, `getParts()` is an unmodifiable concatenation of accepted fragments' `parts` in requested order whose size equals the sum of per-fragment `getParts()` sizes and `getRefusals()` is unmodifiable, and `fragmentForRoles` returns the unique loaded fragment containing all `roles` and `null` for `null`/`empty` `roles` or no matching role (`SocketFragmentLibrary.java:76-89,126-163`). A refused fragment is absent from `getFragment` and contributes nothing to `getParts()` while other valid fragments in the same call stay accepted; every `Refusal` in `getRefusals()` has non-blank `fragmentId`, non-blank `reasonCode` and non-blank `summary` containing that `fragmentId`, and `load` never propagates fragment content or lookup `RuntimeException`s as throws (`SocketFragmentLibrary.java:86-123,165-294,369-375`, `SocketFragmentLibrary.java:36-57`). Each invalid case yields its exact `reasonCode`: `FRAGMENT_MISSING` (fragment JSON null or blank), `DUPLICATE_FRAGMENT_ID` (id repeated in `fragmentIds` after acceptance), `FRAGMENT_SCHEMA_INVALID` (malformed JSON text, `version != 1`, `sockets` size `2`, unknown `frame`, unknown `sizeClass`, non-orthogonal `forward`/`up` or `envelope` `min[i] == max[i]`), `FRAGMENT_NAME_MISMATCH` (`fragment` field differs from requested id), `FRAGMENT_CELL_NOT_ORIGIN` (`cell` not `[0,0,0]`), `FRAGMENT_PARTS_EMPTY` (empty `parts` array), `UNKNOWN_VISUAL_ROLE` (role outside the closed ten-role set in slot `acceptsVisualRoles` or in `part.role`), `ROLE_MISMATCH` (known `part.role` absent from slot `acceptsVisualRoles`), `SIZE_CLASS_MISMATCH` (part `sizeClass` differs from slot `sizeClass`), `INVALID_PART_ID` (part `id` lacking `domain:path` or with empty domain), `EMPTY_VARIANTS` (`variants` empty or holding a blank string), `MODEL_LOCATION_INVALID` (`model` missing colon, not ending `.obj` or not lowercase), `DUPLICATE_FRAGMENT_MODEL` (same `model` twice in one fragment or already used by an earlier accepted fragment), `ENVELOPE_VIOLATION` (an OBJ `v` vertex outside `envelope` `[min,max]` ±`1e-6` on an envelope that still has `min < max`), `OBJ_GROUP_MISSING` (OBJ faces left with no named `o`/`g` group header), `DUPLICATE_DESCRIPTOR` from self- or cross-fragment `PartVisualResolver` collision (two descriptors in one fragment or across two otherwise valid fragments sharing `id`, `variant`, accepted `role` and `sizeClass` with distinct model locations — later fragment refused, first fragment's `parts` retained) (`SocketFragmentLibrary.java:86-115,165-345,348-365`). Model and MTL audit refusals from `VariableDetailCatalogue.auditModel` pass through with their exact `reasonCode`: `FRAGMENT_BUDGET_EXCEEDED` (`expectedTriangles` `321`), `TRIANGLE_COUNT_MISMATCH` (`expectedTriangles` off by `1` from OBJ fan count while `<= 320`), `MISSING_OBJ` (`.obj` asset absent), `MISSING_MTL` (`.mtl` asset absent), `MTLLIB_MISMATCH` (`mtllib` name changed), `MALFORMED_FACE` (`v//vn` changed to `v/vn`), `PALETTE_OUTSIDE_BAND` (`usemtl` switched to another band's material) and `KD_MISMATCH` (a used material's `Kd` changed to `Kd 0.1 0.2 0.3`), while a `RuntimeException` thrown by the lookup during `auditModel` becomes `MODEL_AUDIT_READ_FAILED` (`SocketFragmentLibrary.java:245-254`, `VariableDetailCatalogue.java:113-256`). Pinned by `PartVisualResolutionLawsTest#fragmentLibraryRefusalsAreNamedAndIsolated`. FOR: maintainer ruling 2026-12-21, verbatim: «F1-F8 выглядят нормально» (gloss: F1-F8 look fine), ratifying F5 fragment budget, F7 closed visual roles and announced per-fragment refusal without stand-ins.
- **INV-CLR-58 [T][SYS]** Shipped fragments and variable generator slot realisation/fallback: loading the real `assets/stellurgy/machine_visuals/socket_fragments.json` index via `VisualSpecCodec.parseSocketFragmentIndex` and `SocketFragmentLibrary.load` over a classpath asset reader gives an empty `getRefusals()`, non-null `getFragment` for every index id, `getParts().size()` equal to the sum of per-fragment `getParts()` sizes, and `new VariableDetailCatalogue(lib.getParts()).auditAll(lookup)` returning `isOk()` true, `reasonCode` `"OK"`, `auditedModels` equal to `lib.getParts().size()` and `measuredTrianglesByModel` equal to each descriptor's `expectedTriangles` (`SocketFragmentLibrary.java:27-28,76-123,156-158`, `VariableDetailCatalogue.java:97-111`). Every loaded fragment has slot `cell` `[0,0,0]`, part `sizeClass` equal to slot `sizeClass`, part `role` in slot `acceptsVisualRoles`, each `expectedTriangles` in `1..320` and equal to an independent OBJ `f`-line `n-2` sum, and slot `envelope` `min`/`max` equal to the union AABB of its parts' OBJ `v` vertices within `1e-6` (`SocketFragmentLibrary.java:165-345`). A `VariableCompositionGenerator(catalogue, library)` built over `new VariableDetailCatalogue(library.getParts())` realises turret non-barrel, hyperdrive `coil` and jump capacitor `cell`/`sink` detail sockets from the fragment bound for each role: each non-run `SocketSpec` has `sizeClass`, envelope `min`/`max`, `frame` and `up` equal to the bound fragment slot's, `mapLocal(0.5,0.5,0.5)` equal to `(dx + t[0], dy + t[1], dz + t[2])` within `1e-9` for `t = fragment.socket.translation`, `forward` equal to `fragment.socket.forward` for `emitter` and otherwise `(dx/r, 0, dz/r)` for `r = hypot(dx,dz) > 1e-9` (or `fragment.socket.forward` on-axis), and `outcome.model` and `expectedTriangles` equal to the fragment `parts` descriptor for that cell's registry id (`VariableCompositionGenerator.java:67-74,286-308,322-344,377-397,487-497`). When a role's fragment is missing (`FRAGMENT_MISSING` refusal) or refused at load (`FRAGMENT_SCHEMA_INVALID` refusal), it is absent from `getFragment` and the generator fails builds requiring that role atomically (`isOk()` false, `getComposition()` null, `reasonCode` `FRAGMENT_UNAVAILABLE`, summary containing the role and the refusal code) while a turret build needing only still-loaded fragments still succeeds (`VariableCompositionGenerator.java:287-288,323-324,378-379,460-476`). Pinned by `VariableCompositionLawsTest#fragmentSourcedSlotsAndMissingFragmentFallback`. FOR: maintainer ruling 2026-12-21, verbatim: «F1-F8 выглядят нормально» (gloss: F1-F8 look fine), ratifying pattern-first composition over real member cells and whole-revision fallback.
- **INV-CLR-59 [T][BEH]** Fixed runtime consumes loaded fragment descriptors into drawn socket detail: on a formed north-facing lathe with `libvulpes:enhancedmotor` (`facing=east`) as the master-bound `TilePlaceholder` replaced state at socket `drive.0` and the player standing on a client-held floor looking at the lathe, `socket_detail_draw` records linked after a fresh client `mark()` solely by controller `x,y,z` and `socket` (`drive.0`) carry `model` and `tris` equal to the `model` and `expectedTriangles` of the `libvulpes:enhancedmotor` `PartDescriptor` in `socket_frag_fixed_part` records read from `SocketRenderContext`'s loaded `fragmentLibrary` (linked by `x,y,z`, `socket` and `partId` after that same `mark()`), with `socket_detail_draw` reporting `ok` `true`, `drew` `true` and `keyId` `libvulpes:enhancedmotor`, non-blank `jsonPack` and `objPack` names from the client `ResourceManager` on the fragment-side records proving the fragment JSON and part OBJ were served by resource packs, and `assertInstrumentRan` passing for both `socket_frag_fixed_part_trace` and `socket_detail_draw_trace` (`SocketRenderContext.java:60-64,109-145,162-189,520-579,636-650`). Pinned by `V0MetalworkingModelCaptureGroupTest#fragmentDescriptorsReachFixedSocketDrawnDetail`. FOR: maintainer ruling 2026-12-21, verbatim: «F1-F8 выглядят нормально» (gloss: F1-F8 look fine), ratifying real occupant identity without stand-ins on fixed hosts fed by socket fragments.
- **INV-CLR-60 [T][BEH]** Variable runtime consumes loaded fragment descriptors into composition outcomes: on a valid client-tracked turret of six members (four vertical `gunbarrel`, one `gunammofeed`, one `guncooling`, `turret` controller placed last), client `var_vc_notice` linked after a pre-controller `mark()` by controller `x,y,z` yields `noticeRev`, and `var_vc_frag_src` records from `VariableCompositionWorldPart`'s `fragmentsLibrary.getParts()` and `var_vc_frag_comp` records from `applyBake`'s `GeneratedComposition` detail outcomes, linked solely by controller `x,y,z` and `rev` equal to that exact `noticeRev` string (never by `applied`, `reason` or `model`), have equal `libId` (`identityHashCode` of the same `fragmentsLibrary` instance) and, for both `stellurgy:gunammofeed` and `stellurgy:guncooling`, equal `model` and `tris` between the fragment `PartDescriptor` and the composition detail outcome (`model` from `outcome.getModel()`, `tris` from `outcome.getExpectedTriangles()`), with `assertInstrumentRan` passing for `var_vc_frag_src_trace` and `var_vc_frag_comp_trace` (`VariableCompositionWorldPart.java:87,205-249,405-431`, `VariableCompositionGenerator.java:286-308,487-497`). Pinned by `WeaponClientGroupTest#fragmentDescriptorsReachVariableCompositionOutcomes`. FOR: maintainer ruling 2026-12-21, verbatim: «F1-F8 выглядят нормально» (gloss: F1-F8 look fine), ratifying replica composition matching fragment-declared detail parts on real member cells.

## Failure modes & edge cases

- [V] `SocketFragmentLibrary.load` catches per-fragment lookup `RuntimeException`s on file reads as
  `null` (`FRAGMENT_MISSING`) and `RuntimeException`s from `auditModel` as `MODEL_AUDIT_READ_FAILED`,
  so one broken resource-pack asset never aborts other fragments (`SocketFragmentLibrary.java:96,245-251,369-375`).
- [V] An empty `fragmentIds` list to `load` returns a library with no accepted fragments and no refusals
  (the loop never runs), distinct from null arguments which throw (`SocketFragmentLibrary.java:78-123`).
  `fragmentForRoles` returns `null` when more than one loaded fragment accepts all requested roles
  (`SocketFragmentLibrary.java:139-153`).
- [V] In fixed runtime a fragment interface mismatch (`FRAGMENT_SIZE_CLASS_MISMATCH` or
  `FRAGMENT_ENVELOPE_MISMATCH`) refuses socket detail even when an occupant placeholder is present and
  valid, while chassis `Hull` still draws (`SocketRenderContext.java:109-114,135-138,558-579`).
- [V] In variable runtime a non-zero fragment `translation` shifts the instantiated socket's local
  origin away from the exact cell centre by `fragment.translation` (`mapLocal(0.5,0.5,0.5)` equals
  `anchor + translation`, not bare `anchor`); shipped fragments declare `[0,0,0]` local translation
  (`SocketFragment.java:61-67`). Invalid explicit `forward` (non-unit relative to `up`) is refused by
  `SocketSpec` inside `instantiate` and surfaces in the generator as atomic `FRAGMENT_INVALID`
  (`SocketFragment.java:50-71`, `VariableCompositionGenerator.java:478-485`).

## Integration seams

- **Assets (C7, resource packs):** `assets/stellurgy/machine_visuals/socket_fragments.json` and
  `assets/stellurgy/machine_visuals/fragments/<id>.json` loaded through `ResourceManager` in both
  runtimes (`SocketRenderContext.java:520-556,600-650`, `VariableCompositionWorldPart.java:405-431,994-1021`).
  Fixed machine socket lists stay in `machine_visuals/cuttingmachine.json`, `lathe.json`,
  `precisionassemblingmachine.json` (`SocketRenderContext.java:581-598`, `MECH-CLR-35`).
- **Shared audit and resolution:** `VariableDetailCatalogue.auditModel` is the single OBJ/MTL/palette/budget
  audit law used by the fragment loader (`SocketFragmentLibrary.java:81-82,245-254`,
  `VariableDetailCatalogue.java:113-256`); `PartVisualResolver` remains the single descriptor match law
  (`PartVisualResolver.java:28-87`).
- **Authoring side (outside runtime):** P2 pipeline `fragment_library.py` measures OBJ vertices and fan
  triangle counts from exported `.obj` files to fill `envelope` and `expectedTriangles` and writes the
  index; `validate.py` re-derives schema, basis, role, size, budget, OBJ/MTL, palette, envelope and group
  checks offline. Runtime never reads P2 manifests or style dictionary files.

## Config surface

None. No config flag disables fragments; invalid or absent fragments fall back through the intrinsic
fixed `FRAGMENT_*` failed-outcome path or variable `REJECTED_INVALID` real-blocks path described in
`MECH-CLR-41`.

## Test coverage

`INV-CLR-56` and `INV-CLR-57` are pure unit-tier `[SYS]` laws and `INV-CLR-58` pins shipped fragment and
generator slot `[SYS]` laws in unit tier. `INV-CLR-59` and `INV-CLR-60` are booted client mechanics
joints on existing shared client groups (`V0MetalworkingModelCaptureGroupTest` and
`WeaponClientGroupTest`). Exact pinning methods are named on each clause's `Pinned by` line and checked
mechanically in both directions by the build's test-binding check; no method list is duplicated here.

## Open questions

None.
