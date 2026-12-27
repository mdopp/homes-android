package cloud.dopp.homes.neu

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cloud.dopp.homes.R
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowStatFs
import java.io.File

/** The new version's way onto the phone: from our releases only, and what does not fit is gone at once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HerunterladenTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer().apply { start() }

    /** A phone with 40 MB free. */
    @Before fun platz() = ShadowStatFs.registerStats(File(ctx.cacheDir, "neu"), 20_000, 10_000, 10_000)

    @After fun zu() = server.shutdown()

    private fun holen(prozent: (Int) -> Unit = {}) = Herunterladen(ctx, server.url("/laden").toString(), OkHttpClient()).holen("4.1.47", prozent)

    private fun nichtsBleibt() = assertFalse(File(ctx.cacheDir, "neu").exists())

    @Test
    fun itComesFromOurOwnReleases() {
        assertEquals("https://github.com/mdopp/homes-android/releases/download/v4.1.47/app-release.apk", Herunterladen.adresse("4.1.47"))
    }

    @Test
    fun aFileThatIsNotOurAppIsDeletedAndSaid() {
        server.enqueue(MockResponse().setBody(Buffer().write(ByteArray(300_000))))
        val stand = mutableListOf<Int>()
        assertEquals(Herunterladen.Ende.Nicht(R.string.neu_falsch), holen(stand::add))
        assertEquals("said how far it is", 100, stand.last())
        assertEquals(stand.sorted(), stand)
        nichtsBleibt()
        val frage = server.takeRequest()
        assertEquals("/laden/v4.1.47/app-release.apk", frage.path)
        assertNull("no key of Homes goes to GitHub", frage.getHeader("Authorization"))
    }

    @Test
    fun aMissingFileOrABrokenLineSaysItDidNotCome() {
        server.enqueue(MockResponse().setResponseCode(404))
        assertEquals(Herunterladen.Ende.Nicht(R.string.neu_kam_nicht), holen())
        server.enqueue(MockResponse().setBody(Buffer().write(ByteArray(300_000))).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
        assertEquals(Herunterladen.Ende.Nicht(R.string.neu_kam_nicht), holen())
        nichtsBleibt()
    }

    @Test
    fun aFileThatDoesNotFitIsNotBegun() {
        server.enqueue(MockResponse().setHeader("Content-Length", Long.MAX_VALUE / 4))
        assertEquals(Herunterladen.Ende.Nicht(R.string.neu_kein_platz), holen())
        nichtsBleibt()
    }

    @Test
    fun theInstalledAppIsReadWithItsName() = assertTrue(Paket.hier(ctx)!!.name == ctx.packageName)
}
