package cloud.dopp.homes.widget

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import cloud.dopp.homes.auftraege.AuftraegeActivity
import cloud.dopp.homes.data.Napi.WunschWort
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.dokumente.DokumenteActivity
import cloud.dopp.homes.einkauf.EinkaufActivity
import cloud.dopp.homes.einkauf.RezepteActivity
import cloud.dopp.homes.energie.EnergieActivity
import cloud.dopp.homes.hoeren.WuenscheActivity
import cloud.dopp.homes.notizen.NotizActivity
import cloud.dopp.homes.notizen.NotizenActivity
import cloud.dopp.homes.ui.FuerDichActivity
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.RaeumeActivity

/**
 * Where a widget's body tap goes: one of Homes' own pages, in the person's
 * browser — where their Authelia session is (laib ADR 0022: the app has no web
 * shell of its own; Homes' pages run in any browser). A device opens its own
 * page when Homes names one ([item]).
 *
 * The pages are Homes' (`cmd/homes/main.go`); `NapiContractTest` holds the app
 * to them. Unpaired, a tap opens the app instead, which asks for Homes' address.
 */
object HomesPages {

    /** The house: rooms, devices, energy. */
    const val START = "/start"

    /** Every device, by room: the start screen's „Alle Geräte“. */
    const val RAEUME = "/raeume"

    /** One device's own page, where it is switched too. */
    fun geraet(entityId: String): String = page("$RAEUME/$entityId") ?: RAEUME

    /** The house's power: the energy widget's tap. */
    const val ENERGIE = "/energie"

    /** Standortverlauf: where the person connects their Reitti once. */
    const val STANDORT = "/standort"

    /** Daten sichern: the way to the keys (Homes' internal/pages/nachrichten.go). */
    const val DATEN = "/daten-sichern"

    /** Für dich: what is a person's to do, the one place (Homes' internal/pages/fuer_dich.go, homes ADR 0010). */
    const val FUER_DICH = "/fuer-dich"

    /** The lists on Homes: making and deleting one; and the shopping list where Homes has none for the app yet. */
    const val EINKAUF = "/einkauf"
    const val KONTAKTE = "/kontakte" // the household's address book
    const val GAESTE = "/box/gaeste" // guests' invitations, where Homes has none for the app yet
    const val PERSONEN = "/box/personen" // a new account, behind the login

    /** Musik, Sehen and the recipes, where Homes has no answer for the app's own screens yet (ui/Blatt.kt). */
    const val MUSIK = "/musik"
    const val GESEHEN = "/gesehen"
    const val MUSIK_FUER_DICH = "/musik-fuer-dich" // the bands one likes, and new ones to find
    const val PLATTE = "/platte"
    const val REZEPTE = "/rezepte"

    /** The household's notes, one of them below [NOTIZ], and its documents. */
    const val NOTIZEN = "/notizen"
    private const val NOTIZ = "$NOTIZEN/n/"
    const val DOKUMENTE = "/dokumente"

    /** The note's name in [pfad], the page of one; null: not one. */
    fun notiz(pfad: String?): String? = pfad?.takeIf { it.startsWith(NOTIZ) }?.removePrefix(NOTIZ)?.takeIf { it.isNotEmpty() }

    /** Meine Daten: every source with its last arrival (homes#342, Homes' internal/pages/meine_daten.go). */
    const val MEINE_DATEN = "/meine-daten"

    /** [page] of [base]; from a widget it carries `von=widget.<kind>` exactly once (#180), so Homes counts the tap. */
    fun url(base: String, page: String, from: WidgetKind? = null): String {
        val full = base.trimEnd('/') + page
        if (from == null) return full
        val fragment = full.substringAfter('#', "").let { if (it.isEmpty()) "" else "#$it" }
        val noFragment = full.substringBefore('#')
        val query = noFragment.substringAfter('?', "").split('&').filter { it.isNotEmpty() && !it.startsWith("von=") }
        return noFragment.substringBefore('?') + "?" + (query + "von=${from.von}").joinToString("&") + fragment
    }

    /**
     * [raw] when it is a page on Homes: a path from its root, as Homes names an
     * item's own page (`page`, `/raeume/<entity_id>`). An absolute or
     * protocol-relative URL, a backslash, `..` or whitespace inside is null, so
     * a reply can never send a tap off Homes.
     */
    fun page(raw: String?): String? = raw?.trim()?.takeIf { p ->
        p.startsWith("/") && !p.startsWith("//") && ".." !in p &&
            p.none { it == '\\' || it.isWhitespace() || it.isISOControl() }
    }

    /** Which list [EINKAUF] shows. */
    const val LISTE = "liste"

    /** An item's tap: its own page when Homes named one, else [START]. */
    fun item(raw: String?): String = page(raw) ?: START

    /** The app's screens for Homes' pages; the second ones only for the page as a whole, not one narrowed there. */
    private val SCHIRME: Map<String, Class<out Activity>> = mapOf(
        FUER_DICH to FuerDichActivity::class.java,
        RAEUME to RaeumeActivity::class.java,
        EINKAUF to EinkaufActivity::class.java,
        REZEPTE to RezepteActivity::class.java,
        "/einkauf/rezepte" to RezepteActivity::class.java,
    )
    private val GANZE: Map<String, Class<out Activity>> =
        mapOf(NOTIZEN to NotizenActivity::class.java, DOKUMENTE to DokumenteActivity::class.java, ENERGIE to EnergieActivity::class.java)

    /** The app's own screen for [uri], Homes' page of the same: „Für dich“, an Auftrag; null: only the page there is. */
    fun eigener(ctx: Context, uri: Uri): Intent? {
        if (uri.host != ServerStore.host(ctx) || uri.fragment != null) return null
        if (uri.path == EINKAUF && uri.getQueryParameter(LISTE) == WunschWort.MUSIKLISTE) return WuenscheActivity.intent(ctx, WunschWort.MUSIK)
        val schirm = SCHIRME[uri.path] ?: if (uri.queryParameterNames.any { it != "von" }) return null else GANZE[uri.path]
        notiz(uri.path)?.takeIf { schirm == null }?.let { return NotizActivity.intent(ctx, it) }
        return (schirm ?: AuftraegeActivity::class.java.takeIf { AuftraegeActivity.idAus(uri) != null })?.let { Intent(ctx, it).setData(uri) }
    }

    /** The intent that shows [page] of the paired Homes, or the app when there is none. */
    fun intent(ctx: Context, page: String, from: WidgetKind? = null): Intent {
        val base = ServerStore.baseUrl(ctx)
        val i = if (base.isNullOrBlank()) {
            Intent(ctx.applicationContext, HomeActivity::class.java).setAction(Intent.ACTION_MAIN)
        } else {
            val uri = Uri.parse(url(base, page, from))
            eigener(ctx, uri) ?: Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
        }
        return i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** A widget tap that opens [page]. Resolved when the widget draws, so a new pairing shows on the next draw. */
    fun tap(ctx: Context, reqCode: Int, page: String, from: WidgetKind): PendingIntent =
        PendingIntent.getActivity(
            ctx, reqCode, intent(ctx, page, from),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}

/**
 * The widgets that open a Homes page, by the name Homes counts them under
 * (`von=widget.<kind>`, #180). The old app did the same with `?src=widget.*`
 * before; the app itself counts nothing.
 */
enum class WidgetKind(val kind: String) {
    DEVICE("device"),
    ;

    val von: String get() = "widget.$kind"
}
