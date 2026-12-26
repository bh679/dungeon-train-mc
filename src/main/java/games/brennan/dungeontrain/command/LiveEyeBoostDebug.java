package games.brennan.dungeontrain.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.ContainerContentsPool;
import games.brennan.dungeontrain.editor.ContainerContentsRoller;
import games.brennan.dungeontrain.editor.LootPrefabStore;
import games.brennan.dungeontrain.event.LiveEyeBoost;
import games.brennan.dungeontrain.event.LiveEyeLootResolver;
import games.brennan.dungeontrain.item.LiveHeadpiecePendingTag;
import games.brennan.dungeontrain.player.LiveStreamers;
import games.brennan.dungeontrain.player.ServerLiveStatus;
import games.brennan.dungeontrain.registry.ModItems;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * {@code /dungeontrain debug live-eye-boost status | sample <prefab> [rolls] | stream start|stop}: the Live
 * Eye boost ({@link LiveEyeBoost}) on a dev server. {@code sample} rolls a loot prefab through the real
 * roller on fresh carriage indices and logs how many slots came out a pending Live Eye
 * ({@code [DT-live-eye-boost]}). {@code stream} adds or drops a stand-in local streamer, so the live
 * answer flips the way a real stream would.
 */
final class LiveEyeBoostDebug {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final UUID FAKE_STREAMER = UUID.fromString("00000000-0000-0000-0000-00000000e1e1");
    private static final int DEFAULT_ROLLS = 2000;
    private static final int MAX_ROLLS = 20000;
    private static final int SLOTS = 27;
    /** Carriage indices far past any real train, so each sample gets its own boost snapshot. */
    private static final int SAMPLE_CARRIAGE_BASE = 50_000_000;
    private static int sampleRun;

    private LiveEyeBoostDebug() {}

    static LiteralArgumentBuilder<CommandSourceStack> node() {
        return Commands.literal("live-eye-boost")
            .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())))
            .then(Commands.literal("sample")
                .then(Commands.argument("prefab", StringArgumentType.string())
                    .executes(ctx -> sample(ctx.getSource(), StringArgumentType.getString(ctx, "prefab"), DEFAULT_ROLLS))
                    .then(Commands.argument("rolls", IntegerArgumentType.integer(1, MAX_ROLLS))
                        .executes(ctx -> sample(ctx.getSource(), StringArgumentType.getString(ctx, "prefab"),
                            IntegerArgumentType.getInteger(ctx, "rolls"))))))
            .then(Commands.literal("stream")
                .then(Commands.literal("start").executes(ctx -> stream(ctx.getSource(), true)))
                .then(Commands.literal("stop").executes(ctx -> stream(ctx.getSource(), false))));
    }

    private static int status(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        String line = "armed=" + LiveEyeBoost.isArmed() + " active=" + LiveEyeBoost.isActive()
            + " liveForEyes=" + ServerLiveStatus.isLiveForEyes(server)
            + " platformsOff=" + ServerLiveStatus.platformsOff()
            + " liveKeepChance=" + LiveEyeLootResolver.liveKeepChance();
        LOGGER.info("[DT-live-eye-boost] status {}", line);
        source.sendSuccess(() -> Component.literal("Live Eye boost: " + line), false);
        return 1;
    }

    private static int sample(CommandSourceStack source, String prefabId, int rolls) {
        Optional<LootPrefabStore.Data> loaded = LootPrefabStore.load(prefabId);
        if (loaded.isEmpty()) {
            source.sendFailure(Component.literal("Unknown loot prefab '" + prefabId + "'"));
            return 0;
        }
        ContainerContentsPool pool = loaded.get().pool();
        long seed = source.getLevel().getSeed();
        int carriage = SAMPLE_CARRIAGE_BASE + (sampleRun++) * MAX_ROLLS;
        int items = 0;
        int eyes = 0;
        int boostedEyes = 0;
        for (int i = 0; i < rolls; i++) {
            List<ItemStack> stacks = ContainerContentsRoller.rollStacks(pool, SLOTS, BlockPos.ZERO, seed,
                carriage + i, 0, false, source.registryAccess());
            for (ItemStack stack : stacks) {
                if (stack.isEmpty()) continue;
                items++;
                if (!stack.is(ModItems.LIVE_HEADPIECE.get()) || !LiveHeadpiecePendingTag.isPending(stack)) continue;
                eyes++;
                if (LiveHeadpiecePendingTag.isBoosted(stack)) boostedEyes++;
            }
        }
        double pct = items == 0 ? 0 : 100.0 * eyes / items;
        String line = String.format("prefab=%s chests=%d items=%d liveEyes=%d boostedStamped=%d perItem=%.2f%% active=%s",
            prefabId, rolls, items, eyes, boostedEyes, pct, LiveEyeBoost.isActive());
        LOGGER.info("[DT-live-eye-boost] sample {}", line);
        source.sendSuccess(() -> Component.literal(line), false);
        return eyes;
    }

    private static int stream(CommandSourceStack source, boolean start) {
        MinecraftServer server = source.getServer();
        boolean changed = start ? LiveStreamers.add(server, FAKE_STREAMER, "BoostTest")
            : LiveStreamers.clearIf(server, FAKE_STREAMER);
        LOGGER.info("[DT-live-eye-boost] stand-in stream {} (changed={})", start ? "started" : "stopped", changed);
        source.sendSuccess(() -> Component.literal("Stand-in stream " + (start ? "started" : "stopped")), false);
        return 1;
    }
}
