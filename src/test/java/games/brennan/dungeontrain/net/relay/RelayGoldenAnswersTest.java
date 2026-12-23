package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.security.PublicKey;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Answers produced by the relay's own code ({@code hacked-echo-leases.js claimAnswer},
 * {@code inventory-restore-routes.js claimAnswer}) with a throwaway test key, pinned here so the
 * relay's signing and this verifier are checked against each other, not only against their own fixtures.
 * Regenerate them from dp-relay if either wire shape changes.
 */
final class RelayGoldenAnswersTest {

    private static final PublicKey TEST_KEY = RestoreSignature.decode("MCowBQYDK2VwAyEAx35lJqVpxVX+qkFMuO3Z7BJrczNCEWqCj9mwr3fLgGY=");
    private static final long NOW = 1800000000000L;
    private static final String UUID32 = "069a79f444e94726a5befca90e38aaf5";

    private static final String HACKED = "{\"first\":true,\"signed\":\"{\\\"v\\\":1,\\\"kind\\\":\\\"hacked-claim\\\",\\\"uuid\\\":\\\"069a79f444e94726a5befca90e38aaf5\\\",\\\"exp\\\":1800000600000,\\\"doc\\\":{\\\"claimId\\\":\\\"11111111-1111-1111-1111-111111111111\\\",\\\"key\\\":\\\"0123abcd0123abcd\\\",\\\"recordId\\\":42}}\",\"sig\":\"ADHKFV21IQYyqFShOCYKMotnRvyhoMVk3vj19CJABWPkIFkWuXt86G27Zaw/ZmUDmiX5zlPI5Zl5F9fkNABqCw==\"}";
    private static final String RESTORE = "{\"ok\":true,\"first\":true,\"signed\":\"{\\\"v\\\":1,\\\"kind\\\":\\\"restore-claim\\\",\\\"uuid\\\":\\\"069a79f444e94726a5befca90e38aaf5\\\",\\\"exp\\\":1800000600000,\\\"doc\\\":{\\\"id\\\":\\\"r_1a2b3c\\\",\\\"nonce\\\":\\\"abababababababababababababababab\\\",\\\"world\\\":\\\"00000000deadbeef\\\"}}\",\"sig\":\"VDpEg6b8rKfo72CLVcUDHoqQjm6SYBac/UWyuX9FJ2HT5RHUiSpKIhfOSDGGxqZz4b2Y9cs0GoZ8ZhxY0IyNBQ==\"}";

    @Test
    void theRelaysHackedClaimYesVerifies() {
        JsonObject sent = HackedEchoClaimClient.body(UUID.fromString("11111111-1111-1111-1111-111111111111"),
            "0123ABCD0123abcd", UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"), 42);
        JsonObject answer = com.google.gson.JsonParser.parseString(HACKED).getAsJsonObject();
        assertTrue(HackedEchoClaimClient.isFirst(HACKED));
        assertTrue(HackedEchoClaimClient.signedFor(answer, sent, NOW, TEST_KEY));
        assertFalse(HackedEchoClaimClient.signedFor(answer, sent, NOW + 10 * 60 * 1000 + 1, TEST_KEY), "expires after 10 minutes");
    }

    @Test
    void theRelaysRestoreClaimYesVerifies() {
        JsonObject sent = new JsonObject();
        sent.addProperty("uuid", UUID32);
        sent.addProperty("id", "r_1a2b3c");
        sent.addProperty("nonce", "ab".repeat(16));
        sent.addProperty("world", "00000000deadbeef");
        assertTrue(InventoryRestoreClient.CLAIM.accepted(RESTORE, sent, NOW, TEST_KEY));
        assertFalse(InventoryRestoreClient.CLAIM.accepted(HACKED, sent, NOW, TEST_KEY), "a hacked-claim is not a restore-claim");
    }
}
