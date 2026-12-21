package games.brennan.dungeontrain.mixin.client;

import games.brennan.discordpresence.client.SurveyScreen;
import games.brennan.discordpresence.network.SurveyQuestionPayload;
import games.brennan.dungeontrain.client.bug.BugItemPicks;
import games.brennan.dungeontrain.client.hack.HackReportForm;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * {@code /bug} on Discord Presence's survey screen: with "Hack Report" picked, Submit reads "Report Hack", and
 * submitting opens the hack-report form ({@link HackReportForm}) with the note carried over. The bug answer
 * itself is still recorded by DP as before; {@code HackReportSubmit} sends no report for it, the form does.
 *
 * <p>The form opens after DP's own {@code advance()}, over whatever is showing then: the game when {@code /bug}
 * closed, or this screen's next question, which the form returns to.</p>
 */
@Mixin(SurveyScreen.class)
public abstract class SurveyScreenHackReportButtonMixin {

    @Shadow
    private Button submitButton;

    @Shadow
    private EditBox commentBox;

    @Shadow
    private int selectedScore;

    @Shadow
    private int index;

    @Shadow
    @org.spongepowered.asm.mixin.Final
    private List<SurveyQuestionPayload.Entry> questions;

    @Shadow
    private SurveyQuestionPayload.Entry current() {
        throw new AssertionError();
    }

    /** The note of a "Hack Report" submit in progress, between submit's start and end; null otherwise. */
    @Unique
    private String dungeontrain$hackNote;

    @Inject(method = "init", at = @At("TAIL"))
    private void dungeontrain$labelOnInit(CallbackInfo ci) {
        dungeontrain$relabel();
    }

    @Inject(method = "selectScore", at = @At("TAIL"))
    private void dungeontrain$labelOnSelect(int value, CallbackInfo ci) {
        dungeontrain$relabel();
    }

    @Inject(method = "submit", at = @At("HEAD"))
    private void dungeontrain$noteHackSubmit(CallbackInfo ci) {
        dungeontrain$hackNote = HackReportForm.isHackPick(current(), selectedScore)
            ? (commentBox == null ? "" : commentBox.getValue().trim()) : null;
    }

    @Inject(method = "submit", at = @At("TAIL"))
    private void dungeontrain$openHackForm(CallbackInfo ci) {
        String note = dungeontrain$hackNote;
        dungeontrain$hackNote = null;
        // Items picked with the text box's chest button start ticked in the form's picker.
        List<Integer> items = this instanceof BugItemPicks picks ? picks.dungeontrain$pickedItems() : List.of();
        if (note != null) HackReportForm.open(Minecraft.getInstance().screen, note, "bug", items);
    }

    @Unique
    private void dungeontrain$relabel() {
        if (submitButton == null) return;
        SurveyQuestionPayload.Entry q = current();
        if (q == null || !games.brennan.dungeontrain.client.BugLogReporter.BUG_REPORT_ID.equals(q.id())) return;
        boolean last = index == questions.size() - 1;
        submitButton.setMessage(HackReportForm.isHackPick(q, selectedScore) ? HackReportForm.label()
            : Component.translatable(last ? "discordpresence.survey.submit" : "discordpresence.survey.submit_next"));
    }
}
