package games.brennan.dungeontrain.client.perf.help;

import games.brennan.dungeontrain.client.DistantHorizonsRendering;
import games.brennan.dungeontrain.client.GraphicsCapabilities;
import games.brennan.dungeontrain.client.dhperf.DhPerformanceStatus;
import games.brennan.dungeontrain.client.perf.FrameCap;
import games.brennan.dungeontrain.client.shaders.ShaderPack;
import games.brennan.dungeontrain.client.version.compare.InstalledVersion;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.config.LiveFeedClientConfig;
import games.brennan.dungeontrain.perfhelp.PerfSetting;
import games.brennan.dungeontrain.util.MachineSpecs;
import net.minecraft.client.Minecraft;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/**
 * Reads {@link PerfSettings} off this client. Reading the settings themselves, not the buttons that set them, is what
 * catches a change made on Minecraft's, Iris' or Distant Horizons' own screens. Render thread.
 */
final class PerfSettingsReader {

    private static final double GB = 1024.0 * 1024.0 * 1024.0;

    private PerfSettingsReader() {}

    static PerfSettings read(Minecraft mc) {
        Map<PerfSetting, String> v = new EnumMap<>(PerfSetting.class);
        v.put(PerfSetting.RENDER_DISTANCE, String.valueOf(mc.options.renderDistance().get()));
        v.put(PerfSetting.SIMULATION_DISTANCE, String.valueOf(mc.options.simulationDistance().get()));
        v.put(PerfSetting.GRAPHICS, mc.options.graphicsMode().get().name().toLowerCase(Locale.ROOT));
        // The option, not the window's limit: that one is lowered while a menu is open.
        int cap = mc.options.framerateLimit().get();
        v.put(PerfSetting.FRAME_CAP, cap >= FrameCap.UNLIMITED ? "none" : String.valueOf(cap));
        v.put(PerfSetting.VSYNC, onOff(mc.options.enableVsync().get()));
        v.put(PerfSetting.SHADERS, shaders());
        if (GraphicsCapabilities.distantHorizonsActive()) distantHorizons(v);
        if (ClientDisplayConfig.isLoaded()) {
            v.put(PerfSetting.RIDE_PHOTOS, ridePhotos());
            v.put(PerfSetting.DEATH_RECORDING, onOff(ClientDisplayConfig.isDeathRecordingEnabled()));
            v.put(PerfSetting.FASTER_SKY, onOff(ClientDisplayConfig.isFasterSky()));
        }
        // A server setting: on someone else's server this client's copy says nothing.
        if (mc.getSingleplayerServer() != null) {
            int carriages = DungeonTrainConfig.getNumCarriages();
            v.put(PerfSetting.CARRIAGES, carriages <= 0 ? "auto" : String.valueOf(carriages));
        }
        v.put(PerfSetting.LIVE_FEED, !LiveFeedClientConfig.viewingEnabled() ? "off"
            : LiveFeedClientConfig.tvsSpawnOn() ? "on" : "on, TVs start off");
        v.put(PerfSetting.STREAMING, onOff(LiveFeedClientConfig.streamingEnabled()));
        v.put(PerfSetting.STREAM_SIZE, String.valueOf(LiveFeedClientConfig.captureWidth()));
        long heap = MachineSpecs.maxHeapBytes();
        if (heap > 0) v.put(PerfSetting.GAME_MEMORY, String.format(Locale.ROOT, "%.1f GB", heap / GB));
        v.put(PerfSetting.VERSION, InstalledVersion.display());
        return new PerfSettings(v);
    }

    private static void distantHorizons(Map<PerfSetting, String> v) {
        v.put(PerfSetting.DH_MODE, ClientDisplayConfig.getDistantHorizonsPerformance().name().toLowerCase(Locale.ROOT));
        Boolean drawing = DistantHorizonsRendering.enabled();
        if (drawing != null) v.put(PerfSetting.DH_DRAWING, onOff(drawing));
        Boolean notBuilding = DistantHorizonsRendering.generationDisabled();
        if (notBuilding != null) v.put(PerfSetting.DH_BUILDING, onOff(!notBuilding));
        int step = DhPerformanceStatus.step();
        if (step >= 0) v.put(PerfSetting.DH_STEP, step + " of 4 steps");
    }

    /** Off, or on with what our shader page says the pack costs. Never the name of a pack we don't list. */
    private static String shaders() {
        if (!GraphicsCapabilities.shaderPackActive()) return "off";
        String pack = GraphicsCapabilities.shaderPackName();
        return ShaderPack.all().stream().filter(p -> p.filename().equalsIgnoreCase(pack)).findFirst()
            .map(p -> "on (" + p.name() + ", " + p.performance().name().toLowerCase(Locale.ROOT).replace('_', ' ') + ")")
            .orElse("on (other pack)");
    }

    private static String ridePhotos() {
        if (!ClientDisplayConfig.isRideSnapshotsEnabled()) return "off";
        int edge = ClientDisplayConfig.getRideSnapshotMaxResolution();
        return edge <= 0 ? "auto" : String.valueOf(edge);
    }

    private static String onOff(boolean on) {
        return on ? "on" : "off";
    }
}
