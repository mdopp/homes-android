package cloud.dopp.homes.teilen

import android.os.Bundle
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.ausloeser.TagInhalt
import cloud.dopp.homes.ui.padForSystemBars
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionTone

/**
 * „Behaltene Tags“ under „Dieses Telefon“ (owner 2026-11-28): the tags kept
 * on this phone to share again, each by its name and what it carries in one
 * line; a tap asks once, then removes it.
 */
class BehalteneActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_behalten)
        padForSystemBars(findViewById(R.id.behalten_root))
        render()
    }

    private fun render() {
        val liste = findViewById<ViewGroup>(R.id.behalten_liste)
        liste.removeAllViews()
        val tags = Behalten.alle(this)
        findViewById<TextView>(R.id.behalten_hinweis_text).apply {
            setText(if (tags.isEmpty()) R.string.behalten_keine else R.string.behalten_hinweis)
        }
        tags.forEachIndexed { i, t ->
            liste.addView(
                layoutInflater.inflate(R.layout.item_einrichtung, liste, false).apply {
                    findViewById<ImageView>(R.id.einr_bild).setImageResource(R.drawable.ic_ausloeser)
                    findViewById<TextView>(R.id.einr_titel).text = t.name
                    findViewById<TextView>(R.id.einr_unter).apply {
                        text = Weitergabe.art(this@BehalteneActivity, TagInhalt.lesen(t.nachricht, null))
                        isVisible = true
                    }
                    setOnClickListener { frage(i, t.name) }
                },
            )
        }
    }

    private fun frage(i: Int, name: String) {
        ActionDialog.show(
            activity = this,
            title = getString(R.string.behalten_weg_titel, name),
            message = null,
            sheet = ActionSheet(listOf(ActionItem(R.string.ausloeser_entfernen, ActionTone.DANGEROUS, icon = R.drawable.ic_nicht)), R.string.behalten_weg_hinweis),
            onPick = {
                Behalten.weg(this, i)
                render()
            },
            onCancel = {},
            paintScrim = false,
        )
    }
}
