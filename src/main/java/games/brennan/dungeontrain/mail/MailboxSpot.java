package games.brennan.dungeontrain.mail;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.Optional;
import java.util.UUID;

/**
 * Where a player's mailbox stands ({@link MailboxDelivery}): in {@code dimension}, inside the plot of the
 * carriage {@code subLevel} (empty only if it was ever put in the main world), at {@code pos}.
 */
public record MailboxSpot(boolean placed, ResourceKey<Level> dimension, Optional<UUID> subLevel, long pos) {

    public static final MailboxSpot NONE = new MailboxSpot(false, Level.OVERWORLD, Optional.empty(), 0L);

    public static final Codec<MailboxSpot> CODEC = RecordCodecBuilder.create(i -> i.group(
        Codec.BOOL.fieldOf("placed").forGetter(MailboxSpot::placed),
        Level.RESOURCE_KEY_CODEC.optionalFieldOf("dimension", Level.OVERWORLD).forGetter(MailboxSpot::dimension),
        UUIDUtil.CODEC.optionalFieldOf("sub_level").forGetter(MailboxSpot::subLevel),
        Codec.LONG.fieldOf("pos").forGetter(MailboxSpot::pos)
    ).apply(i, MailboxSpot::new));

    public static MailboxSpot at(ResourceKey<Level> dimension, UUID subLevel, long pos) {
        return new MailboxSpot(true, dimension, Optional.ofNullable(subLevel), pos);
    }

    /** Is this the spot of the mailbox at {@code pos} in {@code dim}? */
    public boolean isAt(ResourceKey<Level> dim, long at) {
        return placed && pos == at && dimension.equals(dim);
    }
}
