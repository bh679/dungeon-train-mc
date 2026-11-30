package games.brennan.dungeontrain.perks;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.Optional;
import java.util.UUID;

/**
 * Where a player's Engine Star stands ({@link EngineStarPlacement}): in {@code dimension}, with
 * {@code subLevel} empty for the main world, else the carriage whose plot holds {@code pos}. {@code spent}
 * once a perk point has gone in since it was placed.
 */
public record EngineStarSpot(boolean placed, ResourceKey<Level> dimension, Optional<UUID> subLevel, long pos,
                             boolean spent) {

    public static final EngineStarSpot NONE = new EngineStarSpot(false, Level.OVERWORLD, Optional.empty(), 0L, false);

    /** Blocks (world space) the player may go from an unspent star before it goes anyway. */
    public static final double EXPIRE_DISTANCE = 48.0;

    /**
     * How far (blocks, from the cell's centre) the player walks off a star, with no points left, before it goes:
     * three past where it put them, {@link EngineStarPlacement#AHEAD} in front of it.
     */
    public static final double LEAVE_DISTANCE = 6.0;

    /**
     * How far (blocks, from the cell's centre) the player may walk off a star they have put no point into
     * before it goes, points left or not: it goes once they are more than this away.
     */
    public static final double UNSPENT_LEAVE_DISTANCE = 10.0;

    public static final Codec<EngineStarSpot> CODEC = RecordCodecBuilder.create(i -> i.group(
        Codec.BOOL.fieldOf("placed").forGetter(EngineStarSpot::placed),
        Level.RESOURCE_KEY_CODEC.optionalFieldOf("dimension", Level.OVERWORLD).forGetter(EngineStarSpot::dimension),
        UUIDUtil.CODEC.optionalFieldOf("sub_level").forGetter(EngineStarSpot::subLevel),
        Codec.LONG.fieldOf("pos").forGetter(EngineStarSpot::pos),
        Codec.BOOL.fieldOf("spent").forGetter(EngineStarSpot::spent)
    ).apply(i, EngineStarSpot::new));

    public static EngineStarSpot at(ResourceKey<Level> dimension, UUID subLevel, long pos) {
        return new EngineStarSpot(true, dimension, Optional.ofNullable(subLevel), pos, false);
    }

    public EngineStarSpot withSpent() {
        return new EngineStarSpot(placed, dimension, subLevel, pos, true);
    }

    /**
     * Distances are in the carriage's frame ({@code distanceFromCell}) unless said otherwise. With no point
     * put in since it was placed, gone once the player is more than {@link #UNSPENT_LEAVE_DISTANCE} from it.
     * Once a point has gone in: gone when no points are left and they are {@link #LEAVE_DISTANCE} or more
     * from it; while points are left it waits for them. Whatever is left, it goes once they are
     * {@link #EXPIRE_DISTANCE} away in the world.
     */
    public static boolean shouldRemove(EngineStarSpot spot, double distanceFromCell, double worldDistance,
                                       int pointsLeft) {
        if (!spot.placed()) return false;
        if (worldDistance >= EXPIRE_DISTANCE) return true;
        if (!spot.spent()) return distanceFromCell > UNSPENT_LEAVE_DISTANCE;
        return pointsLeft <= 0 && distanceFromCell >= LEAVE_DISTANCE;
    }

    /** Is this the spot of the star at {@code pos} in {@code dimension}? */
    public boolean isAt(ResourceKey<Level> dim, long at) {
        return placed && pos == at && dimension.equals(dim);
    }
}
