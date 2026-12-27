package games.brennan.dungeontrain.backup;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.data.SealedJson;
import org.slf4j.Logger;

import java.util.UUID;

/**
 * The seal on a waiting player backup, and a last look at it as it is sent. A backup may sit on disk for
 * days, so {@link #seal} signs the whole body under this install's key ({@link SealedJson}) as it is
 * stored, and {@link #mark} says with {@code fileCheck} whether it still is what the game stored:
 *
 * <ul>
 *   <li>{@code ok}: the seal matches;</li>
 *   <li>{@code unsealed}: no seal to check (an older build stored it, or it was taken out);</li>
 *   <li>{@code changed}: the seal doesn't match.</li>
 * </ul>
 *
 * <p>The copy is always sent, whatever the answer: it may be the only one of a player's items. The relay
 * tells the admin. The seal is one more field of the body, not a wrapper, so a build without this class can
 * still send the file. Same honest limit as the seal: it notices hand edits, not someone who reads this.</p>
 */
final class PlayerBackupCheck {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final String FIELD = "fileCheck";
    private static final String SEAL = "seal";
    private static final String STORE = "player-backup";

    private PlayerBackupCheck() {}

    /** {@code body} with its {@code seal}; unchanged when it can't be sealed, as losing the backup would be worse. */
    static String seal(UUID player, String body) {
        if (body == null) return null;
        try {
            JsonObject sealed = SealedJson.seal(JsonParser.parseString(body).getAsJsonObject(), scope(player), false);
            return sealed.get(SEAL).getAsString().isEmpty() ? body : sealed.toString();
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Player backup for {} stored without a seal: {}", player, e.toString());
            return body;
        }
    }

    /** {@code body} with {@code fileCheck} set and its seal left out; unchanged when it isn't a JSON object. Never throws. */
    static String mark(String body) {
        try {
            JsonObject upload = JsonParser.parseString(body).getAsJsonObject();
            String found = check(upload);
            upload.remove(SEAL);
            upload.addProperty(FIELD, found);
            return upload.toString();
        } catch (RuntimeException e) {
            return body;
        }
    }

    private static String check(JsonObject upload) {
        if (!upload.has(SEAL)) return "unsealed";
        try {
            SealedJson.Verdict verdict = SealedJson.verify(upload, scope(uuid(upload.get("uuid").getAsString())));
            if (verdict.unsealed()) return "unsealed";
            return verdict.verified() ? "ok" : "changed";
        } catch (RuntimeException e) {
            return "changed"; // the game never stores a sealed copy without a readable player
        }
    }

    private static String scope(UUID player) {
        return SealedJson.scope(STORE, player, "waiting");
    }

    private static UUID uuid(String noDashes) {
        if (noDashes.length() != 32) throw new IllegalArgumentException("bad uuid");
        return new UUID(Long.parseUnsignedLong(noDashes.substring(0, 16), 16), Long.parseUnsignedLong(noDashes.substring(16), 16));
    }
}
