package games.brennan.dungeontrain.advancement;

import games.brennan.dungeontrain.trainperks.PerksLaunch;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.advancement.requirement.AdvancementRequirementOverrides;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerAdvancementManager;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.Set;
import java.util.UUID;

/**
 * The "Everything Burrito" capstone — a code-driven advancement granted once a
 * player has earned every <em>other</em> Dungeon-Train gameplay advancement
 * (the {@code dungeontrain:dungeon_train/*} tree), excluding the editor tree
 * and the capstone itself.
 *
 * <p>The advancement JSON
 * ({@code data/dungeontrain/advancement/dungeon_train/completionist.json})
 * carries a single {@code minecraft:impossible} criterion, so it never fires on
 * its own: {@link #checkAndGrant(ServerPlayer)} awards it directly, exactly as
 * the cross-world replay in {@code AchievementEvents} re-grants advancements
 * from {@link GlobalAchievementStore}. Direct award (rather than a custom
 * trigger) keeps the login backfill working regardless of game mode and adds no
 * registry surface. The direct award still passes through the same
 * cross-world persistence gate as every other advancement —
 * {@link games.brennan.dungeontrain.cheat.RunIntegrity#persistsAdvancement} in
 * {@code AchievementEvents} — so a Free-Play ("cheated") run cannot bank the
 * capstone even though it was granted directly rather than via a criterion
 * trigger.</p>
 *
 * <p><b>Dynamic by construction.</b> The required set is computed at call time
 * from {@link ServerAdvancementManager#getAllAdvancements()}, filtered to the
 * {@code dungeontrain} namespace, excluding the {@code editor/} path, this
 * advancement itself, {@link StartAgainAdvancement} (which sits <em>after</em>
 * the capstone — requiring it would make the capstone unreachable), and
 * display-less (recipe-style) advancements, and the reverse journey
 * and The Secrete Menu ({@link BandAdvancements#isBackwards}: the hidden
 * backwards-travelling advancements behind spawn, never required). A new
 * {@code dungeon_train/*} advancement added in a future update is therefore
 * required automatically, with no change to this class — and one the relay has
 * {@link games.brennan.dungeontrain.advancement.requirement.AdvancementFlag#DISABLED disabled}
 * is absent from the registry, so it drops out the same way. The operator can
 * also keep an advancement in the game but out of the capstone: the relay's
 * {@code notRequired} flag ({@link AdvancementRequirementOverrides#notRequired()}),
 * read live on every check. The {@code editor/}
 * partition is the same one
 * {@link games.brennan.dungeontrain.cheat.RunIntegrity#isEditorAdvancement}
 * uses to tell DT gameplay advancements (gated by run integrity) from editor
 * ones (which always persist).</p>
 *
 * <p><b>The Dungeon Train tab only.</b> By default only advancements drawn in the Dungeon Train tab
 * count (read from the live tree, so a move in the advancement editor is followed). The other tabs
 * are covered by their tab-complete advancements in that tab — Dungeon Train Explored, All Others,
 * Challenge Complete ({@link TabCompleteAdvancements}) — rather than one by one. The editor's per-advancement
 * {@code burrito} override still wins either way.</p>
 *
 * <p><b>The apple chain waits for perks.</b> The hidden Cosmic Apple advancements
 * ({@link #PERKS_LAUNCH_PATHS}) count only once perks are live for everyone ({@link PerksLaunch#live});
 * a perks test world does not count as live.</p>
 */
public final class CompletionistAdvancement {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Stable id of the capstone; referenced by the wiring in {@code AchievementEvents}. */
    public static final ResourceLocation ID =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "dungeon_train/completionist");

    /** The Dungeon Train tab's root: by default only advancements under it count. */
    public static final ResourceLocation DUNGEON_TRAIN_ROOT =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "dungeon_train/root");

    /** Advancements that count only once perks are live for everyone ({@link PerksLaunch#live}): the apple chain. */
    public static final Set<String> PERKS_LAUNCH_PATHS = Set.of(
        "dungeon_train/cosmic_apple", "dungeon_train/celestial_bite", "dungeon_train/violet_core");

    private CompletionistAdvancement() {}

    /** Does advancement {@code path} wait for the perks launch before it counts? */
    public static boolean isPerksLaunchGated(String path) {
        return PERKS_LAUNCH_PATHS.contains(path);
    }

    /**
     * Does {@code holder} count towards the capstone? The one definition of the required set, shared
     * with {@link StartAgainAdvancement}'s wipe, which clears these and the rest of the tabs they stand for.
     *
     * @param notRequired the relay's live {@code notRequired} set ({@link AdvancementRequirementOverrides#notRequired()})
     */
    public static boolean isRequired(ServerAdvancementManager mgr, AdvancementHolder holder, Set<ResourceLocation> notRequired) {
        return isRequiredId(holder.id(), notRequired, inDungeonTrainTab(mgr.tree().get(holder.id())))
            && holder.value().display().isPresent();                      // skip recipe/display-less
    }

    /** Is {@code node} drawn in the Dungeon Train tab? Shared with the client's "what you still need" halo. */
    public static boolean inDungeonTrainTab(AdvancementNode node) {
        return node != null && DUNGEON_TRAIN_ROOT.equals(node.root().holder().id());
    }

    /**
     * The id half of {@link #isRequired} — everything but the display check, with the advancement's tab
     * passed in. Public for the client's "what you still need" halo ({@code client/CapstoneNeeds}).
     */
    public static boolean isRequiredId(ResourceLocation rl, Set<ResourceLocation> notRequired, boolean inDungeonTrainTab) {
        return isRequiredId(rl, notRequired, inDungeonTrainTab, PerksLaunch.live());
    }

    /** {@link #isRequiredId(ResourceLocation, Set, boolean)} with the perks launch passed in, for tests. */
    static boolean isRequiredId(ResourceLocation rl, Set<ResourceLocation> notRequired, boolean inDungeonTrainTab,
                                boolean perksLaunched) {
        if (!DungeonTrain.MOD_ID.equals(rl.getNamespace())) return false; // other mods / vanilla
        if (rl.getPath().startsWith("editor/")) return false;             // editor tree excluded
        if (rl.equals(ID)) return false;                                  // never require itself
        if (rl.equals(StartAgainAdvancement.ID)) return false;            // downstream of the capstone, not a prerequisite
        if (TabGateways.isLinked(rl)) return false;                        // a tab copy / unlocked tab head follows its source, which already counts
        Boolean override = TabGateways.layout().burrito().get(rl.toString()); // set per advancement in the advancement editor
        if (override != null) return override && !notRequired.contains(rl);
        if (!inDungeonTrainTab) return false;                             // the other tabs count through their tab-complete advancements
        if (BandAdvancements.isBackwards(rl.getPath())) return false;     // The Secrete Menu: optional, never required
        if (EnchiridionAdvancements.isEnchiridion(rl.getPath())) return false; // The Enchiridion: books + photos, a collection of its own
        if (!perksLaunched && isPerksLaunchGated(rl.getPath())) return false; // the apple chain: counts once perks launch
        return !notRequired.contains(rl);                                 // the operator dropped it from the capstone (relay)
    }

    /**
     * Is a grant derived from the player's whole profile — the capstone, or a tab-complete
     * advancement — standing on progress this install saw earned? False when any Dungeon Train
     * gameplay id in the current profile was taken on trust ({@link GlobalAchievementStore#unverified}:
     * absorbed from a world's own advancement file, or read from a profile with no seal), or when
     * the clock or stats the burrito's time would come from could not be vouched for. The grant
     * itself still happens; only the records (Discord milestone, first-ever claim, burrito time)
     * stand down, since every one of those files is as editable as the profile.
     */
    public static boolean isVerifiedEarn(ServerPlayer player) {
        UUID uuid = player.getUUID();
        int onTrust = heldOnTrust(player);
        if (onTrust > 0) {
            LOGGER.warn("[DungeonTrain] {}'s profile holds {} Dungeon Train advancement(s) on trust; this grant "
                + "makes no record.", player.getName().getString(), onTrust);
            return false;
        }
        if (BurritoClock.isUnverified(uuid) || GlobalPlayerStats.isUnverified(uuid)) {
            LOGGER.info("[DungeonTrain] {}'s clock or stats could not be vouched for; this grant makes no record.",
                player.getName().getString());
            return false;
        }
        return true;
    }

    /** How many Dungeon Train gameplay ids the player's current profile holds on trust. */
    public static int heldOnTrust(ServerPlayer player) {
        return AdvancementVouch.gameplayIds(GlobalAchievementStore.unverified(
            player.getUUID(), AdvancementProfiles.currentKey(player))).size();
    }

    /** Is {@code id} a grant derived from the rest of the profile, which {@link #isVerifiedEarn} must judge? */
    public static boolean isDerivedGrant(ResourceLocation id) {
        return id.equals(ID) || id.equals(TenBurritosAdvancement.ID) || TabCompleteAdvancements.isTabComplete(id);
    }

    /**
     * Grant the capstone to {@code player} iff every other non-editor
     * {@code dungeontrain} advancement (bar {@link StartAgainAdvancement}) is
     * already done for them. Cheap and
     * idempotent: returns early when the server/advancement is unavailable or
     * the capstone is already earned, scans the live advancement registry for
     * any still-incomplete prerequisite, and only when none remain awards the
     * capstone via its own criteria keys (the single {@code impossible}
     * criterion).
     */
    public static void checkAndGrant(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        ServerAdvancementManager mgr = server.getAdvancements();
        AdvancementHolder self = mgr.get(ID);
        if (self == null) return; // capstone data not loaded (e.g. datapack stripped)
        if (player.getAdvancements().getOrStartProgress(self).isDone()) return; // already earned

        Set<ResourceLocation> notRequired = AdvancementRequirementOverrides.notRequired();
        for (AdvancementHolder holder : mgr.getAllAdvancements()) {
            if (!isRequired(mgr, holder, notRequired)) continue;
            if (!player.getAdvancements().getOrStartProgress(holder).isDone()) return; // not complete yet
        }

        // Every required advancement is done — grant the capstone. Award each
        // criterion key (just "everything"), mirroring the sidecar replay loop.
        boolean granted = false;
        for (String key : self.value().criteria().keySet()) {
            if (player.getAdvancements().award(self, key)) granted = true;
        }
        if (granted) {
            LOGGER.info("[DungeonTrain] Granted completionist advancement (Everything Burrito) to {}",
                player.getName().getString());
            // The earn event above has already banked it (clean run). If it did, the player is now
            // eligible for /advancement revoke @s everything — send them the command.
            StartAgainAdvancement.refreshCommandTree(player);
        }
    }
}
