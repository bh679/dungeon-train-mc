package games.brennan.dungeontrain.advancement;

import games.brennan.dungeonperks.perks.PerksGate;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class LiveAdvancementCopyTest {

    private static final UUID P = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");
    private static final String TEST = PerksGate.TEST_PROFILE;
    private static final ResourceLocation A = id("a"), B = id("b"), C = id("c"), D = id("d"), E = id("e");

    @TempDir
    Path dir;

    private static ResourceLocation id(String name) {
        return ResourceLocation.fromNamespaceAndPath("dungeontrain", "dungeon_train/" + name);
    }

    @BeforeEach
    void stores() {
        GlobalAchievementStore.useDirectoryForTests(dir);
        GlobalCriteriaProgress.useDirectoryForTests(dir);
    }

    @AfterEach
    void reset() {
        GlobalAchievementStore.resetForTests();
        GlobalCriteriaProgress.resetForTests();
    }

    @Test
    @DisplayName("Test gains every difficulty's advancements, keeps its own, and live files don't change")
    void unionOnlyIntoTest() throws Exception {
        GlobalAchievementStore.appendAll(P, "normal", List.of(A, B));
        GlobalAchievementStore.appendAll(P, "hard", List.of(B, C));
        GlobalAchievementStore.appendAllAbsorbed(P, "hard", List.of(E));
        GlobalAchievementStore.appendAll(P, TEST, List.of(D));
        GlobalCriteriaProgress.addAll(P, "normal", id("mobs"), List.of("zombie"));
        GlobalCriteriaProgress.addAll(P, "hard", id("mobs"), List.of("creeper"));
        GlobalCriteriaProgress.addAll(P, "easy", A, List.of("part"));
        GlobalAchievementStore.flush();
        GlobalCriteriaProgress.flush();
        Path normal = dir.resolve(GlobalAchievementStore.fileName(P, "normal"));
        Path hard = dir.resolve(GlobalAchievementStore.fileName(P, "hard"));
        byte[] normalBefore = Files.readAllBytes(normal), hardBefore = Files.readAllBytes(hard);

        assertEquals(new LiveAdvancementCopy.Counts(4, 1, 5), LiveAdvancementCopy.counts(P));
        assertEquals(4, LiveAdvancementCopy.intoTest(P));
        assertEquals(0, LiveAdvancementCopy.intoTest(P));

        assertEquals(Set.of(A, B, C, D, E), GlobalAchievementStore.read(P, TEST));
        assertEquals(Set.of(E), GlobalAchievementStore.unverified(P, TEST));
        assertEquals(Set.of("zombie", "creeper"), GlobalCriteriaProgress.criteria(P, TEST, id("mobs")));
        assertTrue(GlobalCriteriaProgress.criteria(P, TEST, A).isEmpty(), "already finished");
        GlobalAchievementStore.flush();
        assertArrayEquals(normalBefore, Files.readAllBytes(normal));
        assertArrayEquals(hardBefore, Files.readAllBytes(hard));
    }

    @Test
    @DisplayName("a rehearsal leaves Test with the live advancements and nothing else, and live files as they were")
    void replaceTest() throws Exception {
        GlobalAchievementStore.appendAll(P, "normal", List.of(A));
        GlobalAchievementStore.appendAll(P, "hard", List.of(B));
        GlobalAchievementStore.appendAll(P, TEST, List.of(C, D));
        GlobalCriteriaProgress.addAll(P, "hard", id("mobs"), List.of("creeper"));
        GlobalCriteriaProgress.addAll(P, TEST, id("mobs"), List.of("zombie"));
        GlobalCriteriaProgress.addAll(P, TEST, E, List.of("part"));
        GlobalAchievementStore.flush();
        GlobalCriteriaProgress.flush();
        List<Path> live = List.of(dir.resolve(GlobalAchievementStore.fileName(P, "normal")),
            dir.resolve(GlobalAchievementStore.fileName(P, "hard")), GlobalCriteriaProgress.file(P, "hard"));
        live = live.stream().map(p -> dir.resolve(p.getFileName())).toList();
        List<byte[]> before = new java.util.ArrayList<>();
        for (Path file : live) before.add(Files.readAllBytes(file));

        assertEquals(2, LiveAdvancementCopy.replaceTest(P));
        GlobalAchievementStore.flushAndClearAll();
        GlobalCriteriaProgress.flushAndClearAll();

        assertEquals(Set.of(A, B), GlobalAchievementStore.read(P, TEST));
        assertEquals(Set.of("creeper"), GlobalCriteriaProgress.criteria(P, TEST, id("mobs")));
        assertTrue(GlobalCriteriaProgress.criteria(P, TEST, E).isEmpty());
        for (int i = 0; i < live.size(); i++) assertArrayEquals(before.get(i), Files.readAllBytes(live.get(i)));
    }
}
