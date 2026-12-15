package games.brennan.dungeontrain.perks.effects.warlock;

import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Which items the Throwables outline and hover text go on. */
final class ThrowableItemsTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    @DisplayName("every kind of throw has its item, so none goes without an outline")
    void everyKind() {
        Set<PerkThrow> found = EnumSet.noneOf(PerkThrow.class);
        for (Item item : BuiltInRegistries.ITEM) {
            PerkThrow kind = ThrowableItems.of(new ItemStack(item));
            if (kind != null) found.add(kind);
        }
        assertEquals(EnumSet.allOf(PerkThrow.class), found);
    }

    @Test
    @DisplayName("every hit the perk adds to has its outline and text, under the name already saved")
    void everyHit() {
        for (WarlockPerks.ThrowKind kind : WarlockPerks.ThrowKind.values()) assertEquals(kind.name(), PerkThrow.of(kind).name());
        assertNull(PerkThrow.of(null));
    }

    @Test
    @DisplayName("anything else, and an empty slot, is not a throwable")
    void others() {
        assertNull(ThrowableItems.of(new ItemStack(Items.IRON_INGOT)));
        assertNull(ThrowableItems.of(ItemStack.EMPTY));
    }
}
