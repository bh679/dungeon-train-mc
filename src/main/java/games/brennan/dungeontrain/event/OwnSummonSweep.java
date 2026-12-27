package games.brennan.dungeontrain.event;

import games.brennan.dungeonperks.perks.effects.warlock.ConvertMobEvents;
import games.brennan.dungeonperks.perks.effects.warlock.minion.Minions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * A sword sweep passes over the mobs the player summoned or converted.
 *
 * <p>Dungeon Perks already cancels the damage an owner deals to their own minion, but vanilla knocks a
 * swept mob back before it deals the damage and sets it alight (Fire Aspect) even when the damage was
 * cancelled. A converted mob took the sweep in full. Hitting a converted mob directly still counts.
 * Used by {@code PlayerSweepFriendMixin}.</p>
 *
 * <p>Owners are only known on the server, which is where damage, knockback and fire are decided.</p>
 */
public final class OwnSummonSweep {

    private OwnSummonSweep() {}

    /** True when {@code target} is a minion or converted mob that fights for {@code attacker}. */
    public static boolean isSpared(Player attacker, Entity target) {
        UUID summoner = Minions.ownerOf(target);
        return isOwn(attacker.getUUID(), summoner != null ? summoner : ConvertMobEvents.ownerOf(target));
    }

    /** True when {@code owner} is {@code attacker}: a mob nobody owns ({@code owner == null}) never is. */
    static boolean isOwn(UUID attacker, @Nullable UUID owner) {
        return owner != null && owner.equals(attacker);
    }
}
