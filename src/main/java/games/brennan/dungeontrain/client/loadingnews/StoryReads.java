package games.brennan.dungeontrain.client.loadingnews;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executor;

/**
 * How many times each loading story has been shown on this computer, so the least-shown come up
 * first and the changelog can turn itself on once every story has been shown twice
 * ({@code LoadingChangelogMode.DEFAULT}). One small JSON file under the player-data root:
 *
 * <pre>{ "shown": { "1": 2, "2": 1 }, "allTwice": false, "credited": false }</pre>
 *
 * <p>{@code allTwice} never goes back to false, so a story added later doesn't turn the changelog
 * off again. {@code credited} marks that a regular player's older stories have been counted as read
 * ({@link RegularPlayer}), which happens once. Never throws: an unreadable file reads as nothing shown, and a failed write is logged.</p>
 */
public final class StoryReads {

    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String FILE_NAME = "story-reads.json";
    /** Times every story must have been shown. */
    static final int READS_NEEDED = 2;

    private final Path file;
    private final Executor saver;
    private volatile State state;

    /**
     * What the file holds: times shown by story number, whether every story has reached
     * {@link #READS_NEEDED}, and whether a regular's older stories have been credited.
     */
    public record State(Map<Integer, Integer> shown, boolean allTwice, boolean credited) {
        static final State EMPTY = new State(Map.of(), false, false);

        public State {
            shown = Map.copyOf(shown);
        }

        public int count(int story) {
            return shown.getOrDefault(story, 0);
        }

        /** The stories among {@code choices} that have been shown the fewest times. */
        public List<Integer> leastShown(List<Integer> choices) {
            int fewest = choices.stream().mapToInt(this::count).min().orElse(0);
            return choices.stream().filter(s -> count(s) == fewest).toList();
        }

        /** The state after {@code story} is shown, where {@code choices} are the stories that can come up. */
        public State withShown(int story, List<Integer> choices) {
            Map<Integer, Integer> next = new TreeMap<>(shown);
            next.merge(story, 1, Integer::sum);
            return new State(next, allTwice || allRead(next, choices), credited);
        }

        /** The state with each of {@code older} counted as read, where {@code choices} are the stories that can come up. */
        State withCredit(List<Integer> older, List<Integer> choices) {
            Map<Integer, Integer> next = new TreeMap<>(shown);
            older.forEach(story -> next.merge(story, READS_NEEDED, Math::max));
            return new State(next, allTwice || allRead(next, choices), true);
        }

        private static boolean allRead(Map<Integer, Integer> counts, List<Integer> choices) {
            return choices.stream().allMatch(s -> counts.getOrDefault(s, 0) >= READS_NEEDED);
        }
    }

    public StoryReads(Path file, Executor saver) {
        this.file = file;
        this.saver = saver;
    }

    public State state() {
        if (state == null) state = read();
        return state;
    }

    /** Counts {@code story} as shown once more. */
    public void markShown(int story, List<Integer> choices) {
        state = state().withShown(story, choices);
        saver.execute(this::save);
    }

    /** Counts each of {@code older} as read. Once only: later calls change nothing. */
    public void credit(List<Integer> older, List<Integer> choices) {
        if (state().credited()) return;
        state = state().withCredit(older, choices);
        saver.execute(this::save);
        LOGGER.info("[DungeonTrain] Regular player: {} of {} loading stories count as read", older.size(), choices.size());
    }

    /** Writes the newest state, whichever change asked. */
    private synchronized void save() {
        State now = state;
        JsonObject shown = new JsonObject();
        new TreeMap<>(now.shown()).forEach((story, count) -> shown.addProperty(String.valueOf(story), count));
        JsonObject o = new JsonObject();
        o.add("shown", shown);
        o.addProperty("allTwice", now.allTwice());
        o.addProperty("credited", now.credited());
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, new Gson().toJson(o), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't save {}; loading stories may repeat: {}", file, e.toString());
        }
    }

    private State read() {
        if (!Files.isRegularFile(file)) return State.EMPTY;
        try {
            JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            Map<Integer, Integer> shown = new TreeMap<>();
            if (o.has("shown")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("shown").entrySet()) {
                    shown.put(Integer.valueOf(e.getKey()), Math.max(0, e.getValue().getAsInt()));
                }
            }
            return new State(shown, flag(o, "allTwice"), flag(o, "credited"));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't read {}; counting loading stories from zero: {}", file, e.toString());
            return State.EMPTY;
        }
    }

    private static boolean flag(JsonObject o, String name) {
        return o.has(name) && o.get(name).getAsBoolean();
    }
}
