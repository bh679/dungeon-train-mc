package games.brennan.dungeontrain.portal.tribute;

import com.google.gson.JsonParser;
import games.brennan.dungeontrain.track.variant.TrackVariantGroup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** The room a player's tribute room starts as: the weighted draw, and what every bundled candidate must have. */
class TributeRoomStartsTest {

    private static final String ROOMS = "/data/dungeontrain/portals/room/";
    private static final int PLAYERS = 8000;

    private static TrackVariantGroup.Member m(String id, int weight) {
        return new TrackVariantGroup.Member(id, weight);
    }

    private static Map<String, Integer> drawn(TrackVariantGroup group) {
        Map<String, Integer> counts = new HashMap<>();
        for (int i = 0; i < PLAYERS; i++) {
            String owner = TributeRoomStore.dashless(new UUID(i, i * 31L));
            counts.merge(TributeRoomStarts.draw(group, TributeRoomStarts.seedFor(owner, "hard")), 1, Integer::sum);
        }
        return counts;
    }

    @Test
    @DisplayName("players spread over the rooms by weight, and weight 0 is never drawn")
    void drawFollowsWeights() {
        Map<String, Integer> counts = drawn(new TrackVariantGroup(1, List.of(m("tribute_entrance", 0), m("treebute", 3))));
        assertEquals(Set.of(TributeRooms.TEMPLATE, "treebute"), counts.keySet());
        assertEquals(0.75, counts.get("treebute") / (double) PLAYERS, 0.03);
    }

    @Test
    @DisplayName("with nothing else to draw, the room is the tribute template")
    void nothingElseIsTribute() {
        assertEquals(Set.of(TributeRooms.TEMPLATE), drawn(new TrackVariantGroup(1, List.of(m("tribute_entrance", 0)))).keySet());
        assertEquals(Set.of(TributeRooms.TEMPLATE), drawn(new TrackVariantGroup(0, List.of(m("tribute_entrance", 0)))).keySet());
        assertEquals(Set.of(TributeRooms.TEMPLATE), drawn(TrackVariantGroup.EMPTY).keySet());
    }

    @Test
    @DisplayName("one player and difficulty always draw the same; another difficulty draws for itself")
    void fixedPerPlayerAndKey() {
        assertEquals(TributeRoomStarts.seedFor("abc", "hard"), TributeRoomStarts.seedFor("abc", "hard"));
        assertEquals(TributeRoomStarts.variantIndex("abc", "hard"), TributeRoomStarts.variantIndex("abc", "hard"));
        assertNotEquals(TributeRoomStarts.seedFor("abc", "hard"), TributeRoomStarts.seedFor("abc", "easy"));
        assertNotEquals(TributeRoomStarts.seedFor("abc", "hard"), TributeRoomStarts.seedFor("abd", "hard"));
    }

    @Test
    @DisplayName("every bundled starting room has the tribute room's size, and its TV and chests in the same places")
    void bundledStartsMatchTheTributeRoom() throws Exception {
        TrackVariantGroup group;
        try (InputStream in = getClass().getResourceAsStream(ROOMS + "tribute.group.json")) {
            assertNotNull(in);
            group = TrackVariantGroup.fromJson(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
        }
        CompoundTag tribute = room(TributeRooms.TEMPLATE);
        Set<String> furniture = furniture(tribute);
        assertFalse(furniture.isEmpty(), "the tribute room's own TV and chests were not found");
        for (TrackVariantGroup.Member member : group.members()) {
            if (member.weight() == 0) continue;
            CompoundTag start = room(member.id());
            assertEquals(tribute.getList("size", Tag.TAG_INT), start.getList("size", Tag.TAG_INT), member.id() + " size");
            // TributeTvRepair and TributeRoomChests put both back where the tribute template has them.
            assertEquals(furniture, furniture(start), member.id() + " TV and chests");
        }
    }

    private static CompoundTag room(String name) throws Exception {
        try (InputStream in = TributeRoomStartsTest.class.getResourceAsStream(ROOMS + name + ".nbt")) {
            assertNotNull(in, name + ".nbt does not ship");
            return NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
        }
    }

    private static Set<String> furniture(CompoundTag room) {
        ListTag palette = room.getList("palette", Tag.TAG_COMPOUND);
        ListTag blocks = room.getList("blocks", Tag.TAG_COMPOUND);
        Set<String> out = new TreeSet<>();
        for (int i = 0; i < blocks.size(); i++) {
            CompoundTag block = blocks.getCompound(i);
            String name = palette.getCompound(block.getInt("state")).getString("Name");
            if (Set.of("vista:television", "dungeontrain:dungeon_chest", "dungeontrain:tribute_chest").contains(name)) {
                out.add(name + " at " + block.getList("pos", Tag.TAG_INT));
            }
        }
        return out;
    }
}
