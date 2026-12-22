package games.brennan.dungeontrain.trader;

import games.brennan.dungeontrain.registry.ModDataComponents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.Objects;
import java.util.UUID;

/**
 * Which items a player renamed on an anvil ({@link ModDataComponents#RENAMED_BY}), so the trade screen
 * can ask before that player sells one. Only the anvil sets the mark: a name the game gave the item
 * (AIN's gear names use the same {@code CUSTOM_NAME} component) never asks.
 */
public final class RenamedItems {

    /** What the anvil's result should do with the mark. */
    public enum Mark { STAMP, CLEAR, KEEP }

    private RenamedItems() {}

    /**
     * Typed a new name → stamp; name cleared → clear; name unchanged (repair or enchant only) →
     * keep whatever mark the left item carried.
     */
    public static Mark decide(Component resultName, Component leftName) {
        if (resultName == null) return Mark.CLEAR;
        return Objects.equals(resultName, leftName) ? Mark.KEEP : Mark.STAMP;
    }

    /** Applies {@link #decide} to the anvil's result, stamping {@code renamer}. */
    public static void markAnvilResult(ItemStack result, ItemStack left, UUID renamer) {
        if (result.isEmpty()) return;
        switch (decide(result.get(DataComponents.CUSTOM_NAME), left.get(DataComponents.CUSTOM_NAME))) {
            case STAMP -> {
                if (renamer != null) result.set(ModDataComponents.RENAMED_BY.get(), renamer);
            }
            case CLEAR -> result.remove(ModDataComponents.RENAMED_BY.get());
            case KEEP -> { }
        }
    }

    /** Whether {@code player} renamed this stack (and it still has a custom name). */
    public static boolean renamedBy(ItemStack stack, UUID player) {
        if (stack.isEmpty() || player == null || !stack.has(DataComponents.CUSTOM_NAME)) return false;
        return player.equals(stack.get(ModDataComponents.RENAMED_BY.get()));
    }
}
