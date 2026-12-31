package ing.ovenl.toast.themes

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import ing.ovenl.toast.data.StorageCodec
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.model.ThemeSnapshot
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Native host frames verify the stored seed reaches the shared preview/display renderer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EvergreenSelectionHostTest {
    private fun render(theme:ThemeSnapshot,time:Long=0):Bitmap {
        val bitmap=Bitmap.createBitmap(320,180,Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(Density(1f),LayoutDirection.Ltr,Canvas(bitmap.asImageBitmap()),Size(320f,180f)) {
            ThemeRenderer.draw(this,theme,Rect(0f,0f,320f,180f),time)
        }
        return bitmap
    }
    private fun pixels(theme:ThemeSnapshot,time:Long=0):IntArray {
        val bitmap=render(theme,time)
        return try { IntArray(320*180).also { bitmap.getPixels(it,0,320,0,0,320,180) } }
        finally { bitmap.recycle() }
    }
    @Test fun every_scattered_object_preset_visibly_changes_only_on_explicit_catalog_selection() = runTest {
        val vm = ThemeEditorViewModel(ThemeEditorViewModelTest.Personal(), backgroundScope)
        val ids = setOf("pumpkin-night", "friendly-ghosts", "evergreen", "snowfall", "warm-lights",
            "confetti", "firework-glow", "festival-lights", "floating-bubbles", "starfield")
        for (preset in ThemeCatalog.presets.filter { it.id in ids }) {
            vm.begin(preset.snapshot)
            var previous = pixels(preset.snapshot)
            repeat(3) {
                vm.select(preset.snapshot)
                val selected = vm.apply()
                val frame = pixels(selected)
                if (preset.id == "pumpkin-night") {
                    val output = File("build/reports/native-host/landscape-thumbnails/pumpkin-night").apply { mkdirs() }
                    val bitmap = render(selected)
                    try { output.resolve("selection-${it + 1}.png").outputStream().use { stream -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream) } }
                    finally { bitmap.recycle() }
                    output.resolve("selection-${it + 1}.json").writeText(StorageCodec.encode(SignSnapshot("00427", selected)))
                }
                assertFalse("${preset.id} selection must visibly refresh object placement", previous.contentEquals(frame))
                assertArrayEquals("${preset.id} repeated render", frame, pixels(selected))
                val restored = StorageCodec.decodeSign(StorageCodec.encode(SignSnapshot("00427", selected)))
                vm.begin(restored.theme)
                assertArrayEquals("${preset.id} restored appearance", frame, pixels(vm.apply()))
                vm.select(selected, "personal-${preset.id}")
                assertArrayEquals("${preset.id} saved personal appearance", frame, pixels(vm.apply()))
                previous = frame
            }
        }
    }
    @Test fun every_selection_moves_the_trees_but_time_apply_and_history_restore_do_not() = runTest {
        val vm=ThemeEditorViewModel(ThemeEditorViewModelTest.Personal(),backgroundScope)
        val catalog=ThemeCatalog.presets.first { it.id=="evergreen" }.snapshot
        val output=File("build/reports/native-host/landscape-thumbnails/evergreen").apply { mkdirs() }
        var previous=pixels(catalog)
        repeat(3) { selection ->
            vm.select(catalog)
            val snapshot=vm.state.value.working
            val selected=pixels(snapshot)
            assertFalse("Explicit Evergreen selection must visibly move its trees",previous.contentEquals(selected))
            assertArrayEquals(selected,pixels(snapshot,12_000_000_000))
            assertArrayEquals(selected,pixels(vm.apply()))
            val sign=SignSnapshot("00427",snapshot)
            val encoded=StorageCodec.encode(sign)
            val restored=StorageCodec.decodeSign(encoded)
            vm.begin(restored.theme)
            assertArrayEquals(selected,pixels(vm.state.value.working))
            output.resolve("selection-${selection+1}.json").writeText(encoded)
            val bitmap=render(snapshot)
            try { output.resolve("selection-${selection+1}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) } }
            finally { bitmap.recycle() }
            previous=selected
        }
    }
}
