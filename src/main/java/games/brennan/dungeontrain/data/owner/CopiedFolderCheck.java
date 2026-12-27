package games.brennan.dungeontrain.data.owner;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import games.brennan.dungeontrain.data.owner.OwnerMark.Verdict;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

/**
 * Notices a game folder copied from another player, usually inside a modpack, and takes out what was theirs alone:
 * their "yes" to the internet question and the choices beside it, webhook links, past deaths, and anything still
 * waiting to be sent.
 *
 * <p>Three folders are judged on their own ({@link OwnerMark}), as a pack may bring only some of them. Only a saved
 * answer with the right mark counts, so a folder with no mark is asked again too; the rest of an unmarked folder is
 * left alone when this player has played in it. A mark is written only once its folder is clean, so a failed clear
 * is tried again at the next start.</p>
 *
 * <p>Waiting death reports are also checked one by one, in every folder. {@code compat.StrangerLivesSweep} does the
 * same for the saved deaths once a world has loaded them.</p>
 *
 * <p>Runs before any settings are loaded ({@code client.CopiedFolderReset}). Never on a dedicated server.</p>
 */
public final class CopiedFolderCheck {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String CONFIG_MARK = "dungeontrain-owner.json";
    public static final String MARK = ".owner.json";
    public static final String SET_ASIDE = "set-aside";
    private static final String RELAY_OUTBOX = "relay-outbox.json";
    private static final List<String> OUTBOXES = List.of(RELAY_OUTBOX, "chat-outbox.json", "translation-outbox.json");
    private static final List<String> SPOOLS = List.of("backup-spool", "nap-backup-spool", "nap-wake-spool");

    /**
     * @param askAgain     an answer was there and is gone, so the question shows
     * @param ownVersion   which version of the question this player had answered, when the choices beside it are theirs
     *                     and stayed; else -1
     * @param answerUnsafe the saved answer could not be cleared and must not be trusted this session
     */
    public record Outcome(boolean askAgain, int ownVersion, boolean answerUnsafe) {}

    private final Path config;
    private final Path playermob;
    private final Path data;
    private final ComputerMark computer;
    private final UUID player;
    private final boolean played;

    CopiedFolderCheck(Path gameDir, Path config, ComputerMark computer, UUID player) {
        this.config = config;
        this.playermob = gameDir.resolve("playermob");
        this.data = gameDir.resolve(PlayerDataPaths.ROOT_DIR);
        this.computer = computer;
        this.player = player;
        this.played = new PastLivesFile(playermob).holds(player)
            || Files.isRegularFile(data.resolve(PlayerDataPaths.STATS).resolve(player + ".json"));
    }

    /** A step that may fail on the disk. */
    private interface Clear {
        void run(Verdict verdict) throws IOException;
    }

    public static Outcome run(Path gameDir, Path config, ComputerMark computer, UUID player) {
        return new CopiedFolderCheck(gameDir, config, computer, player).run();
    }

    private Outcome run() {
        Verdict settings = OwnerMark.judge(OwnerMark.read(config.resolve(CONFIG_MARK)), computer.id(), player);
        int[] answered = {CopiedSettings.NO_ANSWER};
        boolean clean = check(config.resolve(CONFIG_MARK), "settings", verdict -> answered[0] = clearSettings(verdict));
        check(playermob.resolve(MARK), "past deaths", verdict -> {
            int gone = new PastLivesFile(playermob).keepOnly(player);
            if (gone > 0) LOGGER.info("[DungeonTrain] Set aside {} past deaths that aren't this player's", gone);
        });
        check(data.resolve(MARK), "waiting posts", this::clearData);
        clearWaitingDeaths();
        boolean own = settings == Verdict.UNMARKED && played;
        return new Outcome(answered[0] != CopiedSettings.NO_ANSWER, own ? answered[0] : CopiedSettings.NO_ANSWER, !clean);
    }

    /** Clears a folder that isn't known to be this player's, then marks it. False when the clearing failed. */
    private boolean check(Path markFile, String what, Clear clear) {
        OwnerMark mark = OwnerMark.read(markFile);
        Verdict verdict = OwnerMark.judge(mark, computer.id(), player);
        try {
            if (verdict != Verdict.OWN) {
                clear.run(verdict);
                if (verdict == Verdict.FOREIGN) {
                    LOGGER.info("[DungeonTrain] This game folder is a copy of another player's; cleared their {}", what);
                }
            } else if (markFile.startsWith(config)) {
                computer.rememberWebhooks(new CopiedSettings(config).webhooks());
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Could not clear another player's {} from this game folder; trying again next start", what, e);
            return verdict == Verdict.OWN;
        }
        OwnerMark next = verdict == Verdict.OWN ? mark.with(computer.id(), player) : OwnerMark.of(computer.id(), player);
        if (next.equals(mark)) return true;
        try {
            next.write(markFile);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Could not mark {} as this player's", markFile.getFileName(), e);
        }
        return true;
    }

    private int clearSettings(Verdict verdict) throws IOException {
        if (!Files.isDirectory(config)) return CopiedSettings.NO_ANSWER;
        CopiedSettings settings = new CopiedSettings(config);
        int answered = settings.clearAnswer();
        if (verdict == Verdict.FOREIGN || !played) {
            settings.clearChoices();
            settings.clearWebhooks(computer);
            settings.clearWaiting(player);
        }
        computer.rememberWebhooks(settings.webhooks());
        return answered;
    }

    /** A folder marked as this player's may still have been given another's files since, so each report is checked. */
    private void clearWaitingDeaths() {
        OwnerMark mark = OwnerMark.read(playermob.resolve(MARK));
        if (mark == null || mark.guests() == null) return;
        try {
            int gone = WaitingDeaths.keepKnownReports(data.resolve(PlayerDataPaths.OUTBOX).resolve(RELAY_OUTBOX),
                data.resolve(SET_ASIDE), mark::hasPlayed)
                + WaitingDeaths.keepKnownEchoes(config.resolve(CopiedSettings.DEATHS_SENT),
                config.resolve(CopiedSettings.SET_ASIDE), mark::hasPlayed);
            if (gone > 0) LOGGER.info("[DungeonTrain] Set aside {} waiting death reports by players who never played here", gone);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Could not check the waiting death reports; trying again next start", e);
        }
    }

    private void clearData(Verdict verdict) throws IOException {
        if (verdict == Verdict.UNMARKED && played) return;
        Path aside = data.resolve(SET_ASIDE);
        for (String name : OUTBOXES) OwnerFiles.setAside(data.resolve(PlayerDataPaths.OUTBOX).resolve(name), aside);
        for (String name : SPOOLS) OwnerFiles.setAside(data.resolve(name), aside);
        Files.deleteIfExists(data.resolve(PlayerDataPaths.REPORT_KEY));
    }
}
