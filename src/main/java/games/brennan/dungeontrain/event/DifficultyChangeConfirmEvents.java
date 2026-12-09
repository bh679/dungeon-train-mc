package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.WorldSettingGate;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.ShowDifficultyConfirmPacket;
import games.brennan.dungeontrain.player.DifficultyPartition;
import games.brennan.dungeontrain.player.LoadoutStore;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.EditorWorldLayout;
import games.brennan.dungeontrain.mixin.DedicatedServerSettingsAccessor;
import games.brennan.dungeontrain.mixin.SettingsInvoker;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.dedicated.DedicatedServerProperties;
import net.minecraft.server.dedicated.DedicatedServerSettings;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.slf4j.Logger;

import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The one gate every difficulty change passes through. The rule: <b>a difficulty change never applies
 * to the run in progress</b>; it only takes effect for the next run ({@link DifficultyChangePolicy}).
 *
 * <ul>
 *   <li>Singleplayer host: the prompt offers "Save for next run" and "Abandon run &amp; restart now",
 *       both of which leave this world's difficulty alone. Only the Train Editor, which is not a run,
 *       still changes in place.</li>
 *   <li>LAN guests, and command blocks or functions on an integrated server: refused. Only the host
 *       makes the next world.</li>
 *   <li>Dedicated server: the change is <b>queued for the next restart</b> by writing it into
 *       {@code server.properties} ({@link #queueForRestart}); vanilla's {@code DedicatedServer#forceDifficulty}
 *       re-applies that value at boot. An op is asked first ("Change at next restart"); the console, a
 *       command block or a function queue at once.</li>
 * </ul>
 *
 * <p>Entry points, all routed through {@link #request} or {@link #onCommand}:
 * {@code ServerGamePacketListenerImplDifficultyMixin} (the Options-screen button), {@link CommandEvent}
 * ({@code /difficulty <level>}), and {@code WorldSettingGate#holdDifficulty} (anything that calls
 * {@code MinecraftServer#setDifficulty} directly, such as Essential's world panel).</p>
 *
 * <p>Why so strict: every change applied to a live world fires {@code DifficultyIsolationEvents}, and a
 * live difficulty switch used to bank and hand back a player's gear, a way for it to survive death.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class DifficultyChangeConfirmEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** The vanilla {@code server.properties} key for the difficulty. */
    private static final String PROPERTIES_KEY = "difficulty";

    /**
     * A difficulty change held per-player while its confirmation is open. {@code force} is the
     * origin's {@code MinecraftServer#setDifficulty} flag; {@code announce} marks the command path,
     * which owes the player the command's own success feedback once it finally runs.
     */
    private record Pending(Difficulty to, boolean force, boolean announce) {}

    private static final Map<UUID, Pending> PENDING = new ConcurrentHashMap<>();

    private DifficultyChangeConfirmEvents() {}

    /**
     * Decide what {@code player}'s request to change to {@code to} does, and do it.
     *
     * @param force    the {@code MinecraftServer#setDifficulty} force flag of the origin path
     * @param announce whether to echo the vanilla command success message once it commits
     * @return true when the caller must cancel the change (held, queued or refused), false to let it run
     */
    public static boolean request(ServerPlayer player, Difficulty to, boolean force, boolean announce) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return false;
        }
        DifficultyChangePolicy.Outcome outcome = DifficultyChangePolicy.decide(
            server.isDedicatedServer(), true, server.isSingleplayerOwner(player.getGameProfile()));
        if (outcome == DifficultyChangePolicy.Outcome.REFUSE) {
            player.sendSystemMessage(hostOnlyMessage());
            return true;
        }
        Difficulty from = server.getWorldData().getDifficulty();
        if (server instanceof DedicatedServer dedicated) {
            Difficulty queued = dedicated.getProperties().difficulty;
            if (to == queued) {
                return true; // already what the next restart brings: nothing to ask or change
            }
            if (to == from) {
                // Taking back a queued change costs nothing, so it needs no warning.
                player.sendSystemMessage(queueForRestart(server, to));
                return true;
            }
        } else if (from == to) {
            return false;
        }
        // A test world keeps one profile whatever the difficulty, so there is no swap to warn about.
        boolean isolated = DungeonTrainConfig.getDifficultyIsolatedStash()
            && !games.brennan.dungeontrain.perks.PerksGate.isTestWorld();
        boolean targetEmpty = isolated && !LoadoutStore.has(player.getUUID(), DifficultyPartition.keyFor(to));
        PENDING.put(player.getUUID(), new Pending(to, force, announce));
        DungeonTrainNet.sendTo(player, new ShowDifficultyConfirmPacket(from, to, targetEmpty, isolated));
        return true;
    }

    @SubscribeEvent
    public static void onCommand(CommandEvent event) {
        CommandSourceStack source = event.getParseResults().getContext().getSource();
        Difficulty to = targetOf(event.getParseResults().getReader().getString());
        if (to == null) return;     // not `/difficulty <level>` (a bare query changes nothing)
        if (event.getParseResults().getReader().canRead() || !event.getParseResults().getExceptions().isEmpty()) {
            return;                 // didn't parse (no permission, typo): vanilla answers it
        }
        ServerPlayer player = source.getPlayer();
        if (player != null) {
            if (request(player, to, true, true)) {
                event.setCanceled(true);
            }
            return;
        }
        // Console, command block or function: no one to ask.
        MinecraftServer server = source.getServer();
        event.setCanceled(true);
        if (DifficultyChangePolicy.decide(server.isDedicatedServer(), false, false)
                == DifficultyChangePolicy.Outcome.QUEUE_RESTART) {
            Component message = queueForRestart(server, to);
            source.sendSuccess(() -> message, true);
        } else {
            source.sendFailure(hostOnlyMessage());
        }
    }

    /**
     * The difficulty {@code raw} sets, or null when it isn't a {@code /difficulty <level>}. Parsed
     * off the raw string rather than the Brigadier tree so aliases and the namespaced
     * {@code minecraft:difficulty} form are handled uniformly — the same reasoning as
     * {@code CommandAllowlist}.
     */
    private static Difficulty targetOf(String raw) {
        String[] parts = raw.trim().toLowerCase(Locale.ROOT).split("\\s+");
        if (parts.length < 2) return null;
        String root = parts[0].startsWith("/") ? parts[0].substring(1) : parts[0];
        if (!root.equals("difficulty") && !root.equals("minecraft:difficulty")) return null;
        return Difficulty.byName(parts[1]);
    }

    /** Called from {@code DifficultyConfirmResponsePacket} on the server thread. */
    public static void onConfirmResponse(ServerPlayer player, boolean confirmed) {
        Pending pending = PENDING.remove(player.getUUID());
        if (pending == null) return;
        if (!confirmed) return; // backed out, or saved for the next run: the difficulty stayed as it was
        MinecraftServer server = player.getServer();
        if (server == null) return;
        if (server.isDedicatedServer()) {
            // "Change at next restart".
            player.sendSystemMessage(queueForRestart(server, pending.to()));
            return;
        }
        if (!EditorWorldLayout.isEditorWorld(player.level())) {
            // A run world never offers an in-place change; a client that sends one anyway is refused.
            LOGGER.warn("[DungeonTrain] Refused an in-place difficulty change from {} in a run world",
                player.getName().getString());
            return;
        }
        // The Train Editor, not a run: change in place. Applied with the world-setting gate open, or
        // MinecraftServerWorldSettingsMixin would hold this confirmed change and ask a second time.
        WorldSettingGate.applying(() -> server.setDifficulty(pending.to(), pending.force()));
        if (pending.announce() && server.getWorldData().getDifficulty() == pending.to()) {
            player.createCommandSourceStack().sendSuccess(
                () -> Component.translatable("commands.difficulty.success", pending.to().getDisplayName()), true);
        }
    }

    /**
     * Queue {@code to} for a dedicated server's next restart: write it into {@code server.properties},
     * in memory and on disk (through the settings holder, so a later vanilla save of the properties
     * keeps it). The live world keeps its difficulty. Choosing the live difficulty takes a queued
     * change back. Does nothing on an integrated server.
     *
     * @return the line to show whoever asked
     */
    public static Component queueForRestart(MinecraftServer server, Difficulty to) {
        Difficulty live = server.getWorldData().getDifficulty();
        if (server instanceof DedicatedServer dedicated) {
            DedicatedServerSettings settings = ((DedicatedServerSettingsAccessor) dedicated).dungeontrain$settings();
            settings.update(properties -> {
                SettingsInvoker invoker = (SettingsInvoker) (Object) properties;
                Properties raw = invoker.dungeontrain$cloneProperties();
                raw.setProperty(PROPERTIES_KEY, to.getKey());
                return (DedicatedServerProperties) invoker.dungeontrain$reload(server.registryAccess(), raw);
            });
            LOGGER.info("[DungeonTrain] Difficulty {} queued for the next restart (live: {})",
                to.getKey(), live.getKey());
        }
        return to == live
            ? Component.translatable("chat.dungeontrain.difficulty_queue_cancelled", to.getDisplayName())
                .withStyle(ChatFormatting.YELLOW)
            : Component.translatable("chat.dungeontrain.difficulty_queued_restart", to.getDisplayName())
                .withStyle(ChatFormatting.YELLOW);
    }

    private static Component hostOnlyMessage() {
        return Component.translatable("chat.dungeontrain.difficulty_host_only").withStyle(ChatFormatting.YELLOW);
    }

    /** A player who logs out mid-prompt has nothing held for them. */
    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING.remove(event.getEntity().getUUID());
    }
}
