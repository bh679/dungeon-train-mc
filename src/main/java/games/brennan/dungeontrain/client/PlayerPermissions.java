package games.brennan.dungeontrain.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.DungeonTrain;

import java.util.HashSet;
import java.util.Set;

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

    static final long TTL_MS = 10 * 60_000L;

    /** Dev builds only: {@code -Ddungeontrain.permissions=save_list} (comma list) answers without asking. */
    private static final String DEV_OVERRIDE_PROPERTY = "dungeontrain.permissions";

    private static final CachedRelayAnswer<Set<String>> ALLOWED =
            new CachedRelayAnswer<>("permissions", Set.of(), PlayerPermissions::parse);

    private PlayerPermissions() {}

    /** Whether the relay has said this player may use {@code permission}. */
    public static boolean has(String permission) {
        Set<String> forced = devOverride();
        if (forced != null) return forced.contains(permission);
        return CachedRelayAnswer.consented() && ALLOWED.get().contains(permission);
    }

    /** Ask the relay if the answer is older than ten minutes (or missing). Off-thread, no callback. */
    public static void refresh() {
        if (devOverride() != null || !CachedRelayAnswer.consented()) return;
        if (!due(System.currentTimeMillis(), ALLOWED.askedAt())) return;
        ALLOWED.ask(user -> "/permissions/check?uuid=" + user.getProfileId().toString().replace("-", ""));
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

    private static Set<String> devOverride() {
        if (!DungeonTrain.isDevBuild()) return null;
        String v = System.getProperty(DEV_OVERRIDE_PROPERTY);
        return v == null ? null : Set.of(v.trim().split("\\s*,\\s*"));
    }
}
