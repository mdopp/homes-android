package cloud.dopp.homes.laufwerk

import java.io.Closeable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Reading a file in blocks of 1 MB, the next one fetched ahead: Android asks a proxy descriptor for at most
 * 128 KB at a time, and one round trip to the box for each would make a film stutter. [lies] reads the
 * bytes at an offset, fewer only at the end. One thread asks; the blocks come on two of its own.
 */
class Bloecke(private val groesse: Long, private val lies: (offset: Long, laenge: Int) -> ByteArray) : Closeable {

    private val faeden: ExecutorService = Executors.newFixedThreadPool(2)
    private val da = LinkedHashMap<Long, Future<ByteArray>>()

    /** Up to [laenge] bytes at [offset] into [ziel]; how many. */
    fun lesen(offset: Long, laenge: Int, ziel: ByteArray): Int {
        var n = 0
        while (n < laenge && offset + n < groesse) {
            val nr = (offset + n) / BLOCK
            val im = ((offset + n) % BLOCK).toInt()
            val block = block(nr)
            if (im >= block.size) break
            val teil = minOf(laenge - n, block.size - im)
            block.copyInto(ziel, n, im, im + teil)
            n += teil
        }
        return n
    }

    private fun block(nr: Long): ByteArray {
        val dieser = holen(nr)
        holen(nr + 1)
        while (da.size > BEHALTEN) da.remove(da.keys.first())
        return try {
            dieser.get()
        } catch (e: ExecutionException) {
            da.remove(nr) // asked again, it is read again
            throw e.cause ?: e
        }
    }

    private fun holen(nr: Long): Future<ByteArray> {
        val offset = nr * BLOCK
        val neu = da.remove(nr) ?: faeden.submit<ByteArray> {
            if (offset >= groesse) ByteArray(0) else lies(offset, minOf(BLOCK.toLong(), groesse - offset).toInt())
        }
        da[nr] = neu // the latest used last
        return neu
    }

    override fun close() {
        faeden.shutdownNow()
    }

    private companion object {
        const val BLOCK = 1 shl 20
        const val BEHALTEN = 4
    }
}
