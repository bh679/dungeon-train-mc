package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.backup.PlayerProgressSnapshot;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.PublicKey;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Asks the relay whether an admin has queued a one-time inventory restore for a player, and
 * acknowledges one once it has been applied.
 *
 * <pre>
 * GET  &lt;relayBase&gt;/restore/pending?uuid=&lt;no-dash uuid&gt;
 *   200 { "ok": true, "restore": { "id": "r_…", "inventory": [Stack], "armor": [Stack],
 *                                  "offhand": [Stack], "xpLevels": 32, "run": Run } }
 *   200 { "ok": true, "restore": null }
 *   Only the signed copy is read: "signed" is {"v":1,"uuid":"&lt;no-dash&gt;","exp":&lt;ms&gt;,"restore":{…}} as a
 *   string and "sig" its Ed25519 signature ({@link RestoreSignature}). Unsigned, wrong player or
 *   expired answers are ignored.
 *   Stack = { "slot": 0, "id": "minecraft:…", "count": 1, "nbt": "&lt;SNBT&gt;" }
 *   Run   = { "x": 9140.6, "runState": "&lt;SNBT of dungeontrain:player_run_state&gt;",
 *             "longWayBackMaxCarriage": 237 }   (optional; returns the player to that depth)
 *   EnderChest = { "slot": "&lt;ECP slot key&gt;", "items": [Stack] }  (optional; from a relay backup.
 *             Asked for with {@code &ec=1}: the relay holds such a restore back from older jars,
 *             which would apply the items and lose the chest.)
 *   progress = {@link PlayerProgressSnapshot}'s block  (optional; asked for with {@code &prog=1}, held back
 *             from older jars the same way)
 * POST /restore/ack  { uuid, id, state: "applied"|"declined", reason, placed, displaced, skipped, relocatedX,
 *                      chestPlaced, advancementsAdded, perksRaised }
 * POST /restore/claim { uuid, id, nonce, world }  (asked for with {@code &claim=1} on pending)
 *   200 { "ok": true, "first": true, "signed": "{v,kind:'restore-claim',uuid,exp,doc:{id,nonce,world}}", "sig" }
 *   200 { "ok": true, "first": false, "reason": "claimed" }
 *   The one-time go-ahead, asked for right before applying with a fresh nonce: the relay says yes to
 *   one claim only, so a restore can't be applied twice even if its ack never arrives.
 * All three carry the player's proof when there is one ({@link RequestProof}).
 * </pre>
 *
 * <p>Restores are queued by hand on the relay's admin explorer, only after Brennan has seen a bug
 * cost a player their items. Same fire-and-forget shape as {@link DebugGrantClient}: the callback
 * fires only for a well-formed 2xx answer, so a relay outage simply means "ask again later".</p>
 */
public final class InventoryRestoreClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String ACK_PATH = "/restore/ack";
    static final String CLAIM_PATH = "/restore/claim";
    static final String CLAIM_KIND = "restore-claim";
    /** Seconds before each claim retry (same nonce, so a lost yes comes back the same). */
    static final long[] CLAIM_RETRY_DELAYS_SECONDS = {3L, 8L};
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    /** Furthest world-X a {@code run} may name: inside the world border with room for the train. */
    static final double MAX_RUN_X = 29_000_000;

    // Pin HTTP/1.1 for local cleartext testing — see BookStatsClient for the rationale.
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private InventoryRestoreClient() {}

    /** One stack as the relay stores it. {@code nbt} is authoritative; {@code id}/{@code count} are for logs. */
    public record Stack(int slot, String id, int count, String nbt) {}

    /**
     * Where a crashed or bugged run was, to put the player back there: world-X {@code x}, the run
     * state as SNBT (authoritative, decoded by {@code PlayerRunState.CODEC}), and Long Way Back's
     * furthest carriage, or negative when the save had none.
     */
    public record Run(double x, String runState, int longWayBackMaxCarriage) {}

    /** One Ender Chest slot's contents, for the ECP slot key {@code slot}. Stack slots are 0..80. */
    public record EnderChest(String slot, List<Stack> items) {}

    /**
     * A pending restore. {@code xpLevels} is negative when the admin didn't set one; {@code run} is
     * null unless the admin also asked to return the player to their depth.
     */
    public record Restore(String id, List<Stack> inventory, List<Stack> armor, List<Stack> offhand, int xpLevels,
                          Run run, EnderChest enderChest, PlayerProgressSnapshot progress) {
        public Restore(String id, List<Stack> inventory, List<Stack> armor, List<Stack> offhand, int xpLevels,
                       Run run) {
            this(id, inventory, armor, offhand, xpLevels, run, null, null);
        }

        /** Whether it names any item, XP, run or Ender Chest, rather than progress alone. */
        public boolean hasItems() {
            return !all().isEmpty() || xpLevels >= 0 || run != null || enderChest != null;
        }

        public List<Stack> all() {
            List<Stack> out = new ArrayList<>(inventory);
            out.addAll(armor);
            out.addAll(offhand);
            return out;
        }
    }

    /**
     * Fetch {@code player}'s pending restore off-thread. {@code callback} runs on the HTTP thread,
     * only when the relay names a usable restore. The caller hops to the server thread. No-throw.
     */
    public static void fetch(UUID player, Consumer<Restore> callback) {
        String base = DungeonTrain.relayBaseUrl();
        RequestProof.obtain(player, base).thenAccept(proof -> fetch(player, base, proof, callback));
    }

    static void fetch(UUID player, String base, SharedCarriageClient.OwnerProof proof, Consumer<Restore> callback) {
        try {
            String url = base + "/restore/pending?uuid=" + noDashes(player) + "&ec=1&claim=1&prog=1";
            HttpRequest req = RequestProof.addTo(HttpRequest.newBuilder(URI.create(url)), proof)
                    .timeout(REQUEST_TIMEOUT)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .whenComplete((resp, err) -> {
                        try {
                            if (err != null) {
                                LOGGER.debug("[DungeonTrain] restore fetch failed: {}", err.toString());
                                return;
                            }
                            if (resp.statusCode() / 100 != 2) {
                                LOGGER.debug("[DungeonTrain] restore fetch -> HTTP {}", resp.statusCode());
                                return;
                            }
                            Restore restore = parseSigned(resp.body(), player, System.currentTimeMillis(),
                                RestoreSignature.relayKey());
                            if (restore != null) callback.accept(restore);
                        } catch (Throwable t) {
                            LOGGER.debug("[DungeonTrain] restore parse failed: {}", t.toString());
                        }
                    });
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] restore request failed to start: {}", t.toString());
        }
    }

    /** A fresh claim nonce: 32 lower-case hex characters. */
    public static String newNonce() {
        byte[] b = new byte[16];
        RANDOM.nextBytes(b);
        StringBuilder sb = new StringBuilder(32);
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    /**
     * Ask the relay for the one-time go-ahead to apply restore {@code id} in world {@code world}.
     * {@code callback} runs exactly once, on an HTTP thread: true only for a relay-signed yes to this
     * very claim. Errors, 429 and 5xx are retried with the same nonce; anything else is a no.
     * Direct, not through {@link RelayOutbox}: a late claim is how a restore could apply twice.
     */
    public static void claim(UUID player, String id, String nonce, String world, Consumer<Boolean> callback) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", noDashes(player));
        body.addProperty("id", id);
        body.addProperty("nonce", nonce);
        body.addProperty("world", world);
        try {
            sendClaim(body, 0, callback);
        } catch (Throwable t) {
            LOGGER.info("[DungeonTrain] restore claim failed to start: {}", t.toString());
            callback.accept(false);
        }
    }

    private static void sendClaim(JsonObject body, int attempt, Consumer<Boolean> callback) {
        String base = DungeonTrain.relayBaseUrl();
        UUID player = RequestProof.uuidOf(body.toString());
        RequestProof.obtain(player, base).thenAccept(proof -> {
            try {
                sendClaim(body, attempt, callback, base, player, proof);
            } catch (Throwable t) {
                LOGGER.info("[DungeonTrain] restore claim failed to start: {}", t.toString());
                callback.accept(false);
            }
        });
    }

    /** One attempt. {@code proof} (may be null) goes on a copy: {@code body} is what the answer is checked against. */
    static void sendClaim(JsonObject body, int attempt, Consumer<Boolean> callback, String base, UUID player,
                          SharedCarriageClient.OwnerProof proof) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(base + CLAIM_PATH))
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(RequestProof.addTo(body.toString(), proof), java.nio.charset.StandardCharsets.UTF_8))
                .build();
        HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((resp, err) -> {
            boolean yes = false;
            try {
                boolean wantsProof = err == null && RequestProof.wantsProof(resp.body());
                if (wantsProof) RequestProof.refused(player, base, proof);
                boolean retryable = err != null || wantsProof || resp.statusCode() == 429 || resp.statusCode() >= 500;
                if (retryable && attempt < CLAIM_RETRY_DELAYS_SECONDS.length) {
                    java.util.concurrent.CompletableFuture
                        .delayedExecutor(CLAIM_RETRY_DELAYS_SECONDS[attempt], java.util.concurrent.TimeUnit.SECONDS)
                        .execute(() -> sendClaim(body, attempt + 1, callback));
                    return;
                }
                yes = err == null && resp.statusCode() / 100 == 2
                    && claimAccepted(resp.body(), body, System.currentTimeMillis(), null);
                if (!yes) {
                    LOGGER.info("[DungeonTrain] restore claim {} refused: {}", body.get("id").getAsString(),
                        err != null ? err.toString() : "HTTP " + resp.statusCode());
                }
            } catch (Throwable t) {
                LOGGER.info("[DungeonTrain] restore claim answer unreadable: {}", t.toString());
            }
            callback.accept(yes);
        });
    }

    /**
     * Whether {@code answer} is a relay-signed yes to the claim in {@code sent}: kind
     * {@value #CLAIM_KIND}, this player, and the same id, nonce and world. {@code key} null means the
     * relay's real key (and a dev build's test key). Never throws.
     */
    static boolean claimAccepted(String answer, JsonObject sent, long nowMs, PublicKey key) {
        try {
            JsonElement root = JsonParser.parseString(answer);
            if (!root.isJsonObject()) return false;
            JsonObject o = root.getAsJsonObject();
            JsonElement first = o.get("first");
            if (first == null || !first.isJsonPrimitive() || !first.getAsJsonPrimitive().isBoolean() || !first.getAsBoolean()) {
                return false;
            }
            String uuid = sent.get("uuid").getAsString();
            java.util.Optional<JsonObject> doc = key == null
                ? SignedRelayDoc.read(o, CLAIM_KIND, uuid, nowMs)
                : SignedRelayDoc.read(o, CLAIM_KIND, uuid, nowMs, key);
            return doc.isPresent()
                && SignedRelayDoc.hasString(doc.get(), "id", sent.get("id").getAsString())
                && SignedRelayDoc.hasString(doc.get(), "nonce", sent.get("nonce").getAsString())
                && SignedRelayDoc.hasString(doc.get(), "world", sent.get("world").getAsString());
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** What happened to a restore, as reported back to the relay. */
    public record Outcome(boolean applied, String reason, int placed, int displaced, int skipped, Double relocatedX,
                          Integer chestPlaced, Integer advancementsAdded, Integer perksRaised) {
        public Outcome(boolean applied, String reason, int placed, int displaced, int skipped) {
            this(applied, reason, placed, displaced, skipped, null, null, null, null);
        }

        public Outcome withRelocatedX(double x) {
            return new Outcome(applied, reason, placed, displaced, skipped, x, chestPlaced, advancementsAdded, perksRaised);
        }

        /** {@code reason} is only filled in when it had none (a chest skipped on a slot mismatch). */
        public Outcome withChest(int placedInChest, String why) {
            String r = reason == null || reason.isBlank() ? why : reason;
            return new Outcome(applied, r, placed, displaced, skipped, relocatedX, placedInChest, advancementsAdded, perksRaised);
        }

        public Outcome withDisplaced(int total) {
            return new Outcome(applied, reason, placed, total, skipped, relocatedX, chestPlaced, advancementsAdded, perksRaised);
        }

        public Outcome withProgress(int advancements, int perks) {
            return new Outcome(applied, reason, placed, displaced, skipped, relocatedX, chestPlaced, advancements, perks);
        }

        /** {@code why} is only filled in when there was no reason yet. */
        public Outcome withReason(String why) {
            String r = reason == null || reason.isBlank() ? why : reason;
            return new Outcome(applied, r, placed, displaced, skipped, relocatedX, chestPlaced, advancementsAdded, perksRaised);
        }
    }

    /** Queue the answer for delivery through {@link RelayOutbox}, which retries. Never throws. */
    public static void ack(UUID player, String id, Outcome outcome) {
        RelayOutbox.get().enqueue(ACK_PATH, ackBody(player, id, outcome));
    }

    static String ackBody(UUID player, String id, Outcome outcome) {
        JsonObject o = new JsonObject();
        o.addProperty("uuid", noDashes(player));
        o.addProperty("id", id);
        o.addProperty("state", outcome.applied() ? "applied" : "declined");
        if (outcome.reason() != null && !outcome.reason().isBlank()) o.addProperty("reason", outcome.reason());
        o.addProperty("placed", outcome.placed());
        o.addProperty("displaced", outcome.displaced());
        o.addProperty("skipped", outcome.skipped());
        if (outcome.relocatedX() != null) o.addProperty("relocatedX", outcome.relocatedX());
        if (outcome.chestPlaced() != null) o.addProperty("chestPlaced", outcome.chestPlaced());
        if (outcome.advancementsAdded() != null) o.addProperty("advancementsAdded", outcome.advancementsAdded());
        if (outcome.perksRaised() != null) o.addProperty("perksRaised", outcome.perksRaised());
        return o.toString();
    }

    /**
     * The restore in a relay answer, or null unless it is signed by {@code key}, addressed to
     * {@code player} and not yet expired at {@code nowMs}. The restore is read out of the signed
     * string itself, so nothing outside the signature is ever trusted.
     */
    static Restore parseSigned(String body, UUID player, long nowMs, PublicKey key) {
        JsonElement root = JsonParser.parseString(body);
        if (!root.isJsonObject()) return null;
        JsonObject o = root.getAsJsonObject();
        if (!o.has("signed") || !o.get("signed").isJsonPrimitive() || !o.has("sig") || !o.get("sig").isJsonPrimitive()) {
            return null;
        }
        String signed = o.get("signed").getAsString();
        if (!RestoreSignature.verify(key, signed, o.get("sig").getAsString())) {
            LOGGER.warn("[DungeonTrain] Ignoring a restore with a bad signature");
            return null;
        }
        JsonElement inner = JsonParser.parseString(signed);
        if (!inner.isJsonObject()) return null;
        JsonObject s = inner.getAsJsonObject();
        if (!s.has("v") || s.get("v").getAsInt() != 1) return null;
        if (!s.has("uuid") || !noDashes(player).equals(s.get("uuid").getAsString())) return null;
        if (!s.has("exp") || s.get("exp").getAsLong() < nowMs) return null;
        JsonObject wrapped = new JsonObject();
        wrapped.addProperty("ok", true);
        if (s.has("restore")) wrapped.add("restore", s.get("restore"));
        return parse(wrapped.toString());
    }

    /**
     * The restore object's shape, or null when there is no usable restore — none pending, or a shape
     * we don't understand. Only reached through {@link #parseSigned}; package-private so the wire
     * contract is pinned in a test.
     */
    static Restore parse(String body) {
        JsonElement root = JsonParser.parseString(body);
        if (!root.isJsonObject()) return null;
        JsonObject o = root.getAsJsonObject();
        if (!o.has("ok") || !o.get("ok").getAsBoolean()) return null;
        if (!o.has("restore") || !o.get("restore").isJsonObject()) return null;
        JsonObject r = o.getAsJsonObject("restore");
        if (!r.has("id") || !r.get("id").isJsonPrimitive()) return null;
        String id = r.get("id").getAsString();
        if (id.isBlank()) return null;
        int xp = r.has("xpLevels") && r.get("xpLevels").isJsonPrimitive() ? r.get("xpLevels").getAsInt() : -1;
        Run run = run(r);
        EnderChest chest = enderChest(r);
        Restore restore = new Restore(id, stacks(r, "inventory"), stacks(r, "armor"), stacks(r, "offhand"), xp, run,
            chest, PlayerProgressSnapshot.parse(r.get("progress")));
        return restore.hasItems() || restore.progress() != null ? restore : null;
    }

    /**
     * The optional {@code run} block, or null when absent or malformed — a bad {@code run} never costs
     * the player their items, it only means they stay where they are.
     */
    private static Run run(JsonObject r) {
        if (!r.has("run") || !r.get("run").isJsonObject()) return null;
        JsonObject o = r.getAsJsonObject("run");
        if (!o.has("x") || !o.get("x").isJsonPrimitive() || !o.get("x").getAsJsonPrimitive().isNumber()) return null;
        if (!o.has("runState") || !o.get("runState").isJsonPrimitive()) return null;
        double x = o.get("x").getAsDouble();
        String state = o.get("runState").getAsString();
        if (!Double.isFinite(x) || Math.abs(x) > MAX_RUN_X || state.isBlank()) return null;
        int lwb = o.has("longWayBackMaxCarriage") && o.get("longWayBackMaxCarriage").isJsonPrimitive()
            ? o.get("longWayBackMaxCarriage").getAsInt() : -1;
        return new Run(x, state, lwb);
    }

    /** The optional {@code enderChest} block, or null when absent or malformed. */
    private static EnderChest enderChest(JsonObject r) {
        if (!r.has("enderChest") || !r.get("enderChest").isJsonObject()) return null;
        JsonObject o = r.getAsJsonObject("enderChest");
        if (!o.has("slot") || !o.get("slot").isJsonPrimitive()) return null;
        String slot = o.get("slot").getAsString();
        if (slot.isBlank()) return null;
        return new EnderChest(slot, stacks(o, "items"));
    }

    /** Stacks under {@code key}; an entry missing its slot or SNBT is dropped, never guessed at. */
    private static List<Stack> stacks(JsonObject r, String key) {
        List<Stack> out = new ArrayList<>();
        if (!r.has(key) || !r.get(key).isJsonArray()) return out;
        JsonArray a = r.getAsJsonArray(key);
        for (JsonElement e : a) {
            if (!e.isJsonObject()) continue;
            JsonObject s = e.getAsJsonObject();
            if (!s.has("slot") || !s.has("nbt") || !s.get("nbt").isJsonPrimitive()) continue;
            String id = s.has("id") && s.get("id").isJsonPrimitive() ? s.get("id").getAsString() : "?";
            int count = s.has("count") && s.get("count").isJsonPrimitive() ? s.get("count").getAsInt() : 1;
            out.add(new Stack(s.get("slot").getAsInt(), id, count, s.get("nbt").getAsString()));
        }
        return out;
    }

    static String noDashes(UUID uuid) {
        return uuid.toString().replace("-", "");
    }
}
