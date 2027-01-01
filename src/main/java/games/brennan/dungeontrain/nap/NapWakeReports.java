package games.brennan.dungeontrain.nap;

import games.brennan.dungeontrain.data.InstallTag;
import games.brennan.dungeontrain.net.relay.SignedRelayDoc;
import java.util.Optional;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.backup.PlayerBackupSpool;
import games.brennan.dungeontrain.client.VersionInfo;

import java.util.UUID;
import java.util.function.Predicate;

/**
 * Tells the relay that a nap woke ({@code POST /nap-wake}, dp-relay {@code nap-wakes.js}), so an admin putting
 * a lost nap back can see it was already used.
 *
 * <pre>
 * { "v": 1, "uuid", "napId", "slot", "wokeAt", "modVersion", "tag" }
 * </pre>
 *
 * <p>{@code tag} names this computer ({@link InstallTag}). When the nap had been handed to another computer
 * (it woke here from an old copy, offline), the relay's answer says so in a signed {@code nap-wake-moved}
 * document and {@link #answered} notes it, so that run becomes Free Play ({@link NapMovedWake}).</p>
 *
 * <p>Every wake is noted on this computer, in {@link PlayerBackupSpool#napWakes()}, but leaves it only while
 * that player's internet features are on ({@link #mayGo}). One noted while they were off goes if they are
 * turned on later. It is kept until the relay has it, with no age limit.</p>
 */
public final class NapWakeReports {

    static final int SCHEMA = 1;

    private NapWakeReports() {}

    /** {@code nap} has just been used up by {@code owner}. */
    static void woke(UUID owner, String slot, NapSnapshot nap) {
        try {
            if (!NapSlot.isTest(slot)) NapWakeOrigins.local().noteWoke(nap.napId(), owner, nap.wakeLevelId());
        } catch (RuntimeException e) {
            // The report below still goes: the relay flags a moved nap for an admin either way.
        }
        report(PlayerBackupSpool.napWakes(), owner, slot, nap.napId(), System.currentTimeMillis());
    }

    /** {@code owner}'s run has just woken in a friend's world: their own game reports it. */
    public static void wokeElsewhere(UUID owner, String slot, NapSnapshot nap) {
        report(PlayerBackupSpool.napWakes(), owner, slot, nap.napId(), System.currentTimeMillis());
    }

    static void report(PlayerBackupSpool spool, UUID owner, String slot, UUID napId, long wokeAt) {
        if (NapSlot.isTest(slot)) return; // Test mode is off the record
        spool.submit(napId, () -> body(owner, slot, napId, wokeAt, InstallTag.get().orElse(null)));
    }

    static String body(UUID owner, String slot, UUID napId, long wokeAt) {
        return body(owner, slot, napId, wokeAt, null);
    }

    /** As above with this computer's {@code tag}, when it has one. Pure. */
    static String body(UUID owner, String slot, UUID napId, long wokeAt, String tag) {
        JsonObject o = new JsonObject();
        o.addProperty("v", SCHEMA);
        o.addProperty("uuid", owner.toString().replace("-", ""));
        o.addProperty("napId", napId.toString());
        o.addProperty("slot", slot);
        o.addProperty("wokeAt", wokeAt);
        o.addProperty("modVersion", String.valueOf(VersionInfo.VERSION));
        if (tag != null) o.addProperty("tag", tag);
        return o.toString();
    }

    /** The relay took report {@code sent} and answered {@code answer}. Called off-thread; never throws. */
    public static void answered(String sent, String answer) {
        movedNap(sent, answer, System.currentTimeMillis(), null).ifPresent(napId -> NapWakeOrigins.local().markMoved(napId));
    }

    /**
     * The nap a relay-signed answer says woke here after it had moved to another computer: only when the
     * document is signed for the report's player and names the report's own nap. {@code key} null means the
     * relay's real key (and a dev build's test key). Pure.
     */
    static Optional<UUID> movedNap(String sent, String answer, long nowMs, java.security.PublicKey key) {
        try {
            JsonObject report = JsonParser.parseString(sent).getAsJsonObject();
            JsonObject reply = JsonParser.parseString(answer).getAsJsonObject();
            String uuid = report.get("uuid").getAsString();
            String napId = report.get("napId").getAsString().replace("-", "");
            Optional<JsonObject> doc = SignedRelayDoc.readWith(reply, "nap-wake-moved", uuid, nowMs, key);
            if (doc.isEmpty() || !napId.equals(doc.get().get("napId").getAsString())) return Optional.empty();
            return Optional.of(UUID.fromString(report.get("napId").getAsString()));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** Whether the player a waiting report is about allows internet features right now. */
    public static boolean mayGo(String body, Predicate<UUID> granted) {
        try {
            String d = JsonParser.parseString(body).getAsJsonObject().get("uuid").getAsString();
            if (d.length() != 32) return false;
            return granted.test(new UUID(Long.parseUnsignedLong(d.substring(0, 16), 16),
                Long.parseUnsignedLong(d.substring(16), 16)));
        } catch (RuntimeException e) {
            return false;
        }
    }
}
