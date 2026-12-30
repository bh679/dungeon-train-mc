package games.brennan.dungeontrain.player.leave;

import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.effects.warlock.minion.Minions;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.HostAwayPause;
import games.brennan.dungeontrain.event.MultiplayerAfk;
import games.brennan.dungeontrain.event.PlayerJoinEvents;
import games.brennan.dungeontrain.player.SafeLeave;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.registry.ModMobEffects;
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
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The life of a body left on the train ({@link SafeLeave}): made at logout, held to its carriage,
 * timed, killed or stepped back into.
 *
 * <ul>
 *   <li><b>Logout:</b> the carriage the player stood on is remembered ({@link LastTrainSpot}), and
 *       when {@link SafeLeave#leavesBody} says so a body takes their place. Mobs that were after the
 *       player go for the body.</li>
 *   <li><b>Each tick:</b> a loaded body is moved with its carriage, and its time runs down while a
 *       player is within 128 blocks. With nobody near, unloaded, or while the world is held for an
 *       away host, the clock stands still, so leaving a server empty is no way to wait it out.</li>
 *   <li><b>Killed:</b> nothing drops. The entry turns to {@link LeftBodies.State#KILLED} and the
 *       player dies, for real and through every ordinary death rule, shortly after they next join.</li>
 *   <li><b>Back in time:</b> the player takes the body's place and health and the body goes.</li>
 * </ul>
 *
 * <p>Other players cannot hurt or use a body: only mobs and the world can.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LeftBodyEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The death of a player whose body was killed. Ordinary damage: a held totem still saves them. */
    public static final ResourceKey<DamageType> KILLED_WHILE_AWAY = ResourceKey.create(Registries.DAMAGE_TYPE,
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "killed_while_away"));

    /** Ticks between a returning player being placed and the death they are owed (past join protection). */
    static final int DEATH_DELAY_TICKS = 80;
    /** How often a body draws nearby mobs and its entry is refreshed. */
    private static final int REFRESH_PERIOD_TICKS = 20;
    /** Mobs this close with nothing else to fight go for the body, as they would for the player. */
    private static final double AGGRO_RANGE = 16.0;
    /** Mobs this close that were after the player at logout go for the body. */
    private static final double HANDOVER_RANGE = 32.0;

    /** A body's time only passes with a player this close: the range inside which mobs stay awake. */
    private static final double CLOCK_RANGE = 128.0;

    /** Player id to ticks until the death they are owed. Cleared when dealt and at logout. */
    private static final Map<UUID, Integer> DEATH_DUE = new ConcurrentHashMap<>();

    private static volatile boolean stopping;

    private LeftBodyEvents() {}

    // ------------------------------------------------------------------ server life

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        stopping = false;
        DEATH_DUE.clear();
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
        DEATH_DUE.remove(uuid);
        RejoinPlacement.forget(uuid);
        MinecraftServer server = player.getServer();
        if (server == null) return;
        ServerLevel level = player.serverLevel();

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

        LeftBodies bodies = LeftBodies.get(server);
        LeftBodies.Entry existing = bodies.get(uuid);
        boolean deathOwed = existing != null && existing.state() == LeftBodies.State.KILLED;
        boolean dedicated = server.isDedicatedServer();
        boolean owner = server.isSingleplayerOwner(player.getGameProfile());
        boolean survival = player.gameMode.isSurvival();
        boolean freePlay = player.hasEffect(ModMobEffects.FREE_PLAY);
        boolean runWorld = MultiplayerAfk.isRunWorld(server);
        boolean visiting = TributeRoomVisitSessions.isVisiting(uuid);
        boolean peaceful = level.getDifficulty() == Difficulty.PEACEFUL;
        if (!SafeLeave.leavesBody(dedicated, owner, stopping, player.isAlive(), survival, freePlay, runWorld,
                visiting, spot != null, peaceful, deathOwed)) {
            LOGGER.debug("[DungeonTrain] Left body: none for {} (dedicated={} owner={} stopping={} alive={} survival={} freePlay={} runWorld={} visiting={} onTrain={} peaceful={} deathOwed={})",
                player.getGameProfile().getName(), dedicated, owner, stopping, player.isAlive(), survival, freePlay,
                runWorld, visiting, spot != null, peaceful, deathOwed);
            return;
        }
        // A body from an earlier leave that was never settled goes before the new one stands.
        if (existing != null) discardBody(server, existing);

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
        entries.forEach((uuid, entry) -> tickEntry(server, bodies, uuid, entry, refresh));
    }

    private static void tickEntry(MinecraftServer server, LeftBodies bodies, UUID uuid, LeftBodies.Entry entry,
                                  boolean refresh) {
        ServerPlayer owner = server.getPlayerList().getPlayer(uuid);
        if (owner != null) {
            // Joining players are settled when they are placed; anyone the placement missed, here.
            if (!PlayerJoinEvents.isPlacementPending(uuid)) settleReturn(owner);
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
        // No player near: nothing around the body is awake either, so its time does not pass.
        if (level.getNearestPlayer(body.getX(), body.getY(), body.getZ(), CLOCK_RANGE, true) == null) {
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

    /** Idle hostile mobs near a body go for it, as they would for the player standing there. */
    private static void drawMobs(ServerLevel level, LivingEntity body) {
        AABB near = body.getBoundingBox().inflate(AGGRO_RANGE);
        for (Mob mob : level.getEntitiesOfClass(Mob.class, near, LeftBodyEvents::wouldAttackAPlayer)) {
            LivingEntity target = mob.getTarget();
            if ((target == null || !target.isAlive()) && mob.hasLineOfSight(body)) mob.setTarget(body);
        }
    }

    private static boolean wouldAttackAPlayer(Mob mob) {
        return mob instanceof Enemy && mob.isAlive() && !mob.isNoAi()
            && !LeftBodySpawner.isBody(mob) && !Minions.isMinion(mob);
    }

    // ------------------------------------------------------------------ coming back

    /**
     * {@code player} is back in the world and placed: step into a standing body (its health, and the
     * body goes), or line up the death a killed one owes. Safe to call when they left none.
     */
    public static void settleReturn(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        UUID uuid = player.getUUID();
        RejoinPlacement.forget(uuid);
        LeftBodies bodies = LeftBodies.get(server);
        LeftBodies.Entry entry = bodies.get(uuid);
        if (entry == null) return;
        if (entry.state() == LeftBodies.State.KILLED) {
            DEATH_DUE.putIfAbsent(uuid, DEATH_DELAY_TICKS);
            return;
        }
        Entity body = findBody(server, entry);
        float health = body instanceof LivingEntity living && living.isAlive() ? living.getHealth() : entry.health();
        if (body != null) body.discard();
        bodies.remove(uuid);
        if (player.isAlive()) player.setHealth(Math.max(1.0f, Math.min(health, player.getMaxHealth())));
        LOGGER.info("[DungeonTrain] Left body: {} is back in theirs with {} left of its time",
            player.getGameProfile().getName(), entry.ticksLeft() / 20 + " s");
    }

    private static void dealOwedDeaths(MinecraftServer server) {
        if (DEATH_DUE.isEmpty()) return;
        for (Map.Entry<UUID, Integer> due : Map.copyOf(DEATH_DUE).entrySet()) {
            UUID uuid = due.getKey();
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player == null) {
                DEATH_DUE.remove(uuid);
                continue;
            }
            if (due.getValue() > 0) {
                DEATH_DUE.put(uuid, due.getValue() - 1);
                continue;
            }
            DEATH_DUE.remove(uuid);
            LeftBodies.get(server).remove(uuid);
            if (!player.isAlive()) continue;
            LOGGER.info("[DungeonTrain] Left body: {} dies for the body killed while they were away",
                player.getGameProfile().getName());
            Holder<DamageType> type = player.serverLevel().registryAccess()
                .registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(KILLED_WHILE_AWAY);
            player.hurt(new DamageSource(type), Float.MAX_VALUE);
        }
    }

    private static Entity findBody(MinecraftServer server, LeftBodies.Entry entry) {
        ResourceKey<net.minecraft.world.level.Level> key = entry.spot().levelKey();
        ServerLevel level = key == null ? null : server.getLevel(key);
        return level == null ? null : level.getEntity(entry.bodyId());
    }

    private static void discardBody(MinecraftServer server, LeftBodies.Entry entry) {
        Entity body = findBody(server, entry);
        if (body != null) body.discard();
    }

    // ------------------------------------------------------------------ the body itself

    /** Only mobs and the world can hurt a body: never another player. */
    @SubscribeEvent
    public static void onBodyHurt(LivingIncomingDamageEvent event) {
        if (!LeftBodySpawner.isBody(event.getEntity())) return;
        DamageSource source = event.getSource();
        if (source.getEntity() instanceof Player || source.getDirectEntity() instanceof Player) {
            event.setCanceled(true);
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
        bodies.put(owner, entry.killed());
        LOGGER.info("[DungeonTrain] Left body: {}'s was killed on carriage {} by {}",
            owner, entry.spot().carriage(), event.getSource().getMsgId());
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
