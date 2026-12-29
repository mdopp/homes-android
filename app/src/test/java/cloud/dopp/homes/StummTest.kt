package cloud.dopp.homes

import cloud.dopp.homes.anzeige.Stumm
import java.util.GregorianCalendar
import org.junit.Assert.assertEquals
import org.junit.Test

class StummTest {
    private fun um(tag: Int, stunde: Int, minute: Int) = GregorianCalendar(2026, 11, tag, stunde, minute).timeInMillis

    @Test
    fun sinceHomesLastAnswered() {
        val s = Stumm()
        s.seit(true, um(29, 23, 17))
        assertEquals("23:17 Uhr", s.seit(false, um(29, 23, 20)))
        assertEquals("23:17 Uhr", s.seit(false, um(29, 23, 59)))
        assertEquals("Dienstag, 23:17 Uhr", s.seit(false, um(30, 7, 0)))
        s.seit(true, um(30, 7, 1))
        assertEquals("08:00 Uhr", Stumm().seit(false, um(30, 8, 0)))
        assertEquals("07:01 Uhr", s.seit(false, um(30, 8, 0)))
    }

    @Test
    fun neverAnsweredCountsFromTheFirstTry() {
        val s = Stumm()
        s.seit(false, um(30, 8, 0))
        assertEquals("08:00 Uhr", s.seit(false, um(30, 8, 5)))
    }
}
