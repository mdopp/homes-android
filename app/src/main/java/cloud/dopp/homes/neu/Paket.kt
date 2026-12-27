package cloud.dopp.homes.neu

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import java.io.File

/** What an app's file, or the installed app, says it is. */
internal data class Paket(val name: String, val version: String?, val code: Long, val schluessel: Set<Signature>) {

    /** May [neu] take this app's place: the same app, signed with the same key, newer, and the [version] that was offered? */
    fun nimmt(neu: Paket?, version: String): Boolean =
        neu != null && neu.name == name && neu.version == version && neu.code > code && schluessel.isNotEmpty() && neu.schluessel == schluessel

    companion object {
        fun hier(ctx: Context): Paket? = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, MIT_SCHLUESSEL) }.getOrNull()?.let(::aus)

        fun von(ctx: Context, datei: File): Paket? = ctx.packageManager.getPackageArchiveInfo(datei.path, MIT_SCHLUESSEL)?.let(::aus)

        private fun aus(i: PackageInfo) = Paket(i.packageName, i.versionName, PackageInfoCompat.getLongVersionCode(i), schluessel(i))

        /** The old flag too: Android 9 and 10 read a file's signature only for it. */
        @Suppress("DEPRECATION")
        private val MIT_SCHLUESSEL = PackageManager.GET_SIGNATURES or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0

        @Suppress("DEPRECATION")
        private fun schluessel(i: PackageInfo): Set<Signature> {
            val neu = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) i.signingInfo?.apkContentsSigners else null
            return (neu ?: i.signatures).orEmpty().toSet()
        }
    }
}
