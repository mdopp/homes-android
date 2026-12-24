package cloud.dopp.homes.laufwerk

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * A picture's preview, made on the phone: the small one a camera puts into its JPEG, from the file's first 256 KB,
 * else the picture itself scaled down, if it is not larger than 12 MB. [gedreht]: by how many degrees to turn it.
 */
class Vorschau private constructor(val jpeg: ByteArray, val gedreht: Int) {

    companion object {
        private const val KOPF = 256 shl 10
        private const val HOECHSTENS = 12L shl 20
        private const val KANTE = 512
        private const val QUALITAET = 80

        /** [lies] fills its array from an offset and says how far; null when it is no picture Android knows. */
        fun von(groesse: Long, lies: (Long, ByteArray) -> Int): Vorschau? {
            val kopf = lesen(minOf(groesse, KOPF.toLong()), lies)
            val exif = runCatching { ExifInterface(ByteArrayInputStream(kopf)) }.getOrNull()
            val gedreht = exif?.rotationDegrees ?: 0
            exif?.thumbnailBytes?.takeIf { exif.isThumbnailCompressed }?.let { return Vorschau(it, gedreht) }
            if (groesse > HOECHSTENS) return null
            return kleiner(if (groesse <= KOPF) kopf else lesen(groesse, lies))
                ?.let { b -> Vorschau(ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, QUALITAET, it) }.toByteArray(), gedreht) }
        }

        private fun lesen(laenge: Long, lies: (Long, ByteArray) -> Int): ByteArray {
            val alles = ByteArrayOutputStream(laenge.toInt())
            val teil = ByteArray(KOPF)
            while (alles.size() < laenge) {
                val n = lies(alles.size().toLong(), teil)
                if (n <= 0) break
                alles.write(teil, 0, n)
            }
            return alles.toByteArray()
        }

        /** [bild] scaled down towards [kante]; null when it is no picture Android knows. */
        fun kleiner(bild: ByteArray, kante: Int = KANTE): Bitmap? {
            val mass = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bild, 0, bild.size, mass)
            val teiler = generateSequence(1) { it * 2 }.first { maxOf(mass.outWidth, mass.outHeight) / (it * 2) < kante }
            return BitmapFactory.decodeByteArray(bild, 0, bild.size, BitmapFactory.Options().apply { inSampleSize = teiler })
        }
    }
}
