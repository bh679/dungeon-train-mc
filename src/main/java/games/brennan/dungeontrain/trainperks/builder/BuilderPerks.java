package games.brennan.dungeontrain.trainperks.builder;

import games.brennan.dungeonperks.perks.BuiltPerks;
import games.brennan.dungeonperks.perks.PerkStats;
import games.brennan.dungeonperks.perks.PerkStats.Unit;
import net.minecraft.network.chat.Component;

/**
 * Declares the Builder's built perks: Drift Gift Repaid ({@link DriftGiftPayout},
 * {@link DriftGiftContainerEvents}), Bonus Blocks ({@link BonusBlocksEvents}) and Veinminer
 * ({@link VeinminerEvents}), which took Own Carriage Return's star on 2026-12-26.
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
        BuiltPerks.markBuilt(Veinminer.ID);
        PerkStats.register(Veinminer.ID, "blocks_at_once", r -> PerkStats.num(Veinminer.blocksAtOnce(r), Unit.PLAIN));
    }
}
