package games.brennan.dungeontrain.player.leave;

import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.effects.warlock.minion.Minions;
import games.brennan.dungeonperks.perks.effects.warlock.ConvertMobEvents;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.LiveServer;
import games.brennan.dungeontrain.cheat.ProtectionHolds;
import games.brennan.dungeontrain.event.HostAwayPause;
import games.brennan.dungeontrain.event.MultiplayerAfk;
import games.brennan.dungeontrain.event.PlayerJoinEvents;
import games.brennan.dungeontrain.mixin.ServerPlayerSpawnProtectionAccessor;
import games.brennan.dungeontrain.nap.party.GuestHandOver;
import games.brennan.dungeontrain.player.SafeLeave;
import games.brennan.dungeontrain.player.spectate.DeadSpectators;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.registry.ModMobEffects;
import games.brennan.dungeontrain.ship.sable.DeadRiderAnchors;
import games.brennan.dungeontrain.train.ContentsDespawnController;
import games.brennan.dungeontrain.train.TrainCarriageAppender;
import games.brennan.dungeontrain.train.Trains;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The life of a body left on the train ({@link SafeLeave}): made at logout, held to its carriage,
 * timed, killed or stepped back into.
 *
 * <ul>
 *   <li><b>Logout:</b> the carriage the player stood on is remembered ({@link LastTrainSpot}), and
 *       when {@link SafeLeave#leavesBody} says so a body takes their place. Mobs that were after the
 *       player go for the body.</li>
 *   <li><b>Each tick:</b> a loaded body is moved with its carriage, and its time runs down while its
 *       carriage's mobs are awake ({@link BodyClock}), or while only dead players are left to
 *       watch it. With nobody near, unloaded, or while the world is held for an away host, the
 *       clock stands still.</li>
 *   <li><b>Killed:</b> nothing drops. The entry turns to {@link LeftBodies.State#KILLED}, is written
 *       to disk at once, and stays until the player has died for it: on the first tick they are next
 *       online, through every ordinary death rule, tried again each tick while anything refuses the
 *       damage ({@link OwedDeath}).</li>
 *   <li><b>Back in time:</b> the player takes the body's place and health and the body goes.</li>
 * </ul>
 *
 * <p>Only a hostile mob acting for itself can hurt a body ({@link BodyHarm}): no player, nothing a
 * player owns, and nothing in the world.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LeftBodyEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * The death of a player whose body was killed. Ordinary damage: a held totem still saves them,
     * which is why it is not tagged to get past invulnerability (that tag skips totems too).
     */
    public static final ResourceKey<DamageType> KILLED_WHILE_AWAY = ResourceKey.create(Registries.DAMAGE_TYPE,
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "killed_while_away"));

    /** How often a body draws nearby mobs and its entry is refreshed. */
    private static final int REFRESH_PERIOD_TICKS = 20;
    /** Mobs this close with nothing else to fight go for the body, as they would for the player. */
    private static final double AGGRO_RANGE = 16.0;
    /** Mobs this close that were after the player at logout go for the body. */
    private static final double HANDOVER_RANGE = 32.0;

    private static volatile boolean stopping;

    private LeftBodyEvents() {}

    // ------------------------------------------------------------------ server life

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        stopping = false;
        OwedDeath.clear();
        int dropped = LeftBodies.get(event.getServer()).dropStanding();
        if (dropped > 0) {
            LOGGER.info("[DungeonTrain] Left body: {} standing at the last stop count as lasted (trains were rebuilt)", dropped);
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        stopping = true;
    }

    // ------------------------------------------------------------------ leaving

    /** HIGHEST: before the tribute room and stats handlers tidy away what the rule reads. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        UUID uuid = player.getUUID();
        OwedDeath.forget(uuid);
        RejoinPlacement.forget(uuid);
        MinecraftServer server = player.getServer();
        if (server == null) return;
        // Their run is saved and leaves with them: there is nobody left to stand here.
        if (GuestHandOver.isSaved(uuid)) return;
        ServerLevel level = player.serverLevel();
        LeftBodies bodies = LeftBodies.get(server);
        LeftBodies.Entry existing = bodies.get(uuid);
        // Gone again before stepping back into the body they left: that body, its health and what
        // is left of its time carry on.
        if (existing != null && existing.state() == LeftBodies.State.STANDING) {
            LOGGER.info("[DungeonTrain] Left body: {} left again before returning to theirs; it stands on",
                player.getGameProfile().getName());
            return;
        }

        Trains.Carriage group = TrainCarriageAppender.groupAt(level, player);
        DungeonTrainWorldData data = DungeonTrainWorldData.get(server.overworld());
        Integer carriage = group == null ? null : TrainCarriageAppender.carriageIndexAt(level, player, data.dims());
        LastTrainSpot spot = group == null || carriage == null ? null
            : LastTrainSpot.of(group.provider().getTrainId(), carriage, level.dimension());
        if (spot == null) {
            player.removeData(ModDataAttachments.LAST_TRAIN_SPOT.get());
        } else {
            player.setData(ModDataAttachments.LAST_TRAIN_SPOT.get(), spot);
        }

        boolean deathOwed = existing != null && existing.state() == LeftBodies.State.KILLED;
        boolean dedicated = server.isDedicatedServer();
        boolean owner = server.isSingleplayerOwner(player.getGameProfile());
        boolean survival = player.gameMode.isSurvival();
        boolean freePlay = player.hasEffect(ModMobEffects.FREE_PLAY);
        boolean runWorld = MultiplayerAfk.isRunWorld(server);
        boolean visiting = TributeRoomVisitSessions.isVisiting(uuid);
        boolean peaceful = level.getDifficulty() == Difficulty.PEACEFUL;
        if (LiveServer.leavesNoBody(uuid)) {
            LOGGER.debug("[DungeonTrain] Left body: none for {}, sent away by a Live server for what their game brought",
                player.getGameProfile().getName());
            return;
        }
        if (!SafeLeave.leavesBody(dedicated, owner, stopping, player.isAlive(), survival, freePlay, runWorld,
                visiting, spot != null, peaceful, deathOwed)) {
            LOGGER.debug("[DungeonTrain] Left body: none for {} (dedicated={} owner={} stopping={} alive={} survival={} freePlay={} runWorld={} visiting={} onTrain={} peaceful={} deathOwed={})",
                player.getGameProfile().getName(), dedicated, owner, stopping, player.isAlive(), survival, freePlay,
                runWorld, visiting, spot != null, peaceful, deathOwed);
            return;
        }
        Vector3d local = group.ship().worldToShip(new Vector3d(player.getX(), player.getY(), player.getZ()));
        UUID bodyId = LeftBodySpawner.spawn(player, local);
        if (bodyId == null) return;
        bodies.put(uuid, new LeftBodies.Entry(LeftBodies.State.STANDING, bodyId, spot, LeftBodies.STAND_TICKS, player.getHealth()));
        Entity body = level.getEntity(bodyId);
        if (body instanceof LivingEntity living) handOverAttackers(level, player, living);
        LOGGER.info("[DungeonTrain] Left body: {} left one on carriage {} ({})",
            player.getGameProfile().getName(), spot.carriage(), spot.dimension());
    }

    /** Every mob that was after the leaving player is now after their body. */
    private static void handOverAttackers(ServerLevel level, ServerPlayer player, LivingEntity body) {
        AABB near = body.getBoundingBox().inflate(HANDOVER_RANGE);
        for (Mob mob : level.getEntitiesOfClass(Mob.class, near, m -> m.getTarget() == player)) {
            mob.setTarget(body);
        }
    }

    // ------------------------------------------------------------------ tick

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        dealOwedDeaths(server);
        LeftBodies bodies = LeftBodies.get(server);
        if (bodies.isEmpty()) return;
        Map<UUID, LeftBodies.Entry> entries = bodies.snapshot();
        boolean refresh = server.getTickCount() % REFRESH_PERIOD_TICKS == 0;
        boolean onlyTheDeadWait = onlyTheDeadWait(server);
        entries.forEach((uuid, entry) -> tickEntry(server, bodies, uuid, entry, refresh, onlyTheDeadWait));
    }

    /** Is nobody alive online while a dead player watches ({@link DeadSpectators#onlyTheDeadWait})? */
    private static boolean onlyTheDeadWait(MinecraftServer server) {
        int living = 0;
        int watching = 0;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (DeadSpectators.isLiving(player)) living++;
            else if (DeadSpectators.is(player) && player.isAlive()) watching++;
        }
        return DeadSpectators.onlyTheDeadWait(living, watching);
    }

    private static void tickEntry(MinecraftServer server, LeftBodies bodies, UUID uuid, LeftBodies.Entry entry,
                                  boolean refresh, boolean onlyTheDeadWait) {
        ServerPlayer owner = server.getPlayerList().getPlayer(uuid);
        if (owner != null) {
            // Joining players are settled when they are placed; anyone the placement missed, here.
            // A killed body's owner is dealt with by dealOwedDeaths.
            if (entry.state() == LeftBodies.State.STANDING && !PlayerJoinEvents.isPlacementPending(uuid)) {
                settleReturn(owner);
            }
            return;
        }
        if (entry.state() != LeftBodies.State.STANDING || HostAwayPause.active()) return;
        ResourceKey<net.minecraft.world.level.Level> key = entry.spot().levelKey();
        ServerLevel level = key == null ? null : server.getLevel(key);
        Entity body = level == null ? null : level.getEntity(entry.bodyId());
        if (!(body instanceof LivingEntity living) || !living.isAlive()) return; // unloaded: the clock waits

        Trains.Carriage group = RejoinPlacement.groupOf(level, entry.spot().trainId(), entry.spot().carriage());
        if (group != null) {
            Vector3d world = group.ship().shipToWorld(LeftBodySpawner.localSpot(body));
            body.setPos(world.x, world.y, world.z);
        }
        if (refresh) drawMobs(level, living);
        // Its carriage's mobs are put away, or about to be: nothing can reach it, so its time does not pass.
        if (!clockRuns(level, group, onlyTheDeadWait)) {
            if (refresh) bodies.put(uuid, entry.withHealth(living.getHealth()));
            return;
        }
        int left = entry.ticksLeft() - 1;
        if (left <= 0) {
            body.discard();
            bodies.remove(uuid);
            LOGGER.info("[DungeonTrain] Left body: {}'s lasted its time", uuid);
            return;
        }
        bodies.put(uuid, entry.withTicksLeft(left).withHealth(living.getHealth()));
    }

    private static boolean clockRuns(ServerLevel level, Trains.Carriage group, boolean onlyTheDeadWait) {
        Vector3dc centre = group == null ? null : group.provider().getCanonicalPos();
        if (centre == null) {
            return BodyClock.runs(false, false, Double.MAX_VALUE, ContentsDespawnController.DESPAWN_RADIUS_SQ, onlyTheDeadWait);
        }
        // The same players the carriage counts when it keeps its mobs awake: dead and spectating ones too.
        List<Vec3> players = new ArrayList<>();
        for (ServerPlayer player : DeadRiderAnchors.withDead(level)) players.add(player.position());
        double nearest = BodyClock.nearestSq(players, centre.x(), centre.y(), centre.z());
        return BodyClock.runs(true, group.provider().isContentsDespawned(), nearest,
            ContentsDespawnController.DESPAWN_RADIUS_SQ, onlyTheDeadWait);
    }

    /** Idle hostile mobs near a body go for it, as they would for the player standing there. */
    private static void drawMobs(ServerLevel level, LivingEntity body) {
        AABB near = body.getBoundingBox().inflate(AGGRO_RANGE);
        for (Mob mob : level.getEntitiesOfClass(Mob.class, near, LeftBodyEvents::wouldAttackAPlayer)) {
            LivingEntity target = mob.getTarget();
            if ((target == null || !target.isAlive()) && mob.hasLineOfSight(body)) mob.setTarget(body);
        }
    }

    private static boolean wouldAttackAPlayer(Mob mob) {
        return mob.isAlive() && !mob.isNoAi() && mayHarm(mob);
    }

    /** {@link BodyHarm} for a live entity: {@code null} and anything that is not a mob may not. */
    private static boolean mayHarm(Entity attacker) {
        if (!(attacker instanceof Mob mob)) return false;
        boolean owned = mob instanceof OwnableEntity pet && pet.getOwnerUUID() != null;
        return BodyHarm.allowed(mob instanceof Enemy, Minions.isMinion(mob), ConvertMobEvents.isConverted(mob),
            owned, LeftBodySpawner.isBody(mob));
    }

    // ------------------------------------------------------------------ coming back

    /**
     * {@code player} is back in the world and placed: step into a standing body (its health, and the
     * body goes). Safe to call when they left none; a killed body's death is {@link #dealOwedDeaths}'.
     */
    public static void settleReturn(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        UUID uuid = player.getUUID();
        RejoinPlacement.forget(uuid);
        LeftBodies bodies = LeftBodies.get(server);
        LeftBodies.Entry entry = bodies.get(uuid);
        if (entry == null || entry.state() == LeftBodies.State.KILLED) return;
        Entity body = findBody(server, entry);
        float health = body instanceof LivingEntity living && living.isAlive() ? living.getHealth() : entry.health();
        if (body != null) body.discard();
        bodies.remove(uuid);
        if (player.isAlive()) player.setHealth(Math.max(1.0f, Math.min(health, player.getMaxHealth())));
        LOGGER.info("[DungeonTrain] Left body: {} is back in theirs with {} left of its time",
            player.getGameProfile().getName(), entry.ticksLeft() / 20 + " s");
    }

    /**
     * Every online player whose body was killed dies for it now: on their first tick back, before
     * they are placed on the train. The entry
     * goes only once the debt is paid ({@link OwedDeath#paid}); damage that something refuses (an
     * away host's pause, another mod) is dealt again next tick, and a logout leaves it owed.
     */
    private static void dealOwedDeaths(MinecraftServer server) {
        LeftBodies bodies = LeftBodies.get(server);
        if (bodies.isEmpty()) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID uuid = player.getUUID();
            LeftBodies.Entry entry = bodies.get(uuid);
            if (entry == null || entry.state() != LeftBodies.State.KILLED) continue;
            boolean landed = false;
            if (player.isAlive()) {
                // Nothing DT or vanilla holds over a joining player stands in the way of this one.
                ProtectionHolds.releaseAll(player);
                ((ServerPlayerSpawnProtectionAccessor) player).dungeontrain$setSpawnInvulnerableTime(0);
                OwedDeath.remember(uuid, entry.cause());
                Holder<DamageType> type = player.serverLevel().registryAccess()
                    .registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(KILLED_WHILE_AWAY);
                landed = player.hurt(new DamageSource(type), Float.MAX_VALUE);
            }
            if (!OwedDeath.paid(landed, player.isAlive())) continue;
            bodies.remove(uuid);
            if (player.isAlive()) {
                LOGGER.info("[DungeonTrain] Left body: {} was saved from the death owed for theirs",
                    player.getGameProfile().getName());
            } else {
                PlayerJoinEvents.cancelPlacement(uuid);
                RejoinPlacement.forget(uuid);
                LOGGER.info("[DungeonTrain] Left body: {} died for the body killed while they were away ({}{})",
                    player.getGameProfile().getName(), entry.cause().isEmpty() ? "cause unknown" : entry.cause(),
                    entry.killer().isEmpty() ? "" : " by " + entry.killer());
            }
        }
    }

    private static Entity findBody(MinecraftServer server, LeftBodies.Entry entry) {
        ResourceKey<net.minecraft.world.level.Level> key = entry.spot().levelKey();
        ServerLevel level = key == null ? null : server.getLevel(key);
        return level == null ? null : level.getEntity(entry.bodyId());
    }

    // ------------------------------------------------------------------ the body itself

    /**
     * Only a hostile mob's own hit hurts a body ({@link BodyHarm}). HIGHEST, so nothing reads the
     * damage of a hit that will not count.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onBodyHurt(LivingIncomingDamageEvent event) {
        if (!LeftBodySpawner.isBody(event.getEntity())) return;
        DamageSource source = event.getSource();
        if (source.getDirectEntity() instanceof Player || !mayHarm(source.getEntity())) {
            event.setCanceled(true);
        }
    }

    /** Nothing that could not hurt a body goes for one. */
    @SubscribeEvent
    public static void onBodyTargeted(LivingChangeTargetEvent event) {
        LivingEntity target = event.getNewAboutToBeSetTarget();
        if (target != null && LeftBodySpawner.isBody(target) && !mayHarm(event.getEntity())) {
            event.setCanceled(true);
        }
    }

    /** No potion, cloud or beacon leaves its mark on a body: a returning player takes only its health. */
    @SubscribeEvent
    public static void onBodyEffect(MobEffectEvent.Applicable event) {
        if (LeftBodySpawner.isBody(event.getEntity())) {
            event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
        }
    }

    @SubscribeEvent
    public static void onBodyUsed(PlayerInteractEvent.EntityInteract event) {
        if (LeftBodySpawner.isBody(event.getTarget())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onBodyUsedAt(PlayerInteractEvent.EntityInteractSpecific event) {
        if (LeftBodySpawner.isBody(event.getTarget())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onBodyKilled(LivingDeathEvent event) {
        LivingEntity body = event.getEntity();
        if (body.level().isClientSide || !LeftBodySpawner.isBody(body)) return;
        MinecraftServer server = body.getServer();
        UUID owner = LeftBodySpawner.ownerOf(body);
        if (server == null || owner == null) return;
        LeftBodies bodies = LeftBodies.get(server);
        LeftBodies.Entry entry = bodies.get(owner);
        if (entry == null || entry.state() != LeftBodies.State.STANDING || !entry.bodyId().equals(body.getUUID())) return;
        DamageSource source = event.getSource();
        Entity killer = source.getEntity();
        String killerName = killer == null ? "" : killer.getName().getString();
        bodies.put(owner, entry.killed(source.getMsgId(), killerName));
        // On disk now, not at the next autosave.
        server.overworld().getDataStorage().save();
        LOGGER.info("[DungeonTrain] Left body: {}'s was killed on carriage {} by {} ({})",
            owner, entry.spot().carriage(), source.getMsgId(), killerName.isEmpty() ? "no attacker" : killerName);
    }

    /** The real items are in the player's save: a body drops nothing. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBodyDrops(LivingDropsEvent event) {
        if (LeftBodySpawner.isBody(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBodyExperience(LivingExperienceDropEvent event) {
        if (LeftBodySpawner.isBody(event.getEntity())) event.setCanceled(true);
    }

    /** A body nobody is waiting on (timed out, settled, or from before a restart) does not come back with its chunk. */
    @SubscribeEvent
    public static void onBodyLoaded(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !event.loadedFromDisk()) return;
        Entity entity = event.getEntity();
        if (!LeftBodySpawner.isBody(entity)) return;
        MinecraftServer server = entity.getServer();
        UUID owner = LeftBodySpawner.ownerOf(entity);
        LeftBodies.Entry entry = server == null || owner == null ? null : LeftBodies.get(server).get(owner);
        boolean wanted = entry != null && entry.state() == LeftBodies.State.STANDING
            && entry.bodyId().equals(entity.getUUID());
        if (!wanted) event.setCanceled(true);
    }
}
