package games.brennan.dungeontrain.perks.effects.builder;

import games.brennan.dungeontrain.perks.BuiltPerks;
import games.brennan.dungeontrain.perks.PerkStats;
import games.brennan.dungeontrain.perks.PerkStats.Unit;
import net.minecraft.network.chat.Component;

/**
 * Declares the Builder's built perks. Drift Gift Repaid is live ({@link DriftGiftPayout},
 * {@link DriftGiftContainerEvents}), and so is Bonus Blocks ({@link BonusBlocksEvents}). Own Carriage Return and Drift Chance stay Coming soon through
 * {@code BuiltPerks.LOCKED}; Own Carriage Return's first build waits on its redesign (pick whether
 * drifting carriages favour your own builds or other players') and is not in this tree.
 */
public final class BuilderPerks {

    private BuilderPerks() {}

    public static void declare() {
        BuiltPerks.markBuilt(DriftGiftPayout.ID);
        PerkStats.register(DriftGiftPayout.ID, "repaid", r -> PerkStats.num(DriftGiftPayout.ratePercent(Math.max(1, r)), Unit.PERCENT));
        BuiltPerks.markBuilt(BonusBlocks.ID);
        PerkStats.register(BonusBlocks.ID, "kinds", r -> PerkStats.num(BonusBlocks.kinds(Math.max(1, r)), Unit.PLAIN));
        PerkStats.registerStepped(BonusBlocks.ID, "stack_size", r -> {
            int[] range = BonusBlocks.stackRange(Math.max(1, r));
            if (range[0] == range[1]) return PerkStats.num(range[0], Unit.PLAIN);
            return new PerkStats.Text(Component.translatable("gui.dungeontrain.perks.stat.stack_size_range", range[0], range[1]));
        });
    }
}
