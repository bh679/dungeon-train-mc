package games.brennan.dungeontrain.advancement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.advancements.critereon.ContextAwarePredicate;
import net.minecraft.advancements.critereon.EntityPredicate;
import net.minecraft.advancements.critereon.SimpleCriterionTrigger;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

/**
 * Fires when the player performs a discrete gameplay action while riding /
 * exploring the train. The gameplay-tab analogue of
 * {@link EditorActionTrigger}: each advancement instance carries an
 * {@code actionId} string and the matching detection site fires
 * {@link #trigger(ServerPlayer, String)} with the same id. Vanilla
 * advancement dedupe keeps each milestone to a single grant per player, so
 * these are pure one-shot markers — the detection events may fire the same
 * id every scan without harm.
 *
 * <p>These advancements can be earned in any game mode; no per-trigger
 * game-mode handling is needed here. Cross-world persistence for the
 * {@code dungeon_train/} tree is centrally gated in {@code AchievementEvents}
 * via {@link games.brennan.dungeontrain.cheat.RunIntegrity#persistsAdvancement},
 * which blocks writing to the global profile only when the run has been
 * marked "Free Play" (cheated) — it does not block the advancement firing or
 * displaying live.</p>
 *
 * <p>Action ids in current use (Dungeon Train tab):
 * <ul>
 *   <li>{@code landed_on_tracks} — stood on the rail bed below the train</li>
 *   <li>{@code left_train} — off every carriage AND off the track corridor</li>
 *   <li>{@code returned_to_train} — re-boarded after getting off the carriage</li>
 *   <li>{@code used_pillar_stairs} — entered a bridge-pillar side staircase</li>
 *   <li>{@code used_tunnel_stairs} — entered a tunnel stairwell (surface entrance or shaft)</li>
 *   <li>{@code entered_portal_room} — stood in a portal room's body, past its corridor, for 5s</li>
 *   <li>{@code distant_portal_exit} — left a portal room by a corridor far from the way in</li>
 *   <li>{@code ate_edible_backpack} — ate an edible backpack (either size)</li>
 *   <li>{@code archive_unlock_<program>} — unlocked that Archive Bot program, or opened a bot with it
 *       already unlocked ({@code archivebot/archive/ArchiveAdvancements})</li>
 *   <li>{@code archive_printed_1} / {@code archive_printed_5} / {@code archive_printed_20} — printed that
 *       many read books from My Reads; also fired on every bot open so older prints catch up
 *       ({@code ArchiveAdvancements#grantPrints})</li>
 *   <li>{@code dungeon_chest_set_<n>} — bought set n (2 to 5) of the Dungeon Chest, or opened the chest
 *       owning it ({@code block/dungeonchest/DungeonChestAdvancements})</li>
 *   <li>{@code tribute_room_place} — placed a block in your own tribute room, live or on a death visit;
 *       unlocks the Tribute tab ({@code event/TributeRoomGuard#onPlaced})</li>
 *   <li>{@code crafted_upgraded_backpack} — crafted the 3×3 compressed backpack</li>
 *   <li>{@code maxed_backpack_slots} — unlocked every backpack slot the config allows</li>
 *   <li>{@code no_container_100_carts} / {@code no_container_1000_carts} — carriages
 *       travelled since the last chest/barrel open (decorated pots don't count)</li>
 *   <li>{@code no_break_100_carts} / {@code no_break_1000_carts} — carriages
 *       travelled since the last block broken (decorated pots DO count)</li>
 *   <li>{@code contained_loop} — died 1000+ carriages into a life that never opened an
 *       ender chest (fired from the death hook, not a live scan)</li>
 *   <li>{@code changed_engine_volume} — changed the train engine volume setting; the only
 *       id fired from a client report ({@code ClientActionPacket}) rather than server detection</li>
 *   <li>{@code void_starting_book} — threw a starting book off the train into the void
 *       ({@code StartingBookVoidToss})</li>
 *   <li>{@code retamed_drifted_pet} — tamed a stranger's pet that drifted in sitting in a carriage
 *       ({@code DriftedPetRetameEvents})</li>
 *   <li>{@code drift_fuel_engine} — put coal in a cold Drifting Engine Block of a drifting carriage or
 *       room; {@code drift_fuel_carriage} / {@code drift_fuel_room} — took a whole drifting carriage /
 *       dimensional room from no fuel to some ({@code block/engine/EngineFuelAdvancements})</li>
 *   <li>{@code market_listed} / {@code market_made_offer} — listed an item, left an offer at a Riding
 *       Trader; {@code market_accepted_offer} / {@code market_offer_accepted} — collected the payment from
 *       an offer the player accepted / the item their accepted offer won ({@code market/MarketAdvancements})</li>
 *   <li>{@code what_goes_up} — placed a gravity block that then fell up in the upside-down band
 *       ({@code UpsideDownFallUpCredit})</li>
 * </ul>
 *
 * <p>Dark Room tab ({@code enchiridion/}), the Live Feed and Vista TVs:
 * <ul>
 *   <li>{@code started_livestream} — went live wearing the camcorder ({@code LiveFeedEvents})</li>
 *   <li>{@code livestream_15_min} — streamed without a break for {@code threshold} minutes</li>
 *   <li>{@code livestream_total} — streamed for {@code thresholdTicks} in total, across every stream in every world</li>
 *   <li>{@code toggled_placed_tv} — switched a placed TV on or off with a click</li>
 *   <li>{@code switched_tv_channel} — clicked a placed TV from Stream 1 to Stream 2 while a second stream was live</li>
 *   <li>{@code toggled_held_tv} — switched a held TV on or off ({@code TvHeldTogglePacket})</li>
 *   <li>{@code held_tv_while_live} — switched a held TV on while livestreaming with the Live Eye</li>
 *   <li>{@code selfie_with_own_stream} — a Live Eye selfie with a TV showing your own stream behind you</li>
 *   <li>{@code tv_to_live_eye} — swapped a worn TV for a Live Eye while someone else was live, and went live</li>
 *   <li>{@code gifted_live_eye} — offered their Live Eye to a viewer who never had one ({@code LiveGiftClient})</li>
 *   <li>{@code voted_live_takeover} / {@code voted_live_takeover_winner} — cast a counted vote in a Live Eye
 *       takeover; voted for the side that won ({@code LiveTakeoverChat})</li>
 *   <li>{@code live_chat_from_tv} — sent a line to a stream's live chat while wearing a TV ({@code LiveChatBridge})</li>
 *   <li>{@code wore_tv} / {@code wore_tv_15_min} — put a TV on as a hat; kept it on for
 *       {@code threshold} minutes ({@code LiveTvAdvancements})</li>
 * </ul>
 *
 * <p>JSON shape:
 * <pre>{@code
 * { "trigger": "dungeontrain:gameplay_action",
 *   "conditions": { "actionId": "landed_on_tracks" } }
 * }</pre>
 */
public final class GameplayActionTrigger extends SimpleCriterionTrigger<GameplayActionTrigger.Instance> {

    @Override
    public Codec<Instance> codec() {
        return Instance.CODEC;
    }

    public void trigger(ServerPlayer player, String actionId) {
        trigger(player, instance -> instance.matches(actionId));
    }

    /**
     * @param threshold the requirement number for actions that are a milestone (carriages without
     *                  opening a chest, say). Not consulted here — the firing code compares its own
     *                  counter against it via {@code AdvancementRequirements} — but carried in the
     *                  JSON so the relay override and description argument treat these like every
     *                  other milestone. Empty for actions that are a plain event.
     */
    public record Instance(Optional<ContextAwarePredicate> player, String actionId, Optional<Integer> threshold)
        implements SimpleCriterionTrigger.SimpleInstance {

        public static final Codec<Instance> CODEC = RecordCodecBuilder.create(in -> in.group(
            EntityPredicate.ADVANCEMENT_CODEC.optionalFieldOf("player").forGetter(Instance::player),
            Codec.STRING.fieldOf("actionId").forGetter(Instance::actionId),
            Codec.INT.optionalFieldOf("threshold").forGetter(Instance::threshold)
        ).apply(in, Instance::new));

        public boolean matches(String firedActionId) {
            return actionId.equals(firedActionId);
        }
    }
}
