package games.brennan.dungeontrain.compat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.playermob.compat.TrainConfinement;
import games.brennan.playermob.player.GlobalLifeStore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

/**
 * Forgets, once per install, the past lives PlayerMob recorded when a Dungeon Totem saved the player.
 *
 * <p>PlayerMob before 0.148.0 logged the death before Dungeon Totems cancelled it, so every save left an
 * echo of somebody who never died. New saves leave none; this clears the ones already in
 * {@code playermob/lives.dat}. The relay hides the uploaded ones itself (dp-relay
 * {@code echo-totem-save.js}); keep the two rules the same.</p>
 *
 * <p>The record was taken just before the totem was used up, so it is still in the life's hand. Every
 * Dungeon Totem but the {@link #SINGLE_PURPOSE} four saves from anything except the void, {@code /kill}
 * and the like, so holding one on a carriage means it saved you. Lives that ended off the train are kept:
 * that is where real void deaths are, and they never come back as train echoes anyway.</p>
 *
 * <p>Once only, marked by a file beside the log: a fixed PlayerMob can record a real death with a totem in
 * hand, and that life must stay. It runs at server start, before Discord Presence's first upload.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TotemSaveEchoSweep {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final String DIR = "playermob";
    static final String MARKER = "dungeontrain-totem-saves-cleared";

    private static final String TOTEM_PREFIX = "dungeontotems:";
    private static final String TOTEM_SUFFIX = "_totem";
    /** Totems that save from one cause only, so holding one proves nothing. */
    private static final Set<String> SINGLE_PURPOSE = Set.of("void", "feather", "boom", "fire");

    private TotemSaveEchoSweep() {}

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        if (!ModList.get().isLoaded("playermob")) return;
        MinecraftServer server = event.getServer();
        Path marker = server.getServerDirectory().resolve(DIR).resolve(MARKER);
        if (Files.exists(marker)) return;
        try {
            int removed = Hard.sweep(server);
            Files.createDirectories(marker.getParent());
            Files.writeString(marker, "");
            LOGGER.info("[DungeonTrain] Cleared {} past lives a totem had saved", removed);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Could not mark totem-save lives as cleared; will look again next start", e);
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Could not clear totem-save lives from PlayerMob's log", t);
        }
    }

    /** Whether a life with this snapshot, ended on a carriage or not, was really a totem save. */
    static boolean isTotemSave(CompoundTag snapshot, boolean onCarriage) {
        if (!onCarriage) return false;
        ListTag hands = snapshot.getList("HandItems", Tag.TAG_COMPOUND);
        for (int i = 0; i < hands.size(); i++) {
            if (savesFromAnyDeath(hands.getCompound(i).getString("id"))) return true;
        }
        return false;
    }

    static boolean savesFromAnyDeath(String itemId) {
        if (!itemId.startsWith(TOTEM_PREFIX) || !itemId.endsWith(TOTEM_SUFFIX)) return false;
        String name = itemId.substring(TOTEM_PREFIX.length(), itemId.length() - TOTEM_SUFFIX.length());
        return !SINGLE_PURPOSE.contains(name);
    }

    /** The only code that touches PlayerMob types, so a missing or changed build fails inside the catch. */
    private static final class Hard {
        static int sweep(MinecraftServer server) {
            GlobalLifeStore store = GlobalLifeStore.get(server);
            List<GlobalLifeStore.DeathRecord> saves = store.allRecords().stream()
                .filter(r -> isTotemSave(r.snapshot(), r.carriage() != TrainConfinement.NO_CARRIAGE))
                .toList();
            for (GlobalLifeStore.DeathRecord save : saves) {
                store.remove(save.id());
            }
            GlobalLifeStore.flushPendingWrites();
            return saves.size();
        }
    }
}
