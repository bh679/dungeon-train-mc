package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.discord.DeathKind;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.level.block.entity.HangingSignBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Gives a gravestone ({@code portal/PortalRoomGravestones}) the whole width of its board, so a
 * 16-letter name keeps its last letter: vanilla cuts a line at 90 pixels and the board is 96 wide.
 */
@Mixin(SignBlockEntity.class)
public abstract class SignBlockEntityGraveWidthMixin {

    private static final int DUNGEONTRAIN$BOARD_WIDTH = 96;

    @Inject(method = "getMaxTextLineWidth", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$widenGravestone(CallbackInfoReturnable<Integer> cir) {
        SignBlockEntity self = (SignBlockEntity) (Object) this;
        if (self instanceof HangingSignBlockEntity) return;
        if (self.getFrontText().getMessage(3, false).getContents() instanceof TranslatableContents line
            && DeathKind.isLangKey(line.getKey())) {
            cir.setReturnValue(DUNGEONTRAIN$BOARD_WIDTH);
        }
    }
}
