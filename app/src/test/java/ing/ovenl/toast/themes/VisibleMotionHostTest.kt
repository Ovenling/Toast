package ing.ovenl.toast.themes

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import ing.ovenl.toast.model.*
import ing.ovenl.toast.themes.renderers.SeededGeometry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.*

/** Rate assertions on production-rendered pixels, not merely unequal snapshots twelve seconds apart. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VisibleMotionHostTest {
    private val particleRates = mapOf("snowfall" to .03, "confetti" to .04,
        "warm-lights" to .01, "festival-lights" to .012,
        "floating-bubbles" to .018, "starfield" to .01)
    private val periods = mapOf("haunted-mist" to 45.0, "aurora-drift" to 30.0, "gradient-flow" to 24.0)
    private fun preset(id: String) = ThemeCatalog.presets.first { it.id == id }.snapshot
    private fun render(theme: ThemeSnapshot, seconds: Double, w: Int = 480, h: Int = 300): IntArray {
        val bitmap = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        return try {
            CanvasDrawScope().draw(Density(1f),LayoutDirection.Ltr,Canvas(bitmap.asImageBitmap()),Size(w.toFloat(),h.toFloat())) {
                ThemeRenderer.draw(this,theme,Rect(0f,0f,w.toFloat(),h.toFloat()),(seconds*1_000_000_000).toLong())
            }
            IntArray(w*h).also { bitmap.getPixels(it,0,w,0,0,w,h) }
        } finally { bitmap.recycle() }
    }
    private fun isolatedParticle(id: String): ThemeSnapshot {
        val theme=preset(id)
        val layer=theme.layers[1] as LayerSpec.Motifs
        val p=SeededGeometry.point(theme.seed+101,0)
        // One centered particle removes wrapping and differing particle velocities from the measurement.
        return theme.copy(layers=listOf(theme.layers.first(),layer.copy(count=1,size=.06f,x=1f-p.x,y=1f-p.y)),
            motion=theme.motion.copy(density=1f))
    }
    private fun centroid(pixels: IntArray, background: Int, w: Int): Offset {
        var total=0.0; var x=0.0; var y=0.0
        for(i in pixels.indices) {
            val weight=listOf(0,8,16).sumOf { shift -> abs(((pixels[i] ushr shift) and 255)-((background ushr shift) and 255)) }.toDouble()
            total+=weight; x+=(i%w)*weight; y+=(i/w)*weight
        }
        assertTrue("Particle must produce measurable pixels",total>0)
        return Offset((x/total).toFloat(),(y/total).toFloat())
    }
    private fun movement(theme: ThemeSnapshot, seconds: Double, w: Int, h: Int): Offset {
        val bg=(theme.layers.first() as LayerSpec.Solid).color.toInt()
        val end=render(theme,seconds,w,h); val start=render(theme,0.0,w,h)
        return centroid(end,bg,w)-centroid(start,bg,w)
    }
    private fun assertParticleRate(id: String) {
        val rate=particleRates.getValue(id)
        for((w,h) in listOf(240 to 150,960 to 600)) {
            val theme=isolatedParticle(id)
            val actual=movement(theme,1.0,w,h)
            val angle=Math.toRadians(theme.motion.directionDegrees.toDouble())
            assertEquals("$id horizontal motion at $w",rate*cos(angle)*w,actual.x.toDouble(),.25)
            assertEquals("$id vertical motion at $h",rate*sin(angle)*h,actual.y.toDouble(),.25)
            println("MOTION_RATE id=$id viewport=${w}x$h seconds=1 measuredDx=${actual.x} measuredDy=${actual.y} targetNormalizedPerSecond=$rate")
        }
    }
    @Test fun snowfall_moves_three_percent_of_height_each_second() = assertParticleRate("snowfall")
    @Test fun confetti_moves_four_percent_of_height_each_second() = assertParticleRate("confetti")
    @Test fun warm_lights_drift_one_percent_of_width_each_second() = assertParticleRate("warm-lights")
    @Test fun festival_lights_drift_one_point_two_percent_of_width_each_second() = assertParticleRate("festival-lights")
    @Test fun bubbles_rise_one_point_eight_percent_of_height_each_second() = assertParticleRate("floating-bubbles")
    @Test fun starfield_drifts_one_percent_of_normalized_viewport_each_second() = assertParticleRate("starfield")
    @Test fun translated_particle_primitives_stay_local_to_the_particle_center() {
        val w=240; val h=150
        // The largest light halo is 2.5 radii; random particle radius is at most 1.3x.
        val limit=h*.06*.5*1.3*2.5+1
        for(id in particleRates.keys) {
            val theme=isolatedParticle(id)
            val pixels=render(theme,0.0,w,h)
            val bg=(theme.layers.first() as LayerSpec.Solid).color.toInt()
            for(i in pixels.indices) if(pixels[i]!=bg) {
                assertTrue("$id has a primitive outside its local particle coordinates at ${i%w},${i/w}",
                    abs(i%w-w/2.0)<=limit && abs(i/w-h/2.0)<=limit)
            }
        }
    }
    private fun meanDifference(a: IntArray,b: IntArray): Double {
        var sum=0L
        for(i in a.indices) for(shift in listOf(0,8,16)) sum+=abs(((a[i] ushr shift) and 255)-((b[i] ushr shift) and 255))
        return sum.toDouble()/(a.size*3)
    }
    private fun assertAmbientPeriod(id: String) {
        val period=periods.getValue(id)
        run {
            val theme=preset(id)
            val start=render(theme,0.0)
            assertTrue("$id must visibly change before its quarter cycle",meanDifference(start,render(theme,period/4))>.25)
            assertTrue("$id must complete its $period second cycle",meanDifference(start,render(theme,period))<.02)
        }
    }
    @Test fun haunted_mist_completes_a_45_second_cycle() = assertAmbientPeriod("haunted-mist")
    @Test fun aurora_completes_a_30_second_cycle() = assertAmbientPeriod("aurora-drift")
    @Test fun gradient_completes_a_24_second_cycle() = assertAmbientPeriod("gradient-flow")
    @Test fun custom_speed_is_proportional_and_disabled_or_zero_intensity_is_stationary() {
        for(id in particleRates.keys) {
            val theme=isolatedParticle(id)
            val once=movement(theme,1.0,480,300)
            val twice=movement(theme.copy(motion=theme.motion.copy(speed=theme.motion.speed*2)),1.0,480,300)
            assertEquals(id,once.x*2.0,twice.x.toDouble(),.3)
            assertEquals(id,once.y*2.0,twice.y.toDouble(),.3)
            val half=movement(theme.copy(motion=theme.motion.copy(intensity=theme.motion.intensity/2)),1.0,480,300)
            assertEquals(id,once.x/2.0,half.x.toDouble(),.3)
            assertEquals(id,once.y/2.0,half.y.toDouble(),.3)
        }
        for(id in particleRates.keys+periods.keys) {
            val theme=preset(id)
            for(motion in listOf(theme.motion.copy(enabled=false),theme.motion.copy(intensity=0f))) {
                val frozen=theme.copy(motion=motion)
                assertArrayEquals("$id frozen",render(frozen,0.0),render(frozen,5.0))
            }
        }
    }
    @Test fun customized_preset_ids_do_not_change_layer_motion_and_ambient_speed_is_proportional() {
        for(id in particleRates.keys+periods.keys) {
            val theme=preset(id)
            val expected=render(theme,3.0)
            assertArrayEquals("$id layer family survives custom identity",expected,render(theme.copy(presetId="custom"),3.0))
            val faster=theme.copy(motion=theme.motion.copy(speed=theme.motion.speed*2))
            assertTrue("$id twice speed takes half the time",meanDifference(expected,render(faster,1.5))<.02)
        }
    }
}
