package cloud.dopp.homes.widget

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.text.style.TextAppearanceSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toDrawable
import androidx.core.text.toSpannable
import androidx.core.view.isNotEmpty
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import cloud.dopp.homes.data.Card
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog

/**
 * Draws an [ActionSheet] — the one question of the whole app (#113/#114; owner, 2026-11-03: every
 * confirmation looks alike), since 2026-12-26 a sheet from below, where the thumb is: the thing with its
 * sign and how it is now ([geraet]), or a title and the question; then the actions, each with its sign: the
 * fitting one filled in the accent, another one quiet, the one that opens the house last, apart, in the
 * warning colour, its warning right beside it (#92). Swiping it away, the back gesture and a tap beside do
 * the same nothing, so there is no „Abbrechen“; a footer stands only where its word says more („Später“).
 *
 * It also owns the **backdrop** (#114). The action activities are translucent, so without this they showed
 * whatever happened to be on top of the app's task. [scrim] paints the activity's own window instead, so the
 * sheet looks the same whether the app is closed, backgrounded or in front.
 */
object ActionDialog {
    private const val SCRIM_ALPHA = 0xB3
    private const val ZEICHEN_ALPHA = 0x24

    /**
     * How a dialog activity must be launched (#114). `NEW_TASK` alone let the
     * activity join the app's existing task; with `taskAffinity=""` in the
     * manifest it gets a task of its own, and `MULTIPLE_TASK` keeps a second
     * action from being folded back into the first one's task.
     */
    const val TASK_FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK

    /**
     * Show [sheet] on [activity]. [onPick] gets the index into [ActionSheet.items]; [onCancel] runs for the
     * footer, a swipe, the back gesture and a tap beside.
     */
    fun show(
        activity: Activity,
        title: CharSequence,
        message: CharSequence?,
        sheet: ActionSheet,
        onPick: (Int) -> Unit,
        onCancel: () -> Unit,
        /** A neutral footer that says more than „Abbrechen“ („Später“, „Fertig“); null: none. */
        footer: CharSequence? = null,
        /** A translucent action activity paints its window ([scrim]); a screen of the app does not. */
        paintScrim: Boolean = true,
        cancelable: Boolean = true,
    ): BottomSheetDialog {
        if (paintScrim) scrim(activity)
        val dialog = BottomSheetDialog(activity, R.style.Theme_Homes_Sheet)
        val view = LayoutInflater.from(dialog.context).inflate(R.layout.dialog_action, FrameLayout(dialog.context), false)
        view.findViewById<TextView>(R.id.ad_title).text = title
        view.findViewById<TextView>(R.id.ad_message).apply {
            text = message
            isVisible = !message.isNullOrBlank()
        }
        view.findViewById<Button>(R.id.ad_cancel).apply {
            text = footer
            isVisible = footer != null
            setOnClickListener { dialog.cancel() }
        }
        dialog.setContentView(view)
        dialog.setOnCancelListener { onCancel() }
        dialog.setCancelable(cancelable)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        aktionen(dialog, sheet, onPick)
        dialog.show()
        return dialog
    }

    /** The actions of [sheet], in its order; again when the device's state says which one fits. */
    fun aktionen(dialog: BottomSheetDialog, sheet: ActionSheet, onPick: (Int) -> Unit) {
        val stack = dialog.findViewById<LinearLayout>(R.id.ad_items) ?: return
        stack.removeAllViews()
        val paar = if (sheet.nebeneinander) LinearLayout(stack.context).also(stack::addView) else null
        for (row in sheet.rows.filterIsInstance<ActionRow.Pick>()) {
            val gefahr = row.item.tone == ActionTone.DANGEROUS
            val v = pick(if (gefahr) stack else paar ?: stack, row.item, sheet.noteRes) {
                dialog.dismiss()
                onPick(row.index)
            }
            if (paar == null || gefahr) {
                stack.addView(v)
            } else {
                val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                if (paar.isNotEmpty()) lp.marginStart = stack.resources.getDimensionPixelSize(R.dimen.space_sm)
                paar.addView(v, lp)
            }
        }
    }

    /** The device's sign in its colour, and how it is now in Homes' words; [card] null: not known (yet), so nothing claimed. */
    fun geraet(dialog: BottomSheetDialog, entityId: String, card: Card?) {
        val domain = DeviceShortcuts.domainOf(entityId)
        val farbe = dialog.context.getColor(DeviceLook.tint(domain, card?.deviceClass, card).farbe)
        dialog.findViewById<ImageView>(R.id.ad_zeichen)?.apply {
            isVisible = true
            setImageResource(DeviceLook.icon(domain, card?.deviceClass, card?.state))
            imageTintList = ColorStateList.valueOf(farbe)
            backgroundTintList = ColorStateList.valueOf(ColorUtils.setAlphaComponent(farbe, ZEICHEN_ALPHA))
        }
        dialog.findViewById<TextView>(R.id.ad_message)?.apply {
            isVisible = true // the line keeps its place: nothing moves under the thumb when the word comes
            text = (card?.wort ?: card?.text)?.let { context.getString(R.string.widget_ist, it) }.orEmpty()
        }
    }

    /**
     * A defined backdrop for a translucent action activity (#114): its window is
     * painted with the scrim, gestaltung's bg at 70 % (#119), so nothing of the
     * app's task shows through and the dialog looks identical in every launch state.
     */
    fun scrim(activity: Activity) = activity.window?.setBackgroundDrawable(scrimFarbe(activity).toDrawable())
    fun scrimFarbe(ctx: Context): Int = ColorUtils.setAlphaComponent(ctx.getColor(R.color.gestaltung_bg), SCRIM_ALPHA)

    /** One action: quiet by default, filled for the fitting one, outlined red and beside its [note] for the door. */
    private fun pick(parent: ViewGroup, item: ActionItem, note: Int?, onClick: () -> Unit): View {
        val ctx = parent.context
        val gefahr = item.tone == ActionTone.DANGEROUS
        val v = LayoutInflater.from(ctx).inflate(if (gefahr) R.layout.item_action_note else R.layout.item_action_row, parent, false)
        if (gefahr && note != null) v.findViewById<TextView>(R.id.ar_hinweis).setText(note)
        val (grund, tinte) = when (item.tone) {
            ActionTone.PRIMARY -> R.drawable.btn_homes to R.color.gestaltung_accent_ink
            ActionTone.NORMAL -> R.drawable.btn_homes_ruhig to R.color.gestaltung_ink
            ActionTone.DANGEROUS -> R.drawable.btn_homes_warn to R.color.gestaltung_bad
        }
        v.findViewById<TextView>(R.id.ar_label).apply {
            val wort = item.wort ?: ctx.getString(item.labelRes)
            text = item.unter?.let { wort + "\n" + ctx.getString(it) }?.toSpannable()?.apply {
                setSpan(TextAppearanceSpan(ctx, R.style.Text_Homes_Label), wort.length, length, 0)
            } ?: wort
            setTextColor(ctx.getColor(tinte))
        }
        v.findViewById<ImageView>(R.id.ar_zeichen).apply {
            setImageResource(item.icon)
            imageTintList = ColorStateList.valueOf(ctx.getColor(tinte))
        }
        v.findViewById<View>(R.id.ar_knopf).apply {
            setBackgroundResource(grund)
            setOnClickListener { onClick() }
        }
        return v
    }
}
