package games.brennan.dungeontrain.client.engine;

import games.brennan.dungeontrain.train.visits.LogbookEntry;
import games.brennan.dungeontrain.train.visits.VisitSentence;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;
import java.util.Optional;

/** The Logbook's words, in the reader's own language. */
final class VisitText {

    private static final String KEY = "gui.dungeontrain.logbook.";

    private VisitText() {}

    static Component who(LogbookEntry entry) {
        if (entry.mine()) return Component.translatable(KEY + "you");
        return entry.name().isEmpty() ? Component.translatable(KEY + "traveller") : Component.literal(entry.name());
    }

    /** The day of the visit where the reader is, written their way. */
    static String date(long ts, FormatStyle style) {
        String code = Minecraft.getInstance().getLanguageManager().getSelected();
        Locale locale = code == null ? Locale.getDefault() : Locale.forLanguageTag(code.replace('_', '-'));
        return DateTimeFormatter.ofLocalizedDate(style).withLocale(locale).format(Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()));
    }

    static Component sentence(VisitSentence s) {
        return switch (s.kind()) {
            case PASSED -> line("passed");
            case FLOOR -> line("floor");
            case WALLS -> line("walls");
            case ROOF -> line("roof");
            case CHANGED -> line("changed");
            case FUELLED -> line("fuelled");
            case DIED -> named("died_to", entity(s.subject()), "died");
            case ADDED -> named("added", block(s.subject()), "changed");
            case BROKE -> named("broke", block(s.subject()), "changed");
            case LEFT -> named("left", item(s.subject()), "left_items");
            case TOOK -> named("took", item(s.subject()), "took_items");
        };
    }

    private static Component line(String key) {
        return Component.translatable(KEY + key);
    }

    /** The line naming {@code subject}, or the plain one when this game has no such thing (a mod it lacks). */
    private static Component named(String key, Optional<Component> subject, String plain) {
        return subject.<Component>map(name -> Component.translatable(KEY + key, name)).orElseGet(() -> line(plain));
    }

    private static Optional<Component> block(String id) {
        return Optional.ofNullable(ResourceLocation.tryParse(id)).flatMap(BuiltInRegistries.BLOCK::getOptional).map(Block::getName);
    }

    private static Optional<Component> item(String id) {
        return Optional.ofNullable(ResourceLocation.tryParse(id)).flatMap(BuiltInRegistries.ITEM::getOptional).map(Item::getDescription);
    }

    private static Optional<Component> entity(String id) {
        return Optional.ofNullable(ResourceLocation.tryParse(id)).flatMap(BuiltInRegistries.ENTITY_TYPE::getOptional).map(EntityType::getDescription);
    }
}
