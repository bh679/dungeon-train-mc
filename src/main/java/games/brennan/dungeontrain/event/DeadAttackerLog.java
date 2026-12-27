package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import org.slf4j.Logger;

/**
 * Two log lines for "a mob killed me after it died" reports (WGGXGFZ3), which the logs could not
 * settle: one when a dead mob deals melee damage to a player, and one (debug) naming each mob a
 * player kills, to compare with the death scene's killer id. Logs only; changes nothing.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class DeadAttackerLog {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** At most one dead-attacker line per mob in this many ticks. */
    static final long REPEAT_TICKS = 200;

    private static int lastAttackerId = -1;
    private static long lastTick;

    private DeadAttackerLog() {}

    /** Whether a mob in this state should not be able to hit anyone. */
    static boolean isDeadAttacker(boolean deadOrDying, boolean removed) {
        return deadOrDying || removed;
    }

    /** Whether to log attacker {@code id} at {@code now}, given the last line written. */
    static boolean due(int id, long now, int lastId, long lastAt) {
        return id != lastId || now < lastAt || now - lastAt >= REPEAT_TICKS;
    }

    @SubscribeEvent
    public static void onHurt(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        DamageSource source = event.getSource();
        if (!(source.getEntity() instanceof LivingEntity attacker) || attacker instanceof Player) return;
        if (source.getDirectEntity() != attacker) return;
        if (!isDeadAttacker(attacker.isDeadOrDying(), attacker.isRemoved())) return;
        long now = player.serverLevel().getGameTime();
        if (!due(attacker.getId(), now, lastAttackerId, lastTick)) return;
        lastAttackerId = attacker.getId();
        lastTick = now;
        LOGGER.info("[DungeonTrain] A dead mob dealt damage: {} id {} health={} deathTime={} removed={} hit {} for {}",
            attacker.getType().toShortString(), attacker.getId(), attacker.getHealth(), attacker.deathTime,
            attacker.getRemovalReason(), player.getGameProfile().getName(), event.getAmount());
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead instanceof Player || !(event.getSource().getEntity() instanceof ServerPlayer player)) return;
        LOGGER.debug("[DungeonTrain] {} killed {} id {}", player.getGameProfile().getName(),
            dead.getType().toShortString(), dead.getId());
    }
}
