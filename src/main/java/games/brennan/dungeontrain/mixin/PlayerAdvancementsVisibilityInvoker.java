package games.brennan.dungeontrain.mixin;

import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.PlayerAdvancements;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Lets {@code TotemReveal} have a tab's visibility worked out again at the next flush. Vanilla only does
 * that for the tab holding the advancement whose progress changed.
 */
@Mixin(PlayerAdvancements.class)
public interface PlayerAdvancementsVisibilityInvoker {

    @Invoker("markForVisibilityUpdate")
    void dungeontrain$markForVisibilityUpdate(AdvancementHolder advancement);
}
