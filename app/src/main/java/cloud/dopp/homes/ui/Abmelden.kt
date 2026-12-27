package cloud.dopp.homes.ui

import android.content.Context
import cloud.dopp.homes.data.Assistent
import cloud.dopp.homes.data.Pairing
import cloud.dopp.homes.data.ServerStore
import cloud.dopp.homes.data.TokenStore
import cloud.dopp.homes.data.Vorrat
import cloud.dopp.homes.einkauf.EinkaufStore
import cloud.dopp.homes.einrichtung.EinrichtungStore
import cloud.dopp.homes.hoeren.player.Laden
import cloud.dopp.homes.kann.Anbieter
import cloud.dopp.homes.kann.Anfordern
import cloud.dopp.homes.kann.KannStore
import cloud.dopp.homes.kann.StartReihe
import cloud.dopp.homes.kann.Teilen
import cloud.dopp.homes.konto.HomesKonto
import cloud.dopp.homes.laufwerk.Laufwerk
import cloud.dopp.homes.notizen.Entwurf
import cloud.dopp.homes.realtime.Live
import cloud.dopp.homes.verbindung.BoxWeg
import cloud.dopp.homes.unterwegs.Finger
import cloud.dopp.homes.widget.AppShortcuts
import cloud.dopp.homes.zeile.LageLeser

/** The phone leaves its Homes, unpaired or as a guest: nothing of it stays here. */
object Abmelden {
    fun alles(ctx: Context) {
        val app = ctx.applicationContext
        StartDevices.clear(app)
        TokenStore.clear(app)
        ServerStore.clear(app)
        Finger.tresor.weg() // Homes forgets the public halves with the phone
        Assistent.clear(app)
        Pairing.cancel(app)
        Laufwerk.vergessen(app) // its account on the network drive; Homes ends it on the box
        Laden.vergessen(app) // what this person heard, and the sound kept here
        HomesKonto.entfernen(app) // the household's contacts and calendars leave with the pairing (#206)
        KannStore.clear(app) // the next Homes says afresh what it can do
        LageLeser.vergessen(app) // the live line and the badge forget the box
        BoxWeg.vergessen(app)
        StartReihe.clear(app)
        EinkaufStore.clear(app) // the lists, and what still waited
        Vorrat.leeren(app) // the screens' last answers
        Entwurf.leeren(app)
        EinrichtungStore.clear(app) // and its modules and tasks
        Teilen.schalten(app, null) // every share target and widget provider as before
        Anbieter.schalten(app, null)
        Anfordern.clear()
        AppShortcuts.refreshAsync(app) // takes the share target away (#188)
        Live.ensure(app)
    }
}
