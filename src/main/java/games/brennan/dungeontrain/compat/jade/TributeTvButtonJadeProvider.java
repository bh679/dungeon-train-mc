package games.brennan.dungeontrain.compat.jade;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.tributeroom.TributeTvClientEvents;
import games.brennan.dungeontrain.portal.tribute.TributeTvButton;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.JadeIds;
import snownee.jade.api.config.IPluginConfig;
import snownee.jade.api.theme.IThemeHelper;

/**
 * Names the two buttons under a tribute TV for what they do, "Next Button" and "Full Screen Button", in
 * place of the block's own name. Only while the TV above is showing, so the button works: every other
 * button of the same block keeps its name. Client only.
 */
enum TributeTvButtonJadeProvider implements IBlockComponentProvider {
    INSTANCE;

    private static final ResourceLocation UID =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "tribute_tv_button");

    @Override
    public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
        if (TributeTvClientEvents.showingTvAbove(accessor.getPosition(), accessor.getBlockState()) == null) return;
        Component name = Component.translatable(TributeTvButton.isFullscreenButton(accessor.getBlockState())
            ? "jade.dungeontrain.tribute_tv.fullscreen_button" : "jade.dungeontrain.tribute_tv.next_button");
        tooltip.replace(JadeIds.CORE_OBJECT_NAME, IThemeHelper.get().title(name));
    }

    @Override
    public ResourceLocation getUid() {
        return UID;
    }

    /** No switch in Jade's settings: with it off, the tooltip would name the block and not the button. */
    @Override
    public boolean isRequired() {
        return true;
    }
}
