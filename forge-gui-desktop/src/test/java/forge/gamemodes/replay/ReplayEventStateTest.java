package forge.gamemodes.replay;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.testng.AssertJUnit;
import org.testng.annotations.Test;

import forge.ai.AITest;
import forge.ai.ComputerUtil;
import forge.game.Game;
import forge.game.GameType;
import forge.game.card.Card;
import forge.game.event.GameEvent;
import forge.game.event.GameEventGameStarted;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;
import forge.gamemodes.net.DeltaPacket;
import forge.gamemodes.net.client.ReplayPlayer;
import forge.gui.control.GameEventForwarder;
import forge.net.EventBoardCheck;
import forge.net.HeadlessNetworkGuiGame;
import forge.trackable.TrackableCollection;

/**
 * A replay is recorded by the same GUI a network client is sent the game through, and played back through the same
 * client, so its animations read the board each event is shown with just as a client's do.
 */
public class ReplayEventStateTest extends AITest {

    /** Watches a replay as a match screen does, checking each event against the board it is shown with. */
    private static final class Viewer extends HeadlessNetworkGuiGame {
        final AtomicInteger deltas = new AtomicInteger();
        final AtomicInteger checked = new AtomicInteger();
        final List<String> wrong = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void applyDelta(final DeltaPacket packet) {
            super.applyDelta(packet);
            deltas.incrementAndGet();
        }

        @Override
        public void handleGameEvents(final List<GameEvent> events) {
            for (final GameEvent event : events) {
                if (EventBoardCheck.applies(event)) {
                    checked.incrementAndGet();
                    final String w = EventBoardCheck.check(event, getGameView());
                    if (w != null) {
                        wrong.add(w);
                    }
                }
            }
            super.handleGameEvents(events);
        }
    }

    // Fails if a replay shows a sweeper's blows landing on creatures already dead, or a move with its card somewhere else
    @Test
    public void aReplayShowsEachEventWithTheBoardItHappenedOn() throws Exception {
        final Game game = initAndCreateGame();
        final Player ai = game.getPlayers().get(1);
        final Player opponent = game.getPlayers().get(0);
        addCards("Mountain", 2, ai);
        addCard("Hill Giant", ai);
        addCard("Raging Goblin", ai);
        addCard("Craw Wurm", opponent);
        addCard("Grizzly Bears", opponent);
        addCard("Llanowar Elves", opponent);
        final Card sweep = addCardToZone("Pyroclasm", ai, ZoneType.Hand);
        fillLibrary(ai, 5);
        fillLibrary(opponent, 5);
        game.getAction().checkStateEffects(true);

        final File file = File.createTempFile("replay-moments", ReplayStore.EXTENSION);
        final Viewer viewer = new Viewer();
        try {
            final ReplayRecorder recorder = new ReplayRecorder(file, "Moments");
            final RecordingGuiGame recording = new RecordingGuiGame(recorder);
            final GameEventForwarder forwarder = new GameEventForwarder(recording);
            recording.setGameView(game.getView());
            recording.setForwarder(forwarder);
            game.subscribeToEvents(forwarder);
            recording.openView(new TrackableCollection<>(opponent.getView()));
            // A recording starts with its game, and from the game's start its events are sent with the board
            game.fireEvent(new GameEventGameStarted(GameType.Constructed, ai, game.getPlayers()));

            final SpellAbility cast = sweep.getSpellAbilities().get(0);
            cast.setActivatingPlayer(ai);
            AssertJUnit.assertTrue(ComputerUtil.playStack(cast, ai, game));
            playUntilStackClear(game);
            playUntilNextTurn(game);
            recording.shutdownForwarder();
            recorder.close();
            AssertJUnit.assertFalse("the recording was written", recorder.hasFailed());

            ReplayPlayer.play(file, viewer);
            // Played back paced as recorded, so it is over once the frames stop coming
            int last = -1;
            for (int i = 0; i < 100 && viewer.deltas.get() != last; i++) {
                last = viewer.deltas.get();
                Thread.sleep(500);
            }
        } finally {
            ReplayPlayer.stopFor(viewer, false);
            file.delete();
        }

        AssertJUnit.assertTrue("the replay showed the sweeper and what followed: " + viewer.checked.get() + " events checked",
                viewer.checked.get() >= 6);
        AssertJUnit.assertTrue(viewer.wrong.size() + " of " + viewer.checked.get()
                + " events were shown with a board they could not have happened on: " + viewer.wrong, viewer.wrong.isEmpty());
    }
}
