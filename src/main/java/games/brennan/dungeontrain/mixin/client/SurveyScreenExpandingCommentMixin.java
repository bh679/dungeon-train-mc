package games.brennan.dungeontrain.mixin.client;

import games.brennan.discordpresence.client.SurveyScreen;
import games.brennan.discordpresence.network.SurveyQuestionPayload;
import games.brennan.discordpresence.survey.SurveyLimits;
import games.brennan.discordpresence.survey.SurveyKeys;
import games.brennan.dungeontrain.client.widget.BugNoteScreen;
import games.brennan.dungeontrain.client.widget.ExpandingEditBox;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Discord Presence's survey screen ({@code /bug}, {@code /feedback}): once the answer no longer fits on one line,
 * its comment field becomes a text box as wide as the screen and as tall as the room above Skip / Submit
 * ({@link ExpandingEditBox}), which move down with it.
 *
 * <p>The field is swapped where DP builds it, so DP's own hint, responder and {@code getValue()} on submit
 * are untouched. The buttons move from the y {@code init()} gave them, so repeated growth never adds up; a
 * resize or the next question re-runs {@code init()} and starts over.</p>
 */
@Mixin(SurveyScreen.class)
public abstract class SurveyScreenExpandingCommentMixin {

    /** DP's gap and button row below the field, and a margin above the screen's bottom edge. */
    @Unique
    private static final int DUNGEONTRAIN$BELOW_BOX = 8 + 20 + 6;
    /** An expanded box spans the screen less this on each side. */
    @Unique
    private static final int DUNGEONTRAIN$SIDE_MARGIN = 20;
    /** DP's comment length (long notes reach Discord as an attached note.txt). */
    @Unique
    private static final int DUNGEONTRAIN$MAX_LENGTH = SurveyLimits.MAX_COMMENT;

    @Shadow
    private EditBox commentBox;

    @Shadow
    private Button submitButton;

    @Shadow
    private boolean hasScale;

    @Shadow
    private int selectedScore;

    @Shadow
    private SurveyQuestionPayload.Entry current() {
        throw new AssertionError();
    }

    @Redirect(method = "init", at = @At(value = "NEW",
        target = "(Lnet/minecraft/client/gui/Font;IIIILnet/minecraft/network/chat/Component;)Lnet/minecraft/client/gui/components/EditBox;"))
    private EditBox dungeontrain$expandingComment(Font font, int x, int y, int width, int height, Component message) {
        return new ExpandingEditBox(font, x, y, width, height, message);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void dungeontrain$growWithComment(CallbackInfo ci) {
        if (!(commentBox instanceof ExpandingEditBox box)) return;
        Screen self = (Screen) (Object) this;
        int boxY = box.getY();
        int baseX = box.getX();
        int baseWidth = box.getWidth();
        int baseHeight = box.getHeight();
        int wideWidth = Math.max(baseWidth, self.width - 2 * DUNGEONTRAIN$SIDE_MARGIN);
        int wideX = (self.width - wideWidth) / 2;
        Map<AbstractWidget, Integer> below = new IdentityHashMap<>();
        for (GuiEventListener l : self.children()) {
            if (l instanceof AbstractWidget w && w != box && w.getY() > boxY) below.put(w, w.getY());
        }
        box.setBaseWidth(baseWidth);
        box.setOnLayoutChange(() -> {
            boolean wide = box.isExpanded();
            box.setX(wide ? wideX : baseX);
            box.setWidth(wide ? wideWidth : baseWidth);
            int grow = box.getHeight() - baseHeight;
            below.forEach((w, y) -> w.setY(y + grow));
        });
        box.setMaxHeight(self.height - DUNGEONTRAIN$BELOW_BOX - boxY);

        // Full screen: the note in its own window; back here, init() has run again, so the text goes into the
        // new field, and a rating already picked keeps Submit live (DP's init() starts it off).
        SurveyQuestionPayload.Entry q = current();
        Component question = Component.translatableWithFallback(SurveyKeys.promptKey(q.id()), q.prompt());
        box.setOnFullscreen(() -> Minecraft.getInstance().setScreen(new BugNoteScreen(self, question,
            box.getValue(), DUNGEONTRAIN$MAX_LENGTH, text -> {
                if (commentBox != null) commentBox.setValue(text);
            })));
        if (hasScale && selectedScore != Integer.MIN_VALUE && submitButton != null) submitButton.active = true;
    }
}
