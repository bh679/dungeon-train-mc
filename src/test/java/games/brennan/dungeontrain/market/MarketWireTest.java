package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketWireTest {

    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    private static ItemStack shulkerOf(ItemStack... inside) {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(inside)));
        return box;
    }

    @Test
    void aShulkerBoxTravelsWholeAsOneLot() {
        ItemStack box = shulkerOf(new ItemStack(Items.DIAMOND, 64), new ItemStack(Items.GOLD_INGOT, 3));
        String blob = MarketWire.encode(box, registries).orElseThrow();
        ItemStack back = MarketWire.decode(blob, registries).orElseThrow();
        assertTrue(ItemStack.isSameItemSameComponents(box, back));
        assertEquals(2, MarketWire.contents(back).size());
    }

    @Test
    void displayHashIgnoresCountButNotComponents() {
        ItemStack a = new ItemStack(Items.EMERALD, 20);
        ItemStack b = new ItemStack(Items.EMERALD, 5);
        ItemStack named = new ItemStack(Items.EMERALD, 20);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Lucky"));
        assertEquals(MarketWire.componentHash(a, registries), MarketWire.componentHash(b, registries));
        assertNotEquals(MarketWire.componentHash(a, registries), MarketWire.componentHash(named, registries));
        JsonObject d = MarketWire.display(a, 320, registries);
        assertEquals("minecraft:emerald", d.get("id").getAsString());
        assertEquals(20, d.get("count").getAsInt());
    }

    /**
     * Pinned literal: the hash must not depend on the JVM (vanilla's hashItemAndComponents mixes in
     * identity hashes, so an ask set in one world never matched a payment from another). If this
     * changes, every open exact-ask listing stops matching: treat it as a breaking change.
     */
    @Test
    void componentHashIsTheSameInEveryJvm() {
        assertEquals(PINNED_EMERALD_HASH, MarketWire.componentHash(new ItemStack(Items.EMERALD, 7), registries));
    }

    @Test
    void gearMatchesWhoeverFirstHeldIt() {
        ItemStack plain = new ItemStack(Items.DIAMOND_SWORD);
        ItemStack stamped = new ItemStack(Items.DIAMOND_SWORD);
        net.minecraft.nbt.CompoundTag history = new net.minecraft.nbt.CompoundTag();
        history.putString("who", "Someone");
        net.minecraft.nbt.CompoundTag data = new net.minecraft.nbt.CompoundTag();
        data.put(games.brennan.dungeontrain.provenance.ItemProvenance.TAG, history);
        stamped.set(DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(data));
        assertEquals(MarketWire.componentHash(plain, registries), MarketWire.componentHash(stamped, registries));
        ItemStack worn = new ItemStack(Items.DIAMOND_SWORD);
        worn.setDamageValue(100);
        assertNotEquals(MarketWire.componentHash(plain, registries), MarketWire.componentHash(worn, registries));
    }

    private static final String PINNED_EMERALD_HASH = "1381086560";

    @Test
    void textInsideContainersIsSentForScreening() {
        ItemStack named = new ItemStack(Items.PAPER);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("secret note"));
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(named)));
        JsonObject lot = MarketWire.lot(shulkerOf(bundle), 0, registries).orElseThrow();
        assertTrue(lot.get("text").getAsString().contains("secret note"));
        assertEquals("inside:1", lot.getAsJsonObject("display").get("summary").getAsString());
    }

    @Test
    void containerValueIncludesWhatIsInside() {
        ItemStack box = shulkerOf(new ItemStack(Items.DIAMOND, 10), new ItemStack(Items.GOLD_INGOT, 2));
        long value = MarketValue.of(box, s -> s.is(Items.DIAMOND) ? 100 : s.is(Items.GOLD_INGOT) ? 30 : 8, 0);
        assertEquals(8 + 10 * 100 + 2 * 30, value);
    }

    /** A written book of {@code pages} pages, each {@code chars} chars of word-like text (seeded). */
    private static ItemStack bookOf(long seed, int pages, int chars) {
        java.util.Random rng = new java.util.Random(seed);
        List<net.minecraft.server.network.Filterable<Component>> list = new java.util.ArrayList<>();
        for (int p = 0; p < pages; p++) {
            StringBuilder page = new StringBuilder();
            while (page.length() < chars) {
                int len = 2 + rng.nextInt(8);
                for (int i = 0; i < len; i++) page.append((char) ('a' + rng.nextInt(26)));
                page.append(' ');
            }
            list.add(net.minecraft.server.network.Filterable.passThrough(Component.literal(page.substring(0, chars))));
        }
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        book.set(DataComponents.WRITTEN_BOOK_CONTENT, new net.minecraft.world.item.component.WrittenBookContent(
            net.minecraft.server.network.Filterable.passThrough("Book " + seed), "Player", 0, list, true));
        return book;
    }

    /** The 96 KB cap Brennan confirmed (2026-12-01): any one long book fits, a shulker of long books doesn't. */
    @Test
    void lotCapFitsAnyBookButNotAShulkerOfLongOnes() {
        assertEquals(98_304, MarketWire.MAX_BLOB_CHARS);
        assertTrue(MarketWire.encode(bookOf(1, 100, 1024), registries).isPresent());
        ItemStack[] books = new ItemStack[27];
        for (int i = 0; i < books.length; i++) books[i] = bookOf(100 + i, 100, 250);
        assertTrue(MarketWire.encode(shulkerOf(books), registries).isEmpty());
    }

    /** A written book of {@code pages} pages, each one letter repeated {@code chars} times (compresses to almost nothing). */
    private static ItemStack repetitiveBookOf(int pages, int chars) {
        List<net.minecraft.server.network.Filterable<Component>> list = new java.util.ArrayList<>();
        for (int p = 0; p < pages; p++) {
            list.add(net.minecraft.server.network.Filterable.passThrough(Component.literal("a".repeat(chars))));
        }
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        book.set(DataComponents.WRITTEN_BOOK_CONTENT, new net.minecraft.world.item.component.WrittenBookContent(
            net.minecraft.server.network.Filterable.passThrough("Filler"), "Player", 0, list, true));
        return book;
    }

    /**
     * 27 books of 100 pages, each page {@code chars} copies of one letter. At 8192 chars the blob is
     * about 42 KB (well under the lot cap) but reading it back needs about 22 MB of NBT budget.
     * Survival-length pages (1024) need about 3.2 MB and fit.
     */
    private static ItemStack shulkerOfRepetitiveBooks(int chars) {
        ItemStack[] books = new ItemStack[27];
        for (int i = 0; i < books.length; i++) books[i] = repetitiveBookOf(100, chars);
        return shulkerOf(books);
    }

    /** Whatever the market agrees to send must be readable by whoever collects it. */
    @Test
    void aLotThatEncodesAlwaysDecodes() {
        MarketWire.encode(shulkerOfRepetitiveBooks(8192), registries).ifPresent(blob ->
            assertTrue(MarketWire.decode(blob, registries).isPresent(), "encoded a lot that can never be collected"));
    }

    @Test
    void canTravelMatchesEncode() {
        assertTrue(MarketWire.canTravel(shulkerOf(new ItemStack(Items.DIAMOND, 64), new ItemStack(Items.GOLD_INGOT, 3)), registries));
        assertTrue(MarketWire.canTravel(shulkerOfRepetitiveBooks(1024), registries));
        assertFalse(MarketWire.canTravel(shulkerOfRepetitiveBooks(8192), registries));
    }

    @Test
    void garbageBlobsDecodeToNothing() {
        assertTrue(MarketWire.decode("not-base64!!", registries).isEmpty());
        assertTrue(MarketWire.decode("QUJD", registries).isEmpty());
    }
}
