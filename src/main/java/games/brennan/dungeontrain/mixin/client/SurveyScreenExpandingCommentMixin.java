package games.brennan.dungeontrain.mixin.client;

import games.brennan.discordpresence.client.SurveyScreen;
import games.brennan.dungeontrain.client.widget.ExpandingEditBox;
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
 * Discord Presence's survey screen ({@code /bug}, {@code /feedback}): its comment field grows into a text box
 * once the answer no longer fits on one line ({@link ExpandingEditBox}), and Skip / Submit move down with it.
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

    @Shadow
    private EditBox commentBox;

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
        int baseHeight = box.getHeight();
        Map<AbstractWidget, Integer> below = new IdentityHashMap<>();
        for (GuiEventListener l : self.children()) {
            if (l instanceof AbstractWidget w && w != box && w.getY() > boxY) below.put(w, w.getY());
        }
        box.setOnHeightChange(h -> below.forEach((w, baseY) -> w.setY(baseY + h - baseHeight)));
        box.setMaxHeight(self.height - DUNGEONTRAIN$BELOW_BOX - boxY);
    }
}
