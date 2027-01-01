package games.brennan.dungeontrain.nap.party;

import games.brennan.dungeontrain.nap.NapSnapshot;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

import javax.annotation.Nullable;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A saved run as bytes in parts small enough for one packet each way (a client may send 32 KiB at most),
 * and back. Whoever receives them bounds how much it will take.
 */
public final class RunParts {

    public static final int PART_BYTES = 30_000;
    /** The largest run sent, compressed. */
    public static final int MAX_BYTES = 8 * 1024 * 1024;
    /** What a run may unpack to. */
    private static final long MAX_HEAP = 64L * 1024 * 1024;

    private RunParts() {}

    public static List<byte[]> split(NapSnapshot nap) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(nap.toTag(), out);
        byte[] all = out.toByteArray();
        if (all.length > MAX_BYTES) throw new IOException("run too big to send: " + all.length + " bytes");
        List<byte[]> parts = new ArrayList<>();
        for (int from = 0; from < all.length; from += PART_BYTES) {
            parts.add(Arrays.copyOfRange(all, from, Math.min(all.length, from + PART_BYTES)));
        }
        return parts;
    }

    /** Parts on their way in. */
    public static final class Incoming {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        /** False once more has arrived than any run needs: drop it. */
        public boolean add(byte[] part) {
            if (bytes.size() + part.length > MAX_BYTES) return false;
            bytes.writeBytes(part);
            return true;
        }

        /** The run, or null when what arrived is not one. */
        @Nullable
        public NapSnapshot finish() {
            try {
                CompoundTag tag = NbtIo.readCompressed(new ByteArrayInputStream(bytes.toByteArray()),
                    NbtAccounter.create(MAX_HEAP));
                return NapSnapshot.fromTag(tag);
            } catch (IOException | RuntimeException e) {
                return null;
            }
        }
    }
}
