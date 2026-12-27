package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TributeMainScreenTest {

    /** The bundled room's TV: 5 x 3, x 3..7, y 4..6, z 1, facing south. */
    static List<TributeMainScreen.Tv> bundledTv() {
        List<TributeMainScreen.Tv> tvs = new ArrayList<>();
        for (int x = 3; x <= 7; x++) for (int y = 4; y <= 6; y++) tvs.add(new TributeMainScreen.Tv(new BlockPos(x, y, 1), Direction.SOUTH));
        return tvs;
    }

    private static Set<BlockPos> cells(List<TributeMainScreen.Tv> tvs) {
        Set<BlockPos> out = new HashSet<>();
        tvs.forEach(tv -> out.add(tv.pos()));
        return out;
    }

    private static List<TributeMainScreen.Tv> with(List<TributeMainScreen.Tv> tvs, TributeMainScreen.Tv... more) {
        List<TributeMainScreen.Tv> all = new ArrayList<>(tvs);
        all.addAll(List.of(more));
        return all;
    }

    private static TributeMainScreen.Tv tv(int x, int y, int z, Direction facing) {
        return new TributeMainScreen.Tv(new BlockPos(x, y, z), facing);
    }

    @Test
    void theOwnersOwnTvsAreNotTheRoomsTv() {
        // The room of bug report ABATZ145: two TVs of the owner's by the west wall, facing east.
        List<TributeMainScreen.Tv> tvs = with(bundledTv(), tv(1, 3, 5, Direction.EAST), tv(1, 3, 7, Direction.EAST));
        TributeMainScreen.Screen screen = TributeMainScreen.pick(tvs, cells(bundledTv())).orElseThrow();
        assertEquals(cells(bundledTv()), Set.copyOf(screen.blocks()));
        assertEquals(Direction.SOUTH, screen.facing());
        TributeRoomCamera.Pose pose = TributeRoomCamera.facing(screen.blocks(), screen.facing(), 3);
        assertEquals(5.5, pose.x(), 1e-6);
        assertEquals(4.5, pose.z(), 1e-6);
    }

    @Test
    void aTvAgainstTheRoomsTvIsStillTheOwners() {
        List<TributeMainScreen.Tv> tvs = with(bundledTv(), tv(8, 4, 1, Direction.SOUTH));
        TributeMainScreen.Screen screen = TributeMainScreen.pick(tvs, cells(bundledTv())).orElseThrow();
        assertEquals(cells(bundledTv()), Set.copyOf(screen.blocks()));
    }

    @Test
    void withoutAnAuthoredTvTheBiggestScreenIsIt() {
        List<TributeMainScreen.Tv> tvs = with(bundledTv(), tv(1, 3, 5, Direction.EAST), tv(8, 4, 1, Direction.WEST));
        TributeMainScreen.Screen screen = TributeMainScreen.pick(tvs, Set.of()).orElseThrow();
        assertEquals(cells(bundledTv()), Set.copyOf(screen.blocks()));
        assertEquals(Direction.SOUTH, screen.facing());
    }

    @Test
    void oneBehindAnotherAreTwoScreens() {
        List<TributeMainScreen.Tv> tvs = List.of(tv(3, 4, 1, Direction.SOUTH), tv(3, 4, 2, Direction.SOUTH));
        assertEquals(1, TributeMainScreen.pick(tvs, Set.of()).orElseThrow().blocks().size());
    }

    @Test
    void noTvNoScreen() {
        assertTrue(TributeMainScreen.pick(List.of(), Set.of(BlockPos.ZERO)).isEmpty());
    }
}
