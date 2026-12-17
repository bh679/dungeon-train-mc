package games.brennan.dungeontrain.player;

import net.minecraft.SharedConstants;
import games.brennan.enderchestpersistence.BackpackContents;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What an Ender Chest's file holds while the inventory is still on its way to disk. */
final class EnderChestCommitTest {

    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    private static ItemStack sword() {
        return new ItemStack(Items.NETHERITE_SWORD);
    }

    private static void assertStacks(List<ItemStack> expected, List<ItemStack> actual) {
        assertTrue(ItemStack.listMatches(expected, actual), expected + " != " + actual);
    }

    @Test
    @DisplayName("something just put in waits; something taken out is gone")
    void keepsOnlyWhatBothHold() {
        assertStacks(List.of(ItemStack.EMPTY, ItemStack.EMPTY),
            EnderChestCommit.kept(List.of(ItemStack.EMPTY, ItemStack.EMPTY), List.of(sword(), ItemStack.EMPTY)));
        assertStacks(List.of(ItemStack.EMPTY), EnderChestCommit.kept(List.of(sword()), List.of(ItemStack.EMPTY)));
    }

    @Test
    @DisplayName("of a stack that grew, only what was there before; of one that shrank, what is left")
    void partialStacks() {
        ItemStack ten = new ItemStack(Items.DIAMOND, 10), four = new ItemStack(Items.DIAMOND, 4);
        assertStacks(List.of(four), EnderChestCommit.kept(List.of(four), List.of(ten)));
        assertStacks(List.of(four), EnderChestCommit.kept(List.of(ten), List.of(four)));
    }

    @Test
    @DisplayName("sorting the chest keeps everything, where it is now")
    void movedSlots() {
        ItemStack diamonds = new ItemStack(Items.DIAMOND, 10);
        List<ItemStack> sorted = List.of(new ItemStack(Items.DIAMOND, 10), sword(), ItemStack.EMPTY);
        assertStacks(sorted, EnderChestCommit.kept(List.of(ItemStack.EMPTY, diamonds, sword()), sorted));
    }

    @Test
    @DisplayName("a stack split in two is not counted twice")
    void splitStacks() {
        List<ItemStack> kept = EnderChestCommit.kept(List.of(new ItemStack(Items.DIAMOND, 10), ItemStack.EMPTY),
            List.of(new ItemStack(Items.DIAMOND, 8), new ItemStack(Items.DIAMOND, 8)));
        assertEquals(10, EnderChestCommit.count(kept));
    }

    @Test
    @DisplayName("working out what is kept changes neither list")
    void leavesInputsAlone() {
        ItemStack stored = new ItemStack(Items.DIAMOND, 4), live = new ItemStack(Items.DIAMOND, 10);
        EnderChestCommit.kept(List.of(stored), List.of(live));
        assertEquals(4, stored.getCount());
        assertEquals(10, live.getCount());
    }

    @Test
    @DisplayName("the chest holds the given contents for the write, then the very same stacks again")
    void putsTheSameStacksBack() {
        SimpleContainer chest = new SimpleContainer(54);
        ItemStack mine = sword(), far = new ItemStack(Items.DIAMOND, 3);
        chest.setItem(0, mine);
        chest.setItem(53, far);
        List<ItemStack> during = new ArrayList<>();
        List<ItemStack> none = new ArrayList<>();
        for (int i = 0; i < 54; i++) none.add(ItemStack.EMPTY);
        EnderChestCommit.writeAs(chest, none, () -> during.add(chest.getItem(0)));
        assertTrue(during.get(0).isEmpty());
        assertSame(mine, chest.getItem(0));
        assertSame(far, chest.getItem(53));
    }

    @Test
    @DisplayName("a write that fails still leaves the player their chest")
    void putsBackAfterAFailure() {
        SimpleContainer chest = new SimpleContainer(1);
        ItemStack mine = sword();
        chest.setItem(0, mine);
        assertThrows(IllegalStateException.class, () -> EnderChestCommit.writeAs(chest, List.of(ItemStack.EMPTY), () -> {
            assertTrue(chest.getItem(0).isEmpty());
            throw new IllegalStateException();
        }));
        assertSame(mine, chest.getItem(0));
    }

    @Test
    @DisplayName("the file reads back into slots, past the first 27 too")
    void parses() {
        ListTag items = new ListTag();
        CompoundTag entry = new CompoundTag();
        entry.putByte("Slot", (byte) 40);
        items.add(sword().save(registries, entry));
        List<ItemStack> chest = EnderChestCommit.parse(items, 54, registries);
        assertEquals(54, chest.size());
        assertTrue(chest.get(40).is(Items.NETHERITE_SWORD));
        assertEquals(1, EnderChestCommit.count(chest));
        assertEquals(0, EnderChestCommit.count(EnderChestCommit.parse(items, 27, registries)));
    }

    // The mod isn't here to register its component, so a nested id in custom data stands for a backpack.
    private static ItemStack backpack(UUID id) {
        CompoundTag tag = new CompoundTag();
        tag.put("sophisticatedcore:storage_uuid", NbtUtils.createUUID(id));
        ItemStack stack = new ItemStack(Items.LEATHER);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }

    private static CompoundTag holding(String what) {
        CompoundTag tag = new CompoundTag();
        tag.putString("inside", what);
        return tag;
    }

    private static BackpackContents.Storage world(Map<UUID, CompoundTag> contents) {
        return new BackpackContents.Storage() {
            @Override
            public CompoundTag get(UUID id) {
                return contents.get(id);
            }

            @Override
            public void put(UUID id, CompoundTag tag) {
                throw new AssertionError("only looks");
            }
        };
    }

    /** A chest file with {@code live} in one slot list, and what the backpacks held when it was written. */
    private static CompoundTag fileOf(List<ItemStack> live, Map<UUID, CompoundTag> contents) {
        ListTag items = new ListTag();
        for (int i = 0; i < live.size(); i++) {
            CompoundTag entry = new CompoundTag();
            entry.putByte("Slot", (byte) i);
            items.add(live.get(i).save(registries, entry));
        }
        CompoundTag root = new CompoundTag();
        root.put("survival", items);
        BackpackContents.capture(root, items, world(contents));
        return root;
    }

    @Test
    @DisplayName("a backpack whose contents changed waits; the one beside it, and everything else, does not")
    void changedBackpackWaits() {
        UUID a = new UUID(1, 2), b = new UUID(3, 4);
        List<ItemStack> live = List.of(backpack(a), backpack(b), sword());
        CompoundTag root = fileOf(live, Map.of(a, holding("dirt"), b, holding("dirt")));
        CompoundTag before = root.copy();
        assertStacks(List.of(ItemStack.EMPTY, backpack(b), sword()), EnderChestCommit.steady(root, "survival", live,
            registries, world(Map.of(a, holding("sword"), b, holding("dirt")))));
        assertEquals(before, root);
    }

    @Test
    @DisplayName("backpacks nobody touched count as no change")
    void untouchedBackpacks() {
        UUID a = new UUID(1, 2);
        List<ItemStack> live = List.of(backpack(a), sword());
        Map<UUID, CompoundTag> contents = Map.of(a, holding("dirt"));
        assertStacks(live, EnderChestCommit.steady(fileOf(live, contents), "survival", live, registries, world(contents)));
    }

    @Test
    @DisplayName("what another chest holds is not also this one's; the rest is")
    void ownItemsOnly() {
        CompoundTag root = fileOf(List.of(sword(), new ItemStack(Items.DIAMOND, 4)), Map.of());
        assertStacks(List.of(ItemStack.EMPTY, new ItemStack(Items.DIAMOND, 6), new ItemStack(Items.DIRT, 2)),
            EnderChestCommit.own(root, List.of(sword(), new ItemStack(Items.DIAMOND, 10), new ItemStack(Items.DIRT, 2)),
                registries));
        assertStacks(List.of(sword()), EnderChestCommit.own(new CompoundTag(), List.of(sword()), registries));
    }
}
