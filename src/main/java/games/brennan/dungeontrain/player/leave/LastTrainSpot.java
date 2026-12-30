package games.brennan.dungeontrain.player.leave;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import java.util.UUID;

/**
 * Where on a train a player stood when they left the world: which train, which carriage, and the
 * dimension that train runs in.
 *
 * <p>A carriage number, never a world X: the train keeps moving while the player is away, so the X
 * they left is a different carriage minutes later. The number only means something on the train it
 * was read from ({@code trainId}); every server start builds new trains, and a spot from an older
 * one is ignored ({@link RejoinPlacement}).</p>
 */
public record LastTrainSpot(UUID trainId, int carriage, String dimension) {

    /** The value an attachment hands out before anything was recorded. Never a real spot. */
    public static final LastTrainSpot NONE = new LastTrainSpot(new UUID(0L, 0L), 0, "");

    public static final Codec<LastTrainSpot> CODEC = RecordCodecBuilder.create(i -> i.group(
        UUIDUtil.CODEC.fieldOf("trainId").forGetter(LastTrainSpot::trainId),
        Codec.INT.fieldOf("carriage").forGetter(LastTrainSpot::carriage),
        Codec.STRING.fieldOf("dimension").forGetter(LastTrainSpot::dimension)
    ).apply(i, LastTrainSpot::new));

    public static LastTrainSpot of(UUID trainId, int carriage, ResourceKey<Level> dimension) {
        return new LastTrainSpot(trainId, carriage, dimension.location().toString());
    }

    /** False for {@link #NONE} and for anything a corrupt save could hold. */
    public boolean isReal() {
        return !dimension.isEmpty() && (trainId.getMostSignificantBits() != 0L || trainId.getLeastSignificantBits() != 0L);
    }

    /** The dimension this spot is in, or {@code null} when the stored id does not parse. */
    public ResourceKey<Level> levelKey() {
        ResourceLocation id = ResourceLocation.tryParse(dimension);
        return id == null ? null : ResourceKey.create(Registries.DIMENSION, id);
    }
}
