package cloud.dopp.homes.laufwerk

import com.hierynomus.mserref.NtStatus
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.commons.socket.ProxySocketFactory
import com.hierynomus.security.AEADBlockCipher
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.security.jce.JceSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.common.SMBRuntimeException
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.File
import java.io.Closeable
import java.io.IOException
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/** Why the network drive did not do it; what is said about each is in the strings. */
class LaufwerkFehler(val art: Art, ursache: Throwable? = null) : IOException(art.name, ursache) {
    enum class Art { NICHT_DA, ABGELEHNT, FEHLT, VERBOTEN, VOLL, KAPUTT }
}

/** This phone's own account on the box's network drive, as Homes hands it out (homes `internal/napi/laufwerk.go`). */
data class Zugang(val server: String, val benutzer: String, val passwort: String)

/**
 * The connection to the box's network drive: SMB 3.1.1, encrypted, straight to the box, kept while it is used.
 * Whatever answers at the box's address in another network gets nothing: a session that is a guest's, or not
 * encrypted with a key made from this phone's password, is refused before anything is asked of it.
 */
class Verbindung(private val zugang: Zugang, private val port: Int = SMBClient.DEFAULT_PORT) : Closeable {

    /** BouncyCastle for what Android lacks (MD4, AES-CMAC), Android's own AES for the bytes: several times faster. */
    private object Krypto : BCSecurityProvider() {
        private val android = JceSecurityProvider()
        override fun getAEADBlockCipher(name: String): AEADBlockCipher = android.getAEADBlockCipher(name)
    }

    private val client = SMBClient(
        SmbConfig.builder()
            .withDialects(SMB2Dialect.SMB_3_1_1)
            .withEncryptData(true)
            .withSigningEnabled(true)
            // smbj 0.15.0 keeps a folder's listing by its path without its share: with two shares open, the second
            // one's „Bilder“ would show the first one's, and every share's top the same (field bug 2026-12-22)
            .withDirectoryLeasingEnabled(false)
            .withSecurityProvider(Krypto)
            .withSocketFactory(ProxySocketFactory(VERBINDEN_MS))
            .withBufferSize(PUFFER)
            .withTimeout(ANTWORT_S, TimeUnit.SECONDS)
            .build(),
    )
    private var sitzung: Session? = null
    private val shares = HashMap<String, DiskShare>()

    /** [tun] on [name]'s share; once more on a new connection when the old one had died. */
    fun <T> mit(name: String, tun: (DiskShare) -> T): T {
        val alt = synchronized(this) { shares[name]?.takeIf { it.isConnected } }
        return try {
            uebersetzt { tun(alt ?: share(name)) }
        } catch (e: LaufwerkFehler) {
            if (alt == null || e.art != LaufwerkFehler.Art.NICHT_DA) throw e
            trennen()
            uebersetzt { tun(share(name)) }
        }
    }

    /** The folder [weg] of [name]'s share, without the two dots. */
    fun liste(name: String, weg: String): List<FileIdBothDirectoryInformation> =
        mit(name) { s -> s.list(weg).filter { it.fileName != "." && it.fileName != ".." } }

    /** Whether the person has the share [name]. */
    fun hat(name: String): Boolean = try {
        mit(name) { true }
    } catch (e: LaufwerkFehler) {
        if (e.art != LaufwerkFehler.Art.FEHLT) throw e
        false
    }

    @Synchronized
    private fun share(name: String): DiskShare =
        shares[name]?.takeIf { it.isConnected } ?: (sitzung().connectShare(name) as DiskShare).also { shares[name] = it }

    private fun sitzung(): Session {
        sitzung?.takeIf { it.connection.isConnected }?.let { return it }
        shares.clear()
        val s = client.connect(zugang.server, port).authenticate(AuthenticationContext(zugang.benutzer, zugang.passwort.toCharArray(), ""))
        if (!sicher(s.sessionContext.isGuest, s.sessionContext.isAnonymous, s.sessionContext.isEncryptData)) {
            s.connection.close(true)
            throw LaufwerkFehler(LaufwerkFehler.Art.NICHT_DA)
        }
        return s.also { sitzung = it }
    }

    @Synchronized
    private fun trennen() {
        shares.clear()
        runCatching { sitzung?.connection?.close(true) }
        sitzung = null
    }

    override fun close() {
        trennen()
        client.close()
    }

    companion object {
        /** At home the box answers at once; away from home this is how long a person waits for the sentence. */
        const val VERBINDEN_MS = 4_000
        private const val ANTWORT_S = 30L
        private const val PUFFER = 1 shl 20

        fun sicher(gast: Boolean, anonym: Boolean, verschluesselt: Boolean) = !gast && !anonym && verschluesselt

        fun zumLesen(s: DiskShare, weg: String): File =
            s.openFile(weg, EnumSet.of(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)

        fun zumSchreiben(s: DiskShare, weg: String, wie: SMB2CreateDisposition): File =
            s.openFile(weg, EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE), null, SMB2ShareAccess.ALL, wie, null)

        /** [tun], its failure as a [LaufwerkFehler]. */
        fun <T> uebersetzt(tun: () -> T): T = try {
            tun()
        } catch (e: LaufwerkFehler) {
            throw e
        } catch (e: SMBApiException) {
            throw LaufwerkFehler(art(e.status), e)
        } catch (e: SMBRuntimeException) {
            throw LaufwerkFehler(LaufwerkFehler.Art.NICHT_DA, e)
        } catch (e: IOException) {
            throw LaufwerkFehler(LaufwerkFehler.Art.NICHT_DA, e)
        }

        fun art(s: NtStatus): LaufwerkFehler.Art = when (s) {
            NtStatus.STATUS_LOGON_FAILURE, NtStatus.STATUS_ACCOUNT_DISABLED -> LaufwerkFehler.Art.ABGELEHNT
            NtStatus.STATUS_BAD_NETWORK_NAME, NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND,
            NtStatus.STATUS_NO_SUCH_FILE,
            -> LaufwerkFehler.Art.FEHLT
            NtStatus.STATUS_ACCESS_DENIED, NtStatus.STATUS_SHARING_VIOLATION, NtStatus.STATUS_DIRECTORY_NOT_EMPTY -> LaufwerkFehler.Art.VERBOTEN
            NtStatus.STATUS_DISK_FULL -> LaufwerkFehler.Art.VOLL
            NtStatus.STATUS_NETWORK_NAME_DELETED, NtStatus.STATUS_USER_SESSION_DELETED -> LaufwerkFehler.Art.NICHT_DA
            else -> LaufwerkFehler.Art.KAPUTT
        }
    }
}
