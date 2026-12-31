package ing.ovenl.toast

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Native Android resource/drawable evidence, not launcher/device screenshots. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LauncherIconHostTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private fun load(name: String): AdaptiveIconDrawable {
        val id = context.resources.getIdentifier(name, "mipmap", context.packageName)
        assertTrue("Launcher resource $name must exist", id != 0)
        return context.getDrawable(id) as AdaptiveIconDrawable
    }
    private fun render(name: String, size: Int): Bitmap = Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888).also {
        load(name).apply { setBounds(0,0,size,size); draw(Canvas(it)) }
    }
    private fun assertToast(bitmap: Bitmap) {
        val size=bitmap.width
        fun at(x:Int,y:Int)=bitmap.getPixel(x*size/512,y*size/512)
        assertEquals("Original dark background",Color.rgb(23,33,45),at(40,256))
        val crust=at(91,256)
        for ((expected,actual) in listOf(229 to Color.red(crust),199 to Color.green(crust),143 to Color.blue(crust))) {
            assertTrue("Resampled crust channel $actual should remain near $expected",kotlin.math.abs(expected-actual)<=12)
        }
        assertEquals("Original bread",Color.rgb(255,241,207),at(256,350))
        assertEquals("Original butter",Color.rgb(255,195,75),at(290,210))
    }
    @Test fun launcher_draws_supplied_art_at_common_icon_sizes() {
        for(size in listOf(48,72,144,192)) render("ic_launcher",size).let {
            try {
                File("build/reports/native-host/launcher-icon/api36-$size.png").apply {parentFile!!.mkdirs()}.outputStream().use { stream -> it.compress(Bitmap.CompressFormat.PNG,100,stream) }; assertToast(it)
            } finally {it.recycle()}
        }
    }
    @Config(sdk=[30])
    @Test fun minimum_android_version_loads_and_draws_new_adaptive_icon() {
        render("ic_launcher",144).let {try {assertToast(it)} finally {it.recycle()}}
    }
    @Test fun round_launcher_uses_the_same_art() {
        render("ic_launcher_round",144).let {try {assertToast(it)} finally {it.recycle()}}
    }
    @Test fun editor_header_alias_resolves_to_a_bitmap_with_the_supplied_mark() {
        val drawable=context.getDrawable(R.drawable.ic_launcher_foreground)
        assertTrue("Compose painterResource needs a bitmap-compatible header resource",drawable is android.graphics.drawable.BitmapDrawable)
        val bitmap=(drawable as android.graphics.drawable.BitmapDrawable).bitmap
        val butter=bitmap.getPixel((bitmap.width*(18.0+290.0/512*72)/108).toInt(),(bitmap.height*(18.0+210.0/512*72)/108).toInt())
        assertEquals(Color.rgb(255,195,75),butter)
    }
    @Test fun themed_drawable_contains_outline_and_butter_without_a_solid_tile() {
        val icon=load("ic_launcher")
        val mono=icon.monochrome
        assertNotNull("Android 13+ themed resource must be present",mono)
        val bitmap=Bitmap.createBitmap(432,432,Bitmap.Config.ARGB_8888)
        try {
            mono!!.setBounds(0,0,432,432);mono.draw(Canvas(bitmap))
            fun alpha(x:Int,y:Int)=Color.alpha(bitmap.getPixel(72+x*288/512,72+y*288/512))
            assertTrue("Crust remains opaque after density filtering",alpha(256,91)>=240);assertEquals(255,alpha(285,210))
            assertEquals(0,alpha(256,350));assertEquals(0,alpha(40,256))
        } finally {bitmap.recycle()}
    }
}
