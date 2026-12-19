package games.brennan.dungeontrain.chest;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.enderchestpersistence.EnderChestStore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Notices a ranked Ender Chest whose file changed while no game was running: beside EnderChestPersistence's
 * file sits a sealed note of a fingerprint per slot ({@link ChestSeal}). The note is written ahead of each
 * write, holding the new fingerprint as well as the old, and narrowed to what the file holds afterwards, so a
 * crash at any point leaves a file the note knows.
 *
 * <p>Fingerprints are of the file's own data, never of loaded items, so a game update or a removed mod is no
 * change. Only told to the relay, and nothing is undone: an older game version shares the file without keeping
 * the note. No note means there is nothing to compare with yet. Server thread only, but for {@link #clear}.</p>
 */
public final class ChestFileRecord {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** What each player's note on disk says now. */
    private static final Map<UUID, Map<String, Set<String>>> NOTES = new ConcurrentHashMap<>();
    /** Players with a write since their note was last narrowed. */
    private static final Set<UUID> PENDING = ConcurrentHashMap.newKeySet();

    /** The contents last fingerprinted for each player, so a save of an unchanged chest costs a comparison. */
    private static final Map<UUID, Printed> LAST = new ConcurrentHashMap<>();

    private record Printed(List<ItemStack> stacks, String print) {}

    private ChestFileRecord() {}

    /** The ranked slots of {@code player}'s file that changed since we last wrote it, with what they hold now. */
    static Map<String, ListTag> check(UUID player) {
        NOTES.remove(player);
        PENDING.remove(player);
        LAST.remove(player);
        if (!EnderChestLockBridge.isActive()) return Map.of();
        try {
            Path file = EnderChestStore.file(player);
            Optional<Map<String, Set<String>>> note = ChestSeal.read(file);
            Optional<CompoundTag> root = read(file);
            if (note.isEmpty() || root.isEmpty()) return Map.of();
            Map<String, ListTag> changed = changed(note.get(), root.get());
            if (!changed.isEmpty()) {
                LOGGER.info("[DungeonTrain] Ender Chest file of {}: slot(s) {} are not as this game last wrote them; left as they are",
                    player, changed.keySet());
            }
            return changed;
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't compare the Ender Chest file of {}: {}", player, e.toString());
            return Map.of();
        }
    }

    /** Pure: the slots of {@code root} whose fingerprint is none of {@code note}'s. */
    static Map<String, ListTag> changed(Map<String, Set<String>> note, CompoundTag root) {
        Map<String, ListTag> out = new TreeMap<>();
        Map<String, String> now = fingerprints(root);
        String empty = ChestSeal.fingerprint(new ListTag());
        for (Map.Entry<String, String> e : now.entrySet()) {
            if (!note.getOrDefault(e.getKey(), Set.of(empty)).contains(e.getValue())) out.put(e.getKey(), root.getList(e.getKey(), Tag.TAG_COMPOUND));
        }
        for (Map.Entry<String, Set<String>> e : note.entrySet()) {
            if (!now.containsKey(e.getKey()) && !e.getValue().contains(empty)) out.put(e.getKey(), new ListTag());
        }
        return out;
    }

    /** Pure: one fingerprint per ranked slot that {@code root} has. */
    static Map<String, String> fingerprints(CompoundTag root) {
        Map<String, String> out = new TreeMap<>();
        for (String slot : root.getAllKeys()) {
            if (root.contains(slot, Tag.TAG_LIST) && ChestGuard.isRanked(slot)) out.put(slot, ChestSeal.fingerprint(root.get(slot)));
        }
        return out;
    }

    /** {@code player}'s live chest is about to be written: note that it may be what the file holds. */
    static void ahead(ServerPlayer player) {
        String slot = ChestGuard.slotOf(player);
        if (slot == null) return;
        Map<String, Set<String>> note = NOTES.get(player.getUUID());
        if (note == null) return;
        String next = print(player);
        Set<String> known = note.getOrDefault(slot, Set.of(ChestSeal.fingerprint(new ListTag())));
        if (known.contains(next)) return;
        Map<String, Set<String>> wider = new HashMap<>(note);
        Set<String> both = new LinkedHashSet<>(known);
        both.add(next);
        wider.put(slot, Set.copyOf(both));
        PENDING.add(player.getUUID());
        write(player.getUUID(), wider);
    }

    private static String print(ServerPlayer player) {
        PlayerEnderChestContainer chest = player.getEnderChestInventory();
        Printed last = LAST.get(player.getUUID());
        if (last != null && ItemStack.listMatches(last.stacks(), chest.getItems())) return last.print();
        String print = ChestSeal.fingerprint(chest.createTag(player.registryAccess()));
        LAST.put(player.getUUID(), new Printed(ChestDiff.copies(chest.getItems()), print));
        return print;
    }

    /** Whatever was to be written is: the note goes back to exactly what the file holds. */
    static void written(UUID player) {
        if (PENDING.contains(player)) seal(player);
    }

    /** Note {@code player}'s file as it stands now. */
    static void seal(UUID player) {
        if (!EnderChestLockBridge.isActive()) return;
        Optional<CompoundTag> root = read(EnderChestStore.file(player));
        // Not readable: the wider note still covers whatever it turns out to hold.
        if (root.isEmpty()) return;
        Map<String, Set<String>> note = new HashMap<>();
        fingerprints(root.get()).forEach((slot, print) -> note.put(slot, Set.of(print)));
        PENDING.remove(player);
        write(player, note);
    }

    private static void write(UUID player, Map<String, Set<String>> note) {
        if (note.equals(NOTES.get(player))) return;
        if (ChestSeal.write(EnderChestStore.file(player), note)) NOTES.put(player, Map.copyOf(note));
    }

    /** The whole file; an empty tag when there is none, empty when it does not read. */
    private static Optional<CompoundTag> read(Path file) {
        try {
            return Optional.of(Files.isRegularFile(file) ? NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()) : new CompoundTag());
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** {@code player}'s chest file was deleted on purpose: start over. */
    public static void clear(UUID player) {
        NOTES.remove(player);
        ChestSeal.delete(EnderChestStore.file(player));
    }

    /** The files in {@code store} were replaced from a backup: start over for everyone. */
    public static void clearAll(Path store) {
        NOTES.clear();
        ChestSeal.deleteAll(store);
    }

    static void forgetAll() {
        NOTES.clear();
        PENDING.clear();
        LAST.clear();
    }
}
