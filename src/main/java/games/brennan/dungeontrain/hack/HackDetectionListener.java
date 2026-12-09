package games.brennan.dungeontrain.hack;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.provenance.HackedItemDetectedEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * Hands each first detection of a hacked item ({@link HackedItemDetectedEvent}, posted after the stack is
 * flagged) to {@link HackReports#onDetected}: the relay hears of it, and the holder gets the report prompt
 * once per item. Its incident key is the flag's id, so later player reports of the item join the same case.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class HackDetectionListener {

    private HackDetectionListener() {}

    @SubscribeEvent
    public static void onDetected(HackedItemDetectedEvent e) {
        var verdict = e.verdict();
        HackReports.onDetected(e.holder(), e.stack(),
            verdict == null ? "" : verdict.detail(), verdict != null && verdict.absurd());
    }
}
