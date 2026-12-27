package cloud.dopp.homes

import android.app.Application
import cloud.dopp.homes.data.HomesHttp
import cloud.dopp.homes.teilen.Vorne
import cloud.dopp.homes.ui.Gast
import cloud.dopp.homes.unterwegs.Finger

/** The process: it tells [Vorne] which of the app's screens is in front, [Finger] too, and [Gast] when a guest is shown out. */
class HomesApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Vorne.beobachten(this)
        Finger.beobachten(this)
        HomesHttp.finger = Finger::unterschrieben
        HomesHttp.raus = { Gast.raus(this, it) }
    }
}
