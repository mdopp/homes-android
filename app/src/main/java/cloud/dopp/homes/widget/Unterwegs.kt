package cloud.dopp.homes.widget

import android.app.Activity
import cloud.dopp.homes.R
import cloud.dopp.homes.data.ApiClient
import cloud.dopp.homes.unterwegs.Finger
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.lang.ref.WeakReference

/**
 * A switch from outside the house (homes ADR 0009, owner 2026-12-22: „Alle Geräte sollten nur aus dem VPN,
 * WLAN oder 2nd Factor geschaltet werden dürfen.“): Homes refuses the phone's token there, and the app says
 * Homes' sentence and offers the way that works, the device's page in the browser, behind the second factor.
 * The app does not decide it: it asks nothing about the network, it reads Homes' answer. A phone with its owner's finger ([Finger]) seldom gets here.
 */
object Unterwegs {
    private var offen = WeakReference<BottomSheetDialog>(null)

    /** The one question, on [activity]'s screen; a second refusal while it is open adds none. [ende] once it is answered. */
    fun fragen(activity: Activity, entityId: String, satz: String, paintScrim: Boolean = true, ende: () -> Unit = {}) {
        if (activity.isFinishing || steht()) return ende()
        offen = WeakReference(
            ActionDialog.show(
                activity = activity,
                title = activity.getString(R.string.unterwegs_titel),
                message = satz.ifBlank { activity.getString(R.string.unterwegs_satz) } + if (Finger.moeglich(activity) && !Finger.tresor.da()) "\n\n" + activity.getString(R.string.finger_hinweis) else "",
                sheet = ActionSheet(listOf(ActionItem(R.string.unterwegs_browser, ActionTone.PRIMARY, icon = R.drawable.ic_webseite))),
                onPick = {
                    activity.startActivity(HomesPages.intent(activity, HomesPages.geraet(entityId)))
                    ende()
                },
                onCancel = ende,
                paintScrim = paintScrim,
            ).apply { setOwnerActivity(activity) },
        )
    }

    /** The question is on screen; a dialog whose screen Android took away still says it shows, and does not count. */
    private fun steht(): Boolean = offen.get()?.let { it.isShowing && it.ownerActivity?.isDestroyed == false } ?: false

    /** [call] for a screen of the app, off the main thread: refused from outside it is `false`, and the question is asked. */
    fun gerufen(activity: Activity, entityId: String, call: () -> Boolean): Boolean = try {
        call()
    } catch (e: ApiClient.UnterwegsException) {
        activity.runOnUiThread { fragen(activity, entityId, e.satz, paintScrim = false) }
        false
    }
}
