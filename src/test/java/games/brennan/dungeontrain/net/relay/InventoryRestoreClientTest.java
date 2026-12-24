package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Pins the {@code /restore} wire shape the relay and every shipped jar share. Anything the game
 * doesn't understand must parse to "no restore", never to a guess.
 */
final class InventoryRestoreClientTest {


    @Test
    @DisplayName("a pending restore parses its id, every slot group and the optional XP")
    void parseRestore() {
        String body = "{\"ok\":true,\"restore\":{\"id\":\"r_1a2b\","
            + "\"inventory\":[{\"slot\":0,\"id\":\"minecraft:netherite_sword\",\"count\":1,\"nbt\":\"{id:\\\"minecraft:netherite_sword\\\",count:1}\"}],"
            + "\"armor\":[{\"slot\":103,\"id\":\"minecraft:netherite_helmet\",\"count\":1,\"nbt\":\"{id:\\\"minecraft:netherite_helmet\\\",count:1}\"}],"
            + "\"offhand\":[],\"xpLevels\":32}}";
        InventoryRestoreClient.Restore r = InventoryRestoreClient.parse(body);
        assertNotNull(r);
        assertEquals("r_1a2b", r.id());
        assertEquals(1, r.inventory().size());
        assertEquals(0, r.inventory().get(0).slot());
        assertEquals("{id:\"minecraft:netherite_sword\",count:1}", r.inventory().get(0).nbt());
        assertEquals(103, r.armor().get(0).slot());
        assertEquals(32, r.xpLevels());
        assertEquals(2, r.all().size());
    }

    @Test
    @DisplayName("no restore, a not-ok body, a blank id or an empty restore all mean nothing to apply")
    void parseNothing() {
        assertNull(InventoryRestoreClient.parse("{\"ok\":true,\"restore\":null}"));
        assertNull(InventoryRestoreClient.parse("{\"ok\":true}"));
        assertNull(InventoryRestoreClient.parse("{\"ok\":false,\"restore\":{\"id\":\"r\",\"inventory\":[]}}"));
        assertNull(InventoryRestoreClient.parse("{\"ok\":true,\"restore\":{\"id\":\"\",\"xpLevels\":3}}"));
        assertNull(InventoryRestoreClient.parse("{\"ok\":true,\"restore\":{\"id\":\"r\",\"inventory\":[]}}"));
        assertNull(InventoryRestoreClient.parse("[]"));
    }

    @Test
    @DisplayName("a stack without a slot or SNBT is dropped rather than guessed at")
    void parseDropsIncompleteStacks() {
        InventoryRestoreClient.Restore r = InventoryRestoreClient.parse(
            "{\"ok\":true,\"restore\":{\"id\":\"r\",\"inventory\":["
                + "{\"id\":\"minecraft:dirt\",\"count\":1,\"nbt\":\"{}\"},"
                + "{\"slot\":2,\"id\":\"minecraft:dirt\",\"count\":1},"
                + "{\"slot\":3,\"id\":\"minecraft:dirt\",\"count\":1,\"nbt\":\"{id:\\\"minecraft:dirt\\\",count:1}\"}]}}");
        assertNotNull(r);
        assertEquals(1, r.inventory().size());
        assertEquals(3, r.inventory().get(0).slot());
        assertEquals(-1, r.xpLevels());
    }

    @Test
    @DisplayName("a run block parses its x, run state and Long Way Back carriage")
    void parseRun() {
        InventoryRestoreClient.Restore r = InventoryRestoreClient.parse(
            "{\"ok\":true,\"restore\":{\"id\":\"r\",\"inventory\":[],\"xpLevels\":17,"
                + "\"run\":{\"x\":9140.6,\"runState\":\"{travelledCarriageIndex:237}\",\"longWayBackMaxCarriage\":237}}}");
        assertNotNull(r);
        assertNotNull(r.run());
        assertEquals(9140.6, r.run().x());
        assertEquals("{travelledCarriageIndex:237}", r.run().runState());
        assertEquals(237, r.run().longWayBackMaxCarriage());
    }

    @Test
    @DisplayName("a run block alone is still a restore, and its absence leaves run null")
    void parseRunOnlyAndAbsent() {
        InventoryRestoreClient.Restore runOnly = InventoryRestoreClient.parse(
            "{\"ok\":true,\"restore\":{\"id\":\"r\",\"run\":{\"x\":10,\"runState\":\"{}\"}}}");
        assertNotNull(runOnly);
        assertEquals(-1, runOnly.run().longWayBackMaxCarriage());

        InventoryRestoreClient.Restore none = InventoryRestoreClient.parse(
            "{\"ok\":true,\"restore\":{\"id\":\"r\",\"xpLevels\":3}}");
        assertNotNull(none);
        assertNull(none.run());
    }

    @Test
    @DisplayName("a malformed run block is dropped, and the items still arrive")
    void parseMalformedRunKeepsItems() {
        String items = "\"inventory\":[{\"slot\":3,\"id\":\"minecraft:dirt\",\"count\":1,\"nbt\":\"{id:\\\"minecraft:dirt\\\",count:1}\"}]";
        for (String run : new String[] {
            "{\"runState\":\"{}\"}",                    // no x
            "{\"x\":\"far\",\"runState\":\"{}\"}",        // x not a number
            "{\"x\":4.0E7,\"runState\":\"{}\"}",          // past the world border
            "{\"x\":10,\"runState\":\"  \"}",             // blank state
            "[1,2]"}) {
            InventoryRestoreClient.Restore r = InventoryRestoreClient.parse(
                "{\"ok\":true,\"restore\":{\"id\":\"r\"," + items + ",\"run\":" + run + "}}");
            assertNotNull(r, run);
            assertNull(r.run(), run);
            assertEquals(1, r.inventory().size(), run);
        }
    }

    @Test
    @DisplayName("the ack carries a dashless uuid, the state and the counts")
    void ackBody() {
        UUID uuid = UUID.fromString("7b7774bd-61fc-44b5-9b8b-3f38ce70a443");
        JsonObject o = JsonParser.parseString(InventoryRestoreClient.ackBody(uuid, "r_1",
            new InventoryRestoreClient.Outcome(true, null, 23, 2, 0))).getAsJsonObject();
        assertEquals("7b7774bd61fc44b59b8b3f38ce70a443", o.get("uuid").getAsString());
        assertEquals("r_1", o.get("id").getAsString());
        assertEquals("applied", o.get("state").getAsString());
        assertEquals(23, o.get("placed").getAsInt());
        assertEquals(2, o.get("displaced").getAsInt());
        assertEquals(0, o.get("skipped").getAsInt());
        assertFalse(o.has("reason"));
        assertFalse(o.has("relocatedX"));
        JsonObject moved = JsonParser.parseString(InventoryRestoreClient.ackBody(uuid, "r_1",
            new InventoryRestoreClient.Outcome(true, null, 1, 0, 0).withRelocatedX(9140.6))).getAsJsonObject();
        assertEquals(9140.6, moved.get("relocatedX").getAsDouble());

        JsonObject declined = JsonParser.parseString(InventoryRestoreClient.ackBody(uuid, "r_1",
            new InventoryRestoreClient.Outcome(false, "nope", 0, 0, 0))).getAsJsonObject();
        assertEquals("declined", declined.get("state").getAsString());
        assertEquals("nope", declined.get("reason").getAsString());
    }

    @Test
    @DisplayName("an Ender Chest block parses on its own, and a chest-only restore still counts")
    void parseEnderChest() {
        String body = "{\"ok\":true,\"restore\":{\"id\":\"r_ec\",\"inventory\":[],\"armor\":[],\"offhand\":[],"
            + "\"enderChest\":{\"slot\":\"survival|hard\",\"items\":["
            + "{\"slot\":80,\"id\":\"minecraft:elytra\",\"count\":1,\"nbt\":\"{id:\\\"minecraft:elytra\\\",count:1}\"}]}}}";
        InventoryRestoreClient.Restore r = InventoryRestoreClient.parse(body);
        assertNotNull(r);
        assertEquals("survival|hard", r.enderChest().slot());
        assertEquals(80, r.enderChest().items().get(0).slot());
        assertNull(InventoryRestoreClient.parse(
            "{\"ok\":true,\"restore\":{\"id\":\"r_x\",\"enderChest\":{\"slot\":\"\",\"items\":[]}}}"));
    }

    @Test
    @DisplayName("the ack carries chestPlaced and the skip reason")
    void ackWithChest() {
        JsonObject o = JsonParser.parseString(InventoryRestoreClient.ackBody(UUID.randomUUID(), "r_ec",
            new InventoryRestoreClient.Outcome(true, null, 3, 0, 0).withChest(0, "chest_slot_mismatch:survival")))
            .getAsJsonObject();
        assertEquals(0, o.get("chestPlaced").getAsInt());
        assertEquals("chest_slot_mismatch:survival", o.get("reason").getAsString());
        JsonObject plain = JsonParser.parseString(InventoryRestoreClient.ackBody(UUID.randomUUID(), "r_1",
            new InventoryRestoreClient.Outcome(true, null, 3, 0, 0))).getAsJsonObject();
        assertFalse(plain.has("chestPlaced"));
    }

    @Test
    @DisplayName("a claim is accepted only as a signed yes to this id, nonce, world and player")
    void claimAccepted() throws Exception {
        java.security.KeyPair k = SignedRelayDocTestSupport.keys();
        String uuid = "069a79f444e94726a5befca90e38aaf5";
        JsonObject sent = new JsonObject();
        sent.addProperty("uuid", uuid);
        sent.addProperty("id", "r_1a2b");
        sent.addProperty("nonce", "ab".repeat(16));
        sent.addProperty("world", "00000000deadbeef");
        JsonObject doc = new JsonObject();
        doc.addProperty("id", "r_1a2b");
        doc.addProperty("nonce", "ab".repeat(16));
        doc.addProperty("world", "00000000deadbeef");
        JsonObject yes = SignedRelayDocTestSupport.answer(k, InventoryRestoreClient.CLAIM_KIND, uuid, 5000, doc);
        org.junit.jupiter.api.Assertions.assertTrue(InventoryRestoreClient.CLAIM.accepted(yes.toString(), sent, 1000, k.getPublic()));
        for (String field : new String[] {"id", "nonce", "world"}) {
            JsonObject other = sent.deepCopy();
            other.addProperty(field, "r_other");
            assertFalse(InventoryRestoreClient.CLAIM.accepted(yes.toString(), other, 1000, k.getPublic()), field);
        }
        JsonObject no = yes.deepCopy();
        no.addProperty("first", false);
        assertFalse(InventoryRestoreClient.CLAIM.accepted(no.toString(), sent, 1000, k.getPublic()), "first:false");
        assertFalse(InventoryRestoreClient.CLAIM.accepted(yes.toString(), sent, 6000, k.getPublic()), "expired");
        assertFalse(InventoryRestoreClient.CLAIM.accepted("{\"ok\":true,\"first\":true}", sent, 1000, k.getPublic()), "unsigned");
        assertFalse(InventoryRestoreClient.CLAIM.accepted(yes.toString(), sent, 1000, null), "only the relay's own key counts");
        assertFalse(InventoryRestoreClient.CLAIM.accepted("<html>", sent, 1000, k.getPublic()));
    }

    @Test
    @DisplayName("claim nonces are 32 lower-case hex characters and never repeat")
    void nonces() {
        String a = InventoryRestoreClient.newNonce();
        org.junit.jupiter.api.Assertions.assertTrue(a.matches("[0-9a-f]{32}"));
        org.junit.jupiter.api.Assertions.assertNotEquals(a, InventoryRestoreClient.newNonce());
    }

    @Test
    @DisplayName("a progress-only restore is usable, an older answer has none, and the ack carries the counts")
    void progress() {
        InventoryRestoreClient.Restore r = InventoryRestoreClient.parse(
            "{\"ok\":true,\"restore\":{\"id\":\"r1\",\"progress\":{\"v\":1,\"perks\":{\"normal\":{\"health\":2}}}}}");
        assertEquals(2, r.progress().perks().get("normal").get("health"));
        org.junit.jupiter.api.Assertions.assertFalse(r.hasItems());
        InventoryRestoreClient.Restore old = InventoryRestoreClient.parse("{\"ok\":true,\"restore\":{\"id\":\"r\",\"xpLevels\":3}}");
        assertNull(old.progress());
        org.junit.jupiter.api.Assertions.assertTrue(old.hasItems());
        assertNull(InventoryRestoreClient.parse("{\"ok\":true,\"restore\":{\"id\":\"r\",\"progress\":{\"v\":1}}}"));
        String ack = InventoryRestoreClient.ackBody(java.util.UUID.randomUUID(), "r1",
            new InventoryRestoreClient.Outcome(true, null, 0, 0, 0).withProgress(4, 1));
        com.google.gson.JsonObject o = com.google.gson.JsonParser.parseString(ack).getAsJsonObject();
        assertEquals(4, o.get("advancementsAdded").getAsInt());
        assertEquals(1, o.get("perksRaised").getAsInt());
    }
}
