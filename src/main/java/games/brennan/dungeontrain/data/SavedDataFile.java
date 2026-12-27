package games.brennan.dungeontrain.data;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * One SavedData file of a save folder, {@code data/<name>.dat}, read straight from disk without
 * opening the world. Its {@code data} compound is what the SavedData's {@code load} receives.
 *
 * <p>Tells apart a file that isn't there (an old save, or a world that never saved it) from one that
 * is there but can't be read: callers that judge a run from the file must not read the second as clean.</p>
 */
public final class SavedDataFile {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String DATA_DIR = "data";
    static final String TAG_SAVED_DATA = "data";

    public enum State { MISSING, UNREADABLE, READ }

    /** What came of the read; {@code data} is empty unless {@code state} is {@link State#READ}. */
    public record Result(State state, CompoundTag data) {
        public boolean unreadable() {
            return state == State.UNREADABLE;
        }
    }

    private SavedDataFile() {}

    public static Result read(Path levelDir, String name) {
        Path file = levelDir.resolve(DATA_DIR).resolve(name + ".dat");
        if (!Files.exists(file)) return new Result(State.MISSING, new CompoundTag());
        try {
            CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
            if (root != null && root.contains(TAG_SAVED_DATA, Tag.TAG_COMPOUND)) {
                return new Result(State.READ, root.getCompound(TAG_SAVED_DATA));
            }
            LOGGER.warn("[DungeonTrain] {} has no '{}' compound", file, TAG_SAVED_DATA);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't read {}: {}", file, e.toString());
        }
        return new Result(State.UNREADABLE, new CompoundTag());
    }
}
