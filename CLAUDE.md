# MirrorProgress: context for whoever works in this repository

Bukkit plugin for the production **Crucible 1.7.10** server (Portuguese-facing): each group of worlds keeps its own
player progress (inventory, ender chest, XP, life/food, effects, bed, Baubles, chosen Forge extended properties).
Replaces the owner's old EverNifeCore + PerWorldInventory + EveryInventoryAPI stack. Built to sit next to
HoshiekyBlock (`hoshieky_ilhas` world and its `hoshieky_ilhas/dimensions/nether|the_end` = group `skyblock`; without
the `hoshieky_ilhas/*` glob the islands' Nether/End fall in the default group and a portal swaps the inventory).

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
* **Java 21 only**, as the owner asked (production Crucible runs Java 21; HoshiekyBlock ships Java 21 too). Records,
  sealed interfaces, enums, switch expressions are all fine on Crucible's remapper (verified on staging-67b5303).
  Older hybrids (KCauldron/Thermos on Java 8) are not a target: their remapper rejects enums/records
  (`MethodParameters`) and static interface methods.
* Server internals are called through `MethodHandle`s adapted to all-`Object` signatures (`nms/Reflect#generic`) and
  invoked with `invokeExact`; keep the casts `(Object)` exactly as written or `invokeExact` throws.
* Group resolution (`group/GroupResolver`): exact name > most specific glob (fixed chars count 2, `?` 1, `*` 0) >
  `grupo-padrao`. The default config gives the default group `"*"` and other groups list their worlds. Cauldron-family
  servers name the Nether/End `DIM-1`/`DIM1` and Multiverse worlds also get a dimension id. Respawn in a Multiverse world stays in that world unless
  `respawnWorld` is set.
* Mods (tested with the owner's TEOF 6.7 pack, `scripts/teste-servidor/cenario-mods.js`): Baubles/Baubles Expanded
  and Cosmetic Armor Reworked keep their slots in their own files → `mods/InventoryModProvider` (mod API +
  `CraftInventory`). Backhand's offhand is an extra slot appended to `mainInventory`, so the vanilla capture covers it.
  `IExtendedEntityProperties` (`mods/ExtendedPropertiesProvider`) are opt-in by id (defaults: Aether
  `aether_legacy:player_aether`, Adventure Backpacks `abp.property`, Galacticraft `GCPlayerStats`, Tinkers
  `TConstruct`, Matter Overdrive `AndroidPlayer`, Witchery `WitcheryExtendedPlayer`, Ars Magica `ArsMagicaExProps`,
  `SpellKnowledgeData`, `AffinityData`, `ArsMagicaVoidStorage`, `ArsMagicaVoiceVault`, AM2 Playground `AM2PG.*`);
  after a load the props' own `sync()` / `sync(EnumSet<all>)` / `setFullSync()` / `forceSync()` /
  `syncToClient(EntityPlayerMP)` is called so the client sees the new state at once; props that are themselves an
  `IInventory` (Ars Magica rift, voice vault) are cleared before loading too; a group never visited gets the defaults of a Forge `FakePlayer`. Before every load, inventories the
  props expose (public no-arg methods or public fields of type `IInventory`) are cleared — Aether ignores an empty accessory list and would keep the old ring. After a verified load the
  **items** (any compound with `id`+`Count`, `Nms#itemsIn`) must match exactly; non-item fields a mod keeps (Aether
  bed, ABP campfire) are only reported.
* `loadNBTData` fills a mod's inventories without telling them, so after a load every exposed inventory gets
  `markDirty` (`func_70296_d`): Tinkers' `ArmorExtended` recomputes the heart canisters' max-health modifier only
  there. Life is applied after the mods for the same reason (the maximum can change). `cenario-coracoes.js` (6/6).
* Thaumcraft research lives in `PlayerKnowledge` by player name and its own `.thaum` file → `mods/ThaumcraftProvider`
  uses Thaumcraft's `savePlayerData`/`loadPlayerData` on a temp file after `wipePlayerKnowledge`, a fresh group gets
  primal aspects + auto-unlock research, then the login sync packets are sent. Those packets re-roll the aspect pools
  on the server, so the saved pools are restored **after** them and `PacketSyncAspects` is sent again.
* In the test server the AM2 Playground transformer breaks Ars Magica's loading (ASM frame computation), so Ars
  Magica was tested without the addon; its `AM2PG.*` ids are ignored when absent.
* In the test server, Witchery crashes on any player death (its potions are not registered without the pack's
  config); that is the environment, not the plugin (`cenario.js` passes without Witchery).
* World-shared storage (EnderStorage chests/tanks/pouches, TE Tesseract) lives in the world by frequency, not on
  the player, so swapping cannot separate it: `guard/SharedStorageGuard` blocks placing/opening/using the ids in
  `bloqueios.<grupo>` (registry names resolved with FML's `getId(String)`; `containsKey` is SRG-obfuscated, do not
  use it). A real per-group separation of frequencies would need a Forge mixin mod, not a plugin.
* Backups cover both sides: the leaving profile's previous file on every save, and the live group via
  `SwapEngine#backupLive` (every `backup-do-progresso-atual-minutos`, at most one player per tick, and on quit) →
  `ProfileStore#backupLive`, which writes only to `backups/` (suffix `-atual`) and skips a snapshot whose items, XP,
  bed, mods and effect kinds equal the newest backup (effect timers and exhaustion change every tick).
* **YAML files are never re-serialized when it can be avoided**: Bukkit 1.7.10's `saveToString` keeps only the
  leading comment block. `config/YamlText` edits the operator's text in place (SnakeYAML node marks; refuses flow
  parents and surrogate characters, whose positions SnakeYAML versions count differently). `YamlDefaults` copies each
  missing option with its comment lines from the bundled file; `/mp liberar` appends one list item. Every edit is
  re-parsed and must equal the semantic result (`samePolicy` / the Bukkit-level merge) or it is not written.
* `/mp` screens (`command/chat`): pixel layout for the default 320px chat. `ChatFont` holds the widths measured from
  the 1.7.10 client's `ascii.png`/`glyph_sizes.bin` (bold +1px, a colour code ends bold). Tooltips/clicks go through
  `player.spigot().sendMessage(BaseComponent...)` with a plain-text fallback. `StatusPageTest` dumps the pages to
  `build/chat-preview/` for a rendered preview.
* **Crafts per group** (`crafts/`): CraftTweaker (MineTweaker 3, the owner's fork) is driven by reflection.
  After every CraftTweaker post-reload, each `crafts/<grupo>/*.zs` runs over copies of `CraftingManager`'s list and
  `FurnaceRecipes`' maps (`MCRecipeManager.recipes` is a non-final static, the furnace maps are swapped by field;
  the fork queues crafting changes until `applyAdditionsAndRemovals`). The actions are cut out of CraftTweaker's own
  list; anything but crafting/furnace actions is undone. The copies replace the server's between Forge's
  `WorldTickEvent` START and END for worlds of that group, and in `PrepareItemCraftEvent` for players there (fail
  closed: an error leaves no result). Untested on a live server so far. NEI: `crafts/ClientLayers` sends each player
  only their group's scripts as a layer (`MineTweakerOverlayPacket`, id 3 on CraftTweaker's channel, added to the
  owner's fork with `ScriptOverlay`/`MTTweaker#mark/rollbackTo`); an empty layer undoes it. CraftTweaker's shared
  `actionRemoveRecipesNoIngredients` keeps what `recipes.remove(output)` removed: a group run must restore its
  `toRemove` (the fork now applies a fresh batch copy instead).
* Crucible fires `PrepareItemCraftEvent` from inside `CraftingManager.findMatchingRecipe`, so `GroupCrafts`' own
  lookup re-enters its handler: the `computing` guard prevents the recursion (it overflowed the stack before).
  CraftTweaker's environment and event-handle classes are private: call their methods through the public
  interfaces (`IEnvironmentGlobal`, `Closeable`). Verified on the owner's TEOF server with
  `scripts/teste-servidor/cenario-crafts.js` (9/9) and `/mptest camada`/`/mptest receitas` of the test plugin.
  NEI verified on a real TEOF 6.8 client (`scripts/teste-servidor/cliente-real.sh`): default group no recipe, skyblock
  recipe, back again no recipe.
* `PrepareItemCraftEvent` keeps the server's result when the recipe it matched (CraftBukkit's
  `InventoryCrafting.currentRecipe`) is also in the group (`GroupCrafts#keepsServerResult`). Looking it up again from
  the plugin broke Extra Utilities' unstable ingot: its recipe checks the call stack for `ContainerWorkbench` and gives
  nothing otherwise (it showed on the client and vanished). Removed recipes, no match and repairs are looked up again.
  Verified on the TEOF 6.9 server files with a test plugin (unstable ingot made, Ex Nihilo crook still removed).
* The TEOF pack runs EndlessIDs: item ids travel as 4 bytes. Bots parse only the inventory packets they need
  (`cenario-crafts.js`), and the protocol library caches the first client's packet definitions, so the probe in
  `mods-exigidos.js` must get the same `customPackets`.
* Copies of config files (`*.pre-atualizacao`, `*.pre-edicao`, the whitelist's last valid copy) live in
  `backups/configuracao/`; older versions' copies are moved there on start.
* `config/IslandDimensions`: one-time upgrade at start of config.yml files from before 1.8.2. A group listing exactly
  `hoshieky_ilhas` whose patterns do not cover `hoshieky_ilhas/dimensions/nether` (and no other group claims it at
  least as specifically) gets `"hoshieky_ilhas/*"` appended with `YamlText` (copy in `backups/configuracao/
  config.yml.pre-ilhas`); a layout that cannot be edited safely only logs the line to paste. The swap itself happens
  in the same tick as `PlayerChangedWorldEvent` (`cenario-ilhas.js` measured 6 ms to the new inventory packet), so a
  delay seen by another plugin's panel comes from when that plugin reads the inventory.
* `grupo-inicial`: players with no marker (first login after install) are assumed to carry that group's items.

## Build and test

* `./gradlew build` (JUnit: groups, profile YAML, atomic store/backups/live backups/corruption fallback, config).
  Maven Central sometimes answers 429: retry.
* `scripts/teste-servidor/`: RCON client, a minecraft-protocol bot (FML handshake from HoshiekyBlock) and two
  scenarios run against the production Crucible build (staging-67b5303 dev-262, Java 21, lwjgl3ify + unimixins,
  Multiverse 2.5, HoshiekyBlock): `cenario.js` (round trips, NBT, XP, effects, join into another group, cross-group
  respawn, rapid swaps, `/ilha criar` and `/ilha casa`) and `cenario-crash.js` (kill -9 right after a swap). Its
  README explains the server setup (blocked library URLs, java9args, `-Djava.security.manager=allow`, an idle stdin).
* Bots must send a movement packet every tick (`flying`), or the 1.7.10 server never ticks the player (effects,
  damage).
