package games.brennan.dungeontrain.compat.photo.album;

import io.github.mortuusars.exposure.world.camera.frame.Frame;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

import java.util.Optional;
import java.util.Set;

/**
 * The note a carried photo wears once its picture is kept outside its world ({@link CarriedPhotos}):
 * the picture's hash, and its palette when that is not the default. The photo keeps its own Exposure
 * id; the note only says where the picture can be found again when a world lacks it.
 */
final class KeptPicture {

    /** Frame extra-data key: the kept picture's hash ({@link AlbumImageHash}). */
    static final String HASH_KEY = "dt_kept_picture";
    /** Frame extra-data key: the picture's palette id, when not Exposure's default. */
    static final String PALETTE_KEY = "dt_kept_palette";

    /** How deep a saved tag is searched for notes (a stack in a bundle in a box in a backpack in a nap…). */
    private static final int MAX_DEPTH = 32;

    private KeptPicture() {}

    /** The kept picture's hash, when this photo wears the note. */
    static Optional<String> hash(Frame frame) {
        if (frame == null) return Optional.empty();
        String hash = frame.extraData().getString(HASH_KEY);
        return AlbumImageHash.isHash(hash) ? Optional.of(hash) : Optional.empty();
    }

    /** The palette noted, or empty for the default (or none noted). */
    static Optional<ResourceLocation> palette(Frame frame) {
        if (frame == null) return Optional.empty();
        String palette = frame.extraData().getString(PALETTE_KEY);
        return palette.isEmpty() ? Optional.empty() : Optional.ofNullable(ResourceLocation.tryParse(palette));
    }

    /** {@code frame} wearing the note; itself when it already wears exactly this one. */
    static Frame mark(Frame frame, String hash, ResourceLocation palette, ResourceLocation defaultPalette) {
        String paletteText = palette == null || palette.equals(defaultPalette) ? "" : palette.toString();
        if (hash.equals(frame.extraData().getString(HASH_KEY))
                && paletteText.equals(frame.extraData().getString(PALETTE_KEY))) return frame;
        return frame.toMutable().updateExtraData(data -> {
            data.putString(HASH_KEY, hash);
            if (paletteText.isEmpty()) data.remove(PALETTE_KEY);
            else data.putString(PALETTE_KEY, paletteText);
        }).toImmutable();
    }

    /** Every kept picture's hash named anywhere in {@code tag} (a saved player, inventory or locker). */
    static void collect(Tag tag, Set<String> out) {
        collect(tag, out, 0);
    }

    private static void collect(Tag tag, Set<String> out, int depth) {
        if (tag == null || depth > MAX_DEPTH) return;
        if (tag instanceof CompoundTag compound) {
            for (String key : compound.getAllKeys()) {
                Tag value = compound.get(key);
                if (HASH_KEY.equals(key) && value != null && value.getId() == Tag.TAG_STRING) {
                    String hash = value.getAsString();
                    if (AlbumImageHash.isHash(hash)) out.add(hash);
                } else {
                    collect(value, out, depth + 1);
                }
            }
        } else if (tag instanceof ListTag list) {
            for (Tag element : list) collect(element, out, depth + 1);
        }
    }
}
