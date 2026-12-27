package cloud.dopp.homes.data

import kotlin.math.roundToInt

/**
 * A renderable device card — what Homes sends as a card (`card` in its
 * `internal/napi/home.go`): the live state of one HA entity, incl. the #754
 * control attributes (brightness / cover position / climate temperature).
 */
data class Card(
    val entityId: String,
    val name: String,
    val domain: String,
    val deviceClass: String?,
    val state: String?,
    val unit: String?,
    val brightness: Int? = null,   // 0-255 (light)
    val position: Int? = null,     // 0-100 (cover)
    val temperature: Double? = null, // climate current temperature
    // HA's `supported_features` bitmask, forwarded verbatim by Homes. Only the
    // lock's latch bit is read (#92, `LockChooser.FEATURE_OPEN`): a
    // door-opening entry is offered only for a lock that says it has a latch.
    val supportedFeatures: Int? = null,
    // The thing's own page on Homes (`/raeume/<entity_id>`), as Homes names it: a
    // tap opens it ([cloud.dopp.homes.widget.HomesPages.item]). Null when Homes names none.
    val page: String? = null,
    // The start screen's fine controls (owner, 2026-11-03): a heating's setpoint
    // and its bounds and step, a lamp's colour modes (can it dim?), a player's volume.
    val setpoint: Double? = null,
    val minTemp: Double? = null,
    val maxTemp: Double? = null,
    val tempStep: Double? = null,
    val colorModes: List<String> = emptyList(),
    // A colour lamp's colour now (owner 2026-12-09, its sheet's chips): HA's color_mode, its white in kelvin, its rgb.
    val colorMode: String? = null,
    val colorTempK: Int? = null,
    val rgb: List<Int>? = null,
    // The state in Homes' words, as its pages say them, in the phone's language („an · 60 %“,
    // „abgeschlossen“; owner 2026-11-14, the alignment of 2026-12-06); null from a Homes before them.
    val text: String? = null,
    // The state alone in the same words („an“, „offen“), for a line whose level is its own button.
    val wort: String? = null,
    // Why it needs a look, Homes' few words (homes-android#290): the start screen's „Jetzt“ and its order; null: it needs none.
    val achtung: String? = null,
    // A robot vacuum's tile buttons by its state (owner 2026-12-16), Homes' services; none while it is out of reach.
    val saugerKnoepfe: List<String> = emptyList(),
    // A robot vacuum's last report, and from when it counts as saying nothing without a new one (owner 2026-12-17:
    // Robert showed „lädt, 85 %“ while he stood elsewhere); [saugerStumm]: Homes says it says nothing now.
    val saugerGemeldetMs: Long? = null,
    val saugerStummAbMs: Long? = null,
    val saugerStumm: Boolean = false,
) {
    /**
     * Best-effort "active" reading across the supported domains. For a lock
     * "active" is the **unsecured** side (`unlocked`/`unlocking`, and `open` =
     * the latch pulled) — that is the state worth noticing; `locked`, `jammed`
     * and `unknown` are not "on".
     */
    val isOn: Boolean
        get() = when (state) {
            "on", "open", "opening", "heat", "cool", "auto", "heat_cool",
            "unlocked", "unlocking",
            -> true
            else -> false
        }

    /** Light brightness as a percentage (0-100), or null. */
    val brightnessPct: Int?
        get() = brightness?.let { (it / 255.0 * 100).roundToInt().coerceIn(0, 100) }
}

/** One device of the household catalogue (`/napi/portal/start/addable`): the device picker, the app-icon menu. */
data class Device(
    val entityId: String,
    val name: String,
    val domain: String,
    val deviceClass: String?,
    val room: String?,
)

/** Covers whose open is confirm-first, matching the server's gate. */
val SENSITIVE_COVER_CLASSES = setOf("garage", "door", "gate")

/** A device's sheet (`/napi/geraet`, owner 2026-12-15), as its page on Homes. */
data class Geraet(
    val card: Card,
    val automationen: List<Automation>,
    /** Home Assistant did not say which automations use it: Homes' sentence. */
    val automationenFehlt: String?,
    val sauger: Saugerblatt?,
    /** What Home Assistant lets a person set on its device, as Homes' page shows it. */
    val einstellungen: List<Einstellung> = emptyList(),
    /** Its room, since when, a printer's inks: the word and what it says. */
    val angaben: List<Pair<String, String>> = emptyList(),
)

/**
 * One setting of a device (owner 2026-12-16): a vacuum's suction power ([art] "saugkraft") or a select
 * (chips of [optionen]), a switch, a number between [min] and [max]. [dienst] sets it; [datenFuer] is its data.
 */
data class Einstellung(
    val entityId: String,
    val name: String,
    val art: String,
    val wert: String,
    val dienst: String,
    val erreichbar: Boolean,
    val optionen: List<Option> = emptyList(),
    val min: Double = 0.0,
    val max: Double = 0.0,
    val schritt: Double = 1.0,
    val einheit: String? = null,
) {
    /** One choice: what HA calls it, and its words. */
    data class Option(val wert: String, val text: String)

    val istSchalter get() = art == "switch"
    val istZahl get() = art == "number"

    /** It, now [neu]: a switch's service turns it to the other side again. */
    fun nun(neu: String) = copy(wert = neu, dienst = if (istSchalter) (if (neu == "on") "switch.turn_off" else "switch.turn_on") else dienst)

    /** The call's data for [neu]: fan_speed, option or a number's value; none for a switch. */
    fun datenFuer(neu: String): org.json.JSONObject? = when (art) {
        "saugkraft" -> org.json.JSONObject().put("fan_speed", neu)
        "select" -> org.json.JSONObject().put("option", neu)
        "number" -> neu.replace(',', '.').toDoubleOrNull()?.takeIf { it in min..max }?.let { org.json.JSONObject().put("value", it) }
        else -> null
    }
}

/** One automation that uses the device: its switch is `automation.turn_on`/`turn_off`. */
data class Automation(val entityId: String, val name: String, val an: Boolean, val zuletztMs: Long?, val weg: Boolean)

/** A robot vacuum's sheet: its care parts, this run, the mop, the last run, the web page's map. */
data class Saugerblatt(
    val erreichbar: Boolean,
    val pflege: List<Pflegeteil>,
    val flaecheText: String?,
    val dauerText: String?,
    val mopp: String?,
    val letzteMs: Long?,
    val letzteWie: String?,
    val karteSeite: String?,
    /** The map's `v` on Homes ([Napi.GERAET_KARTE]): a new picture, a new value; null while it has no map. */
    val karteStand: String? = null,
    /** HA can clean single rooms with it (CLEAN_AREA); the rooms HA's mapping names; the Hauskarte on Homes. */
    val kannRaeume: Boolean = false,
    val raeume: List<Raum> = emptyList(),
    val hauskarte: String? = null,
)

/** A room of the house the robot cleans alone: vacuum.clean_area with [areaId]. */
data class Raum(val areaId: String, val name: String)

/**
 * A part that wears: its life left in percent; [bald] under 15 %. [typ] and [frage]: a part put in new
 * resets with `vacuum.send_command {command: resetLifeSpan, params: {type: typ}}` after its question
 * (owner 2026-12-16, „Gewechselt“); null for a part Homes does not reset.
 */
data class Pflegeteil(val name: String, val prozent: Int, val bald: Boolean, val typ: String? = null, val frage: String? = null) {
    /** The data of its reset through `/napi/ha/call`. */
    fun zuruecksetzen(): org.json.JSONObject = org.json.JSONObject().put("command", "resetLifeSpan").put("params", org.json.JSONObject().put("type", typ))
}
