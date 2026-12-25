package games.brennan.dungeontrain.client.menu;

import games.brennan.dungeontrain.client.menu.RelayReach.Cause;
import games.brennan.dungeontrain.client.menu.RelayReach.Reading;
import games.brennan.dungeontrain.client.menu.RelayReach.Reason;
import games.brennan.dungeontrain.client.menu.RelayReach.State;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RelayReachTest {

    @AfterEach
    void reset() {
        RelayReach.reset();
    }

    @Test
    void nothingKnownIsChecking() {
        assertEquals(State.CHECKING, RelayReach.stateOf(Reading.NONE, true));
    }

    @Test
    void oneGoodAnswerIsOnline() {
        assertEquals(State.ONLINE, RelayReach.stateOf(RelayReach.after(Reading.NONE, true, 10L), true));
    }

    @Test
    void oneFailureWhileOnlineStaysOnline() {
        Reading r = RelayReach.after(RelayReach.after(Reading.NONE, true, 10L), false, 20L);
        assertEquals(State.ONLINE, RelayReach.stateOf(r, true));
    }

    @Test
    void twoFailuresInARowAreOffline() {
        Reading r = RelayReach.after(Reading.NONE, true, 10L);
        r = RelayReach.after(r, false, 20L);
        r = RelayReach.after(r, false, 30L);
        assertEquals(State.OFFLINE, RelayReach.stateOf(r, true));
    }

    @Test
    void oneFailureFromNothingIsStillChecking() {
        assertEquals(State.CHECKING, RelayReach.stateOf(RelayReach.after(Reading.NONE, false, 10L), true));
    }

    @Test
    void aGoodAnswerClearsTheStreak() {
        Reading r = RelayReach.after(RelayReach.after(Reading.NONE, false, 10L), false, 20L);
        r = RelayReach.after(r, true, 30L);
        assertEquals(State.ONLINE, RelayReach.stateOf(r, true));
        assertEquals(0, r.failsInRow());
    }

    @Test
    void internetOffWinsOverEverything() {
        assertEquals(State.INTERNET_OFF, RelayReach.stateOf(RelayReach.after(Reading.NONE, true, 10L), false));
        assertEquals(State.INTERNET_OFF, RelayReach.stateOf(Reading.NONE, false));
    }

    @Test
    void recheckTiming() {
        assertTrue(RelayReach.recheckDue(Reading.NONE, 5L), "never asked");
        Reading online = RelayReach.after(Reading.NONE, true, 1_000L);
        assertFalse(RelayReach.recheckDue(online, 1_000L + RelayReach.ONLINE_RECHECK_MS - 1));
        assertTrue(RelayReach.recheckDue(online, 1_000L + RelayReach.ONLINE_RECHECK_MS));
        Reading oneFail = RelayReach.after(online, false, 2_000L);
        assertFalse(RelayReach.recheckDue(oneFail, 2_000L + RelayReach.CONFIRM_RECHECK_MS - 1));
        assertTrue(RelayReach.recheckDue(oneFail, 2_000L + RelayReach.CONFIRM_RECHECK_MS));
        Reading offline = RelayReach.after(oneFail, false, 3_000L);
        assertFalse(RelayReach.recheckDue(offline, 3_000L + RelayReach.OFFLINE_RECHECK_MS - 1));
        assertTrue(RelayReach.recheckDue(offline, 3_000L + RelayReach.OFFLINE_RECHECK_MS));
    }

    @Test
    void pingSitsOneSegmentAboveTheCapability() {
        assertEquals("https://brennan.games/api/dp-relay/ping",
                RelayReach.pingUrl("https://brennan.games/api/dp-relay/somecap"));
        assertEquals("http://127.0.0.1:8099/ping", RelayReach.pingUrl("http://127.0.0.1:8099/cap"));
        assertEquals("http://127.0.0.1:8099/ping", RelayReach.pingUrl("http://127.0.0.1:8099/cap/"));
        assertEquals("http://127.0.0.1:8099/ping", RelayReach.pingUrl("http://127.0.0.1:8099"));
    }

    @Test
    void pingRefusesWhatIsNotAWebAddress() {
        assertNull(RelayReach.pingUrl(null));
        assertNull(RelayReach.pingUrl("  "));
        assertNull(RelayReach.pingUrl("file:///etc/hosts"));
        assertNull(RelayReach.pingUrl("not a url"));
    }

    @Test
    void reasons() {
        assertEquals(Reason.NONE, RelayReach.reasonOf(State.ONLINE, Cause.SERVER, true));
        assertEquals(Reason.CONNECTING, RelayReach.reasonOf(State.CHECKING, Cause.SERVER, false));
        assertEquals(Reason.INTERNET_OFF, RelayReach.reasonOf(State.INTERNET_OFF, Cause.NO_NETWORK, true));
        assertEquals(Reason.SERVER, RelayReach.reasonOf(State.OFFLINE, Cause.SERVER, false));
        assertEquals(Reason.NO_NETWORK, RelayReach.reasonOf(State.OFFLINE, Cause.NO_NETWORK, false));
        assertEquals(Reason.NO_INTERNET, RelayReach.reasonOf(State.OFFLINE, Cause.NO_INTERNET, false));
        assertEquals(Reason.RECONNECTING, RelayReach.reasonOf(State.OFFLINE, Cause.NO_INTERNET, true));
    }

    @Test
    void causes() {
        assertEquals(Cause.NO_NETWORK, RelayReach.causeOf(false, false));
        assertEquals(Cause.NO_NETWORK, RelayReach.causeOf(false, true));
        assertEquals(Cause.NO_INTERNET, RelayReach.causeOf(true, false));
        assertEquals(Cause.SERVER, RelayReach.causeOf(true, true));
    }

    @Test
    void sharedReadingFollowsAnswers() {
        RelayReach.answered(false, 10L);
        RelayReach.answered(false, 20L);
        assertEquals(State.OFFLINE, RelayReach.stateOf(RelayReach.reading(), true));
        RelayReach.diagnosed(Cause.NO_INTERNET);
        assertEquals(Cause.NO_INTERNET, RelayReach.cause());
        RelayReach.diagnosed(null);
        assertEquals(Cause.NO_INTERNET, RelayReach.cause());
        RelayReach.answered(true, 30L);
        assertEquals(State.ONLINE, RelayReach.stateOf(RelayReach.reading(), true));
    }

    @Test
    void probeListCanBePointedElsewhere() {
        assertEquals(2, NetworkDiagnosis.probes().size());
        System.setProperty(NetworkDiagnosis.PROBES_PROPERTY, " http://127.0.0.1:1/a , ,http://127.0.0.1:2/b");
        try {
            assertEquals(java.util.List.of("http://127.0.0.1:1/a", "http://127.0.0.1:2/b"), NetworkDiagnosis.probes());
        } finally {
            System.clearProperty(NetworkDiagnosis.PROBES_PROPERTY);
        }
    }

    @Test
    void routableAddresses() throws UnknownHostException {
        assertTrue(NetworkDiagnosis.routable(InetAddress.getByName("192.168.1.20")));
        assertFalse(NetworkDiagnosis.routable(InetAddress.getByName("127.0.0.1")));
        assertFalse(NetworkDiagnosis.routable(InetAddress.getByName("169.254.10.2")));
        assertFalse(NetworkDiagnosis.routable(InetAddress.getByName("fe80::1")));
        assertFalse(NetworkDiagnosis.routable(InetAddress.getByName("0.0.0.0")));
        assertFalse(NetworkDiagnosis.routable(null));
    }
}
