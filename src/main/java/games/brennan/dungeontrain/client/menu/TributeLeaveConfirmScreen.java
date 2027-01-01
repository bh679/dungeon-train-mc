package games.brennan.dungeontrain.client.menu;

import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.List;

/**
 * "Are you sure?": asked after {@link NewRunConfirmScreen} on every way out of the tribute room, where
 * the items about to be lost could still be put somewhere safe. It shows them again, what is carried and
 * what is in the Ender Chest; hovering the red button sets them alight. Ticking <i>Don't ask me this again</i>
 * and confirming skips this screen from then on; the first one always stays. Backing out saves nothing
 * and lands where backing out of the first does.
 */
@OnlyIn(Dist.CLIENT)
public final class TributeLeaveConfirmScreen extends ItemLossScreen {

    private final Screen lastScreen;
    private final Runnable proceed;
    private final Runnable onBack;
    private boolean dontAskAgain;

    /**
     * @param carried    what the player carries
     * @param enderChest what is in their Ender Chest
     * @param proceed    the leaving itself, run once confirmed, with {@code lastScreen} back up first
     * @param onBack     run when the player backs out, after {@code lastScreen} is back up
     */
    public TributeLeaveConfirmScreen(Screen lastScreen, List<ItemStack> carried, List<ItemStack> enderChest,
                                     Runnable proceed, Runnable onBack) {
        super(Component.translatable("gui.dungeontrain.tribute_leave_confirm.title"), carried, enderChest);
        this.lastScreen = lastScreen;
        this.proceed = proceed;
        this.onBack = onBack;
    }

    @Override
    List<Component> body() {
        return List.of(Component.translatable("gui.dungeontrain.tribute_leave_confirm.body"));
    }

    @Override
    AbstractWidget footer(int width) {
        return Checkbox.builder(Component.translatable("gui.dungeontrain.death.narr.dont_show"), this.font)
                .maxWidth(width)
                .selected(dontAskAgain)
                .onValueChange((b, ticked) -> dontAskAgain = ticked)
                .build();
    }

    @Override
    Component backLabel() {
        return Component.translatable("gui.dungeontrain.new_run_confirm.back");
    }

    @Override
    Component yesLabel() {
        return Component.translatable("gui.dungeontrain.tribute_leave_confirm.yes");
    }

    /** Escape and Go back land in the same place, as on the first screen. */
    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(lastScreen);
        onBack.run();
    }

    @Override
    void confirmed() {
        if (dontAskAgain) ClientDisplayConfig.setTributeLeaveConfirmOptedOut(true);
        Minecraft.getInstance().setScreen(lastScreen);
        proceed.run();
    }
}
