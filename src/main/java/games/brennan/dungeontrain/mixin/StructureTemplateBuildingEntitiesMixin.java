package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.building.BuildingResidents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Places a building's own entities as their author left them; see {@link BuildingResidents}. */
@Mixin(StructureTemplate.class)
public abstract class StructureTemplateBuildingEntitiesMixin implements BuildingResidents.Marked {

    @Unique
    private volatile boolean dungeontrain$building;

    @Override
    public boolean dungeontrain$isBuilding() {
        return dungeontrain$building;
    }

    @Override
    public void dungeontrain$markBuilding() {
        dungeontrain$building = true;
    }

    @Inject(method = "addEntitiesToWorld", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$placeResidents(ServerLevelAccessor level, BlockPos origin,
                                             StructurePlaceSettings settings, CallbackInfo ci) {
        if (!dungeontrain$building) return;
        BuildingResidents.place(level, origin, (StructureTemplate) (Object) this, settings);
        ci.cancel();
    }
}
