package games.brennan.dungeontrain.backup;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.net.relay.SharedCarriageClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

final class BackupProofTest {

    private static final String BODY = "{\"v\":1,\"uuid\":\"069a79f444e94726a5befca90e38aaf5\",\"items\":{}}";
    private static final SharedCarriageClient.OwnerProof PROOF = new SharedCarriageClient.OwnerProof("Alex", "ab".repeat(20));

    @BeforeEach
    void reset() {
        BackupProof.clearCache();
    }

    @Test
    void addsAProofAndReusesItInsideTheWindow() {
        AtomicInteger asked = new AtomicInteger();
        String out = BackupProof.withProof(BODY, "base", 0, (u, b) -> { asked.incrementAndGet(); return PROOF; });
        JsonObject o = JsonParser.parseString(out).getAsJsonObject();
        assertEquals("Alex", o.getAsJsonObject("proof").get("name").getAsString());
        assertEquals("ab".repeat(20), o.getAsJsonObject("proof").get("serverId").getAsString());
        assertEquals(1, o.get("v").getAsInt(), "the rest of the body is kept");
        BackupProof.withProof(BODY, "base", BackupProof.CACHE_MS - 1, (u, b) -> { asked.incrementAndGet(); return PROOF; });
        assertEquals(1, asked.get(), "one Mojang round trip per window");
        BackupProof.withProof(BODY, "base", BackupProof.CACHE_MS + 1, (u, b) -> { asked.incrementAndGet(); return PROOF; });
        assertEquals(2, asked.get());
    }

    @Test
    void noProofLeavesTheBodyAlone() {
        assertSame(BODY, BackupProof.withProof(BODY, "base", 0, (u, b) -> null));
        assertSame("not json", BackupProof.withProof("not json", "base", 0, (u, b) -> PROOF));
        String already = "{\"uuid\":\"x\",\"proof\":{}}";
        assertSame(already, BackupProof.withProof(already, "base", 0, (u, b) -> PROOF));
        assertSame(BODY, BackupProof.withProof(BODY, "base", 0, (u, b) -> { throw new IllegalStateException(); }));
    }
}
