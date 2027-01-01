package games.brennan.dungeontrain.event;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.ActionReach;
import games.brennan.dungeontrain.cheat.EditorContentIntegrity;
import games.brennan.dungeontrain.cheat.LiveServer;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.compat.EnderChestLockBridge;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.ShowCustomContentPromptPacket;
import games.brennan.dungeontrain.world.CustomContentChoice;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.slf4j.Logger;

/**
 * The join-time half of the custom Train Editor content feature: ask once per
 * world whether to keep the content (and run in Free Play) or disable it, and
 * apply the answer.
 *
 * <p><b>The fallback, not the main path.</b> Singleplayer normally answers this
 * before the world exists — {@code CustomContentGate} asks on New World and on
 * reboard, and {@code EditorContentIntegrity.onOverworldLoad} commits the answer
 * ahead of worldgen — so a world reaching login still {@link CustomContentChoice#UNSET}
 * means one of the routes that can't be asked earlier: a multiplayer join, a
 * world made through the vanilla world list, or a save from before the gate
 * existed. Those still get the question here. Until it is answered the content
 * stays off and the run is Live: Free Play is something a player opts into.</p>
 *
 * <p>Runs at {@link EventPriority#LOW} so the Free Play notices in
 * {@code CheatDetectionEvents.onLogin} (HIGHEST) have already been sent — the
 * prompt is the last thing the player sees, and it reads as a response to those
 * lines rather than competing with them.</p>
 *
 * <p>The prompt is skipped entirely when the run is already Free Play for some other reason
 * ({@link RunIntegrity#isFreePlayApartFromCustomContent}) — creative mode, a cheat mod, a retuned
 * config. Its question is a trade ("keep your designs and run as Free Play, or drop them and keep
 * your stats") and that trade is already spent, so the content stays off and chat says how to turn
 * it on. The world choice stays {@link CustomContentChoice#UNSET}: it is permanent
 * and world-wide, so a clean run still gets to answer it properly.</p>
 *
 * <p>The decision is per-world, not per-player, and it is the host's or an operator's to make
 * ({@link ActionReach#answersForWorld(ServerPlayer)}): it changes the train for everyone, and
 * keeping the content makes the world Free Play for good. A guest is never asked. On a shared server
 * every such player who joins while the world is {@link CustomContentChoice#UNSET} is prompted,
 * the first answer to arrive wins, and any later answer is reported back rather
 * than applied — otherwise two players answering differently would flip the
 * content back and forth mid-session.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class CustomContentPromptEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The one-click way back, offered in every notice this class sends. */
    private static final String COMMAND_ON = "/customcontent on";
    private static final String COMMAND_OFF = "/customcontent off";

    private CustomContentPromptEvents() {}

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!EditorContentIntegrity.hasCustomContent()) return;

        CustomContentChoice choice = EditorContentIntegrity.choice();
        if (!choice.isAnswered()) {
            if (LiveServer.isEnforcing()) {
                // A Live server keeps it off, so there is nothing to ask. Typing the command warns.
                sendDisabledNotice(player);
                return;
            }
            // Nobody has answered for this world, so the content is off and the run is Live — Free
            // Play is never the default. The prompt offers the player their designs.
            if (RunIntegrity.isFreePlayApartFromCustomContent(player)) {
                // The prompt's whole question is "play your designs as Free Play, or keep the
                // built-in ones and your stats". This run is Free Play regardless — creative mode, a
                // cheat mod, a retuned config — so the modal would only be in the way. Say how to
                // turn the designs on instead.
                //
                // The world choice stays UNSET on purpose: it is permanent and world-wide, and the
                // player hasn't answered it. Opening this world in a clean run still asks properly.
                LOGGER.info("[DungeonTrain] Skipping the custom content prompt for {} — run is "
                        + "already Free Play for another reason; content ({}) stays off, choice stays UNSET.",
                    player.getName().getString(), packageSummary());
                sendDisabledNotice(player);
                return;
            }
            if (!ActionReach.answersForWorld(player)) {
                LOGGER.info("[DungeonTrain] Not asking {} about custom content: only the host or an operator decides.",
                    player.getName().getString());
                sendDisabledNotice(player);
                return;
            }
            // Un-answered: the window is the whole message. No chat lines here — the player gets
            // the popup and hears from chat only once they've chosen.
            LOGGER.info("[DungeonTrain] Asking {} about custom content ({}) — world choice is UNSET.",
                player.getName().getString(), packageSummary());
            DungeonTrainNet.sendTo(player,
                new ShowCustomContentPromptPacket(packageSummary()));
            return;
        }
        if (choice.suppressesContent()) {
            // Content is installed but this world has turned it off — say so, quietly, so a player
            // wondering where their builds went isn't left guessing.
            LOGGER.info("[DungeonTrain] Custom content is disabled for this world; {} joined clean.",
                player.getName().getString());
            sendDisabledNotice(player);
            return;
        }

        if (!EditorContentIntegrity.isSessionFreePlay()) {
            // The dev waiver is on for this world (DEV_IGNORE on a dev build): content loads, the
            // run counts, and there is nothing to ask or to badge.
            LOGGER.info("[DungeonTrain] Custom content is on and dev-ignored for this world; {} joined Live.",
                player.getName().getString());
            return;
        }

        RunIntegrity.applyFreePlayEffect(player);
        // Already answered "keep it" on a previous join — re-state why the run is Free Play, the
        // same way the AIS and cheat-mod taints re-explain themselves at every login.
        sendFreePlayNotice(player);
    }

    /**
     * Server-side handler for {@code CustomContentChoicePacket}. Idempotent per world: once the
     * choice is set, a second answer only reports what is already in force.
     */
    public static void onChoice(ServerPlayer player, CustomContentChoice answer) {
        LOGGER.info("[DungeonTrain] {} answered the custom content prompt: {}",
            player.getName().getString(), answer);
        if (!EditorContentIntegrity.hasCustomContent()) return; // content vanished mid-prompt
        if (!answer.isAnswered()) return; // UNSET can't come from the prompt; ignore a bad payload
        if (!ActionReach.answersForWorld(player)) {
            // Never prompted, so only a changed client (or someone de-opped mid-prompt) sends this.
            LOGGER.info("[DungeonTrain] Ignored it: only the host or an operator decides for this world.");
            return;
        }

        if (LiveServer.isEnforcing() && !answer.suppressesContent()) {
            CheatDetectionEvents.askLive(player, COMMAND_ON);
            return;
        }

        CustomContentChoice existing = EditorContentIntegrity.choice();
        if (existing.isAnswered()) {
            player.sendSystemMessage(Component.translatable(
                    existing.suppressesContent()
                        ? "chat.dungeontrain.custom_content.already_disabled"
                        : "chat.dungeontrain.custom_content.already_kept")
                .withStyle(ChatFormatting.GRAY));
            return;
        }

        CustomContentChoice choice = answer;
        if (answer.exemptsFreePlay() && !DungeonTrain.isDevBuild()) {
            // The dev answer only exists on dev builds; a release server records the nearest real
            // answer rather than a waiver it will never honour.
            LOGGER.info("[DungeonTrain] {} sent the dev answer to a release build — recording ALLOW.",
                player.getName().getString());
            choice = CustomContentChoice.ALLOW;
        }
        EditorContentIntegrity.setWorldChoice(player.getServer(), choice);
        onChoiceApplied(player.getServer());

        // Now — and only now — chat explains itself: keeping the content means Free Play, so say
        // what that costs. Turning it off changes the world for everybody, so everybody hears.
        // The dev waiver gets one quiet line: content on, run counts.
        if (choice.exemptsFreePlay()) {
            player.sendSystemMessage(Component.translatable("chat.dungeontrain.custom_content.dev_ignored")
                .withStyle(ChatFormatting.GRAY));
        } else if (choice.suppressesContent()) {
            broadcast(player, Component.translatable("chat.dungeontrain.custom_content.now_disabled",
                    player.getName().getString())
                .withStyle(ChatFormatting.GRAY));
        } else {
            sendFreePlayNotice(player);
        }
    }

    /**
     * Settle everyone's Free Play state after this world's content choice changed — from the
     * prompt or from {@code /customcontent}.
     *
     * <p>Turning the content on makes the world Free Play for good; turning it off changes what loads
     * and nothing else ({@link games.brennan.dungeontrain.cheat.EditorContentIntegrity#isWorldFreePlay}).
     * The one way the badge comes off here is the dev answer, which waives Free Play before the world
     * was ever marked.</p>
     *
     * <p>Per-world decision, so it runs for every online player, not just whoever answered.</p>
     */
    public static void onChoiceApplied(MinecraftServer server) {
        if (server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            RunIntegrity.reconcileFreePlayEffect(p);
            // The Ender Chest slot is derived from isCheated, but the live chest only follows on a
            // refresh — the same call CheatDetectionEvents makes when a run trips Free Play. No-op
            // when the slot is unchanged.
            EnderChestLockBridge.engage(p);
        }
    }

    /** Content is installed but off for this world, with the one-click way to turn it on. */
    private static void sendDisabledNotice(ServerPlayer player) {
        MutableComponent line = Component.translatable("chat.dungeontrain.custom_content.disabled")
            .withStyle(ChatFormatting.GRAY);
        // No link for a guest: the command behind it isn't theirs to run.
        player.sendSystemMessage(!ActionReach.answersForWorld(player) ? line : line
            .append(Component.literal(" "))
            .append(fixLink("chat.dungeontrain.custom_content.enable_link", COMMAND_ON)));
    }

    /**
     * The Free Play explanation for an active-content world: the shared notice
     * ({@link RunIntegrity#sendFreePlayNotice}) plus which packages are responsible and the
     * command that turns them off (the world stays Free Play). Same shape as the AIS notice in {@code CheatDetectionEvents}.
     */
    private static void sendFreePlayNotice(ServerPlayer player) {
        RunIntegrity.applyFreePlayEffect(player);
        RunIntegrity.sendFreePlayNotice(player,
            Component.translatable("chat.dungeontrain.free_play.cause.custom_content"));
        sendPackagesNotice(player);
    }

    /**
     * Which packages are loading, and the one-click way to turn them off — without the Free Play
     * title. Used on its own when the run is Free Play for some other reason and has already been
     * titled for it; repeating the banner would just say the same thing twice.
     */
    private static void sendPackagesNotice(ServerPlayer player) {
        player.sendSystemMessage(Component.translatable(
                "chat.dungeontrain.custom_content.packages", packageSummary())
            .withStyle(ChatFormatting.GRAY));
        if (!ActionReach.answersForWorld(player)) return;
        player.sendSystemMessage(fixLink("chat.dungeontrain.custom_content.disable_link", COMMAND_OFF));
    }

    /** A clickable, underlined aqua command line — the affordance {@code /fixaisconfig} established. */
    private static Component fixLink(String translationKey, String command) {
        return Component.translatable(translationKey)
            .withStyle(style -> style
                .withColor(ChatFormatting.AQUA)
                .withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(command))));
    }

    /** Comma-joined names of the packages holding content, for the prompt and the notices. */
    public static String packageSummary() {
        return String.join(", ", EditorContentIntegrity.contentPackageNames());
    }

    /** Tell everyone — the flip changes the world for all of them, not just whoever clicked. */
    private static void broadcast(ServerPlayer origin, Component message) {
        if (origin.getServer() == null) {
            origin.sendSystemMessage(message);
            return;
        }
        for (ServerPlayer p : origin.getServer().getPlayerList().getPlayers()) {
            p.sendSystemMessage(message);
        }
    }
}
