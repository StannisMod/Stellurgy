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

A self-contained Wavefront `.obj` mesh importer and OpenGL renderer. Despite the
package name `backwardCompat` (and the 00-index "legacy save/registry migration"
label), this subsystem performs **no save-format or registry migration** — it is a
vendored copy of the classic Forge `AdvancedModelLoader`/`WavefrontObject` code, kept
because Forge dropped the built-in OBJ classes these renderers were written against.
It parses `.obj` text into `Vertex`/`TextureCoordinate`/`Face`/`GroupObject` and streams
those faces into a `BufferBuilder` for entity/tile/armor renderers.

## Responsibility boundary

Owns: parsing `.obj` model text (vertices, normals, texture coords, faces, groups);
per-group tessellation into a `BufferBuilder`; the `ModelFormatException` type.
Does NOT own: model file lookup/degradation policy (`client.render.ModelResourceLoader`, subsystem
`client-render`, and `WavefrontObject.required` at `WavefrontObject.java:62-68`), texture binding,
GL state setup, or any world/save state. Holds **no persistent state** — a `WavefrontObject` lives
only in the field of the renderer that loaded it.

## Key types

| class | role |
|-------|------|
| `WavefrontObject` | parser + render facade; holds parsed `vertices/vertexNormals/textureCoordinates/groupObjects` lists |
| `GroupObject` | one `g`/`o` group: name, list of `Face`, GL primitive mode (`glDrawingMode`), `VertexFormat drawMode` |
| `Face` | polygon: `Vertex[] vertices`, `Vertex[] vertexNormals`, `Vertex faceNormal`, `TextureCoordinate[]` |
| `Vertex` | mutable float `x,y,z` (also reused for normals) |
| `TextureCoordinate` | mutable float `u,v,w` |
| `ModelFormatException` | checked exception thrown on line-format, face-arity or IO failure; some malformed inputs (out-of-range face index, `vt` before any group) throw unchecked exceptions instead (`WavefrontObject.java:184,413`) |

## Mechanics

- **MECH-BCMP-01 — Resource-backed construction and `required`.** Constructing `WavefrontObject(ResourceLocation)`
  fetches the resource through `Minecraft.getResourceManager()` and delegates to
  `loadObjModel`; IO failure is wrapped in `ModelFormatException` (`WavefrontObject.java:47-56`).
  A second ctor accepts a raw `(String, InputStream)` and parses it without touching
  `Minecraft` (`WavefrontObject.java:70-73`). Static `required(ResourceLocation)` calls the
  resource ctor and on `ModelFormatException` throws `IllegalStateException` naming the
  resource (`WavefrontObject.java:62-68`); it is used by non-TESR OBJ renderers (entity UI ring,
  elevator capsule, hovercraft, jetpack, broken-part map and space-travel sky). `ModelResourceLoader`
  uses the stream ctor with the resource's `toString()` as `fileName` (`ModelResourceLoader.java:38`).
- **MECH-BCMP-02 — Line-classified parse.** `loadObjModel` reads line-by-line, collapses
  whitespace (`replaceAll("\\s+"," ").trim()`), and dispatches by prefix: `v `→vertex,
  `vn `→normal, `vt `→texcoord, `f `→face, `g `/`o `→group. Each parse method first
  validates the line against a precompiled regex, else throws `ModelFormatException`.
  `WavefrontObject.java:165-206,321-340,467-481`.
- **MECH-BCMP-03 — 1-based index resolution.** Face tokens (`v`, `v/vt`, `v//vn`,
  `v/vt/vn`) are split and each index resolved against the already-parsed lists with
  `list.get(idx-1)`, converting OBJ's 1-based indices to 0-based. Face normal is computed
  via a cross product of two edges (`face.calculateFaceNormal()`).
  `WavefrontObject.java:405-456`, `Face.java:61-70`.
- **MECH-BCMP-04 — Primitive-mode inference.** A group's `glDrawingMode` is inferred from
  the first face: 3 tokens → `GL_TRIANGLES`, 4 → `GL_QUADS`; a later face of the other
  arity in the same group throws `ModelFormatException`. `WavefrontObject.java:390-402`.
- **MECH-BCMP-05 — Texture-V flip.** `vt` V-coordinate is stored as `1 - v` to convert
  OBJ bottom-left origin to Minecraft top-left. `WavefrontObject.java:366-369`.
- **MECH-BCMP-06 — Group-scoped tessellation.** `tessellateAll/renderAll` and the
  `*Only`/`*Part`/`*AllExcept` selectors iterate `groupObjects` and push each `Face` into
  a `BufferBuilder` via `Face.addFaceForRender`, which emits pos/tex/normal per vertex with
  a small per-vertex texture inset (`textureOffset` default 0.0005). Selectors match group
  names case-insensitively, and a name no group carries simply matches nothing. All render methods are
  `@SideOnly(CLIENT)`. `WavefrontObject.java:227-302`, `Face.java:15-16,40-58`.

## State & persistence

None. No NBT keys, no registry names, no config flags, no packets, no mixins. All fields are
in-memory geometry (`WavefrontObject.java:40-45`); instances are held by the renderers that
load them (renderer instance fields such as `RendererLathe.java:16` and `RenderBeacon.java:17`,
`RendererBrokenPart.java:23`'s map, and `RenderJetPack.java:16`'s once-loaded static field).

## Invariants

- **INV-BCMP-01** — retired.
- **INV-BCMP-02** — retired.
- **INV-BCMP-03** — retired.
- **INV-BCMP-04** — retired.
- **INV-BCMP-05** — retired.

## Failure modes & edge cases

- [V] A `vt ` line encountered before any `g`/`o` or `f ` line dereferences `currentGroupObject`
  (still `null`) at `WavefrontObject.java:184` → `NullPointerException` (unchecked, not
  `ModelFormatException`). Faces guard `currentGroupObject == null` (`WavefrontObject.java:187`);
  texture coords do not.
- [V] `parseGroupObject` returns `null` only if the group name were empty (`WavefrontObject.java:473-475`),
  which its regex excludes; the `group.drawMode` assignment at `WavefrontObject.java:202` is outside
  the `group != null` check.
- [V] A face index outside the parsed vertex/normal/texcoord lists (`list.get(idx-1)`, including
  `0` or indices past the end) throws unchecked `IndexOutOfBoundsException`, and an oversized digit
  index throws unchecked `NumberFormatException` (`WavefrontObject.java:413-415,428-429,442-443,453`).
  Neither is wrapped in `ModelFormatException` here; callers that must not throw on malformed
  assets catch `RuntimeException` alongside it (see `INV-CLR-27` in `client-render/tile-renderers`).
- [V] A file with no groups and no faces leaves `currentGroupObject == null` and adds nothing to
  `groupObjects` (`WavefrontObject.java:208`); `groupObjects` never gains a null element from EOF,
  so `renderOnly`/`renderPart`/`tessellateAll` iterate an empty list without dereferencing null
  (`WavefrontObject.java:243-257`).
- [V] A face in a file before any `g`/`o` opens an implicit `"Default"` group
  (`WavefrontObject.java:187-189`) whose `drawMode` is never set (only the `vt` and `g`/`o` branches
  assign `drawMode`, `WavefrontObject.java:184,202`); drawing that group reaches
  `GroupObject.render()`'s `buffer.begin(glDrawingMode, drawMode)` with a null `VertexFormat`
  (`GroupObject.java:32-35`).
- [V] `WavefrontObject.required` fails fast with `IllegalStateException` naming the resource on
  `ModelFormatException` (`WavefrontObject.java:62-68`). Machine TESRs instead load via
  `ModelResourceLoader.load`, whose degrade-and-log contract is pinned by `INV-CLR-26` and
  `INV-CLR-27` (`client-render/tile-renderers`).

## Integration seams

Purely a client-render library. Upstream: `Minecraft` resource manager (model bytes, in the
`ResourceLocation` ctor `WavefrontObject.java:51`), `Tessellator`/`BufferBuilder`/`DefaultVertexFormats`
(GL output). Downstream consumers in `client-render`: machine TESRs via `client.render.ModelResourceLoader`
(`ModelResourceLoader.java:38,81`), and other OBJ renderers via `WavefrontObject.required`
(`WavefrontObject.java:62`). No events, capabilities, packets, or mixins.

## Config surface

None. No flag gates this subsystem; it cannot be disabled and has no balance tunables.

## Test coverage

`ModelResourceLoaderTest` (`testUnit`, pinning `INV-CLR-26` and `INV-CLR-27` in
`client-render/tile-renderers`) exercises `WavefrontObject(String, InputStream)` through
`ModelResourceLoader.load` on `lathe.obj`, on malformed vertex text (asserting a
`ModelFormatException` cause was logged) and on an out-of-range face index (asserting an
`IndexOutOfBoundsException` cause was logged and did not escape `load`), and checks that a
group-empty model's `renderOnly`/`renderPart`/`renderAllExcept` run without throwing. It does not
pin `vt` ordering, the implicit `"Default"` group's `drawMode`, `WavefrontObject.required` or the
`ResourceLocation` constructor, which remain `[V]` code-read statements above.

## Open questions

