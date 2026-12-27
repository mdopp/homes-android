package cloud.dopp.homes

/**
 * The names the app and Homes share (laib ADR 0022 §1; Homes' `internal/app`).
 * One set and no other: the old app's names are not accepted anywhere (§4).
 *
 * The **server is not here** — it is per install and lives in
 * [cloud.dopp.homes.data.ServerStore]: the person enters Homes' address.
 */
object HomesConfig {
    /** The deep-link scheme, named after the domain: a bare `homes://` could be taken by any app. */
    const val SCHEME = "cloud.dopp.homes"

    /** Every device token Homes mints starts with this; the app checks it before storing one. */
    const val TOKEN_PREFIX = "homes_device_"

    /**
     * Homes' pairing page (behind Authelia), opened with the fingerprint of the app's fresh secret
     * ([PAIR_PRUEFSUMME_PARAM]); on the person's yes it redirects to `cloud.dopp.homes://pair#code=…`.
     */
    const val PAIR_PATH = "/pair-device"
    const val PAIR_PRUEFSUMME_PARAM = "pruefsumme"

    /** `cloud.dopp.homes://pair#code=…` — a one-time code: another app that caught the link could not use it (homes ADR 0011). */
    const val PAIR_HOST = "pair"
    const val PAIR_CODE_PARAM = "code"

    /**
     * What the QR on Homes' device page encodes (scanned in-app, never an intent
     * filter): `cloud.dopp.homes://setup?server=<url>&code=<one-time code>`.
     */
    const val SETUP_HOST = "setup"
    const val SETUP_SERVER_PARAM = "server"

    /** Whom an invitation's code is for (homes ADR 0011 §6): the greeting, nothing more. */
    const val SETUP_NAME_PARAM = "name"
}
