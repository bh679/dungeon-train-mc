package games.brennan.dungeontrain.mixin;

import net.minecraft.core.RegistryAccess;
import net.minecraft.server.dedicated.Settings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Properties;

/**
 * Exposes {@code Settings#cloneProperties} and {@code Settings#reload} (both protected), the pair
 * vanilla uses to make a changed copy of {@code server.properties}: clone the raw properties, set one
 * key, reload into a new settings object. See {@link DedicatedServerSettingsAccessor}.
 */
@Mixin(Settings.class)
public interface SettingsInvoker {

    @Invoker("cloneProperties")
    Properties dungeontrain$cloneProperties();

    @Invoker("reload")
    Settings<?> dungeontrain$reload(RegistryAccess registryAccess, Properties properties);
}
