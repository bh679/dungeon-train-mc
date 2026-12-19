package games.brennan.dungeontrain.client.nap;

import net.minecraft.client.Minecraft;

/** Opens the nap prompt the server asked for ({@code ShowNapPromptPacket}). */
public final class NapPromptClient {

    private NapPromptClient() {}

    /**
     * A prompt already open stays: replacing it would close it, and a closed prompt answers "no",
     * which cancels the very offer the new one asks about.
     */
    public static void onShow(boolean night, boolean backingUp) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen instanceof NapPromptScreen) return;
        mc.setScreen(new NapPromptScreen(night, backingUp));
    }

    /** The relay has this player's backup ({@code NapBackedUpPacket}): the open prompt skips its confirmation. */
    public static void onBackedUp() {
        if (Minecraft.getInstance().screen instanceof NapPromptScreen prompt) prompt.backedUp();
    }
}
