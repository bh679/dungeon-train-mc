package games.brennan.dungeontrain.nap;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Puts a backed-up nap (the relay's copy of a nap file, {@code backup.NapBackupUpload}) back as its slot's
 * waiting nap, after an admin chose to restore it ({@code net.relay.NapRestoreClient}).
 *
 * <p>The file was sealed on the install that saved it, so its seal can't match here: the relay's signed
 * document (napId, slot, sha256) vouches for it instead, and {@link #apply} re-seals it under this
 * install's key through {@link NapStore#save}. The nap keeps its napId, so the nap list still stops it
 * waking twice on this install.</p>
 *
 * <p>Refused, before anything is written: a file that isn't the signed one, a nap that already woke here,
 * a slot that holds a nap, or a nap whose own world is still on disk (its life is still there).</p>
 */
public final class NapRestore {

    /** Why a restore was refused; {@link #code()} is what the relay records. */
    public enum Refusal {
        BAD_FILE, SHA_MISMATCH, ALREADY_WOKEN, SLOT_TAKEN, RUN_IN_PROGRESS;

        public String code() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** A nap ready to be written into {@code slot}. */
    public record Prepared(UUID player, String slot, NapSnapshot nap) {}

    /** Either a {@link Prepared} nap or the reason it was refused. */
    public record Outcome(Prepared prepared, Refusal refusal) {
        static Outcome refused(Refusal r) {
            return new Outcome(null, r);
        }
    }

    private NapRestore() {}

    /**
     * Checks a restored file against what the relay signed and against this install. Writes nothing.
     *
     * @param slot        the slot the nap was saved in (signed)
     * @param freePlay    wake it as Free Play (signed; a nap saved as Free Play stays Free Play)
     * @param worldExists whether a save folder of that name is still on disk
     */
    public static Outcome prepare(NapStore store, UUID player, String slot, UUID napId, boolean freePlay,
                                  byte[] file, String sha256, Predicate<String> worldExists) {
        if (file == null || sha256 == null || !sha256(file).equalsIgnoreCase(sha256)) {
            return Outcome.refused(Refusal.SHA_MISMATCH);
        }
        NapSnapshot nap = read(file);
        if (nap == null || !nap.napId().equals(napId) || nap.bound()) return Outcome.refused(Refusal.BAD_FILE);
        try {
            store.fileFor(player, slot);
        } catch (IllegalArgumentException | NullPointerException e) {
            return Outcome.refused(Refusal.BAD_FILE);
        }
        if (freePlay) nap = nap.asFreePlay();
        String target = nap.cheated() ? "freeplay" + slot.substring(slot.indexOf('-')) : slot;
        if (!NapSlot.matches(target, nap)) return Outcome.refused(Refusal.BAD_FILE);
        try {
            if (store.hasWoken(nap.napId())) return Outcome.refused(Refusal.ALREADY_WOKEN);
        } catch (IOException e) {
            return Outcome.refused(Refusal.BAD_FILE);
        }
        if (store.hasFile(player, target) && !holdsSameUnwakeableNap(store, player, target, nap.napId())) {
            return Outcome.refused(Refusal.SLOT_TAKEN);
        }
        if (!nap.levelId().isEmpty() && worldExists.test(nap.levelId())) return Outcome.refused(Refusal.RUN_IN_PROGRESS);
        return new Outcome(new Prepared(player, target, nap), null);
    }

    /**
     * Whether the slot's file is this very nap, but one that can't wake here: copied in from another
     * computer, or its seal no longer checks out. That is the lost nap the restore is for, so the restore
     * may replace it. A nap that can still wake, or any other nap, keeps the slot.
     */
    static boolean holdsSameUnwakeableNap(NapStore store, UUID player, String slot, UUID napId) {
        if (store.loadChecked(player, slot).isPresent()) return false;
        try {
            NapSnapshot there = read(java.nio.file.Files.readAllBytes(store.fileFor(player, slot)));
            return there != null && there.napId().equals(napId);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** Writes a prepared nap as its slot's waiting nap, sealed under this install's key. */
    public static void apply(NapStore store, Prepared p) throws IOException {
        store.save(p.player(), p.slot(), p.nap());
    }

    /** The nap in a nap file's bytes, ignoring the seal; null when it holds none. */
    static NapSnapshot read(byte[] file) {
        try {
            CompoundTag root = NbtIo.readCompressed(new ByteArrayInputStream(file), NbtAccounter.unlimitedHeap());
            CompoundTag body = NapSeal.bodyIgnoringSeal(root);
            return body == null ? null : NapSnapshot.fromTag(body);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Lowercase hex SHA-256, as the relay signs it. */
    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
