package forge.gui.control;

import com.google.common.eventbus.Subscribe;
import forge.game.event.EventValueChangeType;
import forge.game.event.GameEvent;
import forge.game.event.GameEventCardChangeZone;
import forge.game.event.GameEventCardCounters;
import forge.game.event.GameEventCardDamaged;
import forge.game.event.GameEventCardStatsChanged;
import forge.game.event.GameEventGameStarted;
import forge.game.event.GameEventPlayerDamaged;
import forge.game.event.GameEventPlayerPriority;
import forge.game.event.GameEventReplacementApplied;
import forge.game.event.GameEventSpellAbilityCast;
import forge.game.event.GameEventSpellRemovedFromStack;
import forge.game.event.GameEventSpellResolved;
import forge.game.event.GameEventSpellResolving;
import forge.game.event.GameEventTurnEnded;
import forge.game.event.GameEventZone;
import forge.game.zone.ZoneType;
import forge.gui.interfaces.IGuiGame;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Observable;
import java.util.Observer;
import java.util.Set;

/**
 * Buffers game events and flushes them to the GUI in batches.
 *
 * <p>Flush triggers (all on the game thread):
 * <ul>
 *   <li>Priority: a player receives it once the game has settled, so a batch holds whole actions
 *       and what one player did is sent before anyone chooses what to do next. A pass with nothing
 *       but redraw hints since the last batch sends nothing</li>
 *   <li>End of turn: normally no player receives priority in the cleanup step, so what happened in
 *       it is sent before the turn ends and never travels with the next turn's start</li>
 *   <li>Input queue change: registered as {@link Observer} on player InputQueues,
 *       ensuring events are delivered before the game thread blocks for input</li>
 *   <li>Sync points: explicit {@link #flush()} from {@code flushPendingEvents()}</li>
 *   <li>Moments, for a GUI that {@link IGuiGame#cutsBatchesAtMoments() asks for them}: an event an
 *       animation reads the board at ends its batch, so the state sent with it is the state it
 *       happened in. Not while a card is between zones, though: one is put in its new zone, has
 *       the static abilities there take hold of it and the counters it enters with placed, and
 *       only then is its move announced, so a cut at those would send it moved with no move</li>
 * </ul>
 *
 * <p>No daemon thread — all delta collection runs on the game thread to avoid race issues.
 */
public class GameEventForwarder implements Observer {
    private final IGuiGame gui;
    private final List<GameEvent> pendingEvents = new ArrayList<>();
    /**
     * Whether anything but a redraw hint has happened since the last batch cut at priority, end of
     * turn or input, which is what makes a pass of priority worth a batch. A cut at a moment leaves
     * it set: the action is not over, and the pass that ends it still has to be sent.
     */
    private boolean somethingHappened;
    /**
     * Cards put in or taken out of a zone whose move has not been announced yet. A card that never
     * gets one, such as a token ceasing to exist, only holds the cuts back until the next flush.
     */
    private final Set<Integer> moving = new HashSet<>();
    /** Whether the game's start is among the events waiting to be sent. */
    private boolean startPending;

    public GameEventForwarder(IGuiGame gui) {
        this.gui = gui;
    }

    @Subscribe
    public void receiveGameEvent(GameEvent ev) {
        if (ev instanceof GameEventTurnEnded && somethingHappened) {
            flush();
        }
        pendingEvents.add(ev);
        startPending |= ev instanceof GameEventGameStarted;
        if (ev instanceof GameEventZone z && z.card() != null && z.sa() == null
                && (z.mode() == EventValueChangeType.Added || z.mode() == EventValueChangeType.Removed)) {
            moving.add(z.card().getId());
        } else if (ev instanceof GameEventCardChangeZone move && move.card() != null) {
            moving.remove(move.card().getId());
        }
        if (!(ev instanceof GameEventPlayerPriority)) {
            somethingHappened |= !ev.isRedrawHint();
            if (isMoment(ev) && moving.isEmpty() && gui.cutsBatchesAtMoments()) {
                send();
            }
        } else if (somethingHappened) {
            flush();
        }
    }

    /**
     * Whether an animation reads the board when this event is shown, beyond what the event
     * itself carries: whether a source is attacking or blocking as its damage lands, whether a
     * card is still on the battlefield as it changes, what the stack holds as a spell joins or
     * leaves it, how a card looked as it moved.
     * <p>
     * Not a spell's move to the stack. Nothing is read there, and nothing in the view holds the
     * card until its cast is done and it is a stack item, so a cut there would send it gone from
     * its hand with no new zone. The cast that follows is the moment for it.
     */
    static boolean isMoment(final GameEvent ev) {
        return ev instanceof GameEventCardDamaged
                || ev instanceof GameEventPlayerDamaged
                || ev instanceof GameEventCardChangeZone move && (move.to() == null || move.to().zoneType() != ZoneType.Stack)
                || ev instanceof GameEventSpellAbilityCast
                || ev instanceof GameEventSpellResolving
                || ev instanceof GameEventSpellResolved
                || ev instanceof GameEventSpellRemovedFromStack
                || ev instanceof GameEventCardStatsChanged
                || ev instanceof GameEventCardCounters
                || ev instanceof GameEventReplacementApplied;
    }

    public void flush() {
        somethingHappened = false;
        moving.clear();
        send();
    }

    private void send() {
        if (pendingEvents.isEmpty()) {
            return;
        }
        List<GameEvent> batch = new ArrayList<>(pendingEvents);
        pendingEvents.clear();
        startPending = false;
        gui.handleGameEvents(batch);
    }

    public boolean hasPendingEvents() {
        return !pendingEvents.isEmpty();
    }

    /** Whether the game's start is among the events waiting to be sent, so the next batch is the first of the game. */
    public boolean holdsGameStart() {
        return startPending;
    }

    /**
     * Called when an InputQueue changes (setInput/removeInput).
     * Flushes any pending events on the game thread before it blocks for input.
     */
    @Override
    public void update(Observable o, Object arg) {
        flush();
    }

}
