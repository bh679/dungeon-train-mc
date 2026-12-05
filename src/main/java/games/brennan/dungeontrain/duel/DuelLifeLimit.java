package games.brennan.dungeontrain.duel;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/**
 * One Duel Note per player per life. The mark is a top-level key of the player's persistent data,
 * deliberately NOT under {@link net.minecraft.world.entity.player.Player#PERSISTED_NBT_TAG}: that part
 * survives death, and this must not. So a logout or a server restart keeps it, and a death clears it
 * (singleplayer death starts a new world, which clears it too).
 *
 * <p>Only a duel actually called uses the life's note; a note that found no echo, or was handed back,
 * does not.</p>
 */
public final class DuelLifeLimit {

    /** Persistent-data key: this life has already called a duel. */
    static final String KEY = "dt_duel_called_this_life";

    private DuelLifeLimit() {}

    public static boolean used(ServerPlayer player) {
        return player != null && used(player.getPersistentData());
    }

    public static void markUsed(ServerPlayer player) {
        if (player != null) markUsed(player.getPersistentData());
    }

    /** Package-private for tests. */
    static boolean used(CompoundTag data) {
        return data.getBoolean(KEY);
    }

    /** Package-private for tests. */
    static void markUsed(CompoundTag data) {
        data.putBoolean(KEY, true);
    }
}
