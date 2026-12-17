package games.brennan.dungeontrain.data;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Was this save already a Free Play run when it was last written? Answered from the save files
 * alone, so it can be asked at the title screen before anything is loaded.
 *
 * <p>Four signals, any one of which is enough, each the on-disk shadow of a live taint source:</p>
 * <ul>
 *   <li>{@code Data.allowCommands} in {@code level.dat} — a world created with "Allow Cheats". The
 *       owner is permission level 4 there, which {@code OperatorIntegrity} turns into Free Play on
 *       the first sweep after login.</li>
 *   <li>the world's permanent Free Play flags in {@code data/dungeontrain_world.dat}
 *       ({@link DungeonTrainWorldData#isFreePlayFlagged}: portal tuning, keepInventory, a server-side
 *       command, an easier world setting, a player's Free Play reaching the world). They live in the
 *       world, not on the player, so a run woken in a new world would lose them without this.</li>
 *   <li>the player's {@code dungeontrain:run_cheated} attachment — {@code RunIntegrity}'s sticky
 *       per-run taint, whatever caused it.</li>
 *   <li>the player's {@code playerGameType} being creative or spectator — the mode switch that
 *       taints a run, in case the attachment didn't get written before the crash.</li>
 * </ul>
 *
 * <p>The player checks read <b>both</b> copies of the player's data: {@code playerdata/<uuid>.dat}
 * and the {@code Data.Player} compound embedded in {@code level.dat}. In singleplayer the embedded
 * one is what Minecraft actually loads the owner from; they are written together and normally agree,
 * but either being tainted is enough.</p>
 *
 * <p>Used by the crash nap ({@code CrashNapBuilder}, which picks the Free Play slot from it) and the
 * crash-recovery offer (a Free Play run has nothing to salvage that a fresh Free Play world wouldn't
 * give back, so the offer is skipped). Read-only. A missing file shows no signal (old saves, or a world
 * that crashed before writing it). An unreadable file shows none here either: the Salvage offer
 * reopens the same world, which judges itself, and the crash nap refuses on an unreadable world file
 * itself rather than wake it somewhere new as a clean run.</p>
 */
public final class SaveFreePlayProbe {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String LEVEL_DAT = ExperimentalWarningSeal.LEVEL_DAT;
    static final String PLAYERDATA_DIR = "playerdata";
    static final String TAG_DATA = ExperimentalWarningSeal.TAG_DATA;
    static final String TAG_ALLOW_COMMANDS = "allowCommands";
    static final String TAG_PLAYER = "Player";
    static final String TAG_ATTACHMENTS = "neoforge:attachments";
    static final String TAG_RUN_CHEATED = "dungeontrain:run_cheated";
    static final String TAG_GAME_TYPE = "playerGameType";
    static final String TAG_EFFECTS = "active_effects";
    static final String TAG_EFFECT_ID = "id";
    /** The Free Play badge ({@code ModMobEffects.FREE_PLAY}), as vanilla saves it on the player. */
    static final String FREE_PLAY_EFFECT = "dungeontrain:free_play";
    /** Vanilla {@code GameType} ids that taint a run: creative and spectator. */
    static final int GAME_TYPE_CREATIVE = 1;
    static final int GAME_TYPE_SPECTATOR = 3;

    private SaveFreePlayProbe() {}

    /** True when the save shows any Free Play signal for {@code player}. */
    public static boolean wasFreePlay(Path levelDir, UUID player) {
        return worldAllowsCommands(levelDir) || worldFlaggedFreePlay(levelDir) || playerTainted(levelDir, player);
    }

    /**
     * Was {@code player} wearing the Free Play badge when the save was last written? The badge is on
     * for <em>every</em> reason a run is Free Play ({@code RunIntegrity#applyFreePlayEffect}), so this
     * also catches the ones that live only in the running game and leave nothing else in the save:
     * custom editor content, a changed config, an unapproved mod. Reads both copies of the player.
     *
     * <p>Kept out of {@link #wasFreePlay}: the Salvage card reopens the same world, where those causes
     * are judged again. Only a run moving to a new world ({@code CrashNapBuilder}) needs this.</p>
     */
    public static boolean hadFreePlayBadge(Path levelDir, UUID player) {
        return eitherPlayerCopy(levelDir, player, SaveFreePlayProbe::wearsFreePlayBadge);
    }

    /** The world's own permanent Free Play flags, from {@code data/dungeontrain_world.dat}. */
    static boolean worldFlaggedFreePlay(Path levelDir) {
        return DungeonTrainWorldData.isFreePlayFlagged(SavedDataFile.read(levelDir, DungeonTrainWorldData.NAME).data());
    }

    static boolean worldAllowsCommands(Path levelDir) {
        CompoundTag root = read(levelDir.resolve(LEVEL_DAT));
        if (root == null || !root.contains(TAG_DATA, CompoundTag.TAG_COMPOUND)) return false;
        return root.getCompound(TAG_DATA).getBoolean(TAG_ALLOW_COMMANDS);
    }

    static boolean playerTainted(Path levelDir, UUID player) {
        return eitherPlayerCopy(levelDir, player, SaveFreePlayProbe::tainted);
    }

    /** Does {@code test} hold for the player's own file, or for the owner's copy inside {@code level.dat}? */
    private static boolean eitherPlayerCopy(Path levelDir, UUID player, Predicate<CompoundTag> test) {
        CompoundTag fromFile = read(levelDir.resolve(PLAYERDATA_DIR).resolve(player + ".dat"));
        if (fromFile != null && test.test(fromFile)) return true;
        CompoundTag level = read(levelDir.resolve(LEVEL_DAT));
        if (level == null || !level.contains(TAG_DATA, CompoundTag.TAG_COMPOUND)) return false;
        CompoundTag data = level.getCompound(TAG_DATA);
        return data.contains(TAG_PLAYER, CompoundTag.TAG_COMPOUND) && test.test(data.getCompound(TAG_PLAYER));
    }

    /**
     * Has <em>any</em> player saved in this world been permanently Free Play (the
     * {@code dungeontrain:run_cheated} attachment)? Reads every {@code playerdata/*.dat} plus the
     * singleplayer owner embedded in {@code level.dat}.
     *
     * <p>Used once per world by {@code PlayerFreePlayIntegrity} to backfill the world-wide Free Play
     * flag on saves made before one player's Free Play reached everyone. Deliberately the attachment
     * only, not the game mode: a creative player on a live server is stamped at login anyway, and a
     * crash-time guess has no place in a permanent world flag.</p>
     */
    public static boolean anyPlayerRunCheated(Path levelDir) {
        CompoundTag level = read(levelDir.resolve(LEVEL_DAT));
        if (level != null && level.contains(TAG_DATA, CompoundTag.TAG_COMPOUND)) {
            CompoundTag data = level.getCompound(TAG_DATA);
            if (data.contains(TAG_PLAYER, CompoundTag.TAG_COMPOUND) && runCheated(data.getCompound(TAG_PLAYER))) {
                return true;
            }
        }
        Path dir = levelDir.resolve(PLAYERDATA_DIR);
        if (!Files.isDirectory(dir)) return false;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.dat")) {
            for (Path file : files) {
                CompoundTag player = read(file);
                if (player != null && runCheated(player)) return true;
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Free Play backfill: couldn't list {}: {}", dir, e.toString());
        }
        return false;
    }

    /** One copy of a player's NBT: only the cheated attachment. */
    static boolean runCheated(CompoundTag playerTag) {
        return playerTag.contains(TAG_ATTACHMENTS, CompoundTag.TAG_COMPOUND)
            && playerTag.getCompound(TAG_ATTACHMENTS).getBoolean(TAG_RUN_CHEATED);
    }

    /** One copy of a player's NBT: the Free Play badge among its saved effects. */
    static boolean wearsFreePlayBadge(CompoundTag playerTag) {
        ListTag effects = playerTag.getList(TAG_EFFECTS, CompoundTag.TAG_COMPOUND);
        for (int i = 0; i < effects.size(); i++) {
            if (FREE_PLAY_EFFECT.equals(effects.getCompound(i).getString(TAG_EFFECT_ID))) return true;
        }
        return false;
    }

    /** One copy of a player's NBT: cheated attachment set, or a creative/spectator game mode. */
    static boolean tainted(CompoundTag playerTag) {
        if (runCheated(playerTag)) return true;
        int mode = playerTag.getInt(TAG_GAME_TYPE);
        return mode == GAME_TYPE_CREATIVE || mode == GAME_TYPE_SPECTATOR;
    }

    private static CompoundTag read(Path file) {
        if (!Files.isRegularFile(file)) return null;
        try {
            return NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Crash recovery: couldn't read {}: {}", file, e.toString());
            return null;
        }
    }
}
