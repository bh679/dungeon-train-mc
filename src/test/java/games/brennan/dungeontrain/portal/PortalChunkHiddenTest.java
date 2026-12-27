package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.editor.BlockVariantPrefabStore;
import games.brennan.dungeontrain.editor.VariantState;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which chunk dimension rooms hide a block, what it is, and where it may go. */
class PortalChunkHiddenTest {

    private static final int W = 16;
    private static final int H = 32;
    private static final int ROOMS = 20_000;
    private static final long WORLD = 4242L;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static int cell(int x, int y, int z) {
        return (y * W + z) * W + x;
    }

    /** Stone up to row 9, air above. */
    private static BlockState[] plain() {
        BlockState[] out = new BlockState[W * W * H];
        for (int i = 0; i < out.length; i++) {
            out[i] = (i / (W * W) <= 9 ? Blocks.STONE : Blocks.AIR).defaultBlockState();
        }
        return out;
    }

    private static void fill(BlockState[] states, Block block, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int y = y0; y <= y1; y++) {
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) states[cell(x, y, z)] = block.defaultBlockState();
            }
        }
    }

    private static PortalChunkSlice slice(BlockState[] states) {
        return new PortalChunkSlice(PortalChunkTerrain.Source.OVERWORLD, W, H, states, Map.of(), List.of());
    }

    private static List<PortalChunkHidingSpots.Spot> find(BlockState[] states, List<BoundingBox> boxes, long seed) {
        return PortalChunkHidingSpots.find(slice(states), slice(plain()), boxes, new Random(seed));
    }

    @Test
    @DisplayName("Four rooms in five hide a block, and a room always gives the same answer")
    void fourRoomsInFive() {
        int hiding = 0;
        for (int pair = 0; pair < ROOMS; pair++) {
            long seed = PortalChunkHidden.seedFor(WORLD, pair, 0);
            assertEquals(seed, PortalChunkHidden.seedFor(WORLD, pair, 0));
            if (PortalChunkHidden.hides(seed)) hiding++;
        }
        assertEquals(0.8, hiding / (double) ROOMS, 0.02);
    }

    @Test
    @DisplayName("The shipped variant draws loot, loot_irongold and pot at 1 : 10 : 5 among the rooms that hide one")
    void shippedWeights() {
        List<VariantState> states = BlockVariantPrefabStore.load(PortalChunkHidden.PREFAB).orElseThrow();
        Map<String, Integer> drawn = new HashMap<>();
        int hiding = 0;
        for (int pair = 0; pair < ROOMS; pair++) {
            long seed = PortalChunkHidden.seedFor(WORLD, pair, 0);
            if (!PortalChunkHidden.hides(seed)) continue;
            hiding++;
            VariantState picked = PortalChunkHidden.pick(states, seed);
            assertTrue(picked.state().is("pot".equals(picked.linkedLootPrefabId()) ? Blocks.DECORATED_POT : Blocks.CHEST));
            drawn.merge(picked.linkedLootPrefabId(), 1, Integer::sum);
        }
        assertEquals(3, drawn.size());
        assertEquals(1 / 16.0, drawn.get("loot") / (double) hiding, 0.015);
        assertEquals(10 / 16.0, drawn.get("loot_irongold") / (double) hiding, 0.02);
        assertEquals(5 / 16.0, drawn.get("pot") / (double) hiding, 0.02);
    }

    @Test
    @DisplayName("Every spot opens onto air or water above, and has something under it")
    void spotsAreOpen() {
        BlockState[] states = plain();
        fill(states, Blocks.WATER, 0, 8, 0, 6, 9, 15);
        fill(states, Blocks.AIR, 8, 3, 8, 12, 5, 12);
        PortalChunkSlice slice = slice(states);
        List<PortalChunkHidingSpots.Spot> spots = find(states, List.of(), 1);
        assertFalse(spots.isEmpty());
        for (PortalChunkHidingSpots.Spot spot : spots) {
            int x = slice.xOf(spot.index()), y = slice.yOf(spot.index()), z = slice.zOf(spot.index());
            assertTrue(PortalChunkHidingSpots.isOpen(slice.at(x, y + 1, z)));
            assertFalse(PortalChunkHidingSpots.isOpen(slice.at(x, y - 1, z)));
        }
    }

    @Test
    @DisplayName("A structure is used whenever the room has one; its box alone does not make terrain part of it")
    void structureFirst() {
        BlockState[] states = plain();
        fill(states, Blocks.AIR, 1, 3, 1, 5, 5, 5);
        fill(states, Blocks.OAK_PLANKS, 9, 10, 9, 12, 10, 12);
        List<BoundingBox> box = List.of(new BoundingBox(8, 0, 8, 14, 15, 14));
        for (int seed = 0; seed < 50; seed++) {
            List<PortalChunkHidingSpots.Spot> spots = find(states, box, seed);
            assertEquals(PortalChunkHidingSpots.Place.STRUCTURE, spots.get(0).place());
        }
        assertTrue(find(plain(), box, 1).stream()
            .noneMatch(s -> s.place() == PortalChunkHidingSpots.Place.STRUCTURE));
    }

    @Test
    @DisplayName("With no structure, caves, trees and open ground are each chosen about a third of the time")
    void otherPlacesShareEvenly() {
        BlockState[] states = plain();
        fill(states, Blocks.AIR, 1, 3, 1, 5, 5, 5);
        fill(states, Blocks.OAK_LOG, 10, 10, 10, 10, 14, 10);
        fill(states, Blocks.OAK_LEAVES, 9, 14, 9, 11, 15, 11);
        Map<PortalChunkHidingSpots.Place, Integer> chosen = new HashMap<>();
        int runs = 600;
        for (int seed = 0; seed < runs; seed++) {
            chosen.merge(find(states, List.of(), PortalChunkHidden.seedFor(WORLD, seed, 0)).get(0).place(), 1, Integer::sum);
        }
        assertEquals(3, chosen.size());
        chosen.values().forEach(n -> assertEquals(1 / 3.0, n / (double) runs, 0.08));
    }

    @Test
    @DisplayName("A pond bed under a roof or a thin overhang is open ground, not a cave")
    void overhangIsNotACave() {
        BlockState[] ground = plain();
        fill(ground, Blocks.WATER, 2, 7, 2, 12, 9, 12);
        fill(ground, Blocks.STONE, 2, 14, 2, 6, 15, 12);
        BlockState[] states = ground.clone();
        fill(states, Blocks.OAK_PLANKS, 7, 14, 2, 12, 18, 12);
        for (int seed = 0; seed < 20; seed++) {
            assertTrue(PortalChunkHidingSpots.find(slice(states), slice(ground), List.of(), new Random(seed)).stream()
                .noneMatch(s -> s.place() == PortalChunkHidingSpots.Place.CAVE));
        }
    }

    @Test
    @DisplayName("A block with a torch on its side, or one that cannot be broken, is never swapped out")
    void keepsWhatHoldsSomething() {
        BlockState[] states = plain();
        fill(states, Blocks.BEDROCK, 0, 9, 0, 15, 9, 15);
        states[cell(5, 10, 5)] = Blocks.STONE.defaultBlockState();
        states[cell(6, 10, 5)] = Blocks.WALL_TORCH.defaultBlockState();
        for (int seed = 0; seed < 20; seed++) {
            for (PortalChunkHidingSpots.Spot spot : find(states, List.of(), seed)) {
                assertTrue(states[spot.index()].isAir(), "only open cells are left to use");
            }
        }
    }

    @Test
    @DisplayName("A room with nowhere to hide a block is left as it is")
    void nowhereToHide() {
        BlockState[] states = plain();
        fill(states, Blocks.AIR, 0, 0, 0, 15, 31, 15);
        PortalChunkSlice slice = slice(states);
        for (int pair = 0; pair < 20; pair++) {
            assertNull(PortalChunkHidden.plan(slice, slice, List.of(), WORLD, pair, 0).hidden());
        }
    }

    @Test
    @DisplayName("The hidden block survives the slice being diffed against its ground")
    void keptThroughTheDiff() {
        PortalChunkSlice ground = slice(plain());
        int pair = 0;
        while (!PortalChunkHidden.hides(PortalChunkHidden.seedFor(WORLD, pair, 0))) pair++;
        PortalChunkSlice hiding = PortalChunkHidden.plan(slice(plain()), ground, List.of(), WORLD, pair, 0);
        assertNotNull(hiding.hidden());
        assertEquals(hiding.hidden(), PortalChunkDecorationDiff.attach(ground, hiding).hidden());
        assertNull(ground.hidden());
    }

    @Test
    @DisplayName("Spots in a doorway's path are refused")
    void doorwaysStayClear() {
        List<BlockPos> doors = List.of(new BlockPos(0, 64, 8));
        assertTrue(PortalChunkHidden.nearDoor(new BlockPos(2, 65, 9), doors));
        assertFalse(PortalChunkHidden.nearDoor(new BlockPos(2, 65, 11), doors));
        assertFalse(PortalChunkHidden.nearDoor(new BlockPos(6, 65, 8), doors));
    }
}
