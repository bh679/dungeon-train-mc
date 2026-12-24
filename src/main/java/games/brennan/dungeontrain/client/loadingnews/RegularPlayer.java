package games.brennan.dungeontrain.client.loadingnews;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.client.CachedRelayAnswer;

/**
 * Whether this player has played enough to have read the older loading stories long before they were
 * counted ({@code StoryReads}). The relay answers {@code GET /plays/check?uuid=} with
 * {@code {"regular": true|false}}: yes above 60 plays, all time ({@code player-plays.js}).
 *
 * <p>Modelled on {@code PlayerPermissions}: <b>only with network consent</b> (the uuid leaves the
 * machine), asked at most once every ten minutes and never again once credited, and a failed fetch
 * keeps the last answer. With no answer nobody is a regular, and stories count from zero.</p>
 */
public final class RegularPlayer {

    static final long TTL_MS = 10 * 60_000L;

    private static final CachedRelayAnswer<Boolean> REGULAR =
            new CachedRelayAnswer<>("regular player", false, RegularPlayer::parse);

    private RegularPlayer() {}

    /** Whether the relay has said this player is a regular. */
    public static boolean isRegular() {
        return CachedRelayAnswer.consented() && REGULAR.get();
    }

    /** Ask the relay, unless it was asked lately or the answer no longer matters. Off-thread, no callback. */
    public static void refresh() {
        if (!CachedRelayAnswer.consented() || REGULAR.get()) return;
        if (!due(System.currentTimeMillis(), REGULAR.askedAt())) return;
        if (LoadingChangelog.storyReads().state().credited()) return;
        REGULAR.ask(user -> "/plays/check?uuid=" + user.getProfileId().toString().replace("-", ""));
    }

    static boolean due(long now, long askedAt) {
        return askedAt == 0L || now - askedAt >= TTL_MS;
    }

    /** The relay's answer, from its JSON body; null when the body isn't one. */
    static Boolean parse(String body) {
        if (body == null || body.isBlank()) return null;
        JsonElement root = JsonParser.parseString(body);
        if (!root.isJsonObject()) return null;
        JsonObject o = root.getAsJsonObject();
        if (!o.has("regular") || !o.get("regular").isJsonPrimitive()) return null;
        return o.get("regular").getAsBoolean();
    }
}
