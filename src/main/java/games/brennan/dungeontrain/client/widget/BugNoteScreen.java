package games.brennan.dungeontrain.client.widget;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;

/**
 * The bug note full screen: opened from the corner icon of an expanded {@link ExpandingEditBox} (the death
 * screen's bug page, {@code /bug}). One {@link ExpandingEditBox} fills the window under the question; Done or Esc
 * hand the text back ({@code onDone}, called once the parent screen is showing again, so it writes into the
 * parent's rebuilt field) and return to the parent. No new text: the title is the question, the button
 * vanilla's Done.
 */
public final class BugNoteScreen extends Screen {

    private static final int MARGIN = 20;
    private static final int TOP = 32;
    private static final int BUTTON_W = 200;
    private static final int BUTTON_H = 20;

    private final @Nullable Screen parent;
    private final int maxLength;
    private final Consumer<String> onDone;
    private String text;
    private @Nullable ExpandingEditBox box;
    private boolean closed;

    public BugNoteScreen(@Nullable Screen parent, Component question, String text, int maxLength, Consumer<String> onDone) {
        super(question);
        this.parent = parent;
        this.text = text == null ? "" : text;
        this.maxLength = maxLength;
        this.onDone = onDone;
    }

    @Override
    protected void init() {
        int top = TOP + questionLines().size() * (this.font.lineHeight + 2);
        int bottom = this.height - MARGIN - BUTTON_H - 8;
        box = new ExpandingEditBox(this.font, MARGIN, top, this.width - 2 * MARGIN, 20, this.title);
        box.setMaxLength(maxLength);
        box.setValue(text);
        box.setResponder(s -> text = s);
        box.setAlwaysExpanded(true);
        box.setMaxHeight(bottom - top);
        addRenderableWidget(box);
        setInitialFocus(box);
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
            .bounds((this.width - BUTTON_W) / 2, this.height - MARGIN - BUTTON_H, BUTTON_W, BUTTON_H)
            .build());
    }

    private List<FormattedCharSequence> questionLines() {
        return this.font.split(this.title, this.width - 2 * MARGIN);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int y = TOP - this.font.lineHeight - 4;
        for (FormattedCharSequence line : questionLines()) {
            g.drawCenteredString(this.font, line, this.width / 2, y + this.font.lineHeight + 4, 0xFFFFFF);
            y += this.font.lineHeight + 2;
        }
    }

    @Override
    public void onClose() {
        if (closed) return;
        closed = true;
        this.minecraft.setScreen(parent);
        onDone.accept(text);
    }

    @Override
    public boolean isPauseScreen() {
        return parent != null && parent.isPauseScreen();
    }
}
