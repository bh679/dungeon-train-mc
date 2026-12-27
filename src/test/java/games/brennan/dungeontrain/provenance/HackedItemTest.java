package games.brennan.dungeontrain.provenance;

import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class HackedItemTest {

    private static final UUID STEVE = UUID.fromString("00000000-0000-0000-0000-00000000beef");
    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = VanillaRegistries.createLookup();
    }

    @AfterEach
    void resetRegistry() {
        HackedRegistry.accept(HackedRegistry.Snapshot.EMPTY);
    }

    private static Holder<Enchantment> ench(ResourceKey<Enchantment> key) {
        return registries.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
    }

    private static ItemEnchantments levels(Map<ResourceKey<Enchantment>, Integer> levels) {
        ItemEnchantments.Mutable m = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        levels.forEach((k, v) -> m.set(ench(k), v));
        return m.toImmutable();
    }

    /** The Sharpness 15 / Looting 15 unbreakable sword from the 2026-12-08 review. */
    private static ItemStack godSword() {
        ItemStack s = new ItemStack(Items.NETHERITE_SWORD);
        s.set(DataComponents.ENCHANTMENTS, levels(Map.of(Enchantments.SHARPNESS, 15, Enchantments.LOOTING, 15)));
        s.set(DataComponents.UNBREAKABLE, new Unbreakable(true));
        return s;
    }

    private static ItemStack book(int sharpness) {
        ItemStack s = new ItemStack(Items.ENCHANTED_BOOK);
        s.set(DataComponents.STORED_ENCHANTMENTS, levels(Map.of(Enchantments.SHARPNESS, sharpness)));
        return s;
    }

    @Test
    @DisplayName("The fingerprint matches the frozen vectors the relay test also checks")
    void fingerprintVectors() {
        assertEquals(Optional.of("a69f2bb98c90580e5bb19cb511efcb37"), HackedItem.fingerprint(godSword()));
        assertEquals(Optional.of("37607e40572ae25f0e7cde199d444a86"), HackedItem.fingerprint(book(15)));
    }

    @Test
    @DisplayName("Name, lore, damage and provenance never change the fingerprint")
    void fingerprintIgnoresCosmetics() {
        ItemStack renamed = godSword();
        renamed.set(DataComponents.CUSTOM_NAME, Component.literal("gift from anehod"));
        renamed.setDamageValue(40);
        ItemProvenance.claim(renamed, STEVE, "Steve", 20000, Optional.empty(), 7, 0);
        assertEquals(HackedItem.fingerprint(godSword()), HackedItem.fingerprint(renamed));
    }

    @Test
    @DisplayName("Vanilla-legal gear has no signal and no fingerprint; over-max or unbreakable does")
    void signal() {
        ItemStack legal = new ItemStack(Items.DIAMOND_SWORD);
        legal.set(DataComponents.ENCHANTMENTS, levels(Map.of(Enchantments.SHARPNESS, 5)));
        assertFalse(HackedItem.hasSignal(legal));
        assertEquals(Optional.empty(), HackedItem.fingerprint(legal));
        assertFalse(HackedItem.hasSignal(new ItemStack(Items.NETHERITE_SWORD)));
        assertTrue(HackedItem.hasSignal(book(6)));
        ItemStack unbreakable = new ItemStack(Items.STICK);
        unbreakable.set(DataComponents.UNBREAKABLE, new Unbreakable(true));
        assertTrue(HackedItem.hasSignal(unbreakable));
    }

    @Test
    @DisplayName("markHacked writes the flag once; the id is frozen and copies share it")
    void markIsFrozen() {
        ItemStack sword = godSword();
        String id = HackedItem.markHacked(sword, "enchant_over_max");
        assertEquals(32, id.length());
        assertTrue(HackedItem.isHacked(sword));
        sword.set(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        assertEquals(id, HackedItem.markHacked(sword, "unbreakable"));
        assertEquals(Optional.of(id), HackedItem.hackedId(sword.copy()));
        assertEquals("enchant_over_max", HackedItem.flag(sword).orElseThrow().getString(HackedItem.KEY_WHY));
    }

    @Test
    @DisplayName("The content id is the same on every copy of one item and differs by first holder")
    void contentIdDeterministic() {
        assertEquals(HackedItem.contentId(godSword()), HackedItem.contentId(godSword()));
        ItemStack held = godSword();
        ItemProvenance.markFresh(held, java.util.OptionalInt.empty());
        ItemProvenance.claim(held, STEVE, "Steve", 20000, Optional.empty(), 7, 0);
        assertNotEquals(HackedItem.contentId(godSword()), HackedItem.contentId(held));
        assertEquals(Optional.of(HackedItem.contentId(held)), HackedItem.hackedId(held));
    }

    @Test
    @DisplayName("The flag sits beside provenance and survives a provenance claim")
    void besideProvenance() {
        ItemStack sword = godSword();
        HackedItem.markHacked(sword, "manual");
        ItemProvenance.markFresh(sword, java.util.OptionalInt.empty());
        ItemProvenance.claim(sword, STEVE, "Steve", 20000, Optional.empty(), 7, 0);
        assertTrue(HackedItem.isHacked(sword));
        assertTrue(ItemProvenance.hasHolder(sword));
    }

    @Test
    @DisplayName("Taint: the same item takes the input's flag whole, a different item gets its own id")
    void taint() {
        ItemStack hacked = godSword();
        String id = HackedItem.markHacked(hacked, "manual");
        CustomData.update(DataComponents.CUSTOM_DATA, hacked, root -> root.putLong(HackedItem.VERIFIED_TAG, 7L));

        ItemStack repaired = godSword();
        HackedItem.taint(repaired, List.of(new ItemStack(Items.NETHERITE_SWORD), hacked));
        assertEquals(Optional.of(id), HackedItem.hackedId(repaired));
        assertTrue(HackedItem.label(repaired).orElseThrow().verified());

        ItemStack hackedBook = book(15);
        String bookId = HackedItem.markHacked(hackedBook, "manual");
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.set(DataComponents.ENCHANTMENTS, levels(Map.of(Enchantments.SHARPNESS, 15)));
        HackedItem.taint(sword, List.of(new ItemStack(Items.DIAMOND_SWORD), hackedBook));
        assertTrue(HackedItem.isHacked(sword));
        assertNotEquals(bookId, HackedItem.hackedId(sword).orElseThrow());
        assertEquals(bookId, HackedItem.flag(sword).orElseThrow().getString(HackedItem.KEY_FROM));
        assertEquals(HackedItem.WHY_TAINTED, HackedItem.flag(sword).orElseThrow().getString(HackedItem.KEY_WHY));
    }

    @Test
    @DisplayName("Taint: the same thing made from two players' items is two items")
    void taintKeepsPlayersApart() {
        ItemStack mine = new ItemStack(Items.STICK);
        ItemStack theirs = new ItemStack(Items.STICK);
        HackedItem.markHacked(mine, "not_in_game", STEVE);
        HackedItem.markHacked(theirs, "not_in_game", UUID.fromString("00000000-0000-0000-0000-00000000cafe"));
        ItemStack a = new ItemStack(Items.LADDER);
        ItemStack b = new ItemStack(Items.LADDER);
        HackedItem.taint(a, List.of(mine));
        HackedItem.taint(b, List.of(theirs));
        assertNotEquals(HackedItem.hackedId(a), HackedItem.hackedId(b));
    }

    @Test
    @DisplayName("Taint does nothing when no input is hacked")
    void taintClean() {
        ItemStack out = new ItemStack(Items.DIAMOND_SWORD);
        HackedItem.taint(out, List.of(new ItemStack(Items.DIAMOND_SWORD), book(15)));
        assertFalse(HackedItem.isHacked(out));
    }

    @Test
    @DisplayName("A stripped copy is re-flagged from the registry with the registry's id")
    void recogniseFromRegistry() {
        String fp = HackedItem.fingerprint(godSword()).orElseThrow();
        String id = "0123456789abcdef0123456789abcdef";
        HackedRegistry.accept(new HackedRegistry.Snapshot(Map.of(fp, id), Set.of(), Set.of()));
        ItemStack copy = godSword();
        assertEquals(Optional.of(id), HackedItem.recognise(copy));
        assertEquals(Optional.of(id), HackedItem.hackedId(copy));
        assertEquals(HackedItem.WHY_REGISTRY, HackedItem.flag(copy).orElseThrow().getString(HackedItem.KEY_WHY));
        assertEquals(Optional.empty(), HackedItem.recognise(book(15)));
    }

    @Test
    @DisplayName("A registry match never re-flags a level a perk could have given (max + 4)")
    void recogniseNeedsStrongSignal() {
        ItemStack perkBook = book(9);
        String fp = HackedItem.fingerprint(perkBook).orElseThrow();
        HackedRegistry.accept(new HackedRegistry.Snapshot(Map.of(fp, "0123456789abcdef0123456789abcdef"), Set.of(), Set.of()));
        assertEquals(Optional.empty(), HackedItem.recognise(perkBook));
        assertFalse(HackedItem.isHacked(perkBook));
        assertTrue(HackedFingerprint.hasStrongSignal(book(10)));
        assertFalse(HackedFingerprint.hasStrongSignal(new ItemStack(Items.STICK)));
    }

    @Test
    @DisplayName("Marking an item whose fingerprint is registered takes the registry's id")
    void markUsesRegistryId() {
        String fp = HackedItem.fingerprint(godSword()).orElseThrow();
        String id = "fedcba9876543210fedcba9876543210";
        HackedRegistry.accept(new HackedRegistry.Snapshot(Map.of(fp, id), Set.of(), Set.of()));
        assertEquals(id, HackedItem.markHacked(godSword(), "enchant_over_max"));
    }

    @Test
    @DisplayName("An admin clear makes the item read clean, strips it on recognise and blocks re-marking")
    void cleared() {
        ItemStack sword = godSword();
        String id = HackedItem.markHacked(sword, "manual");
        CustomData.update(DataComponents.CUSTOM_DATA, sword, root -> root.putLong(HackedItem.VERIFIED_TAG, 7L));
        String fp = HackedItem.fingerprint(sword).orElseThrow();
        HackedRegistry.accept(new HackedRegistry.Snapshot(Map.of(fp, id), Set.of(fp), Set.of(id)));
        assertTrue(HackedItem.isCleared(sword));
        assertFalse(HackedItem.isHacked(sword));
        assertEquals(Optional.empty(), HackedItem.recognise(sword));
        assertTrue(HackedItem.flag(sword).isEmpty());
        assertTrue(HackedItem.label(sword).isEmpty());
        assertNull(HackedItem.markHacked(sword, "manual"));
    }

    @Test
    @DisplayName("Only a lone 'not in game' flag on an item since exempted is outdated")
    void outdatedFlag() {
        var mirror = net.minecraft.resources.ResourceLocation.parse("vista:mirror");
        var sword = net.minecraft.resources.ResourceLocation.parse("betterend:aeternium_sword");
        assertTrue(HackedItem.outdated("not_in_game", mirror, () -> true));
        assertFalse(HackedItem.outdated("not_in_game", mirror, () -> false), "another hack on it keeps the flag");
        assertFalse(HackedItem.outdated("unbreakable", mirror, () -> true));
        assertFalse(HackedItem.outdated("tainted", mirror, () -> true));
        assertFalse(HackedItem.outdated("not_in_game", sword, () -> true));
    }

    @Test
    @DisplayName("Clearing outdated flags leaves every other flagged item alone")
    void clearOutdatedLeavesOthers() {
        ItemStack stick = new ItemStack(Items.STICK);
        HackedItem.markHacked(stick, "not_in_game");
        assertFalse(HackedItem.clearOutdated(stick));
        assertTrue(HackedItem.isHacked(stick));
        assertFalse(HackedItem.clearOutdated(new ItemStack(Items.STICK)));
    }

    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000cafe");

    @Test
    @DisplayName("The same item found on two players is two items when nobody is recorded as its holder")
    void finderSeparatesUnheldItems() {
        ItemStack steves = new ItemStack(Items.STICK);
        ItemStack alexs = new ItemStack(Items.STICK);
        String a = HackedItem.markHacked(steves, "not_in_game", STEVE);
        String b = HackedItem.markHacked(alexs, "not_in_game", ALEX);
        assertNotEquals(a, b);
        assertTrue(a.matches("[0-9a-f]{32}"), "the relay takes 32 hex");
        assertEquals(a, HackedItem.markHacked(new ItemStack(Items.STICK), "not_in_game", STEVE));
        assertEquals(a, HackedItem.markHacked(steves, "not_in_game", ALEX), "the id stays when the item changes hands");
    }

    @Test
    @DisplayName("A registered copy with no recorded holder is its finder's own, and left to the sweep that opens a case")
    void finderBeforeRegistryId() {
        String fp = HackedItem.fingerprint(book(15)).orElseThrow();
        String shared = "fedcba9876543210fedcba9876543210";
        HackedRegistry.accept(new HackedRegistry.Snapshot(Map.of(fp, shared), Set.of(), Set.of()));
        assertNotEquals(shared, HackedItem.markHacked(book(15), "enchant_over_max", STEVE));
        ItemStack found = book(15);
        assertEquals(Optional.empty(), HackedItem.recognise(found, STEVE));
        assertFalse(HackedItem.isHacked(found));
        assertEquals(Optional.of(shared), HackedItem.recognise(found), "no player around: the registry decides");
        assertEquals(Optional.of(shared), HackedItem.recognise(found, ALEX), "already flagged: its id stays");
    }

    @Test
    @DisplayName("A recorded holder still decides the id, whoever it is found on")
    void recordedHolderWins() {
        ItemStack held = new ItemStack(Items.NETHERITE_SWORD);
        ItemProvenance.markFresh(held, java.util.OptionalInt.empty());
        ItemProvenance.claim(held, STEVE, "Steve", 20000, Optional.empty(), 7, 0);
        String want = HackedItem.contentId(held);
        assertEquals(want, HackedItem.markHacked(held, "not_in_game", ALEX));
    }

    @Test
    @DisplayName("Label: reported by name, verified wins")
    void label() {
        ItemStack sword = godSword();
        assertTrue(HackedItem.label(sword).isEmpty());
        HackedItem.markHacked(sword, "manual");
        assertEquals(Optional.empty(), HackedItem.label(sword).orElseThrow().reportedBy());
        assertTrue(HackedItem.markReported(sword, "Alex"));
        assertFalse(HackedItem.markReported(sword, "Bob"));
        assertEquals(Optional.of("Alex"), HackedItem.label(sword).orElseThrow().reportedBy());
        assertFalse(HackedItem.markReported(new ItemStack(Items.STICK), "Alex"));
    }

    @Test
    @DisplayName("The registry parser drops malformed entries")
    void registryParse() {
        String body = "{\"ok\":true,\"items\":{\"a69f2bb98c90580e5bb19cb511efcb37\":\"0123456789abcdef0123456789abcdef\","
            + "\"bad\":\"x\"},\"cleared\":{\"fps\":[\"nothex\"],\"ids\":[\"0123456789abcdef0123456789abcdef\"]}}";
        HackedRegistry.Snapshot s = HackedRegistry.parse(body).orElseThrow();
        assertEquals(1, s.items().size());
        assertTrue(s.clearedFps().isEmpty());
        assertEquals(1, s.clearedIds().size());
        assertTrue(HackedRegistry.parse("not json").isEmpty());
    }

    @Test
    @DisplayName("The report body carries the content the relay recomputes the fingerprint from")
    void reportBody() {
        ItemStack sword = godSword();
        HackedItem.markHacked(sword, "enchant_over_max");
        var body = HackedReporter.body(sword, HackedItem.flag(sword).orElseThrow());
        assertEquals("minecraft:netherite_sword", body.get("itemId").getAsString());
        assertEquals("a69f2bb98c90580e5bb19cb511efcb37", body.get("fp").getAsString());
        assertTrue(body.get("unbreakable").getAsBoolean());
        assertEquals(2, body.getAsJsonArray("enchants").size());
    }
}
