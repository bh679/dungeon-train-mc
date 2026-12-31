package games.brennan.dungeontrain.event.friendly;

import games.brennan.dungeonperks.perks.effects.warlock.ConvertMobEvents;
import games.brennan.dungeonperks.perks.effects.warlock.minion.Minions;
import games.brennan.dungeontrain.config.MultiplayerServerConfig;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TraceableEntity;
import net.minecraft.world.entity.player.Player;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Friends can't hurt friends: everybody on a server is one party, so nothing a player or their mobs do
 * harms another player or that player's mobs. Off when the server sets {@code friendlyFire = true}
 * ({@link MultiplayerServerConfig}).
 *
 * <p>One question decides it: do the two belong to different players? A player belongs to themself; a
 * summoned minion, a converted mob and a tamed pet to their owner; an arrow, a lit TNT, a potion cloud,
 * fangs or a vex to whoever is behind it. A wild mob, a PlayerMob included, belongs to nobody, so it is
 * neither held back nor protected. A player's own side is not this rule's business
 * ({@code event/OwnPetProtectionEvents}, {@code event/OwnSummonSweep}).</p>
 *
 * <p>Who owns a minion or a converted mob is known on the server only; so is every outcome.</p>
 */
public final class FriendlyFire {

    /** An arrow, its skeleton, that skeleton's converter: nothing real is deeper than this. */
    private static final int MAX_OWNER_STEPS = 4;

    private FriendlyFire() {}

    /** True when {@code target} is a friend, or a friend's mob, that {@code source} must not harm. */
    public static boolean isBlocked(@Nullable Entity source, @Nullable Entity target) {
        if (source == null || source == target || !(target instanceof LivingEntity)) return false;
        if (MultiplayerServerConfig.friendlyFire()) return false;
        UUID targetSide = playerBehind(target);
        return targetSide != null && areFriends(playerBehind(source), targetSide);
    }

    /** True when both belong to somebody, and not to the same player. */
    static boolean areFriends(@Nullable UUID one, @Nullable UUID other) {
        return one != null && other != null && !one.equals(other);
    }

    /** The player {@code entity} acts for, or null for a wild mob or the world. */
    @Nullable
    static UUID playerBehind(Entity entity) {
        Entity current = entity;
        for (int step = 0; step < MAX_OWNER_STEPS && current != null; step++) {
            UUID owner = directOwner(current);
            if (owner != null) return owner;
            current = current instanceof TraceableEntity traceable ? traceable.getOwner() : null;
        }
        return null;
    }

    @Nullable
    private static UUID directOwner(Entity entity) {
        if (entity instanceof Player player) return player.getUUID();
        UUID summoner = Minions.ownerOf(entity);
        if (summoner != null) return summoner;
        UUID converter = ConvertMobEvents.ownerOf(entity);
        if (converter != null) return converter;
        return entity instanceof OwnableEntity pet ? pet.getOwnerUUID() : null;
    }
}
