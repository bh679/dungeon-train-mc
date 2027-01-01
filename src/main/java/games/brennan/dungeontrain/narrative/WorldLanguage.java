package games.brennan.dungeontrain.narrative;

import games.brennan.dungeontrain.discord.WorldInfoReporter;
import games.brennan.dungeontrain.config.ContentMode;
import games.brennan.dungeontrain.event.ContentModeMirror;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.event.PoliticalFilterMirror;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * Resolves the "world language" — the client locale that scopes which player-written content (shared
 * books + narrative series) this world receives from the relay. Both delivery paths ({@code
 * SharedBookPool.rollShared} for chest loot, {@code BookFactory.buildOrRandomForLectern} for lecterns)
 * are world-scoped and deterministic — neither has per-player context — so language is resolved once,
 * at pool-fetch time, from the HOST / primary player and passed to the relay, which returns only
 * content in that language family (falling back to English when the family has none).
 *
 * <p>On a dedicated server the language and the Political Filter come from {@link ServerStoryLanguage}
 * (the owner's settings), never from whoever is online. Everywhere else, host-first:</p>
 * <ol>
 *   <li>The single-player / LAN-host owner ({@link MinecraftServer#getSingleplayerProfile()}), if that
 *       player is online — the common case, where the world language is simply the owner's.</li>
 *   <li>Else (the owner is not in yet) the first online player.</li>
 *   <li>Else (nobody online) {@code ""} — the relay then leaves the pool unfiltered / defaults to
 *       English, and the next refresh re-resolves once a player is on.</li>
 * </ol>
 *
 * <p>Re-resolved on every pool refresh (~30 s), so a player changing their Minecraft language mid-world
 * naturally re-scopes the pool on the next tick. Never throws; any failure yields {@code ""}.</p>
 */
public final class WorldLanguage {

    private WorldLanguage() {}

    /**
     * The host's raw client locale, or a dedicated server's story language (e.g. {@code "en_us"}), or {@code ""} when it cannot
     * be determined. Reuses {@link WorldInfoReporter#clientLanguage(ServerPlayer)} for the per-player read.
     */
    public static String hostLocale(MinecraftServer server) {
        if (server == null) return "";
        try {
            if (server.isDedicatedServer()) return ServerStoryLanguage.language(server);
            ServerPlayer host = resolveHost(server);
            if (host == null) return "";
            return WorldInfoReporter.clientLanguage(host); // "" when unavailable — never throws
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * The host / primary player's dash-stripped UUID (e.g. {@code "0123abcd…"}) for personalising the
     * relay pool fetch to that player's global read history (dp-relay {@code &uuid=}), or {@code ""} when
     * it must not be sent.
     *
     * <p>Gated on the host having granted network consent ({@link NetworkConsentMirror#isGranted}): a
     * player who declined telemetry has no reads recorded on the relay (so personalisation is moot anyway),
     * and their UUID must not be sent. {@code ""} when nobody is online or consent is absent — the caller
     * then omits the param and the relay serves an unpersonalised window, exactly as before. Never throws;
     * any failure yields {@code ""}.</p>
     *
     * <p>Same host as {@link #hostLocale}, except on a dedicated server, where this is still the first
     * player in the list: it only orders the pool by what they have read.
     * Multiplayer non-goal: the pool is a single shared fetch, so it personalises to the host only; other
     * players fall back to their own client-side read set (see {@code SharedBookReadMirror}).</p>
     */
    public static String hostUuidConsented(MinecraftServer server) {
        if (server == null) return "";
        try {
            ServerPlayer host = resolveHost(server);
            if (host == null) return "";
            if (!NetworkConsentMirror.isGranted(host)) return "";
            return host.getUUID().toString().replace("-", "");
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * Whether politically-tagged narrative series should be withheld from this WORLD's lecterns —
     * the host's Political Filter answer, or a dedicated server's {@code politicalFilter} setting.
     *
     * <p>World-scoped, unlike the per-player answer community books get. A narrative lectern locks its
     * resolved letter into the block entity on first interaction and shows that same letter to everyone
     * who opens it afterwards, and series progress lives in world {@code SavedData} — so there is no
     * per-player answer for a lectern to give. Following the host is the same rule the lectern's
     * LANGUAGE already follows ({@link #hostLocale}), which keeps one consistent primary player behind
     * both decisions.</p>
     *
     * <p><b>Known limitation:</b> on a multiplayer server, a player who asked for the filter can still
     * meet a tagged series at a lectern if the host did not. Their chest books are still filtered — that
     * path is genuinely per player.</p>
     *
     * <p>Defaults to {@code false} when nobody is online: with no host there is no answer to apply, and
     * an empty server is serving nobody anyway. Never throws.</p>
     */
    public static boolean hostPoliticalFilter(MinecraftServer server) {
        if (server == null) return false;
        try {
            if (server.isDedicatedServer()) return ServerStoryLanguage.politicalFilter(server);
            ServerPlayer host = resolveHost(server);
            return host != null && PoliticalFilterMirror.isEnabled(host);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * The host / primary player's {@link ContentMode} — the world-scoped half of the Adult / Kid split
     * — or {@code null} when there is no host to ask (nobody online, or anything threw).
     *
     * <p>Content that is world-shared and deterministic (lectern narratives, shared carriages) has no
     * per-player context to resolve against, so it follows the host, exactly as language does. Community
     * books use this too, but only to narrow the relay fetch; the final choice is per-player (see
     * {@link SharedBookSelector}), so a child on an adult's server is still protected.</p>
     *
     * <p><b>Why this returns null rather than a boolean:</b> the two kinds of caller need opposite
     * answers when there is no host, so neither default can live here.</p>
     * <ul>
     *   <li>The book pool fetch must treat "no host" as KID ({@link #hostFetchesKidSafeBooks}). Its
     *       result is CACHED in a world-shared snapshot, so an adult pool fetched during a moment when
     *       nobody happened to be online would still be sitting there for the child who logs in next.</li>
     *   <li>The point-of-use gates must treat "no host" as ADULT ({@link #hostBlocksSharedContent}).
     *       They are evaluated during train generation, which runs before anyone has logged in — and
     *       "no host" there means there is nobody to protect, not that a child is present. Defaulting
     *       those to KID would silently switch shared carriages off for every player.</li>
     * </ul>
     */
    public static ContentMode hostContentMode(MinecraftServer server) {
        if (server == null) return null;
        // A dedicated server has no host: it is the mode its operator set, whoever is online, and the
        // join handshake lets in only players in that mode (event/ServerProfiles).
        if (server.isDedicatedServer()) return games.brennan.dungeontrain.event.ServerProfiles.mode(server);
        try {
            ServerPlayer host = resolveHost(server);
            return host == null ? null : ContentModeMirror.get(host);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Whether a community-book pool fetch must ask the relay for kid-safe books only. Fail-closed: an
     * unresolvable host counts as Kid, because the fetched window is cached and world-shared — see
     * {@link #hostContentMode}.
     */
    public static boolean hostFetchesKidSafeBooks(MinecraftServer server) {
        return hostContentMode(server) != ContentMode.ADULT;
    }

    /**
     * Whether the host's Kid mode blocks world-shared player content (lectern narratives, shared
     * carriages). Requires a host who is ACTUALLY in Kid mode: with nobody online there is no child to
     * protect and these gates run during pre-login world generation — see {@link #hostContentMode}.
     */
    public static boolean hostBlocksSharedContent(MinecraftServer server) {
        return hostContentMode(server) == ContentMode.KID;
    }


    /** Pick the host player (owner if online), else the first online player, else {@code null}. */
    private static ServerPlayer resolveHost(MinecraftServer server) {
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) return null;
        var ownerProfile = server.getSingleplayerProfile();
        if (ownerProfile != null) {
            ServerPlayer owner = server.getPlayerList().getPlayer(ownerProfile.getId());
            if (owner != null) return owner;
        }
        return players.get(0);
    }
}
