package games.brennan.dungeontrain.mixin.client;

import games.brennan.discordpresence.client.SurveyScreen;
import games.brennan.discordpresence.network.SurveyQuestionPayload;
import games.brennan.dungeontrain.client.BugLogReporter;
import games.brennan.dungeontrain.client.bug.BugItemPickerScreen;
import games.brennan.dungeontrain.client.bug.BugItemPicks;
import games.brennan.dungeontrain.client.bug.BugItemsButton;
import games.brennan.dungeontrain.client.widget.ExpandingEditBox;
import games.brennan.dungeontrain.discord.SurveyAnswerReportId;
import games.brennan.dungeontrain.net.BugReportItemsPacket;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * {@code /bug} on Discord Presence's survey screen: a chest button at the end of the bug question's text box picks
 * the inventory items the report is about ({@link BugItemPickerScreen}). They go to the server just ahead of the
 * answer ({@link BugReportItemsPacket}); a "Hack Report" answer carries them into the hack form instead
 * ({@code SurveyScreenHackReportButtonMixin}). No button while "No" is picked, and none on a dead player's survey.
 *
 * <p>Listed after {@code SurveyScreenExpandingCommentMixin}, which makes the text box the button sits in.</p>
 */
@Mixin(SurveyScreen.class)
public abstract class SurveyScreenBugItemsMixin implements BugItemPicks {

    @Shadow
    private EditBox commentBox;

    @Shadow
    private int selectedScore;

    @Shadow
    private SurveyQuestionPayload.Entry current() {
        throw new AssertionError();
    }

    @Unique
    private List<Integer> dungeontrain$items = List.of();

    @Override
    public List<Integer> dungeontrain$pickedItems() {
        return dungeontrain$items;
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void dungeontrain$itemsButtonOnInit(CallbackInfo ci) {
        dungeontrain$refreshItemsButton();
    }

    @Inject(method = "selectScore", at = @At("TAIL"))
    private void dungeontrain$itemsButtonOnSelect(int value, CallbackInfo ci) {
        dungeontrain$refreshItemsButton();
    }

    @Inject(method = "submit", at = @At("HEAD"))
    private void dungeontrain$sendItems(CallbackInfo ci) {
        SurveyQuestionPayload.Entry q = current();
        if (dungeontrain$items.isEmpty() || q == null) return;
        if (!SurveyAnswerReportId.sendsLogs(q.id(), q.options(), selectedScore - q.scaleMin())) return;
        DungeonTrainNet.sendToServer(new BugReportItemsPacket(dungeontrain$items));
    }

    @Unique
    private void dungeontrain$refreshItemsButton() {
        if (!(commentBox instanceof ExpandingEditBox box)) return;
        box.setEndButton(dungeontrain$showsItemsButton()
            ? new BugItemsButton(() -> dungeontrain$items, this::dungeontrain$openItemPicker) : null);
    }

    @Unique
    private boolean dungeontrain$showsItemsButton() {
        SurveyQuestionPayload.Entry q = current();
        var player = Minecraft.getInstance().player;
        if (q == null || player == null || !player.isAlive() || !BugLogReporter.BUG_REPORT_ID.equals(q.id())) return false;
        int choice = selectedScore - q.scaleMin();
        return choice < 0 || choice >= q.options().size() || !"No".equalsIgnoreCase(q.options().get(choice));
    }

    /** The picker returns here through {@code init()}, which builds an empty text box: the note goes back in. */
    @Unique
    private void dungeontrain$openItemPicker() {
        Screen self = (Screen) (Object) this;
        String note = commentBox.getValue();
        Minecraft.getInstance().setScreen(new BugItemPickerScreen(self, dungeontrain$items, picked -> {
            dungeontrain$items = picked;
            if (commentBox == null) return;
            commentBox.setValue(note);
            self.setFocused(commentBox);
        }));
    }
}
