package games.brennan.dungeontrain.duel;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.relay.RelayOutbox;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The relay side of a Duel Note ({@code dp-relay/duels.js}). Four calls, all keyed by the relay's
 * duel id — the relay applies every consequence to the echo itself, so nothing here names an echo:
 * <ul>
 *   <li>{@link #start} — open a duel and receive the echo it calls (a direct request: the answer
 *       decides whether the note burns).</li>
 *   <li>{@link #reportOutcome} / {@link #reportEncounter} — how it ended (durable, via the outbox).</li>
 *   <li>{@link #fetchLanded} — settled duels against a player's echoes, for their mailbox letter.</li>
 *   <li>{@link #markStoryRead} — that letter was read (durable).</li>
 * </ul>
 * Callers own the consent gate, as with every Death Note call. No method throws.
 */
public final class DuelRelay {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final String OUTCOME_WON_KILL = "duel_won_kill";
    public static final String OUTCOME_WON_FRIEND = "duel_won_friend";
    public static final String OUTCOME_LOST = "duel_lost";

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1) // the relay is HTTP/1.1 (as DeathNotePool)
            .connectTimeout(Duration.ofSeconds(8))
            .build();
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(12);
    private static final int LANDED_LIMIT = 20;

    private DuelRelay() {}

    /** How a start request came back. {@code FAILED} means "no answer": the note must not burn for it. */
    public enum Status { FOUND, NONE, FAILED }

    /** The echo a duel calls: one reincarnation-pool record, its snapshot still on the wire. */
    public record Echo(String ownerId, String name, int carriage, String skinUrl, String snapshot) {}

    public record StartResult(Status status, int duelId, Echo echo) {
        static StartResult failed() { return new StartResult(Status.FAILED, 0, null); }
        static StartResult none() { return new StartResult(Status.NONE, 0, null); }
    }

    /** One settled duel fought against the asking player's echo. */
    public record Landed(int id, String authorName, String echoName, int carriage, String outcome,
                         long outcomeTs, JsonObject encounter, List<String> message) {}

    /**
     * Open a duel against {@code targetName}'s next echo at or beyond {@code carriage}. Completes on
     * the HTTP thread with FOUND / NONE, or FAILED for any transport or protocol error.
     */
    public static CompletableFuture<StartResult> start(UUID authorId, String authorName, String targetName,
                                                       int carriage, boolean freePlay, List<String> message) {
        try {
            JsonObject body = new JsonObject();
            body.addProperty("authorUuid", authorId == null ? "" : authorId.toString().replace("-", ""));
            body.addProperty("authorName", authorName == null ? "" : authorName);
            body.addProperty("targetName", targetName);
            body.addProperty("carriage", carriage);
            body.addProperty("freePlay", freePlay);
            JsonArray lines = new JsonArray();
            if (message != null) for (String line : message) lines.add(line);
            body.add("body", lines);
            HttpRequest req = HttpRequest.newBuilder(URI.create(DungeonTrain.relayBaseUrl() + "/duels/start"))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();
            return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .handle((resp, err) -> {
                        if (err != null) {
                            LOGGER.info("[DungeonTrain] Duel start: relay unreachable ({})", err.toString());
                            return StartResult.failed();
                        }
                        if (resp.statusCode() / 100 != 2) {
                            LOGGER.info("[DungeonTrain] Duel start: relay answered HTTP {}", resp.statusCode());
                            return StartResult.failed();
                        }
                        return parseStart(resp.body());
                    });
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Duel start failed to send: {}", t.toString());
            return CompletableFuture.completedFuture(StartResult.failed());
        }
    }

    /** Parse a {@code /duels/start} reply. Anything malformed is FAILED, never NONE. Package-private for tests. */
    static StartResult parseStart(String body) {
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject()) return StartResult.failed();
            JsonObject o = root.getAsJsonObject();
            if (!o.has("ok") || !o.get("ok").getAsBoolean() || !o.has("found")) return StartResult.failed();
            if (!o.get("found").getAsBoolean()) return StartResult.none();
            int duelId = o.has("duelId") ? o.get("duelId").getAsInt() : 0;
            if (duelId <= 0 || !o.has("record") || !o.get("record").isJsonObject()) return StartResult.failed();
            JsonObject r = o.getAsJsonObject("record");
            String snapshot = str(r, "snapshot");
            if (snapshot.isEmpty()) return StartResult.failed();
            int carriage = r.has("carriage") && !r.get("carriage").isJsonNull() ? r.get("carriage").getAsInt() : 0;
            Echo echo = new Echo(str(r, "playerId"), str(r, "name"), carriage, str(r, "skinUrl"), snapshot);
            return new StartResult(Status.FOUND, duelId, echo);
        } catch (RuntimeException e) {
            return StartResult.failed();
        }
    }

    /** Report how duel {@code duelId} ended (one of the {@code OUTCOME_*} constants). Durable; write-once on the relay. */
    public static void reportOutcome(int duelId, String outcome) {
        if (duelId <= 0 || outcome == null || outcome.isBlank()) return;
        try {
            JsonObject body = new JsonObject();
            body.addProperty("id", duelId);
            body.addProperty("outcome", outcome);
            RelayOutbox.get().enqueue("/duels/outcome", body.toString());
            LOGGER.info("[DungeonTrain] Duel {} ended: {} (queued to the relay).", duelId, outcome);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Duel outcome failed to queue: {}", t.toString());
        }
    }

    /** Ship duel {@code duelId}'s encounter journal, for the echo's player's letter. Durable; write-once. */
    public static void reportEncounter(int duelId, JsonObject encounter) {
        if (duelId <= 0 || encounter == null) return;
        try {
            JsonObject body = new JsonObject();
            body.addProperty("id", duelId);
            body.add("encounter", encounter);
            RelayOutbox.get().enqueue("/duels/outcome", body.toString());
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] Duel encounter failed to queue: {}", t.toString());
        }
    }

    /** The echo's player read duel {@code duelId}'s letter. Durable; idempotent on the relay. */
    public static void markStoryRead(int duelId) {
        if (duelId <= 0) return;
        try {
            JsonObject body = new JsonObject();
            body.addProperty("id", duelId);
            RelayOutbox.get().enqueue("/duels/story-read", body.toString());
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] Duel story-read failed to queue: {}", t.toString());
        }
    }

    /** Settled, unread duels against {@code player}'s echoes. Completes with an empty list on any failure. */
    public static CompletableFuture<List<Landed>> fetchLanded(UUID player) {
        if (player == null) return CompletableFuture.completedFuture(List.of());
        try {
            String url = DungeonTrain.relayBaseUrl() + "/duels/landed?player="
                    + player.toString().replace("-", "") + "&limit=" + LANDED_LIMIT;
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .handle((resp, err) -> {
                        if (err != null || resp.statusCode() / 100 != 2) return List.<Landed>of();
                        return parseLanded(resp.body());
                    });
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] Duel landed fetch failed to start: {}", t.toString());
            return CompletableFuture.completedFuture(List.of());
        }
    }

    /** Parse a {@code /duels/landed} reply; malformed entries are skipped. Package-private for tests. */
    static List<Landed> parseLanded(String body) {
        List<Landed> out = new ArrayList<>();
        try {
            JsonElement root = JsonParser.parseString(body);
            if (!root.isJsonObject()) return List.of();
            JsonObject o = root.getAsJsonObject();
            if (!o.has("duels") || !o.get("duels").isJsonArray()) return List.of();
            JsonArray arr = o.getAsJsonArray("duels");
            for (JsonElement e : arr) {
                if (!e.isJsonObject()) continue;
                JsonObject d = e.getAsJsonObject();
                int id = d.has("id") ? d.get("id").getAsInt() : 0;
                String outcome = str(d, "outcome");
                if (id <= 0 || outcome.isEmpty()) continue;
                int carriage = d.has("carriage") && !d.get("carriage").isJsonNull() ? d.get("carriage").getAsInt() : 0;
                JsonObject enc = d.has("encounter") && d.get("encounter").isJsonObject()
                        ? d.getAsJsonObject("encounter") : null;
                long ts = d.has("outcomeTs") && !d.get("outcomeTs").isJsonNull() ? d.get("outcomeTs").getAsLong() : 0L;
                out.add(new Landed(id, str(d, "authorName"), str(d, "echoName"), carriage, outcome, ts, enc,
                        lines(d, "message")));
            }
        } catch (RuntimeException e) {
            return List.copyOf(out);
        }
        return List.copyOf(out);
    }

    /** A string array field, non-strings and blanks skipped; empty when absent. */
    private static List<String> lines(JsonObject o, String key) {
        if (!o.has(key) || !o.get(key).isJsonArray()) return List.of();
        List<String> out = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray(key)) {
            if (e.isJsonPrimitive() && !e.getAsString().isBlank()) out.add(e.getAsString());
        }
        return List.copyOf(out);
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }
}
