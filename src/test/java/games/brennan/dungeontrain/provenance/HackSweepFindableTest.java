package games.brennan.dungeontrain.provenance;

import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What {@link HackSweep#checkPassing} looks for before it looks for a player. */
final class HackSweepFindableTest {

    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = VanillaRegistries.createLookup();
    }

    private static ItemStack sword(int sharpness) {
        ItemStack s = new ItemStack(Items.IRON_SWORD);
        s.enchant(registries.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS), sharpness);
        return s;
    }

    @Test
    @DisplayName("An unflagged find counts, a clean or plain item does not")
    void onlyFinds() {
        assertTrue(HackSweep.findable(HackedFlagSink.INSTANCE, sword(255)));
        assertFalse(HackSweep.findable(HackedFlagSink.INSTANCE, sword(5)));
        assertFalse(HackSweep.findable(HackedFlagSink.INSTANCE, new ItemStack(Items.DIRT, 64)));
        assertFalse(HackSweep.findable(HackedFlagSink.INSTANCE, ItemStack.EMPTY));
    }

    @Test
    @DisplayName("An item already flagged is not a find again")
    void flaggedOnce() {
        ItemStack found = sword(255);
        assertTrue(HackedFlagSink.INSTANCE.markHacked(found, "enchant_over_max").isPresent());
        assertFalse(HackSweep.findable(HackedFlagSink.INSTANCE, found));
    }

    @Test
    @DisplayName("Without a server level (a client, a block still loading) nothing is touched")
    void noLevel() {
        ItemStack item = sword(255);
        ItemStack before = item.copy();
        assertFalse(HackSweep.checkPassing(null, () -> Vec3.ZERO, item));
        assertTrue(ItemStack.matches(before, item));
    }
}
