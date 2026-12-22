package cloud.dopp.homes.laufwerk

import android.os.Build
import android.os.ProxyFileDescriptorCallback
import android.system.ErrnoException
import android.system.OsConstants
import androidx.annotation.RequiresApi
import com.hierynomus.smbj.share.File

/**
 * A file on the box behind the descriptor an app holds: every read and write goes over the connection as it comes,
 * nothing is copied to the phone. Reading fetches ahead ([Bloecke]). [danach] runs once the app has let go.
 */
@RequiresApi(Build.VERSION_CODES.O)
class OffeneDatei private constructor(private val datei: File, private val bloecke: Bloecke?) : ProxyFileDescriptorCallback() {

    var danach: () -> Unit = {}
    private val laenge = if (bloecke == null) null else datei.length

    override fun onGetSize(): Long = laenge ?: io { datei.length }

    override fun onRead(offset: Long, size: Int, data: ByteArray): Int =
        io { bloecke?.lesen(offset, size, data) ?: datei.read(data, offset, 0, size).coerceAtLeast(0) }

    override fun onWrite(offset: Long, size: Int, data: ByteArray): Int = io { datei.write(data, offset, 0, size).toInt() }

    override fun onFsync() = io { datei.flush() }

    override fun onRelease() {
        bloecke?.close()
        runCatching { datei.close() }
        danach()
    }

    /** [tun]; a failure as the asking app knows one of a file. */
    private fun <T> io(tun: () -> T): T = try {
        Verbindung.uebersetzt(tun)
    } catch (e: LaufwerkFehler) {
        val nr = if (e.art == LaufwerkFehler.Art.VOLL) OsConstants.ENOSPC else OsConstants.EIO
        throw ErrnoException("zuhause", nr, e)
    }

    companion object {
        fun zumSchreiben(f: File) = OffeneDatei(f, null)

        fun zumLesen(f: File) = OffeneDatei(f, Bloecke(f.length) { offset, laenge -> lesen(f, offset, laenge) })

        private fun lesen(f: File, offset: Long, laenge: Int): ByteArray {
            val b = ByteArray(laenge)
            var n = 0
            while (n < laenge) {
                val r = f.read(b, offset + n, n, laenge - n)
                if (r <= 0) return b.copyOf(n) // shorter than it was
                n += r
            }
            return b
        }
    }
}
