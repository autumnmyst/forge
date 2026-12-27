package forge.net;

import forge.game.GameView;
import forge.game.card.CardView;
import forge.game.event.GameEvent;
import forge.game.event.GameEventCardChangeZone;
import forge.game.event.GameEventCardDamaged;
import forge.game.event.GameEventPlayerDamaged;
import forge.game.zone.ZoneType;
import forge.trackable.TrackableTypes;

/**
 * Whether the board an event is shown with is one it could have happened on.
 * <p>
 * A client, or a replay, applies the state sent with a batch of events before playing them,
 * so every event in the batch is shown with the board as it was when the batch was cut. The
 * animations read that board as they play each event, so a batch cut once the action is over
 * shows a creature already dead as the blow that killed it lands.
 * <p>
 * The board is each card as the viewer now holds it, looked up by id. The event's own card can
 * be an older copy: a move carries the card as it was before it, so it still says where it
 * came from.
 */
public final class EventBoardCheck {
    private EventBoardCheck() {
    }

    /** Whether {@link #check} has anything to say about this kind of event. */
    public static boolean applies(final GameEvent event) {
        return event instanceof GameEventCardDamaged damaged && damaged.card() != null
                || event instanceof GameEventPlayerDamaged hit && hit.combat() && hit.source() != null
                || event instanceof GameEventCardChangeZone move && move.card() != null && move.to() != null;
    }

    /** What is wrong with the board {@code event} is shown with, or null if it could have happened on it. */
    public static String check(final GameEvent event, final GameView view) {
        if (event instanceof GameEventCardDamaged e && e.card() != null) {
            final CardView card = current(e.card(), view);
            return card.getZone() == ZoneType.Battlefield ? null
                    : "damage to " + card + " shown with it in " + card.getZone();
        }
        if (event instanceof GameEventPlayerDamaged e && e.combat() && e.source() != null) {
            final CardView source = current(e.source(), view);
            return source.isAttacking() ? null
                    : "combat damage from " + source + " shown with it not attacking, in " + source.getZone();
        }
        if (event instanceof GameEventCardChangeZone e && e.card() != null && e.to() != null) {
            final CardView card = current(e.card(), view);
            return card.getZone() == e.to().zoneType() ? null
                    : "move of " + card + " to " + e.to().zoneType() + " shown with it in " + card.getZone();
        }
        return null;
    }

    private static CardView current(final CardView card, final GameView view) {
        final CardView now = view == null || view.getTracker() == null ? null
                : view.getTracker().getObj(TrackableTypes.CardViewType, card.getId());
        return now != null ? now : card;
    }
}
