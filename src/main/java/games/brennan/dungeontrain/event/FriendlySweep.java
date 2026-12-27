package games.brennan.dungeontrain.event;

import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/**
 * A sword sweep passes over the player's PlayerMob friends.
 *
 * <p>In a cramped carriage a swing at an enemy also catches the friend standing beside you, which
 * hurts them, cools their feeling toward you and can start a fight. Hitting a friend directly still
 * counts. Used by {@code PlayerSweepFriendMixin}.</p>
 */
public final class FriendlySweep {

    private FriendlySweep() {}

    /** True when {@code target} is a PlayerMob that counts as {@code attacker}'s friend. */
    public static boolean isSpared(Player attacker, Entity target) {
        return target instanceof PlayerMobEntity mob && isFriend(mob.feelingToward(attacker));
    }

    /** The same line the death screen and photos use to count friends. */
    static boolean isFriend(float feeling) {
        return feeling > RunStatsEvents.FRIEND_FEELING_MIN;
    }
}
