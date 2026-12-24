package games.brennan.dungeontrain.advancement;

import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeonperks.perks.host.PerksHost;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which advancements pay Advancement Points: banked ones, each once, across every difficulty. */
class AdvancementCreditTest {

    private static final ResourceLocation A = ResourceLocation.parse("dungeontrain:dungeon_train/carts_100");
    private static final ResourceLocation B = ResourceLocation.parse("dungeontrain:dungeon_train/carts_1000");
    private static final ResourceLocation C = ResourceLocation.parse("dungeontrain:dungeon_train/first_chest");
    private static final UUID PLAYER = UUID.fromString("12345678-1234-1234-1234-123456789abc");

    @AfterEach
    void reset() {
        GlobalAchievementStore.resetForTests();
    }

    @Test
    @DisplayName("live play counts every difficulty's profile; a perks test world only the test profile")
    void profiles() {
        assertEquals(List.of("peaceful", "easy", "normal", "hard"), AdvancementCredit.profilesFor(null));
        assertEquals(List.of(PerksGate.TEST_PROFILE), AdvancementCredit.profilesFor(PerksGate.TEST_PROFILE));
    }

    @Test
    @DisplayName("an advancement banked on several difficulties is credited once")
    void creditedOnce() {
        Map<String, Set<ResourceLocation>> store = Map.of("normal", Set.of(A, B), "hard", Set.of(A, C));
        PerksHost.Credited credited = AdvancementCredit.credited(List.of("peaceful", "easy", "normal", "hard"),
            key -> store.getOrDefault(key, Set.of()), key -> false);
        assertEquals(Set.of(A, B, C), credited.ids());
        assertTrue(credited.trusted());
    }

    @Test
    @DisplayName("a profile file that won't read makes the count untrusted, so nothing is taken back")
    void unreadableIsUntrusted() {
        PerksHost.Credited credited = AdvancementCredit.credited(List.of("normal", "hard"),
            key -> Set.of(A), "hard"::equals);
        assertFalse(credited.trusted());
    }

    @Test
    @DisplayName("the store reports a corrupt file as unreadable, and a missing one as fine")
    void storeFlagsCorruptFiles(@TempDir Path dir) throws IOException {
        GlobalAchievementStore.useDirectoryForTests(dir);
        Files.writeString(dir.resolve(GlobalAchievementStore.fileName(PLAYER, "hard")), "{not json");
        assertTrue(GlobalAchievementStore.isUnreadable(PLAYER, "hard"));
        assertTrue(GlobalAchievementStore.read(PLAYER, "hard").isEmpty());
        assertFalse(GlobalAchievementStore.isUnreadable(PLAYER, "normal"));
    }

    @Test
    @DisplayName("Free Play notes each advancement once and keeps the list it had when nothing is new")
    void freePlayNotes() {
        List<ResourceLocation> once = AdvancementProfiles.withNoted(List.of(), A);
        assertEquals(List.of(A), once);
        assertSame(once, AdvancementProfiles.withNoted(once, A));
        assertEquals(List.of(A, B), AdvancementProfiles.withNoted(once, B));
    }

    @Test
    @DisplayName("past lives hold what is credited less what this life earned, even when it was earned before")
    void beforeThisLife() {
        assertEquals(Set.of(A, B), AdvancementCredit.before(Set.of(A, B, C), List.of(C)));
        assertEquals(Set.of(A), AdvancementCredit.before(Set.of(A), List.of()), "nothing new this life");
        assertEquals(Set.of(), AdvancementCredit.before(Set.of(C), List.of(C)), "a new player");
        assertEquals(Set.of(A), AdvancementCredit.before(Set.of(A), List.of(B)), "a Free Play earn was never credited");
    }
}
