package games.brennan.dungeontrain.liveroom.wire;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LiveRoomEventTest {

    private static final ItemLook SWORD = new ItemLook("minecraft:netherite_sword", 1, true);
    private static final ItemLook BREAD = new ItemLook("minecraft:bread", 64, false);

    /** One of every kind, with values that survive the wire's rounding exactly. */
    private static final List<LiveRoomEvent> EVERY_KIND = List.of(
        new LiveRoomEvent.Swing(0, false),
        new LiveRoomEvent.Swing(3, true),
        new LiveRoomEvent.HeldItem(1, true, BREAD),
        new LiveRoomEvent.HeldItem(0, false, ItemLook.NOTHING),
        new LiveRoomEvent.Hit(0, 2, 12.25f, 90f, true, 100, SWORD),
        new LiveRoomEvent.Hit(1, 0, 0f, -180f, false, 0, ItemLook.NOTHING),
        new LiveRoomEvent.BlockEdit(0, -12, 300, 7, "minecraft:oak_stairs[facing=north,half=top]", 2),
        new LiveRoomEvent.Hurt(2, 7.5f, 1, false),
        new LiveRoomEvent.Hurt(0, 0f, 3, true),
        new LiveRoomEvent.Equip(0, new ItemLook("minecraft:diamond_helmet", 1, false), ItemLook.NOTHING,
            new ItemLook("minecraft:iron_leggings", 1, true), ItemLook.NOTHING, new ItemLook("minecraft:shield", 1, false)),
        new LiveRoomEvent.Chat(0, "hello, 你好"),
        new LiveRoomEvent.Look(1, UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5"), "Notch"),
        new LiveRoomEvent.ItemAsk(0, 0xFFFFFFFFL),
        new LiveRoomEvent.ItemGrant(0, 17, true, new byte[] {1, 2, 3, -4}),
        new LiveRoomEvent.ItemGrant(1, 18, false, new byte[0]));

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
    @DisplayName("each kind has its own number")
    void kindsDiffer() {
        assertEquals(10, EVERY_KIND.stream().map(LiveRoomEvent::kind).distinct().count());
    }

    @Test
    @DisplayName("damage and health are held to what two bytes carry")
    void clamps() {
        LiveRoomEvent.Hit back = (LiveRoomEvent.Hit) LiveRoomEvent.decode(LiveRoomEvent.KIND_HIT,
            LiveRoomEvent.encode(new LiveRoomEvent.Hit(0, 0, 9_999f, 0f, false, 250, ItemLook.NOTHING)));
        assertEquals(655.35f, back.damage(), 0.001f);
        assertEquals(100, back.chargePercent());
        LiveRoomEvent.Hurt hurt = (LiveRoomEvent.Hurt) LiveRoomEvent.decode(LiveRoomEvent.KIND_HURT,
            LiveRoomEvent.encode(new LiveRoomEvent.Hurt(0, -3f, 0, false)));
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
        byte[] whole = LiveRoomEvent.encode(new LiveRoomEvent.Look(1, UUID.randomUUID(), "Steve"));
        byte[] cut = java.util.Arrays.copyOf(whole, whole.length - 2);
        assertThrows(RuntimeException.class, () -> LiveRoomEvent.decode(LiveRoomEvent.KIND_LOOK, cut));
        assertThrows(RuntimeException.class, () -> LiveRoomEvent.decode(LiveRoomEvent.KIND_SWING, new byte[0]));
    }
}
