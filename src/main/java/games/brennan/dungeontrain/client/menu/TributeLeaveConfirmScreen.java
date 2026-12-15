package games.brennan.dungeontrain.client.menu;

import games.brennan.dungeontrain.config.ClientDisplayConfig;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * "Are you sure?": asked after {@link NewRunConfirmScreen} on every way out of the tribute room, where
 * the items about to be lost could still be put somewhere safe. Ticking <i>Don't ask me this again</i>
 * and confirming skips this screen from then on; the first one always stays. Backing out saves nothing
 * and lands where backing out of the first does.
 */
@OnlyIn(Dist.CLIENT)
public final class TributeLeaveConfirmScreen extends Screen {

    private static final int MARGIN = 16;
    private static final int MAX_CARD_W = 260;
    private static final int TITLE_GAP = 6;
    private static final int BUTTON_GAP = 6;
    private static final int EDGE = 4;
    private static final int WHITE = 0xFFFFFF;
    private static final int RED = 0xFF6060;
    private static final int RED_BORDER = 0xC0FF6060;
    /** The red button lands about where the first screen's was: the tail of a fast run of clicks is not a yes. */
    private static final long IGNORE_CLICKS_MS = 500L;

    private final Screen lastScreen;
    private final Runnable proceed;
    private final Runnable onBack;
    private final long openedMs = Util.getMillis();
    private boolean dontAskAgain;
    private AbandonTextBox titleBox;
    private AbandonCard card;

    /**
     * @param lastScreen where leaving was asked for; Go back returns there
     * @param proceed    the leaving itself, run once confirmed, with {@code lastScreen} back up first
     * @param onBack     run when the player backs out, after {@code lastScreen} is back up
     */
    public TributeLeaveConfirmScreen(Screen lastScreen, Runnable proceed, Runnable onBack) {
        super(Component.translatable("gui.dungeontrain.tribute_leave_confirm.title"));
        this.lastScreen = lastScreen;
        this.proceed = proceed;
        this.onBack = onBack;
    }

    @Override
    protected void init() {
        int cardW = Math.min(MAX_CARD_W, this.width - 2 * MARGIN);
        int inner = cardW - 2 * AbandonCard.PAD;
        titleBox = AbandonTextBox.of(this.font, this.width - 2 * MARGIN, ItemStack.EMPTY, this.title, WHITE);
        card = new AbandonCard(this.font, cardW, RED_BORDER)
                .text(ItemStack.EMPTY, Component.translatable("gui.dungeontrain.tribute_leave_confirm.body"), RED);
        Checkbox box = Checkbox.builder(Component.translatable("gui.dungeontrain.death.narr.dont_show"), this.font)
                .maxWidth(inner)
                .selected(dontAskAgain)
                .onValueChange((b, ticked) -> dontAskAgain = ticked)
                .build();

        int cardH = card.baseHeight() + box.getHeight() + AbandonCard.GAP;
        int x = (this.width - cardW) / 2;
        int y = Math.max(EDGE, (this.height - titleBox.height() - TITLE_GAP - cardH) / 2);
        titleBox.place((this.width - titleBox.width()) / 2, y);
        card.place(x, y + titleBox.height() + TITLE_GAP, cardH);
        box.setPosition(x + AbandonCard.PAD, card.buttonY() - AbandonCard.GAP - box.getHeight());

        int half = (inner - BUTTON_GAP) / 2;
        this.addRenderableWidget(Button.builder(
                        Component.translatable("gui.dungeontrain.new_run_confirm.back"), b -> this.onClose())
                .bounds(x + AbandonCard.PAD, card.buttonY(), half, AbandonCard.BUTTON_H).build());
        this.addRenderableWidget(box);
        this.addRenderableWidget(new ColorTintedButton(
                x + AbandonCard.PAD + inner - half, card.buttonY(), half, AbandonCard.BUTTON_H,
                Component.translatable("gui.dungeontrain.tribute_leave_confirm.yes"),
                1.0F, 0.30F, 0.30F, b -> confirm()));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        titleBox.render(g, this.font);
        card.render(g, 0F);
    }

    /** Escape and Go back land in the same place, as on the first screen. */
    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(lastScreen);
        onBack.run();
    }

    private void confirm() {
        if (Util.getMillis() - openedMs < IGNORE_CLICKS_MS) return;
        if (dontAskAgain) ClientDisplayConfig.setTributeLeaveConfirmOptedOut(true);
        Minecraft.getInstance().setScreen(lastScreen);
        proceed.run();
    }
}
