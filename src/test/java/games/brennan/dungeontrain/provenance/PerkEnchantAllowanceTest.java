package games.brennan.dungeontrain.provenance;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Recording the levels an Enchant Max perk raised, and carrying them through the anvil. */
final class PerkEnchantAllowanceTest {

    private static final String SHARP = "minecraft:sharpness";
    private static final Map<String, Integer> MAX = Map.of(SHARP, 5, "minecraft:mending", 1);

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    @DisplayName("the maker's own bonus grants an over-max level up to max + bonus")
    void makerBonus() {
        assertEquals(Map.of(SHARP, 8), PerkEnchantAllowance.granted(Map.of(SHARP, 8), MAX, Map.of(SHARP, 3), List.of()));
        assertEquals(Map.of(), PerkEnchantAllowance.granted(Map.of(SHARP, 9), MAX, Map.of(SHARP, 3), List.of()));
        assertEquals(Map.of(), PerkEnchantAllowance.granted(Map.of(SHARP, 6), MAX, Map.of(), List.of()),
            "no perk, no allowance");
        assertEquals(Map.of(), PerkEnchantAllowance.granted(Map.of(SHARP, 5), MAX, Map.of(SHARP, 4), List.of()),
            "a level at max needs no allowance");
    }

    @Test
    @DisplayName("the anvil carries an input's allowance, never an unexplained over-max input")
    void anvilCarry() {
        assertEquals(Map.of(SHARP, 9), PerkEnchantAllowance.granted(Map.of(SHARP, 9), MAX, Map.of(),
            List.of(Map.of(), Map.of(SHARP, 9))));
        assertEquals(Map.of(), PerkEnchantAllowance.granted(Map.of(SHARP, 9), MAX, Map.of(),
            List.of(Map.of(), Map.of())), "a hacked book on a clean sword is not explained");
        assertEquals(Map.of(), PerkEnchantAllowance.granted(Map.of(SHARP, 50), MAX, Map.of(SHARP, 4),
            List.of(Map.of(SHARP, 50))), "nothing past the perk ceiling");
    }

    @Test
    @DisplayName("write caps each level at max + 4, read returns it, an empty write removes the record")
    void writeAndRead() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        PerkEnchantAllowance.write(sword, Map.of(SHARP, 30), MAX);
        assertEquals(Map.of(SHARP, 9), PerkEnchantAllowance.read(sword));
        PerkEnchantAllowance.write(sword, Map.of(), MAX);
        assertTrue(PerkEnchantAllowance.read(sword).isEmpty());
        ItemStack plain = new ItemStack(Items.IRON_SWORD);
        PerkEnchantAllowance.write(plain, Map.of(), MAX);
        assertFalse(plain.has(DataComponents.CUSTOM_DATA), "a clean item stays unmarked");
    }
}
