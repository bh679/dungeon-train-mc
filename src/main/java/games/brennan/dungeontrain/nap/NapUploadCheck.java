package games.brennan.dungeontrain.nap;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.util.StrictBase64;
import net.minecraft.nbt.CompoundTag;

import java.io.IOException;
import java.util.UUID;

/**
 * A last look at a waiting nap copy ({@code backup.NapBackupUpload}) as it is sent. The copy may have sat on
 * disk for days; the nap file inside it is sealed under this install's key ({@link NapSeal}), so the seal
 * and the details beside it are checked here and the answer goes along as {@code fileCheck}:
 *
 * <ul>
 *   <li>{@code ok}: the seal matches, and so do the nap id, player, slot, save time and Free Play;</li>
 *   <li>{@code unsealed}: no seal to check;</li>
 *   <li>{@code changed}: anything else.</li>
 * </ul>
 *
 * <p>The copy is always sent, whatever the answer: it may be the only one of a real life. The relay tells the
 * admin. Copies stored by older builds hold the same sealed file, so they are checked the same way. Same
 * honest limit as the seal.</p>
 */
public final class NapUploadCheck {

    static final String FIELD = "fileCheck";

    private NapUploadCheck() {}

    /** {@code body} with {@code fileCheck} set; unchanged when it isn't a JSON object. Never throws. */
    public static String mark(String body) {
        try {
            JsonObject upload = JsonParser.parseString(body).getAsJsonObject();
            upload.addProperty(FIELD, check(upload));
            return upload.toString();
        } catch (RuntimeException e) {
            return body;
        }
    }

    private static String check(JsonObject upload) {
        try {
            CompoundTag root = NapSeal.readFile(StrictBase64.decode(upload.get("blob").getAsString()), NapSeal.MAX_OWN_BYTES);
            String slot = upload.get("slot").getAsString();
            NapSeal.Opened opened = NapSeal.open(root, NapSeal.scope(uuid(upload.get("uuid").getAsString()), slot));
            NapSnapshot nap = opened == null ? null : NapSnapshot.fromTag(opened.body());
            if (nap == null || opened.verdict() == NapSeal.Verdict.TAMPERED
                || !nap.napId().equals(uuid(upload.get("napId").getAsString()))
                || nap.savedAtEpochMs() != upload.get("savedAt").getAsLong()
                || nap.cheated() != upload.get("cheated").getAsBoolean()) return "changed";
            return opened.verdict() == NapSeal.Verdict.SEALED ? "ok" : "unsealed";
        } catch (IOException | RuntimeException e) {
            return "changed"; // the game never stores a copy that doesn't read
        }
    }

    private static UUID uuid(String s) {
        String d = s.replace("-", "");
        if (d.length() != 32) throw new IllegalArgumentException("bad uuid");
        return new UUID(Long.parseUnsignedLong(d.substring(0, 16), 16), Long.parseUnsignedLong(d.substring(16), 16));
    }
}
