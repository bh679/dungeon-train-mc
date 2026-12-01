package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a Riding Trader holds up for a player: {@link MarketService#waitingRow} and {@link MarketService#stackOf}. */
class MarketWaitingItemTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    void theOldestThingInTheCollectBoxIsHeldUp() {
        JsonObject row = MarketService.waitingRow(json("""
            {"box":[{"id":"a","item":{"id":"minecraft:emerald","count":20}},
                    {"id":"b","item":{"id":"minecraft:diamond","count":1}}],
             "listings":[{"offers":[{"ts":5,"items":[{"id":"minecraft:apple","count":3}]}]}]}
            """));
        assertEquals("minecraft:emerald", row.get("id").getAsString());
    }

    @Test
    void somethingTheMarketIsStillCheckingIsNeverHeldUp() {
        JsonObject row = MarketService.waitingRow(json("""
            {"box":[{"id":"a","screen":"pending","item":{"id":"minecraft:paper","count":1}},
                    {"id":"b","item":{"id":"minecraft:emerald","count":20}}]}
            """));
        assertEquals("minecraft:emerald", row.get("id").getAsString());
        assertNull(MarketService.waitingRow(json("""
            {"box":[{"id":"a","screen":"pending","item":{"id":"minecraft:paper","count":1}}],"listings":[]}
            """)));
    }

    @Test
    void anEmptyBoxFallsBackToTheNewestOffer() {
        JsonObject row = MarketService.waitingRow(json("""
            {"box":[],
             "listings":[{"offers":[{"ts":5,"items":[{"id":"minecraft:apple","count":3}]}]},
                         {"offers":[{"ts":9,"items":[{"id":"minecraft:gold_ingot","count":2}]},
                                    {"ts":7,"items":[]}]}]}
            """));
        assertEquals("minecraft:gold_ingot", row.get("id").getAsString());
    }

    @Test
    void nothingWaitingMeansNothingHeldUp() {
        assertNull(MarketService.waitingRow(json("{\"box\":[],\"listings\":[{\"offers\":[]}]}")));
        assertNull(MarketService.waitingRow(null));
    }

    @Test
    void aDisplayRowBecomesItsItemCappedToAStack() {
        ItemStack emeralds = MarketService.stackOf(json("{\"id\":\"minecraft:emerald\",\"count\":20}"));
        assertTrue(emeralds.is(Items.EMERALD));
        assertEquals(20, emeralds.getCount());
        assertEquals(1, MarketService.stackOf(json("{\"id\":\"minecraft:diamond_sword\",\"count\":5}")).getCount());
        assertTrue(MarketService.stackOf(json("{\"id\":\"nomod:no_such_item\",\"count\":1}")).isEmpty());
        assertTrue(MarketService.stackOf(json("{\"id\":\"not an id\"}")).isEmpty());
    }
}
