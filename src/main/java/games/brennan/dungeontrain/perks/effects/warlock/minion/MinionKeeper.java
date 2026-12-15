package games.brennan.dungeontrain.perks.effects.warlock.minion;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perks.Perks;
import games.brennan.dungeontrain.perks.effects.warlock.ConvertFollowMath;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks;
import games.brennan.dungeontrain.ship.sable.SableEntityCarry;
import games.brennan.dungeontrain.train.CarriagePets;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps each player's minions: how many, where, and through logouts. The oldest go when there are more
 * than the perk's points; all go when the owner dies or perks are off. One left too far behind is
 * teleported to its owner. One that has vanished from the loaded world (its chunk unloaded, or something
 * swept it) is rebuilt beside its owner from its last saved state, under a new id, so the lost copy is
 * turned away if it ever loads.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class MinionKeeper {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int CHECK_EVERY = 10, SAVE_EVERY = 100;
    /** A player entity this young may not have its perks back yet. */
    private static final int SETTLE_TICKS = 40;
    private static final int MISSING_TICKS = 40;

    /**
     * Each minion's mob, from the moment it joins a level. Kept here rather than looked up by id: a level
     * only finds mobs in chunks that have finished loading, so for a while after a long jump a lookup
     * misses minions that are there, and rebuilding those would double them.
     */
    private static final Map<UUID, Mob> LIVE = new ConcurrentHashMap<>();
    /** Minions with no mob, and since when (server ticks). */
    private static final Map<UUID, Integer> MISSING = new ConcurrentHashMap<>();

    private MinionKeeper() {}

    // ---- the list ----

    static void enlist(ServerPlayer owner, Mob mob) {
        MinionRoster.of(owner).with(mob.getUUID(), save(mob)).store(owner);
    }

    static void strike(ServerPlayer owner, UUID id) {
        forget(id);
        MinionRoster.of(owner).without(id).store(owner);
    }

    /** Dismisses the oldest past the perk's points. */
    static void trim(ServerPlayer owner) {
        keepYoungest(owner, Perks.rank(owner, WarlockPerks.SUMMON_MOB));
    }

    private static void keepYoungest(ServerPlayer owner, int limit) {
        MinionRoster roster = MinionRoster.of(owner);
        if (roster.over(limit).isEmpty()) return;
        roster.keeping(limit).store(owner);
        for (MinionRoster.Entry e : roster.over(limit)) {
            Mob mob = find(e.id());
            forget(e.id());
            if (mob != null) vanish(mob);
        }
    }

    /** Gone in a puff of smoke. */
    static void vanish(Mob mob) {
        if (mob.level() instanceof ServerLevel level) {
            level.sendParticles(ParticleTypes.POOF, mob.getX(), mob.getY() + mob.getBbHeight() / 2.0, mob.getZ(),
                20, mob.getBbWidth() / 2.0, mob.getBbHeight() / 3.0, mob.getBbWidth() / 2.0, 0.02);
        }
        mob.discard();
    }

    /** The minion's mob, or null when it has been unloaded or removed. */
    @Nullable
    private static Mob find(UUID id) {
        Mob mob = LIVE.get(id);
        if (mob == null || !mob.isRemoved()) return mob;
        LIVE.remove(id, mob);
        return null;
    }

    private static void forget(UUID id) {
        LIVE.remove(id);
        MISSING.remove(id);
    }

    private static CompoundTag save(Mob mob) {
        CompoundTag tag = new CompoundTag();
        mob.stopRiding();
        mob.saveAsPassenger(tag);
        return tag;
    }

    // ---- every half second ----

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer owner) || owner.tickCount < SETTLE_TICKS) return;
        if (owner.tickCount % CHECK_EVERY != 0 || !owner.isAlive()) return;
        if (MinionRoster.of(owner).isEmpty()) return;
        trim(owner);
        for (MinionRoster.Entry e : MinionRoster.of(owner).entries()) {
            Mob mob = find(e.id());
            if (mob == null) {
                restoreIfLost(owner, e);
                continue;
            }
            MISSING.remove(e.id());
            if (owner.tickCount % SAVE_EVERY == 0) {
                MinionRoster.of(owner).replacing(e.id(), e.id(), save(mob)).store(owner);
            }
            if (tooFar(owner, mob)) {
                if (settled(owner)) bring(owner, mob);
            } else {
                MinionCombat.pickFight(owner, mob);
            }
        }
    }

    private static boolean tooFar(ServerPlayer owner, Mob mob) {
        if (mob.level() != owner.level()) return true;
        boolean fighting = mob.getTarget() != null;
        return ConvertFollowMath.teleports(mob.distanceToSqr(owner), fighting)
            || ConvertFollowMath.fellOffTrain(mob.getY(), owner.getY(), CarriagePets.ridingDeck(owner),
                SableEntityCarry.carrier(mob) != null, fighting);
    }

    /** Somewhere a minion can stand: not mid-air, gliding or spectating. */
    private static boolean settled(ServerPlayer owner) {
        return !owner.isSpectator() && !owner.isFallFlying()
            && (owner.onGround() || owner.isInWater() || CarriagePets.ridingDeck(owner));
    }

    private static void bring(ServerPlayer owner, Mob mob) {
        MinionBrain.fight(mob, null);
        CarriagePets.bringTo(mob, owner);
    }

    private static void restoreIfLost(ServerPlayer owner, MinionRoster.Entry entry) {
        int now = owner.server.getTickCount();
        Integer since = MISSING.putIfAbsent(entry.id(), now);
        if (since == null || now - since < MISSING_TICKS) return;
        // Peaceful removes them; they wait on the list until it is over
        if (!settled(owner) || owner.level().getDifficulty() == Difficulty.PEACEFUL) return;
        forget(entry.id());
        Entity made = EntityType.create(entry.mob().copy(), owner.level()).orElse(null);
        if (!(made instanceof Mob mob)) {
            LOGGER.warn("[DT-Perks] summon-mob: a minion of {} could not be rebuilt", owner.getScoreboardName());
            strike(owner, entry.id());
            return;
        }
        mob.setUUID(UUID.randomUUID());
        Minions.mark(mob, owner.getUUID());
        Vec3 at = CarriagePets.landingAmong(owner);
        mob.moveTo(at.x, at.y, at.z, owner.getYRot(), 0f);
        mob.setDeltaMovement(Vec3.ZERO);
        mob.resetFallDistance();
        MinionRoster.of(owner).replacing(entry.id(), mob.getUUID(), entry.mob()).store(owner);
        owner.serverLevel().addFreshEntity(mob);
    }

    // ---- joining, leaving, dying ----

    /** A marked mob on its owner's list gets its minion mind; any other is a stale copy. Last, so goals other handlers add go too. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof Mob mob) || !Minions.isMinion(mob)) return;
        ServerPlayer owner = Minions.onlineOwner(mob);
        if (owner == null || !MinionRoster.of(owner).has(mob.getUUID())) {
            event.setCanceled(true);
            return;
        }
        LIVE.put(mob.getUUID(), mob);
        MinionBrain.install(mob);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) stash(owner);
    }

    /** Before the world is saved, so no minion is written into it as well as into its owner. */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        MinecraftServer server = event.getServer();
        for (ServerPlayer owner : server.getPlayerList().getPlayers()) stash(owner);
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        LIVE.clear();
        MISSING.clear();
    }

    /** Saves every minion into its owner and takes it out of the world. */
    private static void stash(ServerPlayer owner) {
        for (MinionRoster.Entry e : MinionRoster.of(owner).entries()) {
            Mob mob = find(e.id());
            forget(e.id());
            if (mob == null) continue;
            MinionRoster.of(owner).replacing(e.id(), e.id(), save(mob)).store(owner);
            mob.discard();
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onOwnerDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) keepYoungest(owner, 0);
    }

    /** Coming back from the End makes a new player entity without a death: the list goes with it. */
    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        if (event.isWasDeath() || !(event.getEntity() instanceof ServerPlayer next)) return;
        MinionRoster.read(event.getOriginal().getPersistentData()).store(next);
    }
}
