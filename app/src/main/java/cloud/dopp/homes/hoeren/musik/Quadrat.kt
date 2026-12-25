package cloud.dopp.homes.hoeren.musik

import android.content.Context
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatImageView

/** A picture as high as it is wide. */
class Quadrat(ctx: Context, a: AttributeSet?) : AppCompatImageView(ctx, a) {
    override fun onMeasure(breit: Int, hoch: Int) = super.onMeasure(breit, breit)
}
