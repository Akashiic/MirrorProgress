package com.akashic.mirrorprogress.guard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.akashic.mirrorprogress.config.ModWhitelist.Allowances;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

class ModWhitelistRuleTest {

    private static final Map<String, Integer> IDS = Map.of(
        "\u0001minecraft:stone", 1,
        "\u0002minecraft:stick", 280,
        "\u0001Chisel:marble", 3110,
        "\u0002Chisel:marble", 3110,
        "\u0002BuildCraft|Builders:templateItem", 7600
    );

    @Test
    void vanillaAndExplicitNamespacesAreAllowedForBlocksAndItems() {
        var registry = RegistryIds.Namespaces.fromSnapshot(IDS);
        var vanilla = rule(Set.of("minecraft"), registry);
        var decoracao = rule(Set.of("minecraft", "chisel"), registry);

        assertNull(vanilla.block(block(1)));
        assertNull(vanilla.itemMod(new ItemStack(Material.STICK)));
        assertNull(vanilla.block(block(0)));
        assertNull(vanilla.itemMod(null));
        assertEquals("chisel", vanilla.block(block(3110)));
        assertEquals("chisel", vanilla.itemMod(item(3110)));
        assertNull(decoracao.block(block(3110)));
        assertNull(decoracao.itemMod(item(3110)));
        assertEquals("buildcraft|builders", decoracao.itemMod(item(7600)));
        assertEquals("BuildCraft|Builders:templateItem", vanilla.itemName(item(7600)));
    }

    @Test
    void missingIdsAreDeniedAndItemIdsDoNotStandInForBlockIds() {
        var rule = rule(Set.of("minecraft"), RegistryIds.Namespaces.fromSnapshot(IDS));
        assertEquals("?", rule.block(block(280)));
        assertEquals("?", rule.itemMod(item(1)));
        assertEquals("?", rule.itemMod(item(31999)));
        assertEquals("?", rule(Set.of("minecraft"), RegistryIds.Namespaces.EMPTY)
            .block(block(1)));
        assertThrows(IllegalArgumentException.class, () -> RegistryIds.Namespaces.fromSnapshot(Map.of()));
    }

    @Test
    void toolRecipesRequireTheExactToolAndResult() {
        var registry = RegistryIds.Namespaces.fromSnapshot(IDS);
        String tool = "BuildCraft|Builders:templateItem";
        var allowed = new Allowances(Set.of("minecraft"), Set.of(tool), Set.of(), Map.of(tool, Set.of("Chisel:marble")), true);
        var rule = new ModWhitelistGuard.Rule(allowed, registry, false);

        assertNull(rule.craftingItem(item(7600)));
        assertEquals("chisel", rule.craftingItem(item(3110)));
        assertTrue(rule.allowsToolRecipe(item(3110), new ItemStack[]{null, item(7600)}));
        assertFalse(rule.allowsToolRecipe(item(3110), new ItemStack[]{null, item(280)}));
        assertFalse(rule.allowsToolRecipe(item(280), new ItemStack[]{item(7600)}));
    }

    private static ModWhitelistGuard.Rule rule(Set<String> mods, RegistryIds.Namespaces registry) {
        return new ModWhitelistGuard.Rule(new Allowances(mods, Set.of(), Set.of(), Map.of(), true), registry, false);
    }

    @SuppressWarnings("deprecation")
    private static Block block(int id) {
        return (Block) Proxy.newProxyInstance(Block.class.getClassLoader(), new Class<?>[]{Block.class},
            (proxy, method, args) -> {
                if (method.getName().equals("getTypeId")) {
                    return id;
                }
                throw new AssertionError(method);
            });
    }

    @SuppressWarnings("deprecation")
    private static ItemStack item(int id) {
        return new ItemStack(id);
    }
}
