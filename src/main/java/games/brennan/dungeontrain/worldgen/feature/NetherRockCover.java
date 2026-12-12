package games.brennan.dungeontrain.worldgen.feature;

import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.IntPredicate;

/**
 * Which overworld rock the Nether band covers in netherrack — so that no grey stone shows from inside
 * the Nether.
 *
 * <p>The band's mountain body is real overworld terrain (stone, deepslate, dirt, ores). The core carves
 * its caverns right up against the crossfade, so the cliff it leaves — and the rock just past the core's
 * top/bottom rows — would read as stone from inside. {@link NetherTransitionFeature} repaints only that
 * one-block face; the mountain behind it (and its tunnel) stays stone.</p>
 */
public final class NetherRockCover {

    /**
     * Crossfade columns within this many blocks (edge-waved X) of the real-Nether core are checked for a
     * face looking into the core — a cheap gate before the per-cell neighbour test. Generous on purpose:
     * neighbouring columns' waved X can differ by a few blocks.
     */
    static final int WALL_DEPTH = 16;

    /**
     * Edge-waved X distance from the real-Nether core within which no overworld water is left: the aquifer keeps
     * lush caves dry, the crossfade drain takes lush pools too, and overworld features may not place water.
     * Wider than {@link #WALL_DEPTH} so a pool left further back can't flow out through an opening in the core
     * wall (water spreads 7 blocks on the flat).
     */
    public static final int CORE_DRY_MARGIN = 32;

    private NetherRockCover() {}

    /**
     * True when the core begins within {@code margin} blocks of edge-waved {@code wx} on either side (or
     * {@code wx} is core itself). Pure — {@code isCore} is the cycle's core test. Probes every
     * {@link #WALL_DEPTH} blocks across the span and both ends: a core is one contiguous span at least that
     * wide (the same assumption {@link #isCoreWall} makes), so no core inside the margin slips between probes.
     */
    public static boolean isNearCore(IntPredicate isCore, int wx, int margin) {
        if (isCore.test(wx - margin) || isCore.test(wx + margin)) return true;
        for (int d = -margin + WALL_DEPTH; d < margin; d += WALL_DEPTH) {
            if (isCore.test(wx + d)) return true;
        }
        return false;
    }

    /**
     * What the core-facing wall repaints: overworld rock, and water — a lush pool or aquifer cell left against
     * the core would otherwise pour down the netherrack wall. Lava and every other state are left alone.
     */
    static boolean isCoverable(BlockState s) {
        if (isOverworldRock(s)) return true;
        return s.getFluidState().getType().isSame(net.minecraft.world.level.material.Fluids.WATER);
    }

    /**
     * Overworld rock the band repaints: base stone (stone, deepslate, granite, diorite, andesite, tuff),
     * dirt-family ground, gravel, clay, calcite, dripstone and overworld ores. Never air, fluids,
     * bedrock, Nether blocks or anything built (track, structures).
     */
    static boolean isOverworldRock(BlockState s) {
        if (s.isAir() || !s.getFluidState().isEmpty()) return false;
        // Deeper Darker's ores join the vanilla ore tags, but in the band they are the copied Otherside core.
        if (games.brennan.dungeontrain.worldgen.OthersideCore.isOthersideBlock(s)) return false;
        if (s.is(BlockTags.BASE_STONE_OVERWORLD)) return true;
        if (s.is(BlockTags.DIRT)) return true;
        if (s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY) || s.is(Blocks.CALCITE) || s.is(Blocks.DRIPSTONE_BLOCK)) {
            return true;
        }
        if (s.is(Blocks.NETHER_GOLD_ORE)) return false;   // in #gold_ores, but already Nether
        return s.is(BlockTags.COAL_ORES) || s.is(BlockTags.IRON_ORES) || s.is(BlockTags.COPPER_ORES)
                || s.is(BlockTags.GOLD_ORES) || s.is(BlockTags.REDSTONE_ORES) || s.is(BlockTags.LAPIS_ORES)
                || s.is(BlockTags.DIAMOND_ORES) || s.is(BlockTags.EMERALD_ORES);
    }

    /**
     * True when a crossfade column at edge-waved {@code wx} is near enough the core to possibly face it:
     * the core begins within {@link #WALL_DEPTH} blocks on either side. Pure — {@code isCore} is the
     * cycle's core test.
     */
    static boolean isCoreWall(IntPredicate isCore, int wx) {
        return isCore.test(wx + WALL_DEPTH) || isCore.test(wx - WALL_DEPTH);
    }
}
