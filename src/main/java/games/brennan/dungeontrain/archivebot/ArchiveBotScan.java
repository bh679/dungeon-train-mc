package games.brennan.dungeontrain.archivebot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Finds things for an Archive Bot to catalogue, and spots to wander to, inside its own frame
 * ({@link ArchiveBotFrame}). Bounded: one box of {@link #REACH} blocks around the bot, unloaded
 * chunks skipped, never a chunk load.
 */
final class ArchiveBotScan {

    /** Horizontal reach of a search, in blocks. */
    static final int REACH = 8;
    /** Vertical reach of a search, in blocks each way. */
    static final int REACH_Y = 3;
    /** How much likelier a book target is picked than anything else. */
    private static final int BOOK_WEIGHT = 3;

    private ArchiveBotScan() {}

    /** What there is to catalogue, rated by how bookish it is. */
    enum Kind {
        BOOKSHELF(true), CHISELED_BOOKSHELF(true), LECTERN(true), CHEST(false), BARREL(false);

        final boolean bookish;

        Kind(boolean bookish) {
            this.bookish = bookish;
        }

        @Nullable
        static Kind of(BlockState state) {
            Block block = state.getBlock();
            if (block == Blocks.BOOKSHELF) return BOOKSHELF;
            if (block == Blocks.CHISELED_BOOKSHELF) return CHISELED_BOOKSHELF;
            if (block == Blocks.LECTERN) return LECTERN;
            if (block instanceof ChestBlock) return CHEST;
            if (block instanceof BarrelBlock) return BARREL;
            return null;
        }
    }

    /**
     * A thing the bot means to look at: a frame block, or a dropped item. Its world point is asked
     * for every tick, so it follows a moving carriage.
     */
    record Target(ArchiveBotFrame frame, @Nullable BlockPos block, @Nullable BlockPos stand,
                  @Nullable ItemEntity item) {

        /** The world point to look at, or {@code null} once the target is gone. */
        @Nullable
        Vec3 point() {
            if (item != null) return item.isAlive() ? item.position().add(0, 0.25, 0) : null;
            if (block == null || !frame.valid()) return null;
            return frame.toWorld(block.getX() + 0.5, block.getY() + 0.5, block.getZ() + 0.5);
        }

        /** The world point to walk to: the free cell beside the block, or the item itself. */
        @Nullable
        Vec3 walkTo() {
            if (item != null) return item.isAlive() ? item.position() : null;
            return stand == null ? null : frame.toWorld(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
        }

        /** The memory key: frame block, or the item's entity id (negated, so the two never clash). */
        long key() {
            return block != null ? block.asLong() : -1L - item.getId();
        }
    }

    /** Pick something to catalogue near {@code bot}, skipping keys in {@code recent}; null when none. */
    @Nullable
    static Target pick(ArchiveBotEntity bot, ServerLevel level, ArchiveBotFrame frame,
                       java.util.function.LongPredicate recent) {
        List<Target> candidates = new ArrayList<>();
        List<Integer> weights = new ArrayList<>();
        BlockPos centre = frame.blockAt(bot.getX(), bot.getY(), bot.getZ());
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dx = -REACH; dx <= REACH; dx++) {
            for (int dz = -REACH; dz <= REACH; dz++) {
                at.set(centre.getX() + dx, centre.getY(), centre.getZ() + dz);
                if (!ArchiveBotFrame.loaded(level, at)) continue;
                for (int dy = -REACH_Y; dy <= REACH_Y; dy++) {
                    at.setY(centre.getY() + dy);
                    Kind kind = Kind.of(level.getBlockState(at));
                    if (kind == null || recent.test(at.asLong())) continue;
                    BlockPos block = at.immutable();
                    BlockPos stand = standBeside(level, block, centre);
                    if (stand == null) continue;
                    candidates.add(new Target(frame, block, stand, null));
                    weights.add(kind.bookish ? BOOK_WEIGHT : 1);
                }
            }
        }
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class,
                bot.getBoundingBox().inflate(REACH, REACH_Y, REACH))) {
            Target t = new Target(frame, null, null, item);
            if (recent.test(t.key())) continue;
            candidates.add(t);
            weights.add(isBook(item.getItem()) ? BOOK_WEIGHT : 1);
        }
        return weighted(candidates, weights, bot.getRandom());
    }

    /**
     * A random spot to wander to: a free cell ({@link #standable}) within {@code radius} of the bot,
     * in frame coordinates. Null after a few misses (the bot just stands this round).
     */
    private static final int WANDER_TRIES = 40;

    @Nullable
    static BlockPos wanderSpot(ArchiveBotEntity bot, ServerLevel level, ArchiveBotFrame frame, int radius) {
        BlockPos centre = frame.blockAt(bot.getX(), bot.getY(), bot.getZ());
        RandomSource random = bot.getRandom();
        // A carriage is narrow, so most cells of the box are wall or outside: try plenty.
        for (int attempt = 0; attempt < WANDER_TRIES; attempt++) {
            BlockPos feet = centre.offset(random.nextInt(radius * 2 + 1) - radius,
                random.nextInt(3) - 1, random.nextInt(radius * 2 + 1) - radius);
            if (!feet.equals(centre) && standable(level, feet)) return feet;
        }
        return null;
    }

    /**
     * A free cell to run to, as far from {@code away} (a world point) as a dozen tries find, in frame
     * coordinates. Staying on free cells of the bot's own frame keeps it on its carriage.
     */
    @Nullable
    static BlockPos fleeSpot(ArchiveBotEntity bot, ServerLevel level, ArchiveBotFrame frame, Vec3 away, int radius) {
        BlockPos centre = frame.blockAt(bot.getX(), bot.getY(), bot.getZ());
        BlockPos from = frame.blockAt(away.x, away.y, away.z);
        RandomSource random = bot.getRandom();
        BlockPos best = null;
        double bestDist = -1;
        for (int attempt = 0; attempt < 12; attempt++) {
            BlockPos feet = centre.offset(random.nextInt(radius * 2 + 1) - radius,
                random.nextInt(3) - 1, random.nextInt(radius * 2 + 1) - radius);
            if (!standable(level, feet)) continue;
            double d = feet.distSqr(from);
            if (d > bestDist) {
                bestDist = d;
                best = feet;
            }
        }
        return best;
    }

    /**
     * The free cell nearest {@code near} from which {@code block} can be scanned: within two blocks
     * across and from its own level down to three below it. Null when no cell is free.
     */
    @Nullable
    static BlockPos standBeside(ServerLevel level, BlockPos block, BlockPos near) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (dx == 0 && dz == 0 || dx * dx + dz * dz > 4) continue;
                for (int dy = 0; dy >= -3; dy--) {
                    BlockPos feet = block.offset(dx, dy, dz);
                    if (!standable(level, feet)) continue;
                    double d = feet.distSqr(near);
                    if (d < bestDist) {
                        bestDist = d;
                        best = feet;
                    }
                }
            }
        }
        return best;
    }

    /** A loaded cell with a sturdy floor and two free blocks of headroom (the bot is one tall; margin). */
    static boolean standable(ServerLevel level, BlockPos feet) {
        if (!ArchiveBotFrame.loaded(level, feet)) return false;
        BlockPos below = feet.below();
        if (!level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)) return false;
        if (!level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()) return false;
        return level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty();
    }

    static boolean isBook(ItemStack stack) {
        return stack.is(Items.BOOK) || stack.is(Items.WRITTEN_BOOK) || stack.is(Items.WRITABLE_BOOK)
            || stack.is(Items.ENCHANTED_BOOK) || stack.is(Items.KNOWLEDGE_BOOK);
    }

    @Nullable
    static <T> T weighted(List<T> items, List<Integer> weights, RandomSource random) {
        int total = 0;
        for (int w : weights) total += w;
        if (total <= 0) return null;
        int roll = random.nextInt(total);
        for (int i = 0; i < items.size(); i++) {
            roll -= weights.get(i);
            if (roll < 0) return items.get(i);
        }
        return null;
    }
}
