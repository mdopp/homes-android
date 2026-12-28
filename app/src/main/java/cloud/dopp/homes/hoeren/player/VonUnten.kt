package cloud.dopp.homes.hoeren.player

import android.os.Build
import android.os.Bundle
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import cloud.dopp.homes.R

/** The player, for this phone or a room: always dark, up from the small bar at the bottom and down to it again (owner 2026-12-28). Back leads to what lies below; where nothing does, to [darunter]. */
abstract class VonUnten : AppCompatActivity() {
    protected abstract fun darunter(): android.content.Intent

    override fun onCreate(savedInstanceState: Bundle?) {
        delegate.localNightMode = AppCompatDelegate.MODE_NIGHT_YES // in the colour of the picture
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, R.anim.von_unten, R.anim.bleibt)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, R.anim.bleibt, R.anim.nach_unten)
        } else if (savedInstanceState == null) {
            fahren(R.anim.von_unten, R.anim.bleibt)
        }
        onBackPressedDispatcher.addCallback(this) {
            if (isTaskRoot) startActivity(darunter())
            finish()
        }
    }

    override fun finish() {
        super.finish()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) fahren(R.anim.bleibt, R.anim.nach_unten)
    }

    @Suppress("DEPRECATION") // the only way before Android 14
    private fun fahren(herein: Int, hinaus: Int) = overridePendingTransition(herein, hinaus)
}
