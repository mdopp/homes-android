package cloud.dopp.homes.neu

import android.content.Context
import android.os.StatFs
import androidx.annotation.StringRes
import cloud.dopp.homes.R
import cloud.dopp.homes.data.HomesHttp
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Gets the new version from the app's own releases and looks at it before Android does. */
internal class Herunterladen(private val ctx: Context, private val quelle: String = QUELLE, private val http: OkHttpClient = NUR_HTTPS) {

    sealed interface Ende {
        data class Da(val datei: File) : Ende
        data class Nicht(@StringRes val satz: Int) : Ende
    }

    /** Blocking; [prozent] hears how far it is. What is no newer Homes signed with this app's key is deleted. */
    fun holen(version: String, prozent: (Int) -> Unit): Ende {
        weg(ctx)
        val datei = File(ordner(ctx).apply { mkdirs() }, DATEI)
        val warum = try {
            laden(version, datei, prozent)
        } catch (ignored: IOException) {
            R.string.neu_kam_nicht
        } ?: if (Paket.hier(ctx)?.nimmt(Paket.von(ctx, datei), version) == true) null else R.string.neu_falsch
        if (warum == null) return Ende.Da(datei)
        weg(ctx)
        return Ende.Nicht(warum)
    }

    private fun laden(version: String, datei: File, prozent: (Int) -> Unit): Int? {
        http.newCall(Request.Builder().url(adresse(version, quelle)).build()).execute().use { a ->
            val body = a.body
            if (!a.isSuccessful || body == null) return R.string.neu_kam_nicht
            val gross = body.contentLength()
            // the file, and Android's own copy of it while it installs
            if (gross * 2 > StatFs(datei.parent).availableBytes) return R.string.neu_kein_platz
            datei.outputStream().use { aus -> body.byteStream().use { ein -> umfuellen(ein, aus) { da -> if (gross > 0) prozent((da * HUNDERT / gross).toInt()) } } }
        }
        return null
    }

    private fun umfuellen(ein: InputStream, aus: OutputStream, da: (Long) -> Unit) {
        val stueck = ByteArray(STUECK)
        var summe = 0L
        while (true) {
            val n = ein.read(stueck)
            if (n < 0) return
            aus.write(stueck, 0, n)
            summe += n
            da(summe)
        }
    }

    companion object {
        /** Named here, never by the box: whatever it says, only our own releases are asked. */
        const val QUELLE = "https://github.com/mdopp/homes-android/releases/download"
        const val DATEI = "homes.apk"
        private const val STUECK = 64 * 1024
        private const val HUNDERT = 100
        private const val STILL = 30L
        private val NUR_HTTPS by lazy { HomesHttp.client(read = STILL).newBuilder().followSslRedirects(false).build() }

        fun adresse(version: String, quelle: String = QUELLE) = "$quelle/v$version/app-release.apk"

        private fun ordner(ctx: Context) = File(ctx.cacheDir, "neu")

        fun weg(ctx: Context) {
            ordner(ctx).deleteRecursively()
        }
    }
}
