package games.brennan.dungeontrain.data;

import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.dungeontrain.world.WorldDataFixtures;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Each on-disk Free Play signal alone flips the probe; a clean survival save does not. */
class SaveFreePlayProbeTest {

    private static final UUID PLAYER = UUID.fromString("380df991-f603-344c-a090-369bad2a924a");

    private static void level(Path dir, boolean allowCommands) throws Exception {
        level(dir, allowCommands, null);
    }

    /** {@code embedded} is the singleplayer owner's copy inside {@code Data.Player}, or null for none. */
    private static void level(Path dir, boolean allowCommands, CompoundTag embedded) throws Exception {
        CompoundTag data = new CompoundTag();
        data.putBoolean(SaveFreePlayProbe.TAG_ALLOW_COMMANDS, allowCommands);
        if (embedded != null) data.put(SaveFreePlayProbe.TAG_PLAYER, embedded);
        CompoundTag root = new CompoundTag();
        root.put(SaveFreePlayProbe.TAG_DATA, data);
        NbtIo.writeCompressed(root, dir.resolve(SaveFreePlayProbe.LEVEL_DAT));
    }

    private static CompoundTag playerTag(boolean cheated, int gameType) {
        CompoundTag root = new CompoundTag();
        CompoundTag attachments = new CompoundTag();
        if (cheated) attachments.putBoolean(SaveFreePlayProbe.TAG_RUN_CHEATED, true);
        root.put(SaveFreePlayProbe.TAG_ATTACHMENTS, attachments);
        root.putInt(SaveFreePlayProbe.TAG_GAME_TYPE, gameType);
        return root;
    }

    private static void player(Path dir, boolean cheated, int gameType) throws Exception {
        CompoundTag root = playerTag(cheated, gameType);
        Path pd = dir.resolve(SaveFreePlayProbe.PLAYERDATA_DIR);
        Files.createDirectories(pd);
        NbtIo.writeCompressed(root, pd.resolve(PLAYER + ".dat"));
    }

    @Test
    void cleanSurvivalSaveIsNotFreePlay(@TempDir Path dir) throws Exception {
        level(dir, false);
        player(dir, false, 0);
        assertFalse(SaveFreePlayProbe.wasFreePlay(dir, PLAYER));
    }

    @Test
    void allowCommandsAloneIsFreePlay(@TempDir Path dir) throws Exception {
        level(dir, true);
        player(dir, false, 0);
        assertTrue(SaveFreePlayProbe.wasFreePlay(dir, PLAYER));
    }

    @Test
    void cheatedAttachmentAloneIsFreePlay(@TempDir Path dir) throws Exception {
        level(dir, false);
        player(dir, true, 0);
        assertTrue(SaveFreePlayProbe.wasFreePlay(dir, PLAYER));
    }

    @Test
    void creativeOrSpectatorModeIsFreePlay(@TempDir Path dir) throws Exception {
        level(dir, false);
        player(dir, false, SaveFreePlayProbe.GAME_TYPE_CREATIVE);
        assertTrue(SaveFreePlayProbe.wasFreePlay(dir, PLAYER));
        player(dir, false, SaveFreePlayProbe.GAME_TYPE_SPECTATOR);
        assertTrue(SaveFreePlayProbe.wasFreePlay(dir, PLAYER));
        player(dir, false, 2); // adventure is not a taint
        assertFalse(SaveFreePlayProbe.wasFreePlay(dir, PLAYER));
    }

    @Test
    void embeddedOwnerCopyInLevelDatCounts(@TempDir Path dir) throws Exception {
        // The singleplayer owner's copy inside level.dat is what Minecraft actually loads; a clean
        // playerdata/ file must not hide a tainted embedded one.
        level(dir, false, playerTag(false, SaveFreePlayProbe.GAME_TYPE_CREATIVE));
        player(dir, false, 0);
        assertTrue(SaveFreePlayProbe.wasFreePlay(dir, PLAYER));

        level(dir, false, playerTag(true, 0));
        assertTrue(SaveFreePlayProbe.wasFreePlay(dir, PLAYER));

        level(dir, false, playerTag(false, 0));
        assertFalse(SaveFreePlayProbe.wasFreePlay(dir, PLAYER));
    }

    @Test
    void missingFilesErrTowardsOffering(@TempDir Path dir) {
        assertFalse(SaveFreePlayProbe.wasFreePlay(dir, PLAYER));
    }

    // --- anyPlayerRunCheated: the one-time world backfill for world-wide Free Play ---

    private static void namedPlayer(Path dir, UUID id, boolean cheated, int gameType) throws Exception {
        Path pd = dir.resolve(SaveFreePlayProbe.PLAYERDATA_DIR);
        Files.createDirectories(pd);
        NbtIo.writeCompressed(playerTag(cheated, gameType), pd.resolve(id + ".dat"));
    }

    @Test
    void backfillFindsAnyCheatedPlayerAmongMany(@TempDir Path dir) throws Exception {
        level(dir, false);
        namedPlayer(dir, UUID.randomUUID(), false, 0);
        namedPlayer(dir, UUID.randomUUID(), true, 0);
        namedPlayer(dir, UUID.randomUUID(), false, 0);
        assertTrue(SaveFreePlayProbe.anyPlayerRunCheated(dir));
    }

    @Test
    void backfillIgnoresCleanPlayersAndGameModeAndAllowCommands(@TempDir Path dir) throws Exception {
        // Only the permanent attachment counts: a creative mode or Allow Cheats alone is not a
        // recorded Free Play run, and the world flag this feeds is permanent.
        level(dir, true);
        namedPlayer(dir, UUID.randomUUID(), false, 0);
        namedPlayer(dir, UUID.randomUUID(), false, SaveFreePlayProbe.GAME_TYPE_CREATIVE);
        assertFalse(SaveFreePlayProbe.anyPlayerRunCheated(dir));
    }

    @Test
    void backfillReadsTheEmbeddedSingleplayerOwner(@TempDir Path dir) throws Exception {
        level(dir, false, playerTag(true, 0));
        assertTrue(SaveFreePlayProbe.anyPlayerRunCheated(dir));
    }

    @Test
    void backfillOnAnEmptyWorldIsClean(@TempDir Path dir) {
        assertFalse(SaveFreePlayProbe.anyPlayerRunCheated(dir));
    }

    /** Writes {@code data/dungeontrain_world.dat} through the real SavedData save, so key or type drift shows. */
    private static void world(Path dir, Consumer<DungeonTrainWorldData> mark) throws Exception {
        DungeonTrainWorldData data = WorldDataFixtures.fresh();
        mark.accept(data);
        CompoundTag root = new CompoundTag();
        root.put(SavedDataFile.TAG_SAVED_DATA, data.save(new CompoundTag(), null));
        Path d = dir.resolve(SavedDataFile.DATA_DIR);
        Files.createDirectories(d);
        NbtIo.writeCompressed(root, d.resolve(DungeonTrainWorldData.NAME + ".dat"));
    }

    private static void assertWorldFlagIsFreePlay(Path dir, Consumer<DungeonTrainWorldData> mark) throws Exception {
        level(dir, false);
        player(dir, false, 0);
        world(dir, mark);
        assertTrue(SaveFreePlayProbe.wasFreePlay(dir, PLAYER));
    }

    @Test
    void portalTuningFlagIsFreePlay(@TempDir Path dir) throws Exception {
        assertWorldFlagIsFreePlay(dir, DungeonTrainWorldData::markPortalRateTuned);
    }

    @Test
    void keepInventoryFlagIsFreePlay(@TempDir Path dir) throws Exception {
        assertWorldFlagIsFreePlay(dir, DungeonTrainWorldData::markKeepInventoryUsed);
    }

    @Test
    void customContentPlayedFlagIsFreePlay(@TempDir Path dir) throws Exception {
        assertWorldFlagIsFreePlay(dir, DungeonTrainWorldData::markCustomContentPlayed);
    }

    @Test
    void serverCommandFlagIsFreePlay(@TempDir Path dir) throws Exception {
        assertWorldFlagIsFreePlay(dir, w -> w.markServerCommandFreePlay("/give"));
    }

    @Test
    void worldSettingFlagIsFreePlay(@TempDir Path dir) throws Exception {
        assertWorldFlagIsFreePlay(dir, w -> w.markWorldSettingFreePlay("fallDamage"));
    }

    @Test
    void playerFreePlayFlagIsFreePlay(@TempDir Path dir) throws Exception {
        assertWorldFlagIsFreePlay(dir, w -> w.markPlayerFreePlay("someone", ""));
    }

    @Test
    void aCleanWorldFileIsNotFreePlay(@TempDir Path dir) throws Exception {
        level(dir, false);
        player(dir, false, 0);
        world(dir, w -> w.markPerksTest());
        assertFalse(SaveFreePlayProbe.wasFreePlay(dir, PLAYER));
    }

    // --- hadFreePlayBadge: the reasons that leave nothing else in the save ---

    private static CompoundTag withEffect(CompoundTag player, String id) {
        net.minecraft.nbt.ListTag effects = new net.minecraft.nbt.ListTag();
        CompoundTag effect = new CompoundTag();
        effect.putString(SaveFreePlayProbe.TAG_EFFECT_ID, id);
        effects.add(effect);
        player.put(SaveFreePlayProbe.TAG_EFFECTS, effects);
        return player;
    }

    @Test
    void theBadgeCountsInEitherCopyAndOnlyForItsOwnCheck(@TempDir Path dir) throws Exception {
        level(dir, false, withEffect(playerTag(false, 0), SaveFreePlayProbe.FREE_PLAY_EFFECT));
        player(dir, false, 0);
        assertTrue(SaveFreePlayProbe.hadFreePlayBadge(dir, PLAYER), "the owner's copy in level.dat");
        assertFalse(SaveFreePlayProbe.wasFreePlay(dir, PLAYER), "that one ignores the badge");

        level(dir, false, playerTag(false, 0));
        NbtIo.writeCompressed(withEffect(playerTag(false, 0), SaveFreePlayProbe.FREE_PLAY_EFFECT),
            dir.resolve(SaveFreePlayProbe.PLAYERDATA_DIR).resolve(PLAYER + ".dat"));
        assertTrue(SaveFreePlayProbe.hadFreePlayBadge(dir, PLAYER), "the player's own file");
    }

    @Test
    void otherEffectsAndNoEffectsAreNoBadge(@TempDir Path dir) throws Exception {
        assertFalse(SaveFreePlayProbe.hadFreePlayBadge(dir, PLAYER));
        level(dir, false, withEffect(playerTag(false, 0), "dungeontrain:test_mode"));
        player(dir, false, 0);
        assertFalse(SaveFreePlayProbe.hadFreePlayBadge(dir, PLAYER));
    }
}
