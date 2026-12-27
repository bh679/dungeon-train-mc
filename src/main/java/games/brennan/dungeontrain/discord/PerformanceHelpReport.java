package games.brennan.dungeontrain.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.discord.DeathField;
import games.brennan.discordpresence.discord.DiscordService;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.event.UploadConsent;
import games.brennan.dungeontrain.net.relay.RelayOutbox;
import games.brennan.dungeontrain.perfhelp.PerfChange;
import games.brennan.dungeontrain.perfhelp.PerfHelpEvent;
import games.brennan.dungeontrain.perfhelp.PerfMeasure;
import games.brennan.dungeontrain.perfhelp.PerfTip;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Says in a player's own Discord thread that they were given performance advice, what they changed after it, and
 * how the game runs since; and sends the same to the relay, which shows it on their lag bug report.
 *
 * <p>Posts the way {@link FreePlayReport} does. The words are all ours: the event brings only enums, numbers and
 * scrubbed setting values. Nothing is sent without the player's consent to use the internet, from a test world, or
 * past {@link #MAX_IN_WINDOW} events in {@link #WINDOW_MS}.</p>
 */
public final class PerformanceHelpReport {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String PATH = "/telemetry/perf-help";
    static final long WINDOW_MS = 10 * 60 * 1000L;
    static final int MAX_IN_WINDOW = 6;
    /** Title markers, also how the in-game chat panel tells these posts from conversation ({@code MenuChatFilter}). */
    public static final String TITLE_ADVICE = "🔧 Performance advice shown: ";
    public static final String TITLE_CHANGE = "🛠️ Performance change: ";
    public static final String TITLE_FOLLOW_UP = "📈 Performance follow-up: ";

    private static final Map<UUID, Deque<Long>> RECENT = new HashMap<>();

    private PerformanceHelpReport() {}

    /** Best effort, on the server thread; never throws. */
    public static void accept(ServerPlayer player, PerfHelpEvent event) {
        try {
            if (RunIntegrity.isOffRecordWorld() || !UploadConsent.allowed(player)) return;
            if (!DungeonTrainConfig.isPerformanceHelpToDiscord()) return;
            long now = System.currentTimeMillis();
            if (!admit(player.getUUID(), now)) return;
            String name = player.getGameProfile().getName();
            LOGGER.info("[DungeonTrain] Performance help, {} for {}", event.kind(), name);
            if (UploadConsent.telemetry(player)) {
                RelayOutbox.get().enqueue(PATH, payload(player.getUUID(), name, WorldJoinReport.modVersion(), now, event).toString(),
                    player.getUUID());
            }
            DiscordService.get().postSurveyResponse(player, title(event, name), description(event), fields(event));
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] performance help report failed: {}", t.toString());
        }
    }

    /** Whether one more event from {@code player} may go out now. */
    static synchronized boolean admit(UUID player, long now) {
        RECENT.values().removeIf(times -> times.isEmpty() || now - times.peekLast() > WINDOW_MS);
        Deque<Long> times = RECENT.computeIfAbsent(player, k -> new ArrayDeque<>());
        while (!times.isEmpty() && now - times.peekFirst() > WINDOW_MS) times.removeFirst();
        if (times.size() >= MAX_IN_WINDOW) return false;
        times.addLast(now);
        return true;
    }

    // ---- The words. Pure. ----

    static String title(PerfHelpEvent e, String name) {
        String marker = switch (e.kind()) {
            case ADVICE -> TITLE_ADVICE;
            case CHANGE -> TITLE_CHANGE;
            case FOLLOW_UP -> TITLE_FOLLOW_UP;
        };
        return marker + DiscordMarkdown.escape(name);
    }

    static String description(PerfHelpEvent e) {
        return switch (e.kind()) {
            case ADVICE -> e.source().label();
            case CHANGE -> e.changes().isEmpty() ? "No setting changed." : changes(e.changes(), "\n");
            case FOLLOW_UP -> e.after() == null ? "Too little play to measure." : "After " + played(e.after().seconds()) + " of play.";
        };
    }

    static List<DeathField> fields(PerfHelpEvent e) {
        List<DeathField> out = new ArrayList<>();
        switch (e.kind()) {
            case ADVICE -> {
                if (!e.tips().isEmpty()) out.add(new DeathField("Tips", tips(e.tips())));
                out.add(new DeathField("Running at", e.before() == null ? "Not measured yet" : measure(e.before())));
            }
            case CHANGE -> {
                if (!e.clicked().isEmpty()) out.add(new DeathField("Clicked", tips(e.clicked())));
            }
            case FOLLOW_UP -> {
                out.add(new DeathField("Before", e.before() == null ? "Not measured" : measure(e.before())));
                if (e.after() != null) out.add(new DeathField("Now", measure(e.after())));
                out.add(new DeathField("Changed", e.changes().isEmpty() ? "Nothing" : changes(e.changes(), "\n")));
            }
        }
        return out;
    }

    private static String tips(List<PerfTip> tips) {
        return tips.stream().map(PerfTip::label).collect(Collectors.joining(", "));
    }

    private static String changes(List<PerfChange> changes, String separator) {
        return changes.stream().map(c -> c.setting().label() + ": " + c.from() + " → " + c.to() + (c.auto() ? " (automatic)" : ""))
            .collect(Collectors.joining(separator));
    }

    static String measure(PerfMeasure m) {
        StringBuilder sb = new StringBuilder(Math.round(m.fps()) + " fps");
        if (m.atCap()) sb.append(" (limited to ").append(m.cap()).append(')');
        sb.append(" · worst 1% ").append(Math.round(m.worstMs())).append(" ms");
        sb.append(" · ").append(String.format(Locale.ROOT, "%.1f", m.stutters())).append(" stutters a minute");
        if (m.tickMs() >= 0) sb.append(" · tick ").append(Math.round(m.tickMs())).append(" ms");
        return sb.toString();
    }

    private static String played(int seconds) {
        return seconds < 60 ? seconds + " s" : Math.round(seconds / 60f) + " min";
    }

    // ---- The relay's copy. Pure. ----

    static JsonObject payload(UUID uuid, String name, String modVersion, long now, PerfHelpEvent e) {
        JsonObject o = new JsonObject();
        o.addProperty("uuid", uuid.toString().replace("-", ""));
        o.addProperty("player", name);
        o.addProperty("modVersion", modVersion);
        o.addProperty("ts", now);
        o.addProperty("eventId", e.eventId());
        o.addProperty("watchId", e.watchId());
        o.addProperty("kind", e.kind().id());
        o.addProperty("source", e.source().id());
        o.add("tips", ids(e.tips()));
        o.add("clicked", ids(e.clicked()));
        JsonArray changes = new JsonArray();
        for (PerfChange c : e.changes()) {
            JsonObject j = new JsonObject();
            j.addProperty("setting", c.setting().id());
            j.addProperty("from", c.from());
            j.addProperty("to", c.to());
            j.addProperty("auto", c.auto());
            changes.add(j);
        }
        o.add("changes", changes);
        addMeasure(o, "before", e.before());
        addMeasure(o, "after", e.after());
        return o;
    }

    private static JsonArray ids(List<PerfTip> tips) {
        JsonArray a = new JsonArray();
        for (PerfTip t : tips) a.add(t.id());
        return a;
    }

    private static void addMeasure(JsonObject o, String key, @Nullable PerfMeasure m) {
        if (m == null) return;
        JsonObject j = new JsonObject();
        j.addProperty("fps", m.fps());
        j.addProperty("worstMs", m.worstMs());
        j.addProperty("stutters", m.stutters());
        if (m.tickMs() >= 0) j.addProperty("tickMs", m.tickMs());
        if (m.cap() > 0) j.addProperty("cap", m.cap());
        j.addProperty("seconds", m.seconds());
        o.add(key, j);
    }

    /** Test hook. */
    static synchronized void clear() {
        RECENT.clear();
    }
}
