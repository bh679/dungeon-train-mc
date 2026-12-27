package games.brennan.dungeontrain.client;

import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.relay.OwnerProofPass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Proves this client's signed-in account to the relay once, soon after launch (from the title screen on),
 * while the launcher's access token is freshest, and keeps the resulting proof pass fresh for the rest of
 * the session ({@link OwnerProofPass}). The market and every other owner-proof feature then never need
 * Mojang again, however long the game stays open.
 *
 * <p>Waits for network consent (it may be granted mid-session) and a Microsoft account; an offline or dev
 * account has nothing Mojang can vouch for. A first attempt that comes to nothing is not repeated here:
 * {@code OwnerProofCooldown} governs retries, and the first feature that needs a proof asks again.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class OwnerProofWarmup {

    /** How often (client ticks) the gate and the refresh are looked at: every 5 s. */
    private static final int CHECK_TICKS = 100;

    private static int ticks;
    private static volatile boolean warmed;

    private OwnerProofWarmup() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (++ticks % CHECK_TICKS != 0) return;
        try {
            OwnerProofPass.shared().refreshDue();
            if (warmed) return;
            if (!DiscordPresenceClientConfig.isGranted()) return;
            User user = Minecraft.getInstance().getUser();
            if (user == null || user.getType() != User.Type.MSA) return;
            warmed = true;
            OwnerProofJoin.prove(user.getProfileId(), DungeonTrain.relayBaseUrl());
        } catch (Throwable t) {
            // Best effort: the features that need a proof still ask for one themselves.
        }
    }
}
