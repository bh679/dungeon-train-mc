package games.brennan.dungeontrain.client.render.broker;

import com.mojang.blaze3d.vertex.PoseStack;
import games.brennan.dungeontrain.trader.broker.BrokerEntity;
import net.minecraft.client.model.VillagerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.CrossedArmsItemLayer;
import net.minecraft.resources.ResourceLocation;

/**
 * Draws a broker as Brennan approved: the wandering trader's model and pose, their coat-coloured skin
 * ({@link BrokerSkins}), the broker kit ({@link BrokerKitLayer}), whatever they hold in their crossed
 * arms, and their Edible Backpack ({@link EdibleBackpackLayer}).
 */
public final class BrokerRenderer extends MobRenderer<BrokerEntity, VillagerModel<BrokerEntity>> {

    /** The wandering trader's own render scale. */
    private static final float SCALE = 0.9375f;

    public BrokerRenderer(EntityRendererProvider.Context context) {
        super(context, new VillagerModel<>(context.bakeLayer(ModelLayers.WANDERING_TRADER)), 0.5f);
        addLayer(new BrokerKitLayer(this));
        addLayer(new CrossedArmsItemLayer<>(this, context.getItemInHandRenderer()));
        addLayer(new EdibleBackpackLayer(this, context.getModelSet()));
    }

    @Override
    public ResourceLocation getTextureLocation(BrokerEntity broker) {
        return BrokerSkins.texture(broker.coat());
    }

    /**
     * Like a named villager: the name shows only while the player looks at them. {@code super} keeps
     * vanilla's distance, hide-GUI, invisibility and team rules; the entity always asks to show its name
     * ({@link BrokerEntity#shouldShowName}), so this hover check is what hides it otherwise.
     */
    @Override
    protected boolean shouldShowName(BrokerEntity broker) {
        return super.shouldShowName(broker) && broker == entityRenderDispatcher.crosshairPickEntity;
    }

    @Override
    protected void scale(BrokerEntity broker, PoseStack poseStack, float partialTick) {
        poseStack.scale(SCALE, SCALE, SCALE);
    }
}
