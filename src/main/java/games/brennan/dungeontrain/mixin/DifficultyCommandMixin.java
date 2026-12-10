package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.event.DifficultyChangeConfirmEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.commands.DifficultyCommand;
import net.minecraft.world.Difficulty;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Puts {@code /difficulty <level>} behind Dungeon Train's rule that a difficulty never changes
 * mid-run ({@link DifficultyChangeConfirmEvents#onDifficultyCommand}). Hooked at the command's own
 * {@code setDifficulty} rather than on the typed text, so {@code /execute as … run difficulty},
 * functions and command blocks are judged by the source they actually run as, and vanilla never
 * prints "The difficulty has been set" for a change that was only queued or refused.
 */
@Mixin(DifficultyCommand.class)
public abstract class DifficultyCommandMixin {

    @Inject(method = "setDifficulty", at = @At("HEAD"), cancellable = true)
    private static void dungeontrain$noMidRunChange(CommandSourceStack source, Difficulty difficulty,
                                                   CallbackInfoReturnable<Integer> cir) {
        Integer handled = DifficultyChangeConfirmEvents.onDifficultyCommand(source, difficulty);
        if (handled != null) {
            cir.setReturnValue(handled);
        }
    }
}
