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
