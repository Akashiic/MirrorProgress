package com.akashic.mirrorprogress.guard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
        var vanilla = new ModWhitelistGuard.Rule(Set.of("minecraft"), registry);
        var decoracao = new ModWhitelistGuard.Rule(Set.of("minecraft", "chisel"), registry);

        assertNull(vanilla.block(block(1)));
        assertNull(vanilla.item(new ItemStack(Material.STICK)));
        assertNull(vanilla.block(block(0)));
        assertNull(vanilla.item(null));
        assertEquals("chisel", vanilla.block(block(3110)));
        assertEquals("chisel", vanilla.item(item(3110)));
        assertNull(decoracao.block(block(3110)));
        assertNull(decoracao.item(item(3110)));
        assertEquals("buildcraft|builders", decoracao.item(item(7600)));
    }

    @Test
    void missingIdsAreDeniedAndItemIdsDoNotStandInForBlockIds() {
        var rule = new ModWhitelistGuard.Rule(Set.of("minecraft"), RegistryIds.Namespaces.fromSnapshot(IDS));
        assertEquals("?", rule.block(block(280)));
        assertEquals("?", rule.item(item(1)));
        assertEquals("?", rule.item(item(31999)));
        assertEquals("?", new ModWhitelistGuard.Rule(Set.of("minecraft"), RegistryIds.Namespaces.EMPTY)
            .block(block(1)));
        assertThrows(IllegalArgumentException.class, () -> RegistryIds.Namespaces.fromSnapshot(Map.of()));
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
