package mx.sisetracker.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import kotlin.math.hypot
import mx.sisetracker.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LauncherIconTest {
    private val context = RuntimeEnvironment.getApplication()

    /** One pixel per unit of the 108-unit canvas. */
    private fun draw(drawable: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(108, 108, Bitmap.Config.ARGB_8888)
        checkNotNull(context.getDrawable(drawable)).apply { setBounds(0, 0, 108, 108) }.draw(Canvas(bitmap))
        return bitmap
    }

    @Test
    fun `no launcher shape cuts the logo`() {
        for (layer in listOf(R.drawable.ic_launcher_foreground, R.drawable.ic_launcher_monochrome)) {
            val bitmap = draw(layer)
            val drawn = (0 until 108 * 108).filter { Color.alpha(bitmap.getPixel(it % 108, it / 108)) > 128 }
            assertTrue(drawn.isNotEmpty())
            // Android guarantees a centered circle 66 units wide.
            assertTrue(drawn.all { hypot(it % 108 + 0.5 - 54, it / 108 + 0.5 - 54) <= 33.0 })
        }
    }

    @Test
    fun `the background fills the icon and the app has its name`() {
        val background = draw(R.drawable.ic_launcher_background)
        assertTrue(listOf(0, 107).all { x -> listOf(0, 107).all { y -> Color.alpha(background.getPixel(x, y)) == 255 } })
        assertTrue(context.getDrawable(R.mipmap.ic_launcher) is AdaptiveIconDrawable)
        assertEquals("Acuerdario", context.getString(R.string.app_name))
    }
}
