package games.brennan.dungeontrain.client.live;

import com.google.gson.JsonObject;
import games.brennan.dungeontrain.chat.ChatSpawn;
import games.brennan.dungeontrain.chat.LiveChatTexts;
import games.brennan.dungeontrain.client.chat.emoji.EmojiIndex;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.LiveChatPlantsPacket;
import games.brennan.dungeontrain.net.LiveChatSpawnPacket;
import games.brennan.dungeontrain.net.relay.LiveFeedClient;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.ChatLine;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.PlantNotices;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * The answers to emoji that put things on the streamer's train. A sender's message that is nothing else is held back
 * ({@link #held}) and they alone read what came of it ({@link #answer}); the streamer's client gets it as a notice
 * ({@link #onPage}) and keeps the relay told of who has to wait ({@link #tick}). Client thread only.
 */
public final class LiveChatPlants {

    private static final long REPORT_EVERY_MS = 30_000;
    /** Between two reports of a change, so a busy chat is one report a poll. */
    private static final long REPORT_GAP_MS = 2_000;
    private static final long MS_PER_TICK = 50;

    private static List<String> waiting = List.of();
    private static long snowmanAtMs;
    private static boolean changed = true;
    private static long lastReportMs;
    /** The room's relay answers emoji: its streamer's game has this too. */
    private static boolean answered;

    private LiveChatPlants() {}

    /** The server's word on this streamer's train. */
    public static void onServer(LiveChatPlantsPacket packet) {
        waiting = packet.waiting();
        snowmanAtMs = System.currentTimeMillis() + packet.snowmanTicks() * MS_PER_TICK;
        changed = true;
    }

    /** Every client tick in the room; {@code token} is this client's stream, null when it is not streaming. */
    static void tick(@Nullable String token) {
        if (token == null) {
            waiting = List.of(); // the server forgets them with the stream
            changed = true;
            return;
        }
        long now = System.currentTimeMillis();
        if (!reportDue(changed, now - lastReportMs)) return;
        lastReportMs = now;
        changed = false;
        LiveFeedClient.chatPlants(token, waiting, (int) Math.clamp(snowmanAtMs - now, 0, LiveFeedClient.SNOWMAN_EVERY_MS));
    }

    static boolean reportDue(boolean changed, long sinceMs) {
        return sinceMs >= (changed ? REPORT_GAP_MS : REPORT_EVERY_MS);
    }

    /** Out of the room. */
    static void forget() {
        answered = false;
    }

    static void onPage(PlantNotices page, boolean streaming) {
        answered = page.answered();
        if (!streaming) return;
        for (ChatLine line : page.plants()) {
            LiveChatSpawnPacket spawn = LiveChatSpawns.of(line);
            if (spawn != null) DungeonTrainNet.sendToServer(spawn);
        }
    }

    /** The thing {@code content} asks for in a room that answers, else null: an ordinary message. */
    @Nullable
    static ChatSpawn asked(String content) {
        return answered ? ChatSpawn.firstIn(content, EmojiIndex.get()::shortcode) : null;
    }

    /** Whether {@code content} is nothing but such emoji, so it need not be said in chat. */
    static boolean held(String content) {
        return answered && ChatSpawn.isOnly(content, EmojiIndex.get()::shortcode);
    }

    /** What the relay said of {@code spawn}, for its sender. {@code name} wrote it; it was {@code held} back from chat. */
    static void answer(LiveFeedClient.Result r, ChatSpawn spawn, String name, boolean held) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Component said = r.ok() ? said(r.body(), spawn) : null;
        if (said != null) {
            mc.gui.getChat().addMessage(said.copy().withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
        } else if (held) {
            // Posted as an ordinary message after all (the streamer's game went quiet), or not at all.
            mc.gui.getChat().addMessage(r.ok() ? Component.translatable("chat.type.text", name, spawn.emoji())
                : Component.translatable(LiveChatTexts.PLANT_KEY + "failed").withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC));
        }
    }

    /** The reply's {@code plant} in words, or null when there is none this build knows. */
    @Nullable
    static Component said(JsonObject body, ChatSpawn spawn) {
        if (!body.has("plant") || !body.get("plant").isJsonObject()) return null;
        JsonObject plant = body.getAsJsonObject("plant");
        String kind = plant.has("kind") && plant.get("kind").isJsonPrimitive() ? plant.get("kind").getAsString() : "";
        return switch (kind) {
            case "sent" -> LiveChatTexts.planted(spawn);
            case "wait" -> Component.translatable(LiveChatTexts.PLANT_KEY + (plant.has("own") ? "wait_own" : "wait"));
            case "snowman" -> LiveChatTexts.nextSnowman(LiveFeedClient.millis(plant, "waitMs"));
            case "full" -> Component.translatable(LiveChatTexts.PLANT_KEY + "full");
            default -> null;
        };
    }

    /** Send {@code content}; what comes of {@code spawn} is told to this player alone. */
    static java.util.concurrent.CompletableFuture<LiveFeedClient.Result> send(String base, UUID me, String name, String content,
                                                                             @Nullable String room, ChatSpawn spawn, boolean held) {
        var sent = LiveFeedClient.chatSendPlant(base, me, name, held ? spawn.emoji() : content, room, held);
        sent.thenAcceptAsync(r -> answer(r, spawn, name, held), Minecraft.getInstance());
        return sent;
    }
}
