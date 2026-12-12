package games.brennan.dungeontrain.track.variant;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.portal.PortalRoomSizes;
import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * How big each variant of a {@link TrackKind#freeSizeAboveFloor()} kind is, without a
 * {@code ServerLevel} to ask — the one door every caller goes through, whichever free kind it holds.
 *
 * <p>The portal room is delegated, unchanged, to {@link PortalRoomSizes}: its sizes feed
 * {@code PortalRoomSizes.tallestKnown} and through it the twin-lane spacing, so they must never mix
 * with any other kind's. Every other free kind (today the stairs platform) is kept here, keyed by
 * {@code (kind, name)} so two kinds may share a variant name.</p>
 *
 * <p>Same contract as {@link PortalRoomSizes}: a size lives in the template and nowhere else; a name
 * nothing has loaded is measured from its template's {@code size} tag; {@link #pending} is the
 * editor's override until a save {@link #settle}s it; a name with no template is the kind's default
 * footprint.</p>
 */
public final class FreeSizeTemplates {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** A structure template's three-int size list, as vanilla writes it. */
    private static final String TAG_SIZE = "size";
    private static final int AXES = 3;

    private record Key(TrackKind kind, String name) {}

    private static final Map<Key, Vec3i> SIZES = new ConcurrentHashMap<>();
    private static final Map<Key, Vec3i> PENDING = new ConcurrentHashMap<>();
    private static final Set<Key> UNMEASURABLE = ConcurrentHashMap.newKeySet();

    private FreeSizeTemplates() {}

    private static boolean delegated(TrackKind kind) {
        return kind == TrackKind.PORTAL_ROOM;
    }

    /**
     * The size {@code (kind, name)}'s plot and stamp should use, clamped to what the kind allows;
     * {@link TrackKind#dims} for a fixed-size kind.
     */
    public static Vec3i sizeOf(TrackKind kind, String name, CarriageDims dims) {
        if (!kind.freeSizeAboveFloor()) return kind.dims(dims);
        if (delegated(kind)) return PortalRoomSizes.sizeOf(name, dims);
        if (name == null) return kind.dims(dims);
        Key key = new Key(kind, name);
        Vec3i pending = PENDING.get(key);
        if (pending != null) return clamp(kind, pending, dims);
        Vec3i known = SIZES.get(key);
        if (known == null) known = measure(key);
        return known != null ? clamp(kind, known, dims) : kind.dims(dims);
    }

    /** Clamped to the kind's limits, except a 0×0×0 "nothing" variant, which stays empty. */
    private static Vec3i clamp(TrackKind kind, Vec3i size, CarriageDims dims) {
        return size.equals(Vec3i.ZERO) ? Vec3i.ZERO : kind.clampSize(size, dims);
    }

    /** Record the size of a template that was just loaded. */
    public static void observe(TrackKind kind, String name, Vec3i size) {
        if (name == null || size == null || !kind.freeSizeAboveFloor()) return;
        if (delegated(kind)) {
            PortalRoomSizes.observe(name, size);
            return;
        }
        Key key = new Key(kind, name);
        SIZES.put(key, size);
        UNMEASURABLE.remove(key);
    }

    /** Record a size that has just been written to disk. The template is now the authority. */
    public static void settle(TrackKind kind, String name, Vec3i size) {
        if (name == null || size == null || !kind.freeSizeAboveFloor()) return;
        if (delegated(kind)) {
            PortalRoomSizes.settle(name, size);
            return;
        }
        Key key = new Key(kind, name);
        SIZES.put(key, size);
        PENDING.remove(key);
        UNMEASURABLE.remove(key);
    }

    /** Editor override — the plot restamps at this size until the next save bakes it in. */
    public static void pending(TrackKind kind, String name, Vec3i size) {
        if (name == null || size == null || !kind.freeSizeAboveFloor()) return;
        if (delegated(kind)) {
            PortalRoomSizes.pending(name, size);
            return;
        }
        PENDING.put(new Key(kind, name), size);
    }

    /** Whether {@code (kind, name)} has an editor resize no save has baked in yet. */
    public static boolean hasPending(TrackKind kind, String name) {
        if (name == null || !kind.freeSizeAboveFloor()) return false;
        if (delegated(kind)) return PortalRoomSizes.hasPending(name);
        return PENDING.containsKey(new Key(kind, name));
    }

    /** Drop the editor override, leaving the size the template last reported (the editor's Reset). */
    public static void revert(TrackKind kind, String name) {
        if (name == null || !kind.freeSizeAboveFloor()) return;
        if (delegated(kind)) {
            PortalRoomSizes.revert(name);
            return;
        }
        PENDING.remove(new Key(kind, name));
    }

    /** Drop everything known about {@code (kind, name)} — it has been deleted or renamed away. */
    public static void forget(TrackKind kind, String name) {
        if (name == null || !kind.freeSizeAboveFloor()) return;
        if (delegated(kind)) {
            PortalRoomSizes.forget(name);
            return;
        }
        Key key = new Key(kind, name);
        SIZES.remove(key);
        PENDING.remove(key);
        UNMEASURABLE.remove(key);
    }

    /** Drop every cached size of the kinds kept here. Called when the variant registry reloads. */
    public static void clear() {
        SIZES.clear();
        PENDING.clear();
        UNMEASURABLE.clear();
    }

    /**
     * The size in the template file, remembered for next time; null when there is none. Misses are
     * remembered too, because {@code TrackSidePlots.locate} asks about every name on a per-tick path.
     */
    @Nullable
    private static Vec3i measure(Key key) {
        if (UNMEASURABLE.contains(key)) return null;
        Vec3i size = read(key);
        if (size == null) {
            UNMEASURABLE.add(key);
            return null;
        }
        SIZES.put(key, size);
        return size;
    }

    @Nullable
    private static Vec3i read(Key key) {
        Optional<CompoundTag> tag = TrackVariantStore.rawTag(key.kind(), key.name());
        if (tag.isEmpty()) return null;
        return sizeFromTag(tag.get(), key.kind().id() + "/" + key.name());
    }

    /** The {@code size} of a structure NBT, or null when the field is missing or not positive. */
    @Nullable
    static Vec3i sizeFromTag(CompoundTag tag, String label) {
        ListTag size = tag.getList(TAG_SIZE, Tag.TAG_INT);
        if (size.size() != AXES) {
            LOGGER.warn("[DungeonTrain] Template '{}' has no usable size field; using its default box.", label);
            return null;
        }
        int x = size.getInt(0);
        int y = size.getInt(1);
        int z = size.getInt(2);
        if (x == 0 && y == 0 && z == 0) return Vec3i.ZERO;   // the "nothing" variant
        if (x <= 0 || y <= 0 || z <= 0) return null;
        return new Vec3i(x, y, z);
    }
}
