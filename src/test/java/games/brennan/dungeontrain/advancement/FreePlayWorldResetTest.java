package games.brennan.dungeontrain.advancement;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * A Free Play reset clears this world's tree and never the saved profile: the cleared ids are noted
 * ({@link AdvancementProfiles#withWorldReset}) and kept out of the replay
 * ({@link AdvancementProfiles#withoutWorldReset}). The live-player plumbing around them needs a server.
 */
final class FreePlayWorldResetTest {

    private static final ResourceLocation BURRITO = CompletionistAdvancement.ID;
    private static final ResourceLocation NETHER = ResourceLocation.parse("dungeontrain:dungeon_train/reached_nether");
    private static final ResourceLocation SECRET = ResourceLocation.parse("dungeontrain:secrete_menu/root");

    @Test
    @DisplayName("Cleared ids are noted once each, in order")
    void notesEachClearedIdOnce() {
        List<ResourceLocation> noted = AdvancementProfiles.withWorldReset(List.of(BURRITO), List.of(BURRITO, NETHER));
        assertEquals(List.of(BURRITO, NETHER), noted);
    }

    @Test
    @DisplayName("Nothing new leaves the note as it was")
    void nothingNewIsTheSameList() {
        List<ResourceLocation> before = List.of(BURRITO, NETHER);
        assertSame(before, AdvancementProfiles.withWorldReset(before, List.of(NETHER)));
        assertSame(before, AdvancementProfiles.withWorldReset(before, List.of()));
    }

    @Test
    @DisplayName("The replay leaves out what was cleared here and keeps the rest")
    void replaySkipsClearedIds() {
        Set<ResourceLocation> banked = new LinkedHashSet<>(List.of(BURRITO, NETHER, SECRET));
        assertEquals(Set.of(SECRET), AdvancementProfiles.withoutWorldReset(banked, List.of(BURRITO, NETHER)));
        // The saved profile's own set is not changed by the read.
        assertEquals(3, banked.size());
    }

    @Test
    @DisplayName("A world that never reset in Free Play replays everything")
    void noResetReplaysEverything() {
        Set<ResourceLocation> banked = new LinkedHashSet<>(List.of(BURRITO, NETHER));
        assertEquals(banked, AdvancementProfiles.withoutWorldReset(banked, List.of()));
    }
}
