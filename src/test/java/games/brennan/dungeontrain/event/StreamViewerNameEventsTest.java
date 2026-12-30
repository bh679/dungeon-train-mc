package games.brennan.dungeontrain.event;

import com.google.gson.JsonParser;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The roll, what counts as the same stream, and keeping viewers' names out of shared carriages. */
class StreamViewerNameEventsTest {

    @Test
    void aboutHalfTheRollsGoToAViewer() {
        Random rng = new Random(42);
        int won = 0;
        for (int i = 0; i < 10_000; i++) if (StreamViewerNameEvents.viewerWins(rng.nextFloat())) won++;
        assertEquals(5_000, won, 200);
    }

    @Test
    void onlyAPausedStreamResumesAndNotForever() {
        assertFalse(StreamViewerNameEvents.resumes(0, 1_000), "still running: a new Live Eye is a new stream");
        assertTrue(StreamViewerNameEvents.resumes(1_000, 1_000 + StreamViewerNameEvents.RELOG_MS));
        assertFalse(StreamViewerNameEvents.resumes(1_000, 1_001 + StreamViewerNameEvents.RELOG_MS));
    }

    @Test
    void liveChatOffIsReadFromThePage() {
        assertTrue(StreamViewerNameEvents.chatOff(JsonParser.parseString("{\"chat\":false}").getAsJsonObject()));
        assertFalse(StreamViewerNameEvents.chatOff(JsonParser.parseString("{\"chat\":true}").getAsJsonObject()));
        assertFalse(StreamViewerNameEvents.chatOff(JsonParser.parseString("{}").getAsJsonObject()), "an older relay");
    }

    @Test
    void aTradeNamesTheVillagerByTheirNewName() {
        Component line = Component.literal("Made by Jo for Jona").withStyle(ChatFormatting.GRAY);
        Component out = StreamViewerNameEvents.renamed(line, "Jo", "a$1b");
        assertEquals("Made by a$1b for Jona", out.getString());
        assertEquals(line.getStyle(), out.getStyle());
        assertSame(line, StreamViewerNameEvents.renamed(line, "Bob", "x"));
    }

    private static CompoundTag zombie(String tag) {
        CompoundTag nbt = new CompoundTag();
        nbt.putString("CustomName", "{\"text\":\"Alice\"}");
        nbt.putBoolean("CustomNameVisible", true);
        ListTag tags = new ListTag();
        tags.add(StringTag.valueOf(tag));
        nbt.put("Tags", tags);
        return nbt;
    }

    @Test
    void viewerNamesAreStrippedFromSavedMobsAndRiders() {
        CompoundTag mount = zombie("keep_me");
        ListTag riders = new ListTag();
        riders.add(zombie(StreamViewerNameEvents.VIEWER_NAME_TAG));
        mount.put("Passengers", riders);
        StreamViewerNameEvents.stripViewerName(mount);
        assertTrue(mount.contains("CustomName"), "a name nobody watching gave stays");
        CompoundTag rider = mount.getList("Passengers", 10).getCompound(0);
        assertFalse(rider.contains("CustomName"));
        assertFalse(rider.contains("CustomNameVisible"));
        assertFalse(rider.contains("Tags"));
    }
}
