# util-core / Misc helpers

Parent: [00-overview.md](./00-overview.md) · Files: `ItemAirUtils.java` (177),
`RocketInventoryHelper.java` (92), `RocketGuiNavigation.java` (167),
`RecipeHandler.java` (228), `InventoryUtil.java` (47), `GraphicsHelper.java` (102),
`AudioRegistry.java` (38), `IDataInventory.java` (20), `IBreakable.java` (8),
`IBrokenPartBlock.java` (13), `ITilePlanetSystemSelectable.java` (15)

The remaining small helpers that don't cluster with a bigger mechanic: suit-air NBT
accessors, the rocket-inventory distance-bypass bookkeeping (backing a mixin), machine
recipe registration, generic inventory scans, client draw helpers, sound registration,
and a few marker interfaces.

## Key types

| type | role |
|------|------|
| `ItemAirUtils` (singleton, `IFillableArmor`) | get/set/inc/dec the `air` int on a suit ItemStack; `ItemAirWrapper` adds `IProtectiveArmor` |
| `RocketInventoryHelper` | per-server bindings from a player to one rocket tile screen; resolves storage-local reach for the mixin redirect |
| `RocketGuiNavigation` (static) | server-side "return to rocket GUI" context (TTL 60 s) + back-button module injection |
| `RecipeHandler` | registers multiblock machine classes and auto-generates ore→product recipes |
| `InventoryUtil` (static) | has/add item across `IInventory`s by unlocalized-name substring |
| `GraphicsHelper` (static, client) | scaled/centered string + textured/colored quad draw + GUI glScissor |
| `AudioRegistry` | declares 15 `SoundEvent`s + a registration handler |
| `IDataInventory` / `IBreakable` / `IBrokenPartBlock` / `ITilePlanetSystemSelectable` | marker/contract interfaces |

## Mechanics

- **MECH-HLP-01 — suit-air accessors.** `getAirRemaining`/`setAirRemaining`/`increment`/
  `decrementAir` read-modify-write the `air` integer on the ItemStack tag; `increment`
  clamps at `getMaxAir` = `spaceSuitOxygenTime × 1200`, `decrementAir` clamps at 0,
  `setAirRemaining` does **not** clamp (documented). A tag-less stack is lazily given an
  `air=0` tag. `ItemAirUtils.java:27-115`.
- **MECH-HLP-02 — air-container validity.** `isStackValidAirContainer` returns true only if
  the stack carries the `enchantmentSpaceProtection` enchant; `ItemAirWrapper.protectsFromSubstance`
  spends 1 air per protective tick on a chest-slot armor. `ItemAirUtils.java:117-174`.
- **MECH-HLP-03 — rocket tile-screen access.** `shouldAllowContainerInteract` resolves a bound
  storage tile against its live rocket, retaining modular targets' additional checks. Other
  containers delegate to their own check. A binding identifies the exact container, rocket and tile;
  switching containers discards it. Weak player keys and weak container references avoid retaining
  a disconnected player's inventory through the binding. `RocketInventoryHelper.java:28-45,66-91`.
- **MECH-HLP-04 — rocket-GUI return context.** `rememberIfRocketGuiReturnTile` (server-only,
  `isRemote` guarded) records a `ReturnContext{rocket dim/id, source-tile dim/pos,
  expiry}` when a player opens a guidance-computer/satellite-hatch GUI from a rocket;
  `openRocketGuiFromReturnContext` re-opens the rocket GUI if the context is unexpired,
  matches the source tile, same dim, rocket alive with storage, within 64 blocks.
  `RocketGuiNavigation.java:46-139`.
- **MECH-HLP-05 — recipe registration.** `RecipeHandler` registers machine classes into
  `RecipesMachine`, loads XML recipes for 11 machine types, and `createAutoGennedRecipes`
  derives smelting/plate/stick/gear/… recipes from every `MaterialRegistry` material plus
  optional vanilla-wood sawmill and cross-mod plate/stick recipes. The registered surface is
  survival-audited by `MachineLibraryGroupTest#gatedFamilyRecipesAreSurvivalCraftable`: a
  reachability search whose edges are every registered recipe row the probe's recipe view
  enumerates plus the press, whose seeds are the vanilla staples and the worldgen ores a vanilla
  pickaxe meets, and whose targets are every ingredient the evidence gate prices, the memory
  crystal and the coal generator — a recipe's outputs are reachable only once every one of its
  item inputs is. The deepest modelled chain is dilithium: the ore registers pickaxe level 3
  (the vanilla diamond pickaxe's own tier), reached through the mod's jackhammer — itself a
  vanilla craft through a diamond — then the furnace smelt to dust and the crystallizer's
  registered row growing the gem. [T] `RecipeHandler.java:27-227`,
  `test/server/MachineLibraryGroupTest.java`.
- **MECH-HLP-06 — inventory scans.** `InventoryUtil.hasItemInInventory(inv,substr,consume)`
  matches by lowercase unlocalized-name substring, optionally clearing the slot; add-item
  fills the first empty slot. `InventoryUtil.java:8-46`.
- **MECH-HLP-07 — sound registration.** `AudioRegistry` declares 15 `SoundEvent`s with
  `stellurgy:` registry names. `AudioRegistry.java:10-37`.

## State & persistence

`ItemAirUtils` reads/writes the `air` int on item NBT (C1). `RocketInventoryHelper`'s screen bindings
and `RocketGuiNavigation`'s return contexts belong to one server through `ServerState`.

## Invariants

- **INV-HLP-01 [V][BEH]** Air set→get round-trips; `decrementAir` clamps at 0 and reports the
  amount actually extracted; `increment` clamps at max and reports amount inserted;
  `setAirRemaining` does not clamp; a fresh stack reads as full (`ItemAirUtils.java:29-130`).
  No unit test drives these; the suit client scenarios reach only the drained case of `decrementAir`.
- **INV-HLP-02 [T][BEH]** Local-coordinate reach is waived only for the exact tile container opened
  from a live rocket's current storage, while the player remains in that rocket's world and is a
  passenger or within its screen range. Other containers retain their own checks, even after a rocket
  screen was opened. Modular tile screens also retain their target's additional conditions.
  `RocketInventoryHelper.java:28-45`, `EntityRocket.java:3580`.
  Pinned by `MachineContainerAccessTest` and
  `MachineGuiClientGroupTest#mixinRedirectKeepsContainerOpenAcrossDistance`.
- **INV-HLP-03 [V]** `rememberIfRocketGuiReturnTile` is a no-op on the client / null world
  (`world.isRemote` guarded). `RocketGuiNavigation.java:48`.
- **INV-HLP-04 [T][BEH]** Air-container validity requires the space-protection enchant, not just
  the item type. `ItemAirUtils.java:117-131`. Pinned through the actual gas-pad consumer by
  `VacuumAndSuitClientGroupTest#thePadChargesOrdinaryArmourOnlyWithTheSpaceProtectionEnchant`:
  the same ordinary chest armour refuses O2 when bare or carrying only vanilla Protection, and
  receives it with space protection alone or alongside Protection in either tag order. The real
  native pad tick and the client's synchronised scalar air are observed, with configured headroom
  measured and unrelated atmosphere consumption excluded. The direct predicate probe in
  `AtmosphereOxygenSmokeTest#spaceBreathingEnchantBypassesVacuumDamage` remains a compatibility check.
- **INV-HLP-05 [T][BEH]** Suit-armor protective ticks spend chest-slot air (MECH-HLP-02): an enchanted
  chest asked to protect pays a unit of air per protective tick. Pinned by
  `VacuumAndSuitClientGroupTest#suitedPlayerInVacuumLosesChestAirOverTime`.
- **INV-HLP-06** — retired (the bypass-player form of `canInteractWith`; the reach law in INV-HLP-02
  replaced it in `RocketInventoryHelper`).

## Failure modes & edge cases

- `AudioRegistry.RegistrationHandler.registerSoundEvents` calls
  `registerAll(electricShockSmall)` — only **1 of the 15** declared `SoundEvent`s is
  registered; the other 14 (`laserDrill`, `airHissLoop`, `railgunFire`, `machineLarge`,
  `combustionRocket`, …) are never added to the registry and will fail to play / warn as
  unregistered. `AudioRegistry.java:34-36`.
- `InventoryUtil.hasItemInInventory` calls `getUnlocalizedName()` on an
  empty slot (`ItemStack.EMPTY` → `"tile.air"`) with no `isEmpty()` guard, so a search for
  a substring of `"tile.air"` (e.g. `"air"`) false-positives on empty slots and, with
  `consume=true`, "consumes" an already-empty slot. `InventoryUtil.java:19`.
- `RecipeHandler.registerMachine` and the auto-gen loop mutate the global
  `RecipesMachine` singleton; ordering vs other mods' recipe registration is load-order
  sensitive.

## Integration seams

- Mixin SSOT: `RocketInventoryHelper.shouldAllowContainerInteract` is the redirect target
  of `MixinEntityPlayer(MP)InventoryAccess` (C6, mixins-asm-coremod).
- Registry names: `AudioRegistry` sound events (C3); recipe registry names
  `stellurgy:unpacknugget*`, `packblock*`, `stick*`, `coil*`, `fan*`, `gear*`, …
  (C3, `RecipeHandler.java:76-149`).
- Client-only: `GraphicsHelper` imports `net.minecraft.client.*` — must not be referenced
  from common code.

## Config surface

Config: see `C4-config-surface`.

## Test coverage

No test class is named for a helper here; the pins live in the gameplay tests that reach each helper,
found by grepping `@Pins("INV-HLP-`. `AudioRegistry`, `RecipeHandler`, `InventoryUtil`,
`GraphicsHelper` are untested.

## Open questions

- The `AudioRegistry` single-registration looks like a real bug but no test asserts
  all 15 sounds register — needs confirmation against actual sound playback.
