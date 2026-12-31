package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.train.CarriageSnapshotTemplate;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every room the mod ships, turned twice, is the room it was. */
class PortalRoomTurnBundledRoomsTest {

    private static final Set<String> HORIZONTAL = Set.of("north", "south", "east", "west");

    private static HolderGetter<Block> blocks;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        blocks = BuiltInRegistries.BLOCK.asLookup();
    }

    private static List<Path> rooms() throws IOException {
        Path folder = RepoPaths.resources().resolve("data/dungeontrain/portals/room");
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(f -> f.getFileName().toString().endsWith(".nbt")).sorted().toList();
        }
    }

    private static CompoundTag snapshotOf(Path room) throws IOException {
        CompoundTag template = NbtIo.readCompressed(room, NbtAccounter.unlimitedHeap());
        return CarriageSnapshotTemplate.withoutAir(CarriageSnapshotTemplate.fromTemplateTag(template));
    }

    /**
     * A snapshot's cells by place, each as what it means: a block this game knows as the state its
     * tag reads to (a turn rewrites such a tag in full, which an older file's tag may not be), and
     * any other block as its tag.
     */
    private static TreeMap<String, String> meaning(CompoundTag snapshot) {
        TreeMap<String, String> out = new TreeMap<>();
        ListTag cells = snapshot.getList("cells", Tag.TAG_COMPOUND);
        for (int i = 0; i < cells.size(); i++) {
            CompoundTag cell = cells.getCompound(i);
            int[] p = cell.getIntArray("p");
            CompoundTag state = cell.getCompound("s");
            String block = known(state) ? NbtUtils.readBlockState(blocks, state).toString() : state.toString();
            String data = cell.contains("b") ? cell.getCompound("b").toString() : "";
            out.put(p[0] + "," + p[1] + "," + p[2], block + " " + data);
        }
        return out;
    }

    private static boolean known(CompoundTag state) {
        ResourceLocation name = ResourceLocation.tryParse(state.getString("Name"));
        return name != null && blocks.get(ResourceKey.create(Registries.BLOCK, name)).isPresent();
    }

    @Test
    @DisplayName("Turning a bundled room twice gives the room back")
    void turnTwice() throws IOException {
        List<Path> rooms = rooms();
        assertTrue(rooms.size() > 50, "only " + rooms.size() + " bundled rooms found");
        List<String> wrong = new ArrayList<>();
        for (Path room : rooms) {
            CompoundTag snapshot = snapshotOf(room);
            CompoundTag before = snapshot.copy();
            CompoundTag once = PortalRoomTurn.turn(snapshot, blocks);
            CompoundTag twice = PortalRoomTurn.turn(once, blocks);
            assertEquals(before, snapshot, () -> room.getFileName() + " was changed by its own turn");
            assertEquals(meaning(snapshot).size(), meaning(once).size(), () -> room.getFileName() + " lost cells");
            if (!meaning(snapshot).equals(meaning(twice))) wrong.add(room.getFileName().toString());
        }
        assertEquals(List.of(), wrong, "rooms that two turns do not give back");
    }

    @Test
    @DisplayName("No block in a bundled room keeps a sideways facing the turn should have changed")
    void facingsThatDoNotTurn() throws IOException {
        Set<String> stuck = new TreeSet<>();
        for (Path room : rooms()) {
            CompoundTag snapshot = snapshotOf(room);
            ListTag before = snapshot.getList("cells", Tag.TAG_COMPOUND);
            ListTag after = PortalRoomTurn.turn(snapshot, blocks).getList("cells", Tag.TAG_COMPOUND);
            for (int i = 0; i < before.size(); i++) {
                CompoundTag state = before.getCompound(i).getCompound("s");
                String facing = state.getCompound("Properties").getString("facing");
                if (!HORIZONTAL.contains(facing)) continue;
                String turned = after.getCompound(i).getCompound("s").getCompound("Properties").getString("facing");
                if (facing.equals(turned)) stuck.add(state.getString("Name"));
            }
        }
        // A block that stays put here would face into its wall in the copy. One that does not turn
        // itself needs a rule of its own in PortalRoomTurn, as block paintings have.
        assertEquals(Set.of(), stuck, "blocks in bundled rooms whose sideways facing the turn did not change");
    }
}
