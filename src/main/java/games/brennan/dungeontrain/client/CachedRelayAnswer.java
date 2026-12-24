package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.relay.RelayConnection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * The relay's last answer to one question about the player of this client, held in memory. A failed or
 * unreadable answer keeps the last one. The owner decides when to ask ({@link #askedAt}) and must ask only
 * with network consent ({@link #consented}): the player's uuid leaves the machine.
 */
public final class CachedRelayAnswer<T> {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final RelayConnection RELAY = new RelayConnection("player checks", Duration.ofSeconds(5));

    private final String label;
    private final Function<String, T> parse;
    private volatile T answer;
    private volatile long askedAt;

    /**
     * @param label  what is asked, for the log
     * @param before the answer until the relay gives one
     * @param parse  reads the relay's body; null (or a throw) when it is no answer
     */
    public CachedRelayAnswer(String label, T before, Function<String, T> parse) {
        this.label = label;
        this.answer = before;
        this.parse = parse;
    }

    public T get() {
        return answer;
    }

    /** When the relay was last asked, or 0 for never (or {@link #forgetAsked}). */
    public long askedAt() {
        return askedAt;
    }

    /** Count as never asked, keeping the answer until a new one comes. */
    public void forgetAsked() {
        askedAt = 0L;
    }

    /** Ask {@code path} (with its query) for this client's player. Off-thread; nothing without a player. */
    public void ask(Function<User, String> path) {
        User user = Minecraft.getInstance().getUser();
        if (user == null || user.getProfileId() == null) return;
        // Stamped at request time: a failed fetch never calls back, so this alone spaces retries.
        askedAt = System.currentTimeMillis();
        fetch(DungeonTrain.relayBaseUrl() + path.apply(user));
    }

    /** Completes, never exceptionally, when the answer (if any) is in. */
    CompletableFuture<Void> fetch(String url) {
        HttpRequest req;
        try {
            req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] {} check failed to start: {}", label, e.toString());
            return CompletableFuture.completedFuture(null);
        }
        return RELAY.sendAsync(req, false).handle((resp, err) -> {
            if (err != null || resp.statusCode() / 100 != 2) {
                LOGGER.debug("[DungeonTrain] {} check failed: {}", label, err != null ? err.toString() : "HTTP " + resp.statusCode());
            } else {
                accept(resp.body());
            }
            return null;
        });
    }

    private void accept(String body) {
        try {
            T parsed = parse.apply(body);
            if (parsed != null) answer = parsed;
        } catch (RuntimeException e) {
            LOGGER.debug("[DungeonTrain] {} check parse failed: {}", label, e.toString());
        }
    }

    /** Whether the player allows internet features. */
    public static boolean consented() {
        try {
            return DiscordPresenceClientConfig.isGranted();
        } catch (Throwable t) {
            return false;
        }
    }
}
