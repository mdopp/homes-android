package cloud.dopp.homes.ui

import android.content.Context
import android.content.res.ColorStateList
import android.text.InputType
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Einstellung

/**
 * A device's „Einstellungen“ in its sheet (owner 2026-12-16), as Homes' page shows them: a choice as
 * chips, the one it is now marked; a switch; a number with its field and „Setzen“. One whose call runs
 * ([stellt]) says „stellt …“ and takes no second tap; one out of reach says so. [stellen] makes the call
 * (a choice's or a number's new value; null for a switch).
 */
class GeraetEinstellungen(
    private val ctx: Context,
    private val gap: Int,
    private val add: (View) -> Unit,
    private val stellen: (Einstellung, String?) -> Unit,
) {
    fun zeigen(es: List<Einstellung>, stellt: Set<String>, fehler: String?) {
        if (es.isEmpty()) return
        add(TextView(ctx, null, 0, R.style.Text_Homes_Title).apply { text = ctx.getString(R.string.einst_titel) })
        es.forEach { e ->
            add(TextView(ctx, null, 0, R.style.Text_Homes_Body).apply { text = e.name })
            val laeuft = e.entityId in stellt
            when {
                !e.erreichbar -> add(label(ctx.getString(R.string.einst_weg)))
                laeuft -> add(label(ctx.getString(R.string.einst_stellt)))
                e.istSchalter -> add(schalter(e))
                e.istZahl -> add(zahl(e))
                else -> chips(e)
            }
        }
        fehler?.let { add(label(it).apply { setTextColor(ctx.getColor(R.color.gestaltung_bad)) }) }
    }

    private fun label(s: String) = TextView(ctx, null, 0, R.style.Text_Homes_Label).apply { text = s }

    /** Chips two a row: the current one marked and pressed-looking, the others each a call. */
    private fun chips(e: Einstellung) {
        e.optionen.chunked(2).forEach { reihe ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            reihe.forEachIndexed { i, o ->
                val b = Button(ContextThemeWrapper(ctx, R.style.Widget_Homes_Button_Step), null, 0)
                val jetzt = o.wert == e.wert
                b.text = if (jetzt) "✓ " + o.text else o.text
                b.isSelected = jetzt
                b.contentDescription = e.name + ": " + o.text + if (jetzt) ", " + ctx.getString(R.string.einst_jetzt) else ""
                b.setOnClickListener { if (!jetzt) stellen(e, o.wert) }
                row.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = gap })
            }
            if (reihe.size == 1) row.addView(View(ctx), LinearLayout.LayoutParams(0, 0, 1f).apply { marginStart = gap })
            add(row)
        }
    }

    private fun schalter(e: Einstellung): View {
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(label(ctx.getString(if (e.wert == "on") R.string.einst_an else R.string.einst_aus)), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = SwitchCompat(ctx)
        sw.isChecked = e.wert == "on"
        sw.contentDescription = e.name
        sw.thumbTintList = ColorStateList.valueOf(ctx.getColor(R.color.gestaltung_ink))
        sw.setOnCheckedChangeListener { _, _ -> stellen(e, null) }
        row.addView(sw)
        return row
    }

    private fun zahl(e: Einstellung): View {
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val feld = EditText(ctx)
        feld.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        feld.setText(e.wert)
        feld.contentDescription = e.name
        row.addView(feld, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        e.einheit?.let { row.addView(label(it)) }
        val b = Button(ContextThemeWrapper(ctx, R.style.Widget_Homes_Button_Step), null, 0)
        b.text = ctx.getString(R.string.einst_setzen)
        b.setOnClickListener { stellen(e, feld.text.toString()) }
        row.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = gap })
        return row
    }
}
