package games.brennan.dungeontrain.event;

import dev.ryanhcode.sable.Sable;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.train.TrainMembership;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Holds the mobs on the train still while the player is on the join loading menu. The game itself keeps
 * running behind that menu (the train and terrain have to load), so without this the mobs do too.
 *
 * <p>Only a mob's thinking stops ({@code MobLoadingMenuPauseMixin}): it still ticks, so gravity and the
 * carriage carrying it work as usual. Nothing is written to the mob, so a quit cannot save a frozen one.</p>
 *
 * <p>The pause is on only while <em>everyone</em> online is on the menu: somebody joining must not freeze
 * the train under a player who is already fighting on it.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LoadingMenuMobPause {

    /** Longest a player can count as waiting, in case their client never says the menu closed: 5 minutes. */
    static final int MAX_WAIT_TICKS = 5 * 60 * 20;

    /** Player on the loading menu → ticks left before they stop counting as waiting. */
    private static final Map<UUID, Integer> WAITING = new ConcurrentHashMap<>();

    private static volatile boolean paused;

    private LoadingMenuMobPause() {}

    /** {@code playerId}'s client has been told to open the loading menu. */
    static void menuOpened(UUID playerId) {
        WAITING.put(playerId, MAX_WAIT_TICKS);
    }

    /** {@code playerId} left the menu, one way or another. Mobs start again at once. */
    public static void menuClosed(UUID playerId) {
        if (WAITING.remove(playerId) != null) paused = false;
    }

    /** Once per server tick: runs the time limit down and works out whether the pause is on. */
    static void tick(MinecraftServer server) {
        if (WAITING.isEmpty()) {
            paused = false;
            return;
        }
        WAITING.replaceAll((id, left) -> left - 1);
        WAITING.values().removeIf(left -> left <= 0);
        List<UUID> online = server.getPlayerList().getPlayers().stream().map(Entity::getUUID).toList();
        paused = everyoneWaiting(WAITING.keySet(), online);
    }

    /** True when somebody is online and all of them are on the menu. Pure, for the tests. */
    static boolean everyoneWaiting(Set<UUID> waiting, Collection<UUID> online) {
        return !online.isEmpty() && waiting.containsAll(online);
    }

    /** Whether {@code mob} must stand still this tick. */
    public static boolean isPaused(Mob mob) {
        return paused && !mob.level().isClientSide && isAboard(mob);
    }

    /** Spawned as part of the train, or standing on it now. */
    private static boolean isAboard(Mob mob) {
        return TrainMembership.isOnTrain(mob)
            || Sable.HELPER.getTrackingSubLevel(mob) != null
            || Sable.HELPER.getContaining(mob) != null;
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        WAITING.clear();
        paused = false;
    }
}
