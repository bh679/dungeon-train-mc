package games.brennan.dungeontrain.data.owner;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/** PlayerMob's log of past deaths ({@code playermob/lives.dat}), read from disk before any world is open. */
public final class PastLivesFile {

    static final String FILE = "lives.dat";
    static final String SET_ASIDE = "set-aside";
    /** PlayerMob's two lists: today's, and the one from before it kept a log. */
    private static final List<String> LISTS = List.of("Deaths", "Lives");
    private static final String PLAYER = "UUID";

    private final Path file;

    PastLivesFile(Path playermob) {
        this.file = playermob.resolve(FILE);
    }

    /** Whether {@code player} died in this copy of the game. An unreadable log says no. */
    boolean holds(UUID player) {
        try {
            if (!Files.isRegularFile(file)) return false;
            CompoundTag log = read();
            return LISTS.stream().anyMatch(name -> log.getList(name, Tag.TAG_COMPOUND).stream()
                .anyMatch(life -> isOf(life, player)));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * Leaves only {@code player}'s own deaths, with the whole log kept in {@code set-aside/} first. Returns how many
     * went. PlayerMob numbers deaths from a counter in the same file, which stays.
     */
    int keepOnly(UUID player) throws IOException {
        if (!Files.isRegularFile(file)) return 0;
        CompoundTag log = read();
        int removed = 0;
        for (String name : LISTS) {
            ListTag all = log.getList(name, Tag.TAG_COMPOUND);
            ListTag own = new ListTag();
            all.stream().filter(life -> isOf(life, player)).forEach(own::add);
            if (own.size() == all.size()) continue;
            removed += all.size() - own.size();
            log.put(name, own);
        }
        if (removed == 0) return 0;
        copyAside(file.getParent());
        Path tmp = file.resolveSibling(FILE + ".own.tmp");
        NbtIo.writeCompressed(log, tmp);
        OwnerFiles.replace(tmp, file);
        return removed;
    }

    /** Keeps a copy of the whole log in {@code playermob/set-aside/}, before anything is taken out of it. */
    public static void copyAside(Path playermob) throws IOException {
        Path log = playermob.resolve(FILE);
        if (Files.isRegularFile(log)) Files.copy(log, OwnerFiles.free(playermob.resolve(SET_ASIDE), FILE));
    }

    private CompoundTag read() throws IOException {
        return NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
    }

    private static boolean isOf(Tag life, UUID player) {
        return life instanceof CompoundTag entry && entry.hasUUID(PLAYER) && entry.getUUID(PLAYER).equals(player);
    }
}
