package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.shader.ShaderWorld;
import games.brennan.dungeontrain.portal.PortalRoomSky;

/**
 * Holds the drawn sky at night while the camera is in a room whose Sky is {@link PortalRoomSky#NIGHT}.
 *
 * <p>The client's clock is never changed. The places that turn the time of day into something drawn
 * (the sky, sun, moon and stars, the fog, the clouds, the lightmap, a shader pack's own time) ask here
 * instead, so they all agree, and a clock in the player's hand still tells the real time.</p>
 *
 * <p>Follows the room's own ease, {@link ClientPortalRoomSky#applied()}, like every other room sky.</p>
 */
public final class RoomNightSky {

    /** Ten in the evening: fully dark, with the moon well up but not straight overhead. */
    public static final int NIGHT_TICK = 16000;
    private static final int DAY_TICKS = 24000;
    private static final float NIGHT_SKY_ANGLE = ShaderWorld.skyAngleOf(NIGHT_TICK);

    private RoomNightSky() {}

    /** How much of the night is in force, {@code 0}..{@code 1}. */
    static float weight() {
        return ClientPortalRoomSky.sky() == PortalRoomSky.NIGHT ? ClientPortalRoomSky.applied() : 0.0f;
    }

    /** The time of day to draw, {@code 0}..{@code 1}, given the {@code real} one. */
    public static float timeOfDay(float real) {
        return timeOfDay(real, weight());
    }

    static float timeOfDay(float real, float weight) {
        return weight <= 0.0f ? real : ShaderWorld.easeOnRing(real, NIGHT_SKY_ANGLE, weight);
    }

    /** {@link #timeOfDay} for the callers that want it in radians. */
    public static float sunAngle(float real) {
        float full = (float) (Math.PI * 2.0);
        return weight() <= 0.0f ? real : timeOfDay(real / full) * full;
    }

    /** The tick of the day a shader pack should be told, given the {@code real} one. */
    public static int worldTime(int real) {
        return worldTime(real, weight());
    }

    static int worldTime(int real, float weight) {
        if (weight <= 0.0f) return real;
        float eased = ShaderWorld.easeOnRing(real / (float) DAY_TICKS, NIGHT_TICK / (float) DAY_TICKS, weight);
        return Math.round(eased * DAY_TICKS) % DAY_TICKS;
    }
}
