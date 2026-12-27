package games.brennan.dungeontrain.chest;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The note beside an Ender Chest file, and which files it recognises. */
final class ChestFileRecordTest {

    @TempDir
    Path dir;

    private static CompoundTag stack(int slot, String id) {
        CompoundTag t = new CompoundTag();
        t.putByte("Slot", (byte) slot);
        t.putString("id", id);
        t.putInt("count", 1);
        return t;
    }

    private static ListTag chest(String... ids) {
        ListTag list = new ListTag();
        for (int i = 0; i < ids.length; i++) list.add(stack(i, ids[i]));
        return list;
    }

    private static CompoundTag root(Map<String, ListTag> slots) {
        CompoundTag root = new CompoundTag();
        slots.forEach(root::put);
        return root;
    }

    private static Map<String, Set<String>> note(CompoundTag root) {
        Map<String, Set<String>> out = new java.util.HashMap<>();
        ChestFileRecord.fingerprints(root).forEach((slot, print) -> out.put(slot, Set.of(print)));
        return out;
    }

    @Test
    @DisplayName("a fingerprint outlives the file and the order of keys, and nothing else")
    void fingerprint() throws IOException {
        CompoundTag root = root(Map.of("survival", chest("a:b", "c:d"), "survival|hard", new ListTag()));
        Path file = dir.resolve("f.dat");
        NbtIo.writeCompressed(root, file);
        assertEquals(note(root), note(NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap())));
        CompoundTag other = new CompoundTag();
        other.putInt("count", 1);
        other.putString("id", "a:b");
        other.putByte("Slot", (byte) 0);
        assertEquals(ChestSeal.fingerprint(stack(0, "a:b")), ChestSeal.fingerprint(other));
        assertNotEquals(ChestSeal.fingerprint(chest("a:b")), ChestSeal.fingerprint(chest("a:c")));
    }

    @Test
    @DisplayName("an edited, added or emptied slot is a change; an empty new one is not")
    void changed() {
        Map<String, Set<String>> note = note(root(Map.of("survival", chest("a:b"), "adventure", new ListTag())));
        assertTrue(ChestFileRecord.changed(note, root(Map.of("survival", chest("a:b")))).isEmpty());
        assertTrue(ChestFileRecord.changed(note, root(Map.of("survival", chest("a:b"), "survival|easy", new ListTag()))).isEmpty());
        assertEquals(Set.of("survival"), ChestFileRecord.changed(note, root(Map.of("survival", chest("a:b", "a:b")))).keySet());
        assertEquals(Set.of("survival"), ChestFileRecord.changed(note, new CompoundTag()).keySet());
        assertEquals(Set.of("survival|hard"),
            ChestFileRecord.changed(note, root(Map.of("survival", chest("a:b"), "survival|hard", chest("x:y")))).keySet());
    }

    @Test
    @DisplayName("Free Play and perk Test chests are not looked at")
    void unranked() {
        assertTrue(ChestFileRecord.changed(Map.of(), root(Map.of("creative", chest("a:b"), "survival|perktest", chest("a:b")))).isEmpty());
        assertTrue(ChestGuard.isRanked("survival") && ChestGuard.isRanked("survival|peaceful") && ChestGuard.isRanked("adventure"));
    }

    @Test
    @DisplayName("a crash before or after the write leaves a file the note knows; an old copy is a change again")
    void writeAhead() {
        String before = ChestSeal.fingerprint(chest("a:b")), after = ChestSeal.fingerprint(chest("a:b", "c:d"));
        Map<String, Set<String>> ahead = Map.of("survival", Set.of(before, after));
        assertTrue(ChestFileRecord.changed(ahead, root(Map.of("survival", chest("a:b")))).isEmpty());
        assertTrue(ChestFileRecord.changed(ahead, root(Map.of("survival", chest("a:b", "c:d")))).isEmpty());
        assertEquals(1, ChestFileRecord.changed(Map.of("survival", Set.of(after)), root(Map.of("survival", chest("a:b")))).size());
    }

    @Test
    @DisplayName("a note reads back, and an edited or borrowed one is no note at all")
    void seal() throws IOException {
        Path alex = dir.resolve("alex.dat"), steve = dir.resolve("steve.dat");
        Map<String, Set<String>> prints = Map.of("survival", Set.of("aa", "bb"), "survival|hard", Set.of("cc"));
        assertEquals(Optional.empty(), ChestSeal.read(alex));
        assertTrue(ChestSeal.write(alex, prints));
        assertEquals(Optional.of(prints), ChestSeal.read(alex));
        Files.copy(ChestSeal.beside(alex), ChestSeal.beside(steve));
        assertEquals(Optional.empty(), ChestSeal.read(steve));
        Files.writeString(ChestSeal.beside(alex), Files.readString(ChestSeal.beside(alex)).replace("aa", "ab"));
        assertEquals(Optional.empty(), ChestSeal.read(alex));
        ChestSeal.deleteAll(dir);
        assertEquals(List.of(ChestSeal.KEY_FILE), List.of(dir.toFile().list()));
    }

    @Test
    @DisplayName("the newest items taken out of chests are kept, older ones go")
    void undone() throws IOException {
        for (int i = 0; i < ChestUndone.KEPT + 5; i++) ChestUndone.write(dir, 1000, new CompoundTag());
        assertEquals(ChestUndone.KEPT, dir.toFile().list().length);
    }
}
