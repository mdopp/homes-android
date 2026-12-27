package cloud.dopp.homes.neu

import android.content.pm.Signature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What counts as newer, and whose file may take the app's place. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VersionTest {
    @Test
    fun aFixedReleaseIsNewerThanTheBuildsBeforeIt() {
        for (hier in listOf("4.1.46", "4.1.47-dev.1050", "4.1.9", "4.0.99", "3.9.99")) assertEquals(hier, "4.1.47", Version.neuer("4.1.47", hier))
        for (hier in listOf("4.1.47", "4.1.48-dev.1051", "4.1.48", "4.2.0", "5.0.0")) assertNull(hier, Version.neuer("4.1.47", hier))
    }

    @Test
    fun whatIsNoFixedReleaseIsNeverOffered() {
        for (a in listOf(null, "", "v4.1.47", "4.1.47-dev.9", "4.1", "4.1.47/../x", "neu")) assertNull(a, Version.neuer(a, "4.1.1"))
        for (hier in listOf(null, "", "?", "0.0.0-local")) assertNull(hier, Version.neuer("4.1.47", hier))
    }

    @Test
    fun whoFollowsTheTestVersionsGetsEveryNewerOne() {
        val dev = "4.1.48-dev.1121"
        for (hier in listOf("4.1.47", "4.1.48-dev.1120", "4.1.48-dev.999")) assertEquals(hier, dev, Version.neuer(dev, hier, test = true))
        for (hier in listOf(dev, "4.1.48-dev.1122", "4.1.48", "4.1.49-dev.1")) assertNull(hier, Version.neuer(dev, hier, test = true))
        assertEquals("the release after it", "4.1.48", Version.neuer("4.1.48", dev, test = true))
        assertNull("only who asked for them", Version.neuer(dev, "4.1.47"))
        assertNull("no number", Version.neuer("4.1.48-dev.99999999999999999999", "4.1.47", test = true))
    }

    @Test
    fun onlyTheSameAppWithTheSameKeyAndNewerIsTaken() {
        val unser = setOf(Signature("30aa"))
        val hier = Paket("cloud.dopp.homes", "4.1.46", 100, unser)
        val neu = Paket("cloud.dopp.homes", "4.1.47", 101, unser)
        assertTrue(hier.nimmt(neu, "4.1.47"))
        assertFalse("not an app", hier.nimmt(null, "4.1.47"))
        assertFalse("another app", hier.nimmt(neu.copy(name = "org.example"), "4.1.47"))
        assertFalse("another version than offered", hier.nimmt(neu.copy(version = "4.1.45"), "4.1.47"))
        assertFalse("no higher build", hier.nimmt(neu.copy(code = 100), "4.1.47"))
        assertFalse("another key", hier.nimmt(neu.copy(schluessel = setOf(Signature("30bb"))), "4.1.47"))
        assertFalse("no key", hier.nimmt(neu.copy(schluessel = emptySet()), "4.1.47"))
        assertFalse("two times no key", hier.copy(schluessel = emptySet()).nimmt(neu.copy(schluessel = emptySet()), "4.1.47"))
    }
}
