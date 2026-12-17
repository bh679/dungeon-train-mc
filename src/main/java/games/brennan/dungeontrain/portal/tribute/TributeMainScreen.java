package games.brennan.dungeontrain.portal.tribute;

import games.brennan.dungeontrain.compat.vista.TvBlocks;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Which of a tribute room's TVs is <em>the</em> TV: the one a visitor arrives in front of. Owners put up
 * TVs of their own, and a middle or a facing worked out over all of them points at none of them.
 *
 * <p>It is the one standing where the bundled template has its TV ({@link TributeTvRepair} puts that one
 * back for every visit). An edited template without one falls back to the biggest TV in the room.</p>
 */
public final class TributeMainScreen {

    private TributeMainScreen() {}

    /** The blocks of one TV screen and the way its picture faces. Never empty. */
    public record Screen(List<BlockPos> blocks, Direction facing) {
        public BoundingBox box() {
            BoundingBox box = new BoundingBox(blocks.get(0));
            for (BlockPos pos : blocks) box.encapsulate(pos);
            return box;
        }
    }

    /** One TV block. */
    record Tv(BlockPos pos, Direction facing) {}

    /** The main TV of the tribute room standing in {@code room}; empty when it has no TV at all. */
    public static Optional<Screen> find(ServerLevel level, BoundingBox room) {
        List<Tv> tvs = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(room.minX(), room.minY(), room.minZ(), room.maxX(), room.maxY(), room.maxZ())) {
            BlockState state = level.getBlockState(pos);
            if (TvBlocks.isTelevision(state)) tvs.add(new Tv(pos.immutable(), facingOf(state)));
        }
        if (tvs.isEmpty()) return Optional.empty();
        BlockPos origin = new BlockPos(room.minX(), room.minY(), room.minZ());
        Set<BlockPos> authored = TributeTvRepair.templateTvs(level, DungeonTrainWorldData.get(level.getServer().overworld()).dims())
            .stream().map(origin::offset).collect(Collectors.toSet());
        return pick(tvs, authored);
    }

    private static Direction facingOf(BlockState state) {
        return state.hasProperty(HorizontalDirectionalBlock.FACING) ? state.getValue(HorizontalDirectionalBlock.FACING) : Direction.NORTH;
    }

    /** Pure. The TVs of {@code tvs} in the {@code authored} cells, or the biggest TV when none is. */
    static Optional<Screen> pick(List<Tv> tvs, Set<BlockPos> authored) {
        List<Tv> own = tvs.stream().filter(tv -> authored.contains(tv.pos())).toList();
        // In the authored cells one facing is the TV's; a block turned another way there is the owner's.
        List<List<Tv>> candidates = own.isEmpty() ? touching(tvs)
            : List.copyOf(own.stream().collect(Collectors.groupingBy(Tv::facing)).values());
        return candidates.stream()
            .max(Comparator.<List<Tv>>comparingInt(List::size)
                .thenComparing(group -> group.stream().map(Tv::pos).min(Comparator.naturalOrder()).orElseThrow(), Comparator.reverseOrder()))
            .map(group -> new Screen(group.stream().map(Tv::pos).toList(), group.get(0).facing()));
    }

    /** {@code tvs} split into screens: blocks side by side or stacked, facing the same way. */
    private static List<List<Tv>> touching(List<Tv> tvs) {
        Map<BlockPos, Tv> byPos = new HashMap<>();
        tvs.forEach(tv -> byPos.put(tv.pos(), tv));
        Set<BlockPos> seen = new HashSet<>();
        List<List<Tv>> screens = new ArrayList<>();
        for (Tv start : tvs) {
            if (!seen.add(start.pos())) continue;
            List<Tv> screen = new ArrayList<>();
            Deque<Tv> open = new ArrayDeque<>(List.of(start));
            while (!open.isEmpty()) {
                Tv tv = open.poll();
                screen.add(tv);
                for (Direction side : Direction.values()) {
                    if (side.getAxis() == tv.facing().getAxis()) continue;
                    Tv next = byPos.get(tv.pos().relative(side));
                    if (next != null && next.facing() == tv.facing() && seen.add(next.pos())) open.add(next);
                }
            }
            screens.add(screen);
        }
        return screens;
    }
}
