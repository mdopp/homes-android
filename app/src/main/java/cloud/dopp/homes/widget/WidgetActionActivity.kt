package cloud.dopp.homes.widget

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import cloud.dopp.homes.data.ApiClient
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.unterwegs.Finger
import org.json.JSONObject
import kotlin.concurrent.thread

/**
 * A device action's one visible screen. Three jobs, all of them things a
 * headless receiver cannot do itself:
 *
 * 1. **Confirm dialog** for a sensitive action (garage/door/gate, lock, alarm
 *    panel). Launched by the headless [WidgetActionReceiver] only when the
 *    server returns the 403 confirm gate — so ordinary toggles never spawn a
 *    visible screen. Whether a confirm is needed stays server-authoritative;
 *    only the wording is decided here, via [ConfirmVerb].
 * 2. **Lock chooser** (#92) — the one dialog that is not a reaction to a call,
 *    but the thing that decides *which* call is made. A lock on the start
 *    screen and its app-icon shortcut (#97) open exactly this, never a call.
 * 3. **Shortcut trampoline** (#97): an app-icon shortcut can only start an
 *    activity, so a non-sensitive device's shortcut lands here and is handed
 *    straight to [WidgetActionReceiver] as the device's own toggle.
 *
 * The activity deliberately declares **no `showWhenLocked`** and dismisses no
 * keyguard: sitting behind the device lock is what makes a front-door control
 * acceptable at all.
 */
class WidgetActionActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val entityId = intent.getStringExtra(WidgetActionReceiver.EXTRA_ENTITY)?.takeIf { it.isNotBlank() }
        if (entityId == null) {
            finish()
            return
        }
        // Homes refused the switch because the phone is not at home: say it, offer the browser.
        intent.getStringExtra(EXTRA_UNTERWEGS)?.let {
            nochmal(entityId, it)
            return
        }
        // Lock chooser (#92) carries no service — the pick names it.
        if (intent.getBooleanExtra(EXTRA_LOCK_CHOOSE, false)) {
            showLockChooser(entityId)
            return
        }
        // App-icon shortcut tap (#97). The domain is **never taken from the
        // intent**: it is the entity id's own prefix, the very string the call
        // would be made against, so a stale or forged shortcut aimed at a lock
        // does nothing at all here.
        if (intent.getBooleanExtra(EXTRA_SHORTCUT_TOGGLE, false)) {
            if (DeviceShortcuts.actsDirectly(DeviceShortcuts.domainOf(entityId))) {
                sendBroadcast(WidgetActionReceiver.tap(this, entityId, label(entityId), null))
            }
            finish()
            return
        }
        val service = intent.getStringExtra(WidgetActionReceiver.EXTRA_SERVICE)
        if (service == null) {
            finish()
            return
        }
        showConfirm(entityId, service)
    }

    /** Refused from outside with nobody there to ask: the same call here, where the finger can be asked for; else [satz] and the browser. */
    private fun nochmal(entityId: String, satz: String) {
        val dienst = intent.getStringExtra(WidgetActionReceiver.EXTRA_SERVICE)
        if (dienst == null || !Finger.tresor.da()) return Unterwegs.fragen(this, entityId, satz) { finish() }
        ActionDialog.scrim(this)
        runService(entityId, dienst, intent.getStringExtra(WidgetActionReceiver.EXTRA_DATA)?.let(HomesHttp::json), confirmed = false)
    }

    /** The question for one service call: the device, how it is now, and the one button that names the service's own direction (#85). */
    private fun showConfirm(entityId: String, service: String) =
        fragen(entityId, { runService(entityId, service) }) { ActionSheets.confirm(ConfirmVerb.of(service)) }

    /**
     * A lock's chooser (#92). **This pick is the confirmation** — the user named the direction in a sheet that
     * carries the device's name, so the call goes out `confirmed = true`. „Tür öffnen“ appears only when the
     * lock's card said it has a latch ([EXTRA_FEATURES], read from the card the start screen shows); without
     * it — an app-icon shortcut carries none — [LockChooser] offers the two bolt directions only. The card read
     * here never adds a button: one that comes late would push the others from under the thumb.
     */
    private fun showLockChooser(entityId: String) {
        val features = intent.getIntExtra(EXTRA_FEATURES, -1).takeIf { it >= 0 }
        val dienste = ActionSheets.lock(features).items.map { it.service }
        fragen(entityId, { i -> dienste[i]?.let { runService(entityId, it) } ?: finish() }) { ActionSheets.lock(features, it) }
    }

    /** The sheet at once by the device's name; how it is now, and which action fits, as soon as Homes says it. */
    private fun fragen(entityId: String, onPick: (Int) -> Unit, sheet: (state: String?) -> ActionSheet) {
        val dialog = ActionDialog.show(this, label(entityId), null, sheet(null), onPick, { finish() })
        ActionDialog.geraet(dialog, entityId, null)
        thread {
            val card = runCatching { ApiClient(applicationContext).getCard(entityId) }.getOrNull() ?: return@thread
            runOnUiThread {
                if (!dialog.isShowing) return@runOnUiThread
                ActionDialog.geraet(dialog, entityId, card)
                ActionDialog.aktionen(dialog, sheet(card.state), onPick)
            }
        }
    }

    /**
     * Run one service for [entityId], then finish. `confirmed` where the user
     * gave an explicit yes first; a tap done again ([nochmal]) never is.
     */
    private fun runService(entityId: String, service: String, data: JSONObject? = null, confirmed: Boolean = true) {
        val name = label(entityId)
        thread {
            // The call's own answer decides (#111): a refused "Abschließen" must not end in silence.
            val r = runCatching { ApiClient(applicationContext).call(entityId, service, confirmed, data, Finger.Wer(name)) }
            val unterwegs = r.exceptionOrNull() as? ApiClient.UnterwegsException
            if (unterwegs == null && r.getOrNull() != true) WidgetActionReceiver.reportFailure(applicationContext, name)
            DeviceTaps.done(applicationContext, entityId)
            runOnUiThread { if (unterwegs != null) Unterwegs.fragen(this, entityId, unterwegs.satz) { finish() } else finish() }
        }
    }

    /** What to call the device in a dialog: the name the caller carried, else the entity id. */
    private fun label(entityId: String): String =
        intent.getStringExtra(EXTRA_NAME).orEmpty().ifBlank { entityId }

    companion object {
        /** Boolean extra: open the lock chooser instead of a confirm (#92). */
        const val EXTRA_LOCK_CHOOSE = "lock_choose"

        /**
         * Boolean extra: an app-icon shortcut (#97) wants the device's ordinary
         * toggle. Only honoured for a domain [DeviceShortcuts] lets act directly
         * — never for a lock.
         */
        const val EXTRA_SHORTCUT_TOGGLE = "shortcut_toggle"

        /** String extra: the device's name, for wording only — never to decide anything. */
        const val EXTRA_NAME = "device_name"

        /** Int extra: the lock's `supported_features` from its card; -1 when unknown. */
        const val EXTRA_FEATURES = "supported_features"

        /** String extra: Homes' sentence for a switch refused because the phone is not at home ([Unterwegs]). */
        const val EXTRA_UNTERWEGS = "unterwegs"

        /** The question of [Unterwegs] for a tap that has no screen of its own. */
        fun unterwegs(ctx: Context, entityId: String, e: ApiClient.UnterwegsException): Intent = Intent(ctx, WidgetActionActivity::class.java)
            .putExtra(WidgetActionReceiver.EXTRA_ENTITY, entityId)
            .putExtra(EXTRA_UNTERWEGS, e.satz)
            .putExtra(WidgetActionReceiver.EXTRA_SERVICE, e.dienst)
            .putExtra(WidgetActionReceiver.EXTRA_DATA, e.daten)
            .addFlags(ActionDialog.TASK_FLAGS)
    }
}
