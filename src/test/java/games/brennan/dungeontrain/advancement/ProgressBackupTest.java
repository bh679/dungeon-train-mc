package games.brennan.dungeontrain.advancement;

import games.brennan.dungeontrain.backup.PlayerProgressSnapshot;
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

/** {@link ProgressBackup}: a backup reads every profile, and a restore only ever adds to them. */
class ProgressBackupTest {

    private static final UUID PLAYER = UUID.fromString("12345678-1234-1234-1234-123456789abc");
    private static final ResourceLocation STONE = ResourceLocation.parse("minecraft:story/mine_stone");
    private static final ResourceLocation CARTS = ResourceLocation.parse("dungeontrain:dungeon_train/carts_100");
    private static final ResourceLocation EDITOR = ResourceLocation.parse("dungeontrain:editor/save");
    private static final ResourceLocation MOBS = ResourceLocation.parse("dungeontrain:enchiridion/most_wanted");
    private static final ProgressBackup.Finishes NEVER = (id, held) -> false;

    @TempDir
    Path dir;

    @BeforeEach
    void useTemp() {
        GlobalAchievementStore.useDirectoryForTests(dir);
        GlobalCriteriaProgress.useDirectoryForTests(dir);
    }

    @AfterEach
    void reset() {
        GlobalAchievementStore.resetForTests();
        GlobalCriteriaProgress.resetForTests();
    }

    private static Advancements earned(ResourceLocation... ids) {
        return new Advancements(Set.of(ids), Set.of(), Map.of(), false);
    }

    @Test
    @DisplayName("a backup holds every profile, with earned and on-trust advancements kept apart")
    void readsEveryProfile() {
        GlobalAchievementStore.append(PLAYER, "normal", STONE);
        GlobalAchievementStore.appendAllAbsorbed(PLAYER, "normal", List.of(CARTS));
        GlobalAchievementStore.append(PLAYER, "hard", CARTS);
        GlobalAchievementStore.append(PLAYER, "shared", EDITOR);
        GlobalAchievementStore.append(PLAYER, "perktest", STONE);
        GlobalCriteriaProgress.addAll(PLAYER, "easy", MOBS, List.of("minecraft:blaze"));

        Map<String, Advancements> read = ProgressBackup.read(PLAYER);
        assertEquals(Set.of("normal", "hard", "shared", "perktest", "easy"), read.keySet());
        assertEquals(Set.of(STONE), read.get("normal").granted());
        assertEquals(Set.of(CARTS), read.get("normal").absorbed());
        assertEquals(Map.of(MOBS, Set.of("minecraft:blaze")), read.get("easy").criteria());
    }

    @Test
    @DisplayName("a backup taken after logout still sees writes that are only queued")
    void seesQueuedWrites() {
        GlobalAchievementStore.append(PLAYER, "normal", STONE);
        GlobalAchievementStore.evict(PLAYER);
        assertEquals(Set.of(STONE), ProgressBackup.read(PLAYER).get("normal").granted());
    }

    @Test
    @DisplayName("readWhole: one damaged file of either kind means no copy at all; otherwise the same as read")
    void readWholeIsAllOrNothing() throws Exception {
        assertEquals(Map.of(), ProgressBackup.readWhole(PLAYER), "a new player has nothing, which is fine");
        GlobalAchievementStore.append(PLAYER, "normal", STONE);
        GlobalCriteriaProgress.addAll(PLAYER, "easy", MOBS, List.of("minecraft:blaze"));
        assertEquals(ProgressBackup.read(PLAYER), ProgressBackup.readWhole(PLAYER));
        GlobalAchievementStore.flushAndClearAll();
        GlobalCriteriaProgress.flushAndClearAll();

        try (var files = Files.list(dir)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                String whole = Files.readString(file);
                Files.writeString(file, "{ half a fi");
                assertEquals(null, ProgressBackup.readWhole(PLAYER), file.getFileName().toString());
                Files.writeString(file, whole);
            }
        }
        assertEquals(Set.of("normal", "easy"), ProgressBackup.readWhole(PLAYER).keySet());
    }

    @Test
    @DisplayName("an edited file is backed up marked, without changing the file")
    void editedFileIsMarked() throws Exception {
        GlobalAchievementStore.append(PLAYER, "normal", STONE);
        GlobalAchievementStore.flushAndClearAll();
        Path file = dir.resolve(GlobalAchievementStore.fileName(PLAYER, "normal"));
        String edited = Files.readString(file).replace("mine_stone", "mine_diamond");
        Files.writeString(file, edited);

        assertTrue(ProgressBackup.read(PLAYER).get("normal").tainted());
        GlobalAchievementStore.flush();
        assertEquals(edited, Files.readString(file));
    }

    @Test
    @DisplayName("restored advancements are on trust, never earned, and nothing is taken away")
    void restoreAddsOnTrust() {
        GlobalAchievementStore.append(PLAYER, "normal", STONE);
        int added = ProgressBackup.merge(PLAYER, Map.of("normal", earned(CARTS), "hard", earned(STONE, CARTS)), NEVER);

        assertEquals(3, added);
        assertEquals(Set.of(STONE, CARTS), GlobalAchievementStore.read(PLAYER, "normal"));
        assertEquals(Set.of(CARTS), GlobalAchievementStore.unverified(PLAYER, "normal"));
        assertEquals(Set.of(STONE, CARTS), GlobalAchievementStore.unverified(PLAYER, "hard"));
        assertEquals(0, ProgressBackup.merge(PLAYER, Map.of("normal", earned(STONE, CARTS)), NEVER));
        assertEquals(Set.of(CARTS), GlobalAchievementStore.unverified(PLAYER, "normal"));
    }

    @Test
    @DisplayName("half-finished collections are joined, and one that becomes complete finishes on trust")
    void restoreJoinsCriteria() {
        GlobalCriteriaProgress.addAll(PLAYER, "normal", MOBS, List.of("a"));
        Map<String, Advancements> backup = Map.of("normal",
            new Advancements(Set.of(), Set.of(), Map.of(MOBS, Set.of("b")), false));

        assertEquals(0, ProgressBackup.merge(PLAYER, backup, NEVER));
        assertEquals(Set.of("a", "b"), GlobalCriteriaProgress.criteria(PLAYER, "normal", MOBS));

        assertEquals(1, ProgressBackup.merge(PLAYER, backup, (id, held) -> held.containsAll(Set.of("a", "b"))));
        assertEquals(Set.of(MOBS), GlobalAchievementStore.unverified(PLAYER, "normal"));
        assertTrue(GlobalCriteriaProgress.criteria(PLAYER, "normal", MOBS).isEmpty());
    }

    @Test
    @DisplayName("an advancement already finished here gets no half-finished entry back")
    void finishedBeatsCriteria() {
        GlobalAchievementStore.append(PLAYER, "normal", MOBS);
        ProgressBackup.merge(PLAYER, Map.of("normal",
            new Advancements(Set.of(), Set.of(), Map.of(MOBS, Set.of("b")), false)), NEVER);
        assertTrue(GlobalCriteriaProgress.read(PLAYER, "normal").isEmpty());
        assertTrue(GlobalAchievementStore.unverified(PLAYER, "normal").isEmpty());
    }

    @Test
    @DisplayName("a profile this game does not have is skipped")
    void unknownProfile() throws Exception {
        assertEquals(0, ProgressBackup.merge(PLAYER, Map.of("made_up", earned(STONE)), NEVER));
        GlobalAchievementStore.flush();
        assertFalse(Files.exists(dir.resolve(PLAYER + ".made_up.json")));
    }

    @Test
    @DisplayName("lost files come back: back up, delete, restore")
    void roundTrip() throws Exception {
        GlobalAchievementStore.append(PLAYER, "normal", STONE);
        GlobalAchievementStore.append(PLAYER, "hard", CARTS);
        PlayerProgressSnapshot backup = new PlayerProgressSnapshot(ProgressBackup.read(PLAYER), Map.of());
        GlobalAchievementStore.flushAndClearAll();
        for (String partition : List.of("normal", "hard")) {
            Files.delete(dir.resolve(GlobalAchievementStore.fileName(PLAYER, partition)));
        }
        assertTrue(ProgressBackup.read(PLAYER).isEmpty());

        ProgressBackup.merge(PLAYER, backup.advancements(), NEVER);
        assertEquals(Set.of(STONE), GlobalAchievementStore.read(PLAYER, "normal"));
        assertEquals(Set.of(CARTS), GlobalAchievementStore.read(PLAYER, "hard"));
    }
}
