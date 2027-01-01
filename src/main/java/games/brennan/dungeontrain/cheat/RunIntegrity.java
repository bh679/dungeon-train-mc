package games.brennan.dungeontrain.cheat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.discord.FreePlayReport;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.FreePlayCausePacket;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import games.brennan.dungeontrain.registry.ModMobEffects;
import net.minecraft.ChatFormatting;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * "Run integrity" — the cheat-taint state of a player's current world/run.
 *
 * <p>A run is "cheated" the moment the player switches to
 * creative/spectator/cinematographer, or uses a non-allowlisted command (see
 * {@link games.brennan.dungeontrain.event.CheatDetectionEvents} and
 * {@link CommandAllowlist}). The taint is a sticky per-world attachment
 * ({@link ModDataAttachments#RUN_CHEATED}): once set it survives relog and
 * respawn; a brand-new world / run starts clean.</p>
 *
 * <p>The taint also arrives session-wide, without touching the player, from
 * {@link AisDataIntegrity} (modified AIS config), {@link CheatModIntegrity}
 * (known cheat mods) and {@link EditorContentIntegrity} (custom Train Editor
 * content). Those clear themselves when the cause goes away. Two more arrive
 * world-wide and do <em>not</em> clear: {@link PortalTuningIntegrity} (a retuned
 * portal rate) and {@link KeepInventoryIntegrity} ({@code keepInventory} on).</p>
 *
 * <p>The first permanent taint on any player also marks the <b>world</b>
 * ({@link PlayerFreePlayIntegrity}): one player in Free Play puts everyone on the world in Free Play,
 * for good, since items move between players. The exception is a guest without cheats, whose own
 * action costs only them ({@link #markOwnAction}, {@link ActionReach}).</p>
 *
 * <p>{@link ProfileIntegrity} is per player and comes from the disk: one of the player's own
 * cross-world progress files was changed outside the game. It holds until that file is reset.</p>
 *
 * <p>{@link OperatorIntegrity} (someone online has cheats) is session-wide too,
 * but it is the one source that also stamps the player: each operator's own run
 * is marked permanently, so {@code /op} → cheat → {@code /deop} can't launder
 * it. Everyone else goes clean again once no operator is online.</p>
 *
 * <p>While cheated, advancements still earn live (the advancement screen works
 * in any mode), but they are <b>not</b> written to the cross-world
 * {@code GlobalAchievementStore} profile, and the global lifetime stats in
 * {@code GlobalPlayerStats} / {@code GlobalNarrativeProgress} stop accruing.
 * Editor-authoring advancements ({@code editor/*}) are mode-agnostic and keep
 * persisting — authoring legitimately happens in creative.</p>
 */
public final class RunIntegrity {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * How many changed settings / detected mods a cause's detail line names before it stops
     * listing and starts counting. A heavily-retuned config can deviate on dozens of keys, and a
     * tooltip is not the place to read all of them — the chat notice on join still lists the lot.
     */
    private static final int MAX_DETAIL_ITEMS = 3;

    private static final String CAUSE_PREFIX = "chat.dungeontrain.free_play.cause.";
    /** A server set to Free Play, while it is. */
    private static final String SERVER_MODE = "server_mode";
    /** The same, as recorded on a run that began while it was. */
    private static final String SERVER_MODE_RUN = "server_mode_run";

    private RunIntegrity() {}

    /** The cause told to everyone joining a server set to Free Play. */
    public static Component serverModeCause() {
        return Component.translatable(CAUSE_PREFIX + SERVER_MODE);
    }

    /** The cause kept on a run that was lived on such a server, for after it is set to Live. */
    static Component serverModeRunCause() {
        return Component.translatable(CAUSE_PREFIX + SERVER_MODE_RUN);
    }

    /**
     * One active reason this run is Free Play: the soft cause phrase the player was (or would have
     * been) told in chat, plus the specifics behind it where DT tracks any — which settings were
     * changed, which cheat mods were found.
     *
     * @param cause  a localized phrase naming what started Free Play
     * @param detail the specifics, already capped and formatted, or {@code null} when the cause has
     *               nothing further to say (a game-mode switch explains itself)
     */
    public record FreePlayCause(Component cause, @Nullable Component detail) {}

    /**
     * Is this player's current run Free Play? True when the run is permanently
     * cheated ({@link #isPermanentlyCheated}), OR when the whole server session
     * is Free Play because AIS data was changed
     * ({@link AisDataIntegrity#isSessionFreePlay}), DT's own balance config was
     * changed ({@link DtConfigIntegrity#isSessionFreePlay}), a known cheat mod is
     * installed ({@link CheatModIntegrity#isSessionFreePlay}), an unapproved mod
     * is installed ({@link UnapprovedModIntegrity#isSessionFreePlay}), custom Train
     * Editor content is active ({@link EditorContentIntegrity#isSessionFreePlay}),
     * or someone online has cheats ({@link OperatorIntegrity#isSessionFreePlay}),
     * OR the world's portal rate has been retuned
     * ({@link PortalTuningIntegrity#isWorldFreePlay}) or the world has run with
     * {@code keepInventory} on ({@link KeepInventoryIntegrity#isWorldFreePlay}), or any
     * player on this world has gone Free Play ({@link PlayerFreePlayIntegrity#isWorldFreePlay}) —
     * those last three per-world and permanent rather than per-session and derived,
     * see those classes.
     * Every persistence gate keys off this, so the session taints inherit all
     * Free Play behaviour.
     */
    public static boolean isCheated(ServerPlayer player) {
        return LiveServer.isFreePlayMode()
            || UncleanWorld.isWorldFreePlay()
            || AisDataIntegrity.isSessionFreePlay()
            || DtConfigIntegrity.isSessionFreePlay()
            || CheatModIntegrity.isSessionFreePlay()
            || UnapprovedModIntegrity.isSessionFreePlay()
            || EditorContentIntegrity.isSessionFreePlay()
            || EditorContentIntegrity.isWorldFreePlay()
            || OperatorIntegrity.isSessionFreePlay()
            || PortalTuningIntegrity.isWorldFreePlay()
            || KeepInventoryIntegrity.isWorldFreePlay()
            || ServerCommandIntegrity.isWorldFreePlay()
            || WorldSettingsIntegrity.isWorldFreePlay()
            || PlayerFreePlayIntegrity.isWorldFreePlay()
            || ProfileIntegrity.isPlayerFreePlay(player)
            || OperatorIntegrity.isOperatorFreePlay(player)
            || ClientModIntegrity.isPlayerFreePlay(player)
            || isPermanentlyCheated(player);
    }

    /**
     * Is this run kept off the live record? True in Free Play ({@link #isCheated}), in Test mode
     * (a perks test world, {@link games.brennan.dungeonperks.perks.PerksGate#isTestWorld}) and in a
     * Server Test world ({@link ServerTest}).
     *
     * <p>Test mode is live play plus perks: none of Free Play's behaviour (commands, prompts, the
     * Free Play badge or chest), but like Free Play nothing it does may reach the live record. So
     * every gate that keeps a run's results away from the relay, Discord, leaderboards, shared pools
     * or the player's lifetime stats asks this; every gate that is Free Play behaviour asks
     * {@link #isCheated}. The two combine: cheating inside a test world is both.</p>
     */
    public static boolean isOffRecord(ServerPlayer player) {
        return isOffRecordWorld() || isCheated(player);
    }

    /** The world-only half of {@link #isOffRecord}, for callers with no player (relay queue, config gates). */
    public static boolean isOffRecordWorld() {
        return OffRecordWorld.isApart();
    }

    /**
     * Has this player's current world/run been permanently cheated (the sticky
     * {@code RUN_CHEATED} attachment)? Unlike {@link #isCheated} this ignores the
     * session-only AIS taint — use it where the <em>permanent</em> state matters,
     * e.g. deciding whether a tainting action still needs recording.
     */
    public static boolean isPermanentlyCheated(ServerPlayer player) {
        return Boolean.TRUE.equals(player.getData(ModDataAttachments.RUN_CHEATED.get()));
    }

    /**
     * Switch the run to Free Play: set the flag, apply the {@code Free Play}
     * status effect, and send one gentle, non-judgemental chat line. Idempotent —
     * only the first {@code false → true} transition acts, so the action that
     * tripped it (a confirmed mode switch / command, the game-mode backstop, or a
     * login already in creative) won't double-notify.
     *
     * @param cause a soft localized phrase naming what started Free Play (e.g.
     *              "You switched to Creative.") — shown after the title.
     */
    /**
     * Is the run already Free Play for some reason <em>other than</em> the custom Train Editor
     * content itself?
     *
     * <p>Exists because {@link #isVisiblySessionFreePlay} can't answer this one:
     * {@link EditorContentIntegrity#isSessionFreePlay} is true whenever custom content is loading,
     * so asking it at the custom-content prompt always says "already Free Play" and the prompt
     * would never appear. This is {@link #isCheated} with that one term removed.</p>
     *
     * <p>The caller that matters is the join-time custom-content prompt: its whole question is
     * "keep your designs and run as Free Play, or drop them and keep your stats". When the run is
     * Free Play anyway — creative mode, a cheat mod, a retuned config — there is nothing left to
     * trade, so asking is just a modal in the way.</p>
     */
    public static boolean isFreePlayApartFromCustomContent(ServerPlayer player) {
        return LiveServer.isFreePlayMode()
            || AisDataIntegrity.isSessionFreePlay()
            || DtConfigIntegrity.isSessionFreePlay()
            || CheatModIntegrity.isSessionFreePlay()
            || UnapprovedModIntegrity.isSessionFreePlay()
            || OperatorIntegrity.isSessionFreePlay()
            || PortalTuningIntegrity.isWorldFreePlay()
            || KeepInventoryIntegrity.isWorldFreePlay()
            || UncleanWorld.isWorldFreePlay()
            || ServerCommandIntegrity.isWorldFreePlay()
            || WorldSettingsIntegrity.isWorldFreePlay()
            || PlayerFreePlayIntegrity.isWorldFreePlay()
            || ProfileIntegrity.isPlayerFreePlay(player)
            || OperatorIntegrity.isOperatorFreePlay(player)
            || ClientModIntegrity.isPlayerFreePlay(player)
            || isPermanentlyCheated(player);
    }

    /**
     * Is the session <em>already visibly</em> Free Play — i.e. the player has been told so and has
     * the effect — for a reason that has nothing to do with them? Callers use this to skip a
     * confirmation prompt that would have nothing to confirm, and to record the permanent taint
     * quietly instead of notifying twice.
     *
     * <p>Covers the AIS-config, DT-config, custom-editor-content, operator-present,
     * retuned-portal-rate and {@code keepInventory} taints, and another player on this world having
     * gone Free Play ({@link PlayerFreePlayIntegrity}). Deliberately
     * <b>not</b> {@link CheatModIntegrity} — that source predates this helper and still takes the
     * prompt / notify path; folding it in would change its Discord reporting, which is a separate
     * call.</p>
     */
    public static boolean isVisiblySessionFreePlay() {
        return LiveServer.isFreePlayMode()
            || AisDataIntegrity.isSessionFreePlay()
            || DtConfigIntegrity.isSessionFreePlay()
            || EditorContentIntegrity.isSessionFreePlay()
            || EditorContentIntegrity.isWorldFreePlay()
            || OperatorIntegrity.isSessionFreePlay()
            || PortalTuningIntegrity.isWorldFreePlay()
            || KeepInventoryIntegrity.isWorldFreePlay()
            || UncleanWorld.isWorldFreePlay()
            || ServerCommandIntegrity.isWorldFreePlay()
            || WorldSettingsIntegrity.isWorldFreePlay()
            || PlayerFreePlayIntegrity.isWorldFreePlay();
    }

    public static void markCheated(ServerPlayer player, Component cause) {
        mark(player, cause, true);
    }

    /**
     * {@link #markCheated} for something the player did themselves (a command, a creative mod, a
     * scaled body). It reaches everyone else only when the server gave this player the right to
     * cheat, or the world is theirs ({@link ActionReach}); any other guest costs only themselves.
     */
    public static void markOwnAction(ServerPlayer player, Component cause) {
        markOwnAction(player, cause, ActionReach.answersForWorld(player));
    }

    /** As above, for a caller that knows the action's own rights (a command source). */
    public static void markOwnAction(ServerPlayer player, Component cause, boolean reachesWorld) {
        if (LiveServer.isEnforcing()) {
            // A Live server kicks instead. The callers that can ask first have done so by now; this is
            // for any that could not, so that none of them quietly stamps a run here.
            LiveServer.kick(player, LiveServer.Offence.CHEAT, cause.getString());
            return;
        }
        mark(player, cause, reachesWorld);
    }

    /**
     * {@link #markCheated} for a player who merely <em>has</em> cheats. On a dedicated server that
     * costs the operator alone, so nothing spreads; everywhere else it is {@link #markCheated}.
     */
    static void markOperator(ServerPlayer player, Component cause) {
        mark(player, cause, !SharedWorldFairPlay.isActive());
    }

    /** @param spreads whether this reaches everyone else on the world too */
    private static void mark(ServerPlayer player, Component cause, boolean spreads) {
        // Idempotence keys off the permanent attachment, NOT isCheated(): during
        // a session-only config taint a tainting action must still be recorded
        // permanently, or restoring the config would forget it.
        if (isPermanentlyCheated(player)) {
            if (spreads) spreadLate(player, cause);
            return;
        }
        // Read before anything is written: marking the world below makes the session visibly Free
        // Play, and this player still needs telling if it wasn't before.
        boolean wasVisible = isVisiblySessionFreePlay();
        player.setData(ModDataAttachments.RUN_CHEATED.get(), Boolean.TRUE);
        // Record WHY, next to the flag and before the effect goes on: the badge's hover tooltip is
        // the only surface that can still answer that once the chat line below has scrolled away,
        // and applyFreePlayEffect syncs the answer to the client as it applies.
        player.setData(ModDataAttachments.FREE_PLAY_CAUSE.get(), cause);
        // One player in Free Play puts everyone on the world in Free Play: mark the world and bring
        // everyone else online into line (badge, Ender Chest, a chat line naming who and why).
        if (!spreads) {
            // An operator on a dedicated server, or a guest without cheats: theirs alone. On an
            // integrated server the world would be marked at their next login, so note that it isn't.
            if (!SharedWorldFairPlay.isActive()) {
                player.setData(ModDataAttachments.RUN_CHEATED_ALONE.get(), Boolean.TRUE);
            }
        } else if (SharedWorldFairPlay.isActive()) {
            // A dedicated server: the runs alive now, not the world for good.
            SharedWorldFairPlay.onCheatCommand(player.getServer(),
                PlayerFreePlayIntegrity.thirdPersonForRun(player.getGameProfile().getName(), cause), player);
        } else {
            PlayerFreePlayIntegrity.markWorld(player, cause, wasVisible);
        }
        applyFreePlayEffect(player);
        LOGGER.info("[DungeonTrain] Run is now Free Play for {} — {}",
            player.getName().getString(), cause.getString());
        // Free Play opens /dungeontrain perks in tab completion, for everyone the world now covers.
        games.brennan.dungeontrain.command.PerksCommandVisibility.refreshAll(player.getServer());
        if (wasVisible) {
            // Already visibly in Free Play this session (the AIS, DT-config or custom-content
            // notice on join) — record the permanent taint quietly, no second chat line /
            // Discord post.
            return;
        }
        sendFreePlayNotice(player, cause);
        // Mirror the transition to Discord (best-effort; never disrupts the run state above).
        FreePlayReport.post(player, cause);
    }

    /** Is this player's Free Play theirs alone, with the world left as it was? */
    static boolean isCheatedAlone(ServerPlayer player) {
        return Boolean.TRUE.equals(player.getData(ModDataAttachments.RUN_CHEATED_ALONE.get()));
    }

    /**
     * Pure: does an already-stamped player's next far-reaching cheat still have a world to mark? A
     * dedicated server's world is never marked, and any stamp but a lone guest's marked it already.
     */
    static boolean spreadsLate(boolean dedicated, boolean stampedAlone) {
        return !dedicated && stampedAlone;
    }

    /**
     * Pure: at login, does a player's stamp mark a world that isn't marked yet? A lone guest's never does.
     */
    static boolean marksWorldAtLogin(boolean dedicated, boolean stamped, boolean worldMarked, boolean stampedAlone) {
        return !dedicated && stamped && !worldMarked && !stampedAlone;
    }

    /**
     * A guest whose Free Play was theirs alone has now cheated in a way that reaches everyone (they
     * were given cheats, or put in Creative): mark the world after all. Their own run was told long
     * ago, so only the others hear. No-op for every other already-stamped player.
     */
    private static void spreadLate(ServerPlayer player, Component cause) {
        if (!spreadsLate(SharedWorldFairPlay.isActive(), isCheatedAlone(player))) return;
        boolean wasVisible = isVisiblySessionFreePlay();
        player.removeData(ModDataAttachments.RUN_CHEATED_ALONE.get());
        PlayerFreePlayIntegrity.markWorld(player, cause, wasVisible);
        games.brennan.dungeontrain.command.PerksCommandVisibility.refreshAll(player.getServer());
    }

    /**
     * A player whose own run is already permanently Free Play, on a world that doesn't know it yet
     * (their player file was copied in, or the one-time load backfill couldn't read it): mark the
     * world now, so everyone else follows. No-op otherwise. Called at login.
     */
    public static void spreadToWorld(ServerPlayer player) {
        if (!marksWorldAtLogin(SharedWorldFairPlay.isActive(), isPermanentlyCheated(player),
                PlayerFreePlayIntegrity.isWorldFreePlay(), isCheatedAlone(player))) return;
        PlayerFreePlayIntegrity.markWorld(player, recordedCause(player), isVisiblySessionFreePlay());
    }

    /**
     * A world-level Free Play source just tripped (a server-side command, an easier world setting):
     * bring everyone online into line — the badge, the Ender Chest, and one chat line naming why.
     *
     * <p>Players already permanently Free Play are only re-badged: they were told when their own run
     * went. When the session was already visibly Free Play before this tripped
     * ({@code wasVisible}) nobody is told again — the badge did not change.</p>
     */
    static void announceWorldFreePlay(net.minecraft.server.MinecraftServer server, Component cause,
                                      boolean wasVisible) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            applyFreePlayEffect(player);
            games.brennan.dungeontrain.compat.EnderChestLockBridge.engage(player);
            if (wasVisible || isPermanentlyCheated(player)) continue;
            sendFreePlayNotice(player, cause);
        }
        games.brennan.dungeontrain.command.PerksCommandVisibility.refreshAll(server);
    }

    /**
     * The standard Free Play chat notice: bold title, grey cause, grey
     * consequence line. Shared by {@link #markCheated} and the session-only AIS
     * taint's login notice ({@code CheatDetectionEvents.onLogin}).
     */
    public static void sendFreePlayNotice(ServerPlayer player, Component cause) {
        MutableComponent msg = Component.translatable("chat.dungeontrain.free_play.title")
            .withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD)
            .append(CommonComponents.SPACE)
            .append(cause.copy().withStyle(ChatFormatting.GRAY))
            .append(CommonComponents.NEW_LINE)
            .append(FreePlayText.consequence()
                .withStyle(ChatFormatting.GRAY));
        player.sendSystemMessage(msg);
    }

    /**
     * Apply the permanent, run-scoped {@code Free Play} marker effect — infinite
     * duration, no particles, HUD icon shown. Re-applied on login and respawn
     * while the run is Free Play, since effects are cleared on death and can be
     * removed by milk. ({@code -1} = infinite duration in 1.21.)
     */
    public static void applyFreePlayEffect(ServerPlayer player) {
        player.addEffect(new MobEffectInstance(
            ModMobEffects.FREE_PLAY, -1, 0,
            /* ambient */ true, /* visible particles */ false, /* showIcon */ true));
        syncCauses(player);
    }

    /**
     * Take the {@code Free Play} marker off. Only ever correct once the run has genuinely stopped
     * being Free Play — {@code CheatDetectionEvents.onEffectRemove} still cancels any removal
     * while {@link #isCheated}, so this cannot be used to shed the badge on a cheated run.
     */
    public static void clearFreePlayEffect(ServerPlayer player) {
        player.removeEffect(ModMobEffects.FREE_PLAY);
        syncCauses(player);
    }

    /**
     * Make the badge agree with the run, in whichever direction it currently disagrees.
     *
     * <p>The effect is infinite and saved on the player, but nothing used to take it off again —
     * so a run that <em>stopped</em> being Free Play (custom content disabled, a config restored)
     * kept the icon for the life of the save, and every player reasonably read that as "still
     * stuck in Free Play". Reconciling on login, on respawn, and after anything that can change
     * the answer is what closes that: existing saves carrying an orphan badge shed it the next
     * time they log in.</p>
     */
    public static void reconcileFreePlayEffect(ServerPlayer player) {
        if (isCheated(player)) {
            applyFreePlayEffect(player);
        } else {
            clearFreePlayEffect(player);
        }
    }


    /** Apply the permanent {@code Test} marker effect (Test mode), as {@link #applyFreePlayEffect} does Free Play's. */
    public static void applyTestModeEffect(ServerPlayer player) {
        player.addEffect(new MobEffectInstance(
            ModMobEffects.TEST_MODE, -1, 0,
            /* ambient */ true, /* visible particles */ false, /* showIcon */ true));
    }

    /** The {@code Test} badge on exactly while the world is a perks test world. */
    public static void reconcileTestModeEffect(ServerPlayer player) {
        if (games.brennan.dungeonperks.perks.PerksGate.isTestWorld()) {
            applyTestModeEffect(player);
        } else {
            player.removeEffect(ModMobEffects.TEST_MODE);
        }
    }

    /** Apply the permanent {@code Server Test} marker effect, as {@link #applyTestModeEffect} does Test mode's. */
    public static void applyServerTestEffect(ServerPlayer player) {
        player.addEffect(new MobEffectInstance(
            ModMobEffects.SERVER_TEST, -1, 0,
            /* ambient */ true, /* visible particles */ false, /* showIcon */ true));
    }

    /** The {@code Server Test} badge on exactly while the world is a Server Test world. */
    public static void reconcileServerTestEffect(ServerPlayer player) {
        if (ServerTest.isWorld()) {
            applyServerTestEffect(player);
        } else {
            player.removeEffect(ModMobEffects.SERVER_TEST);
        }
    }

    /**
     * Why is this run Free Play right now — every currently-active reason, in the order the login
     * notices announce them ({@code CheatDetectionEvents.onLogin}): changed AIS data, changed DT
     * config, a cheat mod, an unapproved mod, custom editor content, a retuned portal rate,
     * {@code keepInventory}, another player's Free Play on this world, then the player's own
     * recorded action.
     *
     * <p>Built from the same ten terms as {@link #isCheated}, so an empty list means exactly "not
     * Free Play" and the tooltip can never disagree with the badge it explains. Usually one entry;
     * a creative switch made <em>inside</em> an already-tainted session genuinely has two reasons
     * and lists both.</p>
     */
    public static List<FreePlayCause> freePlayCauses(ServerPlayer player) {
        List<FreePlayCause> causes = new ArrayList<>(serverCauses());
        addPlayerCauses(player, causes);
        return List.copyOf(causes);
    }

    /** The reasons that are the server's or the world's own, whoever asks: the first half of the list above. */
    static List<FreePlayCause> serverCauses() {
        List<FreePlayCause> causes = new ArrayList<>();
        if (LiveServer.isFreePlayMode()) {
            causes.add(sessionCause(SERVER_MODE, List.of()));
        }
        if (AisDataIntegrity.isSessionFreePlay()) {
            causes.add(sessionCause("ais_data", AisDataIntegrity.deviations()));
        }
        if (DtConfigIntegrity.isSessionFreePlay()) {
            causes.add(sessionCause("dt_config", DtConfigIntegrity.deviations()));
        }
        if (CheatModIntegrity.isSessionFreePlay()) {
            causes.add(sessionCause("cheat_mod", CheatModIntegrity.detected()));
        }
        if (UnapprovedModIntegrity.isIdFreePlay()) {
            causes.add(sessionCause("unapproved_mod", UnapprovedModIntegrity.detected()));
        }
        if (UnapprovedModIntegrity.isFileFreePlay()) {
            causes.add(sessionCause("unverified_mod", UnapprovedModIntegrity.unverified()));
        }
        if (EditorContentIntegrity.isSessionFreePlay()) {
            causes.add(sessionCause("custom_content", EditorContentIntegrity.contentPackageNames()));
        } else if (EditorContentIntegrity.isWorldFreePlay()) {
            causes.add(sessionCause("custom_content_played", List.of()));
        }
        if (OperatorIntegrity.isSessionFreePlay()) {
            // Names the operators, which matters most here: this is the one taint a player can be
            // under because of somebody ELSE, so a badge with no reason reads as arbitrary.
            causes.add(sessionCause("operator", OperatorIntegrity.detected()));
        }
        if (PortalTuningIntegrity.isWorldFreePlay()) {
            causes.add(sessionCause("portal_rate", List.of()));
        }
        if (KeepInventoryIntegrity.isWorldFreePlay()) {
            causes.add(sessionCause("keep_inventory", List.of()));
        }
        if (UncleanWorld.isWorldFreePlay()) {
            causes.add(new FreePlayCause(UncleanWorld.cause(), null));
        }
        if (ServerCommandIntegrity.isWorldFreePlay()) {
            causes.add(new FreePlayCause(ServerCommandIntegrity.cause(), null));
        }
        if (WorldSettingsIntegrity.isWorldFreePlay()) {
            causes.add(new FreePlayCause(WorldSettingsIntegrity.cause(), null));
        }
        return List.copyOf(causes);
    }

    /** The reasons that depend on who the player is. */
    private static void addPlayerCauses(ServerPlayer player, List<FreePlayCause> causes) {
        if (PlayerFreePlayIntegrity.isWorldFreePlay() && !PlayerFreePlayIntegrity.isSource(player)) {
            // Somebody else on this world went Free Play. Named, like the operator cause, because
            // a badge that arrived through another player's action reads as arbitrary otherwise.
            causes.add(new FreePlayCause(PlayerFreePlayIntegrity.cause(), null));
        }
        if (ProfileIntegrity.isPlayerFreePlay(player)) {
            causes.add(new FreePlayCause(ProfileIntegrity.cause(), null));
        }
        causes.addAll(ClientModIntegrity.causes(player));
        if (OperatorIntegrity.isOperatorFreePlay(player) && !isPermanentlyCheated(player)) {
            // The moment between a respawn and the next sweep; after it the stamp below says the same.
            causes.add(sessionCause("operator_self", List.of()));
        }
        if (isPermanentlyCheated(player)) {
            Component recorded = recordedCause(player);
            // The player who confirmed "/customcontent on" has it recorded too. The world's own line
            // above already says it, and stays right once the content is off.
            // So has everyone on a server set to Free Play, while it is.
            boolean said = EditorContentIntegrity.isWorldFreePlay() && isCustomContentCause(recorded)
                || LiveServer.isFreePlayMode() && isCause(recorded, SERVER_MODE_RUN);
            if (!said) causes.add(new FreePlayCause(recorded, null));
        }
    }

    /** Push the current answer to {@link #freePlayCauses} to this player's tooltip. */
    private static void syncCauses(ServerPlayer player) {
        DungeonTrainNet.sendTo(player, new FreePlayCausePacket(freePlayCauses(player)));
    }

    /** Is this the "custom content is in use" line? Package-private for unit tests. */
    static boolean isCustomContentCause(Component cause) {
        return isCause(cause, "custom_content");
    }

    private static boolean isCause(Component cause, String key) {
        return cause.getContents() instanceof TranslatableContents text
            && (CAUSE_PREFIX + key).equals(text.getKey());
    }

    /** One of the session/world taints, whose cause phrase is a bare {@code cause.<key>} line. */
    private static FreePlayCause sessionCause(String key, List<String> details) {
        return new FreePlayCause(
            Component.translatable(CAUSE_PREFIX + key),
            detailLine(details));
    }

    /**
     * The cause recorded when this run was permanently tainted. Worlds tainted before the cause was
     * being stored have the flag and nothing else — they get a generic line, which is still a better
     * answer than a badge that explains nothing.
     */
    private static Component recordedCause(ServerPlayer player) {
        if (!player.hasData(ModDataAttachments.FREE_PLAY_CAUSE.get())) {
            return Component.translatable("effect.dungeontrain.free_play.trigger.unknown");
        }
        Component cause = player.getData(ModDataAttachments.FREE_PLAY_CAUSE.get());
        return cause.getString().isEmpty()
            ? Component.translatable("effect.dungeontrain.free_play.trigger.unknown")
            : cause;
    }

    /**
     * The specifics behind a cause — changed settings, detected mods — as one line, listing at most
     * {@link #MAX_DETAIL_ITEMS} and counting the rest. {@code null} when there are none.
     * Package-private for unit tests.
     */
    @Nullable
    static Component detailLine(List<String> items) {
        if (items == null || items.isEmpty()) return null;
        if (items.size() <= MAX_DETAIL_ITEMS) {
            return Component.translatable("effect.dungeontrain.free_play.trigger.detail",
                String.join(", ", items));
        }
        return Component.translatable("effect.dungeontrain.free_play.trigger.detail_more",
            String.join(", ", items.subList(0, MAX_DETAIL_ITEMS)),
            items.size() - MAX_DETAIL_ITEMS);
    }

    /**
     * Should this advancement be written to the cross-world profile for this
     * player right now? Yes when the run is clean, OR when it's an
     * editor-authoring advancement (mode-agnostic). The display-present check
     * stays at the call site ({@code AdvancementProfiles.shouldPersist}).
     */
    public static boolean persistsAdvancement(ServerPlayer player, AdvancementHolder holder) {
        return !isCheated(player) || isEditorAdvancement(holder.id());
    }

    /**
     * Editor-authoring advancements ({@code dungeontrain:editor/*}) are
     * mode-agnostic — authoring legitimately happens in creative — so they
     * persist even in a cheated run. Package-private for unit tests.
     */
    static boolean isEditorAdvancement(ResourceLocation id) {
        return DungeonTrain.MOD_ID.equals(id.getNamespace())
            && id.getPath().startsWith("editor/");
    }
}
