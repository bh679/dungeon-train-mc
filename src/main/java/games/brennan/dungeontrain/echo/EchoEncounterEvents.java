package games.brennan.dungeontrain.echo;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.KillCredit;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Wires gameplay signals into the remote-echo {@link RemoteEchoEncounters encounter journal}. Each
 * handler is unconditional and cheap: the manager looks up the echo's journal and no-ops when there
 * isn't one, so these never branch on whether a given entity is a tracked echo.
 *
 * <ul>
 *   <li>Spawn is delivered separately via the PlayerMob seam
 *       ({@code compat.PlayerMobSpawnBridge}); meeting / line-of-sight / crouch / on-off-train beats
 *       come from the periodic {@link #onLevelTick scan}.</li>
 *   <li>Combat: {@link AttackEntityEvent} (player → echo) and {@link LivingDamageEvent.Post}
 *       (echo → player, and a player's arrows → echo for the shove window).</li>
 *   <li>Kills + player death end the encounter via {@link LivingDeathEvent}.</li>
 * </ul>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class EchoEncounterEvents {

    /** Scan cadence — matches the Echo Encounter advancement scan. */
    private static final int SCAN_PERIOD_TICKS = 10;

    private EchoEncounterEvents() {}

    @SubscribeEvent
    public static void onAttackEntity(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Entity target = event.getTarget();
        if (target == null) return;
        RemoteEchoEncounters.onPlayerStruckEcho(player, target.getUUID(), player.serverLevel().getGameTime());
    }

    @SubscribeEvent
    public static void onLivingDamage(LivingDamageEvent.Post event) {
        Entity source = event.getSource().getEntity();
        if (source == null) return;
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            if (source instanceof ServerPlayer striker) {
                RemoteEchoEncounters.onPlayerDamagedEcho(striker, event.getEntity().getUUID(),
                        striker.serverLevel().getGameTime());
            }
            return;
        }
        RemoteEchoEncounters.onEchoStruckPlayer(player, source.getUUID());
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity().level() instanceof ServerLevel level)) return;
        // A knock into the void or lava still credits whoever struck (see KillCredit).
        Entity killer = KillCredit.resolveKiller(event.getEntity(), event.getSource()).orElse(null);
        RemoteEchoEncounters.onEntityDeath(level, event.getEntity(), killer, event.getSource().getWeaponItem());
        LocalEchoDrops.onDeath(event.getEntity(), killer);
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        if (now % SCAN_PERIOD_TICKS != 0) return;
        RemoteEchoEncounters.scan(level, now);
    }

    /** Settles what dead echoes left waiting on the relay: {@link HackedDropClaims}, {@link EchoDropClaims}. */
    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        HackedDropClaims.tick(event.getServer());
        EchoDropClaims.tick(event.getServer());
        LocalEchoDrops.tick();
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        RemoteEchoEncounters.clearAll();
        HackedDropClaims.clearAll();
        EchoDropClaims.settleAll(event.getServer());
        LocalEchoDrops.clearAll();
    }
}
