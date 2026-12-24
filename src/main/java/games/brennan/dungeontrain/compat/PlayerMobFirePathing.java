package games.brennan.dungeontrain.compat;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.world.level.pathfinder.PathType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/**
 * PlayerMobs path around a lit campfire (and other fire) the way a player would, instead of
 * walking onto it.
 *
 * <p><b>Why:</b> vanilla rates a burning block {@link PathType#DAMAGE_FIRE}, a cost of 16 but still
 * walkable. In a carriage the way round is often dearer than that, so a PlayerMob crossing the room
 * stepped onto the campfire and burned. An unlit campfire is left alone: it rates as a low step and
 * a PlayerMob may step over it, as a player can.</p>
 *
 * <p><b>How:</b> each PlayerMob entering a server level gets a malus of -1 (impassable) for
 * {@code DAMAGE_FIRE}. Maluses are not saved, so this runs on every join. The cost of standing next to
 * fire ({@code DANGER_FIRE}) stays vanilla, so they still give it room. Other mobs keep vanilla.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PlayerMobFirePathing {

    /** Pathfinding malus meaning "never path through this". */
    static final float IMPASSABLE = -1.0F;

    private PlayerMobFirePathing() {}

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (event.getEntity() instanceof PlayerMobEntity mob) {
            mob.setPathfindingMalus(PathType.DAMAGE_FIRE, IMPASSABLE);
        }
    }
}
