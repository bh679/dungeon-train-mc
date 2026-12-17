package games.brennan.dungeontrain.perks.effects.warlock;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What does and doesn't stop Sacrificial Lightning, with the shipped {@code lightning_passes} tag. */
final class LightningPathTest {

    private static final BlockPos POS = new BlockPos(2, 0, 0);
    private static final Set<Block> TAGGED = new HashSet<>();

    @BeforeAll
    static void load() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        try (Reader in = new InputStreamReader(Objects.requireNonNull(LightningPathTest.class.getResourceAsStream(
                "/data/dungeontrain/tags/block/lightning_passes.json")), StandardCharsets.UTF_8)) {
            for (JsonElement value : JsonParser.parseReader(in).getAsJsonObject().getAsJsonArray("values")) {
                String id = value.getAsString();
                if (id.startsWith("#")) {
                    assertEquals("#minecraft:leaves", id, "only the leaves tag is known to this test");
                    continue;
                }
                // one unknown id and the game drops the whole tag
                assertTrue(BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(id)), id);
                TAGGED.add(BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)));
            }
        }
    }

    /** One block at {@link #POS}, air everywhere else. */
    private record OneBlock(BlockState state) implements BlockGetter {
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) {
            return pos.equals(POS) ? state : Blocks.AIR.defaultBlockState();
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return 384; }
        @Override public int getMinBuildHeight() { return -64; }
    }

    /** A level ray through the block at height {@code y} and depth {@code z} of it. */
    private static boolean clear(BlockState state, double y, double z) {
        return LightningPath.clearBlocks(new OneBlock(state), new Vec3(0.5, y, z), new Vec3(5.5, y, z),
            s -> TAGGED.contains(s.getBlock()) || s.getBlock() instanceof LeavesBlock);
    }

    private static boolean clearMiddle(Block block) {
        return clear(block.defaultBlockState(), 0.5, 0.5);
    }

    private static boolean clearUpright(Block trapdoor) {
        return clear(trapdoor.defaultBlockState().setValue(TrapDoorBlock.OPEN, true)
            .setValue(TrapDoorBlock.FACING, net.minecraft.core.Direction.EAST), 0.5, 0.5);
    }

    @Test
    @DisplayName("blocks with gaps in them let it through, even on their solid part")
    void gappyBlocksPass() {
        for (Block b : new Block[] {Blocks.IRON_BARS, Blocks.COPPER_GRATE, Blocks.WAXED_OXIDIZED_COPPER_GRATE,
                Blocks.CHAIN, Blocks.LADDER, Blocks.SCAFFOLDING, Blocks.OAK_LEAVES, Blocks.MANGROVE_ROOTS,
                Blocks.SPAWNER, Blocks.TRIAL_SPAWNER, Blocks.VAULT, Blocks.COBWEB}) {
            assertTrue(clearMiddle(b), b.toString());
        }
        assertTrue(clearUpright(Blocks.OAK_TRAPDOOR));
        assertTrue(clearUpright(Blocks.IRON_TRAPDOOR));
    }

    @Test
    @DisplayName("blocks nothing bumps into let it through")
    void noCollisionPasses() {
        for (Block b : new Block[] {Blocks.TORCH, Blocks.POPPY, Blocks.TALL_GRASS, Blocks.STONE_BUTTON, Blocks.VINE}) {
            assertTrue(clear(b.defaultBlockState(), 0.3, 0.5), b.toString());
        }
    }

    @Test
    @DisplayName("solid blocks, doors and glass stop it")
    void solidBlocksStop() {
        for (Block b : new Block[] {Blocks.STONE, Blocks.GLASS, Blocks.TINTED_GLASS, Blocks.GLASS_PANE}) {
            assertFalse(clearMiddle(b), b.toString());
        }
        assertFalse(clear(Blocks.OAK_DOOR.defaultBlockState()
            .setValue(net.minecraft.world.level.block.DoorBlock.FACING, net.minecraft.core.Direction.EAST), 0.5, 0.5));
        assertFalse(clearUpright(Blocks.SPRUCE_TRAPDOOR));
        assertFalse(clearUpright(Blocks.DARK_OAK_TRAPDOOR));
    }

    @Test
    @DisplayName("a small block stops it only where the block is")
    void smallShapesStopOnlyWhereTheyAre() {
        BlockState slab = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        assertFalse(clear(slab, 0.3, 0.5));
        assertTrue(clear(slab, 0.7, 0.5));
        BlockState post = Blocks.OAK_FENCE.defaultBlockState();
        assertFalse(clear(post, 0.5, 0.5));
        assertTrue(clear(post, 0.5, 0.2));
        BlockState rails = post.setValue(FenceBlock.NORTH, true).setValue(FenceBlock.SOUTH, true);
        assertFalse(clear(rails, 0.6, 0.2), "a rail");
        assertTrue(clear(rails, 0.2, 0.2), "under the rails");
        assertTrue(clear(rails, 1.2, 0.5), "over a fence, though its collision is that tall");
    }

    @Test
    @DisplayName("the server's aim points all lie inside the target")
    void aimPointsInsideBox() {
        AABB box = new AABB(10, 64, -3, 10.6, 65.95, -2.4);
        for (Vec3 p : LightningPath.aimPoints(box)) assertTrue(box.contains(p), p.toString());
    }
}
