package games.brennan.dungeontrain.compat.jade;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import snownee.jade.api.EntityAccessor;
import snownee.jade.api.IEntityComponentProvider;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.JadeIds;
import snownee.jade.api.config.IPluginConfig;
import snownee.jade.api.ui.IElement;

import java.util.ArrayList;
import java.util.List;

/**
 * Shows a mob's absorption as gold hearts after its health. Jade draws only health and max health, so
 * a mob with the Absorption effect looked weaker than it was. Minecraft never tells clients a mob's
 * absorption, so {@link ServerData} sends it with Jade's own tooltip data.
 *
 * <p>Nothing is added when the player has turned Jade's health line off.</p>
 */
enum AbsorptionHeartsJadeProvider implements IEntityComponentProvider {
    INSTANCE;

    private static final ResourceLocation UID =
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "absorption_hearts");
    private static final String ABSORPTION_KEY = "dungeontrain:absorption";

    @Override
    public void appendTooltip(ITooltip tooltip, EntityAccessor accessor, IPluginConfig config) {
        if (!(accessor.getEntity() instanceof LivingEntity living)) return;
        // Jade's own test for showing health as "100/100" instead of hearts.
        boolean healthAsNumber = living.getMaxHealth() > config.getInt(JadeIds.MC_ENTITY_HEALTH_MAX_FOR_RENDER);
        AbsorptionHearts hearts =
            AbsorptionHearts.of(accessor.getServerData().getFloat(ABSORPTION_KEY), healthAsNumber);
        if (hearts.isEmpty()) return;
        IElement gold = new AbsorptionHeartsElement(hearts, healthAsNumber).tag(UID);
        tooltip.replace(JadeIds.MC_ENTITY_HEALTH, lines -> withGold(lines, gold));
    }

    /** {@code lines} with {@code gold} at the end of the first. */
    private static List<List<IElement>> withGold(List<List<IElement>> lines, IElement gold) {
        if (lines.isEmpty()) return lines;
        List<IElement> first = new ArrayList<>(lines.getFirst());
        first.add(gold);
        List<List<IElement>> out = new ArrayList<>(lines);
        out.set(0, first);
        return out;
    }

    @Override
    public ResourceLocation getUid() {
        return UID;
    }

    /** No switch of its own in Jade's settings: it goes with Jade's health line. */
    @Override
    public boolean isRequired() {
        return true;
    }

    /** Sends the looked-at mob's absorption, when it has any. Apart from the tooltip side, which is client only. */
    enum ServerData implements IServerDataProvider<EntityAccessor> {
        INSTANCE;

        @Override
        public void appendServerData(CompoundTag data, EntityAccessor accessor) {
            if (!(accessor.getEntity() instanceof LivingEntity living)) return;
            float absorption = living.getAbsorptionAmount();
            if (absorption > 0) data.putFloat(ABSORPTION_KEY, absorption);
        }

        @Override
        public ResourceLocation getUid() {
            return UID;
        }
    }
}
