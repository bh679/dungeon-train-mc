package games.brennan.dungeontrain.mixin;

import games.brennan.discordpresence.survey.SurveyManager;
import games.brennan.discordpresence.survey.SurveyQuestion;
import games.brennan.discordpresence.survey.SurveyRegistry;
import games.brennan.dungeontrain.discord.SurveyAnswerReportId;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Stamps a bug-report id on a bug-question answer that uploads logs: the id rides DT's survey footer
 * ({@link SurveyAnswerReportId#appendTo}), so it shows on the answer in the player's thread and on its
 * survey-results copy, and the logs that follow carry the same id ({@code BugReportIdPairing}).
 */
@Mixin(value = SurveyManager.class, remap = false)
public abstract class SurveyManagerReportIdMixin {

    @Inject(method = "record", at = @At("HEAD"))
    private void dungeontrain$beginReportId(ServerPlayer player, String questionId, int score, String comment,
                                            CallbackInfo ci) {
        SurveyQuestion question = SurveyRegistry.byId(questionId);
        SurveyAnswerReportId.begin(player.getUUID(), questionId, question == null ? null : question.options(), score);
    }

    @Inject(method = "record", at = @At("RETURN"))
    private void dungeontrain$endReportId(ServerPlayer player, String questionId, int score, String comment,
                                          CallbackInfo ci) {
        SurveyAnswerReportId.end();
    }
}
