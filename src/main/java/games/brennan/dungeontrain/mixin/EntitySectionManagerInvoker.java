package games.brennan.dungeontrain.mixin;

import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets entities already read from disk into the level now rather than at its next tick. */
@Mixin(PersistentEntitySectionManager.class)
public interface EntitySectionManagerInvoker {
    @Invoker("processPendingLoads")
    void dungeontrain$processPendingLoads();
}
