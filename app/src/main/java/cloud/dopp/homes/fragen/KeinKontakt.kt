package cloud.dopp.homes.fragen

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftragTeilenActivity
import cloud.dopp.homes.data.Napi.KannKey
import cloud.dopp.homes.kann.Teilen
import cloud.dopp.homes.seite.Adresse
import cloud.dopp.homes.ui.ShareActivity
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * Share → „Daten erfragen (Homes)“ with something that is no contact (owner 2026-12-08): the entry takes `text/plain`,
 * as some phones share a contact so, and with it Android offers it for a web link or an article too. Then this sheet,
 * in the share sheet's look (`sheet_kein_kontakt.xml`, the same card as „An einen Auftrag“'s): what was shared, „Das
 * ist kein Kontakt. Was soll Homes damit tun?“, „Merken“ (the same share handed to „In Homes merken“) and „An einen
 * Auftrag“ (to the share-to-card flow, which reads a page on the phone), each only while its own share target is on
 * ([wege]), and „Abbrechen“. The share is passed on as it came, never shared again.
 */
class KeinKontakt(private val a: Activity, private val geteilt: Intent, wege: Set<Weg>) {

    /** Where the share can go instead. */
    enum class Weg { MERKEN, AUFTRAG }

    /** What the card shows: a title, the site or the address, the text's start. */
    data class Vorschau(val titel: String, val ort: String?, val auszug: String?)

    val dialog = BottomSheetDialog(a, R.style.Theme_Homes_Sheet)
    private val v = LayoutInflater.from(dialog.context).inflate(R.layout.sheet_kein_kontakt, FrameLayout(dialog.context), false)
    internal val merken: Button = v.findViewById(R.id.kein_kontakt_merken)
    internal val auftrag: Button = v.findViewById(R.id.kein_kontakt_auftrag)
    internal val abbrechen: Button = v.findViewById(R.id.kein_kontakt_abbrechen)

    init {
        merken.isVisible = Weg.MERKEN in wege
        auftrag.isVisible = Weg.AUFTRAG in wege
        merken.setOnClickListener { weiter(Weg.MERKEN) }
        auftrag.setOnClickListener { weiter(Weg.AUFTRAG) }
        abbrechen.setOnClickListener { dialog.dismiss() }
        dialog.setContentView(v)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
    }

    /** The card: [p]'s title, its site or address, the start of its text; no picture. */
    fun vorschau(p: Vorschau) {
        v.findViewById<TextView>(R.id.teilen_titel).text = p.titel
        zeigen(R.id.teilen_ort, p.ort)
        zeigen(R.id.teilen_auszug, p.auszug)
    }

    private fun zeigen(id: Int, s: String?) = v.findViewById<TextView>(id).run { text = s; visibility = if (s.isNullOrBlank()) View.GONE else View.VISIBLE }

    /** The share handed on and the sheet gone; when that fails, said in the sheet's line, which stays. */
    private fun weiter(w: Weg) {
        try {
            a.startActivity(ziel(a, geteilt, w))
            dialog.dismiss()
        } catch (ignored: ActivityNotFoundException) {
            v.findViewById<TextView>(R.id.kein_kontakt_frage).setText(R.string.fragen_kein_kontakt_fehler)
        }
    }

    companion object {
        private const val AUSZUG = 160

        /** The ways open for a share: „Merken“ for a text while „In Homes merken“ is on, the card while it is on. */
        fun wege(ctx: Context, text: String?): Set<Weg> = buildSet {
            if (text != null && Teilen.an(ctx, KannKey.MERKEN)) add(Weg.MERKEN)
            if (Teilen.an(ctx, KannKey.AUFTRAEGE)) add(Weg.AUFTRAG)
        }

        /** [geteilt] as it came — its text, subject and files — to [w]'s activity, its files readable there. */
        fun ziel(ctx: Context, geteilt: Intent, w: Weg): Intent {
            val cls = if (w == Weg.MERKEN) ShareActivity::class.java else AuftragTeilenActivity::class.java
            return Intent(geteilt).setComponent(ComponentName(ctx, cls)).setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        /**
         * The card for [betreff] and [text] (a browser's title and link), or the shared file's [datei] name: a link as
         * its site and address, a text as its first line and what follows.
         */
        fun vorschau(betreff: String?, text: String?, datei: String?): Vorschau {
            val b = betreff?.trim()?.takeIf { it.isNotEmpty() }
            val t = text?.trim().orEmpty()
            val url = Adresse.aus(t)
            return when {
                url != null -> Vorschau(b ?: Adresse.ort(url), url.substringAfter("://"), null)
                t.isNotEmpty() -> {
                    val erste = t.lineSequence().first().trim()
                    val rest = (if (b != null) t else t.substringAfter('\n', "")).trim().take(AUSZUG)
                    Vorschau(b ?: erste, null, rest.takeIf { it.isNotEmpty() })
                }
                else -> Vorschau(b ?: datei.orEmpty(), null, null)
            }
        }
    }
}
