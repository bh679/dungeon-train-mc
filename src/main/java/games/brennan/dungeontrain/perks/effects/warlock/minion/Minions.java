package games.brennan.dungeontrain.perks.effects.warlock.minion;

import games.brennan.dungeontrain.perks.effects.warlock.ConvertMobEvents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Who is a minion and whose side it is on. A minion is a mob summoned by the Warlock's Summon Mob perk;
 * its owner sits in its persistent data, so it is known wherever the mob goes. Server side only: the
 * mark is not synced.
 */
public final class Minions {

    static final String TAG = "dungeontrain:minion";
    private static final String OWNER = "owner";

    private Minions() {}

    static void mark(Entity mob, UUID owner) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID(OWNER, owner);
        mob.getPersistentData().put(TAG, tag);
    }

    public static boolean isMinion(@Nullable Entity entity) {
        return ownerOf(entity) != null;
    }

    /** The player who summoned it, or null for anything that is not a minion. */
    @Nullable
    public static UUID ownerOf(@Nullable Entity entity) {
        if (entity == null || entity instanceof Player) return null;
        CompoundTag tag = entity.getPersistentData().getCompound(TAG);
        return tag.hasUUID(OWNER) ? tag.getUUID(OWNER) : null;
    }

    /** The summoner when online, else null. */
    @Nullable
    static ServerPlayer onlineOwner(Entity minion) {
        UUID owner = ownerOf(minion);
        return owner == null || minion.getServer() == null ? null : minion.getServer().getPlayerList().getPlayer(owner);
    }

    /** The player {@code entity} fights for: itself, or whoever owns the minion, pet or converted mob. Null for none. */
    @Nullable
    static UUID sideOf(@Nullable Entity entity) {
        if (entity == null) return null;
        if (entity instanceof Player) return entity.getUUID();
        UUID minionOwner = ownerOf(entity);
        if (minionOwner != null) return minionOwner;
        if (entity instanceof OwnableEntity pet && pet.getOwnerUUID() != null) return pet.getOwnerUUID();
        return ConvertMobEvents.ownerOf(entity);
    }

    /** Both fight for the same player. */
    public static boolean sameSide(@Nullable Entity a, @Nullable Entity b) {
        return sameSide(sideOf(a), sideOf(b));
    }

    static boolean sameSide(@Nullable UUID a, @Nullable UUID b) {
        return a != null && a.equals(b);
    }
}
