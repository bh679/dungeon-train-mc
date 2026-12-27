package games.brennan.dungeontrain.cheat;

import games.brennan.dungeonperks.perks.PerksGate;

/**
 * Is the loaded world one that plays apart from live play, and under which save profile?
 *
 * <p>Two kinds of world do: a Server Test world ({@link ServerTest}) and a perks test world
 * ({@link PerksGate#isTestWorld}). Both keep their own profile for advancements, chests, tribute
 * rooms and stats, whatever the difficulty, and send nothing to the relay. Every gate that picks a
 * profile or decides whether something may leave the world asks here, never either mode directly
 * ({@code OffRecordWorldCallersTest} holds that line), so a new mode cannot miss a gate.</p>
 *
 * <p>Server Test wins when a world is both: a perks test world copied onto a server must not carry
 * what is earned there back into the perks test profile.</p>
 */
public final class OffRecordWorld {

    private OffRecordWorld() {}

    /** Does the loaded world play apart from live play? */
    public static boolean isApart() {
        return ServerTest.isWorld() || PerksGate.isTestWorld();
    }

    /** The save profile the loaded world is held to, or null when it uses the difficulty's. */
    public static String profile() {
        return heldProfile(ServerTest.isWorld(), PerksGate.isTestWorld());
    }

    /** {@link #profile()} from the two marks themselves: a saved world's, or a test's. */
    public static String heldProfile(boolean serverTest, boolean perksTest) {
        if (serverTest) return ServerTest.PROFILE;
        return perksTest ? PerksGate.TEST_PROFILE : null;
    }

    /** {@link #profile()}, or {@code otherwise} when the world uses the difficulty's. */
    public static String profileOr(String otherwise) {
        String held = profile();
        return held != null ? held : otherwise;
    }
}
