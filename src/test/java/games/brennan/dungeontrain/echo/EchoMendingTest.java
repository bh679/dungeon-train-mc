package games.brennan.dungeontrain.echo;

import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which echo a mob is, and which of its items lose Mending. */
final class EchoMendingTest {

    private static final UUID STEVE = UUID.fromString("00000000-0000-0000-0000-00000000beef");
    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = VanillaRegistries.createLookup();
    }

    private static ItemStack enchanted(ItemStack stack, Map<ResourceKey<Enchantment>, Integer> levels) {
        ItemEnchantments.Mutable m = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        levels.forEach((k, v) -> m.set(registries.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(k), v));
        stack.set(stack.is(Items.ENCHANTED_BOOK) ? DataComponents.STORED_ENCHANTMENTS : DataComponents.ENCHANTMENTS,
            m.toImmutable());
        return stack;
    }

    private static ItemStack mendingSword() {
        return enchanted(new ItemStack(Items.DIAMOND_SWORD), Map.of(Enchantments.MENDING, 1, Enchantments.SHARPNESS, 5));
    }

    private static Map<String, Integer> counted(ItemStack... stacks) {
        Map<String, Integer> out = new HashMap<>();
        for (ItemStack stack : stacks) EchoMending.count(stack, out);
        return out;
    }

    private static boolean hasMending(ItemStack stack) {
        return !counted(stack).isEmpty();
    }

    /** What the rule does to {@code stack} dropped by an echo that came back with {@code own}. */
    private static ItemStack stripped(Map<String, Integer> own, ItemStack stack) {
        return EchoMending.strip(stack, EchoMending.ownIn(own, stack));
    }

    @Test
    @DisplayName("the same life has the same key however its tags are ordered or loaded")
    void keyIsStable() throws IOException {
        ListTag lore = new ListTag();
        lore.add(StringTag.valueOf("one"));
        lore.add(StringTag.valueOf("two"));
        CompoundTag a = new CompoundTag();
        a.putInt("level", 30);
        a.putString("name", "Steve");
        a.put("lore", lore);
        CompoundTag b = new CompoundTag();
        b.put("lore", lore.copy());
        b.putString("name", "Steve");
        b.putInt("level", 30);
        String key = EchoMending.echoKey(STEVE, a);
        assertTrue(key.matches("[0-9a-f]{32}"));
        assertEquals(key, EchoMending.echoKey(STEVE, b));

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NbtIo.write(a, new DataOutputStream(bytes));
        assertEquals(key, EchoMending.echoKey(STEVE, NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())))));

        b.putInt("level", 31);
        assertNotEquals(key, EchoMending.echoKey(STEVE, b), "another life");
        assertNotEquals(key, EchoMending.echoKey(UUID.randomUUID(), a), "another player");
        assertNotEquals(EchoMending.friendKey(key, "Echo of Alex"), EchoMending.friendKey(key, "Echo of Sam"));
    }

    @Test
    @DisplayName("its own sword loses Mending and nothing else, worn or not")
    void ownItemLosesMending() {
        ItemStack worn = mendingSword();
        worn.setDamageValue(200);
        ItemStack out = stripped(counted(mendingSword()), worn);
        assertFalse(hasMending(out));
        assertEquals(1, out.get(DataComponents.ENCHANTMENTS).size(), "Sharpness stays");
        assertEquals(200, out.getDamageValue());
        assertTrue(hasMending(worn), "the stack given is not changed");
    }

    @Test
    @DisplayName("an item it picked up keeps Mending")
    void pickedUpItemIsLeftAlone() {
        ItemStack found = enchanted(new ItemStack(Items.BOW), Map.of(Enchantments.MENDING, 1));
        Map<String, Integer> own = counted(mendingSword());
        assertTrue(EchoMending.ownIn(own, found).isEmpty());
        assertTrue(hasMending(stripped(own, found)));
    }

    @Test
    @DisplayName("only as many as it came with: a picked-up twin keeps Mending")
    void countsLimitTheStrip() {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(mendingSword(), mendingSword())));
        ItemStack out = stripped(counted(mendingSword()), box);
        assertEquals(1, counted(out).values().stream().mapToInt(Integer::intValue).sum());
    }

    @Test
    @DisplayName("Mending inside shulkers and bundles goes, the rest of the contents stays")
    void nestedItems() {
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(mendingSword())));
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(bundle, new ItemStack(Items.DIRT, 7))));
        ItemStack out = stripped(counted(box), box);
        assertFalse(hasMending(out));
        List<ItemStack> left = out.get(DataComponents.CONTAINER).nonEmptyStream().toList();
        assertEquals(2, left.size());
        assertEquals(7, left.get(1).getCount());
    }

    @Test
    @DisplayName("a Mending book becomes a plain book; a mixed one keeps its other enchantments")
    void books() {
        ItemStack only = enchanted(new ItemStack(Items.ENCHANTED_BOOK), Map.of(Enchantments.MENDING, 1));
        assertTrue(stripped(counted(only), only).is(Items.BOOK));
        ItemStack mixed = enchanted(new ItemStack(Items.ENCHANTED_BOOK), Map.of(Enchantments.MENDING, 1, Enchantments.UNBREAKING, 3));
        ItemStack out = stripped(counted(mixed), mixed);
        assertTrue(out.is(Items.ENCHANTED_BOOK));
        assertFalse(hasMending(out));
        assertEquals(1, out.get(DataComponents.STORED_ENCHANTMENTS).size());
    }
}
