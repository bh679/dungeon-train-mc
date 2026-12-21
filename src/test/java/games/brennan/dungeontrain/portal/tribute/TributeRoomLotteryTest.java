package games.brennan.dungeontrain.portal.tribute;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TributeRoomLotteryTest {

    @Test
    void nobodyToDrawIsNull() {
        assertNull(TributeRoomLottery.pick(1L, 0, List.of()));
    }

    @Test
    void sameInputsSameOwner() {
        List<String> owners = List.of("a", "b", "c", "d", "e");
        for (int pair = 0; pair < 50; pair += 3) {
            assertEquals(TributeRoomLottery.pick(42L, pair, owners), TributeRoomLottery.pick(42L, pair, owners));
        }
    }

    @Test
    void pairsSpreadAcrossOwners() {
        List<String> owners = List.of("a", "b", "c", "d", "e");
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int pair = 0; pair < 600; pair += 3) seen.add(TributeRoomLottery.pick(7L, pair, owners));
        assertEquals(owners.size(), seen.size(), "every owner's room turns up somewhere on the line");
    }

    @Test
    void threeInFourAreStrangersForAPlayerOnTheirOwn() {
        assertEquals(0.75, strangers(1), 0.03);
        assertEquals(0.25, strangers(9), 0.03, "a server's own rooms count one share each");
        assertEquals(1.0, strangers(0), "nobody's here to stand instead");
        assertEquals(TributeRoomLottery.isStranger(5L, 12, 1), TributeRoomLottery.isStranger(5L, 12, 1));
    }

    private static double strangers(int localRooms) {
        int n = 0;
        for (int pair = 0; pair < 6000; pair++) if (TributeRoomLottery.isStranger(99L, pair, localRooms)) n++;
        return n / 6000.0;
    }
}
