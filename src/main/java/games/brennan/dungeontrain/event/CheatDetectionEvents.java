package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.ActionReach;
import games.brennan.dungeontrain.cheat.AisDataIntegrity;
import games.brennan.dungeontrain.cheat.CheatModIntegrity;
import games.brennan.dungeontrain.cheat.ClientModIntegrity;
import games.brennan.dungeontrain.cheat.SharedWorldFairPlay;
import games.brennan.dungeontrain.cheat.CommandAllowlist;
import games.brennan.dungeontrain.cheat.DtConfigIntegrity;
import games.brennan.dungeontrain.cheat.EditorContentIntegrity;
import games.brennan.dungeontrain.cheat.KeepInventoryIntegrity;
import games.brennan.dungeontrain.cheat.LiveServer;
import games.brennan.dungeontrain.cheat.OperatorIntegrity;
import games.brennan.dungeontrain.cheat.PlayerFreePlayIntegrity;
import games.brennan.dungeontrain.cheat.ProfileIntegrity;
import games.brennan.dungeontrain.cheat.PortalTuningIntegrity;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.cheat.ServerCommandIntegrity;
import games.brennan.dungeontrain.cheat.WorldSettingsIntegrity;
import games.brennan.dungeontrain.cheat.UnapprovedModIntegrity;
import games.brennan.dungeontrain.cheat.UncleanWorld;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.dungeontrain.config.MultiplayerServerConfig;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.ShowFreePlayConfirmPacket;
import games.brennan.dungeontrain.registry.ModMobEffects;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import games.brennan.dungeontrain.player.spectate.DeadSpectators;
import net.minecraft.world.level.GameType;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.slf4j.Logger;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Detects actions that turn a run into <b>Free Play</b> and gates them behind a
 * confirmation the player can back out of (see
 * {@link games.brennan.dungeontrain.client.FreePlayConfirmScreen}).
 *
 * <p>Flow (server-side):
 * <ul>
 *   <li>{@link CommandEvent} — a player runs a non-allowlisted command. DT's own typed client-only
 *       commands are exempt by name in {@link CommandAllowlist}: an incomplete one is handed to the
 *       server, where it has no root. DT's chat buttons are not commands ({@code chat.ChatClick}),
 *       so typing their old names is just an unknown command and taints like any other. (Covers
 *       {@code /gamemode}, the F3+F4 switcher and {@code /dungeontrain
 *       cinematographer}, all of which route through commands, plus {@code /give}
 *       et al.). The command is <b>canceled</b> and held; a confirm prompt is sent.
 *       On confirm the run goes Free Play and the held command is re-dispatched
 *       (now {@code isCheated}, so it isn't re-gated); on cancel it's dropped.</li>
 *   <li>{@link PlayerEvent.PlayerChangeGameModeEvent} — a <b>non-cancelling
 *       backstop</b>: any creative/spectator switch that didn't come through the
 *       command path (a mod, {@code /execute}) just marks Free Play. It never
 *       cancels, so the cinematographer's internal {@code setGameMode} isn't
 *       broken; a command-driven switch is already {@code isCheated} by the time
 *       it runs, so this no-ops.</li>
 *   <li>{@link PlayerEvent.PlayerLoggedInEvent} — a world joined directly in
 *       creative/spectator marks Free Play (nothing to back out of); and the
 *       run-scoped effect is re-applied if already Free Play. It also drives
 *       {@link OperatorIntegrity#refreshOnJoin}, which covers every cheat route that never
 *       reaches a command at all — REI/JEI cheat mode, item editors, or simply being
 *       handed the loot by an operator.</li>
 *   <li>{@link PlayerEvent.PlayerRespawnEvent} — re-applies the effect after a
 *       death clears it, while the run is still Free Play.</li>
 *   <li>{@link #requestFreePlayConfirm} — the same prompt for a tainting action that
 *       is <b>not</b> a command and cannot be replayed: a creative mod's features being
 *       used (see {@link games.brennan.dungeontrain.compat.EffortlessBuildingGate}).
 *       WorldEdit needs nothing here — its whole surface is commands, so the
 *       {@link CommandEvent} path above already covers it.</li>
 * </ul>
 *
 * @see RunIntegrity
 * @see CommandAllowlist
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class CheatDetectionEvents {

    /**
     * A tainting action held per-player while its Free Play confirmation is open.
     *
     * <p>{@code rawCommand} is the command to re-dispatch once the player confirms, or
     * {@code null} for a cause that cannot be replayed — a creative-mod action
     * ({@link #requestFreePlayConfirm}) was cancelled outright, so the player simply
     * repeats the click after confirming.</p>
     *
     * <p>A held world setting ({@link #requestFreePlayConfirm(ServerPlayer, String, Component, Runnable)})
     * is neither: it carries its own {@code cause} and a {@code replay} that applies the setting
     * once the player confirms.</p>
     */
    private record Pending(String rawCommand, String label, Component cause, Runnable replay, boolean live) {

        Pending(String rawCommand, String label, Component cause, Runnable replay) {
            this(rawCommand, label, cause, replay, false);
        }

        /** A Live server's warning: nothing ever runs, and a yes is a kick. */
        static Pending live(String label) {
            return new Pending(null, label, null, null, true);
        }

        /** A non-replayable cause: nothing is re-run on confirm. */
        static Pending action(String label) {
            return new Pending(null, label, null, null);
        }
    }

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final Map<UUID, Pending> PENDING = new ConcurrentHashMap<>();

    /** True while a confirmed, held command is being run again. Server thread only. */
    private static final ThreadLocal<Boolean> REDISPATCHING = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private CheatDetectionEvents() {}

    @SubscribeEvent
    public static void onCommand(CommandEvent event) {
        CommandSourceStack source = event.getParseResults().getContext().getSource();
        if (ServerCommandIntegrity.isServerSide(source)) {
            // Console, RCON or a command block: nobody to ask, so the command runs and a cheat
            // command puts the whole world into Free Play for good. A line that doesn't parse (a
            // typo, an unknown command) runs nothing, and with no prompt to back out of it must not
            // cost the world anything.
            if (!CommandAllowlist.wouldRun(event.getParseResults())) return;
            if (LiveServer.refusesFromServer(event.getParseResults().getReader().getString())) {
                // A Live server has nobody to kick here, so the command just doesn't run.
                event.setCanceled(true);
                String refused = CommandAllowlist.label(event.getParseResults());
                LOGGER.info("[DungeonTrain] Live server: refused {} from {}", refused, source.getTextName());
                source.sendFailure(Component.translatable("commands.dungeontrain.server.refused", refused));
                return;
            }
            ServerCommandIntegrity.onServerSideCommand(source.getServer(),
                event.getParseResults().getReader().getString(),
                CommandAllowlist.label(event.getParseResults()));
            return;
        }
        ServerPlayer player = source.getPlayer();
        if (player == null) return;                 // another mod's internal dispatch
        // On a world others can be on, a command the server is about to refuse (unknown, half-typed,
        // or not theirs to run) must neither ask nor cost anyone anything: vanilla's error answers it.
        // Alone in your own world it still asks, as it always has.
        if (!ActionReach.isAloneInOwnWorld(player) && !CommandAllowlist.wouldRun(event.getParseResults())) return;
        if (LiveServer.isEnforcing()) {
            // Before the "already Free Play" pass below, which every operator has: here nobody cheats.
            // The server side's list, so an operator can still /kick and /whitelist from in game, and the
            // /dungeontrain debug leaves that change something are caught.
            if (CommandAllowlist.taintsFromServer(event.getParseResults().getReader().getString())) {
                event.setCanceled(true);
                askLive(player, CommandAllowlist.label(event.getParseResults()));
            }
            return;
        }
        if (RunIntegrity.isPermanentlyCheated(player)) {
            // Already recorded — let it run (incl. re-dispatch). On a dedicated server the player's
            // own stamp says nothing about anyone else, and an opped admin is always stamped: each
            // cheat command they run still reaches every run alive now.
            if (SharedWorldFairPlay.isActive() && REDISPATCHING.get() == Boolean.FALSE
                    && ActionReach.answersForWorld(source)
                    && CommandAllowlist.taints(event.getParseResults())) {
                SharedWorldFairPlay.onCheatCommand(source.getServer(),
                    Component.translatable("chat.dungeontrain.free_play.cause.player_used_run",
                        player.getGameProfile().getName(), CommandAllowlist.label(event.getParseResults())),
                    player);
            }
            // A guest whose Free Play was theirs alone, running a cheat with rights they have since
            // been given, reaches the world now. No-op for everyone else.
            if (REDISPATCHING.get() == Boolean.FALSE && CommandAllowlist.taints(event.getParseResults())) {
                markCommand(player, CommandAllowlist.label(event.getParseResults()),
                    ActionReach.answersForWorld(source));
            }
            return;
        }
        if (!CommandAllowlist.taints(event.getParseResults())) return;

        if (RunIntegrity.isVisiblySessionFreePlay()) {
            // The session is already Free Play (AIS data changed, or custom editor content is
            // active) — there is nothing to confirm or back out of. Just record the permanent
            // taint (quiet — markCheated skips the notice during a session taint) and let the
            // command run.
            markCommand(player, CommandAllowlist.label(event.getParseResults()),
                ActionReach.answersForWorld(source));
            return;
        }

        // Hold the command, ask the player to confirm Free Play first.
        event.setCanceled(true);
        String raw = event.getParseResults().getReader().getString();
        String label = CommandAllowlist.label(event.getParseResults());
        PENDING.put(player.getUUID(), new Pending(raw, label, null, null));
        DungeonTrainNet.sendTo(player, new ShowFreePlayConfirmPacket(label));
    }

    private static void markCommand(ServerPlayer player, String label, boolean reachesWorld) {
        RunIntegrity.markOwnAction(player,
            Component.translatable("chat.dungeontrain.free_play.cause.command", label), reachesWorld);
    }

    /**
     * A Live server ({@link LiveServer#isEnforcing}): warn the player that going ahead gets them kicked, or
     * banned. The caller has stopped the action, and it stays stopped whatever they answer.
     *
     * @param label what they tried, shown on the warning and in the kick message
     */
    public static void askLive(ServerPlayer player, String label) {
        PENDING.put(player.getUUID(), Pending.live(label));
        DungeonTrainNet.sendTo(player, ShowFreePlayConfirmPacket.live(label,
            LiveServer.kicks(player), MultiplayerServerConfig.kicksBeforeBan()));
    }

    /**
     * Ask the player to confirm Free Play for an action that is <b>not</b> a command — a
     * creative-mod feature (Effortless Building's build modes and modifiers) whose use DT
     * gates the same way it gates {@code /give}. The caller must already have cancelled the
     * action: unlike the command path there is nothing to replay, so on confirm the run just
     * goes Free Play and the player repeats the click. Backing out leaves the run untouched
     * and the next use prompts again.
     *
     * <p>No-ops when the run is already permanently cheated (the caller should let the action
     * through in that case), and records the taint quietly without a prompt while a session-only
     * taint is active — mirroring {@link #onCommand}.</p>
     *
     * @param label what the player did, shown on the confirm screen (e.g. {@code "Effortless Building"})
     * @return true when a prompt was sent and the action should stay cancelled; false when the
     *         caller may let the action run
     */
    public static boolean requestFreePlayConfirm(ServerPlayer player, String label) {
        if (LiveServer.isEnforcing()) {
            askLive(player, label);
            return true;
        }
        if (RunIntegrity.isPermanentlyCheated(player)) return false;
        if (RunIntegrity.isVisiblySessionFreePlay()) {
            // Already Free Play for the session — nothing to confirm or back out of.
            RunIntegrity.markOwnAction(player, Component.translatable(
                "chat.dungeontrain.free_play.cause.creative_mod", label));
            return false;
        }
        PENDING.put(player.getUUID(), Pending.action(label));
        DungeonTrainNet.sendTo(player, new ShowFreePlayConfirmPacket(label));
        return true;
    }

    /**
     * Ask the player to confirm Free Play before a <b>world setting</b> changes — cheats turned on,
     * or the world's game mode set to creative/spectator, from a screen that writes straight to the
     * server (Essential's world panel, vanilla Open to LAN) rather than through a command. The
     * caller has already held the change; {@code replay} applies it once the player confirms, and
     * backing out drops it, so the setting never moves without an answer.
     *
     * <p>Mirrors {@link #requestFreePlayConfirm(ServerPlayer, String)}: an already-cheated run, or a
     * session that is already visibly Free Play, has nothing to confirm, so the setting applies
     * straight away (the latter recording the permanent taint quietly first).</p>
     *
     * @param label  what is changing, shown on the confirm screen — a lang key or literal text
     * @param cause  the Free Play cause recorded on confirm (the chat line and the badge tooltip)
     * @param replay applies the held setting; runs on the server thread
     */
    public static void requestFreePlayConfirm(ServerPlayer player, String label, Component cause, Runnable replay) {
        if (LiveServer.isEnforcing()) {
            askLive(player, label);
            return;
        }
        if (RunIntegrity.isPermanentlyCheated(player)) {
            replay.run();
            return;
        }
        if (RunIntegrity.isVisiblySessionFreePlay()) {
            RunIntegrity.markCheated(player, cause);
            replay.run();
            return;
        }
        // Opening a world to LAN with cheats AND creative/spectator holds two settings in one go.
        // Fold the second into the first rather than replacing it, so one answer settles both: the
        // first cause is the one recorded, and both changes apply on confirm (or neither on cancel).
        Pending previous = PENDING.get(player.getUUID());
        Pending held = previous != null && previous.replay() != null
            ? new Pending(null, label, previous.cause(), () -> {
                previous.replay().run();
                replay.run();
            })
            : new Pending(null, label, cause, replay);
        if (held.cause() != cause) {
            LOGGER.info("[DungeonTrain] Free Play confirm for {}: {} joins the setting already held ({})",
                player.getName().getString(), label, previous.label());
        }
        PENDING.put(player.getUUID(), held);
        DungeonTrainNet.sendTo(player, new ShowFreePlayConfirmPacket(label));
    }

    /** Called from {@code FreePlayConfirmResponsePacket} on the server thread. */
    public static void onConfirmResponse(ServerPlayer player, boolean confirmed) {
        Pending pending = PENDING.remove(player.getUUID());
        if (pending == null) return;
        if (!confirmed) return; // backed out — the action stayed canceled
        if (pending.live()) {
            // Not if the whole server went Free Play while they were reading: then nobody is kicked.
            if (LiveServer.isEnforcing()) LiveServer.kick(player, LiveServer.Offence.CHEAT, pending.label());
            return;
        }
        if (pending.replay() != null) {
            // A held world setting: record why, lock the chest, then apply what was held.
            RunIntegrity.markCheated(player, pending.cause());
            EnderChestLockBridge.engage(player);
            pending.replay().run();
            return;
        }
        boolean replayable = pending.rawCommand() != null;
        RunIntegrity.markOwnAction(player, Component.translatable(
            replayable ? "chat.dungeontrain.free_play.cause.command"
                       : "chat.dungeontrain.free_play.cause.creative_mod",
            pending.label()));
        // Lock the live Ender Chest onto the Free Play (creative) slot now, before
        // the held command runs — the legit chest is hidden the instant the run trips.
        EnderChestLockBridge.engage(player);
        if (!replayable) return; // creative-mod action: cancelled outright, the player repeats it
        // Re-run the held command. isCheated is now true, so onCommand won't re-gate it.
        MinecraftServer server = player.getServer();
        if (server != null) {
            // markCheated above already reached everyone else; the replay must not count twice.
            REDISPATCHING.set(Boolean.TRUE);
            try {
                server.getCommands().performPrefixedCommand(player.createCommandSourceStack(), pending.rawCommand());
            } finally {
                REDISPATCHING.set(Boolean.FALSE);
            }
        }
    }

    @SubscribeEvent
    public static void onChangeGameMode(PlayerEvent.PlayerChangeGameModeEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (LiveServer.isEnforcing() && isKeptOutOf(player, event.getNewGameMode())) {
            // Commands were stopped before this, so something else is switching them (another mod). Not
            // the player's doing: it just doesn't happen.
            event.setCanceled(true);
            LOGGER.info("[DungeonTrain] Live server: kept {} out of {}", player.getGameProfile().getName(),
                event.getNewGameMode().getName());
            return;
        }
        // Gate on the PERMANENT taint: during a session-only AIS taint a
        // creative/spectator switch must still be recorded permanently.
        // (An already-stamped player passes through too: a guest whose Free Play was theirs alone
        // reaches the world once in Creative. For anyone else already stamped this does nothing.)
        boolean alreadyStamped = RunIntegrity.isPermanentlyCheated(player);
        markGameModeFreePlay(player, event.getNewGameMode());
        if (alreadyStamped) return;
        // If that just tripped Free Play (creative/spectator), lock the Ender Chest.
        // Runs before ECP's LOW-priority game-mode swap, while the old mode is still
        // active, so the legit chest is snapshotted back to its own slot first.
        if (RunIntegrity.isCheated(player)) EnderChestLockBridge.engage(player);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // Re-scan for operators FIRST — the notice blocks below read isSessionFreePlay(), and a
        // separate subscriber at the same priority would have no guaranteed order against this
        // one. The joining player is already in the player list here, so they scan themselves.
        OperatorIntegrity.refreshOnJoin(player);
        if (LiveServer.isFreePlayMode()) {
            RunIntegrity.applyFreePlayEffect(player);
            RunIntegrity.sendFreePlayNotice(player, RunIntegrity.serverModeCause());
        }
        if (LiveServer.isEnforcing()) welcomeToLive(player);
        if (AisDataIntegrity.isSessionFreePlay()) {
            // Session-only AIS taint: markCheated never runs in this path, so
            // apply the effect and explain WHY here, once per login — with the
            // exact changed settings and a one-click fix action.
            RunIntegrity.applyFreePlayEffect(player);
            RunIntegrity.sendFreePlayNotice(player,
                Component.translatable("chat.dungeontrain.free_play.cause.ais_data"));
            player.sendSystemMessage(Component.translatable(
                    "chat.dungeontrain.free_play.ais_changed",
                    String.join(", ", AisDataIntegrity.deviations()))
                .withStyle(ChatFormatting.GRAY));
            player.sendSystemMessage(Component.translatable("chat.dungeontrain.free_play.ais_fix")
                .withStyle(style -> style
                    .withColor(ChatFormatting.AQUA)
                    .withUnderlined(true)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/fixaisconfig"))
                    .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        Component.literal("/fixaisconfig")))));
        }
        if (DtConfigIntegrity.isSessionFreePlay()) {
            // Session-only DT-config taint (parallel to the AIS block above): markCheated never
            // runs in this path, so apply the effect and explain WHY here, once per login — with
            // the exact changed settings and a one-click fix action.
            RunIntegrity.applyFreePlayEffect(player);
            RunIntegrity.sendFreePlayNotice(player,
                DtConfigIntegrity.causeFor(DtConfigIntegrity.deviations()));
            player.sendSystemMessage(Component.translatable(
                    "chat.dungeontrain.free_play.dt_config_changed",
                    String.join(", ", DtConfigIntegrity.deviations()))
                .withStyle(ChatFormatting.GRAY));
            player.sendSystemMessage(Component.translatable("chat.dungeontrain.free_play.dt_config_fix")
                .withStyle(style -> style
                    .withColor(ChatFormatting.AQUA)
                    .withUnderlined(true)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/fixconfig"))
                    .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        Component.literal("/fixconfig")))));
        }
        if (CheatModIntegrity.isSessionFreePlay()) {
            // Session-only cheat-mod taint (parallel to the AIS block above): markCheated never
            // runs in this path, so apply the effect and explain WHY here, once per login — naming
            // the detected mod(s). No one-click fix: a mod can't be uninstalled from in-game.
            RunIntegrity.applyFreePlayEffect(player);
            RunIntegrity.sendFreePlayNotice(player,
                Component.translatable("chat.dungeontrain.free_play.cause.cheat_mod"));
            player.sendSystemMessage(Component.translatable(
                    "chat.dungeontrain.free_play.cheat_mods",
                    String.join(", ", CheatModIntegrity.detected()))
                .withStyle(ChatFormatting.GRAY));
            player.sendSystemMessage(Component.translatable("chat.dungeontrain.free_play.cheat_mods_fix")
                .withStyle(ChatFormatting.GRAY));
        }
        if (UnapprovedModIntegrity.isFileFreePlay()) {
            // The hash-verified half: a mod FILE the relay could not match to a published build of an
            // approved mod. Named by file, since that is the thing to reinstall or remove — the id it
            // claims may be a perfectly good mod's.
            RunIntegrity.applyFreePlayEffect(player);
            RunIntegrity.sendFreePlayNotice(player,
                Component.translatable("chat.dungeontrain.free_play.cause.unverified_mod"));
            player.sendSystemMessage(Component.translatable(
                    "chat.dungeontrain.free_play.unverified_mods",
                    String.join(", ", UnapprovedModIntegrity.unverified()))
                .withStyle(ChatFormatting.GRAY));
            player.sendSystemMessage(Component.translatable("chat.dungeontrain.free_play.unverified_mods_fix")
                .withStyle(ChatFormatting.GRAY));
            // Essential's updater replaces the store jar, so "reinstall from CurseForge or Modrinth"
            // is the wrong fix for it: an unverified Essential is an old build. Say so.
            if (UnapprovedModIntegrity.essentialOutdated()) {
                player.sendSystemMessage(Component.translatable("chat.dungeontrain.free_play.update_essential")
                    .withStyle(ChatFormatting.GRAY));
            }
        }
        if (UnapprovedModIntegrity.isIdFreePlay()) {
            // The whitelist's half of the same story (parallel to the cheat-mod block above): a mod
            // is installed that we haven't approved. Deliberately worded as "not on the approved
            // list" rather than as an accusation — most of these are ordinary mods nobody has got
            // round to reviewing, and the run is recoverable by removing them. Known cheat mods are
            // excluded from this list upstream, so the two notices never name the same mod.
            RunIntegrity.applyFreePlayEffect(player);
            RunIntegrity.sendFreePlayNotice(player,
                Component.translatable("chat.dungeontrain.free_play.cause.unapproved_mod"));
            player.sendSystemMessage(Component.translatable(
                    "chat.dungeontrain.free_play.unapproved_mods",
                    String.join(", ", UnapprovedModIntegrity.detected()))
                .withStyle(ChatFormatting.GRAY));
            player.sendSystemMessage(Component.translatable("chat.dungeontrain.free_play.unapproved_mods_fix")
                .withStyle(ChatFormatting.GRAY));
        }
        if (OperatorIntegrity.isSessionFreePlay()) {
            // Session-wide operator taint. markCheated never runs for a non-operator in this path,
            // so apply the effect and explain WHY here. The notice itself lives in OperatorIntegrity
            // because the same explanation has to go out mid-session when someone opens to LAN.
            RunIntegrity.applyFreePlayEffect(player);
            OperatorIntegrity.sendNotice(player);
        }
        if (PortalTuningIntegrity.isWorldFreePlay()) {
            // World-level portal-rate taint. Unlike the three above this one is permanent and
            // belongs to the world, so it reaches players who never ran anything — which is exactly
            // why it has to explain itself on every join. No one-click fix: the track this world
            // generated is already in the save.
            RunIntegrity.applyFreePlayEffect(player);
            RunIntegrity.sendFreePlayNotice(player,
                Component.translatable("chat.dungeontrain.free_play.cause.portal_rate"));
            player.sendSystemMessage(Component.translatable("chat.dungeontrain.free_play.portal_rate_changed")
                .withStyle(ChatFormatting.GRAY));
        }
        if (KeepInventoryIntegrity.isWorldFreePlay()) {
            // World-level keepInventory taint. Permanent and world-owned like the portal-rate block
            // above, and it likewise reaches players who ran nothing — a world created with Keep
            // Inventory ticked on, or one DT carried the rule into — so it explains itself on every
            // join. No one-click fix: turning the rule back off does not give this world its stats
            // back, and no command may reverse Free Play.
            RunIntegrity.applyFreePlayEffect(player);
            RunIntegrity.sendFreePlayNotice(player,
                Component.translatable("chat.dungeontrain.free_play.cause.keep_inventory"));
            player.sendSystemMessage(Component.translatable("chat.dungeontrain.free_play.keep_inventory_on")
                .withStyle(ChatFormatting.GRAY));
        }
        if (EditorContentIntegrity.isWorldFreePlay() && !EditorContentIntegrity.isSessionFreePlay()) {
            // Played with custom content once, and it is off or gone now. While it is in play,
            // CustomContentPromptEvents explains it instead.
            RunIntegrity.applyFreePlayEffect(player);
            RunIntegrity.sendFreePlayNotice(player,
                Component.translatable("chat.dungeontrain.free_play.cause.custom_content_played"));
        }
        if (UncleanWorld.isWorldFreePlay()) {
            // World-level: the run was already Free Play when this world closed without saving. Permanent.
            RunIntegrity.applyFreePlayEffect(player);
            RunIntegrity.sendFreePlayNotice(player, UncleanWorld.cause());
        }
        if (ServerCommandIntegrity.isWorldFreePlay()) {
            // World-level: a cheat command was run from the server side (console, RCON, command
            // block). Permanent and world-owned like the keepInventory block above, and it reaches
            // players who ran nothing, so it explains itself on every join.
            RunIntegrity.applyFreePlayEffect(player);
            RunIntegrity.sendFreePlayNotice(player, ServerCommandIntegrity.cause());
        }
        if (WorldSettingsIntegrity.isWorldFreePlay()) {
            // World-level: the world has run with an easier game rule or server setting. Same shape
            // as the keepInventory block; turning the setting back does not undo it.
            RunIntegrity.applyFreePlayEffect(player);
            RunIntegrity.sendFreePlayNotice(player, WorldSettingsIntegrity.cause());
        }
        if (games.brennan.dungeonperks.perks.PerksGate.isTestWorld()) {
            // Test mode, not Free Play: live play with perks on, saved to its own profile and kept off
            // the live record (RunIntegrity.isOffRecord). Its own badge and one line saying so.
            RunIntegrity.applyTestModeEffect(player);
            // The line says perks are on, which a mismatched Dungeon Perks makes untrue; it tells players itself then.
            if (games.brennan.dungeonperks.perks.PerksGate.isOn()) {
                player.sendSystemMessage(Component.translatable("chat.dungeontrain.test_mode.notice")
                    .withStyle(ChatFormatting.DARK_RED));
            }
        }
        if (games.brennan.dungeontrain.cheat.ServerTest.isWorld()) {
            // Server Test, not Free Play: every dedicated-server world while servers are being tested.
            // Its own badge and one line saying so, at every join.
            RunIntegrity.applyServerTestEffect(player);
            player.sendSystemMessage(Component.translatable("chat.dungeontrain.server_test.title")
                .withStyle(ChatFormatting.BLUE, ChatFormatting.BOLD)
                .append(Component.literal(" ").withStyle(s -> s.withBold(false)))
                .append(Component.translatable("chat.dungeontrain.server_test.notice")
                    .withStyle(s -> s.withBold(false).withColor(ChatFormatting.WHITE))));
        }
        // Load the player's sealed progress files now, ahead of the login replay that reads them,
        // so an edit caught in one of them is explained here with the other causes.
        ProfileIntegrity.refreshOnJoin(player);
        if (ProfileIntegrity.isPlayerFreePlay(player)) {
            // Per-player and from the disk: one of this player's own progress files was changed
            // outside the game. The mark is kept inside that file, so it is back on every login
            // until the file is reset from Video Tools. No one-click fix.
            RunIntegrity.applyFreePlayEffect(player);
            RunIntegrity.sendFreePlayNotice(player, ProfileIntegrity.cause());
        }
        // Dedicated servers: a cheat command that ran while this player's run was alive and they
        // were away reaches them now, and their own mods are judged once their game reports them.
        SharedWorldFairPlay.onLogin(player);
        ClientModIntegrity.onLogin(player);
        // A player already Free Play on a world that doesn't know it yet marks the world first, so
        // the block below and everyone already online follow.
        RunIntegrity.spreadToWorld(player);
        if (PlayerFreePlayIntegrity.isWorldFreePlay() && !RunIntegrity.isPermanentlyCheated(player)) {
            // World-wide Free Play from another player. Permanent and world-owned like the two
            // blocks above, and it reaches players who did nothing themselves, so it explains itself
            // on every join, naming who and why. The player who caused it has their own recorded
            // cause and is skipped.
            RunIntegrity.applyFreePlayEffect(player);
            RunIntegrity.sendFreePlayNotice(player, PlayerFreePlayIntegrity.cause());
        }
        if (RunIntegrity.isPermanentlyCheated(player)) {
            RunIntegrity.applyFreePlayEffect(player); // re-apply across relog
            // A guest stamped alone who comes back in Creative reaches the world; else a no-op.
            markGameModeFreePlay(player, player.gameMode.getGameModeForPlayer());
            return;
        }
        // A world created/entered directly in creative/spectator — nothing to back
        // out of, so mark immediately (HIGHEST so the flag is set before
        // AchievementEvents' default-priority sidecar absorb/replay reads it).
        // During a session taint this still records the permanent flag, quietly.
        markGameModeFreePlay(player, player.gameMode.getGameModeForPlayer());
        // Everything above this line can only ever ADD Free Play. This is the one place that takes
        // the badge back OFF: the effect is infinite and saved on the player, so a run whose cause
        // has since gone away — custom content disabled, a config put back — used to carry the icon
        // for the life of the save and read, correctly enough, as "still stuck in Free Play".
        // Reconciling here means those saves heal themselves on the next login.
        RunIntegrity.reconcileFreePlayEffect(player);
        RunIntegrity.reconcileTestModeEffect(player);
        RunIntegrity.reconcileServerTestEffect(player);
    }

    /**
     * A player who leaves mid-prompt has nothing held for them any more: the action stays cancelled,
     * and a held world setting must not survive to be folded into some later prompt and applied.
     */
    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.isEndConquered()) return; // End → overworld portal, not a death
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (RunIntegrity.isCheated(player)) {
            RunIntegrity.applyFreePlayEffect(player); // death cleared the effect; re-apply
        }
        if (games.brennan.dungeonperks.perks.PerksGate.isTestWorld()) {
            RunIntegrity.applyTestModeEffect(player);
        }
        if (games.brennan.dungeontrain.cheat.ServerTest.isWorld()) {
            RunIntegrity.applyServerTestEffect(player);
        }
    }

    /**
     * Free Play is permanent for the run — block its removal by {@code /effect
     * clear}, milk, or any cure while the run is still Free Play. (Once a new
     * world clears the flag the effect isn't present to remove.)
     */
    @SubscribeEvent
    public static void onEffectRemove(MobEffectEvent.Remove event) {
        if (event.getEffect().is(ModMobEffects.SERVER_TEST.getId())) {
            // Server Test lasts as long as the world is a Server Test world: for good.
            if (event.getEntity() instanceof ServerPlayer && games.brennan.dungeontrain.cheat.ServerTest.isWorld()) {
                event.setCanceled(true);
            }
            return;
        }
        if (event.getEffect().is(ModMobEffects.TEST_MODE.getId())) {
            // Test mode lasts as long as the world is a perks test world.
            if (event.getEntity() instanceof ServerPlayer && games.brennan.dungeonperks.perks.PerksGate.isTestWorld()) {
                event.setCanceled(true);
            }
            return;
        }
        if (!event.getEffect().is(ModMobEffects.FREE_PLAY.getId())) return;
        if (event.getEntity() instanceof ServerPlayer player && RunIntegrity.isCheated(player)) {
            event.setCanceled(true);
        }
    }

    /** Say what a Live server does about cheats, and end a Creative left over from before it was Live. */
    private static void welcomeToLive(ServerPlayer player) {
        boolean bans = MultiplayerServerConfig.kicksBeforeBan() >= 0;
        player.sendSystemMessage(Component.translatable("chat.dungeontrain.live_server.title")
            .withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD)
            .append(Component.literal(" ").withStyle(s -> s.withBold(false)))
            .append(Component.translatable("chat.dungeontrain.live_server." + (bans ? "notice" : "notice_no_bans"))
                .withStyle(s -> s.withBold(false).withColor(ChatFormatting.WHITE))));
        if (isKeptOutOf(player, player.gameMode.getGameModeForPlayer())) player.setGameMode(GameType.SURVIVAL);
    }

    /** On a Live server, is this mode one the player must not be in? */
    private static boolean isKeptOutOf(ServerPlayer player, GameType mode) {
        return isFreePlayMode(player, mode) && !LiveServer.isHardcoreDeath(player.server.isHardcore(), mode);
    }

    /** Would this mode make the player's run Free Play? */
    private static boolean isFreePlayMode(ServerPlayer player, GameType mode) {
        // A dead player put into spectator to watch the party chose nothing.
        return isTaintingMode(mode) && !DeadSpectators.exemptFromFreePlay(DeadSpectators.is(player), mode);
    }

    private static void markGameModeFreePlay(ServerPlayer player, GameType mode) {
        // Dying on a hardcore Live server is no cheat: it must not cost the others their runs.
        if (LiveServer.isEnforcing() && LiveServer.isHardcoreDeath(player.server.isHardcore(), mode)) return;
        if (isFreePlayMode(player, mode)) {
            RunIntegrity.markCheated(player, Component.translatable(
                "chat.dungeontrain.free_play.cause.gamemode", mode.getLongDisplayName()));
        }
    }

    /** The two modes that make a run Free Play on their own. */
    private static boolean isTaintingMode(GameType mode) {
        return mode == GameType.CREATIVE || mode == GameType.SPECTATOR;
    }
}
