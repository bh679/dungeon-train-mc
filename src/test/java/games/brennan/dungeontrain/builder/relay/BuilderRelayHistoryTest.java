package games.brennan.dungeontrain.builder.relay;

import games.brennan.dungeontrain.builder.relay.BuilderRelayHistory.Route;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BuilderRelayHistoryTest {

    @Test
    void aMachineWithTheAdminUrlReadsAnyBuildOnEitherPool() {
        assertEquals(Route.ADMIN, BuilderRelayHistory.routeOf(true, false));
        assertEquals(Route.ADMIN, BuilderRelayHistory.routeOf(true, true));
    }

    @Test
    void everybodyElseReadsTheirOwnBuildsWithTheOwnerSecret() {
        assertEquals(Route.OWNER, BuilderRelayHistory.routeOf(false, false));
    }

    @Test
    void theOtherPoolHasNoHistoryWithoutTheAdminUrl() {
        assertEquals(Route.NONE, BuilderRelayHistory.routeOf(false, true),
            "this world holds no secrets for the other pool's builds");
    }
}
