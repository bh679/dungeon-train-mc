package games.brennan.dungeontrain.client.dhperf;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.config.EDhApiHorizontalQuality;
import com.seibel.distanthorizons.api.enums.config.EDhApiMaxHorizontalResolution;
import com.seibel.distanthorizons.api.enums.config.EDhApiVerticalQuality;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiTransparency;
import com.seibel.distanthorizons.api.interfaces.config.IDhApiConfig;
import com.seibel.distanthorizons.api.interfaces.config.IDhApiConfigValue;
import com.seibel.distanthorizons.api.interfaces.config.client.IDhApiGraphicsConfig;
import games.brennan.dungeontrain.client.DistantHorizonsGenerationOverride;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;

/**
 * Puts a {@link DhPerformanceLadder.State} onto <b>Distant Horizons</b> through its API overrides,
 * and answers whether the player has customized the settings those overrides would cover.
 *
 * <p><b>Nothing persists.</b> An API value overrides a setting in memory only. Distant Horizons saves
 * each setting's own value ({@code getTrueValue}), never the override, so a crash or a force-quit
 * leaves the player's settings file exactly as they had it (read from DH 3.3.3's
 * {@code ConfigFileHandler} and {@code ConfigEntry#setApiValue}).</p>
 *
 * <p><b>What a change costs.</b> Detail, transparency and resolution each make DH throw away its
 * built distant terrain and build it again, two seconds after the change (DH's
 * {@code ReloadLodsConfigEventHandler}); several changed together cost one rebuild. Draw distance,
 * ambient occlusion, threads, drawing and building do not. So a step is always applied in one go.</p>
 *
 * <p>The two lower quality levels are DH's own LOW and MINIMUM quality presets, with a shorter draw
 * distance. DT only overrides a setting no other mod holds, and only clears overrides it set.</p>
 *
 * <p>Names DH types: reached only from {@link DhPerformanceController}, which is registered behind
 * {@code GraphicsCapabilities.distantHorizonsActive()}. Client thread only.</p>
 */
final class DhQualityOverrides {

    /** Draw distance, in chunks, at each quality level; index 0 is "leave it alone". */
    private static final int[] DRAW_DISTANCE_CHUNKS = {0, 128, 64};

    private enum Key { DISTANCE, HORIZONTAL, VERTICAL, RESOLUTION, TRANSPARENCY, OCCLUSION, THREADS, RENDERING }

    private static final EnumSet<Key> OWNED = EnumSet.noneOf(Key.class);

    private DhQualityOverrides() {}

    /** Whether DH's settings can be read yet; they are not until DH has finished starting. */
    static boolean ready() {
        return DhApi.Delayed.configs != null;
    }

    /**
     * Whether the player's own value differs from DH's default for any setting a step would cover.
     * Threads are left out: DH fills that value in from the machine's core count, so it differs from
     * its default on an untouched install.
     */
    static boolean customized() {
        IDhApiConfig c = DhApi.Delayed.configs;
        if (c == null) return false;
        IDhApiGraphicsConfig g = c.graphics();
        return changed(g.chunkRenderDistance()) || changed(g.horizontalQuality()) || changed(g.verticalQuality())
            || changed(g.maxHorizontalResolution()) || changed(g.transparency())
            || changed(g.ambientOcclusion().enabled()) || changed(g.renderingEnabled())
            || changed(c.worldGenerator().enableDistantWorldGeneration());
    }

    /** The settings {@link #customized()} reads that differ, for the log. */
    static List<String> customizedNames() {
        List<String> names = new ArrayList<>();
        IDhApiConfig c = DhApi.Delayed.configs;
        if (c == null) return names;
        IDhApiGraphicsConfig g = c.graphics();
        if (changed(g.chunkRenderDistance())) names.add("chunkRenderDistance");
        if (changed(g.horizontalQuality())) names.add("horizontalQuality");
        if (changed(g.verticalQuality())) names.add("verticalQuality");
        if (changed(g.maxHorizontalResolution())) names.add("maxHorizontalResolution");
        if (changed(g.transparency())) names.add("transparency");
        if (changed(g.ambientOcclusion().enabled())) names.add("ambientOcclusion");
        if (changed(g.renderingEnabled())) names.add("renderingEnabled");
        if (changed(c.worldGenerator().enableDistantWorldGeneration())) names.add("distantWorldGeneration");
        return names;
    }

    private static <T> boolean changed(IDhApiConfigValue<T> value) {
        return !Objects.equals(value.getTrueValue(), value.getDefaultValue());
    }

    /** Tell {@code onChange} whenever one of the covered settings is set, by anyone. Call once. */
    static void listen(Runnable onChange) {
        IDhApiConfig c = DhApi.Delayed.configs;
        if (c == null) return;
        IDhApiGraphicsConfig g = c.graphics();
        g.chunkRenderDistance().addChangeListener(v -> onChange.run());
        g.horizontalQuality().addChangeListener(v -> onChange.run());
        g.verticalQuality().addChangeListener(v -> onChange.run());
        g.maxHorizontalResolution().addChangeListener(v -> onChange.run());
        g.transparency().addChangeListener(v -> onChange.run());
        g.ambientOcclusion().enabled().addChangeListener(v -> onChange.run());
        g.renderingEnabled().addChangeListener(v -> onChange.run());
        c.worldGenerator().enableDistantWorldGeneration().addChangeListener(v -> onChange.run());
    }

    /** Make DH match {@code state}. May throw whatever DH throws; the caller logs it. */
    static void apply(DhPerformanceLadder.State state) {
        IDhApiConfig c = DhApi.Delayed.configs;
        if (c == null) return;
        IDhApiGraphicsConfig g = c.graphics();
        int q = state.quality();

        want(Key.DISTANCE, g.chunkRenderDistance(), q == 0 ? null : shorter(g.chunkRenderDistance(), DRAW_DISTANCE_CHUNKS[q]));
        want(Key.HORIZONTAL, g.horizontalQuality(),
            q == 0 ? null : q == 1 ? EDhApiHorizontalQuality.LOW : EDhApiHorizontalQuality.LOWEST);
        want(Key.VERTICAL, g.verticalQuality(),
            q == 0 ? null : q == 1 ? EDhApiVerticalQuality.LOW : EDhApiVerticalQuality.HEIGHT_MAP);
        want(Key.RESOLUTION, g.maxHorizontalResolution(), q < 2 ? null : EDhApiMaxHorizontalResolution.TWO_BLOCKS);
        want(Key.TRANSPARENCY, g.transparency(), q == 0 ? null : EDhApiTransparency.DISABLED);
        want(Key.OCCLUSION, g.ambientOcclusion().enabled(), q == 0 ? null : Boolean.FALSE);
        IDhApiConfigValue<Integer> threads = c.multiThreading().threadCount();
        want(Key.THREADS, threads, q < 2 ? null : halved(threads));
        want(Key.RENDERING, g.renderingEnabled(), state.drawing() ? null : Boolean.FALSE);

        if (state.building()) {
            DistantHorizonsGenerationOverride.release(DistantHorizonsGenerationOverride.Reason.PERFORMANCE);
        } else {
            DistantHorizonsGenerationOverride.request(DistantHorizonsGenerationOverride.Reason.PERFORMANCE);
        }
    }

    /** Hand every setting back to the player. */
    static void clear() {
        apply(DhPerformanceLadder.State.UNTOUCHED);
    }

    /** Forget what was overridden without touching DH, after DH failed. */
    static void abandon() {
        OWNED.clear();
    }

    /** {@code value}'s override becomes {@code target}; null hands the setting back. */
    private static <T> void want(Key key, IDhApiConfigValue<T> value, T target) {
        if (target == null) {
            if (OWNED.remove(key)) value.clearValue();
            return;
        }
        // Another mod's override stays; ours may be replaced by the next step's value.
        if (!OWNED.contains(key) && value.getApiValue() != null) return;
        if (Objects.equals(value.getApiValue(), target) && OWNED.contains(key)) return;
        if (value.setValue(target, DistantHorizonsGenerationOverride.API_USER)) OWNED.add(key);
    }

    /** {@code chunks}, never above the player's own distance and never below DH's minimum. */
    private static Integer shorter(IDhApiConfigValue<Integer> distance, int chunks) {
        Integer own = distance.getTrueValue();
        Integer min = distance.getMinValue();
        int target = own == null ? chunks : Math.min(own, chunks);
        return min == null ? target : Math.max(min, target);
    }

    private static Integer halved(IDhApiConfigValue<Integer> threads) {
        Integer own = threads.getTrueValue();
        return own == null ? null : Math.max(1, own / 2);
    }
}
