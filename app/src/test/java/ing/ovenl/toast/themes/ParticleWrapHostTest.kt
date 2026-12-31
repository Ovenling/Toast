package ing.ovenl.toast.themes

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import ing.ovenl.toast.model.*
import ing.ovenl.toast.themes.renderers.SeededGeometry
import ing.ovenl.toast.themes.renderers.MotifRenderer
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Native particle pixels at the old center-wrap boundary. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ParticleWrapHostTest {
    private val width=360
    private val height=240
    private val black=android.graphics.Color.BLACK
    private fun render(kind:String,size:Float,angle:Float,seconds:Double,count:Int=1,centered:Boolean=true,seed:Long=17L,offsetX:Float?=null,motion:MotionSpec?=null):IntArray {
        val p=SeededGeometry.point(seed+101,0)
        val theme=ThemeSnapshot(seed=seed,layers=listOf(LayerSpec.Solid(color=0xFF000000L,opacity=1f),
            LayerSpec.Motifs(kind,0xFFFFFFFF,size,count,offsetX ?: if(centered) 1f-p.x else .5f,if(centered) 1f-p.y else .5f,1f)),
            motion=motion ?: MotionSpec(true,1f,1f,1f,angle))
        val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
        return try {
            CanvasDrawScope().draw(Density(1f),LayoutDirection.Ltr,Canvas(bitmap.asImageBitmap()),Size(width.toFloat(),height.toFloat())) {
                ThemeRenderer.draw(this,theme,Rect(0f,0f,width.toFloat(),height.toFloat()),(seconds*1e9).toLong())
            }
            IntArray(width*height).also { bitmap.getPixels(it,0,width,0,0,width,height) }
        } finally { bitmap.recycle() }
    }
    private fun atEdge(pixels:IntArray,angle:Float,opposite:Boolean):Boolean = pixels.indices.any { i ->
        val x=i%width; val y=i/width
        val edge=when(angle) {
            0f -> if(opposite) x<width/4 else x>=width*3/4
            90f -> if(opposite) y<height/4 else y>=height*3/4
            180f -> if(opposite) x>=width*3/4 else x<width/4
            else -> if(opposite) y>=height*3/4 else y<height/4
        }
        edge && pixels[i]!=black
    }
    @Test fun falling_particles_keep_their_visible_tail_after_the_center_crosses_the_bottom() {
        for((kind,rate) in listOf("snow" to .15,"confetti" to .16,"lights" to .08,"bubble" to .12,"star" to .10)) {
            for(size in listOf(.08f,.4f)) {
                val after=render(kind,size,90f,.505/rate)
                assertTrue("$kind size=$size must finish leaving the bottom",atEdge(after,90f,false))
                assertFalse("$kind size=$size must not reappear at the top while still leaving",atEdge(after,90f,true))
            }
        }
    }
    @Test fun reverse_and_horizontal_motion_wrap_only_after_the_complete_motif_leaves() {
        for(angle in listOf(0f,180f,270f)) {
            val after=render("snow",.4f,angle,.505/.15)
            assertTrue("direction=$angle retains its departing tail",atEdge(after,angle,false))
            assertFalse("direction=$angle cannot appear on the opposite edge yet",atEdge(after,angle,true))
        }
    }
    @Test fun one_viewport_of_travel_does_not_reset_a_particle_inside_its_larger_wrap_period() {
        val before=render("snow",.4f,90f,.9999/.15)
        val after=render("snow",.4f,90f,1.0001/.15)
        val changed=before.indices.count { before[it]!=after[it] }
        assertTrue("Travel's own old modulo must not teleport a still-visible motif: $changed pixels changed",changed<300)
    }
    @Test fun maximum_size_rotated_confetti_crosses_both_old_and_fully_offscreen_boundaries_continuously() {
        val seed=17L+101
        val size=1f
        for(index in 0..11) {
            val p=SeededGeometry.point(seed,index)
            val r=height*size*.5f*(.7f+SeededGeometry.unit(seed,index,2)*.6f)
            val fullExtent=hypot(r,r*.35f)+1f
            val rate=.16*(1.0+index%7*.035)
            for(boundary in listOf(1.0,1.0+fullExtent/height)) {
                val seconds=(boundary-p.y)/rate
                val before=render("confetti",size,90f,seconds-.00005,count=12,centered=false)
                val after=render("confetti",size,90f,seconds+.00005,count=12,centered=false)
                val difference=before.indices.sumOf { abs((before[it] and 255)-(after[it] and 255)).toDouble()/255 }
                assertTrue("Confetti index=$index angle=${index*37} extent=$fullExtent boundary=$boundary teleported $difference full-pixel equivalents",difference<30)
            }
        }
    }
    @Test fun wrap_extent_includes_halos_rounded_strokes_and_rotation_at_every_allowed_scale() {
        for(r in listOf(.0001f,.1f,1f,48f,156f)) {
            val stroke=max(.7f,r*.07f)
            assertTrue(MotifRenderer.outerExtentPx("lights",r)>=r*2.5f+1f)
            assertTrue(MotifRenderer.outerExtentPx("lights",r)>=r*.9f+stroke/2f+1f)
            assertTrue(MotifRenderer.outerExtentPx("firework",r)>=r*.85f+stroke/2f+1f)
            assertTrue(MotifRenderer.outerExtentPx("evergreen",r)>=r*1.2f+stroke+1f)
            for(index in 0..63) {
                val angle=Math.toRadians(index*37.0)
                val x=(abs(cos(angle))*.35+abs(sin(angle)))*r
                val y=(abs(sin(angle))*.35+abs(cos(angle)))*r
                assertTrue("Rotated rectangle width index=$index radius=$r",MotifRenderer.outerExtentPx("confetti",r)>=x+1)
                assertTrue("Rotated rectangle height index=$index radius=$r",MotifRenderer.outerExtentPx("confetti",r)>=y+1)
            }
        }
    }

    @Test fun custom_offsets_keep_their_original_static_and_time_zero_positions() {
        val seed=(1L..1000L).first {
            val p=SeededGeometry.point(it+101,0)
            p.x in .1f.. .3f && p.y in .35f.. .65f
        }
        val p=SeededGeometry.point(seed+101,0)
        val expectedX=(p.x+.5f)*width-.5f
        for(motion in listOf(MotionSpec(false,1f,1f,1f,90f),MotionSpec(true,1f,1f,1f,90f),MotionSpec(true,1f,1f,0f,90f))) {
            val pixels=render("snow",.08f,90f,0.0,centered=false,seed=seed,offsetX=0f,motion=motion)
            var weight=0.0;var totalX=0.0
            for(i in pixels.indices) { val ink=(pixels[i] and 255).toDouble();weight+=ink;totalX+=(i%width)*ink }
            assertTrue("Static motif must still be painted",weight>0)
            assertEquals("Enlarging the wrap interval must preserve existing custom positions",expectedX.toDouble(),totalX/weight,.6)
        }
    }
    @Test fun cobweb_extent_includes_the_octagonal_miter_join_at_maximal_scale() {
        for(r in listOf(1f,120f,1000f,2500f)) {
            val stroke=max(.7f,r*.07f)
            val painted=r+stroke/(2f*cos(Math.PI.toFloat()/8f))
            assertTrue("Cobweb miter radius=$r",MotifRenderer.outerExtentPx("cobweb",r)>=painted+1f)
        }
    }

}
