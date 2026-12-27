package games.brennan.dungeontrain.mixin;

import games.brennan.discordpresence.discord.DeathField;
import games.brennan.discordpresence.survey.SurveyManager;
import games.brennan.dungeontrain.discord.BugReportItems;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.List;

/**
 * Adds an "Items" line to a bug answer's Discord post when the player picked items for it with the chest button on
 * {@code /bug} ({@link BugReportItems}). Runs inside {@code record}, where {@code SurveyManagerReportIdMixin} has
 * already marked the answer as a bug report.
 */
@Mixin(value = SurveyManager.class, remap = false)
public abstract class SurveyManagerBugItemsMixin {

    @ModifyArg(method = "record", index = 3, at = @At(value = "INVOKE",
        target = "Lgames/brennan/discordpresence/discord/DiscordService;postSurveyAnswer(Lnet/minecraft/server/level/ServerPlayer;Ljava/lang/String;Ljava/lang/String;Ljava/util/List;Ljava/util/List;ILjava/lang/String;)V"))
    private List<DeathField> dungeontrain$addItems(ServerPlayer player, String title, String description,
                                                   List<DeathField> fields, List<String> pingUserIds,
                                                   int timesAnswered, String noteText) {
        return BugReportItems.withItemsField(player, fields);
    }
}
