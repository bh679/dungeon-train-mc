package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.narrative.SharedBookPool;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the librarian remembers about a room it stocked with nobody in Kid mode about: the books a
 * Kid mode player must not find there, so they can be taken off the shelves if one turns up.
 */
class PortalRoomLibrarianKidSweepTest {

    private static final Vec3i SIZE = new Vec3i(8, 7, 9);
    private static final int MAX = PortalRoomLibrarian.MAX_PENDING_ROOMS;

    private static SharedBookPool.PoolBook book(int id, boolean kidSafe) {
        return new SharedBookPool.PoolBook(id, "t" + id, "A", List.of("p"), "en_us", 1, kidSafe, false,
            SharedBookPool.STATUS_APPROVED, false, 0, 0);
    }

    private static void remember(int pairKey, List<SharedBookPool.PoolBook> shelved) {
        PortalRoomLibrarian.rememberStocked(pairKey, new BlockPos(pairKey, -62, 0), SIZE, shelved);
    }

    @BeforeEach
    void reset() {
        PortalRoomLibrarian.clear();
    }

    @Test
    @DisplayName("Only the books that are not Kid safe are marked to come off the shelves")
    void onlyUnsafeBooksAreRecorded() {
        assertEquals(Set.of(1, 3),
            PortalRoomLibrarian.notKidSafeIds(List.of(book(1, false), book(2, true), book(3, false))));
        remember(6, List.of(book(1, false), book(2, true), book(3, false)));
        assertEquals(Set.of(1, 3), PortalRoomLibrarian.stockedNotKidSafe(6));
    }

    @Test
    @DisplayName("A room whose books are all Kid safe is not recorded at all")
    void aKidSafeRoomIsNotRecorded() {
        remember(6, List.of(book(1, false)));
        remember(6, List.of(book(2, true), book(4, true)));
        assertTrue(PortalRoomLibrarian.stockedNotKidSafe(6).isEmpty());
    }

    @Test
    @DisplayName("A room stamped afresh, or forgotten, drops its record: its shelves are empty again")
    void aFreshStampDropsTheRecord() {
        remember(6, List.of(book(1, false)));
        remember(12, List.of(book(1, false)));
        PortalRoomLibrarian.register(6, new BlockPos(6, -62, 0), SIZE,
            new PortalRoomBooks(PortalRoomBooks.Kind.MIX, 1, 1, 1, 0, 10, 24));
        PortalRoomLibrarian.forget(12);
        assertTrue(PortalRoomLibrarian.stockedNotKidSafe(6).isEmpty());
        assertTrue(PortalRoomLibrarian.stockedNotKidSafe(12).isEmpty());
    }

    @Test
    @DisplayName("The record is bounded, and the room stocked longest ago is the one that goes")
    void theRecordIsBounded() {
        // Outward from the origin in both directions, so the smallest key is not the oldest room.
        for (int i = 0; i <= MAX; i++) remember(i % 2 == 0 ? i * 3 : -i * 3, List.of(book(1, false)));
        assertTrue(PortalRoomLibrarian.stockedNotKidSafe(0).isEmpty(), "the first room stocked is dropped");
        assertEquals(Set.of(1), PortalRoomLibrarian.stockedNotKidSafe(-3));
        assertEquals(Set.of(1), PortalRoomLibrarian.stockedNotKidSafe(MAX % 2 == 0 ? MAX * 3 : -MAX * 3));
    }

    @Test
    @DisplayName("A player who has only just joined does not clear the shelves until their mode is known")
    void aNewArrivalIsGivenTimeToSayTheirMode() {
        int wait = PortalRoomLibrarian.MODE_WAIT_TICKS;
        assertFalse(PortalRoomLibrarian.clearsShelves(false, true, 0));
        assertFalse(PortalRoomLibrarian.clearsShelves(false, true, wait - 1));
        assertTrue(PortalRoomLibrarian.clearsShelves(false, true, wait), "still silent: Kid, to be safe");
        assertTrue(PortalRoomLibrarian.clearsShelves(true, true, 0), "a known Kid at once");
        assertFalse(PortalRoomLibrarian.clearsShelves(true, false, wait * 10));
    }
}
