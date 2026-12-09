package games.brennan.dungeontrain.mixin;

import games.brennan.discordpresence.survey.SurveyManager;
import games.brennan.discordpresence.survey.SurveyQuestion;
import games.brennan.discordpresence.survey.SurveyRegistry;
import games.brennan.dungeontrain.hack.HackReports;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps a "Hack" answer to DT's bug question out of Discord Presence's feedback posts (the player's
 * thread and the survey-results channel). The client already sent it to Brennan as a hack report
 * ({@code HackReportPacket}); posting it as feedback too would put exploit details where other
 * players can read them.
 */
@Mixin(value = SurveyManager.class, remap = false)
public abstract class SurveyManagerHackAnswerMixin {

    @Inject(method = "record", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$skipHackAnswer(ServerPlayer player, String questionId, int score, String comment,
                                             CallbackInfo ci) {
        SurveyQuestion question = SurveyRegistry.byId(questionId);
        if (question != null && HackReports.isHackBugAnswer(questionId, question.options(), score)) {
            ci.cancel();
        }
    }
}
