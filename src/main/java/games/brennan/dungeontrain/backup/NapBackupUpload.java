package games.brennan.dungeontrain.backup;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.data.InstallTag;
import games.brennan.dungeontrain.nap.NapSlot;
import games.brennan.dungeontrain.nap.NapSnapshot;
import org.slf4j.Logger;

import java.util.Base64;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Sends a copy of each nap to the relay's {@code POST /backup/nap} (dp-relay {@code nap-backups.js}), so a
 * lost nap file still leaves a copy someone can look at.
 *
 * <pre>
 * { "v": 1, "uuid", "name", "slot", "napId", "savedAt", "modVersion", "cheated",
 *   "trigger": "nap"|"crash_nap", "blob": "&lt;base64 of the .dat file, byte for byte&gt;", "tag" }
 * </pre>
 *
 * <p>{@code tag} names this computer ({@link InstallTag}), so the relay knows which one holds the nap
 * ({@code net.relay.NapFollowClient}).</p>
 *
 * <p>The blob is exactly the sealed file {@code NapStore} wrote and nothing else: never the install key
 * or the applied list. The relay offers it to admins as a download only. It is a record, not a restore:
 * a copy put back by hand does not wake, because the nap list only wakes the nap it registered
 * ({@code NapStoreTest#copiedFileIntoFreshInstallIsRefused}). Bringing one back would need a flow that
 * re-registers it, which does not exist yet; that is also why it can't wake a life twice.</p>
 *
 * <p>Only with internet consent, decided by the caller ({@link #onSaved} with {@code consented} false
 * sends nothing). The upload goes through {@link PlayerBackupSpool#naps()}: written to disk first, sent
 * off-thread, and kept on disk until the relay has it, so a nap taken offline or as the game closes goes
 * up later (the next world start drains it). As it is sent, {@link games.brennan.dungeontrain.nap.NapUploadCheck}
 * adds {@code fileCheck}: whether the copy still is what the game stored.</p>
 */
public final class NapBackupUpload {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final int SCHEMA = 1;
    /** The relay refuses a .dat over 2 MiB; such a nap is left out rather than retried forever. */
    static final int MAX_FILE_BYTES = 2 * 1024 * 1024;

    public static final String TRIGGER_NAP = "nap";
    public static final String TRIGGER_CRASH_NAP = "crash_nap";

    private NapBackupUpload() {}

    /**
     * What {@code NapStore.save} hands the saved file to: with consent, a callback that backs it up;
     * without, one that does nothing.
     */
    public static Consumer<byte[]> onSaved(boolean consented, UUID player, String name, String slot,
                                           NapSnapshot nap, String trigger) {
        if (!consented) return bytes -> { };
        return bytes -> submit(PlayerBackupSpool.naps(), player, name, slot, nap, trigger, bytes);
    }

    static void submit(PlayerBackupSpool spool, UUID player, String name, String slot, NapSnapshot nap,
                       String trigger, byte[] file) {
        if (NapSlot.isTest(slot)) return; // Test mode is off the record
        if (file.length > MAX_FILE_BYTES) {
            LOGGER.warn("[DungeonTrain] Nap {} not backed up to the relay: {} bytes is over the {} byte limit",
                nap.napId(), file.length, MAX_FILE_BYTES);
            return;
        }
        // Keyed by napId: each nap is its own spool file, never replaced by the player's next one.
        spool.submit(nap.napId(), () -> body(player, name, slot, nap, trigger, file, InstallTag.get().orElse(null)));
    }

    /** The upload body. Pure; package-private for tests. */
    static String body(UUID player, String name, String slot, NapSnapshot nap, String trigger, byte[] file) {
        return body(player, name, slot, nap, trigger, file, null);
    }

    /** As above with this computer's {@code tag}, when it has one. Pure. */
    static String body(UUID player, String name, String slot, NapSnapshot nap, String trigger, byte[] file, String tag) {
        JsonObject o = new JsonObject();
        o.addProperty("v", SCHEMA);
        o.addProperty("uuid", player.toString().replace("-", ""));
        if (name != null && !name.isEmpty()) o.addProperty("name", name);
        o.addProperty("slot", slot);
        o.addProperty("napId", nap.napId().toString());
        o.addProperty("savedAt", nap.savedAtEpochMs());
        if (nap.modVersion() != null) o.addProperty("modVersion", nap.modVersion());
        o.addProperty("cheated", nap.cheated());
        o.addProperty("trigger", trigger);
        o.addProperty("blob", Base64.getEncoder().encodeToString(file));
        if (tag != null) o.addProperty("tag", tag);
        return o.toString();
    }
}
