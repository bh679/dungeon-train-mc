package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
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

    /** A signed book of 100 full pages (one letter repeated), titled {@code title}. */
    private static ItemStack fullWrittenBook(String title) {
        List<net.minecraft.server.network.Filterable<Component>> pages = new java.util.ArrayList<>();
        for (int p = 0; p < 100; p++) pages.add(net.minecraft.server.network.Filterable.passThrough(Component.literal("a".repeat(1024))));
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        book.set(DataComponents.WRITTEN_BOOK_CONTENT, new net.minecraft.world.item.component.WrittenBookContent(
            net.minecraft.server.network.Filterable.passThrough(title), "Player", 0, pages, true));
        return book;
    }

    /** A shulker box of {@code bundles} bundles, each holding 16 different {@link #fullWrittenBook}s (a full bundle). */
    private static ItemStack shulkerOfBookBundles(int bundles) {
        ItemStack[] inside = new ItemStack[bundles];
        for (int b = 0; b < bundles; b++) {
            List<ItemStack> books = new java.util.ArrayList<>();
            for (int k = 0; k < 16; k++) books.add(fullWrittenBook("Book " + b + "-" + k));
            ItemStack bundle = new ItemStack(Items.BUNDLE);
            bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(books));
            inside[b] = bundle;
        }
        return shulkerOf(inside);
    }

    /** Whatever the market agrees to send must be readable by whoever collects it. */
    @Test
    void aLotThatEncodesAlwaysDecodes() {
        MarketWire.encode(shulkerOfBookBundles(4), registries).ifPresent(blob ->
            assertTrue(MarketWire.decode(blob, registries).isPresent(), "encoded a lot that can never be collected"));
    }

    @Test
    void canTravelMatchesEncode() {
        assertTrue(MarketWire.canTravel(shulkerOf(new ItemStack(Items.DIAMOND, 64), new ItemStack(Items.GOLD_INGOT, 3)), registries));
        assertFalse(MarketWire.canTravel(shulkerOfBookBundles(4), registries));
    }

    @Test
    void garbageBlobsDecodeToNothing() {
        assertTrue(MarketWire.decode("not-base64!!", registries).isEmpty());
        assertTrue(MarketWire.decode("QUJD", registries).isEmpty());
    }

    /** A plain item's name travels as its key with English beside it, so viewers read their own language. */
    @Test
    void plainNamesTravelAsKeyWithEnglish() {
        JsonObject book = MarketWire.display(new ItemStack(Items.BOOK, 2), 0, registries);
        assertEquals("item.minecraft.book", book.get("key").getAsString());
        assertEquals("Book", book.get("name").getAsString());

        ItemStack potion = PotionContents.createItemStack(Items.POTION, Potions.HEALING);
        JsonObject p = MarketWire.display(potion, 0, registries);
        assertEquals("item.minecraft.potion.effect.healing", p.get("key").getAsString());
        assertEquals("Potion of Healing", p.get("name").getAsString());
    }

    /** A custom name (an AIN name is one) is the seller's text: no key, sent as written. */
    @Test
    void customNamesTravelAsTextWithoutKey() {
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        sword.set(DataComponents.CUSTOM_NAME, Component.literal("Grimthorn's Bite"));
        JsonObject d = MarketWire.display(sword, 0, registries);
        assertFalse(d.has("key"));
        assertEquals("Grimthorn's Bite", d.get("name").getAsString());

        ItemStack keyed = new ItemStack(Items.STONE);
        keyed.set(DataComponents.CUSTOM_NAME, Component.translatable("item.minecraft.diamond"));
        assertFalse(MarketWire.display(keyed, 0, registries).has("key"), "a custom name never becomes a key");
    }

    /** A name with arguments carries text the key can't (a player head's owner): it travels as text. */
    @Test
    void namesWithArgumentsTravelAsText() {
        ItemStack odd = new ItemStack(Items.PAPER);
        odd.set(DataComponents.ITEM_NAME, Component.translatable("block.minecraft.player_head.named", "Steve"));
        JsonObject d = MarketWire.display(odd, 0, registries);
        assertFalse(d.has("key"));
        assertTrue(d.get("name").getAsString().contains("Steve"));
    }

    /**
     * A singleplayer world runs in the player's language; the stored name must still be English.
     * The game here "speaks Spanish": every key reads back as "Libro".
     */
    @Test
    void storedNameIsEnglishWhateverTheGamesLanguage() {
        boolean english = EnglishNames.gameLanguageIsEnglish;
        EnglishNames.gameLanguageIsEnglish = false; // as in singleplayer: read the en_us files
        Language before = Language.getInstance();
        Language.inject(new Language() {
            @Override public String getOrDefault(String key, String fallback) { return "Libro"; }
            @Override public boolean has(String key) { return true; }
            @Override public boolean isDefaultRightToLeft() { return false; }
            @Override public FormattedCharSequence getVisualOrder(FormattedText text) { return FormattedCharSequence.EMPTY; }
        });
        try {
            assertEquals("Libro", new ItemStack(Items.BOOK).getHoverName().getString(), "the fake language is live");
            assertEquals("Book", MarketWire.display(new ItemStack(Items.BOOK), 0, registries).get("name").getAsString());
            assertEquals("Book", EnglishNames.of("item.minecraft.book").orElseThrow(), "en_us table loads");
            assertEquals("Book", MarketWire.englishName(new ItemStack(Items.BOOK)), "hack reports read the same name");
            ItemStack named = new ItemStack(Items.BOOK);
            named.set(DataComponents.CUSTOM_NAME, Component.literal("我的书"));
            assertEquals("我的书", MarketWire.englishName(named), "a player's own name is kept as written");
        } finally {
            Language.inject(before);
            EnglishNames.gameLanguageIsEnglish = english;
        }
    }
}
