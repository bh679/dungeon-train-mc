package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Looks at a chest's file without touching it. The stores' own reads move a damaged file aside, which is for
 * whoever opens the chest to decide, not for someone only taking a copy.
 */
public final class StoredChestFile {

    private static final Logger LOGGER = LogUtils.getLogger();

    private StoredChestFile() {}

    /** {@link #read(Path)} through {@code cache}: the tag is shared, so never edit it. */
    @Nullable
    public static CompoundTag read(Path file, CheckedNbtCache cache) {
        try {
            return cache.read(file);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't read {} for a copy: {}", file, e.toString());
            return null;
        }
    }

    /** What {@code file} holds: empty when there is no file, null when it does not read. Any thread. */
    @Nullable
    public static CompoundTag read(Path file) {
        try {
            return Files.isRegularFile(file) ? NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()) : new CompoundTag();
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't read {} for a copy: {}", file, e.toString());
            return null;
        }
    }
}
