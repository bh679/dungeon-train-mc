package games.brennan.dungeontrain.player;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.player.LiveStage.Stage;
import games.brennan.dungeontrain.player.LiveStage.Times;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The Live Eye's takeover stages: which Live effect a streamer wears, from the relay's claim reply. */
final class LiveStageTest {

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    @DisplayName("a fresh claim: Live for 10 min, Live: Vote for the next 10, then Live: Open")
    void freshClaim() {
        Times t = Times.fromClaim(json("{\"tenureMs\":0,\"holderVoteMs\":600000,\"takeoverMinMs\":1200000}"), false);
        assertEquals(new Times(600_000, 1_200_000), t);
        assertEquals(Stage.SAFE, LiveStage.at(0, t.voteInMs(), t.openInMs()));
        assertEquals(Stage.SAFE, LiveStage.at(599_999, t.voteInMs(), t.openInMs()));
        assertEquals(Stage.VOTE, LiveStage.at(600_000, t.voteInMs(), t.openInMs()));
        assertEquals(Stage.OPEN, LiveStage.at(1_200_000, t.voteInMs(), t.openInMs()));
    }

    @Test
    @DisplayName("a re-wear carries its on-air time: 15 min in starts in Live: Vote, 25 min in starts Open")
    void carriedTenure() {
        Times mid = Times.fromClaim(json("{\"tenureMs\":900000,\"holderVoteMs\":600000,\"takeoverMinMs\":1200000}"), false);
        assertEquals(new Times(0, 300_000), mid);
        assertEquals(Stage.VOTE, LiveStage.at(0, mid.voteInMs(), mid.openInMs()));
        Times late = Times.fromClaim(json("{\"tenureMs\":1500000,\"holderVoteMs\":600000,\"takeoverMinMs\":1200000}"), false);
        assertEquals(new Times(0, 0), late);
        assertEquals(Stage.OPEN, LiveStage.at(0, late.voteInMs(), late.openInMs()));
    }

    @Test
    @DisplayName("an old relay that sends no deadlines gets the 10 and 20 minute defaults")
    void oldRelay() {
        assertEquals(Times.DEFAULTS, Times.fromClaim(json("{\"session\":\"s\"}"), false));
        assertEquals(Times.DEFAULTS, Times.fromClaim(null, false));
        assertEquals(Times.DEFAULTS, Times.fromClaim(json("{\"holderVoteMs\":\"x\",\"takeoverMinMs\":1}"), false));
    }

    @Test
    @DisplayName("the second channel is never taken over: always Live")
    void secondChannel() {
        Times t = Times.fromClaim(json("{\"tenureMs\":0,\"holderVoteMs\":600000,\"takeoverMinMs\":1200000}"), true);
        long now = 1_000_000_000_000L;
        assertEquals(Stage.SAFE, LiveStage.at(now + 365L * 86_400_000L,
            Times.deadline(now, t.voteInMs()), Times.deadline(now, t.openInMs())));
    }

    @Test
    @DisplayName("Open never comes before Vote, and durations never go negative")
    void ordering() {
        assertEquals(new Times(500, 500), new Times(500, 100));
        assertEquals(new Times(0, 0), new Times(-5, -10));
    }
}
