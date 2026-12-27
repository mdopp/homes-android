package cloud.dopp.homes.data

import android.net.Uri
import cloud.dopp.homes.HomesConfig

/**
 * Recognises what Homes hands the app to pair it: the device token, the `pair`
 * redirect deep link with its one-time code and the `setup` QR content — under the one scheme
 * [HomesConfig.SCHEME] and the one prefix [HomesConfig.TOKEN_PREFIX] (laib ADR
 * 0022). Nothing here throws.
 */
object PairLinks {

    /** What a `setup` QR names: the server, a one-time code when one rode along, and whom an invitation is for. */
    data class Setup(val server: String, val code: String?, val name: String? = null)

    private const val NAME_MAX = 40

    /** True iff [token] starts with the prefix and carries something after it. */
    fun isDeviceToken(token: String?): Boolean {
        if (token.isNullOrBlank()) return false
        val p = HomesConfig.TOKEN_PREFIX
        return token.startsWith(p) && token.length > p.length
    }

    private fun ours(uri: Uri, host: String): Boolean =
        HomesConfig.SCHEME.equals(uri.scheme, ignoreCase = true) && host.equals(uri.host, ignoreCase = true)

    /** True iff [uri] is a `pair` deep link — with a code or not. */
    fun isPairLink(uri: Uri): Boolean = ours(uri, HomesConfig.PAIR_HOST)

    /**
     * The one-time code of `cloud.dopp.homes://pair#code=…`, or null. It rides the fragment,
     * parsed by hand. A token in the link, as Homes sent before the code, is not taken (homes ADR 0011).
     */
    fun pairCode(uri: Uri): String? =
        if (isPairLink(uri)) paramFrom(uri.encodedFragment, HomesConfig.PAIR_CODE_PARAM) else null

    /**
     * Parse scanned QR [text] as `cloud.dopp.homes://setup?server=<url>&code=<code>`.
     * Null when it isn't one or names no server. Without a code the person pairs
     * through /pair-device instead.
     */
    fun parseSetup(text: String): Setup? {
        val uri = runCatching { Uri.parse(text.trim()) }.getOrNull() ?: return null
        if (!ours(uri, HomesConfig.SETUP_HOST)) return null
        return runCatching {
            val server = uri.getQueryParameter(HomesConfig.SETUP_SERVER_PARAM)
            if (server.isNullOrBlank()) return@runCatching null
            Setup(
                server,
                uri.getQueryParameter(HomesConfig.PAIR_CODE_PARAM)?.ifBlank { null },
                uri.getQueryParameter(HomesConfig.SETUP_NAME_PARAM)?.trim()?.take(NAME_MAX)?.ifBlank { null },
            )
        }.getOrNull()
    }

    /** Pull `key=…` out of a raw `k=v&k=v` string (a URL's fragment), decoded. */
    private fun paramFrom(s: String?, key: String): String? {
        if (s.isNullOrBlank()) return null
        val raw = s.split("&")
            .firstOrNull { it.startsWith("$key=") }
            ?.substringAfter("=") ?: return null
        val decoded = runCatching { Uri.decode(raw) }.getOrNull() ?: raw
        return decoded.ifBlank { null }
    }
}
