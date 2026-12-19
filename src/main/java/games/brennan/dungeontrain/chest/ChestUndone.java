package games.brennan.dungeontrain.chest;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import net.minecraft.Util;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** What {@link ChestGuard} took out of an Ender Chest, kept on disk so it can be given back. */
final class ChestUndone {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String SUFFIX = ".dat";
    static final int KEPT = 50;

    private ChestUndone() {}

    static void keep(ServerPlayer player, String slot, String why, List<ChestDiff.Placed> added, List<ChestDiff.Placed> removed) {
        long now = System.currentTimeMillis();
        CompoundTag root = new CompoundTag();
        root.putLong("at", now);
        root.putString("slot", slot);
        root.putString("why", why);
        root.put("added", tag(added, player.registryAccess()));
        root.put("removed", tag(removed, player.registryAccess()));
        Path dir = PlayerDataPaths.dir(PlayerDataPaths.CHEST_UNDONE).resolve(player.getUUID().toString());
        Util.ioPool().execute(() -> write(dir, now, root));
    }

    /** Synchronized: two at once would prune each other's listing. */
    static synchronized void write(Path dir, long at, CompoundTag root) {
        try {
            Files.createDirectories(dir);
            Path file = dir.resolve(at + SUFFIX);
            for (int n = 1; Files.exists(file); n++) file = dir.resolve(at + "-" + n + SUFFIX);
            NbtIo.writeCompressed(root, file);
            prune(dir);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Couldn't keep what was taken out of an Ender Chest: {}", e.toString());
        }
    }

    private static void prune(Path dir) throws IOException {
        List<Path> files;
        try (Stream<Path> all = Files.list(dir)) {
            files = all.filter(p -> p.toString().endsWith(SUFFIX))
                .sorted(Comparator.comparingLong(p -> p.toFile().lastModified())).toList();
        }
        for (int i = 0; i < files.size() - KEPT; i++) Files.deleteIfExists(files.get(i));
    }

    /** In the layout vanilla writes {@code EnderItems}. */
    static ListTag tag(List<ChestDiff.Placed> stacks, HolderLookup.Provider registries) {
        ListTag out = new ListTag();
        for (ChestDiff.Placed p : stacks) {
            CompoundTag entry = new CompoundTag();
            entry.putByte("Slot", (byte) p.slot());
            out.add(p.stack().save(registries, entry));
        }
        return out;
    }
}
