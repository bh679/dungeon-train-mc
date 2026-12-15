package games.brennan.dungeontrain.perks.effects.warlock;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perks.Perks;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.entity.PartEntity;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;

/**
 * Throwables ({@link WarlockPerks#THROWABLES}): an ender pearl that hits a weakened mob swaps its thrower
 * with it. The player teleports as vanilla does; the mob goes to where they stood. Only a mob with
 * {@link WarlockPerks#pearlSwapHealth} or less left; that is the only rule, so a weak enough boss swaps too.
 *
 * <p>The event fires once the pearl has landed and just before the player moves, so the player is still
 * at the spot the mob goes to. Last in line, so a pearl another handler cancels swaps nobody.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PearlSwapEvents {

    private static final int SPARKS = 32;

    private PearlSwapEvents() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPearlLand(EntityTeleportEvent.EnderPearl event) {
        if (!(event.getHitResult() instanceof EntityHitResult hit) || !(whole(hit.getEntity()) instanceof Mob mob)) return;
        ServerPlayer player = event.getPlayer();
        if (!mob.isAlive() || !(mob.level() instanceof ServerLevel level) || player.level() != level) return;
        int rank = Perks.rank(player, WarlockPerks.THROWABLES);
        if (!WarlockPerks.pearlSwaps(rank, mob.getHealth())) return;
        moveTo(level, mob, player.position());
    }

    /** The mob a hit belongs to: an ender dragon is hit on one of its parts. */
    private static Entity whole(Entity hit) {
        return hit instanceof PartEntity<?> part ? part.getParent() : hit;
    }

    private static void moveTo(ServerLevel level, Mob mob, Vec3 to) {
        Vec3 from = mob.position();
        mob.stopRiding();
        mob.teleportTo(to.x, to.y, to.z);
        mob.setDeltaMovement(Vec3.ZERO);
        mob.resetFallDistance();
        mob.getNavigation().stop();
        level.gameEvent(GameEvent.TELEPORT, from, GameEvent.Context.of(mob));
        level.sendParticles(ParticleTypes.PORTAL, to.x, to.y + mob.getBbHeight() / 2.0, to.z, SPARKS,
            mob.getBbWidth() / 2.0, mob.getBbHeight() / 4.0, mob.getBbWidth() / 2.0, 0.5);
        level.playSound(null, to.x, to.y, to.z, SoundEvents.PLAYER_TELEPORT, mob.getSoundSource(), 1.0f, 1.0f);
    }
}
