package games.brennan.dungeontrain.narrative.reply;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The relay's two reply endpoints, off-thread and no-throw:
 * <ul>
 *   <li>{@code POST /books/replies/unlocked} — replies whose book-before-them a player has read.
 *       Carries only public pool ids, never who is asking.</li>
 *   <li>{@code POST /books/mail} — replies to books a player wrote. Only ever called for a player
 *       who gave network consent.</li>
 * </ul>
 *
 * <p>Whether the relay knows replies is learned from its answers ({@link RelaySupport}): a relay too old
 * to know replies answers 404. {@link #supported()} (the upload gate) is strict, so a reply is never
 * uploaded where it would land in the open pool with no chain gate; {@link #fetchesEnabled()} tolerates
 * one odd answer from a relay that has known replies. Unknown until the first probe, which also reads as
 * unsupported.</p>
 */
public final class ReplyRelay {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** The relay caps the read list it scans; the newest reads matter most for unlocking. */
    static final int MAX_READ_IDS = 2000;
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final String PROBE_UUID = "00000000000000000000000000000000";

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    static final RelaySupport SUPPORT = new RelaySupport();

    /** One page of mail. {@code next} &gt; 0: fetch the next page of this pass with {@code afterId = next}. */
    record MailPage(List<ReplyBooks.ReplyBook> books, int next) {}

    /**
     * What {@code /books/mail/peek} said: {@code digest} changes whenever the player's mail does.
     * {@code supported} false: an older relay without peek (not a sign that replies are unsupported).
     */
    record MailPeek(boolean supported, String digest) {}

    private ReplyRelay() {}

    /** Whether a reply may be uploaded: the relay's last answer said it stores reply chains. */
    public static boolean supported() {
        return SUPPORT.uploadAllowed();
    }

    static boolean probed() {
        return SUPPORT.probed();
    }

    /** Whether mail and unlocked replies should be fetched (tolerates one odd answer). */
    static boolean fetchesEnabled() {
        return SUPPORT.fetchesEnabled();
    }

    /** Ask the relay whether it knows replies (cheap: an empty mailbox). */
    static void probe() {
        fetchMail(PROBE_UUID, List.of(), true, false, 0);
    }

    static CompletableFuture<List<ReplyBooks.ReplyBook>> fetchUnlocked(Collection<Integer> read, String lang,
                                                                     boolean kidSafe) {
        JsonObject body = new JsonObject();
        JsonArray ids = new JsonArray();
        read.stream().sorted((a, b) -> Integer.compare(b, a)).limit(MAX_READ_IDS).forEach(ids::add);
        body.add("read", ids);
        body.addProperty("lang", lang == null ? "" : lang);
        body.addProperty("kidSafe", kidSafe);
        HttpRequest req = HttpRequest.newBuilder(URI.create(DungeonTrain.relayBaseUrl() + "/books/replies/unlocked"))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        return send(req, "unlocked").thenApply(b -> b == null ? null : ReplyBooks.parseResponse(b));
    }

    /**
     * {@code exclude}: this player's own letters they already have or the server already holds
     * ({@link MailExclude}), so the relay skips them and the rest of their mail still comes. {@code kidSafe}
     * and {@code political} (true = political allowed, as on the unlocked route) let a newer relay filter
     * too; the mod filters as well ({@link MailFilter}), so an older relay that ignores them is still safe.
     * {@code afterId} &gt; 0: the previous page's {@code next}, within one pass only; never kept between
     * passes, since a reply can be approved after higher ids exist (a relay that does not page ignores it).
     */
    static CompletableFuture<MailPage> fetchMail(String uuid, List<Integer> exclude, boolean kidSafe,
                                                 boolean politicalAllowed, int afterId) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid);
        JsonArray ids = new JsonArray();
        exclude.stream().limit(MailExclude.MAX).forEach(ids::add);
        body.add("exclude", ids);
        body.addProperty("kidSafe", kidSafe);
        body.addProperty("political", politicalAllowed);
        if (afterId > 0) body.addProperty("afterId", afterId);
        HttpRequest req = HttpRequest.newBuilder(URI.create(DungeonTrain.relayBaseUrl() + "/books/mail"))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        return send(req, "mail").thenApply(b -> b == null ? null
                : new MailPage(ReplyBooks.parseResponse(b), ReplyBooks.nextCursor(b)));
    }

    /**
     * Cheap: has this player's mail changed? Never touches {@link #SUPPORT}: a relay without peek answers
     * 404 here and still knows replies. Null on a network error.
     */
    static CompletableFuture<MailPeek> peekMail(String uuid, boolean kidSafe, boolean politicalAllowed) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid);
        body.addProperty("kidSafe", kidSafe);
        body.addProperty("political", politicalAllowed);
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(DungeonTrain.relayBaseUrl() + "/books/mail/peek"))
                    .timeout(TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                    .build();
            return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).handle((resp, err) -> {
                if (err != null) return null;
                if (resp.statusCode() == 404) return new MailPeek(false, null);
                if (resp.statusCode() / 100 != 2) return null;
                String digest = ReplyBooks.digest(resp.body());
                return digest == null ? new MailPeek(false, null) : new MailPeek(true, digest);
            });
        } catch (Throwable t) {
            return CompletableFuture.completedFuture(null);
        }
    }

    /** The body of an answer in the reply shape, or null (recording what it says about support). */
    private static CompletableFuture<String> send(HttpRequest req, String what) {
        try {
            return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .handle((resp, err) -> {
                        if (err != null) {
                            LOGGER.debug("[DungeonTrain] reply {} fetch failed: {}", what, err.toString());
                            return null;
                        }
                        int code = resp.statusCode();
                        if (code == 404) {
                            SUPPORT.bad();
                            return null;
                        }
                        if (code / 100 != 2) {
                            LOGGER.debug("[DungeonTrain] reply {} fetch -> HTTP {}", what, code);
                            return null;
                        }
                        // Only a relay that answers in the reply shape counts as knowing replies: a
                        // reply uploaded anywhere else would reach every reader's loot ungated.
                        if (!ReplyBooks.hasBooksArray(resp.body())) {
                            SUPPORT.bad();
                            return null;
                        }
                        SUPPORT.good();
                        return resp.body();
                    });
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] reply {} fetch failed to start: {}", what, t.toString());
            return CompletableFuture.completedFuture(null);
        }
    }
}
