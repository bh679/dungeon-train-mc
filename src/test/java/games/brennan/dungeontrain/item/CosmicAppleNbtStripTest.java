package games.brennan.dungeontrain.item;

import games.brennan.dungeonperks.perks.item.CosmicAppleItem;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Taking Cosmic Apples out of a drifting carriage's saved NBT. A vanilla apple stands in for them. */
class CosmicAppleNbtStripTest {

    private static final Predicate<String> APPLE = "minecraft:apple"::equals;
    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    @Test
    void noApplesReturnsTheSameTag() {
        CompoundTag chest = chest(slot(0, new ItemStack(Items.BREAD, 3)));
        assertSame(chest, CosmicAppleNbtStrip.without(chest, APPLE));
    }

    @Test
    void chestSlotIsRemovedAndOthersKept() {
        CompoundTag chest = chest(slot(0, new ItemStack(Items.DIRT, 7)), slot(4, new ItemStack(Items.APPLE, 2)));
        CompoundTag before = chest.copy();
        CompoundTag out = CosmicAppleNbtStrip.without(chest, APPLE);
        assertNotSame(chest, out);
        assertEquals(before, chest, "input is never mutated");
        ListTag items = out.getList("Items", Tag.TAG_COMPOUND);
        assertEquals(1, items.size());
        assertEquals("minecraft:dirt", items.getCompound(0).getString("id"));
    }

    @Test
    void shulkerInsideAChestLoadsWithoutItsApples() {
        ItemStack box = new ItemStack(Items.SHULKER_BOX);
        box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(
            List.of(new ItemStack(Items.DIRT, 5), new ItemStack(Items.APPLE, 3), new ItemStack(Items.STONE))));
        CompoundTag out = CosmicAppleNbtStrip.without(chest(slot(2, box)), APPLE);
        ItemStack back = ItemStack.parseOptional(registries, out.getList("Items", Tag.TAG_COMPOUND).getCompound(0));
        assertTrue(back.is(Items.SHULKER_BOX), "the shulker itself survives");
        List<ItemStack> left = back.get(DataComponents.CONTAINER).nonEmptyStream().toList();
        assertEquals(2, left.size());
        assertTrue(left.stream().noneMatch(s -> s.is(Items.APPLE)));
    }

    @Test
    void bundleLoadsWithoutItsApples() {
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS,
            new BundleContents(List.of(new ItemStack(Items.APPLE), new ItemStack(Items.FEATHER, 4))));
        CompoundTag out = CosmicAppleNbtStrip.without(chest(slot(0, bundle)), APPLE);
        ItemStack back = ItemStack.parseOptional(registries, out.getList("Items", Tag.TAG_COMPOUND).getCompound(0));
        assertTrue(back.is(Items.BUNDLE));
        List<ItemStack> left = back.get(DataComponents.BUNDLE_CONTENTS).itemCopyStream().toList();
        assertEquals(1, left.size());
        assertTrue(left.get(0).is(Items.FEATHER));
    }

    @Test
    void potAndItemFrameLoseTheirApple() {
        CompoundTag pot = new CompoundTag();
        pot.putString("id", "minecraft:decorated_pot");
        pot.put("item", save(new ItemStack(Items.APPLE)));
        CompoundTag out = CosmicAppleNbtStrip.without(pot, APPLE);
        assertFalse(out.contains("item"));
        assertEquals("minecraft:decorated_pot", out.getString("id"));

        CompoundTag frame = new CompoundTag();
        frame.putString("id", "minecraft:item_frame");
        frame.put("Item", save(new ItemStack(Items.APPLE)));
        assertFalse(CosmicAppleNbtStrip.without(frame, APPLE).contains("Item"));
    }

    @Test
    void armourStandHandsKeepTheirPositions() {
        ListTag hands = new ListTag();
        hands.add(save(new ItemStack(Items.APPLE)));
        hands.add(save(new ItemStack(Items.SHIELD)));
        CompoundTag stand = new CompoundTag();
        stand.putString("id", "minecraft:armor_stand");
        stand.put("HandItems", hands);
        ListTag out = CosmicAppleNbtStrip.without(stand, APPLE).getList("HandItems", Tag.TAG_COMPOUND);
        assertEquals(2, out.size());
        assertTrue(out.getCompound(0).isEmpty(), "main hand is empty, not removed");
        assertEquals("minecraft:shield", out.getCompound(1).getString("id"));
    }

    @Test
    void deltaCellsAndEntitiesAreBothWalked() {
        CompoundTag cell = new CompoundTag();
        cell.put("b", chest(slot(0, new ItemStack(Items.APPLE))));
        ListTag set = new ListTag();
        set.add(cell);
        CompoundTag frameNbt = new CompoundTag();
        frameNbt.put("Item", save(new ItemStack(Items.APPLE)));
        CompoundTag ent = new CompoundTag();
        ent.put("n", frameNbt);
        ListTag ents = new ListTag();
        ents.add(ent);
        CompoundTag delta = new CompoundTag();
        delta.put("set", set);
        delta.put("ents", ents);

        CompoundTag out = CosmicAppleNbtStrip.without(delta, APPLE);
        assertTrue(out.getList("set", Tag.TAG_COMPOUND).getCompound(0).getCompound("b")
            .getList("Items", Tag.TAG_COMPOUND).isEmpty());
        assertFalse(out.getList("ents", Tag.TAG_COMPOUND).getCompound(0).getCompound("n").contains("Item"));
    }

    /**
     * Every item Dungeon Perks' PerkItems registers is a Cosmic Apple tier, and each is one the id match knows, so a
     * new tier can't slip past the strip. (PerkItems registers nothing else; if it ever does, check the item's type.)
     */
    @Test
    void everyRegisteredAppleTierIsInTheIdSet() throws IllegalAccessException {
        Set<String> registered = new HashSet<>();
        for (java.lang.reflect.Field f : games.brennan.dungeonperks.perks.registry.PerkItems.class.getFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())
                && f.get(null) instanceof net.neoforged.neoforge.registries.DeferredHolder<?, ?> holder) {
                registered.add(holder.getId().toString());
            }
        }
        assertFalse(registered.isEmpty(), "found no PerkItems registrations");
        assertEquals(registered, CosmicAppleNbtStrip.APPLE_IDS);
    }

    /** The real id match needs no registry: the release's fingerprint tool runs it without starting Minecraft. */
    @Test
    void realAppleIdsAreStrippedByIdAlone() {
        CompoundTag apple = new CompoundTag();
        apple.putString("id", "dungeontrain:violet_core");
        apple.putInt("count", 1);
        apple.putByte("Slot", (byte) 3);
        CompoundTag pot = new CompoundTag();
        pot.putString("id", "minecraft:decorated_pot");
        CompoundTag chest = chest(apple, pot);
        CompoundTag out = CosmicAppleNbtStrip.withoutApples(chest);
        ListTag items = out.getList("Items", Tag.TAG_COMPOUND);
        assertEquals(1, items.size());
        assertEquals("minecraft:decorated_pot", items.getCompound(0).getString("id"));
        CompoundTag plain = chest(pot.copy());
        assertSame(plain, CosmicAppleNbtStrip.withoutApples(plain));
    }

    private static CompoundTag save(ItemStack stack) {
        return (CompoundTag) stack.save(registries);
    }

    private static CompoundTag slot(int slot, ItemStack stack) {
        CompoundTag tag = save(stack);
        tag.putByte("Slot", (byte) slot);
        return tag;
    }

    private static CompoundTag chest(CompoundTag... slots) {
        ListTag items = new ListTag();
        for (CompoundTag s : slots) items.add(s);
        CompoundTag chest = new CompoundTag();
        chest.putString("id", "minecraft:chest");
        chest.put("Items", items);
        return chest;
    }
}
