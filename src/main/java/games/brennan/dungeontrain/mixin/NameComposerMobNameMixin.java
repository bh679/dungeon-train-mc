package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import games.brennan.adventureitemnames.api.NameComposer;
import games.brennan.dungeontrain.event.GeneratedMobNames;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Remembers each mob Adventure Item Names gives a made-up name, so a Live Eye viewer's name can take its
 * place ({@code event/StreamViewerNameEvents}). Optional: without it mobs simply keep their made-up names.
 */
@Mixin(value = NameComposer.class, remap = false)
public abstract class NameComposerMobNameMixin {

    @WrapMethod(method = "applyMobName", require = 0)
    private static void dungeontrain$rememberGeneratedName(Mob mob, RandomSource rng, Operation<Void> original) {
        boolean unnamed = mob.getCustomName() == null;
        original.call(mob, rng);
        Component name = mob.getCustomName();
        if (unnamed && name != null) GeneratedMobNames.accept(mob, name, rng);
    }
}
