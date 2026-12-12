package games.brennan.dungeontrain.trader.consign;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConsignmentViewTest {

    private static final String STATE = """
        {"status":"ok",
         "buy":[{"id":"a1","seller":"Kestrel_7","item":{"id":"minecraft:diamond_sword","count":1,"hash":"h","name":"Diamond Sword","summary":"enchanted","value":80},
                 "ask":[{"id":"minecraft:diamond","count":12,"hash":"d","name":"Diamond","key":"item.minecraft.diamond","summary":"","value":16}],"book":null},
                {"id":"b2","seller":"Mossy","item":{"id":"minecraft:netherite_chestplate","count":1},"ask":null,"book":"Pearls please","sold":true}],
         "sel":{"id":"a1","state":"ACTIVE","blob":"AAA","offerCount":2,"myOffers":[],"sold":false},
         "mine":[{"id":"m1","item":{"id":"minecraft:bow","count":1},"ask":null,"book":"food",
                  "offers":[{"id":"o1","listingId":"m1","buyer":"Alex","items":[{"id":"minecraft:ender_pearl","count":16}]},
                            {"id":"o2","listingId":"m1","buyer":"Juno","items":[]}]}],
         "offers":[], "box":[{"id":"l1","reason":"not_accepted","item":{"id":"minecraft:apple","count":32}}],
         "open":1,"maxOpen":10,"quote":{"open":1,"max":10,"percent":6,"fee":2,"value":300},
         "shown":["o1"],"message":"gui.dungeontrain.broker.done.list","messageOk":true,"messageSeq":3}
        """;

    @Test
    void readsTheMarketRows() {
        ConsignmentView v = ConsignmentView.parse(STATE);
        assertTrue(v.ok());
        assertEquals(2, v.buy().size());
        ConsignmentView.Listing exact = v.buy().get(0);
        assertFalse(exact.isBarter());
        assertEquals(12, exact.ask().get(0).count());
        ConsignmentView.Listing barter = v.buy().get(1);
        assertTrue(barter.isBarter());
        assertTrue(barter.sold());
        assertEquals("Pearls please", barter.book());
        assertNotNull(v.selected());
        assertEquals(2, v.selected().offerCount());
        assertEquals(6, v.quote().percent());
        assertEquals("not_accepted", v.box().get(0).reason());
        assertEquals(3, v.messageSeq());
        assertEquals("m1", v.mineListing("m1").id());
        assertNull(v.buyListing("nope"));
    }

    /** A row's name key reaches the screen; a row without one (older mods) reads as "". */
    @Test
    void readsTheNameKey() {
        ConsignmentView v = ConsignmentView.parse(STATE);
        assertEquals("item.minecraft.diamond", v.buy().get(0).ask().get(0).key());
        assertEquals("", v.buy().get(0).item().key());
    }

    @Test
    void onlyOffersShownThisVisitCanBeDecided() {
        ConsignmentView v = ConsignmentView.parse(STATE);
        // o2 arrived after the window opened: it waits until the window is opened again.
        assertEquals(java.util.Set.of("o1"), v.shown());
    }

    @Test
    void yourOwnOffersCarryTheirListingSoAnyTraderCanShowIt() {
        ConsignmentView v = ConsignmentView.parse("""
            {"buy":[],"offers":[{"id":"o9","listingId":"x1","buyer":"Dev","items":[{"id":"minecraft:diamond","count":3}],
              "listing":{"id":"x1","seller":"Wren","item":{"id":"minecraft:trident","count":1},"ask":null,"book":"shiny"}}]}
            """);
        assertEquals("x1", v.myOffers().get(0).listing().id());
        assertEquals("Wren", v.anyListing("x1").seller());
        assertTrue(v.anyListing("x1").isBarter());
        assertNull(v.anyListing("nope"));
    }

    @Test
    void badJsonReadsAsEmptyNeverThrows() {
        assertSame(ConsignmentView.EMPTY, ConsignmentView.parse("not json"));
        ConsignmentView v = ConsignmentView.parse("{\"buy\":[1,2],\"box\":\"x\",\"open\":\"many\"}");
        assertTrue(v.buy().isEmpty());
        assertTrue(v.box().isEmpty());
        assertEquals(0, v.open());
    }

    @Test
    void aDisplayRowNeverCountsLessThanOne() {
        ConsignmentView v = ConsignmentView.parse("{\"box\":[{\"id\":\"x\",\"item\":{\"id\":\"minecraft:stone\"}}]}");
        assertEquals(1, v.box().get(0).item().count());
    }

    @Test
    void aPaymentStackTheMarketHasNotClearedStaysOutOfTheCollectBox() {
        ConsignmentView v = ConsignmentView.parse("""
            {"box":[{"id":"l1","reason":"sold","item":{"id":"minecraft:paper"},"screen":"pending"},
                    {"id":"l2","reason":"sold","item":{"id":"minecraft:emerald"}}]}
            """);
        assertEquals(1, v.box().size());
        assertEquals("l2", v.box().get(0).id());
    }

    @Test
    void readsTheOfferOpenInDetail() {
        ConsignmentView v = ConsignmentView.parse("""
            {"status":"ok","offerSel":{"id":"o1","listingId":"m1","buyer":"Alex",
              "items":[{"id":"minecraft:shulker_box","count":1,"blob":"SHULK"},{"id":"minecraft:emerald","count":20}]}}
            """);
        assertNotNull(v.offerDetail());
        assertEquals("o1", v.offerDetail().id());
        assertEquals("SHULK", v.offerDetail().blob(0));
        assertNull(v.offerDetail().blob(1), "a stack the market sent no blob for reads as none");
        assertNull(v.offerDetail().blob(5));
    }

    @Test
    void anOfferWhoseItemsCouldNotBeReadStillOpens() {
        ConsignmentView v = ConsignmentView.parse("{\"status\":\"ok\",\"offerSel\":{\"id\":\"o1\"}}");
        assertNotNull(v.offerDetail());
        assertNull(v.offerDetail().blob(0));
        assertNull(ConsignmentView.parse("{\"status\":\"ok\"}").offerDetail());
    }
}
