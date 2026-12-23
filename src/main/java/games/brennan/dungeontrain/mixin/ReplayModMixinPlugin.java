package games.brennan.dungeontrain.mixin;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.mixinguard.MixinTargetCheck;
import games.brennan.dungeontrain.compat.mixinguard.MixinTargetRequirement;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import java.util.List;
import java.util.Set;

/**
 * Applies {@code dungeontrain.replaymod.mixins.json} only when Replay Mod (or its ReForgedPlay port) is
 * installed and its camera still overrides {@code isInvisible()Z}; otherwise skips it with a log line.
 */
public final class ReplayModMixinPlugin implements IMixinConfigPlugin {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final List<String> MOD_IDS = List.of("replaymod", "reforgedplaymod");
    static final String TARGET = "com.replaymod.replay.camera.CameraEntity";

    private final boolean apply = decide();

    private static boolean decide() {
        try {
            boolean installed = MOD_IDS.stream()
                    .anyMatch(id -> LoadingModList.get().getModFileById(id) != null);
            if (!installed) return false;
            ClassNode node = MixinService.getService().getBytecodeProvider().getClassNode(TARGET.replace('.', '/'));
            List<String> misses = MixinTargetCheck.missing(node,
                    List.of(MixinTargetRequirement.method("isInvisible", "()Z")));
            if (!misses.isEmpty()) {
                LOGGER.warn("[DungeonTrain] Replay Mod's camera no longer has {}; replay camera guard skipped",
                        String.join(", ", misses));
                return false;
            }
            LOGGER.info("[DungeonTrain] Replay Mod found; guarding its camera for Sable Ragdolls");
            return true;
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Could not read Replay Mod's camera ({}); replay camera guard skipped",
                    t.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return apply;
    }

    @Override
    public void onLoad(String mixinPackage) {
        // no-op
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
        // no-op
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        // no-op
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        // no-op
    }
}
