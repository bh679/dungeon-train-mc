package games.brennan.dungeontrain.provenance;

import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The detector's finds land in the hacked flag, through the steps {@link HackSweep#check} takes. */
final class HackedFlagSinkTest {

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

    private static ItemStack prot120Chestplate() {
        ItemStack s = new ItemStack(Items.NETHERITE_CHESTPLATE);
        ItemEnchantments.Mutable m = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        m.set(registries.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.PROTECTION), 120);
        s.set(DataComponents.ENCHANTMENTS, m.toImmutable());
        return s;
    }

    /** What {@link HackSweep#check} does with a stack, minus the holder's log line and event. */
    private static Optional<String> detect(HackSweep.FlagSink sink, ItemStack stack) {
        if (!HackCheck.worthChecking(stack) || sink.isHacked(stack)) return Optional.empty();
        return HackCheck.verdict(stack).flatMap(v -> sink.markHacked(stack, v.reason().code()));
    }

    @Test
    @DisplayName("A Protection 120 find is flagged with the detector's reason, once")
    void findIsFlagged() {
        ItemStack piece = prot120Chestplate();
        Optional<String> id = detect(HackedFlagSink.INSTANCE, piece);
        assertTrue(id.isPresent());
        assertTrue(HackedItem.isHacked(piece));
        assertEquals(id, HackedItem.hackedId(piece));
        assertEquals("enchant_over_max", HackedItem.flag(piece).orElseThrow().getString("why"));
        assertEquals(Optional.empty(), detect(HackedFlagSink.INSTANCE, piece), "a flagged item is not found again");
    }

    @Test
    @DisplayName("An unbreakable find carries the unbreakable reason")
    void unbreakableReason() {
        ItemStack sword = new ItemStack(Items.IRON_SWORD);
        sword.set(DataComponents.UNBREAKABLE, new Unbreakable(true));
        assertTrue(detect(HackedFlagSink.INSTANCE, sword).isPresent());
        assertEquals("unbreakable", HackedItem.flag(sword).orElseThrow().getString("why"));
    }

    @Test
    @DisplayName("An item an admin cleared is never tagged again, so no find is announced")
    void clearedIsNotTagged() {
        ItemStack piece = prot120Chestplate();
        String fp = HackedItem.fingerprint(piece).orElseThrow();
        HackedRegistry.accept(new HackedRegistry.Snapshot(Map.of(), Set.of(fp), Set.of()));
        assertEquals(Optional.empty(), detect(HackedFlagSink.INSTANCE, piece));
        assertFalse(HackedItem.isHacked(piece));
        assertFalse(HackedItem.flag(piece).isPresent());
    }

    @Test
    @DisplayName("A clean item is left alone")
    void cleanIgnored() {
        ItemStack plain = new ItemStack(Items.DIAMOND_SWORD);
        assertEquals(Optional.empty(), detect(HackedFlagSink.INSTANCE, plain));
        assertFalse(HackedItem.flag(plain).isPresent());
    }
}
