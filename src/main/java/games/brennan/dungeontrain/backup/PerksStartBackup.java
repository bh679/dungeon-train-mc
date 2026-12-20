package games.brennan.dungeontrain.backup;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.PerkProfiles;
import games.brennan.dungeontrain.advancement.ProgressBackup;
import games.brennan.dungeontrain.client.VersionInfo;
import games.brennan.dungeontrain.player.EnderChestFile;
import net.minecraft.nbt.CompoundTag;
import org.slf4j.Logger;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The copy of a player's Ender Chests, advancements and perk unlocks the relay gets before a live run with
 * early perks ({@code trainperks.EarlyPerks}) may load, in case a bug in that run loses them. An ordinary player
 * backup with the trigger {@value #TRIGGER}; the relay never prunes a player's first one.
 *
 * <p>Taken at the title screen, where no world is open: everything comes from the files. All of it or nothing:
 * a copy that had to leave something out is never sent as if it were whole. Only the Dungeon and Tribute Chests
 * may be missing: the copy then says so itself ({@link ChestsSnapshot}), and the run isn't held up for them.</p>
 */
public final class PerksStartBackup {

    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String TRIGGER = "perks_start";

    /** How it went. Only {@link #SAVED} means the relay has it. */
    public enum Result {
        SAVED,
        /** Not sent, but on disk: it goes up when a world next starts. */
        WAITING,
        /** The relay won't take it, or it couldn't be written to disk. */
        REFUSED,
        /** Something is there and doesn't read, or the whole copy is too large to send. */
        UNREADABLE
    }

    /** Where the copy comes from; the files in the game, made up in tests. */
    record Sources(Function<UUID, CompoundTag> chests,
                   Function<UUID, Map<String, PlayerProgressSnapshot.Advancements>> advancements,
                   Function<UUID, Map<String, Map<String, Integer>>> perks,
                   Function<UUID, ChestsSnapshot> keptChests) {
        static final Sources FILES = new Sources(EnderChestFile::read, ProgressBackup::readWhole, PerkProfiles::backupUnlocks,
            ChestsSnapshot::fromFiles);
    }

    private final PlayerBackupSpool spool;
    private final Sources sources;

    PerksStartBackup(PlayerBackupSpool spool, Sources sources) {
        this.spool = spool;
        this.sources = sources;
    }

    public static PerksStartBackup get() {
        return new PerksStartBackup(PlayerBackupSpool.perksStarts(), Sources.FILES);
    }

    /**
     * Take the copy and send it. The caller has checked internet consent.
     *
     * @param start    names this start of a run: trying again replaces its waiting copy, never another start's
     * @param liveSlot the Ender Chest slot the new run will use
     * @param onResult told once, on any thread
     */
    public void send(UUID start, UUID player, String name, String difficulty, String liveSlot, Consumer<Result> onResult) {
        AtomicBoolean whole = new AtomicBoolean();
        spool.submit(start, () -> {
            String body = build(player, name, difficulty, liveSlot);
            whole.set(body != null);
            return PlayerBackupCheck.seal(player, body);
        }, taken -> onResult.accept(taken ? Result.SAVED
            : !whole.get() ? Result.UNREADABLE
            : spool.isWaiting(start) ? Result.WAITING : Result.REFUSED));
    }

    /** The upload, or null when it can't be whole. */
    String build(UUID player, String name, String difficulty, String liveSlot) {
        CompoundTag chests = sources.chests().apply(player);
        Map<String, PlayerProgressSnapshot.Advancements> advancements = sources.advancements().apply(player);
        if (chests == null || advancements == null) {
            LOGGER.warn("[DungeonTrain] Perks start backup for {}: the {} didn't read", player,
                chests == null ? "Ender Chest" : "advancements");
            return null;
        }
        Map<String, Map<String, Integer>> perks = sources.perks().apply(player);
        PlayerBackupSnapshot.Meta meta = new PlayerBackupSnapshot.Meta(TRIGGER, null, difficulty, false, false,
            VersionInfo.VERSION, liveSlot);
        String body = PlayerBackupSnapshot.finish(PlayerBackupSnapshot.withoutWorld(player, name, meta, perks,
            sources.keptChests().apply(player)), chests, advancements);
        if (body == null) return null;
        JsonObject sent = JsonParser.parseString(body).getAsJsonObject();
        // An item too long for the list is still in the raw data, so that has to be there.
        boolean whole = sent.has("blob") && (sent.has("progress") || new PlayerProgressSnapshot(advancements, perks).isEmpty());
        if (!whole) LOGGER.warn("[DungeonTrain] Perks start backup for {}: too large to send whole", player);
        return whole ? body : null;
    }
}
