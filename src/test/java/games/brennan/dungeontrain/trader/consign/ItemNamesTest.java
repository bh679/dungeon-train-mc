package games.brennan.dungeontrain.trader.consign;

import games.brennan.dungeontrain.market.MarketWire;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemNamesTest {

    private static HolderLookup.Provider registries;
    private static final Predicate<String> KNOWS_ALL = k -> true;
    /** A hash no listed row below carries: those rows are not plain items. */
    private static final String PRISTINE = "999";

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    private static ConsignmentView.Item row(ItemStack s, String hash, String name, String key) {
        return new ConsignmentView.Item(BuiltInRegistries.ITEM.getKey(s.getItem()).toString(), s.getCount(), hash, name, "", 0, key);
    }

    private static String keyOf(Component c) {
        return ((TranslatableContents) c.getContents()).getKey();
    }

    /** An old row for plain stone, named in the seller's Spanish, shows the viewer's own name for stone. */
    @Test
    void plainItemUsesTheGamesOwnNameEvenWithoutAKey() {
        ItemStack stone = new ItemStack(Items.COBBLESTONE, 3);
        String hash = MarketWire.componentHash(stone, registries);
        Component c = ItemNames.resolve(row(stone, hash, "Roca", ""), stone, hash, KNOWS_ALL);
        assertEquals("block.minecraft.cobblestone", keyOf(c));
    }

    @Test
    void aKeyUnderTheItemsOwnKeyIsShownTranslated() {
        ItemStack potion = new ItemStack(Items.POTION);
        Component c = ItemNames.resolve(row(potion, "123", "Poción de curación", "item.minecraft.potion.effect.healing"),
            potion, PRISTINE, KNOWS_ALL);
        assertEquals("item.minecraft.potion.effect.healing", keyOf(c));
    }

    /** A forged key (dirt claiming to be a diamond) is ignored: the stored name shows. */
    @Test
    void aKeyForAnotherItemFallsBackToTheName() {
        ItemStack dirt = new ItemStack(Items.DIRT);
        Component c = ItemNames.resolve(row(dirt, "123", "Muddy", "item.minecraft.diamond"), dirt, PRISTINE, KNOWS_ALL);
        assertInstanceOf(PlainTextContents.class, c.getContents());
        assertEquals("Muddy", c.getString());
    }

    @Test
    void aKeyTheViewerDoesntKnowFallsBackToTheName() {
        ItemStack potion = new ItemStack(Items.POTION);
        Component c = ItemNames.resolve(row(potion, "123", "Odd Potion", "item.minecraft.potion.effect.unknown_x"),
            potion, PRISTINE, k -> false);
        assertEquals("Odd Potion", c.getString());
    }

    @Test
    void customNamedRowsShowTheirText() {
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        Component c = ItemNames.resolve(row(sword, "123", "Grimthorn's Bite", ""), sword, PRISTINE, KNOWS_ALL);
        assertEquals("Grimthorn's Bite", c.getString());
    }

    @Test
    void trustedKeyRules() {
        assertTrue(ItemNames.trustedKey("item.minecraft.book", "item.minecraft.book", KNOWS_ALL));
        assertFalse(ItemNames.trustedKey("item.minecraft.bookcase", "item.minecraft.book", KNOWS_ALL));
        assertFalse(ItemNames.trustedKey("item.minecraft.book.%s", "item.minecraft.book", KNOWS_ALL));
        assertFalse(ItemNames.trustedKey("", "item.minecraft.book", KNOWS_ALL));
    }
}
