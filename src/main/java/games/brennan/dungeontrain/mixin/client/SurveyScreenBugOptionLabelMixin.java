package games.brennan.dungeontrain.mixin.client;

import games.brennan.discordpresence.client.SurveyScreen;
import games.brennan.discordpresence.network.SurveyQuestionPayload;
import games.brennan.dungeontrain.hack.BugOptionLabels;
import games.brennan.dungeontrain.hack.HackReports;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Labels DT's bug question by option name ({@link BugOptionLabels}) on DP's survey screen. */
@Mixin(value = SurveyScreen.class, remap = false)
public abstract class SurveyScreenBugOptionLabelMixin {

    @Inject(method = "optionComponent", at = @At("HEAD"), cancellable = true)
    private static void dungeontrain$bugOptionByName(SurveyQuestionPayload.Entry q, int i,
                                                     CallbackInfoReturnable<Component> cir) {
        if (q != null && HackReports.BUG_REPORT_ID.equals(q.id()) && i >= 0 && i < q.options().size()) {
            cir.setReturnValue(BugOptionLabels.component(q.id(), i, q.options().get(i)));
        }
    }
}
