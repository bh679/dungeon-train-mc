package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestSlots;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What each player keeps in the Dungeon Chest, at {@code <instance>/dungeontrain/dungeon_chest/<uuid>.dat}.
 *
 * <p>Outside the world on purpose: a life is a world, thrown away at death, and the chest's whole point is
 * that the same gear is waiting in every Dungeon Chest of every life. One compound per profile (the
 * difficulty, or the test profile, see {@link ProfileKey}); Free Play runs keep their own beside it, so a
 * cheated run can never stock a fair one.</p>
 *
 * <p>A closed chest is <em>staged</em> in memory and written to disk when the player's own data is saved
 * ({@link #flush}, called from {@code DungeonChestSaveEvents} on {@code PlayerEvent.SaveToFile}, logout and
 * server stop). So the chest file and the world's copy of the inventory always come from the same save: a
 * game killed before the next autosave rolls both back together, and nothing put in the chest can come
 * back out of an inventory the world saved earlier.</p>
 *
 * <p>Stacks are registry-serialised, like {@link LoadoutStore}'s, because the file outlives the world whose
 * registries they came from; one that won't parse is dropped, not the whole chest. Writes go to a temp file
 * moved over the real one, and an unreadable file is moved aside as {@code .corrupt}, as
 * {@code PerkProfileStore} does. Server thread only.</p>
 *
 * <p>Path-parameterised so a test can point it at a temp dir; production uses {@link #DEFAULT}.</p>
 */
public final class DungeonChestStore {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String TAG_ITEMS = "Items";
    static final String TAG_SLOT = "Slot";
    static final String TAG_EMERALDS = "Emeralds";

    /** One kept chest: its {@link DungeonChestSlots#SIZE} stacks and its emeralds, which have no limit. */
    public record Chest(List<ItemStack> items, long emeralds) {
        public Chest {
            items = List.copyOf(items);
            emeralds = Math.max(0, emeralds);
        }

        /** Nothing kept. */
        public static Chest empty() {
            List<ItemStack> items = new ArrayList<>(DungeonChestSlots.SIZE);
            for (int i = 0; i < DungeonChestSlots.SIZE; i++) items.add(ItemStack.EMPTY);
            return new Chest(items, 0);
        }
    }

    /** The install-wide store, under {@link PlayerDataPaths#DUNGEON_CHEST}. */
    public static final DungeonChestStore DEFAULT = new DungeonChestStore(null);

    private final Path fixedDir;
    /** Chests closed since the player's data was last saved: uuid to profile to the chest's tag. Server thread. */
    private final Map<UUID, Map<String, CompoundTag>> staged = new HashMap<>();

    /** @param dir the folder holding the per-player files, or null to use {@link PlayerDataPaths}. */
    public DungeonChestStore(Path dir) {
        this.fixedDir = dir;
    }

    /** The profile {@code player}'s Dungeon Chest opens on right now. */
    public static String profileKey(ServerPlayer player) {
        return profileKey(ProfileKey.current(player), ProfileKey.isolated(), RunIntegrity.isCheated(player));
    }

    /**
     * {@link #profileKey(ServerPlayer)} without a player: Free Play keeps its own chest beside the profile's.
     * With difficulties not kept apart ({@link ProfileKey#isolated}), every difficulty shares Normal's chest.
     */
    static String profileKey(String profile, boolean isolated, boolean freePlay) {
        return profileKey(isolated ? profile : DifficultyPartition.LEGACY_KEY, freePlay);
    }

    static String profileKey(String profile, boolean freePlay) {
        return freePlay ? profile + "_freeplay" : profile;
    }

    /** The file holding {@code uuid}'s chests. */
    public Path file(UUID uuid) {
        return dir().resolve(uuid + ".dat");
    }

    /**
     * {@code uuid}'s chest on {@code profile}: {@link DungeonChestSlots#SIZE} stacks, empty where nothing is
     * kept, and its emeralds. A staged chest wins over the file.
     */
    public Chest load(UUID uuid, String profile, HolderLookup.Provider registries) {
        CompoundTag chest = staged.getOrDefault(uuid, Map.of()).get(profile);
        if (chest != null) return chestFrom(chest, registries);
        return chestIn(read(uuid), profile, registries);
    }

    /** Hold {@code chest} as {@code uuid}'s chest on {@code profile} until {@link #flush}. */
    public void stage(UUID uuid, String profile, Chest chest, HolderLookup.Provider registries) {
        staged.computeIfAbsent(uuid, k -> new HashMap<>()).put(profile, chestTag(chest, registries));
    }

    /** Write {@code uuid}'s staged chests to disk, leaving every other profile as it was. */
    public void flush(UUID uuid) {
        Map<String, CompoundTag> chests = staged.remove(uuid);
        if (chests == null || chests.isEmpty()) return;
        CompoundTag root = read(uuid);
        for (Map.Entry<String, CompoundTag> chest : chests.entrySet()) {
            root = withChest(root, chest.getKey(), chest.getValue());
        }
        write(uuid, root);
    }

    /** Write every player's staged chests: the server is stopping. */
    public void flushAll() {
        for (UUID uuid : List.copyOf(staged.keySet())) flush(uuid);
    }

    /** Keep {@code chest} as {@code uuid}'s chest on {@code profile} now. */
    public void save(UUID uuid, String profile, Chest chest, HolderLookup.Provider registries) {
        stage(uuid, profile, chest, registries);
        flush(uuid);
    }

    // ---- pure tag functions ----

    /** The chest {@code root} keeps for {@code profile}. */
    static Chest chestIn(CompoundTag root, String profile, HolderLookup.Provider registries) {
        return chestFrom(root.getCompound(profile), registries);
    }

    /** The chest one tag holds. */
    static Chest chestFrom(CompoundTag chest, HolderLookup.Provider registries) {
        return new Chest(itemsFrom(chest, registries), chest.getLong(TAG_EMERALDS));
    }

    /** The stacks one chest's tag holds. */
    static List<ItemStack> itemsFrom(CompoundTag chest, HolderLookup.Provider registries) {
        List<ItemStack> out = new ArrayList<>(DungeonChestSlots.SIZE);
        for (int i = 0; i < DungeonChestSlots.SIZE; i++) out.add(ItemStack.EMPTY);
        ListTag items = chest.getList(TAG_ITEMS, Tag.TAG_COMPOUND);
        for (int i = 0; i < items.size(); i++) {
            CompoundTag entry = items.getCompound(i);
            int slot = entry.getInt(TAG_SLOT);
            if (slot < 0 || slot >= DungeonChestSlots.SIZE) continue;
            ItemStack stack = parse(registries, entry);
            if (!stack.isEmpty()) out.set(slot, stack);
        }
        return out;
    }

    /** A copy of {@code root} with {@code profile}'s chest replaced by {@code chest}. */
    static CompoundTag withChest(CompoundTag root, String profile, CompoundTag chest) {
        CompoundTag out = root.copy();
        out.put(profile, chest.copy());
        return out;
    }

    /** One chest as a tag: its non-empty stacks, each with its slot, and its emeralds. */
    static CompoundTag chestTag(Chest kept, HolderLookup.Provider registries) {
        List<ItemStack> items = kept.items();
        ListTag list = new ListTag();
        for (int i = 0; i < Math.min(items.size(), DungeonChestSlots.SIZE); i++) {
            ItemStack stack = items.get(i);
            if (stack.isEmpty()) continue;
            CompoundTag entry = (CompoundTag) stack.save(registries, new CompoundTag());
            entry.putInt(TAG_SLOT, i);
            list.add(entry);
        }
        CompoundTag chest = new CompoundTag();
        chest.put(TAG_ITEMS, list);
        if (kept.emeralds() > 0) chest.putLong(TAG_EMERALDS, kept.emeralds());
        return chest;
    }

    private static ItemStack parse(HolderLookup.Provider registries, CompoundTag entry) {
        try {
            return ItemStack.parse(registries, entry).orElse(ItemStack.EMPTY);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Dungeon Chest dropped a stack it could not read: {}", e.toString());
            return ItemStack.EMPTY;
        }
    }

    // ---- disk ----

    private Path dir() {
        return fixedDir != null ? fixedDir : PlayerDataPaths.dir(PlayerDataPaths.DUNGEON_CHEST);
    }

    private CompoundTag read(UUID uuid) {
        Path path = file(uuid);
        if (!Files.isRegularFile(path)) return new CompoundTag();
        try {
            return NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Dungeon Chest save {} unreadable, moving it aside: {}", path, e.toString());
            moveAside(path);
            return new CompoundTag();
        }
    }

    private static void moveAside(Path path) {
        try {
            Files.move(path, path.resolveSibling(path.getFileName() + ".corrupt"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] could not move Dungeon Chest save {} aside: {}", path, e.toString());
        }
    }

    /** Write beside the file and move over it, so a crash mid-write can't cost the player the whole chest. */
    private void write(UUID uuid, CompoundTag root) {
        Path path = file(uuid);
        try {
            Files.createDirectories(path.getParent());
            Path temp = path.resolveSibling(path.getFileName() + ".tmp");
            NbtIo.writeCompressed(root, temp);
            Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] I/O error writing Dungeon Chest save {}: {}", path, e.toString());
        }
    }
}
