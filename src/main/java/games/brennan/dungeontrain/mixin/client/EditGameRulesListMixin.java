package games.brennan.dungeontrain.mixin.client;

import games.brennan.dungeontrain.client.respawn.ImmediateRespawnEntry;
import games.brennan.dungeontrain.player.ImmediateRespawnMode;
import net.minecraft.client.gui.screens.worldselection.EditGameRulesScreen;
import net.minecraft.world.level.GameRules;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.Map;

/**
 * The Edit Game Rules screen shows Immediate Respawn as one three-way button ({@link ImmediateRespawnEntry}).
 * The target is the visitor that gives every rule its row: vanilla's rule gets ours, and our own second rule
 * ({@link ImmediateRespawnMode#NEW_WORLD_RULE}), which that button also sets, gets none.
 */
@Mixin(targets = "net.minecraft.client.gui.screens.worldselection.EditGameRulesScreen$RuleList$1")
public abstract class EditGameRulesListMixin {

    @Shadow @Final EditGameRulesScreen val$this$0;
    @Shadow @Final GameRules val$gameRules;
    @Shadow @Final Map<GameRules.Category, Map<GameRules.Key<?>, EditGameRulesScreen.RuleEntry>> val$entries;

    @Inject(method = "visitBoolean", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$immediateRespawnRow(
            GameRules.Key<GameRules.BooleanValue> key, GameRules.Type<GameRules.BooleanValue> type, CallbackInfo ci
    ) {
        if (key.equals(ImmediateRespawnMode.NEW_WORLD_RULE)) {
            ci.cancel();
        } else if (key.equals(GameRules.RULE_DO_IMMEDIATE_RESPAWN)) {
            val$entries.computeIfAbsent(key.getCategory(), c -> new HashMap<>())
                .put(key, new ImmediateRespawnEntry(val$this$0, val$gameRules));
            ci.cancel();
        }
    }
}
