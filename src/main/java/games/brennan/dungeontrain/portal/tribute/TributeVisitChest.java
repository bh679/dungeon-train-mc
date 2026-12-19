package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.chest.ChestWrites;
import games.brennan.enderchestpersistence.EnderChestStore;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The Ender Chest as a visit's crash recovery needs it: EnderChestPersistence's file read as it stands, the
 * live chest written to it now, and items added to a chest's tag.
 */
final class TributeVisitChest {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** A chest after {@link #add}: its tag, and what did not fit. */
    record Filled(ListTag chest, List<ItemStack> overflow) {}

    private TributeVisitChest() {}

    /** The whole file of {@code player}, every slot; an empty tag when there is none, empty when it does not read. */
    static Optional<CompoundTag> file(UUID player) {
        try {
            Path file = EnderChestStore.file(player);
            if (!Files.isRegularFile(file)) return Optional.of(new CompoundTag());
            return Optional.of(NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()));
        } catch (IOException | RuntimeException | LinkageError e) {
            LOGGER.warn("[DungeonTrain] tribute visit: could not read the Ender Chest file: {}", e.toString());
            return Optional.empty();
        }
    }

    static ListTag slotOf(CompoundTag file, String slot) {
        return file.getList(slot, Tag.TAG_COMPOUND);
    }

    static ListTag live(ServerPlayer player) {
        return player.getEnderChestInventory().createTag(player.registryAccess());
    }

    /** The live chest, on disk now (a no-op when it already is). */
    static void checkpoint(ServerPlayer player) {
        try {
            ChestWrites.checkpoint(player);
        } catch (RuntimeException | LinkageError e) {
            // The next player save writes it; until then the record's chestBefore still matches the file.
            LOGGER.warn("[DungeonTrain] tribute visit: Ender Chest checkpoint failed: {}", e.toString());
        }
    }

    /** The stacks {@code chest} holds. */
    static List<ItemStack> stacks(ListTag chest, HolderLookup.Provider registries) {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < chest.size(); i++) {
            ItemStack.parse(registries, chest.getCompound(i)).filter(s -> !s.isEmpty()).ifPresent(out::add);
        }
        return out;
    }

    /** {@code chest} of {@code size} slots with {@code stacks} put into it, stacking first. Pure. */
    static Filled add(ListTag chest, int size, List<ItemStack> stacks, HolderLookup.Provider registries) {
        SimpleContainer box = new SimpleContainer(size);
        for (int i = 0; i < chest.size(); i++) {
            CompoundTag entry = chest.getCompound(i);
            int slot = entry.getByte("Slot") & 255;
            if (slot < size) box.setItem(slot, ItemStack.parse(registries, entry).orElse(ItemStack.EMPTY));
        }
        List<ItemStack> overflow = new ArrayList<>();
        for (ItemStack stack : stacks) {
            ItemStack rest = box.addItem(stack.copy());
            if (!rest.isEmpty()) overflow.add(rest);
        }
        return new Filled(tagOf(box, registries), List.copyOf(overflow));
    }

    /** The shape {@code PlayerEnderChestContainer.createTag} writes, so it compares equal to the file. */
    private static ListTag tagOf(Container box, HolderLookup.Provider registries) {
        ListTag out = new ListTag();
        for (int slot = 0; slot < box.getContainerSize(); slot++) {
            ItemStack stack = box.getItem(slot);
            if (stack.isEmpty()) continue;
            CompoundTag entry = new CompoundTag();
            entry.putByte("Slot", (byte) slot);
            out.add(stack.save(registries, entry));
        }
        return out;
    }
}
