package games.brennan.dungeontrain.chest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.backup.PlayerBackupSnapshot;
import games.brennan.dungeontrain.client.VersionInfo;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.net.relay.RelayOutbox;
import games.brennan.dungeontrain.net.relay.SignedRelayDoc;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tells the relay (dp-relay {@code chest-changes.js}) when an Ender Chest changed outside its screen, and holds
 * its answer on whether such a change is undone or only reported. Nothing is sent without internet consent; the
 * same change is told once a session, and no more than {@link #MAX_PER_SESSION} in all. Server thread only, but
 * for {@link #readMode}.
 */
public final class ChestReports {

    public static final String PATH = "/chest/change";
    static final int MAX_PER_SESSION = 20;
    private static final String GUARD_KIND = "chest-guard";

    private static final class Session {
        final Set<String> seen = new HashSet<>();
        /** Waiting for the player's internet consent to be known. */
        final List<String> waiting = new ArrayList<>();
        int count;
    }

    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final Set<UUID> REPORT_ONLY = ConcurrentHashMap.newKeySet();

    private ChestReports() {}

    // ---- the relay's switch ------------------------------------------------------------------------

    /** The signed {@code chestGuard} of a {@code /hacks/outcomes} answer: true for report only. Empty when there is none. */
    public static Optional<Boolean> readMode(String body, UUID player, long now) {
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            if (!root.has("chestGuard")) return Optional.empty();
            return SignedRelayDoc.read(root.getAsJsonObject("chestGuard"), GUARD_KIND, hex(player), now)
                .map(doc -> "report".equals(doc.get("mode").getAsString()));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    public static void setReportOnly(UUID player, boolean reportOnly) {
        if (reportOnly) REPORT_ONLY.add(player);
        else REPORT_ONLY.remove(player);
    }

    static boolean reportOnly(UUID player) {
        return REPORT_ONLY.contains(player);
    }

    // ---- what changed ------------------------------------------------------------------------------

    /** A change in a running game. True the first time this one is seen this session. */
    static boolean changed(ServerPlayer player, String slot, String why, boolean undone,
                           List<ChestDiff.Placed> added, List<ChestDiff.Placed> removed) {
        ListTag in = ChestUndone.tag(added, player.registryAccess()), out = ChestUndone.tag(removed, player.registryAccess());
        JsonObject body = body(player, "undone", slot, why, in, out);
        body.addProperty("mode", undone ? "undo" : "report");
        return add(player, slot + ChestSeal.fingerprint(in) + ChestSeal.fingerprint(out), body);
    }

    /** {@code slot} of the chest file was not what the game last wrote; {@code found} is what it holds. */
    static void fileChanged(ServerPlayer player, String slot, ListTag found) {
        add(player, "file" + slot, body(player, "file", slot, "login", found, new ListTag()));
    }

    private static JsonObject body(ServerPlayer player, String kind, String slot, String why, ListTag added, ListTag removed) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", hex(player.getUUID()));
        body.addProperty("name", player.getGameProfile().getName());
        body.addProperty("kind", kind);
        body.addProperty("slot", slot);
        body.addProperty("why", why);
        body.addProperty("modVersion", VersionInfo.VERSION);
        body.add("added", stacks(added));
        body.add("removed", stacks(removed));
        return body;
    }

    private static JsonArray stacks(ListTag saved) {
        return PlayerBackupSnapshot.stacksFromSavedList(saved);
    }

    private static boolean add(ServerPlayer player, String key, JsonObject body) {
        Session s = SESSIONS.computeIfAbsent(player.getUUID(), id -> new Session());
        if (!s.seen.add(key)) return false;
        if (s.count++ < MAX_PER_SESSION) s.waiting.add(body.toString());
        return true;
    }

    /** Send what is waiting, once {@code player}'s internet consent allows it. */
    static void send(ServerPlayer player) {
        Session s = SESSIONS.get(player.getUUID());
        if (s == null || s.waiting.isEmpty() || !allowed(player)) return;
        for (String body : s.waiting) RelayOutbox.get().enqueue(PATH, body, player.getUUID());
        s.waiting.clear();
    }

    private static boolean allowed(ServerPlayer player) {
        return player.server.isDedicatedServer() || NetworkConsentMirror.isGranted(player);
    }

    static void forget(UUID player) {
        SESSIONS.remove(player);
        REPORT_ONLY.remove(player);
    }

    static void clear() {
        SESSIONS.clear();
        REPORT_ONLY.clear();
    }

    private static String hex(UUID player) {
        return player.toString().replace("-", "");
    }
}
