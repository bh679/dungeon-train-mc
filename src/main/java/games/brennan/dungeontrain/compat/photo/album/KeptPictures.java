package games.brennan.dungeontrain.compat.photo.album;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.Optional;
import java.util.TreeSet;

/**
 * Which kept pictures the photos inside a saved tag show ({@link TributePhotos} settles them so), and their
 * bytes. Reads tags and files only, no Exposure class, so it runs on any thread and in tests.
 */
public final class KeptPictures {

    private static final String FRAME = "exposure:photograph_frame";

    /**
     * @param hashes  the kept pictures the photos show, sorted
     * @param unknown photos that name a picture only their own world held, from before pictures were kept
     */
    public record Found(TreeSet<String> hashes, int unknown) {}

    private KeptPictures() {}

    /** Every photo anywhere in {@code tag}, in chests and boxes too. */
    public static Found in(Tag tag) {
        TreeSet<String> hashes = new TreeSet<>();
        return new Found(hashes, collect(tag, hashes));
    }

    /** The PNG kept under {@code hash}, if this computer has it. */
    public static Optional<byte[]> png(String hash) {
        return StashPhotoStore.get().image(hash).or(() -> StashPhotoStore.carried().image(hash));
    }

    /** Keep {@code png} under {@code hash}, as a photo saved on this computer is. False when it was not. */
    public static boolean keep(String hash, byte[] png) {
        return StashPhotoStore.get().put(hash, png);
    }

    private static int collect(Tag tag, TreeSet<String> hashes) {
        int unknown = 0;
        if (tag instanceof ListTag list) {
            for (Tag child : list) unknown += collect(child, hashes);
        } else if (tag instanceof CompoundTag compound) {
            for (String key : compound.getAllKeys()) {
                Tag child = compound.get(key);
                if (!FRAME.equals(key)) {
                    unknown += collect(child, hashes);
                } else if (!addHash(child, hashes)) {
                    unknown++;
                }
            }
        }
        return unknown;
    }

    /** Add the kept picture a photo's frame names, wherever in it the id is written; whether there was one. */
    private static boolean addHash(Tag tag, TreeSet<String> hashes) {
        if (tag instanceof StringTag text) {
            String s = text.getAsString();
            if (!s.startsWith(AlbumImageHash.EXPOSURE_ID_PREFIX)) return false;
            String hash = s.substring(AlbumImageHash.EXPOSURE_ID_PREFIX.length());
            if (!AlbumImageHash.isHash(hash)) return false;
            hashes.add(hash);
            return true;
        }
        if (!(tag instanceof CompoundTag compound)) return false;
        boolean any = false;
        for (String key : compound.getAllKeys()) any |= addHash(compound.get(key), hashes);
        return any;
    }
}
