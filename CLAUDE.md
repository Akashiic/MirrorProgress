# MirrorProgress: context for whoever works in this repository

Bukkit plugin for the production **Crucible 1.7.10** server (Portuguese-facing): each group of worlds keeps its own
player progress (inventory, ender chest, XP, life/food, effects, bed, Baubles, chosen Forge extended properties).
Replaces the owner's old EverNifeCore + PerWorldInventory + EveryInventoryAPI stack. Built to sit next to
HoshiekyBlock (`hoshieky_ilhas` world = group `skyblock`).

## Facts that are not obvious from the code

* **Source of truth = the live marker**, not "the world the player came from". `state/LiveMarker.Forge` writes
  `ForgeData.PlayerPersisted.MirrorProgress.grupo` into the player entity, so Minecraft saves it in the same .dat
  write as the inventory (and Forge copies `PlayerPersisted` on death/dimension change). Every decision in
  `swap/SwapEngine` compares the marker with the group of the current world. Never derive the leaving group from an
  event.
* **Swap order is the safety argument**: capture → load arriving (or newest readable backup) → **save leaving to disk**
  → apply arriving (mods verified) → move marker. Synchronous on the main thread on purpose. Any failure: restore,
  send the player back to their last safe spot in the live group, or kick (quarantine) — fail closed.
* The arriving group's file stays on disk while the player is in that group (a stale copy). It is never applied
  twice because it is only read when the marker says another group is live, and leaving always rewrites it first.
  Orphans (items of removed mods) are the one thing merged from the previous file on save (`ProfileStore`).
* **Items are saved as full NMS NBT** (`nms/Nms`: `CraftItemStack.asNMSCopy` + `ItemStack.writeToNBT` +
  `CompressedStreamTools`), Base64 in YAML. Bukkit's 1.7.10 YAML serialization drops mod NBT: never use it.
  Members are found by SRG name, then MCP name, then unique signature (`nms/Reflect`); `Nms.load()` self-tests and,
  if anything fails, the plugin enters safe mode (no engine; cross-group teleports cancelled).
* **Bytecode limits found on a real KCauldron** (older hybrids' plugin remapper runs an old ASM visitor): no enums
  (javac 21 writes `MethodParameters` into them → `Part` is a class with constants) and no static methods on
  interfaces (→ `LiveMarkers` factory). `BytecodeCompatibilityTest` enforces both. Bytecode target is Java 8.
* Cauldron-family servers name the Nether/End `DIM-1`/`DIM1` and Multiverse worlds also get a dimension id; an
  unlisted world falls into `grupo-padrao`. Respawn in a Multiverse world stays in that world unless
  `respawnWorld` is set.
* Mods: Baubles keeps its slots outside the player NBT (own file) → `mods/BaublesProvider` via `BaublesApi` +
  `CraftInventory`. `IExtendedEntityProperties` (`mods/ExtendedPropertiesProvider`) are opt-in by id; a group never
  visited gets the defaults of a Forge `FakePlayer`, and every load is re-saved and compared (mods that ignore data
  would duplicate knapsacks). **Neither provider has been tested with the actual mods installed yet.**
* `grupo-inicial`: players with no marker (first login after install) are assumed to carry that group's items.

## Build and test

* `./gradlew build` (JUnit: groups, profile YAML, atomic store/backups/corruption fallback, config, bytecode guard).
  Maven Central sometimes answers 429: retry.
* `scripts/teste-servidor/`: RCON client, a minecraft-protocol bot (FML handshake from HoshiekyBlock) and two
  scenarios run against a real 1.7.10 hybrid (KCauldron 1614 + Multiverse 2.5 on Java 8 was used): `cenario.js`
  (round trips, NBT, XP, effects, join into another group, cross-group respawn, rapid swaps) and
  `cenario-crash.js` (kill -9 right after a swap). Its README explains the server setup.
* Bots must send a movement packet every tick (`flying`), or the 1.7.10 server never ticks the player (effects,
  damage).
