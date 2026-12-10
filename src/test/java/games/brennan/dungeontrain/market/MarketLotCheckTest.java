package games.brennan.dungeontrain.market;

import games.brennan.dungeontrain.trader.consign.Untradable;

import games.brennan.dungeontrain.provenance.HackCheck;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.ScoreContents;
import net.minecraft.network.chat.contents.SelectorContents;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A lot from the relay is checked before it is given: {@link MarketLotCheck} with {@link MarketWire}. */
class MarketLotCheckTest {

    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = VanillaRegistries.createLookup();
    }

    // ---- fixtures ---------------------------------------------------------------------------------

    private static Component trap() {
        Style evil = Style.EMPTY
            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/op everyone"))
            .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("click me")))
            .withInsertion("/kill @a");
        return Component.literal("Free diamonds ").withStyle(evil)
            .append(Component.selector("@a", Optional.empty()))
            .append(Component.score("@p", "secret"))
            .append(Component.translatable("chat.type.text", Component.literal("arg").withStyle(evil), "plain"));
    }

    private static ItemStack trapBook() {
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        book.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(Filterable.passThrough("Gift"), "someone",
            0, List.of(Filterable.passThrough(trap()), new Filterable<>(trap(), Optional.of(trap()))), false));
        book.set(DataComponents.CUSTOM_NAME, trap());
        book.set(DataComponents.LORE, new ItemLore(List.of(trap())));
        return book;
    }

    private static ItemStack godSword() {
        ItemEnchantments.Mutable m = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        m.set(registries.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS), 255);
        ItemStack s = new ItemStack(Items.DIAMOND_SWORD);
        s.set(DataComponents.ENCHANTMENTS, m.toImmutable());
        return s;
    }

    private static ItemStack shulker(ItemStack... inside) {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(inside)));
        return box;
    }

    private static ItemStack bundle(ItemStack... inside) {
        ItemStack b = new ItemStack(Items.BUNDLE);
        b.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(inside)));
        return b;
    }

    /** The lot as the relay would hand it back: encode, decode, screen. */
    private static MarketLotCheck.Verdict roundTrip(ItemStack stack, List<ItemStack> flagged) {
        String blob = MarketWire.encode(stack, registries).orElseThrow();
        ItemStack back = MarketWire.decode(blob, registries).orElseThrow();
        return MarketLotCheck.screen(back, flagged::add);
    }

    /** Any click, hover or insertion action, or worked-out text, anywhere in {@code c}. */
    private static boolean unsafe(Component c) {
        Style s = c.getStyle();
        if (s.getClickEvent() != null || s.getHoverEvent() != null || s.getInsertion() != null) return true;
        if (c.getContents() instanceof SelectorContents || c.getContents() instanceof ScoreContents) return true;
        if (c.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t) {
            for (Object a : t.getArgs()) if (a instanceof Component ac && unsafe(ac)) return true;
        }
        for (Component sib : c.getSiblings()) if (unsafe(sib)) return true;
        return false;
    }

    private static void assertBookSafe(ItemStack book) {
        WrittenBookContent content = book.get(DataComponents.WRITTEN_BOOK_CONTENT);
        assertTrue(content.resolved(), "never worked out again when read");
        for (Filterable<Component> page : content.pages()) {
            assertFalse(unsafe(page.raw()), "raw page: " + page.raw());
            page.filtered().ifPresent(f -> assertFalse(unsafe(f), "filtered page"));
            assertTrue(page.raw().getString().startsWith("Free diamonds "), "the words stay");
        }
        assertFalse(unsafe(book.get(DataComponents.CUSTOM_NAME)));
        book.get(DataComponents.LORE).lines().forEach(l -> assertFalse(unsafe(l)));
    }

    // ---- text ------------------------------------------------------------------------------------

    @Test
    void bookWithCommandClicksIsMadeHarmless() {
        ItemStack sent = trapBook();
        assertTrue(unsafe(sent.get(DataComponents.WRITTEN_BOOK_CONTENT).pages().get(0).raw()), "fixture is a trap");
        MarketLotCheck.Verdict v = roundTrip(sent, new ArrayList<>());
        assertTrue(v.give().isPresent());
        assertBookSafe(v.give().get());
        assertTrue(unsafe(sent.get(DataComponents.WRITTEN_BOOK_CONTENT).pages().get(0).raw()), "input not mutated");
    }

    @Test
    void bookInsideShulkerInsideBundleIsMadeHarmless() {
        MarketLotCheck.Verdict v = roundTrip(bundle(shulker(ItemStack.EMPTY, trapBook())), new ArrayList<>());
        ItemStack outer = v.give().orElseThrow();
        ItemStack box = outer.get(DataComponents.BUNDLE_CONTENTS).items().iterator().next();
        ItemContainerContents c = box.get(DataComponents.CONTAINER);
        assertTrue(c.getStackInSlot(0).isEmpty(), "slot positions kept");
        assertBookSafe(c.getStackInSlot(1));
    }

    // ---- size ------------------------------------------------------------------------------------

    private static ItemStack padded(int bytes) {
        ItemStack s = new ItemStack(Items.STICK);
        CompoundTag t = new CompoundTag();
        t.putByteArray("pad", new byte[bytes]); // zeros: tiny once gzipped, large once read
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
        return s;
    }

    private static String rawBlob(ItemStack s) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed((CompoundTag) s.save(registries), out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    @Test
    void oversizedLotIsRefusedBothWays() throws IOException {
        ItemStack big = padded(1_500_000); // past the 1 MiB budget, under the old 4 MiB one
        String blob = rawBlob(big);
        assertTrue(blob.length() <= MarketWire.MAX_BLOB_CHARS, "small on the wire: only the read budget stops it");
        assertTrue(MarketWire.decode(blob, registries).isEmpty(), "a forged lot this big is never given");
        assertFalse(MarketWire.canTravel(big, registries), "and can't be sent");
        assertTrue(MarketWire.MAX_READ_BYTES <= 2_097_152L / 2, "well under the client's 2 MiB network quota");
    }

    @Test
    void lotUnderTheBudgetStillTravels() throws IOException {
        ItemStack ok = padded(800_000);
        assertTrue(MarketWire.decode(rawBlob(ok), registries).isPresent());
        assertTrue(MarketWire.canTravel(ok, registries));
    }

    // ---- hacked and operator-only items ----------------------------------------------------------

    @Test
    void hackedItemIsHandedToTheCheckIncludingNested() {
        List<ItemStack> flagged = new ArrayList<>();
        // Stand-in for the hacked flag: marks the stack it is handed, as HackSweep.check does.
        String blob = MarketWire.encode(shulker(godSword()), registries).orElseThrow();
        MarketLotCheck.Verdict v = MarketLotCheck.screen(MarketWire.decode(blob, registries).orElseThrow(), s -> {
            flagged.add(s);
            if (HackCheck.verdict(s).isPresent()) {
                CompoundTag t = new CompoundTag();
                t.putBoolean("test_flag", true);
                s.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
            }
        });
        assertTrue(v.give().isPresent(), "given, so the flag follows it");
        assertEquals(2, flagged.size(), "the sword inside and the box");
        assertTrue(flagged.stream().anyMatch(s -> s.is(Items.DIAMOND_SWORD) && HackCheck.verdict(s).isPresent()));
        ItemStack inside = v.give().get().get(DataComponents.CONTAINER).getStackInSlot(0);
        assertTrue(inside.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getBoolean("test_flag"),
            "the flag reaches the item given, inside the box");
    }

    @Test
    void operatorOnlyItemsAreRefusedAtAnyDepth() {
        assertEquals("operator_only", roundTrip(new ItemStack(Items.COMMAND_BLOCK), new ArrayList<>()).refused());
        assertEquals("operator_only", roundTrip(new ItemStack(Items.DEBUG_STICK), new ArrayList<>()).refused());
        assertEquals("operator_only", roundTrip(bundle(shulker(new ItemStack(Items.STRUCTURE_BLOCK))), new ArrayList<>()).refused());
    }

    @Test
    void ordinaryItemsComeThroughUnchanged() {
        ItemEnchantments.Mutable m = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        m.set(registries.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.MENDING), 1);
        ItemStack mending = new ItemStack(Items.ENCHANTED_BOOK);
        mending.set(DataComponents.STORED_ENCHANTMENTS, m.toImmutable());
        ItemStack named = new ItemStack(Items.DIAMOND, 12);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Shiny").withStyle(Style.EMPTY.withBold(true)));
        for (ItemStack s : List.of(new ItemStack(Items.DIAMOND, 64), mending, named, shulker(new ItemStack(Items.EMERALD, 5)))) {
            ItemStack out = roundTrip(s, new ArrayList<>()).give().orElseThrow();
            assertTrue(ItemStack.isSameItemSameComponents(s, out), "unchanged: " + s);
            assertEquals(s.getCount(), out.getCount());
            assertEquals(MarketWire.componentHash(s, registries), MarketWire.componentHash(out, registries));
        }
    }

    /** {@code levels} bundles, one inside the next, the innermost holding a piece of dirt. */
    private static ItemStack nest(int levels) {
        ItemStack s = new ItemStack(Items.DIRT);
        for (int i = 0; i < levels; i++) s = bundle(s);
        return s;
    }

    @Test
    void nestingLimitMatchesListing() {
        ItemStack atLimit = nest(Untradable.MAX_DEPTH);
        assertFalse(Untradable.holds(atLimit), "listing accepts the deepest allowed nest");
        assertTrue(MarketLotCheck.refusal(atLimit).isEmpty());
        assertTrue(roundTrip(atLimit, new ArrayList<>()).give().isPresent(), "and it is delivered");

        ItemStack tooDeep = nest(Untradable.MAX_DEPTH + 1);
        assertTrue(Untradable.holds(tooDeep), "one more level is refused at listing");
        assertTrue(MarketLotCheck.refusal(tooDeep).isPresent());
        assertTrue(MarketLotCheck.screen(tooDeep, x -> {}).give().isEmpty(), "and at delivery");
    }

    @Test
    void whateverListsIsDelivered() {
        List<ItemStack> lots = List.of(new ItemStack(Items.DIAMOND, 3), nest(1), nest(Untradable.MAX_DEPTH),
            nest(Untradable.MAX_DEPTH + 1), shulker(nest(Untradable.MAX_DEPTH - 1)), shulker(nest(Untradable.MAX_DEPTH)),
            new ItemStack(Items.COMMAND_BLOCK), new ItemStack(Items.COMMAND_BLOCK_MINECART),
            bundle(new ItemStack(Items.DEBUG_STICK)), trapBook());
        for (ItemStack lot : lots) {
            boolean lists = MarketLotCheck.refusal(lot).isEmpty();
            assertEquals(lists, MarketLotCheck.screen(lot, x -> {}).give().isPresent(), "listing and delivery agree: " + lot);
        }
    }

    @Test
    void commandBlockMinecartIsOperatorOnly() {
        assertEquals("operator_only", MarketLotCheck.screen(new ItemStack(Items.COMMAND_BLOCK_MINECART), x -> {}).refused());
    }

    @Test
    void listingTextReachesTheDeepestAllowedItem() {
        ItemStack named = new ItemStack(Items.DIRT);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("deep name"));
        ItemStack s = named;
        for (int i = 0; i < Untradable.MAX_DEPTH; i++) s = bundle(s);
        assertTrue(MarketWire.text(s, 0).contains("deep name"), "text the relay screens covers every level that can be listed");
    }
}
