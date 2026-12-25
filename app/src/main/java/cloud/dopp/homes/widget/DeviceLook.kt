package cloud.dopp.homes.widget

import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Card

/**
 * How the device widget shows its device: a picture first (owner,
 * 2026-11-03: „Das Garagentor Widget ist viel schlechter als früher. Kaum noch
 * benutzbar. Viel Text statt Bildern.“). The state is told by the picture's
 * silhouette — a garage door down or up, a shutter down or up, a bulb lit or
 * dark, the padlock's shackle — and again by its colour, so neither has to
 * stand alone (#91). Words only where a picture cannot say it: a reading, a
 * position in between, a device that does not answer.
 *
 * The colours are gestaltung's tokens as Homes' tiles use them (kacheln.go `farben`): warn on, playing or open,
 * ok shut and locked, the accent a latch pulled, bad jammed, muted off and on its way, faint nothing known.
 * Pure → JVM-testable: [Ton.farbe] in the app's theme, [Ton.dunkel] on the widgets' dark ground,
 * its green the launcher icons' own (owner 2026-12-24: „schau dir aber auch noch einmal die Farben an“).
 */
object DeviceLook {
    enum class Ton(@ColorRes val farbe: Int, @ColorRes val dunkel: Int) {
        WARN(R.color.gestaltung_warn, R.color.gestaltung_dunkel_warn),
        OK(R.color.gestaltung_ok, R.color.terminal_green),
        ACCENT(R.color.gestaltung_accent, R.color.gestaltung_dunkel_accent),
        BAD(R.color.gestaltung_bad, R.color.gestaltung_dunkel_bad),
        MUTED(R.color.gestaltung_muted, R.color.gestaltung_dunkel_muted),
        FAINT(R.color.gestaltung_faint, R.color.gestaltung_dunkel_faint),
    }

    /** A garage or a gate ([DeviceIcons.isGarage]): a cover whose open is worth noticing. */
    private fun isGarage(domain: String?, deviceClass: String?): Boolean = domain == "cover" && DeviceIcons.isGarage(deviceClass)

    /** Home Assistant's word for a device that does not answer. */
    private const val WEG = "unavailable"

    private fun norm(state: String?) = state?.trim()?.lowercase()

    /** The picture of [domain] (with [deviceClass]) in [state]. */
    @DrawableRes
    fun icon(domain: String?, deviceClass: String?, state: String?): Int {
        val s = norm(state)
        return when {
            domain == "lock" -> DeviceIcons.forLockState(s)
            domain == "cover" -> DeviceIcons.forCover(deviceClass, s)
            domain == "light" -> if (s == "on") R.drawable.ic_light_on else R.drawable.ic_light_off
            else -> DeviceIcons.forDomain(domain)
        }
    }

    /** The picture's colour: [card] null is nothing known yet. */
    fun tint(domain: String?, deviceClass: String?, card: Card?): Ton {
        if (card == null) return Ton.FAINT
        val s = norm(card.state)
        if (s == null || s == WEG || s == "unknown") return Ton.FAINT
        return when {
            domain == "lock" -> when (s) {
                "locked" -> Ton.OK
                "open" -> Ton.ACCENT
                "jammed" -> Ton.BAD
                else -> Ton.MUTED // „unlocked“ too: the everyday state here, no warning (owner 2026-12-25)
            }
            domain == "cover" -> when (s) {
                "open" -> Ton.WARN
                "closed" -> if (isGarage(domain, deviceClass)) Ton.OK else Ton.MUTED
                else -> Ton.MUTED
            }
            domain == "vacuum" -> when (s) { // owner 2026-12-16: „wenn er saugt ist er aktiv also farblich gehighlighted“
                "cleaning", "returning" -> Ton.WARN
                "error" -> Ton.BAD // stuck, as a jammed lock
                else -> Ton.MUTED
            }
            card.isOn || s == "playing" -> Ton.WARN
            domain == "climate" && s != "off" -> Ton.WARN
            else -> Ton.MUTED
        }
    }

    /**
     * Does the tile need its state in words even where room is short? Only
     * where the picture cannot say it: a reading (a temperature, a heating),
     * a shutter in between, a device that does not answer or is not known.
     */
    fun needsWords(card: Card?): Boolean {
        if (card == null) return true
        val s = norm(card.state)
        if (s == null || s == WEG || s == "unknown" || s == "jammed") return true
        return when (card.domain) {
            "light", "switch", "lock", "fan", "input_boolean" -> false
            "cover" -> card.position?.let { it in 1..99 } == true
            else -> true
        }
    }

    /**
     * The name as one short line: a trailing or leading word that only
     * repeats the start of another (the room HA appends, „Garagentor Garage“)
     * goes — „Garagentor“. A name that is nothing else stays as it is.
     */
    fun shortName(name: String): String {
        val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size < 2) return name.trim()
        fun repeats(w: String, rest: List<String>) = w.length >= 3 && rest.any { it.startsWith(w, ignoreCase = true) }
        val last = words.last()
        if (repeats(last, words.dropLast(1))) return words.dropLast(1).joinToString(" ")
        val first = words.first()
        if (repeats(first, words.drop(1))) return words.drop(1).joinToString(" ")
        return words.joinToString(" ")
    }

    /**
     * The state in the fewest words, for one narrow cell: a heating's
     * temperature alone, a shutter's position alone (its picture says open);
     * else [full], the start screen's words.
     */
    fun compactWords(card: Card, full: String): String = when {
        norm(card.state) == WEG -> "offline" // „nicht erreichbar“ is cut off in one cell
        card.domain == "climate" && card.temperature != null -> String.format(java.util.Locale.GERMANY, "%.1f °C", card.temperature)
        card.domain == "cover" && card.position in 1..99 -> "${card.position} %"
        else -> full
    }

    /** A level to show as a bar: a lit lamp's brightness, a shutter's position in between; else null. */
    fun level(card: Card?): Int? = when {
        card == null -> null
        card.domain == "light" && card.isOn -> card.brightnessPct
        card.domain == "cover" -> card.position?.takeIf { it in 1..99 }
        else -> null
    }
}
