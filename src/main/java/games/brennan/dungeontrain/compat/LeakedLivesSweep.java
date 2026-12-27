package games.brennan.dungeontrain.compat;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.relay.EchoRemovalsClient;
import games.brennan.playermob.player.GlobalLifeStore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;

import java.util.List;
import java.util.UUID;

/**
 * Forgets past lives that came with a shared copy of the game and belong to somebody else.
 *
 * <p>A modpack made from a played install carries that player's {@code playermob/lives.dat}, so everybody who
 * installs it meets a stranger as their own past life and uploads the stranger's deaths again. The relay keeps
 * the list of such lives (dp-relay {@code echo-removals.js}), added by hand.</p>
 *
 * <p>A life goes only when the list holds that exact life and it is not the player's own, so a wrong list can
 * never cost a player their own history. Singleplayer only: on a dedicated server many players' lives belong
 * in the log. Most players hold nobody else's lives, and then the relay is not asked at all.</p>
 *
 * <p>Runs at every world start, so a life listed later still goes.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LeakedLivesSweep {

    private static final Logger LOGGER = LogUtils.getLogger();

    private LeakedLivesSweep() {}

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        if (!ModList.get().isLoaded("playermob")) return;
        MinecraftServer server = event.getServer();
        GameProfile owner = server.getSingleplayerProfile();
        if (owner == null) return;
        try {
            if (!Hard.holdsOthersLives(server, owner.getId())) return;
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Could not read PlayerMob's log of past lives", t);
            return;
        }
        EchoRemovalsClient.fetch(listed -> server.execute(() -> sweep(server, owner.getId(), listed)));
    }

    private static void sweep(MinecraftServer server, UUID owner, List<EchoRemovalsClient.Life> listed) {
        if (!server.isRunning()) return; // the world closed while the relay answered
        try {
            int removed = Hard.sweep(server, owner, listed);
            if (removed > 0) {
                LOGGER.info("[DungeonTrain] Cleared {} past lives that came with a shared copy of the game", removed);
            }
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Could not clear shared past lives from PlayerMob's log", t);
        }
    }

    /** Whether the life of {@code player} with {@code snapshot} is listed and not {@code owner}'s own. */
    static boolean isLeaked(UUID player, CompoundTag snapshot, UUID owner, List<EchoRemovalsClient.Life> listed) {
        if (player.equals(owner)) return false;
        return listed.stream().anyMatch(l -> l.player().equals(player) && l.snapshot().equals(snapshot));
    }

    /** The only code that touches PlayerMob types, so a missing or changed build fails inside the catch. */
    private static final class Hard {
        static boolean holdsOthersLives(MinecraftServer server, UUID owner) {
            return GlobalLifeStore.get(server).allRecords().stream().anyMatch(r -> !r.uuid().equals(owner));
        }

        static int sweep(MinecraftServer server, UUID owner, List<EchoRemovalsClient.Life> listed) {
            GlobalLifeStore store = GlobalLifeStore.get(server);
            List<GlobalLifeStore.DeathRecord> leaked = store.allRecords().stream()
                .filter(r -> isLeaked(r.uuid(), r.snapshot(), owner, listed))
                .toList();
            for (GlobalLifeStore.DeathRecord life : leaked) {
                store.remove(life.id());
            }
            if (!leaked.isEmpty()) GlobalLifeStore.flushPendingWrites();
            return leaked.size();
        }
    }
}
