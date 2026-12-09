package cloud.dopp.homes.ui

import cloud.dopp.homes.data.Card
import cloud.dopp.homes.data.SENSITIVE_COVER_CLASSES
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A favorite's fine controls on the start screen (owner, 2026-11-03: „Hoch,
 * runter, heller, dunkler, …“), the ones Homes' devices page offers
 * (mdopp/homes `internal/pages/raeume.go`, `regler.go`, `medien.go`): a lamp
 * that is on its brightness, a cover Hoch, Stopp, Runter and its position, a
 * heating kälter and wärmer, a player Pause or Weiter, Leiser and Lauter. A
 * lock has none here: its tap opens its chooser. A colour lamp's sheet has
 * its colour chips too ([farben], owner 2026-12-09).
 *
 * A level ([Slider]) is never a slider on the row (owner, 2026-11-03: a
 * scroll moved them, homes#230): the row says it („an · 60 %“), the „60 %“
 * opens [LevelSheet] with the large slider and its [Slider.steps]. A lamp
 * that is off says „aus“ as its level ([Slider.off], owner 2026-11-04), so
 * its sheet opens too.
 *
 * Every control is one `/napi/ha/call` on the card's own entity; Homes' rule
 * (`schalter.Do`) still decides each. Like the page, a cover offers its
 * buttons and position only when its class is named and is not a garage, a
 * door or a gate; such a cover keeps its tap and the one confirmation dialog.
 * Pure: JVM-testable.
 */
object DeviceControls {

    /** One button: [label], the dotted [service], its [data] (null: none). */
    data class Button(val label: String, val service: String, val data: Map<String, Any>? = null)

    /** A quick level in the sheet: „50 %“, „Zu“. */
    data class Step(val label: String, val value: Int)

    /**
     * A colour chip in a colour lamp's sheet (owner, 2026-12-09: „Du hast mir nirgends in der App die
     * Möglichkeit gelassen die Farbe anzupassen.“): its words, its [swatch] (the lamp's colour, ARGB),
     * the one `light.turn_on` it makes ([data]: `color_temp_kelvin` or `rgb_color`, which also turns a
     * lamp on that was off) and whether the lamp shows it [jetzt].
     */
    data class Farbe(val label: String, val swatch: Int, val data: Map<String, Any>, val jetzt: Boolean)

    /**
     * A 0–100 level at [value]; a pick of `v` calls [service] with [key] = v,
     * 0 calls [zero] when set. [steps] are the sheet's quick levels, each one call.
     * [off] is what the row and the sheet say at 0 („aus“), instead of „0 %“.
     */
    data class Slider(
        val label: String,
        val value: Int,
        val service: String,
        val key: String,
        val zero: String? = null,
        val steps: List<Step> = emptyList(),
        val off: String? = null,
        /** A colour lamp's chips under the steps (owner 2026-12-09); none for anything else. */
        val farben: List<Farbe> = emptyList(),
    ) {
        /** The level [v] as the row and the sheet say it: „60 %“, or [off] at 0. */
        fun says(v: Int = value): String = if (v <= 0 && off != null) off else StartDevices.percent(v)

        /** The call a pick of [v] makes: (service, data). */
        fun call(v: Int): Pair<String, Map<String, Any>?> {
            val at = v.coerceIn(0, 100)
            return if (at == 0 && zero != null) zero to null else service to mapOf(key to at)
        }
    }

    data class Controls(val buttons: List<Button> = emptyList(), val slider: Slider? = null) {
        val none: Boolean get() = buttons.isEmpty() && slider == null
    }

    // HA's supported_features bits (CoverEntityFeature, MediaPlayerEntityFeature)
    private const val COVER_OPEN = 1
    private const val COVER_CLOSE = 2
    private const val COVER_POSITION = 4
    private const val COVER_STOP = 8
    private const val MEDIA_PAUSE = 1
    private const val MEDIA_VOLUME_SET = 4
    private const val MEDIA_VOLUME_STEP = 1024
    private const val MEDIA_PLAY = 16384

    /** The state HA says, or null when [card] does not answer or nothing is known. */
    private fun answer(card: Card): String? =
        card.state?.trim()?.lowercase(Locale.ROOT)?.takeIf { it != "unavailable" && it != "unknown" }

    fun of(card: Card): Controls {
        val state = answer(card) ?: return Controls()
        return when (card.domain) {
            "light" -> light(card, state)
            "cover" -> cover(card)
            "climate" -> climate(card, state)
            "media_player" -> media(card, state)
            else -> Controls()
        }
    }

    /** A lamp's quick levels, as on Homes' sheet. */
    private val LIGHT_STEPS = listOf(Step("25 %", 25), Step("50 %", 50), Step("75 %", 75), Step("100 %", 100))

    /** A cover's quick levels, as on Homes' sheet. */
    private val COVER_STEPS = listOf(Step("Auf", 100), Step("½", 50), Step("Zu", 0))

    /**
     * A lamp HA can dim (a brightness, or a colour mode other than on/off):
     * its brightness, 0 turns it off. Off, its level says „aus“ (owner,
     * 2026-11-04: at 0 % there was nothing to open the sheet with), and a
     * pick turns it on at that level in one call.
     */
    private fun light(card: Card, state: String): Controls {
        val dims = card.brightness != null || card.colorModes.any { it != "onoff" && it != "unknown" }
        if (!dims || state != "on" && state != "off") return Controls()
        val value = if (state == "on") card.brightnessPct ?: 0 else 0
        val off = "aus".takeIf { state == "off" }
        return Controls(
            slider = Slider("Helligkeit", value, "light.turn_on", "brightness_pct", zero = "light.turn_off", steps = LIGHT_STEPS, off = off, farben = farben(card)),
        )
    }

    /** One chip: a white by its [kelvin], or a colour (kelvin 0) whose rgb_color is its [swatch]. As Homes' `internal/pages/lampenfarbe.go`. */
    private class Lampenfarbe(val label: String, val kelvin: Int, val swatch: Int) {
        val rgb: List<Int> get() = listOf(swatch shr 16 and 0xFF, swatch shr 8 and 0xFF, swatch and 0xFF)
        val data: Map<String, Any> get() = if (kelvin > 0) mapOf("color_temp_kelvin" to kelvin) else mapOf("rgb_color" to rgb)
    }

    private val LAMPENFARBEN = listOf(
        Lampenfarbe("Warmweiß", 2700, 0xFFFFC98A.toInt()),
        Lampenfarbe("Neutral", 4000, 0xFFFFF1DC.toInt()),
        Lampenfarbe("Kaltweiß", 6500, 0xFFE4EEFF.toInt()),
        Lampenfarbe("Rot", 0, 0xFFFF0000.toInt()),
        Lampenfarbe("Orange", 0, 0xFFFF8000.toInt()),
        Lampenfarbe("Gelb", 0, 0xFFFFD500.toInt()),
        Lampenfarbe("Grün", 0, 0xFF00FF00.toInt()),
        Lampenfarbe("Blau", 0, 0xFF0000FF.toInt()),
        Lampenfarbe("Lila", 0, 0xFF9900FF.toInt()),
        Lampenfarbe("Pink", 0, 0xFFFF0099.toInt()),
    )

    /** HA's colour modes: a white by kelvin needs one of [WEISS_MODI], a colour one of [FARB_MODI]. */
    private val FARB_MODI = setOf("hs", "xy", "rgb", "rgbw", "rgbww")
    private val WEISS_MODI = FARB_MODI + "color_temp"

    /**
     * A lamp's chips as its `supported_color_modes` allow — the whites for colour temperature or colour,
     * the colours for colour — the one it shows now marked ([jetzt]); none for a lamp that only dims.
     */
    private fun farben(card: Card): List<Farbe> {
        val weiss = card.colorModes.any { it in WEISS_MODI }
        val farbe = card.colorModes.any { it in FARB_MODI }
        val now = jetzt(card)
        return LAMPENFARBEN.filter { if (it.kelvin > 0) weiss else farbe }.map { Farbe(it.label, it.swatch, it.data, it.label == now) }
    }

    /**
     * The chip a lamp that is on shows now, by its label: the nearest white by kelvin, or the nearest colour
     * by hue within 25° while it is clearly coloured; null for none. As Homes' `lampeJetzt`.
     */
    private fun jetzt(card: Card): String? {
        if (answer(card) != "on") return null
        val mode = card.colorMode?.lowercase(Locale.ROOT)
        if (mode == "color_temp") {
            val k = card.colorTempK ?: return null
            return LAMPENFARBEN.filter { it.kelvin > 0 }.minByOrNull { abs(it.kelvin - k) }?.label
        }
        val rgb = card.rgb ?: return null
        if (mode !in FARB_MODI) return null
        val (h, sat) = farbton(rgb)
        if (sat < 0.4) return null
        return LAMPENFARBEN.filter { it.kelvin == 0 }
            .map { it.label to abstand(h, farbton(it.rgb).first) }
            .filter { it.second <= 25.0 }
            .minByOrNull { it.second }?.first
    }

    private fun abstand(a: Double, b: Double): Double = abs(a - b).let { min(it, 360 - it) }

    /** An rgb colour's hue in degrees and its saturation, 0–1. */
    private fun farbton(c: List<Int>): Pair<Double, Double> {
        val (r, g, b) = c.map { it.toDouble() }
        val hi = max(r, max(g, b))
        val d = hi - min(r, min(g, b))
        if (hi <= 0 || d == 0.0) return 0.0 to 0.0
        val h = when (hi) {
            r -> ((g - b) / d).mod(6.0)
            g -> (b - r) / d + 2
            else -> (r - g) / d + 4
        }
        return (h * 60 + 360).mod(360.0) to d / hi
    }

    /** A cover Homes opens freely: what HA says it can, and its position when it reports one. */
    private fun coverFree(card: Card): Boolean {
        val dc = card.deviceClass?.trim()?.lowercase(Locale.ROOT)
        return !dc.isNullOrEmpty() && dc !in SENSITIVE_COVER_CLASSES
    }

    /** What HA says a cover can, all of them when it says nothing. */
    private fun coverFeatures(card: Card) = card.supportedFeatures ?: (COVER_OPEN or COVER_CLOSE or COVER_POSITION or COVER_STOP)

    /**
     * A cover's Hoch, Stopp and Runter as HA says it can — a garage's and a
     * gate's too (owner, 2026-11-04: the tile's ▲ ■ ▼): each is one call
     * without data, so Homes' rule still asks before it opens one, in the one
     * dialog. Empty for anything else and for a cover that does not answer.
     */
    fun coverButtons(card: Card): List<Button> {
        if (card.domain != "cover" || answer(card) == null) return emptyList()
        val f = coverFeatures(card)
        return listOf(
            Triple(COVER_OPEN, "Hoch", "cover.open_cover"),
            Triple(COVER_STOP, "Stopp", "cover.stop_cover"),
            Triple(COVER_CLOSE, "Runter", "cover.close_cover"),
        ).filter { f and it.first != 0 }.map { Button(it.second, it.third) }
    }

    private fun cover(card: Card): Controls {
        if (!coverFree(card)) return Controls()
        val f = coverFeatures(card)
        val buttons = coverButtons(card)
        val slider = card.position?.takeIf { f and COVER_POSITION != 0 }
            ?.let { Slider("Position", it.coerceIn(0, 100), "cover.set_cover_position", "position", steps = COVER_STEPS) }
        return Controls(buttons, slider)
    }

    /** A heating that is on with a setpoint: kälter and wärmer by its step, within its bounds. */
    private fun climate(card: Card, state: String): Controls {
        val now = card.setpoint ?: return Controls()
        if (state == "off") return Controls()
        val step = card.tempStep ?: 0.5
        val lo = card.minTemp ?: Double.NEGATIVE_INFINITY
        val hi = card.maxTemp ?: Double.POSITIVE_INFINITY
        fun to(v: Double) = mapOf<String, Any>("temperature" to (v / step).roundToInt() * step)
        val out = mutableListOf<Button>()
        if (now - step >= lo) out += Button("Kälter", "climate.set_temperature", to(now - step))
        if (now + step <= hi) out += Button("Wärmer", "climate.set_temperature", to(now + step))
        return Controls(out)
    }

    /** A playing or paused player: Pause or Weiter, then Leiser and Lauter, each as HA says it can. */
    private fun media(card: Card, state: String): Controls {
        if (state != "playing" && state != "paused") return Controls()
        val f = card.supportedFeatures ?: 0
        val out = mutableListOf<Button>()
        if (state == "playing" && f and MEDIA_PAUSE != 0) out += Button("Pause", "media_player.media_pause")
        if (state == "paused" && f and MEDIA_PLAY != 0) out += Button("Weiter", "media_player.media_play")
        if (f and (MEDIA_VOLUME_SET or MEDIA_VOLUME_STEP) != 0) {
            out += Button("Leiser", "media_player.volume_down")
            out += Button("Lauter", "media_player.volume_up")
        }
        return Controls(out)
    }
}
