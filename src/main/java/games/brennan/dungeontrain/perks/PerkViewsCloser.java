package games.brennan.dungeontrain.perks;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.Util;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The last cosmic apple point is spent: the Engine Star ({@link EngineStarPlacement}) and the cosmic
 * carpet ({@link ConstellationWindowPlacement}) close {@link #DELAY_MS} later (real time, so a slow
 * server doesn't stretch it), wherever the player stands, so the point going in is seen first. A new apple in the meantime (points again) keeps them.
 * Server thread only.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PerkViewsCloser {

    /** Half a second: just past the longest star burst (0.4 s). The sky waits the same ({@code ConstellationGaze}). */
    static final long DELAY_MS = 500;

    /** Player → the time (ms, {@link Util#getMillis}) their views close at. */
    private static final Map<UUID, Long> CLOSING = new ConcurrentHashMap<>();

    private PerkViewsCloser() {}

    /** A point was spent: none left means the views close after the delay. */
    public static void onSpent(ServerPlayer player) {
        if (PerkPoints.active(player) > 0) return;
        CLOSING.put(player.getUUID(), Util.getMillis() + DELAY_MS);
    }

    /** Is it time? {@code due}: when they close (ms); {@code points}: active points held now. */
    static boolean closeNow(long now, long due, int points) {
        return points <= 0 && now >= due;
    }

    @SubscribeEvent
    public static void onTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Long due = CLOSING.get(player.getUUID());
        if (due == null) return;
        int points = PerkPoints.active(player);
        if (points > 0) { // another apple: the views stay
            CLOSING.remove(player.getUUID());
            return;
        }
        if (!closeNow(Util.getMillis(), due, points)) return;
        CLOSING.remove(player.getUUID());
        ConstellationWindowPlacement.remove(player);
        EngineStarPlacement.remove(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        CLOSING.remove(event.getEntity().getUUID());
    }
}
