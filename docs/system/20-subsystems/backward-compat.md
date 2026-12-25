---
id: backward-compat
owns: [backwardCompat/]
entrypoints: [WavefrontObject#<init>, WavefrontObject#loadObjModel, WavefrontObject#tessellateAll]
depends-on: []
depended-by: [client-render]
contracts: []
confidence: high
---

## Purpose

A self-contained Wavefront `.obj` mesh importer and OpenGL renderer. Despite the package name
`backwardCompat` (and the 00-index "legacy save/registry migration" label), this subsystem performs
**no save-format or registry migration** — it is a vendored copy of the classic Forge
`AdvancedModelLoader`/`WavefrontObject` code, kept because Forge dropped the built-in OBJ classes
these renderers were written against. It parses `.obj` text into `Vertex`/`TextureCoordinate`/`Face`/
`GroupObject` and streams faces into a `BufferBuilder` for entity/tile/armor renderers.

## Responsibility boundary

Owns: parsing `.obj` model text; per-group tessellation into a `BufferBuilder`; `ModelFormatException`.
Does NOT own: model file lookup/degradation policy (`client.render.ModelResourceLoader` in `client-render`,
and `WavefrontObject.required` at `WavefrontObject.java:105-111`), texture binding, GL state setup, or
world/save state. Holds **no persistent state** — a `WavefrontObject` lives in the field of the renderer
that loaded it.

## Key types

| class | role |
|-------|------|
| `WavefrontObject` | parser + render facade; holds parsed `vertices/vertexNormals/textureCoordinates/groupObjects` lists |
| `GroupObject` | one `g`/`o` (or implicit `Default`) group: name, `Face` list, `glDrawingMode`, `VertexFormat drawMode` |
| `Face` | polygon: `Vertex[] vertices`, `Vertex[] vertexNormals`, `Vertex faceNormal`, `TextureCoordinate[]` |
| `Vertex` | mutable float `x,y,z` (also reused for normals) |
| `TextureCoordinate` | mutable float `u,v,w` |
| `ModelFormatException` | checked exception for line-format, face-arity, face-index or IO failures (`ModelFormatException.java:5-17`) |

## Mechanics

- **MECH-BCMP-01 — Resource-backed construction and `required`.** `WavefrontObject(ResourceLocation)`
  opens through the client resource manager when LWJGL and a `Minecraft` resource manager exist
  (resource packs honoured), else from classpath `assets/<domain>/<path>` (`WavefrontObject.java:62-99`);
  a null stream becomes `ModelFormatException` with `FileNotFoundException` cause and IO failure becomes
  `ModelFormatException` (`:51-59`). The `(String, InputStream)` ctor parses without `Minecraft`
  (`:113-116`). Static `required(ResourceLocation)` on `ModelFormatException` throws `IllegalStateException`
  naming the resource (`:105-111`) and serves non-TESR OBJ renderers. `ModelResourceLoader` uses the stream
  ctor with `resource.toString()` as `fileName` (`ModelResourceLoader.java:38`).
- **MECH-BCMP-02 — Line-classified parse and group lifecycle.** `loadObjModel` reads lines, collapses
  whitespace and trims, then dispatches by prefix (`WavefrontObject.java:208-246`). `vt` appends to the
  model-wide `textureCoordinates` table only (`:222-226`). `f` opens an implicit `"Default"` group when no
  group is open (`:227-231`) and appends the parsed face (`:233-235`). `g`/`o` closes the open group via
  `addCompletedGroup` into `groupObjects` and opens the new group (`:236-245`); at EOF any open group is
  closed the same way (`:248-250`). Every group in `groupObjects` passed through `addCompletedGroup`
  (`:276-298`). `finally` closes `reader` and `inputStream` only when non-null so close never masks the
  parse failure (`:253-269`). Each parse method validates its line against a precompiled regex, else
  throws `ModelFormatException` (`:400-419,439-457,562-576`).
- **MECH-BCMP-03 — 1-based index resolution and face-index errors.** Face tokens (`v`, `v/vt`, `v//vn`,
  `v/vt/vn`) resolve as `list.get(index - 1)` inside a guarded block (`WavefrontObject.java:483-542`).
  `NumberFormatException` or `IndexOutOfBoundsException` (index `0`, index past list end, missing sub-token
  slot, integer overflow on long digits) is wrapped by `faceIndexError` in `ModelFormatException` with
  message `Error parsing entry ('...', line N) in file '...' - Invalid face index: ...` and the original
  exception attached via `initCause` (`:540-541,554-560`). Tokens failing the face regexes throw
  `ModelFormatException` `Incorrect format` (`:462,538,544`). Face normal is a cross product of two edges
  (`Face.java:61-70`).
- **MECH-BCMP-04 — Primitive-mode inference.** A group's `glDrawingMode` is inferred from its first face:
  3 tokens → `GL_TRIANGLES`, 4 → `GL_QUADS`; a later face of the other arity in the same group throws
  `ModelFormatException` (`WavefrontObject.java:469-481`), including on an implicit `"Default"` group
  because `parseFace` runs after `currentGroupObject` is set. A group with no faces keeps `glDrawingMode == -1`.
- **MECH-BCMP-05 — Texture-V flip.** `vt` V-coordinate is stored as `1 - v` (OBJ bottom-left origin to
  Minecraft top-left). `WavefrontObject.java:445-448`.
- **MECH-BCMP-06 — Face-derived `drawMode` and group rendering.** `addCompletedGroup` sets group `drawMode`
  from its faces, never from `vt` line position: `POSITION_TEX_NORMAL` if at least one face has non-null
  non-empty `textureCoordinates`, else `POSITION_NORMAL` (`WavefrontObject.java:276-298`). In a
  `POSITION_TEX_NORMAL` group a face without texture coordinates receives one `(0,0)` `TextureCoordinate`
  per vertex (`:289-293,300-306`), so every face's UV-array presence agrees with `drawMode`. `GroupObject`
  also initialises `drawMode` to `POSITION_NORMAL` in its constructor (`GroupObject.java:26-31`).
  `Face.addFaceForRender` emits `pos().tex().normal()` when `textureCoordinates` is non-null and non-empty
  (with a `0.0005` UV inset from the face's average UV) and `pos().normal()` otherwise, using `faceNormal`
  rather than per-vertex `vertexNormals` (`Face.java:28-57`).
  `renderAll` iterates `groupObjects` calling `groupObject.render()` per group (`WavefrontObject.java:314-318`).
  `renderOnly`/`renderPart`/`renderAllExcept` also call `groupObject.render()`, which opens and draws one
  buffer with that group's `glDrawingMode` and `drawMode` only when `GroupObject.java:36`'s guard holds
  (`faces.size() > 0`, `glDrawingMode != -1`, `drawMode != null`, `GroupObject.java:34-42`).
  Selectors match names case-insensitively; a name no group
  carries matches nothing (`WavefrontObject.java:328-336,350-356,368-381`). The `BufferBuilder`-taking
  `tessellateAll`/`tessellateOnly`/`tessellatePart`/`tessellateAllExcept` (`:321-325,339-347,359-365,384-398`)
  call `groupObject.render(buffer)` (`GroupObject.java:45-51`) without calling `buffer.begin`: the caller
  owns `buffer.begin` and must pass a format matching the groups' `drawMode`. All render methods are
  `@SideOnly(CLIENT)`.

## State & persistence

None. No NBT keys, no registry names, no config flags, no packets, no mixins. All fields are in-memory
geometry (`WavefrontObject.java:41-46`); instances are held by renderers (`RendererLathe.java:16`,
`RenderBeacon.java:17`, `RendererBrokenPart.java:23`, `RenderJetPack.java:16`).

## Invariants

- **INV-BCMP-01** — retired.
- **INV-BCMP-02** — retired.
- **INV-BCMP-03** — retired.
- **INV-BCMP-04** — retired.
- **INV-BCMP-05** — retired.
- **INV-BCMP-06 [T][SYS]** A `vt` line before any `o`/`g`/`f` line is accepted as part of the standard OBJ
  header block: it stores its texture coordinate and never requires an open group, and the model parses to
  its own groups and faces. Each group's `drawMode` is decided by whether that group's faces carry texture
  coordinates (`POSITION_TEX_NORMAL` for textured groups, `POSITION_NORMAL` for untextured groups), not by
  header `vt` presence. `WavefrontObject.java:222-226,276-296`. Pinned by
  `WavefrontParserContractTest#headerTextureCoordinatesBeforeGroupsParseByFaceUsage`.
  REGIONS: `header vt with untextured group`, `header vt with textured group`. FOR: INV-CLR-17 — a model asset in standard OBJ header layout must load and draw its own geometry so a sound model is not mistaken for an unloadable one.
- **INV-BCMP-07 [T][SYS]** A face line naming an index of `0`, an index past the parsed vertex, texture or
  normal list, or an index overflowing integer digits fails parsing with `ModelFormatException` (never an
  escaping `IndexOutOfBoundsException` or `NumberFormatException`) carrying the underlying failure in its
  cause chain; a face line failing token/sub-token syntax validation likewise throws `ModelFormatException`.
  Every such message names the line number (`line N`), the model `fileName` and the offending entry.
  `WavefrontObject.java:483-545,554-560`. Pinned by
  `WavefrontParserContractTest#badFaceIndicesThrowModelFormatExceptionNamingLineAndFile`.
  REGIONS: `zero face index`, `out-of-range vertex index`, `out-of-range texture or normal index`, `oversized index digits`, `malformed sub-token format`. FOR: INV-CLR-17 — callers that render or degrade a model asset need format failures in one checked exception type, not unchecked index crashes escaping the parser.
- **INV-BCMP-08 [T][SYS]** `WavefrontObject.required(ResourceLocation)` returns the parsed model of a
  well-formed OBJ resource (its own groups, faces and vertices) and, when that resource fails with
  `ModelFormatException`, throws `IllegalStateException` whose message contains `resource.toString()` and
  whose cause chain contains the `ModelFormatException` and the underlying index or number failure — never
  leaking a raw unchecked parser exception. Without a client resource manager the resource is read from
  classpath `assets/<domain>/<path>` (`WavefrontObject.java:62-73,105-111`). Pinned by
  `WavefrontParserContractTest#requiredReturnsModelOrFailsWithIllegalStateNamingResource`.
  REGIONS: `well-formed model resource`, `malformed face index resource`. FOR: INV-CLR-17 — a renderer loading through required must fail at construction naming the broken model or draw that model itself, never crash later on an unnamed failure.
- **INV-BCMP-09 [T][SYS]** For every model `loadObjModel` accepts, every group in `groupObjects` (including
  an implicit `"Default"` group opened by `f` before any `g`/`o` and retained on group switch or at EOF) is
  non-null, has non-null `drawMode`, and for every face in it (`Face.java:42-56` emission rule) emits `.tex()`
  if and only if `drawMode == DefaultVertexFormats.POSITION_TEX_NORMAL` (and `pos().normal()` under
  `POSITION_NORMAL`); every non-empty group has `glDrawingMode` equal to `GL_TRIANGLES` or `GL_QUADS`
  matching its face arity, and no face is dropped. A mixed-UV group uses `POSITION_TEX_NORMAL` and gives its
  UV-less faces `(0,0)` coordinates while keeping textured faces' UVs (`WavefrontObject.java:227-250,276-298`,
  `GroupObject.java:26-36`). Pinned by `WavefrontParserContractTest#implicitDefaultGroupLoadsWithMatchingFormatAndDrawingMode` and
  `WavefrontParserContractTest#namedAndMixedGroupsKeepDrawModeConsistentWithEveryFace`.
  REGIONS: `Default untextured faces`, `Default textured faces`, `Default before named group`, `mixed UV group`, `named groups across shared vt header`. FOR: INV-CLR-17 — group and part selectors and renderAll draw a group into one buffer format and primitive mode, so a parsed group must declare the format its faces actually emit.
- **INV-BCMP-10 [T][SYS]** Every packaged `.obj` resource under the build's main resource roots
  (`src/main/resources` and `valkyrienskies/src/main/resources`) loads without throwing and yields group
  names in declaration order, per-group face counts and total vertex count equal to an independent count of
  the OBJ text, with every group's `drawMode` matching all of its faces' UV emission and every non-empty
  group's `glDrawingMode` matching its face arity. `WavefrontObject.java:208-250,276-298,469-481`. Pinned by
  `WavefrontParserContractTest#everyPackagedObjLoadsWithItsGroupsAndConsistentFormats`.
  REGIONS: `stellurgy OBJ assets`, `libvulpes OBJ assets`, `valkyrienskies OBJ assets`. FOR: INV-CLR-17 — the models shipped with the mod are sound inputs to the renderer's group draw paths.
- **INV-BCMP-11 [T][SYS]** Renderer `.obj` and literal group-selector bindings. Every literal
  `new ResourceLocation("<domain>:<path>.obj")` in Java source resolves to a packaged `.obj` asset at
  its lowercased path under exact case (`test/contract/AssetBindingsCheck.java:829-852`). Every literal
  group name passed to `renderOnly("…")` or `renderPart("…")` (`WavefrontObject.java:328-356`, which
  match case-insensitively) names a group that `WavefrontObject` builds from the single `.obj` bound to
  its receiver — an `o `/`g ` group line accepted by its group-line pattern after whitespace collapsing
  and trimming (`WavefrontObject.java:208-211`), the text after the first space
  (`WavefrontObject.java:562-576`), or the implicit `Default` group opened when faces precede
  any group (`WavefrontObject.java:227-245`) — and the receiver's binding is static and unambiguous:
  a literal model assignment, or a constructor-parameter model for which constructor invocations pass
  one distinct `.obj` literal. A literal group call on a receiver bound to zero or more than one
  `.obj` is reported, never silently skipped (`test/contract/AssetBindingsCheck.java:552-568,740-826`).
  This pins selector and file existence only, not visual appearance or frame drawing.
  REGIONS: `bound groups in packaged obj`, `missing group or unbound receiver`, `missing obj resource`.
  FOR: maintainer ruling 2026-12-25 «принимаю» on the Part B proposal block whose header he quoted verbatim, covering static `.obj` path and render group checkers, and maintainer ruling 2026-12-24 «при правках моделей и прочих ресурсов НЕ требуется запускать клиентские тесты, достаточно чекера корректности формата» (gloss: resource deltas are verified by static format and binding checkers, never by client or server boots).
  Pinned by
  `unit/AssetBindingsContractTest#rendererGroupAndObjLiteralsBindToPackagedModels` and
  `unit/AssetBindingsContractTest#groupSelectorCheckerRefusesTypoGroupsAndUnboundModels`.

## Failure modes & edge cases

- [V] Negative relative indices (`f -1 -2 -3`), non-integer tokens, missing sub-token digits and arity
  outside 3–4 fail the face regexes (`WavefrontObject.java:35-38`) and throw `ModelFormatException`
  `Incorrect format` at `:544` (no cause attached on that regex branch). Only positive 1-based OBJ indices
  are supported; relative negative indexing is outside this importer's grammar.
- [V] A mixed-UV group draws untextured faces with fallback UV `(0,0)` (`WavefrontObject.java:289-293`), so
  those faces sample texture texel `(0,0)` when texturing is enabled; no face is dropped.
- [V] An empty group (`o`/`g` with no `f` lines) stays in `groupObjects` with `faces` empty, `drawMode`
  `POSITION_NORMAL` and `glDrawingMode == -1` (`WavefrontObject.java:295,297`); `GroupObject.render()`
  never calls `buffer.begin` on it due to its `faces.size() > 0 && glDrawingMode != -1 && drawMode != null`
  guard (`GroupObject.java:36`).
- [V] Duplicate `g`/`o` names produce separate `GroupObject` entries in declaration order
  (`WavefrontObject.java:236-250,297`); `renderOnly`/`renderPart` match case-insensitive names and draw
  every matching group (`WavefrontObject.java:328-356`).
- [V] `tessellate*` methods taking a `BufferBuilder` write faces into whatever format the caller began on
  that buffer (`GroupObject.java:45-51`, `Face.java:40-58`). Passing a format different from the groups'
  `drawMode` misaligns elements because `Face` chooses `.tex()` from its own `textureCoordinates`.
- [V] `required` catches only `ModelFormatException` (`WavefrontObject.java:108`), sufficient for line,
  arity and face-index format errors; `ModelResourceLoader.load` additionally catches `RuntimeException`
  and degrades under `INV-CLR-26`/`INV-CLR-27` (`client-render/tile-renderers`).

## Integration seams

Client-render library. Upstream: `Minecraft` resource manager when LWJGL and a client resource manager
exist (`WavefrontObject.java:65-69,89-97`), classpath `assets/<domain>/<path>` otherwise (`:71-72`),
`Tessellator`/`BufferBuilder`/`DefaultVertexFormats`. Downstream: machine TESRs via `ModelResourceLoader`
(`ModelResourceLoader.java:38,81`) and non-TESR renderers via `WavefrontObject.required` (`WavefrontObject.java:105`).

## Config surface

None. No flag gates this subsystem.

## Test coverage

`WavefrontParserContractTest` (`testUnit`, routine fast tier run by `testUnit` and `check`, pinning
`INV-BCMP-06` through `INV-BCMP-10`) exercises `new WavefrontObject(String, InputStream)` and
`WavefrontObject.required` in a plain JVM. It predicts each face's `.tex()` emission from its
`textureCoordinates` presence (the branch `Face.java:42` takes) and compares it with `drawMode` without
opening a GL context or calling `buffer.begin`. Real `GroupObject.render()` buffer/GL drawing on packaged
models runs on a booted client in `LatheAnimationClientGroupTest` (`testClient`, covering machine
renderers using `renderOnly`/`renderPart` and `renderAll`). `ModelResourceLoaderTest` (`testUnit`,
`INV-CLR-26`/`INV-CLR-27`) checks `ModelResourceLoader.load` degradation including an out-of-range face
index whose logged cause chain carries `IndexOutOfBoundsException` inside `ModelFormatException`.
`AssetBindingsContractTest` (`testUnit`, pinning `INV-BCMP-11`) checks every literal
`renderOnly`/`renderPart` group argument against its bound `.obj`'s group names and every
`new ResourceLocation` `.obj` literal against packaged assets, without opening a GL context.

## Open questions
