package cloud.dopp.homes.teilen

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.SicherungClient.Korrektur
import cloud.dopp.homes.sicherung.HandyKorrektur
import cloud.dopp.homes.sicherung.Kontaktbuch
import cloud.dopp.homes.sicherung.KorrekturJetzt
import cloud.dopp.homes.sicherung.KorrekturenLauf
import cloud.dopp.homes.teilen.AustauschClient.Antwort
import cloud.dopp.homes.teilen.AustauschClient.Eingang
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import java.io.IOException
import kotlin.concurrent.thread

/**
 * What the guest sent, on „Was teilen?“ (owner feedback 2026-11-28: „Warum wird nicht direkt … die
 * Übernahme angeboten?“, „wirkt nicht spektakulär“): a card that scales in with the initials, the name and
 * the fields as chips, and ONE big button „In meine Kontakte“; when Homes found one of the person's own
 * contacts it may be, „Gehört zu …?“ with „Zusammenführen“ and „Neu anlegen“. The tap takes the answer on
 * Homes (`POST /napi/teilen/{id}/uebernehmen`) and writes that one correction into the phone's contacts at
 * once ([KorrekturenLauf.eine], the writer of Kontakt prüfen lassen), then the check, „Anna ist in deinen
 * Kontakten.“ and a short haptic. Nothing is written without that tap. „Später“ leaves it in Deine Aufgaben.
 * Reduced motion (animations off): the end state at once.
 */
class Ankunft(
    private val a: AppCompatActivity,
    private val satz: (Antwort) -> String,
) {
    private val karte: View = a.findViewById(R.id.austausch_ankunft)
    private val avatar: TextView = a.findViewById(R.id.ankunft_avatar)
    private val haken: ImageView = a.findViewById(R.id.ankunft_haken)
    private val name: TextView = a.findViewById(R.id.ankunft_name)
    private val felder: ChipGroup = a.findViewById(R.id.ankunft_felder)
    private val zeile: TextView = a.findViewById(R.id.ankunft_satz)
    private val ja: Button = a.findViewById(R.id.ankunft_ja)
    private val neu: Button = a.findViewById(R.id.ankunft_neu)
    private val spaeter: Button = a.findViewById(R.id.ankunft_spaeter)

    private var eingang: Eingang? = null
    private var laeuft = false
    private var fertig = false
    private var gelassen = false
    private var ziel = ""
    private var gesagt: String? = null // the last failure, kept until the next tap

    /** The session whose answer this is; null once it is over. */
    var sitzung: String? = null

    private val erlaubnis = a.registerForActivityResult(ActivityResultContracts.RequestPermission()) { erlaubt ->
        if (erlaubt) {
            nehmen(ziel)
        } else {
            gelassen = true
            knoepfe(false)
            sag(a.getString(R.string.ankunft_erlaubnis))
        }
    }

    init {
        ja.setOnClickListener { tippen(if (neu.isVisible) eingang?.kandidat?.uid.orEmpty() else "") }
        neu.setOnClickListener { tippen("") }
        spaeter.setOnClickListener {
            gelassen = true
            knoepfe(false)
            sag(a.getString(R.string.ankunft_liegt))
        }
    }

    /** Whether a card is shown: the waiting line goes then. */
    val da: Boolean get() = karte.isVisible

    /** [e] as Homes said it now: shown at once the first time, then only what changed. */
    fun zeigen(e: Eingang) {
        val erst = eingang?.id != e.id
        eingang = e
        if (erst) {
            name.text = e.name
            avatar.text = e.initialen
            felder.removeAllViews()
            e.felder.forEach { (_, wert) -> felder.addView(Chip(felder.context).apply { text = wert; isClickable = false }) }
            karte.isVisible = true
            herein(karte, KARTE_VON)
        }
        when {
            laeuft || fertig || gelassen -> Unit
            e.stand == AustauschClient.FERTIG -> erledigt(animiert = false)
            e.stand == AustauschClient.VERWORFEN -> { knoepfe(false); sag(a.getString(R.string.ankunft_verworfen)) }
            else -> frage(e)
        }
    }

    /** Open (or taken, waiting for the phone): one big button, or „Gehört zu …?“ with two. */
    private fun frage(e: Eingang) {
        val k = e.kandidat?.takeIf { e.stand == AustauschClient.OFFEN }
        zeile.text = gesagt ?: k?.let { a.getString(R.string.ankunft_gehoert, it.name) }.orEmpty()
        zeile.isVisible = zeile.text.isNotEmpty()
        ja.setText(if (k != null) R.string.ankunft_zusammen else R.string.ankunft_in_kontakte)
        knoepfe(true)
        neu.isVisible = k != null
    }

    private fun knoepfe(an: Boolean) {
        listOf(ja, neu, spaeter).forEach { it.isVisible = an; it.isEnabled = an }
    }

    private fun sag(s: String) {
        zeile.text = s
        zeile.isVisible = true
    }

    /** A tap: the contacts permission first, asked here if missing. */
    private fun tippen(z: String) {
        if (laeuft) return
        ziel = z
        gesagt = null
        if (ContextCompat.checkSelfPermission(a, Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED) nehmen(z) else erlaubnis.launch(Manifest.permission.WRITE_CONTACTS)
    }

    /** Taken on Homes, then written into the phone at once; the button says it runs. */
    private fun nehmen(z: String) {
        val id = sitzung ?: return sag(a.getString(R.string.austausch_vorbei))
        val c = Austausch.client(a) ?: return sag(a.getString(R.string.share_not_paired))
        laeuft = true
        val knopf = if (z.isEmpty() && neu.isVisible) neu else ja
        val vorher = knopf.text
        listOf(ja, neu, spaeter).forEach { it.isEnabled = false }
        knopf.setText(R.string.ankunft_speichert)
        thread(name = "austausch-uebernehmen") {
            val antwort = c.uebernehmen(id, z)
            val geschrieben = (antwort as? Antwort.Uebernommen)?.let { u -> u.korrektur?.let(::schreiben) ?: true } // none: nothing new
            a.runOnUiThread {
                laeuft = false
                if (a.isFinishing || a.isDestroyed) return@runOnUiThread
                knopf.text = vorher
                if (geschrieben == true) {
                    erledigt(animiert = true)
                    KorrekturJetzt.anstossen(a, KorrekturJetzt.Anlass.ENTSCHIEDEN) // the rest that waits, and a report that did not arrive
                } else {
                    gesagt = if (antwort is Antwort.Uebernommen) a.getString(R.string.ankunft_nicht_geschrieben) else satz(antwort)
                    eingang?.let(::frage)
                }
            }
        }
    }

    /** [k] into the phone's contacts and reported; a report that did not arrive is made good by the next run. */
    @Suppress("SwallowedException", "TooGenericExceptionCaught") // a refused write is said on the card; the answer stays on Homes
    private fun schreiben(k: Korrektur): Boolean {
        val lauf = KorrekturenLauf(Austausch.sicherung(a) ?: return false, buch(a))
        return try {
            lauf.eine(k)
            true
        } catch (e: IOException) {
            true // written; Homes hears of it on the next run
        } catch (e: RuntimeException) {
            false // the contacts provider refused it
        }
    }

    /** The check, the one line, a short haptic. */
    private fun erledigt(animiert: Boolean) {
        fertig = true
        knoepfe(false)
        avatar.isVisible = false
        haken.isVisible = true
        sag(a.getString(R.string.ankunft_fertig, eingang?.name?.substringBefore(' ').orEmpty()))
        if (!animiert) return
        herein(haken, HAKEN_VON, OvershootInterpolator(2f))
        val art = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
        haken.performHapticFeedback(art)
    }

    /** [v] scales in from [von] and fades in; with animations off (reduced motion) it is simply there. */
    private fun herein(v: View, von: Float, wie: OvershootInterpolator? = null) {
        if (!bewegt(a)) return
        v.scaleX = von
        v.scaleY = von
        v.alpha = 0f
        v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(DAUER_MS).also { an -> wie?.let { an.interpolator = it } }.start()
    }

    companion object {
        private const val DAUER_MS = 320L

        /** Whether the phone animates at all: „Animationen entfernen“ and a zero animator scale say no. */
        private fun bewegt(ctx: Context): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ValueAnimator.areAnimatorsEnabled()
        } else {
            Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        }

        /** The phone's contacts; a list in the tests. */
        @VisibleForTesting
        var buch: (Context) -> Kontaktbuch = { HandyKorrektur(it) }

        private const val KARTE_VON = 0.92f
        private const val HAKEN_VON = 0.3f
    }
}
