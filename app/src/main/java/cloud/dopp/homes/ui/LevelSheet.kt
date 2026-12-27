package cloud.dopp.homes.ui

import android.content.Context
import android.view.LayoutInflater
import android.widget.Button
import android.widget.TextView
import cloud.dopp.homes.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.slider.Slider

/**
 * A favorite's level in a bottom sheet (owner, 2026-11-03, as Homes' devices page since homes#230): a slider on the row
 * moved when the list was scrolled, so the row only says its level and a tap on it opens this: the thing's name, its
 * [Regler] and „Fertig“. Fertig, back and a tap outside close it. Every call goes through [send], the device receiver's
 * way, so Homes' rule still decides it.
 */
class LevelSheet(
    context: Context,
    /** The entity this sheet sets; the screen hands it fresh levels by this. */
    val entityId: String,
    name: String,
    level: DeviceControls.Slider,
    send: (service: String, data: Map<String, Any>?) -> Unit,
    extra: List<DeviceControls.Button> = emptyList(),
) {
    val dialog = BottomSheetDialog(context, R.style.Theme_Homes_Sheet)
    private val v = LayoutInflater.from(dialog.context).inflate(R.layout.sheet_level, null, false)
    private val regler = Regler(v, name, level, send, extra)

    init {
        v.findViewById<TextView>(R.id.sheet_title).text = name
        v.findViewById<Button>(R.id.sheet_done).setOnClickListener { dialog.dismiss() }
        dialog.setContentView(v)
        dialog.setCanceledOnTouchOutside(true)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
    }

    val isShowing: Boolean get() = dialog.isShowing

    fun show() = dialog.show()

    /** Homes' fresh level for this thing; null when it has none now (a lamp out of reach). */
    fun refresh(fresh: DeviceControls.Slider?) = regler.refresh(fresh)
}
