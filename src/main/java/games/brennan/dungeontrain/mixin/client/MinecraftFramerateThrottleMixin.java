package games.brennan.dungeontrain.mixin.client;

import com.mojang.blaze3d.platform.Window;
import games.brennan.dungeontrain.client.AgentFrameCap;
import games.brennan.dungeontrain.client.AgentFrameCapInput;
import games.brennan.dungeontrain.client.CinematicCameraController;
import games.brennan.dungeontrain.client.CinematicPreloadGate;
import games.brennan.dungeontrain.client.FramerateThrottle;
import games.brennan.dungeontrain.client.FramerateThrottleLog;
import games.brennan.dungeontrain.client.VrCompat;
import games.brennan.dungeontrain.client.live.LiveStreamController;
import games.brennan.dungeontrain.client.live.deathrec.DeathRecorder;
import games.brennan.dungeontrain.config.LiveFeedClientConfig;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Caps the render framerate while the client is paused, unfocused, or minimised — see
 * {@link FramerateThrottle} for why vanilla 1.21.1 leaves the render loop uncapped in
 * those states.
 *
 * <p>Deliberately stateless. An earlier option was to hook NeoForge's
 * {@code ClientPauseChangeEvent} and call {@code window.setFramerateLimit()}, but that
 * has to save and restore the player's value — and {@code Options#framerateLimit}'s
 * setter writes straight to the window, so editing the video setting while paused would
 * be clobbered on restore. Overriding the getter instead means there is nothing to
 * restore, and it works on "Unlimited" (260) where the vanilla limiter is skipped
 * entirely.
 *
 * <p>Also applies {@link AgentFrameCap}: the lower cap for dev clients an agent session opened.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftFramerateThrottleMixin {

    @Shadow public abstract boolean isPaused();

    @Shadow public abstract boolean isWindowActive();

    @Shadow public abstract Window getWindow();

    @Shadow public abstract int getFps();

    /**
     * Only overrides the return value when the throttle actually lowers it. That guard also keeps
     * vanilla's main-menu behaviour intact: when idle we must not return the window limit in place
     * of vanilla's 60 fps menu cap, and leaving the value untouched lets the original method run.
     */
    @Inject(method = "getFramerateLimit", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$throttleWhileIdle(CallbackInfoReturnable<Integer> cir) {
        // Client config loads early but isn't guaranteed ready before the first frame draws
        // (see ClientDisplayConfig#isLoaded) — stay out of the way until it is.
        if (!ClientDisplayConfig.isLoaded()) return;

        // The perks menu pauses the game but is a live, pannable sky: it keeps its full rate.
        boolean paused = isPaused()
                && !(((Minecraft) (Object) this).screen instanceof games.brennan.dungeonperks.client.perks.PerksScreen);
        boolean focused = isWindowActive();
        boolean enabled = ClientDisplayConfig.isFramerateThrottleEnabled();
        boolean vr = VrCompat.isVivecraftPresent();
        int cap = ClientDisplayConfig.getFramerateThrottleFps();

        int vanillaLimit = getWindow().getFramerateLimit();
        int limit = FramerateThrottle.decide(paused, focused, enabled, vr, cap, vanillaLimit);

        // Vanilla calls this exactly once per runTick, so this is a natural once-per-frame sample
        // point. Reports the MEASURED fps, which is the only way to tell from a log whether the cap
        // actually took effect rather than merely that this code ran.
        FramerateThrottleLog.sample(
                FramerateThrottle.shouldThrottle(paused, focused, enabled, vr),
                getFps(), cap, vanillaLimit, paused, focused, vr);

        // A dev client an agent opened draws far fewer frames while nobody is using it (AgentFrameCap).
        int agentCap = AgentFrameCap.capFps();
        if (agentCap > 0) {
            Minecraft mc = (Minecraft) (Object) this;
            AgentFrameCapInput.sampleCursor(mc.mouseHandler.xpos(), mc.mouseHandler.ypos());
            boolean watched = AgentFrameCap.watched(focused, System.nanoTime(), AgentFrameCapInput.lastInputNs());
            boolean needsFrames = vr || CinematicCameraController.isActive() || CinematicPreloadGate.isActive();
            limit = AgentFrameCap.decide(agentCap, watched, needsFrames, dungeontrain$filmFps(), limit);
        }

        if (limit != vanillaLimit) {
            cir.setReturnValue(limit);
        }
    }

    /** The frame rate a running stream or death recording is encoded at; 0 when neither runs. */
    private static int dungeontrain$filmFps() {
        int fps = 0;
        if (LiveStreamController.get().streaming()) fps = LiveFeedClientConfig.captureFps();
        if (DeathRecorder.recording()) fps = Math.max(fps, DeathRecorder.FPS);
        return fps;
    }
}
