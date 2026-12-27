package games.brennan.dungeontrain.client.perf.help;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Keeps a {@link PerfHelpWatch} between game starts, in {@code config/dungeontrain/performance_watch.json}. Written
 * off the render thread, so watching for lag causes none. It belongs to one account: another player on this computer
 * does not take over the first one's. Losing the file only loses a follow-up, so there is no backup copy.
 */
final class PerfHelpStore {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FILE = "performance_watch.json";
    private static final String PLAYER = "player";

    /** The newest text not written yet: a slow disk skips to it instead of queueing every one. */
    private static final AtomicReference<String> TO_WRITE = new AtomicReference<>();

    private PerfHelpStore() {}

    private static Path path() {
        return FMLPaths.CONFIGDIR.get().resolve("dungeontrain").resolve(FILE);
    }

    /** What was saved for {@code player}, or null for nothing usable. */
    @Nullable
    static JsonObject read(UUID player) {
        try {
            if (!Files.exists(path())) return null;
            JsonObject o = JsonParser.parseString(Files.readString(path(), StandardCharsets.UTF_8)).getAsJsonObject();
            return o.has(PLAYER) && player.toString().equals(o.get(PLAYER).getAsString()) ? o : null;
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] {} unreadable, starting afresh: {}", FILE, e.toString());
            return null;
        }
    }

    static void save(UUID player, JsonObject watch) {
        watch.addProperty(PLAYER, player.toString());
        if (TO_WRITE.getAndSet(watch.toString()) == null) Util.ioPool().execute(PerfHelpStore::write);
    }

    private static synchronized void write() {
        String text = TO_WRITE.getAndSet(null);
        if (text == null) return;
        try {
            Path file = path();
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(FILE + ".tmp");
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            LOGGER.warn("[DungeonTrain] could not save {}: {}", FILE, e.toString());
        }
    }
}
