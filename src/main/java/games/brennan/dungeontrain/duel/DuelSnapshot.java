package games.brennan.dungeontrain.duel;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import games.brennan.dungeontrain.util.StrictBase64;

/**
 * Decodes the reincarnation pool's wire snapshot — standard base64 of gzip-compressed NBT, the
 * PlayerMob entity's own save data — into the {@link CompoundTag} PlayerMob embodies with
 * {@code applyCustomData}. Discord Presence owns the same codec for random remote echoes, but keeps
 * it package-private; a Duel Note needs only this one direction, so it lives here.
 */
public final class DuelSnapshot {

    /** Decoded NBT budget: a real echo snapshot inflates to tens of KB, so 2 MB is generous. */
    private static final long MAX_NBT_BYTES = 2L * 1024 * 1024;

    private DuelSnapshot() {}

    /** The snapshot as NBT, or {@code null} when it is blank or undecodable. Never throws. */
    public static CompoundTag decode(String base64Gzip) {
        if (base64Gzip == null || base64Gzip.isBlank()) return null;
        try {
            byte[] gz = StrictBase64.decode(base64Gzip.trim());
            return NbtIo.readCompressed(new ByteArrayInputStream(gz), NbtAccounter.create(MAX_NBT_BYTES));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
