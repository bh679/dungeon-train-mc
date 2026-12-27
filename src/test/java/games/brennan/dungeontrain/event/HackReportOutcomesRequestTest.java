package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.net.relay.SharedCarriageClient.OwnerProof;
import org.junit.jupiter.api.Test;

import java.net.http.HttpRequest;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HackReportOutcomesRequestTest {

    private static final UUID ALEX = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");
    private static final String URL =
        "https://relay.test/hacks/outcomes?uuid=069a79f444e94726a5befca90e38aaf5&replies=1&detected=1&removals=1&autoremove=1&keeps=1&guard=1";

    @Test
    void theUrlIsTheSameWithAndWithoutAProof() {
        HttpRequest plain = HackReportOutcomes.request(ALEX, "https://relay.test", null);
        HttpRequest proven = HackReportOutcomes.request(ALEX, "https://relay.test", new OwnerProof("Alex", "dtp1.a.b"));
        assertEquals(URL, plain.uri().toString());
        assertEquals(URL, proven.uri().toString());
        assertTrue(plain.headers().firstValue("X-DT-Proof-Name").isEmpty());
        assertEquals("Alex", proven.headers().firstValue("X-DT-Proof-Name").orElseThrow());
        assertEquals("dtp1.a.b", proven.headers().firstValue("X-DT-Proof-Server-Id").orElseThrow());
    }
}
