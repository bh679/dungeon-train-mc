package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.HiddenCommands;
import games.brennan.dungeontrain.client.live.LiveEyeGiftSuggestions;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundCommandsPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prunes DT's hidden commands from the suggestion tree the server just sent (merged with NeoForge's
 * client commands by then), so survival tab completion offers {@code /bug} and nothing else of DT's —
 * see {@link HiddenCommands}. Dev builds keep the full tree for the tooling. In every build
 * {@code /liveeye gift} also completes from its old name and {@code /gift} ({@link LiveEyeGiftSuggestions}).
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerCommandsMixin {

    @Inject(method = "handleCommands", at = @At("TAIL"))
    private void dungeontrain$hideCommands(ClientboundCommandsPacket packet, CallbackInfo ci) {
        var root = ((ClientPacketListener) (Object) this).getCommands().getRoot();
        LiveEyeGiftSuggestions.install(root);
        if (DungeonTrain.isDevBuild()) return;
        HiddenCommands.prune(root);
    }
}
