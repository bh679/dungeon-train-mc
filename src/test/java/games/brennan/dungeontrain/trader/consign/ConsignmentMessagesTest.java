package games.brennan.dungeontrain.trader.consign;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsignmentMessagesTest {

    private static JsonObject english() throws Exception {
        try (var in = ConsignmentMessagesTest.class.getResourceAsStream("/assets/dungeontrain/lang/en_us.json")) {
            return JsonParser.parseReader(new InputStreamReader(Objects.requireNonNull(in), StandardCharsets.UTF_8))
                .getAsJsonObject();
        }
    }

    @Test
    void everyKnownCodeAndActionHasEnglish() throws Exception {
        JsonObject en = english();
        for (String code : ConsignmentMessages.KNOWN) {
            assertTrue(en.has(ConsignmentMessages.errorKey(code)), "no text for " + code);
        }
        assertTrue(en.has(ConsignmentMessages.GENERIC));
        for (ConsignmentAction a : ConsignmentAction.values()) {
            if (ConsignmentMessages.saysDone(a)) assertTrue(en.has(ConsignmentMessages.doneKey(a)), "no text for " + a);
        }
    }

    @Test
    void unknownCodesFallBackToTheGenericLine() {
        assertEquals(ConsignmentMessages.GENERIC, ConsignmentMessages.errorKey("something_new"));
        assertEquals(ConsignmentMessages.GENERIC, ConsignmentMessages.errorKey(null));
        assertEquals(ConsignmentMessages.PREFIX_ERROR + "listing_closed", ConsignmentMessages.errorKey("listing_closed"));
    }

    @Test
    void aListingOrOfferHeldForReviewSaysNobodySeesItYet() throws Exception {
        com.google.gson.JsonObject held = com.google.gson.JsonParser.parseString("{\"ok\":true,\"screen\":\"pending\"}").getAsJsonObject();
        com.google.gson.JsonObject live = com.google.gson.JsonParser.parseString("{\"ok\":true}").getAsJsonObject();
        assertEquals("gui.dungeontrain.broker.done.list_pending", ConsignmentMessages.doneKey(ConsignmentAction.LIST, held));
        assertEquals("gui.dungeontrain.broker.done.offer_pending", ConsignmentMessages.doneKey(ConsignmentAction.OFFER, held));
        assertEquals("gui.dungeontrain.broker.done.list", ConsignmentMessages.doneKey(ConsignmentAction.LIST, live));
        assertEquals("gui.dungeontrain.broker.done.cancel", ConsignmentMessages.doneKey(ConsignmentAction.CANCEL, held));
        assertEquals("gui.dungeontrain.broker.done.list", ConsignmentMessages.doneKey(ConsignmentAction.LIST, null));
        JsonObject en = english();
        assertTrue(en.has("gui.dungeontrain.broker.done.list_pending"));
        assertTrue(en.has("gui.dungeontrain.broker.done.offer_pending"));
        assertTrue(en.has("gui.dungeontrain.broker.error.text_refused"));
        assertTrue(en.has("gui.dungeontrain.broker.error.text_too_long"));
    }
}
