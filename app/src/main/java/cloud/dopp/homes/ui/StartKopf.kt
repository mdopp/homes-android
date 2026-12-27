package cloud.dopp.homes.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import cloud.dopp.homes.R
import com.google.android.material.appbar.AppBarLayout
import kotlin.math.roundToInt

/**
 * The start page's head (owner 2026-12-27: „die Hauptseite sollte genau so zusammen fahren wie alle anderen auch. Also Icon,
 * Homes, mic und Zahnrad in eine Zeile nach oben“): large the sign, the name, the green line, the claim and what the mic
 * says, one below the other; reading on, sign and name go beside each other at the left. The buttons stay where they are.
 */
class StartKopf(ctx: Context, attrs: AttributeSet?) : Rutschkopf(ctx, attrs) {
    private lateinit var logo: View
    private lateinit var name: TextView
    private lateinit var strich: View
    private lateinit var claim: View
    private lateinit var sagt: View
    private lateinit var knoepfe: View
    private var sagte = false

    override fun onFinishInflate() {
        super.onFinishInflate()
        logo = findViewById(R.id.assistent_icon)
        name = findViewById(R.id.assistent_name)
        strich = findViewById(R.id.assistent_strich)
        claim = findViewById(R.id.home_claim)
        sagt = findViewById(R.id.sprechen_zeile)
        knoepfe = findViewById(R.id.home_knoepfe)
    }

    override fun onMeasure(breite: Int, hoehe: Int) {
        val b = MeasureSpec.getSize(breite)
        val frei = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        listOf(name, claim, sagt, knoepfe).forEach { it.measure(MeasureSpec.makeMeasureSpec(b, MeasureSpec.AT_MOST), frei) }
        setMeasuredDimension(b, unten() + (if (sagt.isVisible) dp(LUFT) + sagt.measuredHeight else 0) + dp(FUSS))
    }

    /** Where the claim ends. */
    private fun unten() = claimOben() + claim.measuredHeight

    private fun claimOben() = dp(OBEN + LOGO + LUFT) + name.measuredHeight + dp(STRICH_LUFT + STRICH + LUFT)

    override fun onLayout(neu: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(neu, l, t, r, b)
        if (sagt.isVisible && !sagte) (parent as? AppBarLayout)?.setExpanded(true) // the mic listens: its words are seen
        sagte = sagt.isVisible
    }

    override fun ordnen(p: Float) {
        fun von(a: Int, b: Int, q: Float = p) = (a + (b - a) * q).roundToInt()
        val zurSeite = weich(p / 0.75f)
        val s = von(dp(LOGO), dp(ZEICHEN))
        setze(logo, von((width - dp(LOGO)) / 2, 0, zurSeite), von(dp(OBEN), (dp(KLEIN) - dp(ZEICHEN)) / 2), s, s)
        val k = 1 + (SCHRUMPF - 1) * p
        name.pivotX = 0f
        name.pivotY = 0f
        name.scaleX = k
        name.scaleY = k
        val y = dp(OBEN + LOGO + LUFT)
        val klein = ((dp(KLEIN) + gross(name) * SCHRUMPF) / 2 - name.baseline * SCHRUMPF).roundToInt()
        setze(name, von((width - name.measuredWidth) / 2, dp(ZEICHEN + LUFT), zurSeite), von(y, klein), name.measuredWidth, name.measuredHeight)
        listOf(strich, claim, sagt).forEach { it.alpha = (1 - p * 4).coerceAtLeast(0f) }
        setze(strich, (width - dp(STRICH_BREIT)) / 2, y + name.measuredHeight + dp(STRICH_LUFT), dp(STRICH_BREIT), dp(STRICH))
        setze(claim, (width - claim.measuredWidth) / 2, claimOben(), claim.measuredWidth, claim.measuredHeight)
        setze(sagt, (width - sagt.measuredWidth) / 2, unten() + dp(LUFT), sagt.measuredWidth, sagt.measuredHeight)
        setze(knoepfe, width - knoepfe.measuredWidth, (dp(KLEIN) - knoepfe.measuredHeight) / 2, knoepfe.measuredWidth, knoepfe.measuredHeight)
    }

    private companion object {
        const val OBEN = 40
        const val LOGO = 72
        const val LUFT = 12
        const val STRICH_LUFT = 10
        const val STRICH = 3
        const val STRICH_BREIT = 52
        const val FUSS = 24
        const val SCHRUMPF = 0.6f
    }
}
