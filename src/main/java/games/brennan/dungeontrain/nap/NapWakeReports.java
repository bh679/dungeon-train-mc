package games.brennan.dungeontrain.nap;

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
 * { "v": 1, "uuid", "napId", "slot", "wokeAt", "modVersion" }
 * </pre>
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
        report(PlayerBackupSpool.napWakes(), owner, slot, nap.napId(), System.currentTimeMillis());
    }

    static void report(PlayerBackupSpool spool, UUID owner, String slot, UUID napId, long wokeAt) {
        if (NapSlot.isTest(slot)) return; // Test mode is off the record
        spool.submit(napId, () -> body(owner, slot, napId, wokeAt));
    }

    static String body(UUID owner, String slot, UUID napId, long wokeAt) {
        JsonObject o = new JsonObject();
        o.addProperty("v", SCHEMA);
        o.addProperty("uuid", owner.toString().replace("-", ""));
        o.addProperty("napId", napId.toString());
        o.addProperty("slot", slot);
        o.addProperty("wokeAt", wokeAt);
        o.addProperty("modVersion", String.valueOf(VersionInfo.VERSION));
        return o.toString();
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
