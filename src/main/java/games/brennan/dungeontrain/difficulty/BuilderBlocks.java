package games.brennan.dungeontrain.difficulty;

import games.brennan.dungeontrain.block.stage.StagePlaceholderBlocks;
import games.brennan.dungeontrain.template.GateContext;
import games.brennan.dungeontrain.template.StageResolver;
import games.brennan.dungeontrain.train.CarriageContentsPlacer;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Locale;
import java.util.function.Supplier;

/**
 * The one kind of block each builder ({@link BlockPlacers}) places: the planks or the cobbled stone of its
 * carriage's stage, equally often, or obsidian, which takes over with depth.
 */
public final class BuilderBlocks {

    /** Obsidian starts from nothing at this Diff-Level. */
    static final int OBSIDIAN_START_LEVEL = 500;
    /** Levels from there until every builder has it. */
    static final int OBSIDIAN_RAMP_LEVELS = 1000;

    /** Persistent-data key holding a builder's {@link Kind}; absent = plain cobblestone. */
    public static final String KIND_KEY = "dungeontrain_block_kind";
    /** Persistent-data key holding the block its kind turned out to be, once it has placed one. */
    static final String BLOCK_KEY = "dungeontrain_block_to_place";

    enum Kind {
        PLANKS("stage_planks", () -> Blocks.OAK_PLANKS),
        COBBLE("stage_stone_cobbled", () -> Blocks.COBBLESTONE),
        OBSIDIAN(null, () -> Blocks.OBSIDIAN);

        /** The stage block whose value it takes; null for none. */
        private final String stageBlock;
        private final Supplier<Block> fallback;

        Kind(String stageBlock, Supplier<Block> fallback) {
            this.stageBlock = stageBlock;
            this.fallback = fallback;
        }

        private String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        private static Kind byId(String id) {
            for (Kind kind : values()) {
                if (kind.id().equals(id)) return kind;
            }
            return null;
        }
    }

    private BuilderBlocks() {}

    /** Share of builders with obsidian at {@code level}. */
    static double obsidianShare(int level) {
        return AbilityCurve.ramp(level, OBSIDIAN_START_LEVEL, OBSIDIAN_START_LEVEL + OBSIDIAN_RAMP_LEVELS);
    }

    /** The kind for a {@code roll} from 0 up to 1: planks and cobble share what obsidian leaves. */
    static Kind kindFor(int level, double roll) {
        double obsidian = obsidianShare(level);
        if (roll < obsidian) return Kind.OBSIDIAN;
        return roll < obsidian + (1.0 - obsidian) / 2.0 ? Kind.PLANKS : Kind.COBBLE;
    }

    static void roll(Mob mob, int level, RandomSource rng) {
        mob.getPersistentData().putString(KIND_KEY, kindFor(level, rng.nextDouble()).id());
    }

    /**
     * The block {@code mob} places. Its stage is looked up the first time, from where the mob is then: a mob may be
     * created in its carriage's far-off plot, where the world position says nothing. Kept from then on.
     */
    public static BlockState of(ServerLevel level, Mob mob) {
        CompoundTag data = mob.getPersistentData();
        ResourceLocation saved = ResourceLocation.tryParse(data.getString(BLOCK_KEY));
        if (data.contains(BLOCK_KEY) && saved != null && BuiltInRegistries.BLOCK.containsKey(saved)) {
            return BuiltInRegistries.BLOCK.get(saved).defaultBlockState();
        }
        Kind kind = Kind.byId(data.getString(KIND_KEY));
        if (kind == null) return Blocks.COBBLESTONE.defaultBlockState();
        BlockState block = kind.stageBlock == null ? kind.fallback.get().defaultBlockState()
                : stageBlock(kind, stageOf(level, mob));
        data.putString(BLOCK_KEY, BuiltInRegistries.BLOCK.getKey(block.getBlock()).toString());
        return block;
    }

    private static String stageOf(ServerLevel level, Mob mob) {
        int length = DungeonTrainWorldData.get(level.getServer().overworld()).dims().length();
        CompoundTag data = mob.getPersistentData();
        return StageResolver.stageIdFor(data.contains(CarriageContentsPlacer.NBT_SPAWN_CARRIAGE_PIDX)
                ? GateContext.forCarriageAtWorldX(level, mob.getBlockX(),
                        data.getInt(CarriageContentsPlacer.NBT_SPAWN_CARRIAGE_PIDX), length)
                : GateContext.atWorldX(level, mob.getBlockX(), length));
    }

    private static BlockState stageBlock(Kind kind, String stageId) {
        BlockState placeholder = StagePlaceholderBlocks.defaultState(kind.stageBlock);
        if (placeholder == null) return kind.fallback.get().defaultBlockState();
        BlockState resolved = StagePlaceholderBlocks.resolve(placeholder, stageId);
        return resolved.isAir() || StagePlaceholderBlocks.isPlaceholder(resolved)
                ? kind.fallback.get().defaultBlockState() : resolved;
    }
}
