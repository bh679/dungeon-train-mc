package games.brennan.dungeontrain.template;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link TemplateDecor#entityEntries} must hand {@code spawn} exactly the list
 * {@link StructureTemplate#save} would have written — it replaced that save on every stamp.
 */
class TemplateDecorEntityEntriesTest {

    private static ListTag doubles(double... v) {
        ListTag list = new ListTag();
        for (double d : v) list.add(DoubleTag.valueOf(d));
        return list;
    }

    private static ListTag ints(int... v) {
        ListTag list = new ListTag();
        for (int i : v) list.add(IntTag.valueOf(i));
        return list;
    }

    private static CompoundTag entity(String id, double x, double y, double z, int bx, int by, int bz) {
        CompoundTag nbt = new CompoundTag();
        nbt.putString("id", id);
        nbt.putInt("TileX", bx);
        nbt.putInt("TileY", by);
        nbt.putInt("TileZ", bz);
        nbt.putByte("Facing", (byte) 3);
        CompoundTag e = new CompoundTag();
        e.put("pos", doubles(x, y, z));
        e.put("blockPos", ints(bx, by, bz));
        e.put("nbt", nbt);
        return e;
    }

    private static StructureTemplate template(CompoundTag... entities) {
        CompoundTag tag = new CompoundTag();
        tag.put("size", ints(4, 3, 5));
        ListTag palette = new ListTag();
        CompoundTag stone = new CompoundTag();
        stone.putString("Name", "minecraft:stone");
        palette.add(stone);
        tag.put("palette", palette);
        ListTag blocks = new ListTag();
        CompoundTag block = new CompoundTag();
        block.put("pos", ints(1, 0, 2));
        block.putInt("state", 0);
        blocks.add(block);
        tag.put("blocks", blocks);
        ListTag list = new ListTag();
        for (CompoundTag e : entities) list.add(e);
        tag.put("entities", list);
        StructureTemplate t = new StructureTemplate();
        t.load(BuiltInRegistries.BLOCK.asLookup(), tag);
        return t;
    }

    private static void assertMatchesSave(StructureTemplate t) {
        ListTag saved = t.save(new CompoundTag()).getList("entities", Tag.TAG_COMPOUND);
        List<CompoundTag> read = TemplateDecor.entityEntries(t);
        assertEquals(saved.size(), read.size());
        for (int i = 0; i < saved.size(); i++) {
            assertEquals(saved.getCompound(i), read.get(i), "entry " + i);
        }
    }

    /**
     * Every template the mod ships, read the new way and the old way. The bundled set is what every
     * stamp site actually hands {@code spawn}, so this is the identity check on real data: the portal
     * rooms and whole rooms with paintings and frames, and the hundreds with no entities at all.
     */
    @Test
    void everyBundledTemplateMatchesSave() throws java.io.IOException {
        java.nio.file.Path root = games.brennan.dungeontrain.RepoPaths.resources().resolve("data/dungeontrain");
        List<java.nio.file.Path> files;
        try (java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files.walk(root)) {
            files = walk.filter(p -> p.toString().endsWith(".nbt")).sorted().toList();
        }
        int withEntities = 0;
        for (java.nio.file.Path file : files) {
            CompoundTag tag = net.minecraft.nbt.NbtIo.readCompressed(file, net.minecraft.nbt.NbtAccounter.unlimitedHeap());
            StructureTemplate t = new StructureTemplate();
            t.load(BuiltInRegistries.BLOCK.asLookup(), tag);
            if (!TemplateDecor.entityEntries(t).isEmpty()) withEntities++;
            ListTag saved = t.save(new CompoundTag()).getList("entities", Tag.TAG_COMPOUND);
            List<CompoundTag> read = TemplateDecor.entityEntries(t);
            assertEquals(saved.size(), read.size(), file.toString());
            for (int i = 0; i < saved.size(); i++) {
                assertEquals(saved.getCompound(i), read.get(i), file + " entry " + i);
            }
        }
        assertTrue(files.size() > 100, "found only " + files.size() + " bundled templates under " + root);
        assertTrue(withEntities > 0, "no bundled template carries entities: the check proved nothing");
    }

    @Test
    void noEntitiesIsEmpty() {
        StructureTemplate t = template();
        assertTrue(TemplateDecor.entityEntries(t).isEmpty());
        assertMatchesSave(t);
    }

    @Test
    void entriesMatchSaveInOrder() {
        StructureTemplate t = template(
            entity("minecraft:painting", 1.5, 1.5, 0.03125, 1, 1, 0),
            entity("minecraft:item_frame", 2.96875, 1.5, 3.5, 2, 1, 3),
            entity("minecraft:armor_stand", 0.5, 0.0, 4.5, 0, 0, 4));
        assertEquals(3, TemplateDecor.entityEntries(t).size());
        assertMatchesSave(t);
    }
}
