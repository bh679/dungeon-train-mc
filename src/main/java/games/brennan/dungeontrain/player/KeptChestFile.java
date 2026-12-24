package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads a kept chest's file for whoever opens or writes the chest. A file that is damaged is moved aside and
 * the chest starts empty; a file that could not be read at all (locked by another program, no permission) is
 * left where it is and the answer is "not now", so nothing is shown empty and nothing is written over it.
 */
public final class KeptChestFile {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** How many damaged copies are kept beside a file before a new one is refused. */
    static final int MAX_COPIES = 50;

    private KeptChestFile() {}

    /**
     * What {@code path} holds, shared (never edit it): empty when there is no file, or when it was damaged and
     * is now set aside. Null when it can't be read right now; the file is untouched and must not be written.
     */
    @Nullable
    public static CompoundTag read(Path path, CheckedNbtCache cache, String label) {
        try {
            return cache.read(path);
        } catch (CheckedNbtCache.DamagedNbtException e) {
            LOGGER.warn("[DungeonTrain] {} {} is damaged, moving it aside: {}", label, path, e.toString());
            return moveAside(path, label) ? new CompoundTag() : null;
        } catch (IOException | RuntimeException e) {
            LOGGER.error("[DungeonTrain] {} {} could not be read, leaving it alone: {}", label, path, e.toString());
            return null;
        }
    }

    /** False when the file is still in place: it must not be written over. */
    private static boolean moveAside(Path path, String label) {
        try {
            Path aside = freeCopyName(path);
            if (aside == null) {
                LOGGER.error("[DungeonTrain] {} {} has too many damaged copies beside it, leaving it alone", label, path);
                return false;
            }
            // No REPLACE_EXISTING: an earlier copy may be the only one holding the player's items.
            Files.move(path, aside);
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.error("[DungeonTrain] could not move {} {} aside: {}", label, path, e.toString());
            return false;
        }
    }

    /** {@code <name>.corrupt}, or the first of {@code .corrupt-2}, {@code .corrupt-3}… not taken; null past {@link #MAX_COPIES}. */
    @Nullable
    static Path freeCopyName(Path path) {
        for (int n = 1; n <= MAX_COPIES; n++) {
            Path aside = path.resolveSibling(path.getFileName() + (n == 1 ? ".corrupt" : ".corrupt-" + n));
            if (Files.notExists(aside)) return aside;
        }
        return null;
    }
}
