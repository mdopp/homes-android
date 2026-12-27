package cloud.dopp.homes.dokumente

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.core.net.toUri
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.Napi.BlattJson
import cloud.dopp.homes.data.Napi.DokumenteJson
import cloud.dopp.homes.data.Napi.FuerDichJson
import cloud.dopp.homes.data.Napi.NotizJson
import cloud.dopp.homes.data.Napi.ScanTun
import cloud.dopp.homes.data.Suche
import cloud.dopp.homes.einrichtung.Abschnitte
import cloud.dopp.homes.einrichtung.VerknuepfungActivity
import cloud.dopp.homes.ui.Kopf
import cloud.dopp.homes.ui.SeiteActivity
import cloud.dopp.homes.ui.ShareActivity
import cloud.dopp.homes.ui.SuchBlatt
import cloud.dopp.homes.ui.karte
import cloud.dopp.homes.ui.zeile
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.HomesPages
import org.json.JSONObject

/**
 * The household's documents (owner 2026-12-26: „Alles auf dem Handy. Alles Android.“): what was filed last, or what the
 * field finds; below, what narrows them, each opening this again for it. The plus files a photo, a file or a stack from
 * the scanner, whose state stands on top. A document opens in Paperless.
 */
class DokumenteActivity : SuchBlatt(R.string.dokumente_titel, HomesPages.DOKUMENTE, Napi.DOKUMENTE, R.string.dokumente_feld, R.string.dokumente_dazu) {

    /** What the scanner was told, and when: asked with it, Homes says what came of it. */
    private var tut: String? = null
    private var seit: String? = null
    private var scan: JSONObject? = null

    private val dateien = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) ablegen(uris) }

    private val nach: String? get() = intent.getStringExtra(FELD)
    private val wert: String? get() = intent.getStringExtra(WERT)

    override val vorrat get() = if (nach == null) super.vorrat else "dokumente-$nach-${Integer.toHexString(wert.hashCode())}"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<Kopf>(R.id.blatt_titel).apply {
            bereich(R.drawable.ic_modul_dokumente, R.color.bereich_papier)
            intent.getStringExtra(TITEL)?.let { text = it }
        }
    }

    override fun pfad(e: Napi.Endpoint): String =
        e.target(gesucht.takeIf { it.isNotEmpty() }, nur("bereich"), nur("typ"), nur("person"), nur("nur"), tut, seit)

    private fun nur(feld: String): String? = wert.takeIf { nach == feld }

    override fun wartet(o: JSONObject): Boolean = o.optJSONObject(DokumenteJson.SCAN)?.optBoolean(DokumenteJson.LAEUFT) == true

    override fun zeigen(o: JSONObject, worte: List<String>, sucht: Boolean, inhalt: ViewGroup) {
        val alles = gesucht.isEmpty() && nach == null
        scan = o.optJSONObject(DokumenteJson.SCAN) ?: scan
        if (alles) {
            scan?.let { scanner(it, inhalt) }
            objekte(o, DokumenteJson.WEGE).forEach { w -> weg(w, inhalt) }
        }
        val k = karte(inhalt, if (alles) getString(R.string.dokumente_zuletzt) else null)
        if (!sucht) HomesHttp.text(o, NotizJson.HINWEIS)?.let { zeile(k, null, it) }
        objekte(o, DokumenteJson.DOKUMENTE).filter { Suche.passt(worte, it.optString(BlattJson.TITEL), it.optString(BlattJson.TEXT)) }.forEach { d ->
            val link = HomesHttp.text(d, FuerDichJson.LINK)
            reihe(k, d.optString(BlattJson.TITEL), d.optString(BlattJson.TEXT), link?.let { l -> { Abschnitte.oeffnen(this, l.toUri()) } })
        }
        if (sucht) zeile(k, null, getString(R.string.suche_sucht))
        if (alles) darunter(o, inhalt)
    }

    /** The parts to look in, and where a document is sent by mail. */
    private fun darunter(o: JSONObject, inhalt: ViewGroup) {
        objekte(o, DokumenteJson.TEILE).forEach { t -> teil(t, inhalt) }
        val mail = objekte(o, DokumenteJson.MAIL)
        if (mail.isNotEmpty()) karte(inhalt, getString(R.string.dokumente_mail)).let { m -> mail.forEach { adresse(m, it) } }
    }

    /** The scans nobody could be given, an admin's to say. */
    private fun weg(w: JSONObject, inhalt: ViewGroup) = objekte(w, FuerDichJson.KNOEPFE).firstOrNull()?.let { hin ->
        reihe(karte(inhalt, null), w.optString(BlattJson.TITEL), w.optString(BlattJson.TEXT)) { startActivity(SeiteActivity.intent(this, hin.optString(DokumenteJson.SEITE))) }
    }

    /** Where a document is sent by mail; a tap copies it. */
    private fun adresse(k: ViewGroup, m: JSONObject) {
        val wert = m.optString(DokumenteJson.ADRESSE)
        reihe(k, wert, m.optString(BlattJson.TEXT)) {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(wert, wert))
            leiste.sagen(getString(R.string.dokumente_mail_kopiert))
        }
    }

    private fun teil(t: JSONObject, inhalt: ViewGroup) {
        val k = karte(inhalt, t.optString(BlattJson.TITEL))
        objekte(t, DokumenteJson.WAHL).forEach { w ->
            val wort = w.optString(FuerDichJson.WORT)
            reihe(k, wort, null) {
                startActivity(
                    Intent(this, DokumenteActivity::class.java).putExtra(TITEL, wort)
                        .putExtra(FELD, w.optString(DokumenteJson.FELD)).putExtra(WERT, w.optString(DokumenteJson.WERT)),
                )
            }
        }
    }

    /** The scanner speaks only while it does something or waits for an answer. */
    private fun scanner(s: JSONObject, inhalt: ViewGroup) {
        val knoepfe = objekte(s, FuerDichJson.TUN).filter { it.optString(FuerDichJson.TUN) != ScanTun.START }
        if (tut == null && knoepfe.isEmpty() && !s.optBoolean(DokumenteJson.LAEUFT)) return
        val k = karte(inhalt, null)
        zeile(k, s.optString(BlattJson.TITEL), HomesHttp.text(s, BlattJson.TEXT))
        knoepfe.forEachIndexed { i, b ->
            val v = layoutInflater.inflate(if (i == 0) R.layout.dokumente_knopf else R.layout.dokumente_knopf_leise, k, false) as Button
            v.text = b.optString(FuerDichJson.WORT)
            v.setOnClickListener { auftrag(JSONObject().put(FuerDichJson.TUN, b.optString(FuerDichJson.TUN)), v, R.string.fuer_dich_moment) }
            k.addView(v)
        }
    }

    private fun auftrag(body: JSONObject, knopf: TextView?, @StringRes warte: Int) = tun(Napi.DOKUMENTE_TUN, body, knopf, warte) { a ->
        a ?: return@tun
        tut = HomesHttp.text(a, DokumenteJson.TUT) ?: tut
        seit = HomesHttp.text(a, DokumenteJson.SEIT) ?: seit
        HomesHttp.text(a, BlattJson.SATZ)?.let { leiste.sagen(it) }
    }

    // --- filing -------------------------------------------------------------------------

    override fun neu() {
        val stapel = scan?.takeIf { s -> objekte(s, FuerDichJson.TUN).any { it.optString(FuerDichJson.TUN) == ScanTun.START } }
        val eins = stapel?.optBoolean(DokumenteJson.EINS) == true
        val wahl = listOfNotNull(
            Triple(R.string.dokumente_foto, R.drawable.ic_modul_scannen) { startActivity(Intent(this, VerknuepfungActivity::class.java).setAction(VerknuepfungActivity.SCANNEN)) },
            Triple(R.string.dokumente_datei, R.drawable.ic_modul_fotos) { dateien.launch(arrayOf("image/*", "application/pdf")) },
            stapel?.let { Triple(if (eins) R.string.dokumente_mehrere else R.string.dokumente_stapel, R.drawable.ic_modul_dokumente) { fuerWen(null) } },
            stapel?.takeIf { eins }?.let { Triple(R.string.dokumente_eins, R.drawable.ic_modul_dokumente) { fuerWen(DokumenteJson.EINS) } },
        )
        fragen(R.string.dokumente_dazu, null, wahl.map { (wort, bild, _) -> ActionItem(wort, ActionTone.NORMAL, icon = bild) }) { wahl[it].third() }
    }

    private fun fuerWen(wie: String?) = fragen(
        R.string.dokumente_wer, R.string.dokumente_wer_was,
        listOf(ActionItem(R.string.dokumente_alle, ActionTone.PRIMARY, icon = R.drawable.ic_modul_kontakte), ActionItem(R.string.dokumente_ich, ActionTone.NORMAL, icon = R.drawable.ic_check)),
    ) { i ->
        auftrag(JSONObject().put(FuerDichJson.TUN, ScanTun.START).putOpt("wie", wie).putOpt("fuer", ScanTun.MICH.takeIf { i == 1 }), null, R.string.dokumente_startet)
    }

    private fun fragen(@StringRes titel: Int, @StringRes text: Int?, items: List<ActionItem>, los: (Int) -> Unit) {
        ActionDialog.show(this, getString(titel), text?.let(::getString), ActionSheet(items), los, {}, paintScrim = false)
    }

    /** The way a shared photo goes ([ShareActivity]): it says how far it is and what became of each. */
    private fun ablegen(uris: List<Uri>) = startActivity(
        Intent(this, ShareActivity::class.java).setAction(Intent.ACTION_SEND_MULTIPLE).setType("image/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )

    private companion object {
        const val TITEL = "titel"
        const val FELD = "feld"
        const val WERT = "wert"
    }
}
