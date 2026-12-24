package cloud.dopp.homes.hoeren.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the phone knows without a net: it survives a restart, and the later position stands. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AblageTest {
    @get:Rule val ordner = TemporaryFolder()

    private val a by lazy { Ablage(ordner.root) }

    private fun folge(id: String, am: Long = 0, feed: String = FEED) =
        Stueck(Stueck.folgeId(feed, id), "Folge $id", "Lage", 1800.0, am, listOf(Teil(Stueck.folgeId(feed, id), "https://f.example/$id.mp3", 1800.0, 0)), feed)

    private fun abonniert(vararg stellen: Pair<String, Stelle>) =
        a.podcastsVonHomes(Wissen(listOf(Podcast(FEED, "Lage", emptyList())), emptyList(), stellen.toMap()))

    @Test
    fun everythingIsThereAfterARestart() {
        abonniert()
        a.folgen(Podcast(FEED, "", listOf(folge("2", 2), folge("1", 1))))
        a.buecherVonHomes(Wissen(emptyList(), listOf(Stueck(Stueck.buchId("b"), "Der Wal", "H. M.", 900.0, 0, emptyList())), emptyMap()))
        a.merken(folge("1").id, Stelle(60.0, 1800.0, false, 5, offen = true))
        a.immerNeueste(FEED, true)
        a.wuenschen(folge("1").id, Wunsch.WLAN)
        a.mitTempo(1.5f)
        a.spielt(folge("1").id)
        a.ordnen(Ordnung.DAZU)
        a.aufBox(folge("1").id to Box("media_player.x", "Küche"))
        val b = Ablage(ordner.root)
        assertEquals(a.podcasts, b.podcasts)
        assertEquals(a.buecher, b.buecher)
        assertEquals("b", b.buecher.single().buch)
        assertEquals(Stelle(60.0, 1800.0, false, 5, offen = true), b.stelle(folge("1").id))
        assertEquals(listOf(folge("1", 1)), b.begonnen())
        assertEquals(1.5f, b.tempo)
        assertEquals(Ordnung.DAZU, b.ordnung)
        assertEquals(folge("1").id to Box("media_player.x", "Küche"), b.auf)
        assertEquals(folge("1").id, b.zuletzt)
        assertEquals(Wunsch.WLAN, b.gewuenscht(folge("1").id))
        assertEquals(listOf(folge("2", 2)), b.neuesteFolgen())
    }

    @Test
    fun theLaterPositionStands() {
        val id = folge("1").id
        assertTrue(a.merken(id, Stelle(100.0, 1800.0, false, 10)))
        assertFalse(a.merken(id, Stelle(50.0, 1800.0, false, 9)))
        assertEquals(100.0, a.beginn(id), 0.0)
        a.merken(id, Stelle(120.0, 1800.0, false, 11, offen = true))
        a.merken(id, Stelle(120.0, 1800.0, false, 11)) // Homes has it now
        assertEquals(false, a.stelle(id)?.offen)
        a.wuenschen(id, Wunsch.JETZT)
        a.merken(id, Stelle(1800.0, 1800.0, true, 12))
        assertNull("a heard one need not stay here", a.gewuenscht(id))
        assertEquals("heard again, from the start", 0.0, a.beginn(id), 0.0)
    }

    @Test
    fun aBegunEpisodeStaysThoughTheFeedDroppedIt() {
        abonniert()
        a.folgen(Podcast(FEED, "", listOf(folge("1", 1), folge("2", 2), folge("3", 3))))
        a.merken(folge("1").id, Stelle(60.0, 1800.0, false, 5))
        a.wuenschen(folge("2").id, Wunsch.JETZT)
        a.folgen(Podcast(FEED, "", listOf(folge("4", 4))))
        assertEquals(listOf("4", "2", "1"), a.podcasts.single().folgen.map { it.folge })
    }

    @Test
    fun aSubscriptionEndedLeavesNothingWanted() {
        abonniert()
        a.folgen(Podcast(FEED, "", listOf(folge("1", 1))))
        a.wuenschen(folge("1").id, Wunsch.JETZT)
        a.immerNeueste(FEED, true)
        a.podcastsVonHomes(Wissen(emptyList(), emptyList(), emptyMap()))
        assertTrue(a.wuensche().isEmpty())
        assertFalse(a.irgendeineNeueste())
    }

    @Test
    fun aWishOfTheirOwnDoesNotWaitForWifi() {
        a.wuenschen("x", Wunsch.JETZT)
        a.wuenschen("x", Wunsch.WLAN)
        assertEquals(Wunsch.JETZT, a.gewuenscht("x"))
        a.wuenschen("y", Wunsch.WLAN)
        a.wuenschen("y", Wunsch.JETZT)
        assertEquals(Wunsch.JETZT, a.gewuenscht("y"))
    }

    private companion object {
        const val FEED = "https://f.example/rss"
    }
}
