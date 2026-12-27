package games.brennan.dungeontrain.client.builder;

import games.brennan.dungeontrain.builder.BuilderLabels;
import games.brennan.dungeontrain.builder.relay.BuilderRelayInstall;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * A reload would replace a copy that holds work done here, or may do.
 *
 * <p>"May" because the server only knows a copy is untouched when it loaded it this session. The wording
 * asks about replacing rather than claiming there are changes, so it is true either way.</p>
 */
@OnlyIn(Dist.CLIENT)
public final class BuilderProfileReloadScreen extends BuilderProfileChoiceScreen {

    public BuilderProfileReloadScreen(Screen lastScreen, String buildName, Runnable onReplace) {
        super(Component.translatable("gui.dungeontrain.builder.profile.reload.title", BuilderLabels.pretty(buildName)),
                lastScreen, buildName, (resolution, name) -> onReplace.run());
    }

    @Override
    protected Component hint() {
        return Component.translatable("gui.dungeontrain.builder.profile.reload.hint");
    }

    @Override
    protected void addChoices() {
        addChoice(Component.translatable("gui.dungeontrain.builder.profile.reload.replace"),
                () -> choose(BuilderRelayInstall.Resolution.RELOAD));
    }
}
