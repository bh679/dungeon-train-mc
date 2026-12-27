package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestSets;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestSlots;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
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
 * <p>A changed chest is <em>staged</em> in memory and written to disk together with the player's own data, by
 * {@code block.dungeonchest.DungeonChestCommit}: what was taken out leaves the file first
 * ({@link #flushRemovals}), then the inventory is saved, then the whole chest is written ({@link #flush}).
 * A write that fails keeps the chest staged for the next one.</p>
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

    public static final String TAG_ITEMS = "Items";
    public static final String TAG_SLOT = "Slot";
    public static final String TAG_EMERALDS = "Emeralds";
    /** The life an item was put in during ({@code LifeKey}), on its entry: in that life it comes out free. */
    public static final String TAG_LIFE = "Life";
    /** The sets owned and shown ({@link DungeonChestSets}), each left out while it is only the first. */
    public static final String TAG_SETS = "Sets", TAG_SHOWN = "Shown";

    /**
     * The slot the Tribute Key had (2026-12-09 to 12-14). Saved Tribute Keys load as Trial Keys (an item
     * alias in {@code ModItems}), so what a chest kept there moves into the Trial Key slot on load.
     */
    static final int RETIRED_TRIBUTE_SLOT = 12;
    static final int TRIAL_KEY_SLOT = DungeonChestSlots.FIRST_KEY_SLOT;

    /**
     * One kept chest: its {@link DungeonChestSlots#SIZE} stacks, the life each was put in during (blank when
     * unknown), its emeralds, which have no limit, and the sets owned and shown ({@link DungeonChestSets}).
     * {@code spill} is what a retired slot held that no slot could take: the menu hands it to the player.
     */
    public record Chest(List<ItemStack> items, List<String> lives, long emeralds, int sets, int shown,
                        List<ItemStack> spill) {
        public Chest {
            items = List.copyOf(items);
            lives = List.copyOf(lives);
            emeralds = Math.max(0, emeralds);
            sets = DungeonChestSets.clamp(sets);
            shown = Math.max(sets, DungeonChestSets.clamp(shown));
            spill = List.copyOf(spill);
        }

        /** Only the first set, every item from a life unknown. */
        public Chest(List<ItemStack> items, long emeralds) {
            this(items, noLives(), emeralds, 1, 1, List.of());
        }

        private static List<String> noLives() {
            return Collections.nCopies(DungeonChestSlots.SIZE, "");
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
    /** What the files hold, so an unchanged one is not read again. */
    private final CheckedNbtCache files;

    /** @param dir the folder holding the per-player files, or null to use {@link PlayerDataPaths}. */
    public DungeonChestStore(Path dir) {
        this(dir, new CheckedNbtCache());
    }

    /** {@link #DungeonChestStore(Path)} reaching its files through {@code files}: for a test that refuses some. */
    public DungeonChestStore(Path dir, CheckedNbtCache files) {
        this.fixedDir = dir;
        this.files = files;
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
        return chestIn(readOrEmpty(uuid), profile, registries);
    }

    /**
     * {@link #load} for opening the chest: null when its file can't be read right now. Showing it empty would
     * have the next save put that emptiness over whatever the file holds.
     */
    @Nullable
    public Chest tryLoad(UUID uuid, String profile, HolderLookup.Provider registries) {
        CompoundTag chest = staged.getOrDefault(uuid, Map.of()).get(profile);
        if (chest != null) return chestFrom(chest, registries);
        CompoundTag root = read(uuid);
        return root == null ? null : chestIn(root, profile, registries);
    }

    /** Hold {@code chest} as {@code uuid}'s chest on {@code profile} until {@link #flush}. */
    public void stage(UUID uuid, String profile, Chest chest, HolderLookup.Provider registries) {
        staged.computeIfAbsent(uuid, k -> new HashMap<>()).put(profile, chestTag(chest, registries));
    }

    /** Whether {@code uuid} has a staged chest that is not on disk yet. */
    public boolean hasStaged(UUID uuid) {
        return !staged.getOrDefault(uuid, Map.of()).isEmpty();
    }

    /**
     * Write {@code uuid}'s staged chests to disk, leaving every other profile as it was. False when they
     * could not be written, or the file could not be read to keep the other profiles: they stay staged.
     */
    public boolean flush(UUID uuid) {
        if (!hasStaged(uuid)) return true;
        CompoundTag before = read(uuid);
        if (before == null) return false;
        CompoundTag root = before;
        for (Map.Entry<String, CompoundTag> chest : staged.get(uuid).entrySet()) {
            root = withChest(root, chest.getKey(), chest.getValue());
        }
        // After only taking things out, flushRemovals has already written just this.
        if (!root.equals(before) && !write(uuid, root)) return false;
        staged.remove(uuid);
        return true;
    }

    /**
     * Take out of {@code uuid}'s file what the staged chests no longer hold, adding nothing: the step before
     * the inventory is saved. The chests stay staged. False when the file could not be written.
     */
    public boolean flushRemovals(UUID uuid, HolderLookup.Provider registries) {
        if (!hasStaged(uuid)) return true;
        CompoundTag before = read(uuid);
        if (before == null) return false;
        CompoundTag root = before;
        for (Map.Entry<String, CompoundTag> chest : staged.get(uuid).entrySet()) {
            if (!root.contains(chest.getKey(), Tag.TAG_COMPOUND)) continue;
            root = withChest(root, chest.getKey(),
                common(root.getCompound(chest.getKey()), chest.getValue(), registries));
        }
        return root.equals(before) || write(uuid, root);
    }

    /** {@code uuid}'s chest on {@code profile} as its tag: on disk, or the staged one where there is one. */
    public CompoundTag tag(UUID uuid, String profile, boolean onDisk) {
        CompoundTag chest = onDisk ? null : staged.getOrDefault(uuid, Map.of()).get(profile);
        return (chest != null ? chest : readOrEmpty(uuid).getCompound(profile)).copy();
    }

    /**
     * {@link #tag} as it stands now (the staged chest, else the file) for someone who must not take an unreadable
     * file for an empty chest: null when the file can't be read right now.
     */
    @Nullable
    public CompoundTag tryTag(UUID uuid, String profile) {
        CompoundTag chest = staged.getOrDefault(uuid, Map.of()).get(profile);
        if (chest != null) return chest.copy();
        CompoundTag root = read(uuid);
        return root == null ? null : root.getCompound(profile).copy();
    }

    /**
     * Every chest {@code uuid} has, a staged one before the one on disk: for a backup. Empty when there are none,
     * null when the file does not read; the file is never touched. Shared: never edit it. Server thread.
     */
    @Nullable
    public CompoundTag current(UUID uuid) {
        CompoundTag root = StoredChestFile.read(file(uuid), files);
        Map<String, CompoundTag> waiting = staged.getOrDefault(uuid, Map.of());
        if (waiting.isEmpty()) return root;
        CompoundTag out = root == null ? new CompoundTag() : root;
        for (Map.Entry<String, CompoundTag> chest : waiting.entrySet()) out = withChest(out, chest.getKey(), chest.getValue());
        return out;
    }

    /** {@link #current} without the staged chests. Any thread. */
    @Nullable
    public CompoundTag onDisk(UUID uuid) {
        return StoredChestFile.read(file(uuid));
    }

    /** Put {@code chest} on disk now as {@code uuid}'s chest on {@code profile}. False when it was not written. */
    public boolean replace(UUID uuid, String profile, CompoundTag chest) {
        staged.computeIfAbsent(uuid, k -> new HashMap<>()).put(profile, chest.copy());
        return flush(uuid);
    }

    /** Write every player's staged chests: the server is stopping. */
    public void flushAll() {
        for (UUID uuid : List.copyOf(staged.keySet())) flush(uuid);
    }

    /** Forget what the files hold. What is staged stays. */
    public void clearCache() {
        files.clear();
    }

    /** Keep {@code chest} as {@code uuid}'s chest on {@code profile} now. */
    public void save(UUID uuid, String profile, Chest chest, HolderLookup.Provider registries) {
        stage(uuid, profile, chest, registries);
        flush(uuid);
    }

    // ---- pure tag functions ----

    /**
     * What {@code a} and {@code b} both hold, slot by slot: the smaller count of the same item, and emeralds.
     * The sets are the most either has, so a crash between the steps can't take a set's price without it.
     */
    public static CompoundTag common(CompoundTag a, CompoundTag b, HolderLookup.Provider registries) {
        Chest one = chestFrom(a, registries), two = chestFrom(b, registries);
        List<ItemStack> items = new ArrayList<>(DungeonChestSlots.SIZE);
        for (int i = 0; i < DungeonChestSlots.SIZE; i++) {
            ItemStack x = one.items().get(i), y = two.items().get(i);
            items.add(ItemStack.isSameItemSameComponents(x, y)
                ? x.copyWithCount(Math.min(x.getCount(), y.getCount())) : ItemStack.EMPTY);
        }
        return chestTag(new Chest(items, two.lives(), Math.min(one.emeralds(), two.emeralds()),
            Math.max(one.sets(), two.sets()), Math.max(one.shown(), two.shown()), List.of()), registries);
    }

    /** The chest {@code root} keeps for {@code profile}. */
    static Chest chestIn(CompoundTag root, String profile, HolderLookup.Provider registries) {
        return chestFrom(root.getCompound(profile), registries);
    }

    /** The chest one tag holds. */
    static Chest chestFrom(CompoundTag chest, HolderLookup.Provider registries) {
        List<ItemStack> spill = new ArrayList<>();
        return new Chest(itemsFrom(chest, registries, spill), livesFrom(chest), chest.getLong(TAG_EMERALDS),
            chest.getInt(TAG_SETS), chest.getInt(TAG_SHOWN), spill);
    }

    /** The life each slot's item was put in during, blank where none is saved. */
    private static List<String> livesFrom(CompoundTag chest) {
        List<String> out = new ArrayList<>(Collections.nCopies(DungeonChestSlots.SIZE, ""));
        ListTag items = chest.getList(TAG_ITEMS, Tag.TAG_COMPOUND);
        for (int i = 0; i < items.size(); i++) {
            CompoundTag entry = items.getCompound(i);
            int index = indexOf(entry.getInt(TAG_SLOT));
            if (index >= 0) out.set(index, entry.getString(TAG_LIFE));
        }
        return out;
    }

    /** The number slot {@code index} is saved under: the further sets' come after the retired slot's. */
    static int savedSlot(int index) {
        return index < RETIRED_TRIBUTE_SLOT ? index : index + 1;
    }

    /** The slot saved under {@code saved}, or -1 for the retired one and any this build has no slot for. */
    static int indexOf(int saved) {
        int index = saved < RETIRED_TRIBUTE_SLOT ? saved : saved - 1;
        return saved == RETIRED_TRIBUTE_SLOT || index < 0 || index >= DungeonChestSlots.SIZE ? -1 : index;
    }

    /** The stacks one chest's tag holds. */
    static List<ItemStack> itemsFrom(CompoundTag chest, HolderLookup.Provider registries, List<ItemStack> spill) {
        List<ItemStack> out = new ArrayList<>(DungeonChestSlots.SIZE);
        for (int i = 0; i < DungeonChestSlots.SIZE; i++) out.add(ItemStack.EMPTY);
        ListTag items = chest.getList(TAG_ITEMS, Tag.TAG_COMPOUND);
        for (int i = 0; i < items.size(); i++) {
            CompoundTag entry = items.getCompound(i);
            int slot = entry.getInt(TAG_SLOT);
            if (slot == RETIRED_TRIBUTE_SLOT) {
                ItemStack stack = parse(registries, entry);
                if (!stack.isEmpty()) spill.add(stack);
                continue;
            }
            int index = indexOf(slot);
            if (index < 0) continue;
            ItemStack stack = parse(registries, entry);
            if (!stack.isEmpty()) out.set(index, stack);
        }
        mergeRetired(out, spill);
        return out;
    }

    /**
     * Moves what {@code spill} holds into the Trial Key slot: into an empty one, or onto the same item up to
     * its stack size. What is left stays in {@code spill}.
     */
    static void mergeRetired(List<ItemStack> items, List<ItemStack> spill) {
        for (int i = 0; i < spill.size(); i++) {
            ItemStack moving = spill.get(i);
            ItemStack held = items.get(TRIAL_KEY_SLOT);
            if (held.isEmpty()) {
                items.set(TRIAL_KEY_SLOT, moving);
                spill.remove(i--);
            } else if (ItemStack.isSameItemSameComponents(held, moving)) {
                int moved = Math.min(moving.getCount(), held.getMaxStackSize() - held.getCount());
                if (moved <= 0) continue;
                items.set(TRIAL_KEY_SLOT, held.copyWithCount(held.getCount() + moved));
                if (moved == moving.getCount()) spill.remove(i--);
                else spill.set(i, moving.copyWithCount(moving.getCount() - moved));
            }
        }
    }

    /** A copy of {@code root} with {@code profile}'s chest replaced by {@code chest}. */
    static CompoundTag withChest(CompoundTag root, String profile, CompoundTag chest) {
        CompoundTag out = root.copy();
        out.put(profile, chest.copy());
        return out;
    }

    /** One chest as a tag: its non-empty stacks, each with its slot and life, its emeralds and its sets. */
    static CompoundTag chestTag(Chest kept, HolderLookup.Provider registries) {
        List<ItemStack> items = kept.items();
        ListTag list = new ListTag();
        for (int i = 0; i < Math.min(items.size(), DungeonChestSlots.SIZE); i++) {
            ItemStack stack = items.get(i);
            if (stack.isEmpty()) continue;
            CompoundTag entry = (CompoundTag) stack.save(registries, new CompoundTag());
            entry.putInt(TAG_SLOT, savedSlot(i));
            if (!kept.lives().get(i).isEmpty()) entry.putString(TAG_LIFE, kept.lives().get(i));
            list.add(entry);
        }
        CompoundTag chest = new CompoundTag();
        chest.put(TAG_ITEMS, list);
        if (kept.emeralds() > 0) chest.putLong(TAG_EMERALDS, kept.emeralds());
        if (kept.sets() > 1) chest.putInt(TAG_SETS, kept.sets());
        if (kept.shown() > 1) chest.putInt(TAG_SHOWN, kept.shown());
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

    /**
     * {@code uuid}'s whole file: shared, so never edit it. Null when it can't be read right now
     * ({@link KeptChestFile}): nothing may be written from that.
     */
    @Nullable
    private CompoundTag read(UUID uuid) {
        return KeptChestFile.read(file(uuid), files, "Dungeon Chest save");
    }

    /** {@link #read} for someone only looking: an unreadable file reads as nothing kept. */
    private CompoundTag readOrEmpty(UUID uuid) {
        CompoundTag root = read(uuid);
        return root != null ? root : new CompoundTag();
    }

    /** Write beside the file and move over it, so a crash mid-write can't cost the player the whole chest. */
    private boolean write(UUID uuid, CompoundTag root) {
        Path path = file(uuid);
        try {
            files.write(path, root, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException e) {
            LOGGER.error("[DungeonTrain] I/O error writing Dungeon Chest save {}: {}", path, e.toString());
            return false;
        }
    }
}
