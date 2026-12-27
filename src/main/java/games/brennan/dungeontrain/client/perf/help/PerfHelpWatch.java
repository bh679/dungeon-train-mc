package games.brennan.dungeontrain.client.perf.help;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import games.brennan.dungeontrain.perfhelp.PerfChange;
import games.brennan.dungeontrain.perfhelp.PerfHelpEvent;
import games.brennan.dungeontrain.perfhelp.PerfMeasure;
import games.brennan.dungeontrain.perfhelp.PerfSetting;
import games.brennan.dungeontrain.perfhelp.PerfSource;
import games.brennan.dungeontrain.perfhelp.PerfTip;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Follows one piece of performance advice: says it was shown, says what the player changes after it, and once they
 * have played {@link #followUpSeconds} since their last change (or since the advice), says how the game ran before
 * and runs now. Then it stops.
 *
 * <p>One advice is followed at a time. Advice that answers a lag report always starts afresh; the lines Dungeon Train
 * says by itself are left out while something is being followed, within {@link #ADVICE_GAP_MS} of the last advice, and
 * when the same line was followed in the last {@link #REPEAT_MS} (the low-memory line comes with every start).</p>
 *
 * <p>Changes are found by comparing settings, so one made on any screen counts. They are reported together once
 * nothing has moved for {@link #QUIET_MS} with every screen closed. What Distant Horizons' AUTO setting does by itself
 * waits for the player's next change or the follow-up.</p>
 *
 * <p>Saved between game starts ({@link #toJson}). Render thread only; no Minecraft types.</p>
 */
final class PerfHelpWatch {

    static final int FOLLOW_UP_SECONDS = 10 * 60;
    static final long QUIET_MS = 15_000L;
    static final long ADVICE_GAP_MS = 30 * 60 * 1000L;
    static final long DAY_MS = 24 * 60 * 60 * 1000L;
    static final long REPEAT_MS = 7 * DAY_MS;
    static final long GIVE_UP_MS = 7 * DAY_MS;
    /** Less play than this since the last change is no result. */
    static final int MIN_RESULT_SECONDS = 60;

    private final Supplier<String> newId;
    private final int followUpSeconds;

    /** Events not handed over yet: kept until the player is in a world. */
    private final List<PerfHelpEvent> outbox = new ArrayList<>();
    /** When each kind of advice was last followed. */
    private final Map<PerfSource, Long> lastShown = new EnumMap<>(PerfSource.class);

    /** The advice being followed, or null for none. The fields below belong to it. */
    @Nullable private String watchId;
    private PerfSource source = PerfSource.LAG_REPORT_CHAT;
    private long startedMs;
    @Nullable private PerfMeasure before;
    /** The settings when the advice was given, and as last reported. */
    private PerfSettings atStart = PerfSettings.EMPTY;
    private PerfSettings reported = PerfSettings.EMPTY;
    private final List<PerfTip> clicked = new ArrayList<>();
    private FrameTally since = new FrameTally();

    // Not saved: only for noticing that things have stopped moving.
    private PerfSettings lastSeen = PerfSettings.EMPTY;
    private long quietFromMs;

    PerfHelpWatch(Supplier<String> newId, int followUpSeconds) {
        this.newId = newId;
        this.followUpSeconds = followUpSeconds;
    }

    boolean active() {
        return watchId != null;
    }

    /** Advice was shown. True when it is followed (see the class doc for when it is not). */
    boolean advise(PerfSource source, List<PerfTip> tips, @Nullable PerfMeasure running, PerfSettings settings, long now) {
        if (!source.answersReport() && !worthFollowing(source, now)) return false;
        if (active()) finish(settings, running == null ? 0 : running.cap(), MIN_RESULT_SECONDS, true);
        this.source = source;
        watchId = newId.get();
        startedMs = now;
        before = running;
        atStart = settings;
        reported = settings;
        lastSeen = settings;
        quietFromMs = now;
        clicked.clear();
        since = new FrameTally();
        lastShown.put(source, now);
        emit(PerfHelpEvent.Kind.ADVICE, tips, List.of(), List.of(), before, null);
        return true;
    }

    private boolean worthFollowing(PerfSource source, long now) {
        if (active()) return false;
        Long same = lastShown.get(source);
        if (same != null && now - same < REPEAT_MS) return false;
        return lastShown.values().stream().noneMatch(at -> now - at < ADVICE_GAP_MS);
    }

    /** The player turned down what {@code source} suggested; nothing if other advice is being followed. */
    void decline(PerfSource source, long now) {
        if (this.source == source) click(PerfTip.DECLINED, now);
    }

    /** The player pressed a button on the advice. */
    void click(PerfTip tip, long now) {
        if (!active() || clicked.contains(tip)) return;
        clicked.add(tip);
        quietFromMs = now;
    }

    void frame(long ns) {
        if (active()) since.frame(ns);
    }

    void tick(double avgTickMs) {
        if (active()) since.tick(avgTickMs);
    }

    /** About once a second in a world: the settings as they are, and whether a screen is open. */
    void look(PerfSettings settings, boolean screenOpen, int cap, long now) {
        if (!active()) return;
        if (now - startedMs > GIVE_UP_MS) {
            finish(settings, cap, MIN_RESULT_SECONDS, false);
            return;
        }
        if (screenOpen || !settings.equals(lastSeen)) {
            lastSeen = settings;
            quietFromMs = now;
            return;
        }
        if (now - quietFromMs < QUIET_MS) return;
        List<PerfChange> changes = reported.changesTo(settings);
        boolean byPlayer = changes.stream().anyMatch(c -> !c.auto());
        if (byPlayer || !clicked.isEmpty()) {
            if (byPlayer) {
                // Advice at the title screen came before any play: what was played since stands for "before".
                if (before == null) before = since.measure(FrameHistory.MIN_SECONDS, cap);
                since = new FrameTally();
            }
            emit(PerfHelpEvent.Kind.CHANGE, List.of(), clicked, changes, null, null);
            clicked.clear();
            reported = reported.updatedWith(settings);
        } else if (since.seconds() >= followUpSeconds) {
            finish(settings, cap, 0, false);
        }
    }

    /** Stop following, with a follow-up if there was {@code minSeconds} of play (and a change, when {@code ifChanged}). */
    private void finish(PerfSettings settings, int cap, int minSeconds, boolean ifChanged) {
        List<PerfChange> changes = atStart.changesTo(settings);
        PerfMeasure after = since.measure(minSeconds, cap);
        if (after != null && !(ifChanged && changes.isEmpty())) {
            emit(PerfHelpEvent.Kind.FOLLOW_UP, List.of(), List.of(), changes, before, after);
        }
        watchId = null;
        since = new FrameTally();
        clicked.clear();
    }

    private void emit(PerfHelpEvent.Kind kind, List<PerfTip> tips, List<PerfTip> clicked, List<PerfChange> changes,
                      @Nullable PerfMeasure before, @Nullable PerfMeasure after) {
        outbox.add(new PerfHelpEvent(kind, newId.get(), watchId, source, tips, clicked, changes, before, after));
    }

    /** The events waiting to go, handed over once. */
    List<PerfHelpEvent> take() {
        List<PerfHelpEvent> out = List.copyOf(outbox);
        outbox.clear();
        return out;
    }

    // ---- Saving ----

    JsonObject toJson() {
        JsonObject o = new JsonObject();
        JsonObject shown = new JsonObject();
        lastShown.forEach((s, at) -> shown.addProperty(s.name(), at));
        o.add("lastShown", shown);
        if (!active()) return o;
        o.addProperty("watchId", watchId);
        o.addProperty("source", source.name());
        o.addProperty("startedMs", startedMs);
        if (before != null) o.add("before", json(before));
        o.add("atStart", json(atStart));
        o.add("reported", json(reported));
        JsonArray c = new JsonArray();
        clicked.forEach(t -> c.add(t.name()));
        o.add("clicked", c);
        o.add("since", since.toJson());
        return o;
    }

    /** What was saved; a file that makes no sense throws and the caller starts afresh. */
    static PerfHelpWatch fromJson(JsonObject o, Supplier<String> newId, int followUpSeconds) {
        PerfHelpWatch w = new PerfHelpWatch(newId, followUpSeconds);
        for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("lastShown").entrySet()) {
            w.lastShown.put(PerfSource.valueOf(e.getKey()), e.getValue().getAsLong());
        }
        if (!o.has("watchId")) return w;
        w.source = PerfSource.valueOf(o.get("source").getAsString());
        w.startedMs = o.get("startedMs").getAsLong();
        w.before = o.has("before") ? measure(o.getAsJsonObject("before")) : null;
        w.atStart = settings(o.getAsJsonObject("atStart"));
        w.reported = settings(o.getAsJsonObject("reported"));
        w.lastSeen = PerfSettings.EMPTY;
        o.getAsJsonArray("clicked").forEach(t -> w.clicked.add(PerfTip.valueOf(t.getAsString())));
        w.since = FrameTally.fromJson(o.getAsJsonObject("since"));
        String id = o.get("watchId").getAsString();
        if (!PerfHelpEvent.isId(id)) throw new IllegalArgumentException("bad watch id");
        w.watchId = id;
        return w;
    }

    private static JsonObject json(PerfSettings s) {
        JsonObject o = new JsonObject();
        s.values().forEach((k, v) -> o.addProperty(k.name(), v));
        return o;
    }

    private static PerfSettings settings(JsonObject o) {
        Map<PerfSetting, String> values = new EnumMap<>(PerfSetting.class);
        o.entrySet().forEach(e -> values.put(PerfSetting.valueOf(e.getKey()), e.getValue().getAsString()));
        return new PerfSettings(values);
    }

    private static JsonObject json(PerfMeasure m) {
        JsonObject o = new JsonObject();
        o.addProperty("fps", m.fps());
        o.addProperty("worstMs", m.worstMs());
        o.addProperty("stutters", m.stutters());
        o.addProperty("tickMs", m.tickMs());
        o.addProperty("cap", m.cap());
        o.addProperty("seconds", m.seconds());
        return o;
    }

    private static PerfMeasure measure(JsonObject o) {
        return new PerfMeasure(o.get("fps").getAsFloat(), o.get("worstMs").getAsFloat(), o.get("stutters").getAsFloat(),
            o.get("tickMs").getAsFloat(), o.get("cap").getAsInt(), o.get("seconds").getAsInt());
    }
}
