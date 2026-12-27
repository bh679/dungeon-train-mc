package games.brennan.dungeontrain.client.perf;

import net.minecraft.client.Minecraft;

/** The most frames this client can show in a second, from its frame limit and vsync. */
public final class FrameCap {

    /** {@code Options#framerateLimit} at its top step means no limit. */
    public static final int UNLIMITED = 260;

    private FrameCap() {}

    /** 0 when nothing caps it. Render thread. */
    public static double current(Minecraft mc) {
        int limit = mc.getWindow().getFramerateLimit();
        double cap = limit >= UNLIMITED ? 0 : limit;
        if (mc.options.enableVsync().get()) {
            int refresh = mc.getWindow().getRefreshRate();
            if (refresh > 0) cap = cap > 0 ? Math.min(cap, refresh) : refresh;
        }
        return cap;
    }
}
