package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * What each of a player's Ender Chests held when perks first came on, kept until they have been to their
 * tribute room with it ({@link LoseAllOnDeath}). One file beside EnderChestPersistence's own, so it goes
 * wherever the chest goes: every install on the computer shares that folder.
 *
 * <p>A slot with no entry was never looked at, and a file that can't be read has none: both mean the whole
 * chest is kept, since a chest wrongly kept is a small thing and one wrongly wiped is not.</p>
 */
public final class EnderChestOlderItems {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String SUFFIX = ".dtolder";
    private static final String RELEASED = "released";
    private static final String ITEMS = "items";
    /** Root flag, not a slot (no slot key holds a colon): they played Dungeon Train before perks. */
    static final String PLAYED_BEFORE = "dt:played_before";

    /** What the files hold: a login asks several times over. */
    private static final CheckedNbtCache FILES = new CheckedNbtCache();

    private EnderChestOlderItems() {}

    /**
     * @param released they have been to their tribute room: nothing is kept any more
     * @param items    what was there before, less what has been wiped since
     */
    public record Entry(boolean released, List<ItemStack> items) {
        public static final Entry RELEASED = new Entry(true, List.of());
    }

    static Path beside(Path chestFile) {
        return chestFile.resolveSibling(chestFile.getFileName() + SUFFIX);
    }

    /** The entry for {@code slot}; empty when there is none, or the file can't be read. */
    public static Optional<Entry> read(Path chestFile, String slot, HolderLookup.Provider registries) {
        CompoundTag root = load(chestFile);
        if (!root.contains(slot, Tag.TAG_COMPOUND)) return Optional.empty();
        CompoundTag entry = root.getCompound(slot);
        List<ItemStack> items = new ArrayList<>();
        ListTag list = entry.getList(ITEMS, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            // One of a mod since removed is gone from the chest too.
            ItemStack.parse(registries, list.getCompound(i)).ifPresent(items::add);
        }
        return Optional.of(new Entry(entry.getBoolean(RELEASED), List.copyOf(items)));
    }

    /** False when it could not be written. */
    public static boolean write(Path chestFile, String slot, Entry entry, HolderLookup.Provider registries) {
        Path file = beside(chestFile);
        try {
            ListTag items = new ListTag();
            for (ItemStack stack : entry.items()) if (!stack.isEmpty()) items.add(stack.save(registries));
            CompoundTag tag = new CompoundTag();
            tag.putBoolean(RELEASED, entry.released());
            tag.put(ITEMS, items);
            CompoundTag root = load(chestFile).copy();
            root.put(slot, tag);
            save(file, root);
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't write {}: {}", file.getFileName(), e.toString());
            return false;
        }
    }

    /** Drop {@code slot}'s entry alone, so what that chest holds next counts as older. False when it could not be written. */
    public static boolean forget(Path chestFile, String slot) {
        CompoundTag root = load(chestFile);
        if (!root.contains(slot)) return true;
        CompoundTag without = root.copy();
        without.remove(slot);
        try {
            save(beside(chestFile), without);
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't write {}: {}", beside(chestFile).getFileName(), e.toString());
            return false;
        }
    }

    /** Whether they played before perks; empty when that was never decided ({@code LoseAllOnDeath#noteOlderItems}). */
    public static Optional<Boolean> playedBefore(Path chestFile) {
        CompoundTag root = load(chestFile);
        return root.contains(PLAYED_BEFORE, Tag.TAG_BYTE) ? Optional.of(root.getBoolean(PLAYED_BEFORE)) : Optional.empty();
    }

    /** Whether any chest has an entry yet. */
    public static boolean hasAnyEntry(Path chestFile) {
        return load(chestFile).getAllKeys().stream().anyMatch(key -> !PLAYED_BEFORE.equals(key));
    }

    /** False when it could not be written. */
    public static boolean markPlayedBefore(Path chestFile, boolean playedBefore) {
        Path file = beside(chestFile);
        try {
            CompoundTag root = load(chestFile).copy();
            root.putBoolean(PLAYED_BEFORE, playedBefore);
            save(file, root);
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't write {}: {}", file.getFileName(), e.toString());
            return false;
        }
    }

    /** The chest file was deleted on purpose: start over. */
    public static void delete(Path chestFile) throws IOException {
        Files.deleteIfExists(beside(chestFile));
    }

    /** Written aside and moved in, so a crash can't leave half a file. */
    static void writeWhole(Path file, CompoundTag root) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        NbtIo.writeCompressed(root, tmp);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Forget what the files hold: the server stopped. */
    static void clearCache() {
        FILES.clear();
    }

    private static void save(Path file, CompoundTag root) throws IOException {
        FILES.write(file, root, StandardCopyOption.REPLACE_EXISTING);
    }

    /** The whole file: shared, so never edit it. */
    private static CompoundTag load(Path chestFile) {
        Path file = beside(chestFile);
        try {
            return FILES.read(file);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] {} doesn't read ({}); every chest counts as older", file.getFileName(), e.toString());
            return new CompoundTag();
        }
    }
}
