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
 * Keeps the details of a "Hack" answer to DT's bug question out of Discord Presence's feedback posts
 * (the player's thread and the survey-results channel). The post still goes, so the channel shows that the
 * player reported a hack ("Answer: Hack Report"), but with the comment dropped: the client already sent
 * the full text to Brennan as a hack report ({@code HackReportPacket}), and posting it as feedback would put
 * exploit details where other players can read them.
 *
 * <p>A hack answer with a comment is re-recorded with an empty one; the re-entry passes straight through.</p>
 */
@Mixin(value = SurveyManager.class, remap = false)
public abstract class SurveyManagerHackAnswerMixin {

    @Inject(method = "record", at = @At("HEAD"), cancellable = true)
    private void dungeontrain$redactHackAnswer(ServerPlayer player, String questionId, int score, String comment,
                                               CallbackInfo ci) {
        if (comment == null || comment.isEmpty()) return;
        SurveyQuestion question = SurveyRegistry.byId(questionId);
        if (question != null && HackReports.isHackBugAnswer(questionId, question.options(), score)) {
            ci.cancel();
            ((SurveyManager) (Object) this).record(player, questionId, score, "");
        }
    }
}
