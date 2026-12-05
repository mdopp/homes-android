package cloud.dopp.homes.auftraege

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import cloud.dopp.homes.R
import cloud.dopp.homes.auftraege.AuftraegeClient.Antwort
import cloud.dopp.homes.data.Napi.Brett
import cloud.dopp.homes.ui.PhotoShare
import cloud.dopp.homes.ui.ShareActivity
import kotlin.concurrent.thread

/**
 * Share → „An einen Auftrag“ (laib ADR 0038 §4): a text, a link, a screenshot, a photo or any file, onto a card or a
 * new one. Asks which (the open cards first, „+ Neuer Auftrag“ on top: titled by the text's first line), says „Sendet …“, then where it went with
 * „Auftrag öffnen“, or why not. Enabled only while Homes offers the Aufträge to this phone (an admin's,
 * kann/Teilen.kt). Translucent with its own task, like the other share targets.
 */
class AuftragTeilenActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return finish()
        val text = ShareActivity.sharedText(intent?.getStringExtra(Intent.EXTRA_SUBJECT), intent?.getStringExtra(Intent.EXTRA_TEXT))
        val dateien = intent?.let(PhotoShare::uris).orEmpty()
        val client = AuftraegeActivity.clientFuer(this)
        when {
            client == null -> ende(getString(R.string.auftraege_nicht_gekoppelt), null)
            text == null && dateien.isEmpty() -> ende(getString(R.string.auftrag_teilen_nichts), null)
            else -> waehlen(client, text, dateien)
        }
    }

    private fun waehlen(client: AuftraegeClient, text: String?, dateien: List<android.net.Uri>) {
        val warte = sagen(getString(R.string.auftraege_laedt))
        thread(name = FADEN) {
            val liste = client.liste()
            runOnUiThread {
                warte.dismiss()
                if (isDestroyed) return@runOnUiThread
                if (liste is Antwort.Ok) fragen(client, ziele(liste.wert), text, dateien) else ende(AuftraegeActivity.satz(this, liste), null)
            }
        }
    }

    /** Which card: „+ Neuer Auftrag“ first, then [karten]. */
    private fun fragen(client: AuftraegeClient, karten: List<Karte>, text: String?, dateien: List<android.net.Uri>) {
        val worte = arrayOf(getString(R.string.auftraege_neu)) + karten.map { it.titel }
        val tippen = { i: Int -> if (i == 0) neu(client, text, dateien) else senden(client, karten[i - 1].id, text, dateien) }
        AlertDialog.Builder(this)
            .setTitle(R.string.auftrag_teilen_titel)
            .setItems(worte) { _, i -> tippen(i) }
            .setOnCancelListener { finish() }
            .show()
    }

    /** A new card from the share: titled by the text's first line (or the first file's name), the text its words. */
    private fun neu(client: AuftraegeClient, text: String?, dateien: List<android.net.Uri>) {
        val warte = sagen(getString(R.string.auftraege_neu_laeuft))
        val app = applicationContext
        thread(name = FADEN) {
            val sonst = dateien.firstOrNull()?.let { Eingabe.lesen(app, it)?.name } ?: app.getString(R.string.auftrag_teilen_label)
            val r = client.neu(Eingabe.titel(text.orEmpty(), sonst), text.orEmpty())
            runOnUiThread {
                warte.dismiss()
                if (isDestroyed) return@runOnUiThread
                if (r is Antwort.Ok) senden(client, r.wert, null, dateien) else ende(AuftraegeActivity.satz(this, r), null)
            }
        }
    }

    /** The text as a message, each file as an attachment; the first refusal ends it with its reason. */
    private fun senden(client: AuftraegeClient, id: String, text: String?, dateien: List<android.net.Uri>) {
        val warte = sagen(getString(R.string.auftraege_sendet))
        val app = applicationContext
        thread(name = FADEN) {
            var fehler: String? = null
            if (text != null) fehler = satzOder(client.nachricht(id, text, null))
            for (uri in dateien) {
                if (fehler != null) break
                val g = Eingabe.lesen(app, uri)
                fehler = when {
                    g == null -> app.getString(R.string.auftraege_anhang_unlesbar)
                    g.bytes.size > Eingabe.MAX_ANHANG -> app.getString(R.string.auftraege_anhang_zu_gross)
                    else -> satzOder(client.anhaengen(id, g.name, g.typ, g.bytes))
                }
            }
            runOnUiThread {
                warte.dismiss()
                if (!isDestroyed) ende(fehler ?: getString(R.string.auftrag_teilen_fertig), id)
            }
        }
    }

    private fun satzOder(a: Antwort<*>): String? = if (a is Antwort.Ok) null else AuftraegeActivity.satz(this, a)

    private fun sagen(satz: String): AlertDialog = AlertDialog.Builder(this).setMessage(satz).setCancelable(false).show()

    /** The end: the sentence, „Fertig“, and with a card „Auftrag öffnen“. */
    private fun ende(satz: String, id: String?) {
        val b = AlertDialog.Builder(this)
            .setMessage(satz)
            .setPositiveButton(R.string.auftrag_teilen_schliessen) { _, _ -> finish() }
            .setOnCancelListener { finish() }
        if (id != null) {
            b.setNeutralButton(R.string.auftrag_teilen_oeffnen) { _, _ ->
                AuftraegeActivity.start(this, id)
                finish()
            }
        }
        b.show()
    }

    companion object {
        private const val FADEN = "auftrag-teilen"

        /** The cards a share may go to: the board's own, not done or archived, the one asking first. */
        fun ziele(karten: List<Karte>): List<Karte> = karten
            .filter { it.art == Brett.AUFTRAG && it.stand != Brett.ARCHIVIERT && it.stand != Brett.FERTIG }
            .sortedByDescending { it.stand == Brett.RUECKFRAGE }
    }
}
