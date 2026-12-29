package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.editor.CarriageGroupTemplateStore;
import games.brennan.dungeontrain.template.IdTemplateRegistry;
import games.brennan.dungeontrain.template.Template;
import games.brennan.dungeontrain.template.TemplateKind;
import games.brennan.dungeontrain.template.TemplateRegistry;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.List;
import java.util.Optional;

/**
 * Every carriage group known to the game. The typed, static front of an {@link IdTemplateRegistry},
 * which documents the two tiers and their order.
 *
 * <p>This is the pool the Whole section edits and the train generator picks from; the weights
 * live in {@link WholeWeights}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class CarriageGroupRegistry {

    private static final IdTemplateRegistry<CarriageGroup, Template.CarriageGroup> REGISTRY =
        new IdTemplateRegistry<>(new IdTemplateRegistry.Spec<>(
            TemplateKind.CARRIAGE_GROUP, "CarriageGroup", "carriage group",
            CarriageGroupTemplateStore.RESOURCE_PREFIX, CarriageGroupTemplateStore.SUBDIR,
            CarriageGroup::isValidName, CarriageGroup::new, Template.CarriageGroup::new));

    private CarriageGroupRegistry() {}

    public static List<CarriageGroup> all() { return REGISTRY.items(); }

    public static List<String> ids() { return REGISTRY.ids(); }

    public static boolean isBundled(String id) { return REGISTRY.isBundled(id); }

    public static Optional<CarriageGroup> find(String id) { return REGISTRY.findItem(id); }

    /** The caller writes the backing {@code .nbt} first. False when already registered. */
    public static boolean register(CarriageGroup item) { return REGISTRY.register(item.id()); }

    /** The caller deletes the backing {@code .nbt}. */
    public static boolean unregister(String id) { return REGISTRY.unregister(id); }

    public static void reload() { REGISTRY.reload(); }

    public static TemplateRegistry<Template.CarriageGroup> adapter() { return REGISTRY; }

    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        REGISTRY.reload();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        REGISTRY.clear();
    }
}
