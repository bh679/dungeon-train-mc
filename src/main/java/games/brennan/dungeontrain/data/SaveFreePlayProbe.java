package games.brennan.dungeontrain.data;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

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
    /** Vanilla {@code GameType} ids that taint a run: creative and spectator. */
    static final int GAME_TYPE_CREATIVE = 1;
    static final int GAME_TYPE_SPECTATOR = 3;

    private SaveFreePlayProbe() {}

    /** True when the save shows any Free Play signal for {@code player}. */
    public static boolean wasFreePlay(Path levelDir, UUID player) {
        return worldAllowsCommands(levelDir) || worldFlaggedFreePlay(levelDir) || playerTainted(levelDir, player);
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
        CompoundTag fromFile = read(levelDir.resolve(PLAYERDATA_DIR).resolve(player + ".dat"));
        if (fromFile != null && tainted(fromFile)) return true;
        CompoundTag level = read(levelDir.resolve(LEVEL_DAT));
        if (level == null || !level.contains(TAG_DATA, CompoundTag.TAG_COMPOUND)) return false;
        CompoundTag data = level.getCompound(TAG_DATA);
        return data.contains(TAG_PLAYER, CompoundTag.TAG_COMPOUND) && tainted(data.getCompound(TAG_PLAYER));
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
