package cloud.dopp.homes.e2e

import android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
import android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import cloud.dopp.homes.hoeren.player.HoerenActivity
import cloud.dopp.homes.hoeren.player.RaumActivity
import cloud.dopp.homes.ui.HomeActivity
import cloud.dopp.homes.ui.KachelIcon
import org.junit.Assert.assertTrue
import org.junit.Test

/** Owner, 2026-12-28: from a notice „Zurück“ is „Hören“ and then the home screen, though Homes itself was opened before. */
class LiveE2EZurueck {
    private val geraet = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = geraet.targetContext

    private fun vorn(): Activity? {
        var a: Activity? = null
        geraet.runOnMainSync { a = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull() }
        return a
    }

    private fun bis(was: String, so: () -> Boolean) {
        val ende = SystemClock.elapsedRealtime() + GEDULD
        while (!so()) {
            assertTrue("never: $was; in front ${vorn()?.javaClass?.simpleName}", SystemClock.elapsedRealtime() < ende)
            SystemClock.sleep(200)
        }
        SystemClock.sleep(RUHE) // its window has the focus
        Log.i("LiveE2EZurueck", was)
    }

    @Test
    fun ausDerMeldung() {
        ctx.startActivity(Intent(ctx, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        bis("Homes is open") { vorn() is HomeActivity }
        geraet.uiAutomation.performGlobalAction(GLOBAL_ACTION_HOME)
        bis("the home screen") { vorn() == null }
        ctx.startActivity(KachelIcon.intent(ctx, KachelIcon.RAUM + "media_player.wohnen"))
        bis("the room's player") { vorn() is RaumActivity }
        geraet.uiAutomation.performGlobalAction(GLOBAL_ACTION_BACK)
        bis("Hören") { vorn() is HoerenActivity }
        geraet.uiAutomation.performGlobalAction(GLOBAL_ACTION_BACK)
        bis("the home screen again, not Homes") { vorn() == null }
    }

    private companion object {
        const val GEDULD = 30_000L
        const val RUHE = 1_000L
    }
}
