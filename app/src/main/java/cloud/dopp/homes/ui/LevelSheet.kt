package cloud.dopp.homes.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import cloud.dopp.homes.R
import androidx.core.view.isEmpty
import androidx.core.view.isNotEmpty
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.slider.Slider

/**
 * A favorite's level in a bottom sheet (owner, 2026-11-03, as Homes' devices
 * page since homes#230): a slider on the row moved when the list was
 * scrolled, so the row only says its level and a tap on it opens this.
 *
 * The thing's name as the title, the level large („aus“ for a lamp that is
 * off, owner 2026-11-04: a step turns it on at that level), a full-width slider that
 * sends when the finger lets go, the quick [DeviceControls.Slider.steps] —
 * each one call, the sheet stays open — and „Fertig“. Fertig, back and a tap
 * outside close it. Every call goes through [send], the device receiver's
 * way, so Homes' rule still decides it.
 *
 * A colour lamp has its [DeviceControls.Slider.farben] under the steps
 * (owner, 2026-12-09: „Du hast mir nirgends in der App die Möglichkeit
 * gelassen die Farbe anzupassen.“), as on Homes' sheet: three a row, the
 * colour the lamp shows now outlined. A tap answers at once — the chip says
 * „…“ and the chips wait — and the call's end redraws them: done, the new
 * colour outlined; failed or timed out, the device receiver's toast says why
 * and the old colour stays outlined.
 */
class LevelSheet(
    context: Context,
    /** The entity this sheet sets; the screen hands it fresh levels by this. */
    val entityId: String,
    name: String,
    private var level: DeviceControls.Slider,
    private val send: (service: String, data: Map<String, Any>?) -> Unit,
    /** Buttons beside the quick levels, each one call (owner, 2026-11-04: a cover's Stopp). */
    extra: List<DeviceControls.Button> = emptyList(),
) {
    val dialog = BottomSheetDialog(context, R.style.Theme_Homes_Sheet)

    private val value: TextView
    private val slider: Slider
    private var tracking = false
    private val farben: LinearLayout
    private val farbenTitel: TextView
    private val gap = context.resources.getDimensionPixelSize(R.dimen.space_xs)

    /** The chip whose call runs now, by its label; null while none does. */
    private var laeuft: String? = null

    init {
        val v = LayoutInflater.from(dialog.context).inflate(R.layout.sheet_level, null, false)
        v.findViewById<TextView>(R.id.sheet_title).text = name
        v.findViewById<TextView>(R.id.sheet_label).text = level.label
        value = v.findViewById(R.id.sheet_value)
        slider = v.findViewById(R.id.sheet_slider)
        slider.contentDescription = "$name ${level.label}"
        slider.setLabelFormatter { level.says(it.toInt()) }
        slider.addOnChangeListener { _, at, fromUser ->
            show(at.toInt())
            // a screen reader or a key moves it without a touch: send at once
            if (fromUser && !tracking) pick(at.toInt())
        }
        slider.addOnSliderTouchListener(
            object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(s: Slider) {
                    tracking = true
                }

                override fun onStopTrackingTouch(s: Slider) {
                    tracking = false
                    pick(s.value.toInt())
                }
            },
        )
        val steps = v.findViewById<LinearLayout>(R.id.sheet_steps)
        level.steps.forEachIndexed { i, step ->
            val b = Button(ContextThemeWrapper(context, R.style.Widget_Homes_Button_Step), null, 0)
            b.text = step.label
            b.contentDescription = "${level.label} ${step.label}"
            b.setOnClickListener {
                set(step.value)
                pick(step.value)
            }
            steps.addView(
                b,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = gap },
            )
        }
        extra.forEach { e ->
            val b = Button(ContextThemeWrapper(context, R.style.Widget_Homes_Button_Step), null, 0)
            b.text = e.label
            b.contentDescription = "$name ${e.label}"
            b.setOnClickListener { send(e.service, e.data) }
            steps.addView(
                b,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (steps.isNotEmpty()) marginStart = gap },
            )
        }
        if (steps.isEmpty()) steps.visibility = android.view.View.GONE
        farben = v.findViewById(R.id.sheet_farben)
        farbenTitel = v.findViewById(R.id.sheet_farben_titel)
        zeigeFarben()
        v.findViewById<Button>(R.id.sheet_done).setOnClickListener { dialog.dismiss() }
        set(level.value)
        dialog.setContentView(v)
        dialog.setCanceledOnTouchOutside(true)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
    }

    val isShowing: Boolean get() = dialog.isShowing

    fun show() = dialog.show()

    /** Homes' fresh level for this thing; kept while the finger is on the slider, and when the thing has none now (a lamp out of reach). */
    fun refresh(fresh: DeviceControls.Slider?) {
        laeuft = null // the call ended: its chip answers again
        if (fresh != null && !tracking) {
            level = fresh
            set(fresh.value)
        }
        zeigeFarben()
    }

    /** The colour chips, three a row; gone, with their title, for a lamp without colours. */
    private fun zeigeFarben() {
        farben.removeAllViews()
        val chips = level.farben
        farben.visibility = if (chips.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
        farbenTitel.visibility = farben.visibility
        chips.chunked(FARBEN_JE_REIHE).forEachIndexed { i, reihe ->
            val row = LinearLayout(dialog.context).apply { orientation = LinearLayout.HORIZONTAL }
            fun lp(j: Int) = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (j > 0) marginStart = gap }
            reihe.forEachIndexed { j, f -> row.addView(chip(f), lp(j)) }
            for (j in reihe.size until FARBEN_JE_REIHE) row.addView(Space(dialog.context), lp(j))
            farben.addView(
                row,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (i > 0) topMargin = gap },
            )
        }
    }

    /** One chip: its swatch and words; outlined when the lamp shows it now, „…“ while its call runs. */
    private fun chip(f: DeviceControls.Farbe): Button {
        val ctx = dialog.context
        val b = Button(ContextThemeWrapper(ctx, R.style.Widget_Homes_Button_Farbe), null, 0)
        b.text = if (laeuft == f.label) ctx.getString(R.string.home_level_farbe_laeuft) else f.label
        b.isEnabled = laeuft == null
        b.isSelected = f.jetzt
        b.setTypeface(null, if (f.jetzt) Typeface.BOLD else Typeface.NORMAL)
        val titel = ctx.getString(R.string.home_level_farbe)
        b.contentDescription = if (f.jetzt) "$titel ${f.label}, ${ctx.getString(R.string.home_level_farbe_jetzt)}" else "$titel ${f.label}"
        val size = ctx.resources.getDimensionPixelSize(R.dimen.space_xs) * 5 / 2
        val swatch = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(f.swatch)
            setStroke(ctx.resources.displayMetrics.density.toInt().coerceAtLeast(1), ctx.getColor(R.color.gestaltung_line))
            setBounds(0, 0, size, size)
        }
        b.setCompoundDrawablesRelative(swatch, null, null, null)
        b.compoundDrawablePadding = gap
        b.setOnClickListener {
            if (laeuft != null) return@setOnClickListener // one colour at a time
            laeuft = f.label
            zeigeFarben()
            send("light.turn_on", f.data)
            // no endless „…“: should no answer redraw the chips, they answer again after the call's longest wait
            farben.postDelayed({ if (laeuft == f.label) refresh(null) }, LAEUFT_HOECHSTENS_MS)
        }
        return b
    }

    private fun set(v: Int) {
        slider.value = v.coerceIn(0, 100).toFloat()
        show(v)
    }

    private fun show(v: Int) {
        value.text = level.says(v)
    }

    private fun pick(v: Int) {
        val (service, data) = level.call(v)
        send(service, data)
    }

    private companion object {
        const val FARBEN_JE_REIHE = 3
        const val LAEUFT_HOECHSTENS_MS = 60_000L
    }
}
