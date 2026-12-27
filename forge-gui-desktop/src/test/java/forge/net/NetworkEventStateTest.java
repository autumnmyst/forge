package forge.net;

import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import forge.card.CardDb;
import forge.deck.Deck;
import forge.item.PaperCard;
import forge.model.FModel;
import forge.util.IHasForgeLog;

/**
 * Whether a network client is shown each event with a board it could have happened on.
 * <p>
 * A client is sent the game state with each batch of events and applies it before playing
 * them, and the animations read that board as they play each one. Cut a batch only once an
 * action is over, and a creature that died to combat damage is already in the graveyard, and
 * out of combat, as its blow is shown.
 */
public class NetworkEventStateTest implements IHasForgeLog {

    @BeforeClass
    public static void setUp() {
        TestUtils.ensureFModelInitialized();
    }

    // Fails if a client is shown a blow with its victim already dead, combat damage from a creature no longer attacking,
    // or a move with its card somewhere else, or is sent the opening hands in one batch
    @Test
    public void aClientSeesEachEventWithTheBoardItHappenedOn() {
        final Deck red = deck("Red creatures",
                "Mountain", 17, "Raging Goblin", 4, "Goblin Piker", 4, "Hill Giant", 4, "Gray Ogre", 4,
                "Shock", 4, "Lightning Bolt", 3);
        final Deck green = deck("Green creatures",
                "Forest", 17, "Llanowar Elves", 4, "Grizzly Bears", 4, "Elvish Warrior", 4, "Trained Armodon", 4,
                "Craw Wurm", 4, "Giant Growth", 3);

        final UnifiedNetworkHarness.GameResult result = new UnifiedNetworkHarness()
                .playerCount(2)
                .remoteClients(1)
                .decks(red, green)
                .gameTimeout(240000)
                .execute();

        Assert.assertTrue(result.gameStarted, "the game started: " + result.toSummary());
        Assert.assertTrue(result.gameCompleted, "the game finished: " + result.toSummary());
        netLog.info("Checked {} events against the board shown with them, over {} packets and {} bytes",
                result.momentsChecked, result.deltaPacketsReceived, result.totalDeltaBytes);
        Assert.assertTrue(result.momentsChecked > 50, "creatures fought and died: " + result.momentsChecked + " events checked");
        // Checked apart from the rest because it hangs on a mulligan: a hand drawn and put back in one batch shows its draws
        // with the cards in the library, and nothing else here notices the opening hands going out together
        Assert.assertTrue(result.movesWithGameStart >= 0 && result.movesWithGameStart <= 1,
                "the opening hands are sent a draw at a time, not with the game's start: " + result.movesWithGameStart + " moves came with it");
        Assert.assertTrue(result.momentMismatches.isEmpty(), result.momentMismatches.size() + " of " + result.momentsChecked
                + " events were shown with a board they could not have happened on: " + result.momentMismatches);
    }

    /** A deck of the named cards: name, count, name, count... */
    private static Deck deck(final String name, final Object... cards) {
        final CardDb db = FModel.getMagicDb().getCommonCards();
        final Deck deck = new Deck(name);
        for (int i = 0; i < cards.length; i += 2) {
            final PaperCard card = db.getCard((String) cards[i]);
            Assert.assertNotNull(card, "card " + cards[i]);
            deck.getMain().add(card, (Integer) cards[i + 1]);
        }
        return deck;
    }
}
