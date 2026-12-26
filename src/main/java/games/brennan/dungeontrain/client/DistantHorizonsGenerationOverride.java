package games.brennan.dungeontrain.client;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.interfaces.config.IDhApiConfig;
import com.seibel.distanthorizons.api.interfaces.config.IDhApiConfigValue;

import java.util.EnumSet;

/**
 * The one owner of Dungeon Train's override on <b>Distant Horizons'</b> distant terrain building.
 *
 * <p>Two things switch the building off: the pause hold ({@link DistantHorizonsPauseHold}) and the
 * performance setting ({@code client.dhperf.DhPerformanceController}). Both write the same Distant
 * Horizons value, so each holding it separately would let one release the other's. Here the override
 * is set when the first reason asks and cleared when the last one lets go.</p>
 *
 * <p><b>Nothing persists.</b> An API value overrides the setting in memory only; Distant Horizons
 * saves its own value, never the override. DT only clears an override it set itself, and never takes
 * one another mod holds or a setting the player has switched off.</p>
 *
 * <p>Names DH types: reach it only behind {@link GraphicsCapabilities#distantHorizonsActive()}. Client
 * thread only.</p>
 */
public final class DistantHorizonsGenerationOverride {

    /** Shown by Distant Horizons beside a setting another mod controls. */
    public static final String API_USER = "Dungeon Train";

    public enum Reason { PAUSE, PERFORMANCE }

    public enum Result {
        /** Building is off and this reason is counted. */
        HELD,
        /** Distant Horizons' settings are not ready yet; ask again. */
        NOT_READY,
        /** Another mod holds the override, or the player already has building off. */
        NOT_OURS,
        /** Distant Horizons would not take the override. */
        REFUSED
    }

    private static final EnumSet<Reason> REASONS = EnumSet.noneOf(Reason.class);

    private DistantHorizonsGenerationOverride() {}

    public static boolean holds(Reason reason) {
        return REASONS.contains(reason);
    }

    /** Ask for building to be off. May throw whatever DH throws; the caller logs it. */
    public static Result request(Reason reason) {
        if (!REASONS.isEmpty()) {
            REASONS.add(reason);
            return Result.HELD;
        }
        IDhApiConfigValue<Boolean> setting = setting();
        if (setting == null) return Result.NOT_READY;
        if (setting.getApiValue() != null || !Boolean.TRUE.equals(setting.getValue())) return Result.NOT_OURS;
        if (!setting.setValue(false, API_USER)) return Result.REFUSED;
        REASONS.add(reason);
        return Result.HELD;
    }

    /** Let go of one reason; building comes back when none is left. */
    public static void release(Reason reason) {
        if (!REASONS.remove(reason) || !REASONS.isEmpty()) return;
        IDhApiConfigValue<Boolean> setting = setting();
        if (setting != null) setting.clearValue();
    }

    /** Forget every reason without touching DH, after DH failed. */
    public static void abandon() {
        REASONS.clear();
    }

    private static IDhApiConfigValue<Boolean> setting() {
        IDhApiConfig configs = DhApi.Delayed.configs;
        return configs == null ? null : configs.worldGenerator().enableDistantWorldGeneration();
    }
}
