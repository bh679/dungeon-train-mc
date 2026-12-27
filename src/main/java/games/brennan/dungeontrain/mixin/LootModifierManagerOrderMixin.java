package games.brennan.dungeontrain.mixin;

import com.google.common.collect.ImmutableMap;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import games.brennan.dungeontrain.compat.LootModifierOrder;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.loot.LootModifierManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Puts DT's loot modifiers after every other mod's each time loot data loads; see {@link LootModifierOrder}. */
@Mixin(LootModifierManager.class)
public abstract class LootModifierManagerOrderMixin {

    @ModifyExpressionValue(
        method = "apply(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)V",
        at = @At(value = "INVOKE",
            target = "Lcom/google/common/collect/ImmutableMap$Builder;build()Lcom/google/common/collect/ImmutableMap;"))
    private ImmutableMap<ResourceLocation, IGlobalLootModifier> dungeontrain$runOursLast(
            ImmutableMap<ResourceLocation, IGlobalLootModifier> modifiers) {
        return LootModifierOrder.dungeonTrainLast(modifiers);
    }
}
