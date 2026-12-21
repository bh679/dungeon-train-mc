package games.brennan.dungeontrain.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import org.slf4j.Logger;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Extras the relay allows this one player ({@code player-permissions.js}), ticked on their page of the
 * dashboard. The relay answers {@code GET /permissions/check?uuid=} with {@code {"permissions": ["…"]}}.
 *
 * <p>Modelled on {@code PerkTesterStatus}: <b>only with network consent</b> (the uuid leaves the machine),
 * asked at most once every ten minutes, and a failed fetch keeps the last answer. With no answer nothing is
 * allowed, so an older relay, or no network, allows nobody anything.</p>
 */
public final class PlayerPermissions {

    /** The cog on the title screen that opens the list of save files ({@code DevQuickWorldHandler}). */
    public static final String SAVE_LIST = "save_list";

    private static final Logger LOGGER = LogUtils.getLogger();

    static final long TTL_MS = 10 * 60_000L;

    /** Dev builds only: {@code -Ddungeontrain.permissions=save_list} (comma list) answers without asking. */
    private static final String DEV_OVERRIDE_PROPERTY = "dungeontrain.permissions";

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private static volatile Set<String> allowed = Set.of();
    private static volatile long fetchedAt = 0L;

    private PlayerPermissions() {}

    /** Whether the relay has said this player may use {@code permission}. */
    public static boolean has(String permission) {
        Set<String> forced = devOverride();
        if (forced != null) return forced.contains(permission);
        return consented() && allowed.contains(permission);
    }

    /** Ask the relay if the answer is older than ten minutes (or missing). Off-thread, no callback. */
    public static void refresh() {
        if (devOverride() != null || !consented()) return;
        long now = System.currentTimeMillis();
        if (!due(now, fetchedAt)) return;
        User user = Minecraft.getInstance().getUser();
        if (user == null || user.getProfileId() == null) return;
        // Stamped at request time: a failed fetch never calls back, so this alone spaces retries.
        fetchedAt = now;
        fetch(user.getProfileId());
    }

    static boolean due(long now, long fetchedAt) {
        return fetchedAt == 0L || now - fetchedAt >= TTL_MS;
    }

    /** The relay's answer, from its JSON body; null when the body isn't one. */
    static Set<String> parse(String body) {
        if (body == null || body.isBlank()) return null;
        JsonElement root = JsonParser.parseString(body);
        if (!root.isJsonObject()) return null;
        JsonObject o = root.getAsJsonObject();
        if (!o.has("permissions") || !o.get("permissions").isJsonArray()) return null;
        JsonArray list = o.getAsJsonArray("permissions");
        Set<String> ids = new HashSet<>();
        for (JsonElement id : list) {
            if (id.isJsonPrimitive()) ids.add(id.getAsString());
        }
        return Set.copyOf(ids);
    }

    private static void fetch(UUID uuid) {
        try {
            String url = DungeonTrain.relayBaseUrl() + "/permissions/check?uuid=" + uuid.toString().replace("-", "");
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((resp, err) -> {
                try {
                    if (err != null || resp.statusCode() / 100 != 2) {
                        LOGGER.debug("[DungeonTrain] permissions check failed: {}",
                                err != null ? err.toString() : "HTTP " + resp.statusCode());
                        return;
                    }
                    Set<String> answer = parse(resp.body());
                    if (answer != null) allowed = answer;
                } catch (Throwable t) {
                    LOGGER.debug("[DungeonTrain] permissions check parse failed: {}", t.toString());
                }
            });
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] permissions check failed to start: {}", t.toString());
        }
    }

    private static Set<String> devOverride() {
        if (!DungeonTrain.isDevBuild()) return null;
        String v = System.getProperty(DEV_OVERRIDE_PROPERTY);
        return v == null ? null : Set.of(v.trim().split("\\s*,\\s*"));
    }

    private static boolean consented() {
        try {
            return DiscordPresenceClientConfig.isGranted();
        } catch (Throwable t) {
            return false;
        }
    }
}
