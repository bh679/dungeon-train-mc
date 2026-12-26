package games.brennan.dungeontrain.trainperks.builder;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import games.brennan.dungeontrain.worldgen.CycleLayout;
import games.brennan.dungeontrain.worldgen.WorldGenCycle;
import games.brennan.dungeontrain.worldgen.legacy.LegacyBandKind;
import games.brennan.dungeontrain.worldgen.legacy.LegacySpan;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.FallingBlock;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link BonusBlocksPool}: the three block lists, and when the Nether and End ones open up. */
final class BonusBlocksPoolTest {

    private static final Path TAGS = RepoPaths.root().resolve("src/main/resources/data/dungeontrain/tags/block/bonus_blocks");
    private static final long START = 10_000L;
    private static final CycleLayout.Fades FADES =
        new CycleLayout.Fades(232, 0, 300, 120, 500, 600, 600, 10_000, 1500, 1500, 1500, 480);

    private static WorldGenCycle shippedCycle() {
        List<LegacySpan> eras = new ArrayList<>();
        for (LegacyBandKind k : LegacyBandKind.values()) eras.add(new LegacySpan(k, 3000, 480, 6000));
        LegacySpan[] spans = eras.toArray(new LegacySpan[0]);
        List<String> warnings = new ArrayList<>();
        CycleLayout layout = CycleLayout.parse(CycleLayout.DEFAULT_ORDER, FADES, spans, t -> true, warnings::add);
        assertTrue(warnings.isEmpty(), warnings.toString());
        return new WorldGenCycle(START, 10_000, 40, new int[] {1, 2, 4, 8, 15}, 32, 0, 300, 5000,
            120, 500, 5000, 600, 5000, 600, 10_000, 8000, 1500, 5000, 0.3, 0.4, 12_000, 1500, 5000, 8000, 1500, 10_000, 0.08,
            spans, layout, 0);
    }

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    @DisplayName("every listed block exists, is a full plain block with an item, and is listed once")
    void listsAreSound() throws IOException {
        Set<String> seen = new HashSet<>();
        for (String list : List.of("overworld", "nether", "end")) {
            for (JsonElement e : JsonParser.parseString(Files.readString(TAGS.resolve(list + ".json")))
                    .getAsJsonObject().getAsJsonArray("values")) {
                String id = e.getAsString();
                assertTrue(seen.add(id), id + " is listed twice");
                assertTrue(BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(id)), id + " does not exist");
                Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
                assertTrue(block.asItem() != Items.AIR, id + " has no item");
                assertTrue(block.defaultBlockState().isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO),
                    id + " is not a full block");
                assertFalse(block instanceof EntityBlock || block instanceof FallingBlock, id + " is not a plain block");
            }
        }
        assertTrue(seen.size() > 150);
    }

    @Test
    @DisplayName("a dimension opens only once its whole first band is behind, and stays open")
    void opensPastTheFirstBand() {
        assertOpensAfterFirstBand(CycleLayout.Type.NETHER);
        assertOpensAfterFirstBand(CycleLayout.Type.END);
    }

    private static void assertOpensAfterFirstBand(CycleLayout.Type type) {
        WorldGenCycle c = shippedCycle();
        boolean entered = false;
        boolean left = false;
        int openedAt = -1;
        for (int x = 0; x < 600_000; x += 53) {
            boolean inside = (type == CycleLayout.Type.END ? c.endStyleAt(x) : c.netherStyleAt(x)) != null;
            entered |= inside;
            left |= entered && !inside;
            assertEquals(left, BonusBlocksPool.hasPassed(c, type, x), type + " at x=" + x);
            if (left && openedAt < 0) openedAt = x;
        }
        assertTrue(openedAt > START, type + " never opened");
    }

    @Test
    @DisplayName("nothing is past behind the start of the track's bands")
    void closedBehindTheAnchor() {
        WorldGenCycle c = shippedCycle();
        for (int x = -400_000; x < START; x += 997) {
            assertFalse(BonusBlocksPool.hasPassed(c, CycleLayout.Type.NETHER, x));
            assertFalse(BonusBlocksPool.hasPassed(c, CycleLayout.Type.END, x));
        }
    }
}
