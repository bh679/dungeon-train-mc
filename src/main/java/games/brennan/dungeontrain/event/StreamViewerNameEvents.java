package games.brennan.dungeontrain.event;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.narrative.AinBackerOverlay;
import games.brennan.dungeontrain.net.relay.LiveFeedClient;
import games.brennan.dungeontrain.player.ServerLiveStatus;
import games.brennan.dungeontrain.player.StreamViewerNames;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.trading.MerchantOffer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Live Eye viewers turn up in the game they are watching.
 *
 * <p>While somebody on this server is live, the server reads their stream's chat. A mob that got a made-up
 * name ({@link GeneratedMobNames}) and comes near the streamer has an even chance of carrying a viewer's
 * name instead, each viewer at most once a stream. Item names and descriptions may use the viewers wherever
 * they use a person's name ({@link AinBackerOverlay#setStreamViewers}).</p>
 *
 * <p>The roll waits until the mob is near the streamer, so a name isn't spent on a mob nobody sees, and
 * until there is a viewer left to name it after. Everything runs on the server thread but the HTTP call.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class StreamViewerNameEvents {

    /** Marks a mob carrying a viewer's name, so the name never leaves this world ({@link #stripViewerName}). */
    public static final String VIEWER_NAME_TAG = "dungeontrain_viewer_name";

    static final float VIEWER_NAME_CHANCE = 0.5f;
    static final double NEAR_STREAMER_BLOCKS = 48;
    private static final int SCAN_TICKS = 20;
    private static final int POLL_TICKS = 100;
    /** Logging back in within this long carries on the same stream. */
    static final long RELOG_MS = 10 * 60_000L;

    private static final Logger LOGGER = LogUtils.getLogger();

    /** One player's stream. {@code pausedAtMs} is 0 while it runs. */
    private static final class Stream {
        final StreamViewerNames viewers;
        long pausedAtMs;
        long cursor = -1;
        @Nullable String room;
        boolean polling;
        /** The streamer has Live Chat switched off, so their viewers stay out of the game too. */
        boolean chatOff;

        Stream(String streamer) {
            viewers = new StreamViewerNames(streamer);
        }

        boolean active() {
            return pausedAtMs == 0 && !chatOff;
        }
    }

    private static final Map<UUID, Stream> STREAMS = new HashMap<>();

    private StreamViewerNameEvents() {}

    /** {@code player} went live: a new stream, or the one they just logged out of. */
    static void onStreamStarted(ServerPlayer player) {
        UUID id = player.getUUID();
        Stream old = STREAMS.get(id);
        if (old != null && resumes(old.pausedAtMs, System.currentTimeMillis())) {
            old.pausedAtMs = 0;
            old.cursor = -1;
        } else {
            STREAMS.put(id, new Stream(player.getGameProfile().getName()));
        }
        // The relay says which room their chat is; a stale answer would read another streamer's.
        MinecraftServer server = player.getServer();
        if (server != null) ServerLiveStatus.refresh(server, () -> {});
        updateItemNames();
    }

    /** {@code loggedOut}: their stream carries on if they come straight back. */
    static void onStreamEnded(UUID player, boolean loggedOut) {
        Stream stream = STREAMS.get(player);
        if (stream == null) return;
        if (loggedOut) {
            stream.pausedAtMs = System.currentTimeMillis();
        } else {
            STREAMS.remove(player);
        }
        updateItemNames();
    }

    /** Pure, for the tests. */
    static boolean resumes(long pausedAtMs, long nowMs) {
        return pausedAtMs > 0 && nowMs - pausedAtMs <= RELOG_MS;
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (STREAMS.isEmpty()) return;
        MinecraftServer server = event.getServer();
        int tick = server.getTickCount();
        if (tick % SCAN_TICKS == 0) nameMobs(server);
        if (tick % POLL_TICKS == 0) {
            STREAMS.forEach((id, stream) -> {
                if (stream.pausedAtMs == 0) poll(server, id, stream);
            });
        }
    }

    /** A paused stream outlives its server: in singleplayer, logging out stops it. */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        long now = System.currentTimeMillis();
        STREAMS.values().removeIf(s -> s.pausedAtMs > 0 && !resumes(s.pausedAtMs, now));
        STREAMS.values().forEach(s -> {
            if (s.pausedAtMs == 0) s.pausedAtMs = now;
            s.polling = false;
        });
        GeneratedMobNames.clear();
        updateItemNames();
    }

    // ---- the chat ----

    private static void poll(MinecraftServer server, UUID id, Stream stream) {
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (stream.polling || player == null) return;
        String room = ServerLiveStatus.isSecondStreamer(server, player.getGameProfile().getName())
            ? LiveFeedClient.CHANNEL_SECOND : null;
        if (!Objects.equals(room, stream.room)) {
            stream.room = room;
            stream.cursor = -1; // each room counts its own lines
        }
        stream.polling = true;
        LiveFeedClient.chat(DungeonTrain.relayBaseUrl(), stream.cursor, room).whenComplete((result, error) ->
            server.execute(() -> {
                stream.polling = false;
                if (error != null || result == null || !result.ok()) return; // asked again next time
                if (STREAMS.get(id) == stream && stream.pausedAtMs == 0) accept(stream, result);
            }));
    }

    private static void accept(Stream stream, LiveFeedClient.Result result) {
        LiveFeedClient.ChatPage page = LiveFeedClient.parseChat(result);
        if (page.seq() < 0) return;
        stream.cursor = page.seq();
        boolean off = chatOff(result.body());
        boolean toggled = off != stream.chatOff;
        stream.chatOff = off;
        boolean changed = !off && stream.viewers.accept(page.lines(), page.deleted());
        if (toggled || changed) updateItemNames();
    }

    /** The page's {@code chat: false}: this room's streamer is live with Live Chat off. */
    static boolean chatOff(@Nullable JsonObject body) {
        return body != null && body.has("chat") && body.get("chat").isJsonPrimitive() && !body.get("chat").getAsBoolean();
    }

    private static void updateItemNames() {
        AinBackerOverlay.setStreamViewers(STREAMS.values().stream()
            .filter(Stream::active)
            .flatMap(s -> s.viewers.names().stream())
            .distinct()
            .toList());
    }

    // ---- mobs ----

    private static void nameMobs(MinecraftServer server) {
        STREAMS.forEach((id, stream) -> {
            ServerPlayer streamer = server.getPlayerList().getPlayer(id);
            if (streamer == null || !stream.active() || !stream.viewers.hasNameForMob()) return;
            GeneratedMobNames.snapshot().forEach((mob, madeUp) -> {
                if (mob.level() == streamer.level() && mob.closerThan(streamer, NEAR_STREAMER_BLOCKS)) {
                    roll(mob, madeUp, stream.viewers);
                }
            });
        });
    }

    private static void roll(Mob mob, Component madeUp, StreamViewerNames viewers) {
        if (!viewers.hasNameForMob()) return; // it waits for the next viewer
        if (mob instanceof AbstractVillager trader && trader.isTrading()) return; // not under an open trade
        GeneratedMobNames.forget(mob);
        // An echo, a body or a player with a name tag has renamed it since.
        if (!mob.isAlive() || !madeUp.equals(mob.getCustomName())) return;
        if (!viewerWins(mob.getRandom().nextFloat())) return;
        viewers.takeForMob().ifPresent(viewer -> rename(mob, madeUp, viewer));
    }

    /** Pure, for the tests. */
    static boolean viewerWins(float roll) {
        return roll < VIEWER_NAME_CHANCE;
    }

    private static void rename(Mob mob, Component madeUp, String viewer) {
        mob.setCustomName(Component.literal(viewer).withStyle(madeUp.getStyle()));
        mob.addTag(VIEWER_NAME_TAG);
        if (mob instanceof AbstractVillager trader) {
            for (MerchantOffer offer : trader.getOffers()) renameMaker(offer, madeUp.getString(), viewer);
        }
        LOGGER.debug("[DungeonTrain] named a {} after a viewer", mob.getType().getDescriptionId());
    }

    /** A trade's description says who made the item: the villager, under the name they had then. */
    private static void renameMaker(MerchantOffer offer, String from, String to) {
        ItemLore lore = offer.getResult().get(DataComponents.LORE);
        if (lore == null) return;
        List<Component> lines = lore.lines().stream().map(line -> renamed(line, from, to)).toList();
        if (!lines.equals(lore.lines())) offer.getResult().set(DataComponents.LORE, new ItemLore(lines));
    }

    /** {@code line} with the whole name {@code from} replaced; the same line when it isn't there. */
    static Component renamed(Component line, String from, String to) {
        String text = line.getString();
        String swapped = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(from) + "(?![\\p{L}\\p{N}])")
            .matcher(text).replaceAll(Matcher.quoteReplacement(to));
        return swapped.equals(text) ? line : Component.literal(swapped).withStyle(line.getStyle());
    }

    // ---- shared and saved carriages ----

    /** Take a viewer's name off saved entity NBT and its passengers: it belongs to this stream, not to a build. */
    public static void stripViewerName(CompoundTag nbt) {
        ListTag tags = nbt.getList("Tags", Tag.TAG_STRING);
        if (tags.removeIf(t -> VIEWER_NAME_TAG.equals(t.getAsString()))) {
            nbt.remove("CustomName");
            nbt.remove("CustomNameVisible");
            if (tags.isEmpty()) nbt.remove("Tags");
        }
        ListTag passengers = nbt.getList("Passengers", Tag.TAG_COMPOUND);
        for (int i = 0; i < passengers.size(); i++) stripViewerName(passengers.getCompound(i));
    }
}
