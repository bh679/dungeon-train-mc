package games.brennan.dungeontrain.compat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.data.owner.CopiedFolderCheck;
import games.brennan.dungeontrain.data.owner.OwnerMark;
import games.brennan.dungeontrain.data.owner.PastLivesFile;
import games.brennan.playermob.player.GlobalLifeStore;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * Keeps a past life only when its player has played in this game folder: its owner, or a guest who joined a world here
 * ({@link OwnerMark}).
 *
 * <p>{@link CopiedFolderCheck} judges the folder as a whole. A modpack update can still drop its maker's
 * {@code lives.dat} into a folder already marked as this player's, and those lives would be met and uploaded as their
 * own. Runs at every world start, before Discord Presence's first upload and before {@link LeakedLivesSweep}, which then
 * has nothing left to ask the relay about. The whole log is copied to {@code set-aside} first.</p>
 *
 * <p>Singleplayer and LAN only: a dedicated server's log belongs to many players.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class StrangerLivesSweep {

    private static final Logger LOGGER = LogUtils.getLogger();

    private StrangerLivesSweep() {}

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        if (server.isDedicatedServer() || !ModList.get().isLoaded("playermob")) return;
        try {
            OwnerMark mark = OwnerMark.read(markFile(server));
            if (mark == null) return; // whose folder this is isn't known, so nobody is a stranger
            if (mark.guests() == null) {
                // From before guests were noted: whoever is in the log now may be one.
                mark.withGuests(Hard.players(server)).write(markFile(server));
                return;
            }
            int removed = Hard.sweep(server, mark, folder(server));
            if (removed > 0) {
                LOGGER.info("[DungeonTrain] Set aside {} past lives of players who never played here", removed);
            }
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Could not check whose past lives PlayerMob has saved", t);
        }
    }

    /** At login, so a guest is known before they can die here. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        MinecraftServer server = event.getEntity().getServer();
        if (server == null || server.isDedicatedServer()) return;
        UUID player = event.getEntity().getUUID();
        try {
            OwnerMark mark = OwnerMark.read(markFile(server));
            if (mark == null || mark.guests() == null || mark.hasPlayed(player)) return;
            mark.withGuests(List.of(player)).write(markFile(server));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Could not note a guest; their past lives here may be set aside", e);
        }
    }

    private static Path folder(MinecraftServer server) {
        return server.getServerDirectory().resolve("playermob");
    }

    private static Path markFile(MinecraftServer server) {
        return folder(server).resolve(CopiedFolderCheck.MARK);
    }

    /** The only code that touches PlayerMob types, so a missing or changed build fails inside the catch. */
    private static final class Hard {
        static List<UUID> players(MinecraftServer server) {
            return GlobalLifeStore.get(server).allRecords().stream().map(GlobalLifeStore.DeathRecord::uuid).distinct().toList();
        }

        static int sweep(MinecraftServer server, OwnerMark mark, Path folder) throws IOException {
            List<UUID> strangers = players(server).stream().filter(p -> !mark.hasPlayed(p)).toList();
            if (strangers.isEmpty()) return 0;
            GlobalLifeStore store = GlobalLifeStore.get(server);
            List<GlobalLifeStore.DeathRecord> theirs = store.allRecords().stream()
                .filter(r -> strangers.contains(r.uuid())).toList();
            GlobalLifeStore.flushPendingWrites();
            PastLivesFile.copyAside(folder);
            for (GlobalLifeStore.DeathRecord life : theirs) store.remove(life.id());
            GlobalLifeStore.flushPendingWrites();
            return theirs.size();
        }
    }
}
