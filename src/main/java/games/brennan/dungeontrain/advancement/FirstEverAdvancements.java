package games.brennan.dungeontrain.advancement;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.discord.MilestoneAdvancementReporter;
import games.brennan.dungeontrain.net.relay.AdvancementFirstClient;
import games.brennan.dungeontrain.player.DifficultyPartition;
import net.minecraft.ChatFormatting;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

/**
 * "You're the first passenger ever to earn this." On a genuine, clean earn of any Dungeon Train
 * advancement outside the editor tab, the relay is asked whether anyone has ever earned it before
 * ({@link AdvancementFirstClient}); when the answer is no, the player hears so in chat and the
 * passenger log gets the milestone-style announcement — framed photo, toast, Brennan's @-mention —
 * under a "first ever" title.
 *
 * <p>All-time and relay-decided: a local store cannot know about other players, and the relay seeds
 * its record book from everything already earned before this existed, so only a true first is ever
 * announced. Relay unreachable → nothing (never a false first).</p>
 *
 * <p>Free Play → never claimed, never celebrated, but <em>reported</em>
 * ({@link AdvancementFirstClient#reportFreePlay}). Discord posts every earn, Free Play included, and
 * the relay infers records for earns nobody claimed from those posts; the report is what stops a
 * granted advancement from becoming the record (Roseodil's "It's Not That Simple", 2026-09-06).</p>
 */
public final class FirstEverAdvancements {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String CHAT_KEY = "chat.dungeontrain.first_ever";

    private FirstEverAdvancements() {}

    /** Does this id take part? Every {@code dungeontrain:*} advancement, the Secrete Menu included, but not the editor tab. */
    public static boolean eligible(ResourceLocation id) {
        return DungeonTrain.MOD_ID.equals(id.getNamespace()) && !id.getPath().startsWith("editor/");
    }

    /**
     * Server thread, from a genuine earn of a derived grant that makes no record because the profile
     * holds advancements on trust ({@link CompletionistAdvancement#heldOnTrust}): reported to the
     * relay for review instead of claimed ({@link AdvancementFirstClient#reportUnverified}).
     */
    public static void onUnverifiedEarn(ServerPlayer player, AdvancementHolder advancement, int onTrust) {
        ResourceLocation id = advancement.id();
        if (!eligible(id) || onTrust <= 0) return;
        if (!DungeonTrainConfig.isWorldInfoToRelay()) return;
        if (RunIntegrity.isOffRecord(player)) return;            // onEarn's Free Play report covers it
        AdvancementFirstClient.reportUnverified(player.getUUID(), player.getGameProfile().getName(), id.toString(),
            DifficultyPartition.keyFor(player.level()), onTrust);
    }

    /**
     * Server thread, from a genuine (non-replay) earn. Cheap when the earn cannot be a first.
     *
     * @param burrito the Everything Burrito's recorded play time when this earn is the burrito, else null —
     *                sent on the claim for the relay's fastest-burrito board
     * @param challengeTicks this life's ticks aboard when this earn is The Challenge, else 0 — sent on
     *                the claim for the relay's fastest-challenge board
     */
    public static void onEarn(ServerPlayer player, AdvancementHolder advancement, BurritoClock.Completion burrito,
                              long challengeTicks) {
        ResourceLocation id = advancement.id();
        if (!eligible(id)) return;
        if (!DungeonTrainConfig.isWorldInfoToRelay()) return;   // the relay is what knows; no relay, no firsts
        if (RunIntegrity.isOffRecord(player)) {                  // Free Play earns are not feats
            AdvancementFirstClient.reportFreePlay(player.getUUID(), id.toString());
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) return;
        String name = player.getGameProfile().getName();
        // The real vanilla difficulty, isolation on or off: the relay's per-difficulty stats ride
        // on this claim, and a Hard earn is a Hard earn whether or not the profiles are split.
        String difficulty = DifficultyPartition.keyFor(player.level());
        AdvancementFirstClient.claim(player.getUUID(), name, id.toString(), difficulty, burrito, challengeTicks, answer -> {
            if (!answer.first()) return;
            server.execute(() -> celebrate(server, player, advancement));
        });
    }

    /** Back on the server thread with a confirmed first: tell the player, then the passenger log. */
    private static void celebrate(MinecraftServer server, ServerPlayer earner, AdvancementHolder advancement) {
        ServerPlayer player = server.getPlayerList().getPlayer(earner.getUUID());
        if (player == null) return;                            // logged out while the relay answered
        Component title = MilestoneAdvancementReporter.advancementTitle(advancement);
        player.sendSystemMessage(Component.translatable(CHAT_KEY, title).withStyle(ChatFormatting.GOLD));
        LOGGER.info("[DungeonTrain] {} is the first ever to earn {}.", player.getGameProfile().getName(),
                advancement.id());
        MilestoneAdvancementReporter.announceFirstEver(player, advancement);
    }
}
