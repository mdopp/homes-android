package cloud.dopp.homes.hoeren.player

import android.annotation.SuppressLint
import android.content.Context
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import cloud.dopp.homes.data.Napi
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.hoeren.musik.Lieder
import cloud.dopp.homes.ui.Gast
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * The sound kept on the phone: one cache the download fills and the player reads. The player never writes into it, so
 * the two do not wait for each other; what the download has not reached yet the player takes from the net, and goes
 * over to the phone's as soon as it is there. A broken download goes on where it stopped (Range).
 */
@OptIn(UnstableApi::class)
class Speicher private constructor(private val ctx: Context) {
    private val cache = SimpleCache(File(Ablage.ordner(ctx), "ton"), NoOpCacheEvictor(), StandaloneDatabaseProvider(ctx))

    /** The net: a publisher as itself, Homes' files with the phone's token, which goes nowhere else. */
    val netz = ResolvingDataSource.Factory(
        DefaultHttpDataSource.Factory().setUserAgent(Feed.WER).setConnectTimeoutMs(WARTEN).setReadTimeoutMs(WARTEN),
        ResolvingDataSource.Resolver { spec -> aufloesen(spec) },
    )

    @Throws(IOException::class)
    private fun aufloesen(spec: DataSpec): DataSpec {
        Gast.bild(ctx, spec.uri.toString())?.let { (url, kopf) -> return spec.withUri(url.toUri()).withAdditionalHeaders(kopf) }
        if (spec.uri.scheme != null) return spec
        val base = ServerStore.baseUrl(ctx)?.trimEnd('/')
        val token = TokenStore.get(ctx)
        if (base == null || token == null) throw IOException("not paired")
        return spec.withUri((base + spec.uri).toUri()).withAdditionalHeaders(mapOf(Napi.AUTH_HEADER to Napi.bearer(token)))
    }

    /** For the player: from the phone, else the net. */
    fun zumHoeren(): CacheDataSource.Factory = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(netz).setCacheWriteDataSinkFactory(null)

    /** The first [hoechstens] bytes at [uri] (as [Teil.uri]), of what is kept under [key] from the phone. Blocking. */
    @Throws(IOException::class)
    fun bytes(uri: String, hoechstens: Long, key: String? = null): ByteArray {
        val quelle = if (key == null) netz.createDataSource() else zumHoeren().createDataSource()
        val ein = DataSourceInputStream(quelle, DataSpec.Builder().setUri(uri.toUri()).setKey(key).build())
        return ein.use { ByteArrayOutputStream().also { aus -> kopieren(it, aus, hoechstens) }.toByteArray() }
    }

    private fun kopieren(ein: InputStream, aus: ByteArrayOutputStream, hoechstens: Long) {
        val b = ByteArray(BLOCK)
        while (aus.size() < hoechstens) {
            val n = ein.read(b, 0, minOf(b.size.toLong(), hoechstens - aus.size()).toInt())
            if (n < 0) return
            aus.write(b, 0, n)
        }
    }

    /**
     * Loads what of [s]'s [t] is not here yet; [weiter] is asked with how much of [s] is here in percent (null: its size
     * is not known), false ends it. Blocking. In fragments: one that breaks off, also with the app, keeps what came.
     */
    @Throws(IOException::class)
    fun laden(s: Stueck, t: Teil, weiter: (Int?) -> Boolean) {
        val andere = s.teile.filter { it.key != t.key }
        val schon = andere.sumOf { cache.getCachedBytes(it.key, 0, C.LENGTH_UNSET.toLong()) }
        val dazu = andere.map(::laenge)
        val quelle = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(netz).createDataSource()
        lateinit var schreiber: CacheWriter
        schreiber = CacheWriter(quelle, DataSpec.Builder().setUri(t.uri.toUri()).setKey(t.key).setFlags(DataSpec.FLAG_ALLOW_CACHE_FRAGMENTATION).build(), null) { laenge, da, _ ->
            val alle = dazu + if (laenge > 0) laenge else laenge(t)
            if (!weiter(if (alle.any { it <= 0 }) null else ((schon + da) * 100 / alle.sum()).toInt().coerceIn(0, 99))) schreiber.cancel()
        }
        schreiber.cache()
    }

    /** All of [t] is on the phone. */
    fun ganz(t: Teil): Boolean = ganz(t.key)

    private fun ganz(key: String): Boolean {
        val laenge = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        return laenge > 0 && cache.isCached(key, 0, laenge)
    }

    /** The songs that are here whole, by their ids, and how many bytes each takes. */
    fun lieder(): Map<String, Long> = cache.keys.filter { Lieder.istTon(it) && ganz(it) }.groupBy(Lieder::id).mapValues { (_, k) -> k.sumOf { cache.getCachedBytes(it, 0, C.LENGTH_UNSET.toLong()) } }

    /** Takes away the sound of every song [bleibt] does not name, and the small one where the whole one is. */
    fun liederWeg(bleibt: Set<String>) = cache.keys.filter { Lieder.istTon(it) && (Lieder.id(it) !in bleibt || Lieder.ganzes(it).let { g -> g != it && ganz(g) }) }.forEach(cache::removeResource)

    /** All of [s] is on the phone. */
    fun ganz(s: Stueck): Boolean = s.teile.isNotEmpty() && s.teile.all(::ganz)

    /** How long [t] is in bytes, as its server said, else as listed; 0 or less: nobody says. */
    private fun laenge(t: Teil): Long = ContentMetadata.getContentLength(cache.getContentMetadata(t.key)).takeIf { it > 0 } ?: t.groesse

    /** Takes away the sound of everything [bleibt] does not name; songs ([musik]: they stay) have their own housekeeping. */
    fun aufraeumen(bleibt: Set<String>, musik: Boolean = true) = cache.keys.filter { it !in bleibt && !(musik && Lieder.istTon(it)) }.forEach(cache::removeResource)

    companion object {
        private const val BLOCK = 64 shl 10
        private const val WARTEN = 20_000

        @SuppressLint("StaticFieldLeak") // the application's context, which lives as long as the process
        private var einer: Speicher? = null

        fun von(ctx: Context): Speicher = synchronized(this) { einer?.takeIf { it.ctx == ctx.applicationContext } ?: Speicher(ctx.applicationContext).also { einer = it } }
    }
}
