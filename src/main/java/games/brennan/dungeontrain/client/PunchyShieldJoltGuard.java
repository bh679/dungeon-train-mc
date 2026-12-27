package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

import java.lang.reflect.Field;

/**
 * Stops held items shaking when Punchy is installed.
 *
 * <p>Punchy tilts the shield arm for five ticks after a shield-block sound near the player, timed from the world
 * game tick it saved at the hit ({@code punchy.client.render.ShieldImpactPhysics#startTick}). It never clears that
 * tick and treats a clock that is behind it as "just started", so while the client's world clock is behind the
 * saved tick the tilt restarts every tick and the arm, whatever it holds, snaps back and forth. The clock falls
 * behind when a slow server's time sync pulls the client clock back, and on joining a world with a lower clock.</p>
 *
 * <p>Each client tick this clears a saved tick that is ahead of the clock. Punchy is optional and not ours, so it
 * is reached by reflection: a missing class or field turns the guard off for the session. Checked against Punchy
 * 2.7d.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class PunchyShieldJoltGuard {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String MOD_ID = "punchy";
    private static final String JOLT_CLASS = "punchy.client.render.ShieldImpactPhysics";
    private static final String START_TICK_FIELD = "startTick";
    /** Punchy's own "no jolt running" value. */
    static final long NO_JOLT = -1L;

    /** Off switch for A/B probes; always on in play. */
    static volatile boolean enabled = true;

    private static boolean resolved;
    private static Object jolt;
    private static Field startTick;

    private PunchyShieldJoltGuard() {}

    /** True when a saved hit tick lies ahead of the world clock, which Punchy would replay every tick. */
    static boolean isStale(long savedStartTick, long gameTime) {
        return savedStartTick > gameTime;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!enabled) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !resolve()) return;
        try {
            if (isStale(startTick.getLong(jolt), mc.level.getGameTime())) {
                startTick.setLong(jolt, NO_JOLT);
            }
        } catch (IllegalAccessException | RuntimeException e) {
            disable(e);
        }
    }

    /** Finds Punchy's jolt state once; false for good if Punchy is absent or has changed shape. */
    private static boolean resolve() {
        if (resolved) return startTick != null;
        resolved = true;
        if (!ModList.get().isLoaded(MOD_ID)) return false;
        try {
            Class<?> type = Class.forName(JOLT_CLASS, true, PunchyShieldJoltGuard.class.getClassLoader());
            Object instance = type.getMethod("get").invoke(null);
            Field field = type.getDeclaredField(START_TICK_FIELD);
            if (instance == null || field.getType() != long.class) {
                throw new IllegalStateException("unexpected shape");
            }
            field.setAccessible(true);
            jolt = instance;
            startTick = field;
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            disable(e);
            return false;
        }
    }

    private static void disable(Throwable cause) {
        startTick = null;
        jolt = null;
        LOGGER.warn("[DungeonTrain] Punchy shield jolt guard is off: this Punchy version does not match ({})",
            cause.toString());
    }
}
