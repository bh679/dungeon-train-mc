package games.brennan.dungeontrain.client.loadingnews;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.client.version.compare.FullSemver;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.Executor;

/**
 * Which Dungeon Train version this computer last ran, and the one before it, so the loading screen
 * can show what changed in between ({@link LoadingChangelog}). One small JSON file under the
 * player-data root:
 *
 * <pre>{ "current": "0.2676.0", "previous": "0.2665.0", "seen": 3 }</pre>
 *
 * <p>{@code seen} is how many of those changes have already been on a loading screen, so the next
 * one starts with the first unseen change. A new version moves {@code current} to {@code previous} and
 * starts {@code seen} again from 0.</p>
 *
 * <p>Never throws: an unreadable file reads as a first run and a failed write is logged, keeping the
 * values in memory for the rest of the session.</p>
 */
public final class PlayedVersions {

    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String FILE_NAME = "played-versions.json";

    private final Path file;
    /** Where {@link #markSeen} saves, so a loading screen never waits for the disk. */
    private final Executor saver;
    private volatile State state;

    /** What the file holds. {@code previous} is empty on the first version this computer ran. */
    public record State(Optional<FullSemver> current, Optional<FullSemver> previous, int seen) {
        public State {
            seen = Math.max(0, seen);
        }

        /** The state once {@code installed} is running: unchanged when it is already current. */
        public State onLaunch(FullSemver installed) {
            if (current.isPresent() && current.get().equals(installed)) return this;
            return new State(Optional.of(installed), current, 0);
        }

        public State withSeen(int value) {
            return new State(current, previous, value);
        }
    }

    public PlayedVersions(Path file) {
        this(file, Runnable::run);
    }

    public PlayedVersions(Path file, Executor saver) {
        this.file = file;
        this.saver = saver;
    }

    /** Records that {@code installed} is running now, and returns the state that leaves. */
    public State launch(FullSemver installed) {
        State next = loaded().onLaunch(installed);
        if (!next.equals(state)) {
            state = next;
            save();
        }
        return next;
    }

    public State state() {
        return loaded();
    }

    /** Saves how many changes have been shown; only ever moves forward. */
    public void markSeen(int seen) {
        State now = loaded();
        if (seen <= now.seen()) return;
        state = now.withSeen(seen);
        saver.execute(this::save);
    }

    /** Writes the newest state, whichever change asked, so saves that overtake each other still end on it. */
    private synchronized void save() {
        write(state);
    }

    private State loaded() {
        if (state == null) state = read();
        return state;
    }

    private State read() {
        State empty = new State(Optional.empty(), Optional.empty(), 0);
        if (!Files.isRegularFile(file)) return empty;
        try {
            JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!root.isJsonObject()) return empty;
            JsonObject o = root.getAsJsonObject();
            return new State(version(o, "current"), version(o, "previous"),
                    o.has("seen") && o.get("seen").isJsonPrimitive() ? o.get("seen").getAsInt() : 0);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't read {}; treating this as the first version played: {}",
                    file, e.toString());
            return empty;
        }
    }

    private static Optional<FullSemver> version(JsonObject o, String key) {
        if (!o.has(key) || !o.get(key).isJsonPrimitive()) return Optional.empty();
        return FullSemver.parse(o.get(key).getAsString());
    }

    private void write(State toWrite) {
        JsonObject o = new JsonObject();
        toWrite.current().ifPresent(v -> o.addProperty("current", v.toString()));
        toWrite.previous().ifPresent(v -> o.addProperty("previous", v.toString()));
        o.addProperty("seen", toWrite.seen());
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, new Gson().toJson(o), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't save {}; the loading changelog may repeat next launch: {}",
                    file, e.toString());
        }
    }
}
