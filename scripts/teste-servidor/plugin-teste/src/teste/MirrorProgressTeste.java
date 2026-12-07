package teste;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Test helper, never shipped: puts a named item in every mod slot the modpack has (through each mod's own API, not
 * MirrorProgress's code) and reads them back, so the bot scenario can check each mod inventory follows its group.
 * /mptest put Hoshi padrao  -> items named "baubles-padrao", "cosarmor-padrao"...
 * /mptest show Hoshi        -> "baubles=baubles-padrao cosarmor=... aether=... backhand=... mochila=..."
 */
public final class MirrorProgressTeste extends JavaPlugin {

    private String craft;

    @Override
    public void onEnable() {
        craft = Bukkit.getServer().getClass().getPackage().getName();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        try {
            if (args[0].equals("receitas")) {
                // receitas <modid:nome>: how many crafting-table recipes make that item right now
                sender.sendMessage("receitas " + args[1] + " = " + recipesFor(args[1]));
                return true;
            }
            if (args[0].equals("mundo")) {
                // mundo <nome> <NORMAL|NETHER|THE_END>: creates (or loads) a world, e.g. HoshiekyBlock's "hoshieky_ilhas/dimensions/nether"
                org.bukkit.World w = new org.bukkit.WorldCreator(args[1]).environment(org.bukkit.World.Environment.valueOf(args[2])).createWorld();
                sender.sendMessage("mundo " + w.getName());
                return true;
            }
            if (args[0].equals("tp")) {
                // tp <jogador> <mundo>: a plain Bukkit teleport to the world's spawn (no Multiverse safety checks)
                Player target = Bukkit.getPlayerExact(args[1]);
                org.bukkit.World w = Bukkit.getWorld(args[2]);
                sender.sendMessage("tp " + target.teleport(w.getSpawnLocation()) + " " + target.getWorld().getName());
                return true;
            }
            if (args[0].equals("inv")) {
                // inv <jogador>: the items of the main inventory as material:amount, in slot order
                Player target = Bukkit.getPlayerExact(args[1]);
                List<String> items = new ArrayList<>();
                for (ItemStack it : target.getInventory().getContents()) {
                    if (it != null && it.getAmount() > 0) {
                        items.add(it.getType() + ":" + it.getAmount());
                    }
                }
                sender.sendMessage("inv " + target.getWorld().getName() + " " + String.join(",", items));
                return true;
            }
            if (args[0].equals("camada")) {
                // camada aplicar <arquivo.zs> | camada limpar: CraftTweaker's script layer, the same code a client runs
                Class<?> overlay = cls("minetweaker.mc1710.overlay.ScriptOverlay");
                if (args[1].equals("aplicar")) {
                    java.nio.file.Path file = java.nio.file.Path.of(args[2]);
                    overlay.getMethod("apply", String.class, java.util.Map.class).invoke(null, "teste",
                        java.util.Map.of(file.getFileName().toString(), java.nio.file.Files.readString(file)));
                } else {
                    overlay.getMethod("clear").invoke(null);
                }
                sender.sendMessage("camada " + args[1] + " -> atual: '" + overlay.getMethod("current").invoke(null) + "'");
                return true;
            }
            @SuppressWarnings("deprecation")
            Player p = Bukkit.getPlayerExact(args[1]);
            Object h = p.getClass().getMethod("getHandle").invoke(p);
            if (args[0].equals("reg")) {
                Class<?> gd = cls("cpw.mods.fml.common.registry.GameData");
                List<String> found = new ArrayList<>();
                for (String r : new String[]{"getBlockRegistry", "getItemRegistry"}) {
                    Object reg = gd.getMethod(r).invoke(null);
                    for (Object key : (java.util.Set<?>) reg.getClass().getMethod("getKeys").invoke(reg)) {
                        if (String.valueOf(key).toLowerCase().contains(args[1].toLowerCase())) {
                            found.add(r.substring(3, 8) + ":" + key);
                        }
                    }
                }
                sender.sendMessage(String.join(" ", found));
                return true;
            }
            if (args[0].equals("pedra") || args[0].equals("bloco") || args[0].equals("limpar")) {
                // relative to the player's feet, in the player's own world: pedra/bloco/limpar <jogador> dx dy dz
                org.bukkit.block.Block b = p.getLocation().getBlock().getRelative(
                    Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]));
                if (args[0].equals("pedra")) {
                    b.setType(Material.STONE);
                    b.getRelative(0, 1, 0).setType(Material.AIR);
                } else if (args[0].equals("limpar")) {
                    b.setType(Material.AIR);
                    b.getRelative(0, 1, 0).setType(Material.AIR);
                }
                sender.sendMessage("bloco " + b.getX() + " " + b.getY() + " " + b.getZ() + " acima=" + b.getRelative(0, 1, 0).getType());
                return true;
            }
            if (args[0].equals("estado")) {
                // estado <jogador> <android|vampiro|lobisomem|pesquisa> -> transforms the player in the mod's own way
                switch (args[2]) {
                    case "android" -> androidProps(h).getClass().getMethod("setAndroid", boolean.class).invoke(androidProps(h), true);
                    case "vampiro" -> witchery(h).getClass().getMethod("setVampireLevel", int.class).invoke(witchery(h), 3);
                    case "lobisomem" -> witchery(h).getClass().getMethod("setWerewolfLevel", int.class).invoke(witchery(h), 2);
                    case "pesquisa" -> cls("thaumcraft.common.lib.research.ResearchManager")
                        .getMethod("completeResearchUnsaved", String.class, String.class).invoke(null, p.getName(), research());
                    case "arsmagica" -> {
                        Object ex = props(h, "ArsMagicaExProps");
                        ex.getClass().getMethod("setMagicLevelWithMana", int.class).invoke(ex, 10);
                        Object skills = props(h, "SpellKnowledgeData");
                        skills.getClass().getMethod("setSpellPoints", int.class, int.class, int.class).invoke(skills, 7, 7, 7);
                        Object aff = props(h, "AffinityData");
                        aff.getClass().getMethod("setAffinityAndDepth", affinityClass(), float.class).invoke(aff, fire(), 50f);
                        inv(props(h, "ArsMagicaVoidStorage")).setItem(0, named(Material.EMERALD, "rift-" + (args.length > 3 ? args[3] : "x")));
                    }
                    default -> throw new IllegalArgumentException(args[2]);
                }
                sender.sendMessage("estado " + args[2]);
                return true;
            }
            if (args[0].equals("estados")) {
                boolean android = (Boolean) androidProps(h).getClass().getMethod("isAndroid").invoke(androidProps(h));
                int vampire = (Integer) witchery(h).getClass().getMethod("getVampireLevel").invoke(witchery(h));
                int werewolf = (Integer) witchery(h).getClass().getMethod("getWerewolfLevel").invoke(witchery(h));
                boolean research = (Boolean) cls("thaumcraft.common.lib.research.ResearchManager")
                    .getMethod("isResearchComplete", String.class, String.class).invoke(null, p.getName(), research());
                String am = "";
                if (props(h, "ArsMagicaExProps") != null) {
                    Object ex = props(h, "ArsMagicaExProps");
                    Object skills = props(h, "SpellKnowledgeData");
                    Object aff = props(h, "AffinityData");
                    Object blue = cls("am2.api.spell.enums.SkillPointTypes").getField("BLUE").get(null);
                    am = " nivelmagico=" + ex.getClass().getMethod("getMagicLevel").invoke(ex)
                        + " pontos=" + skills.getClass().getMethod("getSpellPoints", blue.getClass()).invoke(skills, blue)
                        + " afinidade=" + aff.getClass().getMethod("getAffinityDepth", affinityClass()).invoke(aff, fire())
                        + " rift=" + name(inv(props(h, "ArsMagicaVoidStorage")).getItem(0)).replace(' ', '_');
                }
                sender.sendMessage("android=" + android + " vampiro=" + vampire + " lobisomem=" + werewolf + " pesquisa=" + research + am);
                return true;
            }
            if (args[0].equals("coracoes")) {
                // coracoes <jogador> <n>: n heart canisters in the Tinkers accessory slot, the way the mod's GUI puts them
                ItemStack canisters = item("TConstruct", "heartCanister", Material.APPLE);
                canisters.setDurability((short) 2);
                canisters.setAmount(Integer.parseInt(args[2]));
                field(h, "TConstruct", "armor").setItem(6, canisters.getAmount() > 0 ? canisters : null);
                p.setHealth(p.getMaxHealth()); // as if the player had regenerated since
                sender.sendMessage("coracoes " + args[2]);
                return true;
            }
            if (args[0].equals("vida")) {
                // vida <jogador>: max life, life and the canisters in the Tinkers slot
                ItemStack slot = field(h, "TConstruct", "armor").getItem(6);
                sender.sendMessage("vida max=" + p.getMaxHealth() + " atual=" + p.getHealth()
                    + " canisters=" + (slot == null ? 0 : slot.getAmount()));
                return true;
            }
            if (args[0].equals("put")) {
                String tag = args[2];
                inv(baubles(h)).setItem(0, named(Material.GOLD_INGOT, "baubles-" + tag));
                inv(cosArmor(p)).setItem(0, named(Material.DIAMOND_HELMET, "cosarmor-" + tag));
                inv(aether(h)).setItem(0, named(item("aether_legacy", "iron_ring", Material.IRON_INGOT), "aether-" + tag));
                cls("xonin.backhand.api.core.BackhandUtils").getMethod("setPlayerOffhandItem", cls("net.minecraft.entity.player.EntityPlayer"),
                    cls("net.minecraft.item.ItemStack")).invoke(null, h, nms(named(Material.SHEARS, "backhand-" + tag)));
                Object prop = cls("com.darkona.adventurebackpack.playerProperties.BackpackProperty")
                    .getMethod("get", cls("net.minecraft.entity.player.EntityPlayer")).invoke(null, h);
                prop.getClass().getMethod("setWearable", cls("net.minecraft.item.ItemStack"))
                    .invoke(prop, nms(named(item("adventurebackpack", "adventureBackpack", Material.CHEST), "mochila-" + tag)));
                field(h, "GCPlayerStats", "extendedInventory").setItem(0, named(Material.GLASS, "galacticraft-" + tag));
                field(h, "TConstruct", "knapsack").setItem(0, named(Material.APPLE, "tinkers-" + tag));
                field(h, "TConstruct", "armor").setItem(0, named(Material.STRING, "tinkersacc-" + tag));
                sender.sendMessage("colocado " + tag);
            } else {
                List<String> out = new ArrayList<>();
                out.add("baubles=" + name(inv(baubles(h)).getItem(0)));
                out.add("cosarmor=" + name(inv(cosArmor(p)).getItem(0)));
                out.add("aether=" + name(inv(aether(h)).getItem(0)));
                out.add("backhand=" + name(bukkit(cls("xonin.backhand.api.core.BackhandUtils").getMethod("getOffhandItem",
                    cls("net.minecraft.entity.player.EntityPlayer")).invoke(null, h))));
                Object prop = cls("com.darkona.adventurebackpack.playerProperties.BackpackProperty")
                    .getMethod("get", cls("net.minecraft.entity.player.EntityPlayer")).invoke(null, h);
                out.add("mochila=" + name(bukkit(prop.getClass().getMethod("getWearable").invoke(prop))));
                out.add("galacticraft=" + name(field(h, "GCPlayerStats", "extendedInventory").getItem(0)));
                out.add("tinkers=" + name(field(h, "TConstruct", "knapsack").getItem(0)));
                out.add("tinkersacc=" + name(field(h, "TConstruct", "armor").getItem(0)));
                sender.sendMessage(String.join(" ", out));
            }
        } catch (Throwable t) {
            sender.sendMessage("ERRO " + t);
            getLogger().log(java.util.logging.Level.WARNING, "mptest", t);
        }
        return true;
    }

    private Class<?> cls(String name) throws ClassNotFoundException {
        try {
            return Class.forName(name, true, Bukkit.getServer().getClass().getClassLoader());
        } catch (ClassNotFoundException e) {
            return Class.forName(name, true, Thread.currentThread().getContextClassLoader());
        }
    }

    private Object props(Object h, String id) throws Exception {
        return h.getClass().getMethod("getExtendedProperties", String.class).invoke(h, id);
    }

    private Class<?> affinityClass() throws Exception {
        return cls("am2.api.spell.enums.Affinity");
    }

    private Object fire() throws Exception {
        return affinityClass().getField("FIRE").get(null);
    }

    private Object androidProps(Object h) throws Exception {
        return h.getClass().getMethod("getExtendedProperties", String.class).invoke(h, "AndroidPlayer");
    }

    private Object witchery(Object h) throws Exception {
        return h.getClass().getMethod("getExtendedProperties", String.class).invoke(h, "WitcheryExtendedPlayer");
    }

    /** A Thaumcraft research that is not given to new players: ALUMENTUM, or the first one that is not automatic. */
    private String research() throws Exception {
        java.util.Map<?, ?> categories = (java.util.Map<?, ?>) cls("thaumcraft.api.research.ResearchCategories")
            .getField("researchCategories").get(null);
        String fallback = null;
        for (Object category : categories.values()) {
            java.util.Map<?, ?> research = (java.util.Map<?, ?>) category.getClass().getField("research").get(category);
            if (research.containsKey("ALUMENTUM")) {
                return "ALUMENTUM";
            }
            for (Object item : research.values()) {
                if (fallback == null && !(Boolean) item.getClass().getMethod("isAutoUnlock").invoke(item)) {
                    fallback = (String) item.getClass().getField("key").get(item);
                }
            }
        }
        return fallback;
    }

    private Object baubles(Object h) throws Exception {
        return cls("baubles.api.BaublesApi").getMethod("getBaubles", cls("net.minecraft.entity.player.EntityPlayer")).invoke(null, h);
    }

    private Object cosArmor(Player p) throws Exception {
        Object man = cls("lain.mods.cos.CosmeticArmorReworked").getField("invMan").get(null);
        return man.getClass().getMethod("getCosArmorInventory", java.util.UUID.class).invoke(man, p.getUniqueId());
    }

    private Object aether(Object h) throws Exception {
        Object pa = cls("com.gildedgames.the_aether.api.AetherAPI").getMethod("get", cls("net.minecraft.entity.player.EntityPlayer")).invoke(null, h);
        Method m = cls("com.gildedgames.the_aether.api.player.IPlayerAether").getMethod("getAccessoryInventory");
        return m.invoke(pa);
    }

    /** An inventory a mod keeps as a field of its IExtendedEntityProperties (Galacticraft, Tinkers). */
    private Inventory field(Object h, String props, String field) throws Exception {
        Object p = h.getClass().getMethod("getExtendedProperties", String.class).invoke(h, props);
        return inv(p.getClass().getField(field).get(p));
    }

    private Inventory inv(Object iinventory) throws Exception {
        return (Inventory) Class.forName(craft + ".inventory.CraftInventory")
            .getConstructor(cls("net.minecraft.inventory.IInventory")).newInstance(iinventory);
    }

    private ItemStack item(String mod, String name, Material fallback) throws Exception {
        Object item = cls("cpw.mods.fml.common.registry.GameRegistry").getMethod("findItem", String.class, String.class)
            .invoke(null, mod, name);
        if (item == null) {
            getLogger().warning("item " + mod + ":" + name + " não existe, usando " + fallback);
            return new ItemStack(fallback);
        }
        Object stack = cls("net.minecraft.item.ItemStack").getConstructor(cls("net.minecraft.item.Item")).newInstance(item);
        return bukkit(stack);
    }

    private ItemStack named(Material m, String name) {
        return named(new ItemStack(m), name);
    }

    private ItemStack named(ItemStack item, String name) {
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(name);
        item.setItemMeta(meta);
        return item;
    }

    private Object nms(ItemStack item) throws Exception {
        return Class.forName(craft + ".inventory.CraftItemStack").getMethod("asNMSCopy", ItemStack.class).invoke(null, item);
    }

    private ItemStack bukkit(Object nms) throws Exception {
        if (nms == null) {
            return null;
        }
        return (ItemStack) Class.forName(craft + ".inventory.CraftItemStack").getMethod("asBukkitCopy", cls("net.minecraft.item.ItemStack")).invoke(null, nms);
    }

    private static String name(ItemStack item) {
        if (item == null || item.getType() == Material.AIR) {
            return "vazio";
        }
        return item.hasItemMeta() && item.getItemMeta().hasDisplayName() ? item.getItemMeta().getDisplayName() : item.getType().name();
    }

    private int recipesFor(String name) throws ReflectiveOperationException {
        Object manager = cls("net.minecraft.item.crafting.CraftingManager").getMethod("func_77594_a").invoke(null);
        java.util.List<?> recipes = (java.util.List<?>) manager.getClass().getMethod("func_77592_b").invoke(manager);
        Object items = cls("cpw.mods.fml.common.registry.GameData").getMethod("getItemRegistry").invoke(null);
        Method nameOf = items.getClass().getMethod("func_148750_c", Object.class);
        Class<?> irecipe = cls("net.minecraft.item.crafting.IRecipe");
        Method output = irecipe.getMethod("func_77571_b");
        Method item = cls("net.minecraft.item.ItemStack").getMethod("func_77973_b");
        int count = 0;
        for (Object recipe : recipes) {
            Object stack = output.invoke(recipe);
            if (stack != null && name.equals(String.valueOf(nameOf.invoke(items, item.invoke(stack))))) {
                count++;
            }
        }
        return count;
    }
}
