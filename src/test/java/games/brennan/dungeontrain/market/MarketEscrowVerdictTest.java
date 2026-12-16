package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import games.brennan.dungeontrain.market.MarketEscrows.Verdict;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What an answer means for items held by the market, and which account a held request may go as. */
class MarketEscrowVerdictTest {

    private static final String UUID32 = "11111111222242223333444444444444";
    private static final String SIGNED_IN = MarketAccount.keyOf(UUID32, true);
    private static final String SIGNED_OUT = MarketAccount.keyOf(UUID32, false);

    private static MarketClient.Reply refusal(int status, String code) {
        return new MarketClient.Reply(status, MarketClient.error(code));
    }

    private static MarketPlayerData.Escrow escrow(String account) {
        return new MarketPlayerData.Escrow("k", account, "list", List.of(), 0, "{}", 0L);
    }

    @Test
    void aHeldRequestGoesOnlyAsTheAccountItWasSentAs() {
        assertTrue(MarketEscrows.mayResendAs(escrow(SIGNED_IN), SIGNED_IN));
        assertFalse(MarketEscrows.mayResendAs(escrow(SIGNED_IN), SIGNED_OUT));
        assertFalse(MarketEscrows.mayResendAs(escrow(SIGNED_OUT), SIGNED_IN));
    }

    /** An older record has only its player, and stays theirs whoever opens the world next. */
    @Test
    void anOlderRecordGoesOnlyAsThePlayerWhoSavedIt() {
        assertFalse(MarketEscrows.mayResendAs(escrow(""), SIGNED_IN), "nobody named yet: it waits");
        MarketPlayerData named = MarketPlayerData.EMPTY.withEscrow(escrow("")).withEscrow(
            new MarketPlayerData.Escrow("k2", SIGNED_OUT, "list", List.of(), 0, "{}", 0L))
            .withOwnerNamed(MarketEscrows.EITHER + UUID32);
        MarketPlayerData.Escrow old = named.escrows().get(0);
        assertTrue(MarketEscrows.mayResendAs(old, SIGNED_IN));
        assertTrue(MarketEscrows.mayResendAs(old, SIGNED_OUT));
        assertFalse(MarketEscrows.mayResendAs(old, MarketAccount.keyOf("2".repeat(32), true)));
        assertEquals(SIGNED_OUT, named.escrows().get(1).account(), "one that names its account keeps it");
        assertEquals(old.account(), named.withOwnerNamed("either:x").escrows().get(0).account(), "named once");
    }

    @Test
    void accountKeysMatchTheRelays() {
        assertEquals("proven:" + UUID32, new MarketAccount.Account(UUID32, "A", "s", "ranked").key());
        assertEquals("unproven:" + UUID32, new MarketAccount.Account(UUID32, "A", null, "ranked").key());
        assertEquals("proven:" + UUID32, SIGNED_IN);
        assertEquals("unproven:" + UUID32, SIGNED_OUT);
    }

    @Test
    void anAnswerSettlesAndNoAnswerKeeps() {
        JsonObject ok = new JsonObject();
        ok.addProperty("ok", true);
        for (boolean resend : new boolean[] {false, true}) {
            assertEquals(Verdict.DROP, MarketEscrows.verdict(new MarketClient.Reply(200, ok), resend));
            assertEquals(Verdict.KEEP, MarketEscrows.verdict(new MarketClient.Reply(0, null), resend));
            assertEquals(Verdict.KEEP, MarketEscrows.verdict(refusal(403, "not_proven"), resend));
            assertEquals(Verdict.KEEP, MarketEscrows.verdict(refusal(429, "rate_limited"), resend));
            assertEquals(Verdict.REFUND, MarketEscrows.verdict(refusal(409, "key_required"), resend));
            assertEquals(Verdict.REFUND, MarketEscrows.verdict(refusal(409, "fee_changed"), resend));
            assertEquals(Verdict.REFUND, MarketEscrows.verdict(refusal(200, "world_closed"), resend));
        }
    }

    @Test
    void aRefusalTheRelayNeverSawRefundsOnlyTheFirstSend() {
        for (String code : List.of("world_closed", MarketService.TOO_BIG)) {
            MarketClient.Reply here = MarketClient.Reply.unasked(code);
            assertFalse(here.ok());
            assertFalse(here.retryable());
            assertEquals(code, here.error());
            assertEquals(Verdict.REFUND, MarketEscrows.verdict(here, false), "nothing was sent: hand it back");
            assertEquals(Verdict.KEEP, MarketEscrows.verdict(here, true), "an earlier send may have gone through");
        }
    }
}
