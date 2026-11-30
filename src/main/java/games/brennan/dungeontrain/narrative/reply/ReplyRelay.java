package games.brennan.dungeontrain.narrative.reply;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import org.slf4j.Logger;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The relay's two reply endpoints, off-thread and no-throw:
 * <ul>
 *   <li>{@code POST /books/replies/unlocked} — replies whose book-before-them a player has read.
 *       Carries only public pool ids, never who is asking.</li>
 *   <li>{@code GET /books/mail?uuid=} — replies to books a player wrote. Only ever called for a player
 *       who gave network consent.</li>
 * </ul>
 *
 * <p>{@link #supported()} is learned from the first answer: a relay too old to know replies answers 404,
 * and then the mod uploads no replies at all (a reply sent there would land in the open pool with no
 * chain gate). Unknown until the first probe, which also reads as unsupported.</p>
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

    private static volatile Boolean supported = null;

    private ReplyRelay() {}

    /** Whether the relay stores reply chains. False until a probe or fetch has said so. */
    public static boolean supported() {
        return Boolean.TRUE.equals(supported);
    }

    static boolean probed() {
        return supported != null;
    }

    /** Ask the relay once whether it knows replies (cheap: an empty mailbox). */
    static void probe() {
        fetchMail(PROBE_UUID);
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
        return send(req, "unlocked");
    }

    static CompletableFuture<List<ReplyBooks.ReplyBook>> fetchMail(String uuid) {
        String url = DungeonTrain.relayBaseUrl() + "/books/mail?uuid="
                + URLEncoder.encode(uuid, StandardCharsets.UTF_8);
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(TIMEOUT)
                .header("Accept", "application/json")
                .GET()
                .build();
        return send(req, "mail");
    }

    private static CompletableFuture<List<ReplyBooks.ReplyBook>> send(HttpRequest req, String what) {
        try {
            return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                    .handle((resp, err) -> {
                        if (err != null) {
                            LOGGER.debug("[DungeonTrain] reply {} fetch failed: {}", what, err.toString());
                            return null;
                        }
                        int code = resp.statusCode();
                        if (code == 404) {
                            supported = Boolean.FALSE;
                            return null;
                        }
                        if (code / 100 != 2) {
                            LOGGER.debug("[DungeonTrain] reply {} fetch -> HTTP {}", what, code);
                            return null;
                        }
                        supported = Boolean.TRUE;
                        return ReplyBooks.parseResponse(resp.body());
                    });
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] reply {} fetch failed to start: {}", what, t.toString());
            return CompletableFuture.completedFuture(null);
        }
    }
}
