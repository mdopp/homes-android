package cloud.dopp.homes.data

import android.content.Context
import java.io.File

/**
 * The last good answer of a screen's first call, kept on the phone (the owner, 2026-12-07: „In der App auf Skills
 * klicken dauert fast 10 Sekunden … Stell sicher dass das UI responsive ist!“): a screen draws it at once and asks
 * Homes behind it, then draws again in place. One file per [name] in the app's cache folder, for the Homes the phone
 * is paired with (another Homes, another file); Android may clear it, and then the screen asks as before. Never a
 * secret: only what the screen shows.
 */
object Vorrat {
    private const val ORDNER = "vorrat"

    private fun datei(ctx: Context, name: String): File? {
        val base = ServerStore.baseUrl(ctx) ?: return null
        val schluessel = Integer.toHexString(base.hashCode())
        return File(File(ctx.cacheDir, ORDNER), "$schluessel-$name.json")
    }

    /** The kept answer for [name], or null. Read it off the main thread when it can be large. */
    fun lies(ctx: Context, name: String): String? = runCatching { datei(ctx, name)?.takeIf { it.isFile }?.readText() }.getOrNull()

    /** Another person may hold the phone now: nothing kept is theirs to see. */
    fun leeren(ctx: Context) {
        runCatching { File(ctx.cacheDir, ORDNER).deleteRecursively() }
    }

    /** Keeps [body] as [name]'s answer; a failure to write only means the next open asks Homes first. */
    fun merke(ctx: Context, name: String, body: String) {
        runCatching {
            val f = datei(ctx, name) ?: return
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, f.name + ".neu")
            tmp.writeText(body)
            tmp.renameTo(f)
        }
    }
}
