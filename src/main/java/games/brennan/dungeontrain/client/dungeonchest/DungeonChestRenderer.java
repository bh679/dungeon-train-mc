package games.brennan.dungeontrain.client.dungeonchest;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestBlockEntity;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.ChestRenderer;
import net.minecraft.client.resources.model.Material;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.properties.ChestType;

/**
 * Vanilla's chest renderer with the Dungeon Chest's texture: dark oak, gold corners and an iron lock.
 * The texture sits in {@code textures/entity/chest/}, which vanilla's chest atlas gathers from every
 * namespace, so it needs no atlas file of its own.
 */
public class DungeonChestRenderer extends ChestRenderer<DungeonChestBlockEntity> {

    public static final Material MATERIAL = new Material(Sheets.CHEST_SHEET,
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "entity/chest/dungeon"));

    public DungeonChestRenderer(BlockEntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    protected Material getMaterial(DungeonChestBlockEntity chest, ChestType type) {
        return MATERIAL;
    }
}
