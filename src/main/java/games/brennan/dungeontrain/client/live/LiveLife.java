package games.brennan.dungeontrain.client.live;

import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.client.VersionInfo;
import games.brennan.dungeontrain.net.relay.LiveFeedClient;
import games.brennan.dungeontrain.registry.ModMobEffects;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

/**
 * The life this client's player is on, as the server last said ({@code net/LiveLifePacket}). Passed
 * to the relay with a stream claim, a viewer's status poll, a Live chat death and a flower planted for one, for the
 * one-life Live Feed and respects boards.
 * Empty until the server says, and on a server without the packet — the relay then credits only
 * the all-time boards.
 */
public final class LiveLife {

    private static volatile String current = "";

    private LiveLife() {}

    public static String current() {
        return current;
    }

    public static void set(String lifeId) {
        current = lifeId == null || !lifeId.matches("[0-9a-f]{32}") ? "" : lifeId;
    }

    /** Off the record: Free Play, Test mode or Server Test. The relay ranks none of them. */
    static boolean offRecord(LivingEntity player) {
        return player.hasEffect(ModMobEffects.FREE_PLAY) || player.hasEffect(ModMobEffects.TEST_MODE)
            || player.hasEffect(ModMobEffects.SERVER_TEST);
    }

    /** This player's life for the relay's one-life boards, or null without a player or their internet consent. */
    @Nullable
    static LiveFeedClient.Life ranked() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !DiscordPresenceClientConfig.isGranted()) return null;
        return new LiveFeedClient.Life(current, offRecord(mc.player), VersionInfo.VERSION);
    }
}
