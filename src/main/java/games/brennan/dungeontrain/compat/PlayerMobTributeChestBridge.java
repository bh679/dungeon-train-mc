package games.brennan.dungeontrain.compat;

import games.brennan.dungeontrain.portal.tribute.TributeRoomRegistry;
import games.brennan.playermob.compat.PlayerMobContainerHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;

/**
 * Keeps PlayerMobs out of the chests, barrels and shulker boxes in a player's tribute room: a standing
 * room's containers are that player's stash, so PlayerMob's chest raiding skips any spot inside one
 * ({@link TributeRoomRegistry#at}). Rides PlayerMob's container veto seam
 * ({@link PlayerMobContainerHooks}, playermob 0.146.0+).
 *
 * <p>The seam type is referenced only from {@link #install()}; {@code DungeonTrain.commonSetup} gates on
 * {@code ModList.isLoaded} and catches {@link Throwable}, so an older PlayerMob keeps raiding as before
 * rather than crashing.</p>
 */
public final class PlayerMobTributeChestBridge {

    private PlayerMobTributeChestBridge() {}

    public static void install() {
        PlayerMobContainerHooks.installVeto(PlayerMobTributeChestBridge::forbids);
    }

    static boolean forbids(LivingEntity mob, BlockPos pos) {
        if (mob == null || mob.level().isClientSide()) return false;
        return TributeRoomRegistry.at(mob.level().dimension(), pos) != null;
    }
}
