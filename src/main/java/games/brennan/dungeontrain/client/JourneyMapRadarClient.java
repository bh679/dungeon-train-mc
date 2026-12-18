package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.JourneyMapRadarConsentPacket;
import net.minecraft.client.Minecraft;

/**
 * Client side of {@code cheat.JourneyMapRadarIntegrity}: what the server said about this world, and
 * the question JourneyMap's Server Admin screen waits on ({@code JmServerOptionsSaveMixin}).
 * Client-only — never class-loaded on a dedicated server.
 */
public final class JourneyMapRadarClient {

    /** Whether this world has said yes. Set by the server on login and on a yes. */
    private static volatile boolean radarAllowed = false;

    /** True while a save we already asked about runs, so it isn't held again. Render thread only. */
    private static boolean saving = false;

    private JourneyMapRadarClient() {}

    public static boolean isRadarAllowed() {
        return radarAllowed;
    }

    public static void setRadarAllowed(boolean allowed) {
        radarAllowed = allowed;
    }

    public static boolean isSaving() {
        return saving;
    }

    /** Open the question over the Server Admin screen. Esc or "Keep radar off" runs {@code keepOff}. */
    public static void ask(Runnable keepOff, Runnable turnOn) {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new JourneyMapRadarConfirmScreen(mc.screen, keepOff, turnOn));
    }

    /** Tell the server the player said yes; its save guard lets the next radar-on save through. */
    public static void sendConsent() {
        DungeonTrainNet.sendToServer(new JourneyMapRadarConsentPacket());
    }

    /** Run JourneyMap's save once more, past the question. */
    public static void saveAsked(Runnable save) {
        saving = true;
        try {
            save.run();
        } finally {
            saving = false;
        }
    }
}
