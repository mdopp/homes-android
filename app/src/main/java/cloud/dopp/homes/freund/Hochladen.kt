package cloud.dopp.homes.freund

import android.content.ContentResolver
import android.net.Uri
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.FileNotFoundException

/** The file [uri] as it goes to Homes, never whole in memory; [stand] hears each new percent when its [gross] is known. */
class Hochladen(private val cr: ContentResolver, private val uri: Uri, private val gross: Long, private val stand: (Int) -> Unit) : RequestBody() {
    override fun contentType(): MediaType = "application/octet-stream".toMediaType()

    override fun contentLength(): Long = gross

    override fun writeTo(sink: BufferedSink) {
        val stueck = ByteArray(STUECK)
        var da = 0L
        var vorher = -1
        (cr.openInputStream(uri) ?: throw FileNotFoundException()).use { ein ->
            while (true) {
                val n = ein.read(stueck)
                if (n < 0) break
                sink.write(stueck, 0, n)
                da += n
                val p = if (gross > 0) (da * 100 / gross).toInt() else -1
                if (p != vorher) stand(p)
                vorher = p
            }
        }
    }

    companion object {
        private const val STUECK = 64 * 1024
        private const val LANG = 120
        private val NICHT = Regex("""[/\\:*?"<>|\p{Cntrl}]""")

        /** [n] as a name Homes takes: every phone and computer can hold it. */
        fun name(n: String?): String {
            val ganz = n.orEmpty().replace(NICHT, "-").trim()
            val s = ganz.trimStart('.').trim()
            val art = s.substringAfterLast('.', "").takeIf { it.length in 1..8 }?.let { ".$it" }.orEmpty()
            return s.removeSuffix(art).take(LANG).trim().ifEmpty { "Datei" } + art
        }
    }
}
