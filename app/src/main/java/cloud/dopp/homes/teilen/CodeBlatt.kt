package cloud.dopp.homes.teilen

import android.app.Activity
import android.view.WindowManager
import android.widget.ImageView
import cloud.dopp.homes.R
import cloud.dopp.homes.ui.UntenBlatt

/** [link] as a code to be scanned from this phone: black on white in every light and as bright as the phone gets. What stands below it is the caller's. */
fun codeBlatt(a: Activity, link: String): UntenBlatt = UntenBlatt(a).apply {
    setContentView(R.layout.gast_qr)
    findViewById<ImageView>(R.id.gast_qr)?.run { setImageBitmap(Visitenkarte.qrBild(link, layoutParams.width)) }
    window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL } }
}
