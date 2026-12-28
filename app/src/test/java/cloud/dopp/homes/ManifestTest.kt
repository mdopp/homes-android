package cloud.dopp.homes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * What the app is and is not (#176; the owner's call on how the widgets stay
 * live). It is widgets and pairing, kept live by one foreground service of
 * type `specialUse` that holds the stream while the screen is on, restarts
 * after boot, and shows one quiet notification for it. It is not a poll: no
 * widget update period, no alarm, no wakelock of its own. Not `dataSync`
 * either — Android 15 caps that at 6 hours a day. No web shell, no voice
 * assistant: the one microphone is the Aufträge' dictation (laib ADR 0038 §4,
 * owner 2026-12-04), recorded into memory on a tap and written by the box's
 * Whisper, never by Android's recognizer.
 *
 * Three jobs, and only these three. The backup (the owner's call in #194, laib
 * ADR 0029): the daily pick-up of the phone's WhatsApp and Signal backups, a
 * WorkManager worker that never goes foreground and posts nothing. And
 * Hochladen (the owner's call of 2026-11-04: a large upload keeps going with
 * the screen off, with its own notification): the files shared to the music
 * and the Takeout ZIPs for the Standortverlauf. It runs in WorkManager's
 * foreground service, `dataSync`, only while it uploads, and its progress is
 * that service's notification — the app's second foreground service and its
 * second notification, beside the live widgets', and no other. And Einkauf (the
 * owner's order of 2026-12-24): a change to the shopping list made without a net
 * goes to Homes when there is one again; silent, never foreground. The folders come through the
 * system picker: no storage permission. Beside it, optional and each behind
 * its own switch and permission (laib ADR 0029): the contacts (READ_CONTACTS),
 * the call log (READ_CALL_LOG). Read only: never a
 * permission to write or send them.
 *
 * Standortverlauf (owner 2026-11-02), optional behind its own switch: the
 * location in the background, delivered by Android's own LocationManager by
 * PendingIntent to one receiver that is not exported. It adds no service,
 * no job, no alarm and no wakelock: the points go to Homes while a delivery
 * has the phone awake anyway.
 *
 * The player for podcasts and audiobooks (owner 2026-12-24: „Den Player mit allen vier Teilen bitte direkt.“): the
 * third foreground service, `mediaPlayback`, only while something plays, its media notification Android's own; and
 * the third job, the download of what the person wants on the phone, never in front and silent.
 *
 * No Google Play services, anywhere (the owner's decision, 2026-11-02): no
 * `com.google.android.gms` library, class or permission.
 *
 * Das Homes-Konto (the owner's call of 2026-11-03, #206): the household's
 * shared contacts and calendars in a real Android account „Homes“, so the
 * dialer, WhatsApp, mail and the calendar app see them. Its authenticator and
 * its two sync adapters are bound services Android alone may bind; none goes
 * foreground or posts anything. Android's SyncManager runs them, hourly at
 * most; the app schedules nothing of its own for them. They write only into
 * the account's own entries, as the sync adapter, and send back what the
 * phone changed there (supportsUploading, owner 2026-11-05); each part behind its own switch and
 * permission (WRITE_CONTACTS; READ_ and WRITE_CALENDAR).
 *
 * Auslöser (homes ADR 0004, owner 2026-11-26): the NFC permission, NFC not
 * required; one activity a touched tag opens (NDEF_DISCOVERED only, Homes' own
 * form and HA's app's), and the charger heard by a receiver the live service
 * registers while it runs — never in the manifest, no job, no alarm. „WLAN
 * anbieten“ (owner approved 2026-11-27) adds one bound HCE service, which
 * only Android's NFC stack binds and which answers only while its screen
 * offers: no foreground service, no notification.
 */
class ManifestTest {

    private val manifest by lazy { File(RepoFiles.main, "AndroidManifest.xml").readText() }
    private val gradle by lazy { File(RepoFiles.root, "app/build.gradle").readText() }
    private val sources by lazy { RepoFiles.mainKotlin().associate { RepoFiles.relative(it) to it.readText() } }

    /** The one file that may hold a foreground service and post its notification. */
    private val serviceFile = "app/src/main/java/cloud/dopp/homes/realtime/LiveService.kt"

    /** The live service's notification as it reads (owner 2026-12-07) and the badge's, beside it: what matters now. */
    private val zeileFile = "app/src/main/java/cloud/dopp/homes/zeile/Zeile.kt"

    /** The one file that may name WorkManager: the backup job (#194). */
    private val workerFile = "app/src/main/java/cloud/dopp/homes/sicherung/SicherungWorker.kt"

    /** „Teilen per Berührung“ (owner approved 2026-11-28): its one question, in one file; never foreground. */
    private val teilenFile = "app/src/main/java/cloud/dopp/homes/teilen/Teilen.kt"

    /** Das Telefon misst für die Werkstatt (owner 2026-12-03, homes ADR 0006): its question and its result, in one file; never foreground. */
    private val messungFile = "app/src/main/java/cloud/dopp/homes/messen/MessungFrage.kt"
    private val boxWegFile = "app/src/main/java/cloud/dopp/homes/verbindung/BoxWeg.kt"

    /** The Hochladen job (owner, 2026-11-04): its worker, its foreground and its notification, in one file. */
    private val hochladenFile = "app/src/main/java/cloud/dopp/homes/hochladen/Hochladen.kt"

    /** The Einkauf job (the owner's order of 2026-12-24): changes to the shopping list made without a net; silent, never foreground. */
    private val nachtragFile = "app/src/main/java/cloud/dopp/homes/einkauf/Nachtrag.kt"
    /** The player's download job (owner 2026-12-24): never in front, no notification. */
    private val ladenFile = "app/src/main/java/cloud/dopp/homes/hoeren/player/Laden.kt"
    private val vorratFile = "app/src/main/java/cloud/dopp/homes/hoeren/musik/Vorrat.kt"

    /** The source manifest's entries that take a library's entry out of the merged one. */
    private val removed = Regex("""<(service|receiver|provider|uses-permission)\b[^>]*tools:node="remove"[^>]*/>""")

    /** The manifest as Gradle merged it with the libraries', as the unit tests' Robolectric reads it. */
    private val merged by lazy {
        val props = java.util.Properties()
        javaClass.classLoader!!.getResourceAsStream("com/android/tools/test_config.properties")!!.use { props.load(it) }
        val path = props.getProperty("android_merged_manifest")!!
        val f = File(path).let { if (it.isAbsolute) it else File(RepoFiles.root, "app/$path") }
        f.readText()
    }

    private fun permissions(xml: String): Set<String> =
        Regex("""<uses-permission[^>]*android:name="([^"]+)"""").findAll(xml.replace(removed, ""))
            .map { it.groupValues[1].removePrefix("android.permission.") }.toSet()

    private fun noneSay(vararg needles: String, except: Set<String> = emptySet()): List<String> =
        sources.filterKeys { it !in except }
            .flatMap { (path, text) -> needles.filter { text.contains(it) }.map { "$path: $it" } }

    private val ours = setOf(
        "INTERNET",
        "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_SPECIAL_USE", // the live service
        "FOREGROUND_SERVICE_DATA_SYNC", // the Hochladen job while it uploads (owner, 2026-11-04)
        "FOREGROUND_SERVICE_MEDIA_PLAYBACK", // the player while it plays (owner 2026-12-24)
        "RECEIVE_BOOT_COMPLETED", // its restart after boot
        "POST_NOTIFICATIONS", // its notification, shown on Android 13+
        // its restart after the process died: on the exemption list a restart may go foreground
        "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
        // Kontakte und Anrufe (laib ADR 0029): read only, each behind its own switch
        "READ_CONTACTS", "READ_CALL_LOG",
        // Standortverlauf (owner 2026-11-02): behind its own switch
        "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION",
        "ACCESS_NETWORK_STATE", // whether the phone is on a Wi-Fi
        // Das Homes-Konto (owner 2026-11-03, #206): into its own account only, each part behind its own switch
        "WRITE_CONTACTS", "READ_CALENDAR", "WRITE_CALENDAR", "READ_SYNC_SETTINGS", "WRITE_SYNC_SETTINGS",
        "READ_SYNC_STATS", // whether a sync runs, for the line under „Jetzt abgleichen“
        "USE_BIOMETRIC", // Android's own window asks for the finger to switch from outside (homes ADR 0009 §8); a normal permission
        "NFC", // Auslöser (homes ADR 0004): a touched tag reported, a new tag written; a normal permission
        "REQUEST_INSTALL_PACKAGES", // the app's own new version on a tap (neu/, owner 2026-12-27); Android asks each time
        "RECORD_AUDIO", // Aufträge (laib ADR 0038 §4): the dictation, asked for on its first tap, an admin's phone only
    )

    /**
     * Exactly these permissions: the network, what the live service needs,
     * reading contacts and calls, and the Homes account's contacts and
     * calendars. No camera of the app's own: its capture screen is gone
     * (owner, 2026-11-02); the QR scanner brings its own. No storage, and
     * nothing that sends messages.
     */
    @Test
    fun thePermissionsAreExactlyTheseAndNoOthers() {
        assertEquals(ours, permissions(manifest))
    }

    /**
     * What the libraries add, and nothing more: WorkManager (the backup job,
     * #194) brings its job service and, for it, the wake lock and the network
     * state; androidx.core its receiver guard; the QR scanner of the pairing
     * (zxing-android-embedded) the camera it scans with. No storage permission
     * in any form.
     */
    @Test
    fun theMergedManifestAddsOnlyWorkManagersOwn() {
        assertEquals(
            ours + setOf("WAKE_LOCK", "cloud.dopp.homes.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION", "CAMERA"),
            permissions(merged),
        )
        listOf("STORAGE", "READ_MEDIA", "ACCESS_MEDIA_LOCATION", "SEND_SMS", "WRITE_CALL_LOG", "RECEIVE_SMS", "WRITE_SMS").forEach { word ->
            assertFalse("a storage permission: $word", permissions(merged).any { it.contains(word) })
        }
        // Google Play Protect refuses to install an app from a browser that names one of these (owner's tablet, 2026-12-26)
        listOf("READ_SMS", "RECEIVE_SMS", "BIND_NOTIFICATION_LISTENER_SERVICE", "BIND_ACCESSIBILITY_SERVICE").forEach { word ->
            assertFalse("Play Protect blocks a sideloaded app with it: $word", merged.contains("\"android.permission.$word\""))
        }
        val foreground = Regex("""android:foregroundServiceType="([^"]+)"""").findAll(merged).map { it.groupValues[1] }.toList()
        assertEquals("three foreground services, the live one, the uploads' and the player's", 3, foreground.size)
        assertEquals(setOf("specialUse", "dataSync", "mediaPlayback"), foreground.toSet())
        val wm = merged.substringAfter("androidx.work.impl.foreground.SystemForegroundService").substringBefore("/>")
        assertTrue("WorkManager's foreground service runs the uploads as a data sync: $wm", wm.contains("""android:foregroundServiceType="dataSync""""))
        assertTrue("the job runs through JobScheduler", merged.contains("androidx.work.impl.background.systemjob.SystemJobService"))
    }

    /**
     * Three foreground services: the live widgets', `specialUse`, with the reason
     * Play asks for, always there; WorkManager's, `dataSync`, for the
     * Hochladen job only while it uploads (owner, 2026-11-04); and the player's, `mediaPlayback`,
     * only while it plays (owner 2026-12-24): exported, as Android's own controls bind it, and
     * answering only them and this app.
     */
    @Test
    fun theLiveForegroundServiceAndTheUploadsAndTheWidgetLists() {
        val services = Regex("""<service\b[^>]*>""").findAll(manifest.replace(removed, "")).map { it.value }.toList()
        val foreground = services.filter { it.contains("foregroundServiceType") }
        assertEquals("foreground services: $foreground", 3, foreground.size)
        val spieler = foreground.single { it.contains("mediaPlayback") }
        assertTrue(spieler, spieler.contains("""android:name=".hoeren.player.HoerenDienst"""") && spieler.contains("""android:exported="true""""))
        assertTrue(
            "the player answers no other app",
            sources.getValue("app/src/main/java/cloud/dopp/homes/hoeren/player/HoerenDienst.kt").contains("controllerInfo.packageName == packageName || controllerInfo.isTrusted"),
        )
        val upload = foreground.single { it.contains("androidx.work.impl.foreground.SystemForegroundService") }
        assertTrue(upload, upload.contains("""android:foregroundServiceType="dataSync""""))
        val fgs = foreground.single { it != upload && it != spieler }
        assertTrue(fgs, fgs.contains("""android:name=".realtime.LiveService""""))
        assertTrue(fgs, fgs.contains("""android:foregroundServiceType="specialUse""""))
        assertTrue(fgs, fgs.contains("""android:exported="false""""))
        val block = manifest.substringAfter(fgs).substringBefore("</service>")
        assertTrue("no special-use subtype", block.contains("android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"))
        assertTrue("the subtype does not say what it is for", block.contains("live widget connection to the user's own Homes server"))
        val konto = services.filter { it.contains(".konto.") }
        assertEquals(
            "the Homes account's three services (#206)",
            listOf(".konto.KontoDienst", ".konto.KontakteSyncDienst", ".konto.KalenderSyncDienst"),
            konto.map { Regex("""android:name="([^"]+)"""").find(it)!!.groupValues[1] },
        )
        val hce = services.filter { it.contains(".ausloeser.") }
        assertEquals("one bound HCE service, „WLAN anbieten“'s", listOf(".ausloeser.WlanAnbietenDienst"), hce.map { Regex("""android:name="([^"]+)"""").find(it)!!.groupValues[1] })
        // the tool widget's list service went with it (owner 2026-11-28): no service beyond these
        assertEquals(emptyList<String>(), services - fgs - upload - spieler - konto.toSet() - hce.toSet())
        // dataSync is capped at 6 h a day (Android 15): never the live widgets', only the uploads' (the job says when it runs out)
        assertEquals("dataSync only for the uploads", 1, Regex("""foregroundServiceType="dataSync"""").findAll(manifest).count())
    }

    /**
     * „WLAN anbieten“ (owner approved 2026-11-27): a bound host-card-emulation service, not a foreground service
     * — only Android's NFC stack may bind it, for exactly the NDEF application's AID, only with the phone unlocked;
     * its screen is not exported and not in the recents.
     */
    @Test
    fun theWlanOfferIsOneBoundHceServiceForTheNdefAidUnlockedOnly() {
        val own = manifest.replace(removed, "")
        val start = own.indexOf("""android:name=".ausloeser.WlanAnbietenDienst"""")
        assertTrue(start > 0)
        val dienst = own.substring(own.lastIndexOf("<service", start), own.indexOf("</service>", start))
        assertTrue(dienst, dienst.contains("""android:permission="android.permission.BIND_NFC_SERVICE""""))
        assertFalse("not a foreground service", dienst.contains("foregroundServiceType"))
        assertTrue(dienst, dienst.contains("android.nfc.cardemulation.action.HOST_APDU_SERVICE"))
        assertTrue(dienst, dienst.contains("""android:resource="@xml/apduservice""""))
        assertEquals("one HCE service", 1, Regex("HOST_APDU_SERVICE").findAll(own).count())
        val xml = File(RepoFiles.main, "res/xml/apduservice.xml").readText()
        assertTrue(xml, xml.contains("""android:requireDeviceUnlock="true""""))
        assertEquals("exactly the NDEF application's AID", listOf("D2760000850101"), Regex("""<aid-filter android:name="([^"]+)"""").findAll(xml).map { it.groupValues[1] }.toList())
        assertFalse("never a payment service", xml.contains("payment"))
        val screen = own.substringAfter("""android:name=".ausloeser.WlanAnbietenActivity"""").substringBefore("/>")
        assertTrue(screen, screen.contains("""android:exported="false"""") && screen.contains("""android:excludeFromRecents="true""""))
        assertTrue(own.contains("""<uses-feature android:name="android.hardware.nfc.hce" android:required="false" />"""))
    }

    /**
     * The Homes account (#206): its services are bound by Android only (the
     * account manager, the sync manager), and its sync adapters take Homes'
     * data in and never send anything back.
     */
    @Test
    fun theHomesAccountIsBoundByAndroidAndWritable() {
        val own = manifest.replace(removed, "")
        fun dienst(name: String) = own.substringAfter("""android:name=".konto.$name"""").substringBefore("</service>")
        assertTrue(dienst("KontoDienst").contains("""android:permission="android.permission.ACCOUNT_MANAGER""""))
        assertTrue(dienst("KontoDienst").contains("android.accounts.AccountAuthenticator"))
        listOf("KontakteSyncDienst" to "kontakte_sync", "KalenderSyncDienst" to "kalender_sync").forEach { (name, xml) ->
            val d = dienst(name)
            assertTrue(d, d.contains("""android:permission="android.permission.BIND_SYNC_ADAPTER""""))
            assertTrue(d, d.contains("@xml/$xml"))
            val adapter = File(RepoFiles.main, "res/xml/$xml.xml").readText()
            assertTrue("$xml sends the phone's changes back (owner, 2026-11-05)", adapter.contains("""android:supportsUploading="true""""))
            assertTrue(adapter.contains("""android:accountType="cloud.dopp.homes""""))
        }
        assertTrue("the contacts app edits the account", File(RepoFiles.main, "res/xml/kontakte_konto.xml").readText().contains("<EditSchema>"))
        val kalender = sources.getValue("app/src/main/java/cloud/dopp/homes/konto/KalenderAbgleich.kt")
        assertTrue(
            "the calendars Homes lets the phone write are its own, the others read only",
            kalender.contains("if (k.schreibbar) Calendars.CAL_ACCESS_OWNER else Calendars.CAL_ACCESS_READ"),
        )
        val konto = sources.getValue("app/src/main/java/cloud/dopp/homes/konto/HomesKonto.kt")
        assertTrue("hourly at most", konto.contains("STUNDE = 60L * 60L") && konto.contains("addPeriodicSync(konto, teil.authority, Bundle.EMPTY, STUNDE)"))
    }

    /**
     * Only the Homes account writes contacts or calendars, and only as its
     * sync adapter into its own account: every URI it writes is built by
     * `alsAdapter`. Nothing else in the app writes either.
     */
    @Test
    fun onlyTheHomesAccountWritesContactsOrCalendars() {
        val schreibt = listOf("applyBatch", "newInsert", "newUpdate", "newDelete", ".insert(", ".update(", ".delete(", "bulkInsert")
        val konto = setOf(
            "app/src/main/java/cloud/dopp/homes/konto/KontakteAbgleich.kt",
            "app/src/main/java/cloud/dopp/homes/konto/KalenderAbgleich.kt",
            "app/src/main/java/cloud/dopp/homes/konto/HomesKonto.kt",
        )
        // Kontakt prüfen lassen (owner 2026-11-07): the person's own contacts, by an accepted correction only
        val korrektur = "app/src/main/java/cloud/dopp/homes/sicherung/HandyKorrektur.kt"
        val fremd = sources.filterKeys { it !in konto && it != korrektur }.filterValues { t -> t.contains("ContactsContract") || t.contains("CalendarContract") }
            .flatMap { (p, t) -> schreibt.filter { t.contains(it) }.map { "$p: $it" } }
        assertTrue("writes contacts or calendars outside the Homes account:\n" + fremd.joinToString("\n"), fremd.isEmpty())
        konto.forEach { p ->
            val t = sources.getValue(p)
            Regex("""(?:newInsert|newUpdate|newDelete|\.insert|\.update|\.delete)\(([^,)]*)""").findAll(t).forEach { m ->
                val ziel = m.groupValues[1].trim()
                assertTrue("$p writes $ziel not as the account's sync adapter", ziel.startsWith("alsAdapter(") || ziel.startsWith("zeile") || ziel == "uri" || ziel.startsWith("KontakteAbgleich.alsAdapter(") || ziel.startsWith("KalenderAbgleich.alsAdapter("))
            }
        }
    }

    /**
     * The one writer of a person's own contacts (Kontakt prüfen lassen, owner
     * 2026-11-07): data rows only, never a contact, never the calendar, never
     * as a sync adapter (the person's account syncs the edit), and only the
     * Homes account's raw contacts left out; a raw contact only made new, for
     * a new contact Homes asks for (owner 2026-11-09), never changed or
     * deleted; a group only made new, for a group the contact joins that its
     * account lacks (Kennengelernt bei, owner 2026-11-29); it is called by the corrections' run, and by „Was teilen?“'s „In meine Kontakte“ for
     * the one answer the person just took there (owner feedback 2026-11-28), and by KorrekturJetzt (field
     * bug 2026-11-29: what the person took on Homes, written without the backup — the same run, the same
     * writer, while the app runs with the screen on; no job of its own).
     */
    @Test
    fun aPersonsOwnContactIsWrittenOnlyByAnAcceptedCorrection() {
        val t = sources.getValue("app/src/main/java/cloud/dopp/homes/sicherung/HandyKorrektur.kt")
        Regex("""(newInsert|newUpdate|newDelete)\(([^)]*)\)""").findAll(t).forEach { m ->
            val ziel = m.groupValues[2].trim()
            val neuerRoh = m.groupValues[1] == "newInsert" && ziel == "ContactsContract.RawContacts.CONTENT_URI"
            assertTrue("HandyKorrektur writes $ziel, not a data row", neuerRoh || ziel == "ContactsContract.Data.CONTENT_URI" || ziel.startsWith("zeile("))
        }
        // Kennengelernt bei (owner 2026-11-29): a group joined that the contact's account lacks is made there, its one other write
        Regex("""\.insert\(\s*([^,)]*)""").findAll(t).forEach { m ->
            assertEquals("HandyKorrektur inserts only a group", "ContactsContract.Groups.CONTENT_URI", m.groupValues[1].trim())
        }
        assertTrue("never a group changed or removed", !Regex("""\.(update|delete)\(\s*ContactsContract\.Groups""").containsMatchIn(t))
        assertTrue("not as the app", !t.contains("alsAdapter") && !t.contains("CALLER_IS_SYNCADAPTER") && !t.contains("CalendarContract"))
        assertTrue("the Homes account's raw contacts are written", t.contains("ACCOUNT_TYPE} != ?") && t.contains("HomesKonto.TYP") && t.contains("RAW_CONTACT_IS_READ_ONLY} = 0"))
        val callers = sources.filter { (p, s) -> p != "app/src/main/java/cloud/dopp/homes/sicherung/HandyKorrektur.kt" && s.contains("HandyKorrektur(") }.keys
        // and „Was teilen?“'s „In meine Kontakte“ (owner feedback 2026-11-28): the one answer the person just took, on their tap
        assertEquals(
            "who builds the writer",
            setOf(
                "app/src/main/java/cloud/dopp/homes/sicherung/SicherungWorker.kt", "app/src/main/java/cloud/dopp/homes/teilen/Ankunft.kt",
                // field bug 2026-11-29: a taken correction waited for a backup that never ran
                "app/src/main/java/cloud/dopp/homes/sicherung/KorrekturJetzt.kt",
            ),
            callers,
        )
    }

    /**
     * A touched tag (homes ADR 0004): NDEF_DISCOVERED for HA's app's `https://www.home-assistant.io/tag/…` and
     * the box's own address `https://<homes>/tag/homes-…` (the app's scheme went, owner 2026-11-28);
     * it leaves nothing behind. NFC is optional: a phone without it installs the app.
     *
     * One VIEW, and only that one (§5, owner 2026-11-26): the box's own address as an App Link, verified
     * (`autoVerify`) against Homes' `/.well-known/assetlinks.json`, its host the build's `homesHost`
     * placeholder (app/build.gradle) — never `home-assistant.io`, never the app's scheme, never a path but
     * `/tag/homes-…` (Homes' `/tag/freigabe/…` stays the browser's). A link reports nothing by itself: the
     * activity asks for „Auslösen“ first (TagStandardTest's link tests) — unless Android's NFC service sent the
     * VIEW, as Android 12+ does for a touched tag's web address (TagBeruehrtTest).
     */
    @Test
    fun aTouchedTagOpensOneActivityAndNfcIsOptional() {
        val tag = manifest.substringAfter("""android:name=".ausloeser.TagActivity"""").substringBefore("</activity>")
        assertEquals("two NDEF filters", 2, Regex("android.nfc.action.NDEF_DISCOVERED").findAll(tag).count())
        assertEquals("one VIEW, the App Link", 1, Regex("android.intent.action.VIEW").findAll(tag).count())
        val link = tag.substringAfter("<intent-filter android:autoVerify=\"true\">").substringBefore("</intent-filter>")
        assertTrue("the VIEW filter is the verified one: $tag", link.contains("android.intent.action.VIEW"))
        assertTrue(link, link.contains("android.intent.category.BROWSABLE") && link.contains("""android:scheme="https""""))
        assertTrue(link, link.contains("""android:host="${'$'}{homesHost}"""") && link.contains("""android:pathPattern="/tag/homes-.*""""))
        assertFalse(link, link.contains("home-assistant.io") || link.contains("cloud.dopp.homes"))
        assertTrue(gradle, gradle.contains("manifestPlaceholders = [homesHost:"))
        assertFalse("the app's scheme is no tag", tag.contains("""android:scheme="cloud.dopp.homes""""))
        assertTrue(tag, tag.contains("""android:host="www.home-assistant.io"""") && tag.contains("""android:pathPrefix="/tag/""""))
        listOf("""android:excludeFromRecents="true"""", """android:noHistory="true"""", """android:taskAffinity=""""", "Translucent").forEach {
            assertTrue("$it: $tag", tag.contains(it))
        }
        assertEquals("NDEF_DISCOVERED nowhere else", 2, Regex("android.nfc.action.NDEF_DISCOVERED").findAll(manifest).count())
        assertEquals("autoVerify nowhere else but the Aufträge' link and the pages that are screens here (FingerTest)", 3, Regex("android:autoVerify").findAll(manifest).count())
        // a blank tag touched anywhere (owner 2026-11-27): one TECH_DISCOVERED, on LeerTagActivity, for the
        // tags that can be formatted or are Ndef; never TAG_DISCOVERED (every tag at all)
        assertEquals("TECH_DISCOVERED once", 2, Regex("android.nfc.action.TECH_DISCOVERED").findAll(manifest).count())
        val leer = manifest.substringAfter("""android:name=".ausloeser.LeerTagActivity"""").substringBefore("</activity>")
        assertTrue(leer, leer.contains("""<action android:name="android.nfc.action.TECH_DISCOVERED" />"""))
        assertTrue(leer, leer.contains("""android:resource="@xml/nfc_leer""""))
        listOf("""android:excludeFromRecents="true"""", """android:noHistory="true"""", """android:taskAffinity=""""", "Translucent").forEach {
            assertTrue("$it: $leer", leer.contains(it))
        }
        assertFalse("no TAG_DISCOVERED", manifest.contains("android.nfc.action.TAG_DISCOVERED"))
        val techs = Regex("<tech>([^<]+)</tech>").findAll(File(RepoFiles.main, "res/xml/nfc_leer.xml").readText()).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("android.nfc.tech.NdefFormatable", "android.nfc.tech.Ndef"), techs)
        assertTrue(manifest.contains("""<uses-feature android:name="android.hardware.nfc" android:required="false" />"""))
    }

    /**
     * The charger (homes ADR 0004, the owner's yes of 2026-11-26): heard only by the receiver
     * [cloud.dopp.homes.ausloeser.Ladestation] registers, and only the live service holds one — no manifest
     * receiver, no job, no alarm, no wakelock (those tests above still hold for the whole app).
     */
    @Test
    fun theChargerIsHeardOnlyWhileTheLiveServiceRuns() {
        assertFalse(manifest.contains("POWER_CONNECTED") || manifest.contains("POWER_DISCONNECTED"))
        val ladestation = "app/src/main/java/cloud/dopp/homes/ausloeser/Ladestation.kt"
        val hits = noneSay("ACTION_POWER_CONNECTED", "ACTION_POWER_DISCONNECTED", except = setOf(ladestation))
        assertTrue("left in the sources:\n" + hits.joinToString("\n"), hits.isEmpty())
        val holders = sources.filter { (p, t) -> p != ladestation && t.contains("Ladestation(") }.keys
        assertEquals("who holds the receiver", setOf(serviceFile), holders)
        val service = sources.getValue(serviceFile)
        assertTrue(service.contains("ladestation.anpassen()") && service.contains("ladestation.aus()"))
    }

    /** One receiver restarts the live service after a boot and after an app update, both allowed starts. */
    @Test
    fun theBootReceiverRestartsTheLiveServiceOnly() {
        assertEquals(1, Regex("""android.intent.action.BOOT_COMPLETED""").findAll(manifest).count())
        assertEquals(1, Regex("""android.intent.action.MY_PACKAGE_REPLACED""").findAll(manifest).count())
        val receiver = manifest.substringAfter("""android:name=".realtime.BootReceiver"""").substringBefore("</receiver>")
        assertTrue(receiver, receiver.contains("android.intent.action.BOOT_COMPLETED"))
        assertTrue(receiver, receiver.contains("android.intent.action.MY_PACKAGE_REPLACED"))
    }

    /** No widget asks Android to wake it: the live service resyncs on screen-on. */
    @Test
    fun noWidgetPolls() {
        val infos = File(RepoFiles.main, "res/xml").listFiles()!!.filter { it.name.endsWith("_widget_info.xml") }
        assertTrue("no widget info files", infos.isNotEmpty())
        val polling = infos.mapNotNull { f ->
            val period = Regex("""android:updatePeriodMillis="(\d+)"""").find(f.readText())?.groupValues?.get(1)
            if (period != "0") "${f.name}: ${period ?: "not set"}" else null
        }
        assertTrue("widgets that poll:\n" + polling.joinToString("\n"), polling.isEmpty())
    }

    @Test
    fun oneWorkerLibraryAndNoWebShellInTheBuild() {
        val work = Regex("""implementation\s+'(androidx\.work:[^:']+)""").findAll(gradle).map { it.groupValues[1] }.toList()
        assertEquals("WorkManager for the backup, the Hochladen, the Einkauf and the player's job only (#194, owner 2026-11-04, 2026-12-24)", listOf("androidx.work:work-runtime"), work)
        assertFalse("the Bubblewrap TWA block", gradle.contains("twaManifest"))
        assertFalse("android-browser-helper", gradle.contains("androidbrowserhelper"))
    }

    /**
     * The Aufträge (laib ADR 0038 §4): one screen opened by the app's scheme `cloud.dopp.homes://auftrag/<id>` and by
     * Homes' `https://<homes>/auftraege/<id>`, verified like the tag's link and never another path; it handles a fold
     * itself (the open card stays). Its share target takes text and files, behind its own switch (kann/Teilen.kt).
     * The microphone is AudioRecord into memory: no file, no recognizer of Android's.
     */
    @Test
    fun theAuftraegeOpenByTheirLinksAndKeepNoRecording() {
        val screen = manifest.substringAfter("""android:name=".auftraege.AuftraegeActivity"""").substringBefore("</activity>")
        assertTrue(screen, screen.contains("""android:scheme="cloud.dopp.homes"""") && screen.contains("""android:host="auftrag""""))
        val link = screen.substringAfter("<intent-filter android:autoVerify=\"true\">").substringBefore("</intent-filter>")
        assertTrue(link, link.contains("""android:host="${'$'}{homesHost}"""") && link.contains("""android:pathPrefix="/auftraege/""""))
        assertTrue(screen, screen.contains("smallestScreenSize") && screen.contains("screenLayout"))
        val teilen = manifest.substringAfter("""android:name=".auftraege.AuftragTeilenActivity"""").substringBefore("</activity>")
        assertTrue(teilen, teilen.contains("android.intent.action.SEND") && teilen.contains("Translucent"))
        val diktat = sources.filterKeys { it.endsWith("auftraege/Diktat.kt") }.values.single()
        assertTrue(diktat.contains("AudioRecord"))
        listOf("MediaRecorder(", "FileOutputStream", "openFileOutput", "cacheDir", "filesDir").forEach { assertFalse(it, diktat.contains(it)) }
    }

    /**
     * Seven notifications: the live service's — what matters now, its words and
     * buttons in zeile/Zeile.kt (owner 2026-12-07) —, the badge's beside it,
     * only while something waits for him (owner 2026-12-07: „auch badges am
     * Icon“), the Hochladen job's (owner, 2026-11-04), „Teilen per Berührung“'s
     * question when a phone reads this one (owner approved 2026-11-28), and the
     * Werkstatt's measurement — its question and what came of it (owner
     * 2026-12-03, homes ADR 0006) —, and that the box is down (owner
     * 2026-12-22), which asks nothing and wakes nothing itself —, and that a
     * newer version of the app is there, once each (owner 2026-12-27: „schickt eine Push Nachricht“) —, and what plays in a
     * room (owner 2026-12-28: one box per playback), silent, with its orders; each in its
     * one file, and only the live service's and the Hochladen job's go
     * foreground.
     */
    @Test
    fun noOtherNotificationNoWebShellNoVoiceInTheSources() {
        val hits = noneSay(
            "NotificationCompat", "NotificationManager", "NotificationChannel",
            except = setOf(serviceFile, zeileFile, hochladenFile, teilenFile, messungFile, boxWegFile, "app/src/main/java/cloud/dopp/homes/neu/Meldung.kt", "app/src/main/java/cloud/dopp/homes/hoeren/player/Raumboxen.kt"),
        ) + noneSay("startForeground", except = setOf(serviceFile)) + noneSay("RecognizerIntent", "SpeechRecognizer") + noneSay(
            // Homes' pages without the browser's bar (owner 2026-12-24), from the one place that opens them
            "TrustedWebActivity", "androidx.browser.trusted", except = setOf("app/src/main/java/cloud/dopp/homes/einrichtung/Seitenfenster.kt"),
        ) + noneSay("DATA_SYNC", "dataSync", except = setOf(hochladenFile))
        assertTrue("left in the sources:\n" + hits.joinToString("\n"), hits.isEmpty())
        val boxWeg = requireNotNull(sources[boxWegFile])
        listOf("okhttp", "newCall", "Handler", "WorkManager", "thread(", "Timer", "postDelayed").forEach { assertFalse("BoxWeg: $it", boxWeg.contains(it)) }
        assertTrue("the live service has no notification", sources[serviceFile]?.contains("startForeground") == true)
    }

    /**
     * Nothing that runs the app later or keeps the CPU up — no job (JobScheduler),
     * no alarm (AlarmManager), no wakelock (PowerManager) — but five workers, each
     * in its one file: the backup (#194), which never goes foreground, and
     * Hochladen (owner, 2026-11-04), in front only while it uploads, and Einkauf
     * (owner, 2026-12-24), only while a change waits, and the player's
     * download (owner 2026-12-24) and the music's (owner 2026-12-25), never in front. The player's own service keeps the phone
     * awake only while it plays, by media3's wake mode. Asking
     * PowerManager whether the screen is on is fine; holding it awake is not.
     */
    @Test
    fun noJobNoAlarmNoWakelockAndOneWorkerInTheSources() {
        val hits = noneSay(
            "JobScheduler", "JobService", "JobInfo", "JOB_SCHEDULER_SERVICE",
            "AlarmManager", "ALARM_SERVICE", "setExactAndAllowWhileIdle", "setAndAllowWhileIdle", "setAlarmClock",
            "newWakeLock", "WakeLock", "PARTIAL_WAKE_LOCK", "acquire(",
            "CoroutineWorker",
        ) + noneSay("setForeground", "ForegroundInfo", except = setOf(hochladenFile)) +
            noneSay("androidx.work", "WorkManager", "WorkRequest", except = setOf(workerFile, hochladenFile, nachtragFile, ladenFile, vorratFile))
        assertTrue("left in the sources:\n" + hits.joinToString("\n"), hits.isEmpty())
        val worker = sources.getValue(workerFile)
        assertEquals("five workers", 5, Regex(""": Worker\(""").findAll(sources.values.joinToString("\n")).count())
        assertTrue(worker.contains("class SicherungWorker(") && worker.contains(": Worker("))
        assertTrue(sources.getValue(hochladenFile).contains("class HochladenWorker("))
        assertTrue(sources.getValue(nachtragFile).contains("class EinkaufWorker("))
        assertTrue("only with a net, once per change, never on a clock", sources.getValue(nachtragFile).run { contains("NetworkType.CONNECTED") && !contains("Periodic") })
        val laden = sources.getValue(ladenFile)
        assertTrue(laden.contains("class LadeWorker(") && !laden.contains("setForeground"))
        assertTrue("what loads by itself waits for an unmetered net", laden.contains("anstossen(ctx, WLAN, NetworkType.UNMETERED)"))
        assertFalse("the backup never goes foreground", worker.contains("setForeground"))
    }

    /**
     * Standortverlauf's receiver is reached by the app's own PendingIntents
     * only, and only Aufzeichnung asks Android for locations — by
     * PendingIntent, never a one-off poll (no single update, no current
     * location, no listener that needs the process).
     */
    @Test
    fun theLocationComesByPendingIntentToOneHiddenReceiver() {
        val receiver = manifest.substringAfter("""android:name=".standort.StandortEmpfaenger"""").substringBefore("/>")
        assertTrue(receiver, receiver.contains("""android:exported="false""""))
        assertFalse(receiver, receiver.contains("intent-filter"))
        val aufzeichnung = "app/src/main/java/cloud/dopp/homes/standort/Aufzeichnung.kt"
        val hits = noneSay("requestLocationUpdates", "LocationManager", "requestTriggerSensor", except = setOf(aufzeichnung)) +
            noneSay("requestSingleUpdate", "getCurrentLocation", "LocationListener")
        assertTrue("left in the sources:\n" + hits.joinToString("\n"), hits.isEmpty())
        val calls = Regex("""requestLocationUpdates\(([^)]*)\)""").findAll(sources.getValue(aufzeichnung)).map { it.groupValues[1] }.toList()
        assertTrue("no request at all", calls.isNotEmpty())
        calls.forEach { assertTrue("a request not by PendingIntent: $it", it.trim().endsWith("haupt") || it.trim().endsWith("passiv")) }
    }

    /**
     * No Google Play services (the owner, 2026-11-02): not in the build, not
     * in the merged manifest, not in the sources. The app never needed them;
     * a phone without them works the same.
     */
    @Test
    fun noGooglePlayServices() {
        val gradles = RepoFiles.walk().filter { it.name.endsWith(".gradle") || it.name.endsWith(".gradle.kts") || it.name.endsWith(".toml") }
        assertTrue("no build files found", gradles.any { it.name == "build.gradle" })
        val inBuild = gradles.filter { f -> f.readText().let { it.contains("com.google.android.gms") || it.contains("play-services") || it.contains("com.google.firebase") } }
            .map { RepoFiles.relative(it) }
        assertTrue("Google Play services in the build: $inBuild", inBuild.isEmpty())
        assertFalse("Google Play services in the merged manifest", merged.contains("com.google.android.gms"))
        assertFalse("no cast module: it would bring them", gradles.any { it.readText().contains("media3-cast") })
        val inSources = noneSay("com.google.android.gms", "com.google.firebase")
        assertTrue("left in the sources:\n" + inSources.joinToString("\n"), inSources.isEmpty())
    }

    @Test
    fun noJobServiceOrAlarmReceiverInTheManifest() {
        // WorkManager's foreground service is named once, given its data-sync type for the Hochladen job (owner, 2026-11-04)
        val wm = Regex("""<service\s+android:name="androidx\.work\.impl\.foreground\.SystemForegroundService"[^>]*/>""")
        assertEquals(1, wm.findAll(manifest).count())
        val own = manifest.replace(removed, "").replace(wm, "")
        listOf("BIND_JOB_SERVICE", "SCHEDULE_EXACT_ALARM", "USE_EXACT_ALARM", "androidx.work", "WAKE_LOCK").forEach {
            assertFalse("manifest names $it", own.contains(it))
        }
        assertTrue("nothing a library brings is taken out any more", removed.findAll(manifest).toList().isEmpty())
    }

    /**
     * The backup folders come through the system picker and a persisted read
     * grant (#194): no broad storage access, and nothing in the app writes,
     * moves or deletes a document in WhatsApp's or Signal's folder — except a
     * restore on a new phone (#197): [SafZiel] alone makes folders and files
     * and writes them, in a folder granted for that through the same picker,
     * and never deletes, renames, moves or copies one. The one other writer is
     * no picked folder: a card's file of the Aufträge, kept as the app's own new
     * entry in Downloads (MediaStore, field report 2026-12-07, `auftraege/Oeffnen.kt`).
     */
    @Test
    fun theFoldersAreReadThroughThePickerOnly() {
        val writer = "app/src/main/java/cloud/dopp/homes/sicherung/SafZiel.kt"
        // the other side: not the phone's folders but the box's, offered to other apps (owner 2026-12-22)
        val zuhause = "app/src/main/java/cloud/dopp/homes/laufwerk/ZuhauseProvider.kt"
        val hits = noneSay(
            "MANAGE_EXTERNAL_STORAGE", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "getExternalStorageDirectory",
            "moveDocument", "copyDocument", "removeDocument",
        ) + noneSay("deleteDocument", "renameDocument", except = setOf(zuhause)) +
            noneSay("createDocument", except = setOf(writer, zuhause)) + noneSay("FLAG_GRANT_WRITE_URI_PERMISSION", except = setOf(writer)) +
            noneSay("openOutputStream", except = setOf("app/src/main/java/cloud/dopp/homes/auftraege/Oeffnen.kt"))
        assertTrue("left in the sources:\n" + hits.joinToString("\n"), hits.isEmpty())
        val saf = sources.getValue("app/src/main/java/cloud/dopp/homes/sicherung/SafOrdner.kt")
        assertTrue(saf.contains("takePersistableUriPermission(baum, Intent.FLAG_GRANT_READ_URI_PERMISSION)"))
        val modes = Regex("""openFileDescriptor\([^)]*"(\w+)"\)""")
        assertEquals("read only", setOf("r"), modes.findAll(saf).map { it.groupValues[1] }.toSet())
        // only the writer opens a document for writing, and never truncates it whole on open ("w", "wt")
        val schreibt = sources.filter { (_, text) -> modes.findAll(text).any { it.groupValues[1] != "r" } }.keys
        assertEquals(setOf(writer), schreibt)
        assertEquals(setOf("rw"), modes.findAll(sources.getValue(writer)).map { it.groupValues[1] }.toSet())
        val screen = sources.getValue("app/src/main/java/cloud/dopp/homes/ui/SicherungActivity.kt")
        assertTrue(screen.contains("ActivityResultContracts.OpenDocumentTree()"))
        val restore = sources.getValue("app/src/main/java/cloud/dopp/homes/ui/ZurueckholenActivity.kt")
        assertTrue(restore.contains("ActivityResultContracts.OpenDocumentTree()"))
    }

    /**
     * The widgets the owner took out (2026-11-02, 2026-11-03) are gone from the
     * manifest, so the launcher's picker no longer offers them: all devices,
     * the active devices, the camera, the two energy widgets beside the one that
     * stays, the two Box widgets — with their list service, capture screen and
     * file provider. Their sources and widget infos are gone too. The widget
     * for one device came back (2026-11-03); the tool widget went (2026-11-28).
     */
    /**
     * „Kontaktdaten erfragen“ (owner 2026-11-28) is no static shortcut — a static one would come before the dynamic
     * menu and push „Dokument scannen“ out — but the last dynamic one ([cloud.dopp.homes.widget.AppShortcuts]).
     * Its trampoline is not exported, has no filter, no screen and no recents entry; a picked app is heard only by
     * a receiver registered while the sheet is open, never one in the manifest.
     */
    @Test
    fun kontaktdatenErfragenIsTheLastDynamicShortcutsTrampoline() {
        val xml = File(RepoFiles.main, "res/xml/shortcuts.xml").readText()
        assertFalse("no static shortcut", Regex("""<shortcut\b""").containsMatchIn(xml))
        val activity = manifest.substringAfter("""android:name=".teilen.LinkSchickenActivity"""").substringBefore("/>")
        assertTrue(activity, activity.contains("""android:exported="false"""") && activity.contains("""android:excludeFromRecents="true""""))
        assertTrue(activity, activity.contains("Theme.Translucent.NoTitleBar"))
        assertFalse(activity, activity.contains("intent-filter"))
        val starter = sources.filter { (_, t) -> t.contains("LinkSchickenActivity::class.java") }.keys
        assertEquals("who starts it", setOf("app/src/main/java/cloud/dopp/homes/teilen/LinkSchicken.kt"), starter)
        assertFalse("its receiver is no manifest receiver", manifest.contains("LINK_GEWAEHLT"))
        val wer = sources.filter { (_, t) -> t.contains("registerReceiver(") }.keys
        assertTrue("who registers a receiver: $wer", "app/src/main/java/cloud/dopp/homes/teilen/LinkSchicken.kt" in wer)
    }

    /** One icon among the phone's apps, Homes; every other is a held tile (owner 2026-12-25 to „Hören“ and „Zuhause“: „Weg damit“). */
    @Test
    fun homesIsTheOnlyIconAmongTheApps() =
        assertEquals(1, Regex("""android\.intent\.category\.LAUNCHER""").findAll(manifest).count())

    @Test
    fun theRemovedWidgetsAreNotInTheManifest() {
        val gone = listOf(
            "DevicesWidgetProvider", "ActiveDevicesWidgetProvider", "CameraWidgetProvider",
            "EnergyStatsWidgetProvider", "EnergyTotalsWidgetProvider", "BoxOverviewWidgetProvider", "BoxServicesWidgetProvider",
            "ActiveDevicesRemoteViewsService", "CameraCaptureActivity",
            // the tool widget, empty since Notizen and Dokumente went (owner 2026-11-28: „Ein leeres Widget kann weg.“)
            "ZuhauseWidget", // an evening long; „Zuhause“ is an icon (owner 2026-12-22)
            "ToolWidgetProvider", "ToolRemoteViewsService", "ToolWidgetConfigActivity", "ToolActionActivity",
        )
        gone.forEach { name ->
            assertFalse("$name is still in the manifest", Regex("""android:name="\.(widget|ui)\.$name"""").containsMatchIn(manifest))
            assertFalse("$name is still in the merged manifest", merged.contains(".$name\""))
            assertTrue("$name.kt is still there", RepoFiles.mainKotlin().none { it.name == "$name.kt" })
        }
        // the capture's file provider went with it; the one left is Dokument scannen's (owner, 2026-11-04), which
        // also shares a card's attachment opened from the Aufträge (field report 2026-12-07)
        // and „Meine Dateien zu Hause“ (owner 2026-12-22): off in the manifest, for Android's documents interface alone
        val zwei = Regex("""<provider\b.*?</provider>""", RegexOption.DOT_MATCHES_ALL).findAll(manifest).map { it.value }.toList()
        assertEquals(2, zwei.size)
        val zuhause = zwei.single { it.contains(".laufwerk.ZuhauseProvider") }
        assertTrue(zuhause, zuhause.contains("""android:enabled="false"""") && zuhause.contains("""android:permission="android.permission.MANAGE_DOCUMENTS""""))
        val provider = zwei.single { it != zuhause }
        assertTrue(provider, provider.contains("androidx.core.content.FileProvider") && provider.contains("""android:exported="false""""))
        assertTrue(provider, provider.contains("""android:authorities="${'$'}{applicationId}.dateien""""))
        val pfade = File(RepoFiles.main, "res/xml/datei_pfade.xml").readText()
        val geteilt = Regex("""<([a-z-]+-path)\b[^>]*path="([^"]*)"""").findAll(pfade).map { it.groupValues[1] + ":" + it.groupValues[2] }.toList()
        assertEquals("only cache/scan/, cache/anhang/ and the new version for Android's installer are shared", listOf("cache-path:scan/", "cache-path:anhang/", "cache-path:neu/"), geteilt)
        assertFalse("the camera", manifest.contains("android.hardware.camera"))
        val providers = Regex("""<receiver\s+android:name="\.widget\.(\w+WidgetProvider)"""").findAll(manifest).map { it.groupValues[1] }.toSet()
        assertEquals(
            setOf("DeviceWidgetProvider"),
            providers,
        )
        assertFalse("its old picture is gone", File(RepoFiles.main, "res/layout/widget_energy.xml").exists())
        listOf(
            "energy_widget_info", "devices_widget_info", "active_devices_widget_info", "camera_widget_info",
            "energy_stats_widget_info", "energy_totals_widget_info", "box_overview_widget_info", "box_services_widget_info",
            "tool_widget_info",
        ).forEach { assertFalse("res/xml/$it.xml is still there", File(RepoFiles.main, "res/xml/$it.xml").exists()) }
    }

    /**
     * Which of Homes' module apps the phone has (owner, 2026-11-04): Android 11+
     * answers for the packages the manifest names, one by one — never every
     * package (QUERY_ALL_PACKAGES is not among [ours]). And WhatsApp, for Daten
     * erfragen's „Per WhatsApp“ (owner 2026-11-28).
     */
    @Test
    fun theModulesAppsAreAskedForByName() {
        val queries = manifest.substringAfter("<queries>").substringBefore("</queries>")
        val pakete = Regex("""<package android:name="([^"]+)"""").findAll(queries).map { it.groupValues[1] }.toSet()
        assertEquals(
            setOf(
                "app.alextran.immich", "org.jellyfin.mobile", "com.x8bit.bitwarden", "com.audiobookshelf.app",
                "org.thoughtcrime.securesms", "io.homeassistant.companion.android", "com.whatsapp",
            ),
            pakete,
        )
        assertFalse(permissions(merged).contains("QUERY_ALL_PACKAGES"))
    }

    @Test
    fun noCatchUpNoApprovalsNoDiagnostics() {
        val gone = listOf("Notice", "Approvals", "Diagnostics", "RealtimePoll", "RealtimeService", "Voice", "Pwa")
        val left = RepoFiles.mainKotlin().map { it.name }.filter { n -> gone.any { n.startsWith(it) } }
        assertTrue("left: $left", left.isEmpty())
        val layouts = File(RepoFiles.main, "res/layout").list()!!.toList()
        val oldLayouts = layouts.filter {
            it.contains("approval") || it.contains("notice") || it.contains("diagnostics") || it.contains("voice")
        }
        assertTrue("layouts left: $oldLayouts", oldLayouts.isEmpty())
    }
}
