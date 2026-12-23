package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.advancement.StartAgainAdvancement;
import games.brennan.dungeontrain.advancement.TerraOmnia;
import games.brennan.dungeontrain.advancement.TotemPoleChecklist;
import games.brennan.dungeontrain.compat.AdvancementHintText;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.CriterionProgress;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;

import java.util.List;

/**
 * The click rule both advancements screens share: a left click while a trackable, unearned
 * advancement's tooltip is showing toggles tracking on it — even one already lost this life, so a
 * player can still set it up for the next life; the tooltip and chat summary just don't mention
 * it while it is gone. Kept out of the two screen mixins
 * (vanilla + Better Advancements) so they can't drift apart. A left click on an <em>earned</em> camera
 * advancement instead opens the photo that earned it ({@link EarnedPhotos}). A trackable capstone (All at Once,
 * The Challenge) does both: the click pins its "what you still need" halo ({@link CapstoneNeeds}) and toggles
 * tracking. Terra Omnia opens its biome checklist ({@link BiomeChecklistScreen}), Totem Pole its totem checklist
 * ({@link TotemPoleScreen}). The chat confirmation
 * comes once the screen closes — see {@link TrackedAdvancementsSummary}.
 */
public final class AdvancementTrackClick {

    private static final int LEFT_BUTTON = 0;

    private AdvancementTrackClick() {}

    /** The advancement's display title, or its id when the client doesn't have it. */
    private static Component titleOf(ResourceLocation id) {
        var connection = Minecraft.getInstance().getConnection();
        AdvancementHolder holder = connection == null ? null : connection.getAdvancements().get(id);
        return holder == null ? Component.literal(String.valueOf(id))
            : holder.value().display().map(DisplayInfo::getTitle).orElse(Component.literal(id.toString()));
    }

    /** Handle a screen click; returns true when a tracking toggle happened (the screen is not cancelled either way). */
    public static boolean handle(int button) {
        if (button != LEFT_BUTTON) return false;
        ResourceLocation id = HoveredAdvancement.current();
        // The Everything Burrito or a tab-complete advancement pins "what you still need"; any other advancement
        // clicked clears the pin and goes on to its own click behaviour below. A trackable capstone (All at Once,
        // The Challenge) also toggles tracking, as its tooltip promises.
        if (id != null && CapstoneNeeds.onClick(id)) {
            if (canToggleTracking(id)) TrackedAdvancements.toggle(id);
            playClick();
            return true;
        }
        // Terra Omnia opens its checklist of every biome, ridden or not — earned or still filling.
        if (TerraOmnia.ID.equals(id)) {
            Minecraft mc = Minecraft.getInstance();
            Screen parent = mc.screen;
            mc.execute(() -> mc.setScreen(new BiomeChecklistScreen(parent, titleOf(id))));
            playClick();
            return true;
        }
        // Totem Pole opens its checklist: the totems that have saved you, in the order found, and ??? for the rest.
        if (TotemPoleChecklist.ID.equals(id)) {
            Minecraft mc = Minecraft.getInstance();
            Screen parent = mc.screen;
            List<TotemPoleChecklist.Slot> slots = totemPoleSlots(id, HoveredAdvancement.currentProgress());
            if (slots.isEmpty()) return false;
            mc.execute(() -> mc.setScreen(new TotemPoleScreen(parent, titleOf(id), slots)));
            playClick();
            return true;
        }
        // It's Not That Simple opens the photos every reset has put away.
        if (StartAgainAdvancement.ID.equals(id) && EarnedPhotoPages.openAllEarlier(titleOf(id))) {
            playClick();
            return true;
        }
        // A camera advancement opens what this computer kept: a collection's album as it fills, or the
        // photo that earned it once earned — with a page for each set from before a reset. One that can be
        // tracked isn't opened for its old photos alone: the click its tooltip promises comes first.
        if (id != null && EarnedPhotos.tryOpen(id, titleOf(id), HoveredAdvancement.currentProgress(), !canToggleTracking(id))) {
            playClick();
            return true;
        }
        if (!canToggleTracking(id)) return false;
        TrackedAdvancements.toggle(id);
        playClick();
        return true;
    }

    /** Totem Pole's slots from its requirements (in order) and the progress drawn with its tile. */
    private static List<TotemPoleChecklist.Slot> totemPoleSlots(ResourceLocation id, AdvancementProgress progress) {
        var connection = Minecraft.getInstance().getConnection();
        AdvancementHolder holder = connection == null ? null : connection.getAdvancements().get(id);
        if (holder == null) return List.of();
        List<String> criteria = holder.value().requirements().requirements().stream().flatMap(List::stream).toList();
        return TotemPoleChecklist.slots(criteria, name -> {
            CriterionProgress criterion = progress == null ? null : progress.getCriterion(name);
            return criterion == null ? null : criterion.getObtained();
        });
    }

    /** A trackable advancement not yet earned (an earned one has nothing left to lose). */
    private static boolean canToggleTracking(ResourceLocation id) {
        return AdvancementHintText.isTrackable(id) && !HoveredAdvancement.currentIsEarned();
    }

    private static void playClick() {
        Minecraft.getInstance().getSoundManager().play(
            SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}
