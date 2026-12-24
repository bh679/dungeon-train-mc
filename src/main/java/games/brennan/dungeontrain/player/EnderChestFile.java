package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.enderchestpersistence.EnderChestStore;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/** Reads a player's stored Ender Chests, one per slot, without touching them. Works with no world open. */
public final class EnderChestFile {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** What a Sophisticated backpack's items are stored under, in the world and beside the chest. */
    private static final String BACKPACK_ID = "sophisticatedcore:storage_uuid";

    /** What the files hold, for {@link #shared}. */
    private static final CheckedNbtCache FILES = new CheckedNbtCache();

    private EnderChestFile() {}

    /**
     * What {@code file} (one of EnderChestPersistence's, which alone writes them) holds now, without reading it
     * again when it has not changed. An empty tag when there is no file. Shared: never edit it.
     */
    public static CompoundTag shared(Path file) throws IOException {
        return FILES.read(file);
    }

    static void clearCache() {
        FILES.clear();
    }

    /** The slot a live survival run on {@code difficulty} uses. */
    public static String liveSlot(Difficulty difficulty, boolean isolated) {
        String mode = GameType.SURVIVAL.getSerializedName();
        return isolated ? mode + DifficultyPartition.suffixFor(difficulty) : mode;
    }

    /** The slot a survival perks test run uses. */
    public static String testSlot() {
        return GameType.SURVIVAL.getSerializedName() + DifficultyPartition.suffixFor(PerksGate.TEST_PROFILE);
    }

    /** Every chest {@code uuid} has stored; empty when there are none, null when the file does not read. */
    public static CompoundTag read(UUID uuid) {
        if (!EnderChestLockBridge.isActive()) return new CompoundTag();
        Path file = EnderChestStore.file(uuid);
        try {
            return Files.isRegularFile(file) ? NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()) : new CompoundTag();
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't read the Ender Chest file {}: {}", file, e.toString());
            return null;
        }
    }

    /**
     * {@code slot}'s items, to be put in another chest. A Sophisticated backpack holds only the id its items
     * are stored under, so a copy with the same id would be the same backpack: copies lose it and are empty.
     */
    public static ListTag copyOf(CompoundTag root, String slot) {
        ListTag items = root.getList(slot, Tag.TAG_COMPOUND).copy();
        dropBackpackIds(items);
        return items;
    }

    /** The {@code size} slots {@code items} describes. */
    public static List<ItemStack> stacks(ListTag items, int size, HolderLookup.Provider registries) {
        return EnderChestCommit.parse(items, size, registries);
    }

    private static void dropBackpackIds(Tag tag) {
        if (tag instanceof CompoundTag compound) {
            compound.remove(BACKPACK_ID);
            for (String key : compound.getAllKeys()) dropBackpackIds(compound.get(key));
        } else if (tag instanceof ListTag list) {
            for (Tag child : list) dropBackpackIds(child);
        }
    }
}
