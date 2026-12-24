package cloud.dopp.homes.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import cloud.dopp.homes.R
import cloud.dopp.homes.data.ApiClient
import cloud.dopp.homes.data.Automation
import cloud.dopp.homes.widget.Unterwegs

/** One automation as a device's sheet and „Automationen“ show it: its name, when it last ran, its switch. */
internal object AutomationZeile {

    /** [a]'s row; while it [schaltet] the switch waits, and one Home Assistant does not reach has none. */
    fun zeile(ctx: Context, a: Automation, schaltet: Boolean, schalten: (Boolean) -> Unit): View {
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val worte = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        worte.addView(TextView(ctx, null, 0, R.style.Text_Homes_Body).apply { text = a.name; setTextColor(ctx.getColor(R.color.gestaltung_ink)) })
        val detail = if (schaltet) ctx.getString(R.string.auto_schaltet) else GeraetWorte.detail(ctx, a, System.currentTimeMillis())
        worte.addView(TextView(ctx, null, 0, R.style.Text_Homes_Label).apply { text = detail })
        row.addView(worte, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (!a.weg) {
            val sw = SwitchCompat(ctx)
            sw.isChecked = a.an
            sw.isEnabled = !schaltet
            sw.contentDescription = a.name
            sw.thumbTintList = ColorStateList.valueOf(ctx.getColor(R.color.gestaltung_ink))
            sw.setOnCheckedChangeListener { _, an -> schalten(an) }
            row.addView(sw)
        }
        return row
    }

    fun dienst(an: Boolean) = if (an) "automation.turn_on" else "automation.turn_off"

    /** [a] on or off at Home Assistant, off the main thread; `false`: refused, or no answer. */
    fun schalte(activity: Activity, a: Automation, an: Boolean): Boolean =
        runCatching { Unterwegs.gerufen(activity, a.entityId) { ApiClient(activity.applicationContext).call(a.entityId, dienst(an)) } }.getOrDefault(false)
}
