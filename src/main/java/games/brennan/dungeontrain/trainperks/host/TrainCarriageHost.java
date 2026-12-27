package games.brennan.dungeontrain.trainperks.host;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import games.brennan.dungeonperks.perks.host.CarriageHost;
import games.brennan.dungeontrain.portal.PortalTwinSpace;
import games.brennan.dungeontrain.ship.CarriageDeck;
import games.brennan.dungeontrain.ship.sable.SableEntityCarry;
import games.brennan.dungeontrain.ship.sable.SableManagedShip;
import games.brennan.dungeontrain.train.CarriagePets;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Dungeon Train's carriages, for perk code. */
public final class TrainCarriageHost implements CarriageHost {

    /** A live Dungeon Train carriage group, not some other Sable body (a ragdoll, loose debris). */
    @Override
    public boolean isCarriage(SubLevel sub) {
        return !sub.isRemoved() && sub instanceof ServerSubLevel server && SableManagedShip.isDungeonTrainManaged(server);
    }

    @Override
    public BlockState blockInPlot(LevelPlot plot, BlockPos local) {
        return CarriageDeck.blockInPlot(plot, local);
    }

    @Override
    public boolean ridingDeck(ServerPlayer player) {
        return CarriagePets.ridingDeck(player);
    }

    @Override
    public boolean isCarried(Entity entity) {
        return SableEntityCarry.carrier(entity) != null;
    }

    @Override
    public Vec3 landingAmong(ServerPlayer player) {
        return CarriagePets.landingAmong(player);
    }

    @Override
    public void bringTo(Mob mob, ServerPlayer player) {
        CarriagePets.bringTo(mob, player);
    }

    /** A dimensional carriage's twin space. */
    @Override
    public boolean isHiddenRoom(ServerLevel level, int x, double y) {
        return PortalTwinSpace.isInside(level, x, y);
    }
}
