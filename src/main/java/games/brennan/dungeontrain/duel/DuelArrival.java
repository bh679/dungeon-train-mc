package games.brennan.dungeontrain.duel;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.DeathNoteEchoController;
import games.brennan.dungeontrain.narrative.DuelNoteSpawnMessage;
import games.brennan.dungeontrain.narrative.NoteKind;
import games.brennan.dungeontrain.train.DeathNoteEchoSpawner;
import games.brennan.dungeontrain.train.TrainCarriageAppender;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.slf4j.Logger;

import java.util.List;
import java.util.UUID;

/**
 * Brings a Duel Note's echo onto the train when its caller reaches the echo's own carriage, and keeps
 * a duel echo steered after a reload.
 *
 * <p>The same arrival rule as a Death Note echo ({@code DeathNoteRefreshEvents}): checked every
 * {@link #SCAN_PERIOD_TICKS} from the overworld tick, only for a living player near a train, one
 * carriage of lead. A spawn that cannot be placed yet (portal group, no floor) leaves the duel armed
 * for the next scan. A snapshot that will not decode can never spawn, so that duel is dropped.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class DuelArrival {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int SCAN_PERIOD_TICKS = 20;
    private static final int ARRIVAL_LEAD = 1;

    private DuelArrival() {}

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (level.dimension() != Level.OVERWORLD) return;
        if (level.getGameTime() % SCAN_PERIOD_TICKS != 0) return;
        PendingDuels pending = PendingDuels.get(level);
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (!player.isAlive()) continue;
            if (!pending.hasAnyFor(player.getUUID())) continue;
            Integer cur = TrainCarriageAppender.lastCarriageIndex(player.getUUID());
            if (cur == null) continue;
            for (PendingDuels.PendingDuel duel : pending.reached(player.getUUID(), cur, ARRIVAL_LEAD)) {
                try {
                    arrive(player, pending, duel, cur);
                } catch (RuntimeException e) {
                    // A duel whose spawn throws would throw again every scan, and again after every
                    // reload: drop it rather than retry forever.
                    LOGGER.warn("[DungeonTrain] Duel {}: arrival failed, duel dropped", duel.duelId(), e);
                    pending.remove(duel.duelId());
                }
            }
        }
    }

    private static void arrive(ServerPlayer player, PendingDuels pending, PendingDuels.PendingDuel duel, int cur) {
        CompoundTag snapshot = DuelSnapshot.decode(duel.snapshot());
        if (snapshot == null) {
            LOGGER.warn("[DungeonTrain] Duel {}: the echo of {} could not be decoded; the duel is dropped.",
                duel.duelId(), duel.echoName());
            pending.remove(duel.duelId());
            return;
        }
        ServerLevel level = player.serverLevel();
        boolean ok = DeathNoteEchoSpawner.spawnForTarget(level, player, duel.echoOwner(), duel.echoName(),
            duel.skinUrl(), duel.carriage(), duel.duelId(), NoteKind.DUEL, List.of(), "", snapshot);
        if (!ok) return;                                    // not placeable yet: retry next scan
        pending.remove(duel.duelId());
        String authorName = player.getGameProfile().getName();
        level.getServer().getPlayerList().broadcastSystemMessage(
            DuelNoteSpawnMessage.random(level.getRandom(), duel.echoName(), authorName), false);
        LOGGER.info("[DungeonTrain] Duel {}: echo of {} stood up for {} at carriage {}.",
            duel.duelId(), duel.echoName(), authorName, cur);
    }

    /**
     * The controller tracks echoes in memory only, so a duel echo loaded back from disk would stand
     * idle. Re-register it from the kind and target stamped on it at spawn.
     */
    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (!(event.getEntity() instanceof PlayerMobEntity echo)) return;
        CompoundTag data = echo.getPersistentData();
        if (!NoteKind.DUEL.id().equals(data.getString(DeathNoteEchoSpawner.KEY_KIND))) return;
        try {
            UUID target = UUID.fromString(data.getString(DeathNoteEchoSpawner.KEY_TARGET));
            DeathNoteEchoController.register(echo.getUUID(), target, NoteKind.DUEL);
        } catch (IllegalArgumentException ignored) {
            // no usable target stamp: leave it to PlayerMob's own goals
        }
    }
}
