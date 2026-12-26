package cloud.dopp.homes

import android.content.Context
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.data.Card
import cloud.dopp.homes.widget.ActionDialog
import cloud.dopp.homes.widget.ActionItem
import cloud.dopp.homes.widget.ActionRow
import cloud.dopp.homes.widget.ActionSheet
import cloud.dopp.homes.widget.ActionSheets
import cloud.dopp.homes.widget.ActionTone
import cloud.dopp.homes.widget.ConfirmVerb
import cloud.dopp.homes.widget.LockChoice
import cloud.dopp.homes.widget.WidgetActionActivity
import cloud.dopp.homes.widget.WidgetActionReceiver
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

/**
 * The common shape of every widget action dialog (#113) and the task they run in
 * (#114).
 *
 * Reported from the device: "Abbrechen" sat in a different place for the door
 * than for the gate. Three dialog forms stood side by side — a confirm with a
 * positive button, the lock chooser with a list *plus* a neutral button (which
 * Material puts far left), and the colour palette with a bare list — so the
 * safe answer moved with the dialog. Muscle memory then finds the wrong thing,
 * and on a front door that is not a cosmetic problem.
 *
 * What is asserted here is the arrangement, which is pure: every sheet ends with
 * the cancel footer, no action can ever occupy that place, and the one dangerous
 * entry (`lock.open`) stays last, marked and warned — the #92 rule, kept.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ActionSheetTest {

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    /** Every sheet the app can show today, including both lock variants. */
    private fun allSheets(): List<Pair<String, ActionSheet>> = buildList {
        for (verb in ConfirmVerb.values()) add("confirm/$verb" to ActionSheets.confirm(verb))
        add("lock/no-latch" to ActionSheets.lock(null))
        add("lock/no-latch-0" to ActionSheets.lock(0))
        add("lock/latch" to ActionSheets.lock(1))
    }

    // --- the shape ------------------------------------------------------------

    /** The whole ticket in one assertion: Abbrechen is always the last row. */
    @Test fun cancelIsTheLastRowOfEverySheet() {
        for ((name, sheet) in allSheets()) {
            val rows = sheet.rows
            assertEquals("$name: cancel is the footer", ActionRow.Cancel, rows.last())
            assertEquals("$name", rows.lastIndex, sheet.cancelIndex)
            // …and it appears exactly once, so there is one place to look.
            assertEquals("$name", 1, rows.count { it == ActionRow.Cancel })
        }
    }

    /** No action — dangerous or not — may sit where another dialog puts Abbrechen. */
    @Test fun noActionEverSitsInTheCancelSlot() {
        for ((name, sheet) in allSheets()) {
            val last = sheet.rows[sheet.cancelIndex]
            assertFalse("$name: an action reached the footer", last is ActionRow.Pick)
            for (row in sheet.rows.dropLast(1)) {
                assertNotEquals("$name: cancel above an action", ActionRow.Cancel, row)
            }
        }
    }

    /** The actions keep the order the sheet declared — nothing is re-shuffled. */
    @Test fun everyActionIsPickableExactlyOnceInOrder() {
        for ((name, sheet) in allSheets()) {
            val picks = sheet.rows.filterIsInstance<ActionRow.Pick>()
            assertEquals("$name", sheet.items.size, picks.size)
            picks.forEachIndexed { i, pick ->
                assertEquals("$name", i, pick.index)
                assertEquals("$name", sheet.items[i], pick.item)
            }
        }
    }

    // --- the dangerous entry (#92, unchanged) ---------------------------------

    /**
     * "Tür öffnen" is the last entry, marked dangerous, and preceded by its own
     * warning line — set apart, but above the footer, not in it.
     */
    @Test fun theDoorIsLastMarkedAndWarned() {
        val sheet = ActionSheets.lock(1)
        assertEquals(3, sheet.items.size)
        assertEquals(LockChoice.OPEN.service, sheet.items.last().service)
        assertEquals(ActionTone.DANGEROUS, sheet.items.last().tone)
        assertTrue(sheet.hasDangerous)
        // The one that fits the state is orange, the other quiet; while the state is not known, neither (owner 2026-12-26).
        fun orange(state: String?) = ActionSheets.lock(1, state).items.filter { it.tone == ActionTone.PRIMARY }.map { it.service }
        assertEquals(emptyList<String>(), orange(null))
        assertEquals(listOf("lock.unlock"), orange("locked"))
        assertEquals(listOf("lock.lock"), orange("unlocked"))

        val rows = sheet.rows
        val note = rows.filterIsInstance<ActionRow.Note>().single()
        val danger = rows.indexOfFirst { it is ActionRow.Pick && it.item.tone == ActionTone.DANGEROUS }
        assertEquals("the warning stands directly above the door", danger - 1, rows.indexOf(note))
        assertEquals("the door is the last action", sheet.items.lastIndex, (rows[danger] as ActionRow.Pick).index)
        assertEquals(R.string.widget_open_door_note, note.textRes)
        assertEquals("Öffnet die Tür – nicht nur das Schloss.", ctx.getString(note.textRes))
    }

    /** No latch bit ⇒ no door entry and nothing dangerous at all (#92). */
    @Test fun withoutALatchNothingDangerousIsOffered() {
        for (features in listOf(null, 0, 2, 4, 8)) {
            val sheet = ActionSheets.lock(features)
            assertFalse("features $features", sheet.hasDangerous)
            assertEquals("features $features", 2, sheet.items.size)
            assertTrue("features $features", sheet.rows.none { it is ActionRow.Note })
            for (item in sheet.items) assertNotEquals("lock.open", item.service)
        }
    }

    /** `lock.open` reads as dangerous wherever it turns up, confirm gate included. */
    @Test fun theLatchIsDangerousInEveryDialog() {
        val unlatch = ActionSheets.confirm(ConfirmVerb.UNLATCH)
        assertTrue(unlatch.hasDangerous)
        assertEquals(R.string.widget_open_door_note, unlatch.noteRes)
        for (verb in ConfirmVerb.values().filter { it != ConfirmVerb.UNLATCH }) {
            val sheet = ActionSheets.confirm(verb)
            assertFalse("$verb", sheet.hasDangerous)
            assertEquals("$verb", ActionTone.PRIMARY, sheet.items.single().tone)
        }
    }

    /** A dangerous entry above an ordinary one cannot even be built. */
    @Test fun theArrangementIsStructuralNotAConvention() {
        val door = ActionItem(R.string.widget_confirm_unlatch, ActionTone.DANGEROUS)
        val bolt = ActionItem(R.string.widget_confirm_lock, ActionTone.NORMAL)
        for (bad in listOf(listOf(door, bolt), listOf(bolt, door, bolt))) {
            try {
                ActionSheet(bad, R.string.widget_open_door_note)
                throw AssertionError("a dangerous action before an ordinary one must not build")
            } catch (e: IllegalArgumentException) {
                // exactly right
            }
        }
        // …and a dangerous entry without its warning is refused too.
        try {
            ActionSheet(listOf(door))
            throw AssertionError("a dangerous action must carry its warning")
        } catch (e: IllegalArgumentException) {
        }
    }

    // --- wording and payloads -------------------------------------------------

    /** The words still come from the #85 table, not from a second set here. */
    @Test fun theWordsComeFromTheConfirmTable() {
        assertEquals("Tür öffnen", ctx.getString(ActionSheets.confirm(ConfirmVerb.UNLATCH).items.single().labelRes))
        assertEquals("Abschließen", ctx.getString(ActionSheets.lock(null).items[1].labelRes))
    }

    // --- the task the dialog runs in (#114) -----------------------------------

    /**
     * The dialogs used to show the last open app screen because they started
     * inside the app's task and are translucent. Asserted over the manifest, since
     * nothing about a missing attribute would fail to compile.
     */
    @Test fun everyDialogActivityRunsInItsOwnTask() {
        val manifest = File(locate("src/main"), "AndroidManifest.xml").readText()
        val activities = Regex("<activity[^>]*?/>", RegexOption.DOT_MATCHES_ALL)
            .findAll(manifest).map { it.value }.toList()
        for (name in listOf(".widget.WidgetActionActivity")) {
            val decl = activities.single { it.contains("android:name=\"$name\"") }
            assertTrue("$name needs its own task (#114)", decl.contains("android:taskAffinity=\"\""))
            assertTrue("$name must stay out of Recents", decl.contains("android:excludeFromRecents=\"true\""))
            assertTrue("$name is not exported", decl.contains("android:exported=\"false\""))
        }
        // The keyguard rule of #92 is untouched by any of this.
        for (flag in listOf("showWhenLocked", "turnScreenOn", "dismissKeyguard")) {
            assertFalse(flag, manifest.contains(flag))
        }
    }

    /** A second action must not be folded back into the first one's task. */
    @Test fun theLaunchFlagsMatchThatTask() {
        assertTrue(ActionDialog.TASK_FLAGS and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(ActionDialog.TASK_FLAGS and Intent.FLAG_ACTIVITY_MULTIPLE_TASK != 0)
        // Nothing that would drag the activity back into the app's task.
        assertEquals(0, ActionDialog.TASK_FLAGS and Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    /**
     * One shape means one code path: no widget dialog builds its own button row
     * any more, so the fourth sheet (#90) cannot quietly become a fourth form.
     */
    @Test fun noWidgetDialogBuildsItsOwnButtonRow() {
        val dir = File(locate("src/main"), "java/cloud/dopp/homes/widget")
        for (src in dir.walkTopDown().filter { it.isFile && it.extension == "kt" }) {
            if (src.name == "ActionDialog.kt") continue
            val text = src.readText()
            for (call in listOf("setNeutralButton", "setPositiveButton", "setNegativeButton", "setItems(")) {
                assertFalse("${src.name} must go through ActionDialog (#113): $call", text.contains(call))
            }
        }
    }

    // --- the drawn dialog -----------------------------------------------------

    /** The lock chooser as it renders: a sheet with the lock's sign, the two directions side by side, no „Abbrechen“ (owner 2026-12-26). */
    @Test fun theLockChooserIsASheetWithThePairSideBySide() {
        val intent = Intent(RuntimeEnvironment.getApplication(), WidgetActionActivity::class.java)
            .putExtra(WidgetActionReceiver.EXTRA_ENTITY, "lock.haustuer")
            .putExtra(WidgetActionActivity.EXTRA_LOCK_CHOOSE, true)
        val activity = Robolectric.buildActivity(WidgetActionActivity::class.java, intent).setup().get()

        val dialog = ShadowDialog.getLatestDialog() as BottomSheetDialog
        assertTrue("a dialog is on screen", dialog.isShowing)
        assertFalse(dialog.findViewById<Button>(R.id.ad_cancel)!!.isVisible)
        assertTrue(dialog.findViewById<View>(R.id.ad_zeichen)!!.isVisible)
        // Without a widget there is no latch bit, so one pair and no warning.
        val stack = dialog.findViewById<LinearLayout>(R.id.ad_items)!!
        val paar = stack.getChildAt(0) as LinearLayout
        assertEquals(listOf(1, 2), listOf(stack.childCount, paar.childCount))
        assertEquals(LinearLayout.HORIZONTAL, paar.orientation)

        // #114: the activity paints its own backdrop instead of showing the app.
        val bg = activity.window.decorView.background
        assertTrue("the dialog gets a defined scrim", bg is ColorDrawable)
        assertEquals(ActionDialog.scrimFarbe(activity), (bg as ColorDrawable).color)

        // swiped away, back, a tap beside: nothing is called, the screen goes
        dialog.cancel()
        ShadowLooper.idleMainLooper()
        assertTrue(activity.isFinishing)
    }

    /** The state comes later: the sign, the word and the orange change, the buttons keep their places and none is added. */
    @Test fun theStateNeverMovesAButton() {
        val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val dialog = ActionDialog.show(a, "Haustür", null, ActionSheets.lock(null), {}, {})
        ActionDialog.geraet(dialog, "lock.haustuer", null)
        val stack = dialog.findViewById<LinearLayout>(R.id.ad_items)!!
        fun worte() = (stack.getChildAt(0) as LinearLayout).let { p -> (0 until p.childCount).map { p.getChildAt(it).findViewById<TextView>(R.id.ar_label).text.toString() } }
        val vorher = worte()
        assertEquals("", dialog.findViewById<TextView>(R.id.ad_message)!!.text.toString())
        assertTrue("the line keeps its place", dialog.findViewById<TextView>(R.id.ad_message)!!.isVisible)
        ActionDialog.geraet(dialog, "lock.haustuer", Card("lock.haustuer", "Haustür", "lock", null, "locked", null, supportedFeatures = 1, wort = "abgeschlossen"))
        ActionDialog.aktionen(dialog, ActionSheets.lock(null, "locked")) {}
        assertEquals("ist abgeschlossen", dialog.findViewById<TextView>(R.id.ad_message)!!.text.toString())
        assertEquals(vorher, worte())
        assertEquals(1, stack.childCount)
    }

    /**
     * #119: the backdrop lets a little more through than it did in v2.34.0 (85 %),
     * without giving up what #114 bought — it is still an opaque-enough scrim of
     * the Homes ground, so the dialog looks the same whatever lies behind it.
     * The dialog's own card is fully opaque, so the text is untouched by this.
     */
    @Test fun theScrimIsLighterButStillAScrim() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        val scrim = ActionDialog.scrimFarbe(ctx)
        val alpha = (scrim ushr 24) and 0xFF
        assertTrue("the scrim got lighter than v2.34.0's 0xD9: $alpha", alpha < 0xD9)
        assertTrue("…but it is still a scrim, not a see-through window: $alpha", alpha >= 0x99)
        // The ground's own colour (gestaltung's bg, dark or light as the phone) — only the opacity is the scrim's.
        assertEquals(ctx.getColor(R.color.gestaltung_bg) and 0xFFFFFF, scrim and 0xFFFFFF)
    }

    /** Unit tests run from the module dir, but don't depend on it. */
    private fun locate(rel: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            for (candidate in listOf(File(dir, rel), File(dir, "app/$rel"))) {
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("cannot locate $rel from ${File("").absolutePath}")
    }
}
