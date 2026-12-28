package games.brennan.dungeontrain.discord;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** Remembers when each player's life began, by the real clock, for {@link DeathReporter}. */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LifeClock {

    private static final long MS_PER_TICK = 50L;

    private LifeClock() {}

    /** When {@code player}'s life began, in ms since 1970; 0 when it was never noted. */
    static long startedAt(ServerPlayer player) {
        return player.getData(ModDataAttachments.LIFE_STARTED_AT.get());
    }

    /**
     * A life met for the first time began now, less the time it has already spent on the train: that
     * is 0 for a new life, and the best guess for one that was under way before this was noted.
     */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || startedAt(player) > 0L) return;
        long played = player.getData(ModDataAttachments.PLAYER_RUN_STATE.get()).trainTimeTicks() * MS_PER_TICK;
        player.setData(ModDataAttachments.LIFE_STARTED_AT.get(), System.currentTimeMillis() - played);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.isEndConquered() || !(event.getEntity() instanceof ServerPlayer player)) return;
        player.setData(ModDataAttachments.LIFE_STARTED_AT.get(), System.currentTimeMillis());
    }
}
