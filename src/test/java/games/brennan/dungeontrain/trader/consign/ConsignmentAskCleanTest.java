package games.brennan.dungeontrain.trader.consign;

import games.brennan.dungeontrain.market.MarketWire;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An ask arrives from the client as whole stacks: only what the item is goes on to buyers. */
class ConsignmentAskCleanTest {

    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = VanillaRegistries.createLookup();
    }

    private static ItemEnchantments sharpness(int level) {
        ItemEnchantments.Mutable m = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        m.set(registries.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS), level);
        return m.toImmutable();
    }

    @Test
    void aNamedLoredAskLosesItsWordsButKeepsWhatItIs() {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.set(DataComponents.ENCHANTMENTS, sharpness(5));
        sword.set(DataComponents.CUSTOM_NAME, Component.literal("visit my-scam-site dot com"));
        sword.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("more words"))));
        ItemStack out = ConsignmentActions.cleanAsk(List.of(sword)).get(0);
        assertFalse(out.has(DataComponents.CUSTOM_NAME));
        assertTrue(out.getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines().isEmpty(), "back to the default, empty");
        assertEquals(sword.get(DataComponents.ENCHANTMENTS), out.get(DataComponents.ENCHANTMENTS));
        String name = MarketWire.display(out, 0, registries).get("name").getAsString();
        assertFalse(name.contains("scam"), name);
        assertTrue(sword.has(DataComponents.CUSTOM_NAME), "the client's stack isn't changed");
    }

    @Test
    void anEmptyShulkerAskStillMatchesARealEmptyShulker() {
        ItemStack asked = new ItemStack(Items.SHULKER_BOX);
        asked.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND))));
        ItemStack out = ConsignmentActions.cleanAsk(List.of(asked)).get(0);
        assertEquals(MarketWire.componentHash(new ItemStack(Items.SHULKER_BOX), registries),
            MarketWire.componentHash(out, registries), "contents reset to the item's own default, not removed");
    }

    @Test
    void hackedOrOperatorOnlyAsksAreRefused() {
        ItemStack god = new ItemStack(Items.DIAMOND_SWORD);
        god.set(DataComponents.ENCHANTMENTS, sharpness(255));
        assertNull(ConsignmentActions.cleanAsk(List.of(god)));
        assertNull(ConsignmentActions.cleanAsk(List.of(new ItemStack(Items.COMMAND_BLOCK))));
    }

    @Test
    void plainAsksAreUnchanged() {
        ItemStack diamonds = new ItemStack(Items.DIAMOND, 12);
        ItemStack out = ConsignmentActions.cleanAsk(List.of(diamonds)).get(0);
        assertTrue(ItemStack.matches(diamonds, out));
    }
}
