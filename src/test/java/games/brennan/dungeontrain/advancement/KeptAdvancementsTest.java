package games.brennan.dungeontrain.advancement;

import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeonperks.perks.host.PerksHost;
import games.brennan.dungeontrain.backup.PlayerProgressSnapshot.Advancements;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An advancement reset never lowers what pays perk points ({@link KeptAdvancements}). */
class KeptAdvancementsTest {

    private static final UUID P = UUID.fromString("12345678-1234-1234-1234-123456789abc");
    private static final UUID Q = UUID.fromString("87654321-4321-4321-4321-cba987654321");
    private static final ResourceLocation A = id("a"), B = id("b"), C = id("c"), D = id("d");
    private static final ResourceLocation BURRITO = CompletionistAdvancement.ID, AGAIN = StartAgainAdvancement.ID;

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

    private static PerksHost.Credited credited(UUID player, boolean testWorld) {
        return AdvancementCredit.credited(AdvancementCredit.countedFor(testWorld),
            key -> GlobalAchievementStore.read(player, key), key -> GlobalAchievementStore.isUnreadable(player, key));
    }

    /** A reset as the game does it: keep, revoke, and the logout check strikes what is gone; then a new session. */
    private static void resetAdvancements(UUID player, String profile) {
        KeptAdvancements.keep(player, profile);
        for (ResourceLocation id : GlobalAchievementStore.read(player, profile)) GlobalAchievementStore.remove(player, profile, id);
        GlobalAchievementStore.append(player, profile, AGAIN);
        GlobalAchievementStore.flushAndClearAll();
    }

    @Test
    @DisplayName("every advancement a reset clears still pays, and earning it again pays nothing more")
    void everythingClearedStaysCredited() {
        ResourceLocation tv = ResourceLocation.parse("dungeontrain:enchiridion/couch_potato");
        ResourceLocation alone = id("party_of_one"), notOff = id("help_i_cant_get_off");
        GlobalAchievementStore.appendAll(P, "normal", List.of(tv, alone, notOff, BURRITO));
        Set<ResourceLocation> before = credited(P, false).ids();
        resetAdvancements(P, "normal");
        Set<ResourceLocation> after = new java.util.HashSet<>(before);
        after.add(AGAIN);
        assertEquals(after, credited(P, false).ids());
        GlobalAchievementStore.appendAll(P, "normal", List.of(tv, alone, notOff));
        assertEquals(after, credited(P, false).ids());
        resetAdvancements(P, "normal");
        assertEquals(after, credited(P, false).ids(), "a second reset too");
    }

    @Test
    @DisplayName("each player keeps exactly what they had earned, however many that was")
    void exactPerPlayer() {
        GlobalAchievementStore.appendAll(P, "normal", List.of(A, BURRITO));
        GlobalAchievementStore.appendAll(Q, "normal", List.of(A, B, C, BURRITO));
        resetAdvancements(P, "normal");
        resetAdvancements(Q, "normal");
        assertEquals(Set.of(AGAIN), GlobalAchievementStore.read(P, "normal"), "the profile itself did reset");
        assertEquals(Set.of(A, BURRITO, AGAIN), credited(P, false).ids());
        assertEquals(Set.of(A, B, C, BURRITO, AGAIN), credited(Q, false).ids());
    }

    @Test
    @DisplayName("earning one again adds nothing, a new one adds, and a second reset keeps both rounds")
    void afterReset() {
        GlobalAchievementStore.appendAll(P, "normal", List.of(A, B));
        resetAdvancements(P, "normal");
        GlobalAchievementStore.append(P, "normal", A);
        assertEquals(Set.of(A, B, AGAIN), credited(P, false).ids());
        GlobalAchievementStore.append(P, "normal", C);
        assertEquals(Set.of(A, B, C, AGAIN), credited(P, false).ids());
        resetAdvancements(P, "normal");
        assertEquals(Set.of(A, B, C, AGAIN), credited(P, false).ids());
    }

    @Test
    @DisplayName("resets on two difficulties share one list; what was on trust stays on trust")
    void acrossDifficulties() {
        GlobalAchievementStore.append(P, "normal", A);
        GlobalAchievementStore.appendAllAbsorbed(P, "hard", List.of(B));
        resetAdvancements(P, "normal");
        resetAdvancements(P, "hard");
        assertEquals(Set.of(A, B, AGAIN), credited(P, false).ids());
        assertEquals(Set.of(B), GlobalAchievementStore.unverified(P, GlobalAchievementStore.KEPT));
    }

    @Test
    @DisplayName("a perks test world's reset and the live one never pay each other")
    void testWorldApart() {
        GlobalAchievementStore.append(P, "normal", A);
        GlobalAchievementStore.append(P, PerksGate.TEST_PROFILE, B);
        resetAdvancements(P, PerksGate.TEST_PROFILE);
        assertEquals(Set.of(A), credited(P, false).ids());
        assertEquals(Set.of(B, AGAIN), credited(P, true).ids());
    }

    @Test
    @DisplayName("a developer revocation reaches the kept list; a damaged one never costs perks")
    void revokedAndUnreadable() throws Exception {
        GlobalAchievementStore.appendAll(P, "normal", List.of(A, B));
        resetAdvancements(P, "normal");
        GlobalAchievementStore.removeEverywhere(P, A);
        assertEquals(Set.of(B, AGAIN), credited(P, false).ids());
        assertTrue(credited(P, false).trusted());

        GlobalAchievementStore.flushAndClearAll();
        Files.writeString(dir.resolve(GlobalAchievementStore.fileName(P, GlobalAchievementStore.KEPT)), "{not json");
        assertFalse(credited(P, false).trusted());
    }

    @Test
    @DisplayName("the kept list goes into a backup and comes back from one")
    void backedUp() {
        GlobalAchievementStore.appendAll(P, "normal", List.of(A, B));
        resetAdvancements(P, "normal");
        Map<String, Advancements> backup = ProgressBackup.read(P);
        assertEquals(Set.of(A, B), backup.get(GlobalAchievementStore.KEPT).granted());
        ProgressBackup.merge(Q, backup, (id, held) -> false);
        assertEquals(Set.of(A, B, AGAIN), credited(Q, false).ids());
        assertEquals(Set.of(AGAIN), GlobalAchievementStore.read(Q, "normal"));
    }

    @Test
    @DisplayName("copying live progress into Test brings the kept list, and a rehearsal drops Test's old one")
    void copiedIntoTest() {
        GlobalAchievementStore.append(P, "normal", A);
        resetAdvancements(P, "normal");
        GlobalAchievementStore.append(P, GlobalAchievementStore.TEST_KEPT, D);
        LiveAdvancementCopy.intoTest(P);
        assertEquals(Set.of(A, D, AGAIN), credited(P, true).ids());
        LiveAdvancementCopy.replaceTest(P);
        assertEquals(Set.of(A, AGAIN), credited(P, true).ids());
        assertEquals(Set.of(AGAIN), GlobalAchievementStore.read(P, PerksGate.TEST_PROFILE));
    }

    @Test
    @DisplayName("an old reset gets back only what was confirmed, never a revoked one, and only once")
    void recovered() {
        GlobalAchievementStore.append(P, "normal", AGAIN);
        assertEquals(Set.of(A, B), KeptAdvancements.missing(List.of(A, B, AGAIN), credited(P, false).ids()));
        assertEquals(1, KeptAdvancements.keepConfirmed(P, List.of(A, B), Set.of(B)));
        assertEquals(0, KeptAdvancements.keepConfirmed(P, List.of(A, B), Set.of(B)));
        assertEquals(Set.of(A, AGAIN), credited(P, false).ids());
    }
}
