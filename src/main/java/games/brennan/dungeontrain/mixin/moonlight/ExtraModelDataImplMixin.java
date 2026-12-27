package games.brennan.dungeontrain.mixin.moonlight;

import com.google.common.collect.ImmutableMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectArrayMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Map;

/**
 * The reading half of {@link ExtraModelDataBuilderMixin}: looks keys up under the same lock (the map
 * itself), so a reader never sees the map's arrays while another thread is growing them.
 */
@Mixin(targets = "net.mehvahdjukaar.moonlight.api.client.model.platform.ExtraModelDataImpl", remap = false)
public abstract class ExtraModelDataImplMixin {

    @Redirect(method = "get", at = @At(value = "INVOKE",
        target = "Lit/unimi/dsi/fastutil/objects/Object2ObjectArrayMap;get(Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object dungeontrain$getKeyLocked(Object2ObjectArrayMap<Object, Object> keys, Object key) {
        synchronized (keys) {
            return keys.get(key);
        }
    }

    @Redirect(method = "values", at = @At(value = "INVOKE",
        target = "Lcom/google/common/collect/ImmutableMap;copyOf(Ljava/util/Map;)Lcom/google/common/collect/ImmutableMap;"))
    private ImmutableMap<Object, Object> dungeontrain$copyKeysLocked(Map<Object, Object> keys) {
        synchronized (keys) {
            return ImmutableMap.copyOf(keys);
        }
    }
}
