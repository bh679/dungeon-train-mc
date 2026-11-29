package games.brennan.dungeontrain.perks;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;

import java.util.Optional;
import java.util.UUID;

/**
 * Where a player's Engine Star stands ({@link EngineStarPlacement}): {@code subLevel} empty for the main
 * world, else the carriage whose plot holds {@code pos}. {@code spent} once a perk point has gone in since
 * it was placed.
 */
public record EngineStarSpot(boolean placed, Optional<UUID> subLevel, long pos, boolean spent) {

    public static final EngineStarSpot NONE = new EngineStarSpot(false, Optional.empty(), 0L, false);

    /** How far (blocks, from the cell's centre) the player walks off a spent star before it goes. */
    public static final double LEAVE_DISTANCE = 3.0;

    public static final Codec<EngineStarSpot> CODEC = RecordCodecBuilder.create(i -> i.group(
        Codec.BOOL.fieldOf("placed").forGetter(EngineStarSpot::placed),
        UUIDUtil.CODEC.optionalFieldOf("sub_level").forGetter(EngineStarSpot::subLevel),
        Codec.LONG.fieldOf("pos").forGetter(EngineStarSpot::pos),
        Codec.BOOL.fieldOf("spent").forGetter(EngineStarSpot::spent)
    ).apply(i, EngineStarSpot::new));

    public static EngineStarSpot at(UUID subLevel, long pos) {
        return new EngineStarSpot(true, Optional.ofNullable(subLevel), pos, false);
    }

    public EngineStarSpot withSpent() {
        return new EngineStarSpot(placed, subLevel, pos, true);
    }

    /** Gone once a point has gone in and the player is {@link #LEAVE_DISTANCE} or more from it. */
    public static boolean shouldRemove(EngineStarSpot spot, double distanceFromCell) {
        return spot.placed() && spot.spent() && distanceFromCell >= LEAVE_DISTANCE;
    }
}
