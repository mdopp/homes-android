package cloud.dopp.homes

import cloud.dopp.homes.data.Card
import cloud.dopp.homes.ui.StartDevices
import cloud.dopp.homes.widget.DeviceIcons
import cloud.dopp.homes.widget.WidgetActionReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A lock on the start screen (#84): the door lock is a switchable domain (Homes'
 * `callDomains`), and everything that decides how it reads or what it does is pure
 * logic — the gate itself stays on the server (403 → confirm dialog).
 *
 * Two properties matter more than the rest: the row talks about the **bolt**,
 * never the door (there is no door sensor), and `unknown` — no MQTT retain
 * message yet after a broker or phone restart — must never read as
 * *abgeschlossen*. Homes' words hold both (mdopp/homes internal/geraetewort,
 * its test); here, that the row says them and guesses nothing without them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LockCardTest {

    private fun lock(state: String?, text: String? = null) = Card("lock.t", "Haustür", "lock", null, state, null, text = text)

    /** The row says Homes' words (mdopp/homes internal/geraetewort): the bolt, never the door. */
    @Test fun stateTextIsHomesWords() {
        assertEquals("abgeschlossen", StartDevices.stateText(lock("locked", "abgeschlossen")))
        assertEquals("aufgeschlossen", StartDevices.stateText(lock("unlocked", "aufgeschlossen")))
        assertEquals("schließt ab …", StartDevices.stateText(lock("locking", "schließt ab …")))
    }

    /**
     * From a Homes before its words the app guesses nothing: HA's state as it is. So an `unknown`
     * lock never reads as *abgeschlossen*, and a missing state is a dash.
     */
    @Test fun withoutHomesWordsNothingIsGuessed() {
        assertEquals("unknown", StartDevices.stateText(lock("unknown")))
        assertEquals("locked", StartDevices.stateText(lock("locked")))
        assertEquals("—", StartDevices.stateText(lock(null)))
        for (s in listOf("unknown", "unavailable", "jammed", null)) {
            assertNotEquals("state $s", "abgeschlossen", StartDevices.stateText(lock(s)))
        }
    }

    /**
     * The toggle's direction. `lock.open` unlatches the door — no tap may ever
     * reach it, so the toggle only ever names the bolt.
     */
    @Test fun toggleNeverReachesTheLatch() {
        assertEquals("lock.unlock", WidgetActionReceiver.lockToggleService("locked"))
        assertEquals("lock.unlock", WidgetActionReceiver.lockToggleService(" LOCKED "))
        // Anything that is not a confirmed "locked" secures instead — including
        // the unknown state, where guessing "unlock" would open the house.
        for (s in listOf("unlocked", "open", "jammed", "unknown", "", null)) {
            assertEquals("state $s", "lock.lock", WidgetActionReceiver.lockToggleService(s))
        }
        val all = listOf("locked", "unlocked", "open", "jammed", "unknown", null)
        for (s in all) assertNotEquals("lock.open", WidgetActionReceiver.lockToggleService(s))
    }

    /** The domain glyph is a door lock, not the generic device fallback. */
    @Test fun lockHasItsOwnIcon() {
        assertEquals(R.drawable.ic_door_lock, DeviceIcons.forDomain("lock"))
        assertNotEquals(DeviceIcons.forDomain("lock"), DeviceIcons.forDomain("cover"))
        assertNotEquals(DeviceIcons.forDomain("lock"), DeviceIcons.forDomain("unbekannt"))
    }
}
