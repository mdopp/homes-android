package cloud.dopp.homes.anzeige

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Since when Homes has not answered (owner 2026-12-30: „Bitte füge ein "seit" hinzu“). */
class Stumm {
    private var gutAm: Long? = null

    /** [gut]: it answered just now. The time in words, with the day when it was another one. */
    fun seit(gut: Boolean, jetzt: Long): String {
        val ab = gutAm.takeIf { !gut } ?: jetzt.also { gutAm = it }
        fun wort(muster: String, t: Long) = SimpleDateFormat(muster, Locale.GERMANY).format(Date(t))
        return wort(if (wort(TAG, ab) == wort(TAG, jetzt)) "HH:mm 'Uhr'" else "EEEE, HH:mm 'Uhr'", ab)
    }

    private companion object {
        const val TAG = "yyyyMMdd"
    }
}
