package games.brennan.dungeontrain.perks.host;

import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** What perk code asks about moving carriages. */
public interface CarriageHost {

    static CarriageHost get() {
        return Holder.HOST;
    }

    /** Loaded on first use, so it does not matter which mod loads first. */
    final class Holder {
        private static final CarriageHost HOST = HostLoader.load(CarriageHost.class);

        private Holder() {}
    }

    /** One of the host's own carriages, not some other moving body. */
    boolean isCarriage(SubLevel sub);

    /** The block at a carriage's own position {@code local}. */
    BlockState blockInPlot(LevelPlot plot, BlockPos local);

    /** Is the player standing on a moving carriage's deck? */
    boolean ridingDeck(ServerPlayer player);

    /** Is a carriage carrying this entity along? */
    boolean isCarried(Entity entity);

    /** A free spot beside the player. */
    Vec3 landingAmong(ServerPlayer player);

    /** Put {@code mob} beside the player, in the player's world. */
    void bringTo(Mob mob, ServerPlayer player);

    /** Is this spot in a room hidden from the one above it, which Chest Sense must not see into? */
    boolean isHiddenRoom(ServerLevel level, int x, double y);
}
