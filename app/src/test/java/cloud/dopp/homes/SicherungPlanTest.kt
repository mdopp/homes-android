package cloud.dopp.homes

import android.Manifest
import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.appcompat.widget.SwitchCompat
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import cloud.dopp.homes.data.Napi.Quelle
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.sicherung.SicherungStore
import cloud.dopp.homes.sicherung.SicherungWorker
import cloud.dopp.homes.ui.SicherungActivity
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.Executors

/**
 * The daily backup run is there only while something is to be backed up: a
 * granted folder, or the contacts' or the SMS and calls' switch on. With
 * nothing on it is cancelled — by the switch that turned the last thing off,
 * and by a run that finds nothing on — and it comes back when one is on again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SicherungPlanTest {

    private fun ctx(): Context = ApplicationProvider.getApplicationContext()

    private fun geplant(): Boolean =
        WorkManager.getInstance(ctx()).getWorkInfosForUniqueWork(SicherungWorker.TAEGLICH).get().any { !it.state.isFinished }

    @Before
    fun auf() {
        if (runCatching { WorkManager.getInstance(ctx()) }.isFailure) {
            WorkManagerTestInitHelper.initializeTestWorkManager(ctx(), Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        }
        WorkManager.getInstance(ctx()).cancelAllWork()
        ServerStore.setBaseUrl(ctx(), "https://127.0.0.1:1")
        TokenStore.backend = ctx().getSharedPreferences("test_tokens", Context.MODE_PRIVATE)
        TokenStore.save(ctx(), "homes_device_TESTTOKEN123")
        shadowOf(ctx() as Application).grantPermissions(
            Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS,
            Manifest.permission.READ_SMS, Manifest.permission.READ_CALL_LOG,
        )
    }

    @After
    fun zu() {
        WorkManager.getInstance(ctx()).cancelAllWork()
        ServerStore.clear(ctx())
        TokenStore.clear(ctx())
    }

    @Test
    fun nothingOnPlansNoDailyRun() {
        SicherungWorker.planen(ctx())
        assertFalse(geplant())
    }

    @Test
    fun aGrantedFolderPlansIt() {
        SicherungStore(ctx()).setzeOrdner(Quelle.WHATSAPP, Uri.parse("content://com.android.externalstorage.documents/tree/primary%3AWhatsApp"))
        SicherungWorker.planen(ctx())
        assertTrue(geplant())
    }

    @Test
    fun theContactsSwitchPlansItAndTakesItAway() {
        val a = Robolectric.buildActivity(SicherungActivity::class.java).setup().get()
        val schalter = a.findViewById<SwitchCompat>(R.id.handy_kontakte)
        schalter.performClick()
        assertTrue("on: planned", geplant())
        schalter.performClick()
        assertFalse("off, nothing else on: cancelled", geplant())
    }

    @Test
    fun theSmsSwitchToo() {
        val a = Robolectric.buildActivity(SicherungActivity::class.java).setup().get()
        val schalter = a.findViewById<SwitchCompat>(R.id.handy_sms)
        schalter.performClick()
        assertTrue("on: planned", geplant())
        schalter.performClick()
        assertFalse("off, nothing else on: cancelled", geplant())
    }

    @Test
    fun oneSwitchOffKeepsItWhileTheOtherIsOn() {
        val a = Robolectric.buildActivity(SicherungActivity::class.java).setup().get()
        a.findViewById<SwitchCompat>(R.id.handy_kontakte).performClick()
        a.findViewById<SwitchCompat>(R.id.handy_sms).performClick()
        a.findViewById<SwitchCompat>(R.id.handy_kontakte).performClick()
        assertTrue("the SMS are still on", geplant())
    }

    @Test
    fun aRunWithNothingOnCancelsTheDailyRunAndANewSwitchBringsItBack() {
        WorkManager.getInstance(ctx())
            .enqueueUniquePeriodicWork(SicherungWorker.TAEGLICH, ExistingPeriodicWorkPolicy.KEEP, SicherungWorker.taeglich())
        assertTrue(geplant())
        TestWorkerBuilder<SicherungWorker>(ctx(), Executors.newSingleThreadExecutor()).build().doWork()
        assertFalse("nothing on: the run takes itself away", geplant())
        SicherungStore(ctx()).setzeKontakteAn(true)
        SicherungWorker.planen(ctx())
        assertTrue("on again: planned again", geplant())
    }
}
