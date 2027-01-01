package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.LongSupplier;

/**
 * Whether this player has ever watched something to its end; until they have, it can't be skipped.
 * One marker file under the player-data root, kept on the client because the question is about this
 * player's own eyes, not any one world or server; its presence is the whole answer, so a damaged file
 * still reads as seen. Two of them: the death cinematic ({@link DeathMomentScreen}) and the story the
 * perks menu tells as it builds up on death ({@code client.perks.DeathPerksPhase}).
 *
 * <p>Never throws: a failed write is logged and the flag stays set in memory for the session.</p>
 */
public final class SeenOnceMarker implements games.brennan.dungeonperks.client.perks.host.SeenOnce {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final String DEATH_CUTSCENE_FILE = "death-cutscene-seen.json";
    static final String DEATH_PERKS_STORY_FILE = "death-perks-story-seen.json";
    static final String PERKS_WORLD_FILE = "perks-world-seen.json";
    static final String FIRST_PERK_ACTIVATION_FILE = "first-perk-activation.json";
    static final String FIRST_APPLE_EATEN_FILE = "first-apple-eaten.json";
    static final String TRIBUTE_CHEST_HELP_FILE = "tribute-chest-help-read.json";
    static final String DUNGEON_CHEST_HELP_FILE = "dungeon-chest-help-read.json";
    static final String DUNGEON_CHEST_STACK_FILE = "dungeon-chest-stack-of-emeralds.json";
    static final String PERKS_LAUNCH_CARD_FILE = "perks-launch-card-seen.json";
    static final String TRIBUTE_ROOM_FILE = "tribute-room-visited.json";

    private static SeenOnceMarker deathCutscene;
    private static SeenOnceMarker deathPerksStory;
    private static SeenOnceMarker perksWorld;
    private static SeenOnceMarker firstPerkActivation;
    private static SeenOnceMarker firstAppleEaten;
    private static SeenOnceMarker tributeChestHelp;
    private static SeenOnceMarker dungeonChestHelp;
    private static SeenOnceMarker dungeonChestStack;
    private static SeenOnceMarker perksLaunchCard;
    private static SeenOnceMarker tributeRoom;

    /** How long "never seen" is believed before the file is looked for again: hover text asks every frame. */
    static final long RECHECK_NANOS = 1_000_000_000L;

    private final Path file;
    private final LongSupplier nanoClock;
    private boolean seenThisSession;
    /** Whether the file was missing when last looked for, and when that was. */
    private boolean missing;
    private long missingAt;

    SeenOnceMarker(Path file) {
        this(file, System::nanoTime);
    }

    SeenOnceMarker(Path file, LongSupplier nanoClock) {
        this.file = file;
        this.nanoClock = nanoClock;
    }

    /** The death cinematic's marker in {@code <gameDir>/dungeontrain/}. */
    public static SeenOnceMarker deathCutscene() {
        if (deathCutscene == null) deathCutscene = new SeenOnceMarker(PlayerDataPaths.root().resolve(DEATH_CUTSCENE_FILE));
        return deathCutscene;
    }

    /** The perks menu's death story marker in {@code <gameDir>/dungeontrain/}. */
    public static SeenOnceMarker deathPerksStory() {
        if (deathPerksStory == null) deathPerksStory = new SeenOnceMarker(PlayerDataPaths.root().resolve(DEATH_PERKS_STORY_FILE));
        return deathPerksStory;
    }

    /**
     * Whether this player has ever been in a world with perks on: until then the creative tab keeps
     * perk items out of sight ({@code registry.ModCreativeTabs#perkItemsVisible}).
     */
    public static SeenOnceMarker perksWorld() {
        if (perksWorld == null) perksWorld = new SeenOnceMarker(PlayerDataPaths.root().resolve(PERKS_WORLD_FILE));
        return perksWorld;
    }

    /**
     * Whether this player has ever put a point into a perk: until then a cosmic apple's menu stays
     * open until they do ({@code client.perks.PerksScreen#lockedOpen}).
     */
    public static SeenOnceMarker firstPerkActivation() {
        if (firstPerkActivation == null) {
            firstPerkActivation = new SeenOnceMarker(PlayerDataPaths.root().resolve(FIRST_PERK_ACTIVATION_FILE));
        }
        return firstPerkActivation;
    }

    /** Whether this player has ever eaten a cosmic apple: until then its hover text explains it ({@link FirstAppleTooltip}). */
    public static SeenOnceMarker firstAppleEaten() {
        if (firstAppleEaten == null) {
            firstAppleEaten = new SeenOnceMarker(PlayerDataPaths.root().resolve(FIRST_APPLE_EATEN_FILE));
        }
        return firstAppleEaten;
    }

    /** Whether this player has ever read the Tribute Chest's "?" tip: it is green until they have. */
    public static SeenOnceMarker tributeChestHelp() {
        if (tributeChestHelp == null) {
            tributeChestHelp = new SeenOnceMarker(PlayerDataPaths.root().resolve(TRIBUTE_CHEST_HELP_FILE));
        }
        return tributeChestHelp;
    }

    /** Whether this player has ever read the Dungeon Chest's "?" tip: it is green until they have. */
    public static SeenOnceMarker dungeonChestHelp() {
        if (dungeonChestHelp == null) {
            dungeonChestHelp = new SeenOnceMarker(PlayerDataPaths.root().resolve(DUNGEON_CHEST_HELP_FILE));
        }
        return dungeonChestHelp;
    }

    /** Whether this player has ever banked a stack of emeralds: until then the slot's hover text says it has no limit. */
    public static SeenOnceMarker dungeonChestStack() {
        if (dungeonChestStack == null) {
            dungeonChestStack = new SeenOnceMarker(PlayerDataPaths.root().resolve(DUNGEON_CHEST_STACK_FILE));
        }
        return dungeonChestStack;
    }

    /** Whether this player has ever closed the title screen's "Perks are here!" card: it shows once. */
    public static SeenOnceMarker perksLaunchCard() {
        if (perksLaunchCard == null) {
            perksLaunchCard = new SeenOnceMarker(PlayerDataPaths.root().resolve(PERKS_LAUNCH_CARD_FILE));
        }
        return perksLaunchCard;
    }

    /** Whether this player has ever stood in their tribute room: until then skipping it isn't offered ({@code client.respawn.NewWorldRespawnUnlock}). */
    public static SeenOnceMarker tributeRoom() {
        if (tributeRoom == null) tributeRoom = new SeenOnceMarker(PlayerDataPaths.root().resolve(TRIBUTE_ROOM_FILE));
        return tributeRoom;
    }

    /** True until it has once played to its end. */
    @Override
    public boolean isFirstEver() {
        if (seenThisSession) return false;
        long now = nanoClock.getAsLong();
        if (missing && now - missingAt < RECHECK_NANOS) return true;
        try {
            missing = !Files.exists(file);
            missingAt = now;
            return missing;
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't check {}; treating it as seen: {}", file, e.toString());
            return false;
        }
    }

    /** Remember that it has played to its end. */
    @Override
    public void markSeen() {
        seenThisSession = true;
        if (Files.exists(file)) return;
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, "{\"seen\":true}", StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Couldn't save {}; the next one may be unskippable again: {}",
                    file, e.toString());
        }
    }
}
