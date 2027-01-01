package games.brennan.dungeontrain.combat;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;

/** The player a mob is hunting, for the tricks mobs only play on players. */
final class PlayerPrey {

    private PlayerPrey() {}

    /** {@code mob}'s target when that is a living player who can be hurt, else null. */
    static ServerPlayer of(Mob mob) {
        return mob.getTarget() instanceof ServerPlayer player && player.isAlive() && player.level() == mob.level()
                && !player.isCreative() && !player.isSpectator() ? player : null;
    }
}
