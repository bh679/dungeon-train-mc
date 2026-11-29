package games.brennan.dungeontrain.mixin;

import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Gates {@code dungeontrain.nemo.mixins.json} so its mixin applies <em>only</em> when Nemo's Inventory Sorting is
 * installed. It is a modpack companion, not a dependency, so its classes are absent from many
 * installs; there {@link #shouldApplyMixin} is a clean no-op. Mirrors {@link JourneyMapMixinPlugin}.
 */
public final class NemoMixinPlugin implements IMixinConfigPlugin {

    private static final String NEMO_MODID = "nemos_inventory_sorting";

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    /** Resolved once: mod presence is fixed for the JVM lifetime. */
    private final boolean nemoLoaded = detectNemo();

    private static boolean detectNemo() {
        try {
            return LoadingModList.get().getModFileById(NEMO_MODID) != null;
        } catch (Throwable t) {
            // Loader state unreadable: fail safe and leave Nemo's buttons as shipped.
            return false;
        }
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return nemoLoaded;
    }

    @Override
    public void onLoad(String mixinPackage) {
        // no-op
    }

    @Override
    public String getRefMapperConfig() {
        return null; // use the refmap declared in the mixin config
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
        // no-op
    }

    @Override
    public List<String> getMixins() {
        return null; // mixins are listed in the config file
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        // no-op
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        LOGGER.info("[DungeonTrain] Nemo buttons clear-of-Brew layout applied to {}", targetClassName);
    }
}
