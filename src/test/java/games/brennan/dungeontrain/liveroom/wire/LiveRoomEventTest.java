package games.brennan.dungeontrain.liveroom.wire;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LiveRoomEventTest {

    private static final ItemLook SWORD = new ItemLook("minecraft:netherite_sword", 1, true);
    private static final ItemLook BREAD = new ItemLook("minecraft:bread", 64, false);

    /** One of every kind, with values that survive the wire's rounding exactly. */
    private static final List<LiveRoomEvent> EVERY_KIND = List.of(
        new LiveRoomEvent.Look(1, SWORD, new ItemLook("minecraft:shield", 1, false),
            new ItemLook("minecraft:diamond_helmet", 1, false), ItemLook.NOTHING,
            new ItemLook("minecraft:iron_leggings", 1, true), ItemLook.NOTHING),
        new LiveRoomEvent.Swing(0, false),
        new LiveRoomEvent.Swing(3, true),
        new LiveRoomEvent.UseItem(1, true, true),
        new LiveRoomEvent.UseItem(0, false, false),
        new LiveRoomEvent.Hit(0, 2, 12.25f, 90f, true, 100, SWORD),
        new LiveRoomEvent.Hit(1, 0, 0f, -180f, false, 0, ItemLook.NOTHING),
        new LiveRoomEvent.HitResult(2, 0, 7.5f, false),
        new LiveRoomEvent.HitResult(0, 1, 20f, true),
        new LiveRoomEvent.Hurt(2, 7.5f, 1),
        new LiveRoomEvent.Death(3),
        new LiveRoomEvent.BlockEdit(0, -12, 300, 7, "minecraft:oak_stairs[facing=north,half=top]", 2, 0xFFFFFFFFL),
        new LiveRoomEvent.EditListChunk(new byte[] {5, 4, 3, -2}),
        new LiveRoomEvent.EditListEnd(),
        new LiveRoomEvent.ItemAsk(0, 0xFFFFFFFFL),
        new LiveRoomEvent.ItemGrant(0, 17, true, new byte[] {1, 2, 3, -4}),
        new LiveRoomEvent.ItemGrant(1, 18, false, new byte[0]),
        new LiveRoomEvent.Chat(0, "hello, 你好"));

    @Test
    @DisplayName("every event comes back as it was sent")
    void roundTrip() {
        for (LiveRoomEvent event : EVERY_KIND) {
            byte[] body = LiveRoomEvent.encode(event);
            assertEquals(event, LiveRoomEvent.decode(event.kind(), body), event.toString());
        }
    }

    @Test
    @DisplayName("every kind the interface permits is in the round trip")
    void everyKindCovered() {
        for (Class<?> kind : LiveRoomEvent.class.getPermittedSubclasses()) {
            if (kind == LiveRoomEvent.Unknown.class) continue;
            assertTrue(EVERY_KIND.stream().anyMatch(kind::isInstance), kind.getSimpleName() + " has no round trip");
        }
    }

    @Test
    @DisplayName("the kinds carry the relay protocol's numbers, 1 to 12, and the dev text line sits clear of them")
    void kindNumbers() {
        assertEquals(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 64),
            EVERY_KIND.stream().map(LiveRoomEvent::kind).distinct().toList());
        assertEquals(1, LiveRoomEvent.KIND_LOOK);
        assertEquals(2, LiveRoomEvent.KIND_SWING);
        assertEquals(3, LiveRoomEvent.KIND_USE_ITEM);
        assertEquals(4, LiveRoomEvent.KIND_HIT);
        assertEquals(5, LiveRoomEvent.KIND_HIT_RESULT);
        assertEquals(6, LiveRoomEvent.KIND_HURT);
        assertEquals(7, LiveRoomEvent.KIND_DEATH);
        assertEquals(8, LiveRoomEvent.KIND_BLOCK_EDIT);
        assertEquals(9, LiveRoomEvent.KIND_EDIT_LIST_CHUNK);
        assertEquals(10, LiveRoomEvent.KIND_EDIT_LIST_END);
        assertEquals(11, LiveRoomEvent.KIND_ITEM_ASK);
        assertEquals(12, LiveRoomEvent.KIND_ITEM_GRANT);
    }

    @Test
    @DisplayName("a piece of the edit list may be the full 255 bytes; a look in full netherite fits, six very long names do not")
    void sizes() {
        assertEquals(255, LiveRoomEvent.encode(new LiveRoomEvent.EditListChunk(new byte[255])).length);
        assertThrows(IllegalArgumentException.class, () -> LiveRoomEvent.encode(new LiveRoomEvent.EditListChunk(new byte[256])));
        ItemLook chest = new ItemLook("minecraft:netherite_chestplate", 1, true);
        assertTrue(LiveRoomEvent.encode(new LiveRoomEvent.Look(0, chest, chest, chest, chest, chest, chest)).length <= 255);
        ItemLook longName = new ItemLook("some_long_mod_name:reinforced_netherite_chestplate", 1, true);
        assertThrows(IllegalArgumentException.class, () -> LiveRoomEvent.encode(
            new LiveRoomEvent.Look(0, longName, longName, longName, longName, longName, longName)));
    }

    @Test
    @DisplayName("damage and health are held to what two bytes carry")
    void clamps() {
        LiveRoomEvent.Hit back = (LiveRoomEvent.Hit) LiveRoomEvent.decode(LiveRoomEvent.KIND_HIT,
            LiveRoomEvent.encode(new LiveRoomEvent.Hit(0, 0, 9_999f, 0f, false, 250, ItemLook.NOTHING)));
        assertEquals(655.35f, back.damage(), 0.001f);
        assertEquals(100, back.chargePercent());
        LiveRoomEvent.Hurt hurt = (LiveRoomEvent.Hurt) LiveRoomEvent.decode(LiveRoomEvent.KIND_HURT,
            LiveRoomEvent.encode(new LiveRoomEvent.Hurt(0, -3f, 0)));
        assertEquals(0f, hurt.healthAfter());
    }

    @Test
    @DisplayName("a body over 255 bytes is refused")
    void tooBig() {
        assertThrows(IllegalArgumentException.class, () -> LiveRoomEvent.encode(new LiveRoomEvent.Chat(0, "x".repeat(255))));
        assertThrows(IllegalArgumentException.class, () -> LiveRoomEvent.encode(new LiveRoomEvent.Chat(0, "x".repeat(4_000))));
        assertThrows(IllegalArgumentException.class,
            () -> LiveRoomEvent.encode(new LiveRoomEvent.ItemGrant(0, 1, true, new byte[251])));
        assertEquals(255, LiveRoomEvent.encode(new LiveRoomEvent.Chat(0, "x".repeat(253))).length);
    }

    @Test
    @DisplayName("an unknown kind is kept as it came")
    void unknownKind() {
        byte[] body = {9, 8, 7};
        LiveRoomEvent event = LiveRoomEvent.decode(200, body);
        assertEquals(new LiveRoomEvent.Unknown(200, body), event);
        assertEquals(200, event.kind());
    }

    @Test
    @DisplayName("a cut-off body throws, for the caller to skip")
    void cutOff() {
        byte[] whole = LiveRoomEvent.encode(new LiveRoomEvent.BlockEdit(1, 1, 2, 3, "minecraft:stone", 0, 9));
        byte[] cut = java.util.Arrays.copyOf(whole, whole.length - 2);
        assertThrows(RuntimeException.class, () -> LiveRoomEvent.decode(LiveRoomEvent.KIND_BLOCK_EDIT, cut));
        assertThrows(RuntimeException.class, () -> LiveRoomEvent.decode(LiveRoomEvent.KIND_SWING, new byte[0]));
    }
}
