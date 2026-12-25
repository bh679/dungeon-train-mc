package games.brennan.dungeontrain.compat;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link BackpackContents#edit}: every filled slot is seen, and only a changed one is written. */
final class BackpackContentsEditTest {

    private static final int SLOTS = 108;

    /** Backpack slots that note which of them were written. */
    private static final class Slots extends ItemStackHandler {
        private final List<Integer> written = new ArrayList<>();

        private Slots() {
            super(SLOTS);
        }

        @Override
        protected void onContentsChanged(int slot) {
            written.add(slot);
        }
    }

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Slots with(ItemStack first, ItemStack last) {
        Slots slots = new Slots();
        slots.setStackInSlot(0, first);
        slots.setStackInSlot(SLOTS - 1, last);
        slots.written.clear();
        return slots;
    }

    private static boolean mark(ItemStack stack) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, t -> t.putBoolean("mark", true));
        return true;
    }

    private static boolean marked(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.contains("mark");
    }

    @Test
    @DisplayName("The first and the very last slot are both visited, empty ones are not")
    void visitsEverySlot() {
        List<ItemStack> seen = new ArrayList<>();
        Slots slots = with(new ItemStack(Items.IRON_SWORD), new ItemStack(Items.BREAD));
        assertFalse(BackpackContents.edit(slots, s -> {
            seen.add(s);
            return false;
        }));
        assertEquals(2, seen.size());
    }

    @Test
    @DisplayName("Only the changed slot is written, and the change survives a save and load")
    void writesOnlyWhatChanged() {
        ItemStack bread = new ItemStack(Items.BREAD, 5);
        Slots slots = with(new ItemStack(Items.IRON_SWORD), bread);
        assertTrue(BackpackContents.edit(slots, s -> s.is(Items.IRON_SWORD) && mark(s)));
        assertEquals(List.of(0), slots.written);
        assertSame(bread, slots.getStackInSlot(SLOTS - 1));

        var registries = VanillaRegistries.createLookup();
        ItemStackHandler loaded = new ItemStackHandler(SLOTS);
        loaded.deserializeNBT(registries, slots.serializeNBT(registries));
        assertTrue(marked(loaded.getStackInSlot(0)));
        assertTrue(ItemStack.matches(new ItemStack(Items.BREAD, 5), loaded.getStackInSlot(SLOTS - 1)));
    }

    @Test
    @DisplayName("A stack emptied in place leaves its slot empty")
    void emptiedStackIsGone() {
        Slots slots = with(new ItemStack(Items.IRON_SWORD), new ItemStack(Items.BREAD));
        assertTrue(BackpackContents.edit(slots, s -> {
            if (!s.is(Items.IRON_SWORD)) return false;
            s.setCount(0);
            return true;
        }));
        assertSame(ItemStack.EMPTY, slots.getStackInSlot(0));
        assertFalse(slots.getStackInSlot(SLOTS - 1).isEmpty());
    }
}
