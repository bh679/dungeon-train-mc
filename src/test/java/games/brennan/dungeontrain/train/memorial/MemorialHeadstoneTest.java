package games.brennan.dungeontrain.train.memorial;

import games.brennan.dungeontrain.editor.CarriageContentsVariantBlocks;
import games.brennan.dungeontrain.editor.VariantDoc;
import games.brennan.dungeontrain.editor.VariantState;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a memorial room rolls: how its headstone stands, and the block variants of its template. */
final class MemorialHeadstoneTest {

    private static final int ROLLS = 20_000;
    private static final Vec3i SIZE = new Vec3i(MemorialLayout.LENGTH, MemorialLayout.HEIGHT, MemorialLayout.WIDTH);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static double share(java.util.function.Predicate<MemorialHeadstone> which) {
        return LongStream.range(0, ROLLS).mapToObj(MemorialHeadstone::roll).filter(which).count() / (double) ROLLS;
    }

    @Test
    @DisplayName("mostly one tall, sometimes two, very rarely three; rarely the sign on top")
    void chances() {
        assertEquals(0.72, share(h -> h.height() == 1), 0.02);
        assertEquals(0.25, share(h -> h.height() == 2), 0.02);
        assertEquals(0.03, share(h -> h.height() == 3), 0.01);
        assertEquals(0.10, share(MemorialHeadstone::signOnTop), 0.01);
        assertEquals(0.10, share(h -> h.height() > 1 && h.signOnTop()) / 0.28, 0.03, "height and sign roll apart");
    }

    @Test
    void theSameMemorialAlwaysStandsTheSame() {
        assertEquals(MemorialHeadstone.roll(77), MemorialHeadstone.roll(77));
    }

    @Test
    void standingSignKeepsItsWoodAndFacesTheReader() {
        BlockState sign = MemorialHeadstone.standing(Blocks.SPRUCE_WALL_SIGN, Direction.WEST);
        assertEquals(Blocks.SPRUCE_SIGN, sign.getBlock());
        assertEquals(4, sign.getValue(StandingSignBlock.ROTATION));
    }

    @Test
    @DisplayName("the template's variants: many headstones and graves, and a path that is whole or not there")
    void variants() {
        VariantDoc doc = CarriageContentsVariantBlocks.loadFor(games.brennan.dungeontrain.train.CarriageContents.custom("memorial"), SIZE);
        Set<BlockState> stones = new HashSet<>();
        Set<BlockState> graves = new HashSet<>();
        Set<BlockState> paths = new HashSet<>();
        for (int carriage = 0; carriage < 400; carriage++) {
            stones.add(pick(doc, new BlockPos(5, 0, 2), carriage));
            graves.add(pick(doc, new BlockPos(MemorialLayout.GRAVE_SAMPLE.x(), 0, MemorialLayout.GRAVE_SAMPLE.z()), carriage));
            List<BlockState> path = new java.util.ArrayList<>();
            for (MemorialLayout.Cell c : MemorialLayout.WALK) path.add(pick(doc, new BlockPos(c.x(), 0, c.z()), carriage));
            assertEquals(path.get(0), path.get(1), "half a path in carriage " + carriage);
            paths.add(path.get(0));
        }
        assertEquals(8, stones.size());
        assertEquals(7, graves.size());
        assertEquals(2, paths.size());
        assertTrue(paths.contains(Blocks.DIRT_PATH.defaultBlockState()));
    }

    private static BlockState pick(VariantDoc doc, BlockPos cell, int carriage) {
        VariantState picked = doc.resolve(cell, 4242L, carriage);
        return picked.state();
    }
}
