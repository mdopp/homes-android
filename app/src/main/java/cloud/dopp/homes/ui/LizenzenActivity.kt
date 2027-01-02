package cloud.dopp.homes.ui

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import cloud.dopp.homes.R

/** What the app is made of, in its authors' own words (#495); the build writes the list (app/lizenzen.gradle). */
class LizenzenActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lizenzen)
        padForSystemBars(findViewById(R.id.lizenzen_root))
        findViewById<TextView>(R.id.lizenzen_text).text = assets.open("lizenzen.txt").bufferedReader().use { it.readText() }
    }
}
