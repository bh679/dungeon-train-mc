package games.brennan.dungeontrain.train;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A mob saved in the editor keeps that plot's carriage tag. It must lose it before it gets its real
 * one, or a trader deep in the train can read the old number and spawn at the wrong level. Also
 * guards the bundled rooms against villagers saved on top of each other (report KAC895JE).
 */
final class BakedContentsTagStripTest {

    private static final String CONTENTS_REL = "src/main/resources/data/dungeontrain/contents";
    private static final String OLD_EDITOR_TAG = CarriageContentsPlacer.contentsTagFor(-1);
    private static final String EDITOR_TAG =
        CarriageContentsPlacer.contentsTagFor(CarriageContentsPlacer.EDITOR_SENTINEL_PIDX);

    private static CompoundTag mob(String... tags) {
        CompoundTag nbt = new CompoundTag();
        nbt.putString("id", "minecraft:villager");
        ListTag list = new ListTag();
        for (String tag : tags) list.add(StringTag.valueOf(tag));
        nbt.put("Tags", list);
        return nbt;
    }

    private static List<String> tagsOf(CompoundTag nbt) {
        List<String> out = new ArrayList<>();
        for (Tag tag : nbt.getList("Tags", Tag.TAG_STRING)) out.add(tag.getAsString());
        return out;
    }

    @Test
    void removesBothEditorTagsAndKeepsTheRest() {
        CompoundTag nbt = mob(OLD_EDITOR_TAG, "dungeontrain_frozen", EDITOR_TAG, "other");

        CarriageContentsPlacer.stripBakedContentsTags(nbt);

        assertEquals(List.of("dungeontrain_frozen", "other"), tagsOf(nbt));
    }

    @Test
    void dropsAnEmptiedListAndToleratesNone() {
        CompoundTag onlyBaked = mob(EDITOR_TAG);
        CarriageContentsPlacer.stripBakedContentsTags(onlyBaked);
        assertFalse(onlyBaked.contains("Tags"));

        CompoundTag none = new CompoundTag();
        CarriageContentsPlacer.stripBakedContentsTags(none);
        assertTrue(none.isEmpty());
    }

    @Test
    void cleansRidersToo() {
        CompoundTag rider = mob(EDITOR_TAG, "rider");
        rider.put("Passengers", listOf(mob(OLD_EDITOR_TAG, "top")));
        CompoundTag mount = mob(EDITOR_TAG);
        mount.put("Passengers", listOf(rider));

        CarriageContentsPlacer.stripBakedContentsTags(mount);

        CompoundTag riderOut = mount.getList("Passengers", Tag.TAG_COMPOUND).getCompound(0);
        assertEquals(List.of("rider"), tagsOf(riderOut));
        assertEquals(List.of("top"),
            tagsOf(riderOut.getList("Passengers", Tag.TAG_COMPOUND).getCompound(0)));
    }

    @Test
    void everyCarriageReadsItsOwnNumber() {
        for (String baked : List.of(OLD_EDITOR_TAG, EDITOR_TAG)) {
            for (int pIdx = -300; pIdx <= 300; pIdx++) {
                CompoundTag nbt = mob(baked);
                CarriageContentsPlacer.stripBakedContentsTags(nbt);
                Set<String> tags = new HashSet<>(tagsOf(nbt));
                tags.add(CarriageContentsPlacer.contentsTagFor(pIdx));
                assertEquals(OptionalInt.of(pIdx), TrainMembership.carriageIndexOf(tags));
            }
        }
    }

    @Test
    void noBundledRoomStacksVillagers() throws IOException {
        List<String> stacked = new ArrayList<>();
        try (Stream<Path> files = Files.list(contentsDir())) {
            for (Path file : files.filter(f -> f.toString().endsWith(".nbt")).toList()) {
                Set<String> spots = new HashSet<>();
                for (CompoundTag entry : villagers(file)) {
                    if (!spots.add(entry.get("pos").toString())) stacked.add(file.getFileName().toString());
                }
            }
        }
        assertEquals(List.of(), stacked, "rooms with villagers saved on the same spot");
    }

    @Test
    void theFarmRoomHasOneVillager() throws IOException {
        assertEquals(1, villagers(contentsDir().resolve("farmy.nbt")).size());
    }

    /** Tests run from a folder below the project root, so look upwards for the rooms. */
    private static Path contentsDir() {
        for (Path dir = Path.of("").toAbsolutePath(); dir != null; dir = dir.getParent()) {
            Path candidate = dir.resolve(CONTENTS_REL);
            if (Files.isDirectory(candidate)) return candidate;
        }
        throw new IllegalStateException(CONTENTS_REL + " not found above " + Path.of("").toAbsolutePath());
    }

    private static List<CompoundTag> villagers(Path file) throws IOException {
        List<CompoundTag> out = new ArrayList<>();
        CompoundTag room = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        for (Tag entry : room.getList("entities", Tag.TAG_COMPOUND)) {
            CompoundTag entity = (CompoundTag) entry;
            if ("minecraft:villager".equals(entity.getCompound("nbt").getString("id"))) out.add(entity);
        }
        return out;
    }

    private static ListTag listOf(CompoundTag only) {
        ListTag list = new ListTag();
        list.add(only);
        return list;
    }
}
