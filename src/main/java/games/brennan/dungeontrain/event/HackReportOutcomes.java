package games.brennan.dungeontrain.event;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.hack.HackContainerCheck;
import games.brennan.dungeontrain.hack.HackOutcome;
import games.brennan.dungeontrain.hack.HackPolicyLink;
import games.brennan.dungeontrain.hack.HackReports;
import games.brennan.dungeontrain.hack.HackVerified;
import games.brennan.dungeontrain.net.relay.RelayOutbox;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Brings Brennan's decisions on a player's hack reports back to them: on login and every
 * {@link #POLL_TICKS} while online, asks the relay's {@code /hacks/outcomes} for undelivered ones, says each in
 * chat once, and acks it. A "keep" decision marks the reported item {@link HackVerified} wherever it sits in the
 * player's inventory or ender chest, so its hacked label turns green "Hacked, Verified".
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class HackReportOutcomes {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String OUTCOMES_PATH = "/hacks/outcomes";
    static final String ACK_PATH = "/hacks/outcomes/ack";
    /** Five minutes. */
    static final int POLL_TICKS = 20 * 60 * 5;

    private static final HttpClient HTTP = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(8))
        .build();

    private static int ticks;

    private HackReportOutcomes() {}

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) poll(player);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (++ticks < POLL_TICKS) return;
        ticks = 0;
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) poll(player);
    }

    public static void poll(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        UUID uuid = player.getUUID();
        try {
            String url = DungeonTrain.relayBaseUrl() + OUTCOMES_PATH + "?uuid="
                + URLEncoder.encode(uuid.toString().replace("-", ""), StandardCharsets.UTF_8);
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "application/json")
                .GET()
                .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofString()).whenComplete((resp, err) -> {
                if (err != null || resp == null || resp.statusCode() / 100 != 2) return;
                List<HackOutcome> outcomes;
                try {
                    if (!HackOutcome.isReply(resp.body())) return;
                    HackReports.markRelayLive();
                    outcomes = HackOutcome.parse(resp.body());
                } catch (RuntimeException ex) {
                    LOGGER.debug("[DungeonTrain] hack outcomes parse failed: {}", ex.toString());
                    return;
                }
                server.execute(() -> {
                    ServerPlayer online = server.getPlayerList().getPlayer(uuid);
                    if (online == null) return;
                    HackReports.offerHeld(online);
                    if (!outcomes.isEmpty()) deliver(online, outcomes);
                });
            });
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] hack outcomes request failed to start: {}", t.toString());
        }
    }

    static void deliver(ServerPlayer player, List<HackOutcome> outcomes) {
        JsonArray ids = new JsonArray();
        for (HackOutcome o : outcomes) {
            int marked = o.keep() ? markVerified(player, o) : 0;
            String key = o.keep() ? "chat.dungeontrain.hack_report.outcome_keep" : "chat.dungeontrain.hack_report.outcome_reviewed";
            player.sendSystemMessage(Component.translatable(key).withStyle(o.keep() ? ChatFormatting.GREEN : ChatFormatting.GRAY)
                .append(" ").append(HackPolicyLink.link()));
            LOGGER.info("[DungeonTrain] Hack report outcome {} ({}) for {}; {} item(s) marked verified",
                o.id(), o.decision(), player.getGameProfile().getName(), marked);
            ids.add(o.id());
        }
        JsonObject ack = new JsonObject();
        ack.addProperty("uuid", player.getUUID().toString().replace("-", ""));
        ack.add("ids", ids);
        RelayOutbox.get().enqueue(ACK_PATH, ack.toString());
    }

    /**
     * Mark every stack in the inventory and ender chest whose fingerprint matches, inside shulker boxes, bundles
     * and backpacks too (a reported box's contents were reported one by one). Returns how many.
     */
    static int markVerified(ServerPlayer player, HackOutcome o) {
        if (o.fingerprint().isEmpty()) return 0;
        return mark(player.getInventory(), o) + mark(player.getEnderChestInventory(), o);
    }

    private static int mark(Container container, HackOutcome o) {
        int n = 0;
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (stack.isEmpty()) continue;
            int before = n;
            if (markIfMatch(stack, o)) n++;
            int[] inside = {0};
            HackContainerCheck.forEachInside(stack, inner -> {
                if (!markIfMatch(inner, o)) return false;
                inside[0]++;
                return true;
            });
            n += inside[0];
            if (n != before) container.setChanged();
        }
        return n;
    }

    /** Marks {@code stack} verified when it is the outcome's item and not yet marked. */
    static boolean markIfMatch(ItemStack stack, HackOutcome o) {
        if (stack.isEmpty() || HackVerified.isVerified(stack)) return false;
        if (!o.fingerprint().equals(HackReports.incidentKey(stack))) return false;
        HackVerified.mark(stack, o.incidentId());
        return true;
    }
}
