package cloud.dopp.homes.ui

import android.app.Activity
import android.content.Intent

/**
 * A tab whose part is a screen of its own (gestaltung ADR 0002, rule 3: a tab changes what stands below it, it never opens a
 * page; owner 2026-12-28: „Warum öffnet Automatisierungen in einem neuen Fenster statt als Tab“). It takes the other's
 * place without moving, its head as large as that one's, so back leaves the page and not the tab.
 */
internal object Reiter {
    private const val GROSS = "reiter_gross"

    fun wechseln(a: Activity, ziel: Class<out Activity>, kopf: Kopf?, mit: Intent.() -> Unit = {}) {
        a.startActivity(Intent(a, ziel).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION).putExtra(GROSS, kopf?.istGross == true).apply(mit))
        a.finish()
        @Suppress("DEPRECATION") // its successor names one screen's own way out, and here nothing is to move
        a.overridePendingTransition(0, 0)
    }

    /** Whether [a] was come to by its tab. */
    fun hier(a: Activity) = a.intent.hasExtra(GROSS)

    /** How large the head was there; null: not come to by a tab. */
    fun gross(a: Activity): Boolean? = if (hier(a)) a.intent.getBooleanExtra(GROSS, false) else null
}
