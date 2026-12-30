package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.world.AutosaveFileTimes;
import games.brennan.dungeontrain.world.AutosaveFileTimes.Step;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.players.PlayerList;
import net.minecraft.stats.ServerStatsCounter;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.storage.PlayerDataStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Times each file of a player's save for {@link AutosaveFileTimes}. Observes only. */
@Mixin(PlayerList.class)
public abstract class PlayerListSaveTimingMixin {

    @WrapOperation(require = 0, method = "save", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/storage/PlayerDataStorage;save(Lnet/minecraft/world/entity/player/Player;)V"))
    private void dungeontrain$timePlayerFile(PlayerDataStorage storage, Player player, Operation<Void> original) {
        long start = System.nanoTime();
        try {
            original.call(storage, player);
        } finally {
            AutosaveFileTimes.since(Step.PLAYER_FILE, start);
        }
    }

    @WrapOperation(require = 0, method = "save", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/stats/ServerStatsCounter;save()V"))
    private void dungeontrain$timeStats(ServerStatsCounter stats, Operation<Void> original) {
        long start = System.nanoTime();
        try {
            original.call(stats);
        } finally {
            AutosaveFileTimes.since(Step.STATS, start);
        }
    }

    @WrapOperation(require = 0, method = "save", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/PlayerAdvancements;save()V"))
    private void dungeontrain$timeAdvancements(PlayerAdvancements advancements, Operation<Void> original) {
        long start = System.nanoTime();
        try {
            original.call(advancements);
        } finally {
            AutosaveFileTimes.since(Step.ADVANCEMENTS, start);
        }
    }
}
