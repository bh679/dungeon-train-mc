package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * A copy of an Ender Chest taken just before a new run wipes it, under {@code dungeontrain/chest-wiped/<uuid>/}.
 * The first of each slot is kept for good, then the latest {@link #RECENT}. Nothing in the game reads them:
 * they are for putting a player's things back by hand ({@code scripts/restore/decode-player-items.py --ecp},
 * which they are laid out for: one list of items per slot).
 */
public final class EnderChestWipeCopies {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final int RECENT = 10;
    private static final String FIRST = "first-";
    private static final String EXT = ".dat";

    private final Path root;

    /** @param root the folder holding one folder per player */
    public EnderChestWipeCopies(Path root) {
        this.root = root;
    }

    /** False when the copy could not be written; then the chest must not be wiped. */
    public boolean keep(UUID player, String slot, Supplier<ListTag> chest, long now) {
        Path dir = root.resolve(player.toString());
        String name = slot.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
        try {
            CompoundTag tag = new CompoundTag();
            tag.put(slot, chest.get());
            Path first = dir.resolve(FIRST + name + EXT);
            EnderChestOlderItems.writeWhole(Files.exists(first) ? free(dir, now, name) : first, tag);
        } catch (IOException | RuntimeException e) {
            LOGGER.error("[DungeonTrain] Couldn't copy {}'s Ender Chest", player, e);
            return false;
        }
        prune(dir);
        return true;
    }

    private static Path free(Path dir, long now, String name) {
        long at = now;
        while (Files.exists(dir.resolve(at + "-" + name + EXT))) at++;
        return dir.resolve(at + "-" + name + EXT);
    }

    private static void prune(Path dir) {
        try (Stream<Path> files = Files.list(dir)) {
            List<Path> recent = files.filter(p -> p.getFileName().toString().matches("\\d+-.*\\.dat"))
                .sorted(Comparator.comparingLong(EnderChestWipeCopies::time).reversed()).toList();
            for (Path old : recent.subList(Math.min(RECENT, recent.size()), recent.size())) Files.delete(old);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't tidy {}: {}", dir, e.toString());
        }
    }

    private static long time(Path copy) {
        String name = copy.getFileName().toString();
        return Long.parseLong(name.substring(0, name.indexOf('-')));
    }
}
