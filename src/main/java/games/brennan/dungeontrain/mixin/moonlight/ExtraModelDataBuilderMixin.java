package games.brennan.dungeontrain.mixin.moonlight;

import it.unimi.dsi.fastutil.objects.Object2ObjectArrayMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectFunction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Stops a client crash while chunks holding Fast Paintings' block paintings are meshed.
 *
 * <p>Moonlight keeps every model-data key in one static {@code Object2ObjectArrayMap}, which is not
 * thread-safe, and adds to it from here. Paintings call this from the chunk-building threads, so the first
 * pictures of a session can arrive on several at once: one grows the map's arrays while another writes to
 * them, and the game dies with {@code ArrayIndexOutOfBoundsException} ("Batching sections").</p>
 *
 * <p>The map itself is the lock, shared with {@link ExtraModelDataImplMixin}. If only one of the two mixins
 * applies, Moonlight still works exactly as it does on its own. {@code @Redirect} rather than a MixinExtras
 * wrap, because {@code ThirdPartyMixinPlugin} can only confirm that a redirect took hold.</p>
 */
@Mixin(targets = "net.mehvahdjukaar.moonlight.api.client.model.platform.ExtraModelDataImpl$Builder", remap = false)
public abstract class ExtraModelDataBuilderMixin {

    @Redirect(method = "with", at = @At(value = "INVOKE",
        target = "Lit/unimi/dsi/fastutil/objects/Object2ObjectArrayMap;computeIfAbsent(Ljava/lang/Object;Lit/unimi/dsi/fastutil/objects/Object2ObjectFunction;)Ljava/lang/Object;"))
    private Object dungeontrain$addKeyLocked(Object2ObjectArrayMap<Object, Object> keys, Object key,
                                             Object2ObjectFunction<Object, Object> create) {
        synchronized (keys) {
            return keys.computeIfAbsent(key, create);
        }
    }
}
