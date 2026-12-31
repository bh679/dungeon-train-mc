package games.brennan.dungeontrain.nap.party;

import games.brennan.dungeontrain.nap.NapSnapshot;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The host's signature on a run handed to a guest, so a run that comes back changed is refused. HMAC-SHA256
 * under a key only the host's save holds, over the player, the run id and everything the save keeps.
 *
 * <p>NBT compounds have no order, so the save is written with its keys sorted first: the same run gives the
 * same bytes however often it has been read and written since.</p>
 */
public final class RunSignature {

    private static final String ALGORITHM = "HmacSHA256";
    public static final int KEY_BYTES = 32;
    /** Not part of what is signed: the party tag itself, and the two marks the guest's own store adds. */
    private static final List<String> UNSIGNED = List.of(NapSnapshot.TAG_PARTY, "wakeLevelId", "napLedger");

    private RunSignature() {}

    public static byte[] newKey() {
        byte[] key = new byte[KEY_BYTES];
        new SecureRandom().nextBytes(key);
        return key;
    }

    /** {@code nap} as {@code player}'s run in {@code guest}'s world, signed; empty when signing is unavailable. */
    public static Optional<NapSnapshot> sign(byte[] key, UUID player, NapSnapshot nap, NapParty.Guest guest) {
        byte[] mac = mac(key, player, nap, guest);
        return mac.length == 0 ? Optional.empty() : Optional.of(nap.withParty(guest.signed(mac)));
    }

    /** Is {@code nap} exactly the run {@code key}'s holder signed for {@code player}? */
    public static boolean matches(byte[] key, UUID player, NapSnapshot nap) {
        if (!(nap.party() instanceof NapParty.Guest guest)) return false;
        byte[] expected = mac(key, player, nap, guest);
        return expected.length > 0 && MessageDigest.isEqual(expected, guest.signature());
    }

    private static byte[] mac(byte[] key, UUID player, NapSnapshot nap, NapParty.Guest guest) {
        try {
            CompoundTag body = nap.toTag();
            UNSIGNED.forEach(body::remove);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF(player.toString());
            out.writeUTF(guest.runId().toString());
            writeText(out, guest.hostName());
            writeText(out, guest.worldId());
            writeSorted(body, out);
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(new SecretKeySpec(key, ALGORITHM));
            return mac.doFinal(bytes.toByteArray());
        } catch (GeneralSecurityException | IOException | IllegalArgumentException e) {
            return new byte[0];
        }
    }

    private static void writeText(DataOutputStream out, String text) throws IOException {
        byte[] utf = text.getBytes(StandardCharsets.UTF_8);
        out.writeInt(utf.length);
        out.write(utf);
    }

    private static void writeSorted(Tag tag, DataOutputStream out) throws IOException {
        out.writeByte(tag.getId());
        if (tag instanceof CompoundTag compound) {
            List<String> keys = compound.getAllKeys().stream().sorted().toList();
            out.writeInt(keys.size());
            for (String key : keys) {
                writeText(out, key);
                writeSorted(compound.get(key), out);
            }
        } else if (tag instanceof ListTag list) {
            out.writeInt(list.size());
            for (Tag entry : list) writeSorted(entry, out);
        } else {
            tag.write(out);
        }
    }
}
