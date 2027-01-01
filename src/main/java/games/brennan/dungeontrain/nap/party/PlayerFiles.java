package games.brennan.dungeontrain.nap.party;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.world.PlayerFileWriter;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/** A guest's files in this world: gone once their run is somewhere else, so it can never load twice. */
final class PlayerFiles {

    private static final Logger LOGGER = LogUtils.getLogger();

    private PlayerFiles() {}

    static void delete(MinecraftServer server, UUID player) {
        Path playerData = server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        List<Path> files = List.of(playerData.resolve(player + ".dat"), playerData.resolve(player + ".dat_old"),
            server.getWorldPath(LevelResource.PLAYER_ADVANCEMENTS_DIR).resolve(player + ".json"),
            server.getWorldPath(LevelResource.PLAYER_STATS_DIR).resolve(player + ".json"));
        for (Path file : files) {
            try {
                PlayerFileWriter.shared().drain(file);
                Files.deleteIfExists(file);
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("[DungeonTrain] LAN run: could not remove {}", file, e);
            }
        }
    }
}
