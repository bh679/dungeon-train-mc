package games.brennan.dungeontrain.duel;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.advancement.ModAdvancementTriggers;
import games.brennan.dungeontrain.compat.DisabledModContent;
import games.brennan.dungeontrain.event.DeathNoteGate;
import games.brennan.dungeontrain.provenance.ProvenanceSweep;
import games.brennan.dungeontrain.train.DeathNoteEchoSpawner;
import games.brennan.playermob.entity.FeelingLedger;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

/**
 * How a Duel Note's duel ends. Only three endings count, and each is reported once to the relay,
 * which applies it to the echo for everyone ({@link DuelRelay}):
 * <ul>
 *   <li>{@link #onEchoKilledBy} — the duel's signer killed the echo. Everything it carries drops and
 *       it never rides again.</li>
 *   <li>{@link #tickBefriend} — the signer won it over to full feeling. It hands over everything,
 *       stays as a friend for the rest of the run, and never rides again.</li>
 *   <li>{@link #onSignerKilled} — the echo killed its signer. It goes back into the pool as the
 *       newest death, so it comes round more often.</li>
 * </ul>
 * Any other ending (someone else's kill, a fall, a despawn) reports nothing and changes nothing.
 *
 * <p>The echo's {@code KEY_TARGET} is the signer and {@code KEY_NOTE_ID} the relay duel id, both
 * stamped at spawn. {@link #KEY_SETTLED} latches a befriended duel so its later death says nothing.</p>
 */
public final class DuelOutcomes {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Persistent-data latch: this duel has already ended (befriended). */
    public static final String KEY_SETTLED = "dt_duel_settled";

    private DuelOutcomes() {}

    /** Whether this duel echo was already won over: it stops hunting its signer. */
    public static boolean isBefriended(PlayerMobEntity echo) {
        return echo.getPersistentData().getBoolean(KEY_SETTLED);
    }

    /**
     * The echo died at {@code killer}'s hand (null when no player gets credit). Counts only when the
     * killer is the signer and the duel is still open. Every slot is forced to drop first: the
     * snapshot it was raised from may carry the drop chances its life rolled.
     */
    public static void onEchoKilledBy(PlayerMobEntity echo, ServerPlayer killer) {
        CompoundTag data = echo.getPersistentData();
        if (data.getBoolean(KEY_SETTLED)) return;
        if (killer == null || !isSigner(data, killer)) return;
        for (EquipmentSlot slot : EquipmentSlot.values()) echo.setDropChance(slot, 2.0F);
        data.putBoolean(KEY_SETTLED, true);
        report(data, killer, DuelRelay.OUTCOME_WON_KILL);
        ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(killer, "duel_won_kill");
        LOGGER.info("[DungeonTrain] Duel {}: {} laid the echo to rest.", duelId(data),
            killer.getGameProfile().getName());
    }

    /** The echo killed its signer while the duel was open: it rides again, as if it just died. */
    public static void onSignerKilled(PlayerMobEntity echo, ServerPlayer victim) {
        CompoundTag data = echo.getPersistentData();
        if (data.getBoolean(KEY_SETTLED)) return;
        if (!isSigner(data, victim)) return;
        data.putBoolean(KEY_SETTLED, true);
        report(data, victim, DuelRelay.OUTCOME_LOST);
        LOGGER.info("[DungeonTrain] Duel {}: the echo beat {}.", duelId(data), victim.getGameProfile().getName());
    }

    /**
     * Called from the echo controller's scan. Once the echo's feeling toward its signer reaches the
     * top it gives them everything it carries, armour and hands included, and the duel is won.
     * Returns true on the scan that settles it.
     */
    public static boolean tickBefriend(PlayerMobEntity echo, ServerPlayer signer) {
        CompoundTag data = echo.getPersistentData();
        if (data.getBoolean(KEY_SETTLED)) return false;
        if (!isSigner(data, signer)) return false;
        if (echo.feelingToward(signer) < FeelingLedger.MAX) return false;
        data.putBoolean(KEY_SETTLED, true);
        handOver(echo, signer);
        if (echo.getTarget() == signer) echo.setTarget(null);
        report(data, signer, DuelRelay.OUTCOME_WON_FRIEND);
        if (signer.level() instanceof net.minecraft.server.level.ServerLevel level) {
            games.brennan.dungeontrain.echo.RemoteEchoEncounters.onDuelEchoBefriended(level, echo.getUUID());
        }
        ModAdvancementTriggers.GAMEPLAY_ACTION.get().trigger(signer, "duel_won_friend");
        LOGGER.info("[DungeonTrain] Duel {}: {} won the echo over.", duelId(data), signer.getGameProfile().getName());
        return true;
    }

    /**
     * Move every stack the echo holds, worn or carried, to {@code to}; what will not fit drops at their
     * feet. Follows the rules a death drop follows: mob-only items stay with the echo
     * ({@code MobOnlyItems}), and what is handed over is marked as new gear from the echo's carriage
     * ({@code ProvenanceSweep}).
     */
    private static void handOver(PlayerMobEntity echo, ServerPlayer to) {
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack stack = echo.getItemBySlot(slot);
            if (stack.isEmpty() || DisabledModContent.isMobOnlyItem(stack)) continue;
            echo.setItemSlot(slot, ItemStack.EMPTY);
            give(echo, to, stack.copy());
        }
        SimpleContainer pack = echo.getInventory();
        for (int i = 0; i < pack.getContainerSize(); i++) {
            if (pack.getItem(i).isEmpty() || DisabledModContent.isMobOnlyItem(pack.getItem(i))) continue;
            give(echo, to, pack.removeItemNoUpdate(i));
        }
        pack.setChanged();
    }

    private static void give(PlayerMobEntity from, ServerPlayer to, ItemStack stack) {
        ProvenanceSweep.markMobGear(from, stack);
        to.getInventory().add(stack);                    // may take only part of the stack
        if (!stack.isEmpty()) to.drop(stack, false, false);
    }

    private static boolean isSigner(CompoundTag data, ServerPlayer player) {
        return player.getUUID().toString().equals(data.getString(DeathNoteEchoSpawner.KEY_TARGET));
    }

    private static int duelId(CompoundTag data) {
        return data.contains(DeathNoteEchoSpawner.KEY_NOTE_ID) ? data.getInt(DeathNoteEchoSpawner.KEY_NOTE_ID) : 0;
    }

    /** Report under the signer's own consent; a dev-spawned duel (id 0) has nothing to report against. */
    private static void report(CompoundTag data, ServerPlayer signer, String outcome) {
        int id = duelId(data);
        if (id <= 0 || !DeathNoteGate.canSync(signer)) return;
        DuelRelay.reportOutcome(id, outcome);
    }
}
