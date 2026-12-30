package games.brennan.dungeontrain.player.leave;

import games.brennan.dungeontrain.player.leave.RejoinPlacement.Member;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RejoinPlacementTest {

    @Test
    void nobodyRidingMeansNoOneToLandBeside() {
        assertNull(RejoinPlacement.leastTravelled(List.of()));
    }

    @Test
    void aNewPlayerLandsBesideTheMemberWhoHasTravelledLeast() {
        Member leader = new Member(900.0, 40);
        Member behind = new Member(300.0, 12);
        assertEquals(behind, RejoinPlacement.leastTravelled(List.of(leader, behind)));
    }

    @Test
    void aPartyTravellingBackwardCountsTheSameWay() {
        // Heading towards the rear the count goes negative: the one further back is the leader.
        Member leader = new Member(-900.0, -40);
        Member behind = new Member(-300.0, -12);
        assertEquals(behind, RejoinPlacement.leastTravelled(List.of(leader, behind)));
    }

    @Test
    void aTieGoesToTheMemberFurtherBack() {
        Member ahead = new Member(500.0, 8);
        Member back = new Member(480.0, -8);
        assertEquals(back, RejoinPlacement.leastTravelled(List.of(ahead, back)));
        assertEquals(back, RejoinPlacement.leastTravelled(List.of(back, ahead)));
    }

    @Test
    void waitingForAStoredCarriageStaysInsideTheJoinTimeout() {
        // PlayerJoinEvents gives up on a join after 240 ticks; the wait must end well before.
        assertEquals(100, RejoinPlacement.WAKE_WAIT_TICKS);
    }
}
