package ing.ovenl.toast.settings

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.editor.*
import ing.ovenl.toast.model.Draft
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.themes.ThemePlayback
import java.io.File
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.editor.rememberPreviewAdmission
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.text.*
import ing.ovenl.toast.themes.ThemeCatalog
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Recreates the preview at the same boundary as Main ↔ Themes/Customize navigation. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class PreviewNavigationContinuityHostTest {
    @get:Rule val compose=createComposeRule(effectContext=StandardTestDispatcher())

    @Test fun exact_current_proof_is_visible_in_first_composition_after_each_route_remount() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val admission=SignAdmission(ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),
            Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(context)))
        val sign=SignSnapshot("CONTINUITY",ThemeCatalog.presets.first { it.id=="ocean-blue" }.snapshot)
        var route by mutableIntStateOf(0)
        var proof:AdmissionResult?=null
        val compositions=mutableListOf<Pair<Int,AdmissionResult?>>()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                key(route) {
                    val result=rememberPreviewAdmission(sign,true,{ _,value -> proof=value },admission)
                    SideEffect { compositions += route to result }
                }
            }
        }
        compose.waitUntil(20_000) { compose.waitForIdle(); proof?.canShow==true }
        val original=requireNotNull(proof?.layout).textLayout
        repeat(6) { index ->
            compose.runOnIdle { compositions.clear(); route=index+1 }
            compose.waitForIdle()
            val first=compositions.first { it.first==index+1 }.second
            assertNotNull("Route ${index+1} must paint its already-proven current sign on its first composition",first)
            assertEquals(sign,first!!.sign)
            assertSame("Navigation must reuse the exact proven typography",original,first.layout!!.textLayout)
        }
    }

    @Test fun native_frames_keep_selected_artwork_through_both_directions_rapid_remount_and_resize() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val admission=SignAdmission(ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),
            Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(context)))
        val theme=ThemeCatalog.presets.first { it.id=="ocean-blue" }.snapshot
        val sign=SignSnapshot("CONTINUITY",theme)
        val state=EditorState(Draft("continuity",sign.message,theme,true,0),
            InputPolicy().validate(sign.message,false,AndroidTextBoundaries()),hydrated=true)
        val playback=ThemePlayback()
        var route by mutableIntStateOf(0)
        var width by mutableIntStateOf(360)
        var proof:AdmissionResult?=null
        lateinit var view:android.view.View
        val output=File("build/verification/navigation-undo/preview").apply { mkdirs() }
        val samples=mutableListOf<String>()
        compose.mainClock.autoAdvance=false
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f),LocalPreviewAdmission provides admission,
                LocalPreviewFrames provides remember { PreviewFrames() }) {
                view=LocalView.current
                Box(Modifier.requiredSize(width.dp,260.dp)) {
                    key(route) {
                        if(route%2==0) EditableSignPreview(state,{},remember { FocusRequester() },
                            { _,result -> proof=result },playback,false,admission)
                        else EditorPreview(sign,true,{ _,result -> proof=result },playback,false)
                    }
                }
            }
        }
        compose.waitUntil(20_000) { compose.mainClock.advanceTimeByFrame(); compose.waitForIdle(); proof?.canShow==true }
        fun capture(label:String) {
            val bounds=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
            compose.runOnIdle {
                val root=view.rootView
                val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
                try {
                    root.draw(android.graphics.Canvas(bitmap))
                    val crop=Bitmap.createBitmap(bitmap,bounds.left.toInt(),bounds.top.toInt(),bounds.width.toInt(),bounds.height.toInt())
                    try {
                        val pixels=IntArray(crop.width*crop.height)
                        crop.getPixels(pixels,0,crop.width,0,0,crop.width,crop.height)
                        val colored=pixels.count { ((it shr 16) and 255)>2 || ((it shr 8) and 255)>2 || (it and 255)>2 }
                        samples += "$label,${compose.mainClock.currentTime},$colored,${pixels.size}"
                        File(output,"$label.png").outputStream().use { crop.compress(Bitmap.CompressFormat.PNG,100,it) }
                        assertTrue("$label must preserve Ocean Blue, never an empty black frame ($colored/${pixels.size})",colored>pixels.size*9/10)
                    } finally { crop.recycle() }
                } finally { bitmap.recycle() }
            }
        }
        capture("initial-main")
        repeat(6) { index ->
            compose.runOnIdle { route=index+1; if(index==3) width=300 }
            for(frame in 0..3) {
                compose.mainClock.advanceTimeByFrame()
                capture("route-${index+1}-frame-$frame")
            }
        }
        File(output,"frames.csv").writeText("label,clock_ms,colored_pixels,total_pixels\n"+samples.joinToString("\n")+"\n")
    }

    @Test fun changed_gpu_theme_return_holds_whole_prior_sign_until_matching_pixels_are_available() {
        // Deliberately seeded consumed pixels test presentation ownership, not fake GLES success.
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val admission=SignAdmission(ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),
            Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(context)))
        val frames=PreviewFrames()
        val playback=ThemePlayback()
        var theme by mutableStateOf(ThemeCatalog.presets.first { it.id=="ocean-blue" }.snapshot)
        var main by mutableStateOf(false)
        var width by mutableIntStateOf(360)
        var proof:AdmissionResult?=null
        lateinit var view:android.view.View
        compose.mainClock.autoAdvance=false
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f),LocalPreviewAdmission provides admission,
                LocalPreviewFrames provides frames) {
                view=LocalView.current
                Box(Modifier.requiredSize(width.dp,260.dp)) {
                    if(main) {
                        val state=EditorState(Draft("handoff","CURRENT",theme,true,0),
                            InputPolicy().validate("CURRENT",false,AndroidTextBoundaries()),hydrated=true)
                        EditableSignPreview(state,{},remember { FocusRequester() },{ _,value -> proof=value },playback,false,admission)
                    } else EditorPreview(SignSnapshot("CURRENT",theme),true,{ _,value -> proof=value },playback,false)
                }
            }
        }
        compose.waitUntil(20_000) { compose.mainClock.advanceTimeByFrame(); compose.waitForIdle(); proof?.canShow==true }
        fun pixels():IntArray {
            val bounds=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
            lateinit var pixels:IntArray
            compose.runOnIdle {
                val root=view.rootView
                val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
                try {
                    root.draw(android.graphics.Canvas(bitmap))
                    val w=bounds.width.toInt()-12;val h=bounds.height.toInt()-12
                    pixels=IntArray(w*h)
                    bitmap.getPixels(pixels,0,w,bounds.left.toInt()+6,bounds.top.toInt()+6,w,h)
                    val evidence=File("build/verification/navigation-undo/preview/gpu-staging-final.png")
                    requireNotNull(evidence.parentFile).mkdirs()
                    evidence.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
                } finally { bitmap.recycle() }
            }
            return pixels
        }
        val before=pixels()
        val gpu=ing.ovenl.toast.themes.layercake.LayercakeCatalog.presets.first { ing.ovenl.toast.themes.layercake.LayercakeCatalog.id(it.snapshot)=="synthwave" }.snapshot
        compose.runOnIdle { theme=gpu; main=true }
        repeat(3) {
            compose.mainClock.advanceTimeByFrame()
            assertArrayEquals("Return to Main must hold the prior coherent sign while this shader has no pixels",before,pixels())
        }
        val bitmap=Bitmap.createBitmap(384,216,Bitmap.Config.ARGB_8888).apply { eraseColor(0xff38a47b.toInt()) }
        ing.ovenl.toast.themes.layercake.LayercakeGpuRuntime.retainFrame(
            ing.ovenl.toast.themes.layercake.LayercakeGpuThumbnailKey("synthwave",1,384,216),bitmap)
        // A layout invalidation causes a new draw, like the actual arriving consumed-frame callback.
        compose.runOnIdle { width=359 }
        repeat(5) { compose.mainClock.advanceTimeByFrame(); pixels() }
        val revealed=pixels()
        val greens=revealed.count { it==0xff38a47b.toInt() }
        val colors=revealed.toList().groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(5)
            .joinToString { "${it.key.toUInt().toString(16)}:${it.value}" }
        assertTrue("Only the matching new background may replace the held sign: green=$greens/${revealed.size}, failed=${playback.failed}, colors=$colors, pending=${compose.onAllNodesWithTag("editor-preview-pending").fetchSemanticsNodes().size}",
            greens>revealed.size*8/10)
    }

    @Test fun empty_main_to_sample_picker_never_drops_selected_background_or_revives_prior_text() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val native=ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),Density(1f),
            LayoutDirection.Ltr,cacheSize=0),FontResolver(context))
        val started=java.util.concurrent.CountDownLatch(1)
        val release=java.util.concurrent.CountDownLatch(1)
        val admission=SignAdmission { request ->
            if(request.sign.message=="Toast") { started.countDown(); release.await() }
            native.fit(request)
        }
        val theme=ThemeCatalog.presets.first { it.id=="ocean-blue" }.snapshot
        var inPicker by mutableStateOf(false)
        var message by mutableStateOf("")
        lateinit var view:android.view.View
        val frames=PreviewFrames()
        val output=File("build/verification/navigation-undo/preview").apply { mkdirs() }
        compose.mainClock.autoAdvance=false
        try {
            compose.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f),LocalPreviewAdmission provides admission,
                    LocalPreviewFrames provides frames) {
                    view=LocalView.current
                    Box(Modifier.requiredSize(360.dp,260.dp)) {
                        if(inPicker) EditorPreview(SignSnapshot(message.ifBlank { "Toast" },theme),true,{ _,_ -> },null,false)
                        else {
                            val state=EditorState(Draft("blank",message,theme,true,0),
                                InputPolicy().validate(message,false,AndroidTextBoundaries()),hydrated=true)
                            EditableSignPreview(state,{},remember { FocusRequester() },{ _,_ -> },null,false,admission)
                        }
                    }
                }
            }
            fun capture(label:String) {
                val bounds=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
                compose.runOnIdle {
                    val root=view.rootView
                    val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
                    try {
                        root.draw(android.graphics.Canvas(bitmap))
                        val crop=Bitmap.createBitmap(bitmap,bounds.left.toInt(),bounds.top.toInt(),bounds.width.toInt(),bounds.height.toInt())
                        try {
                            File(output,"$label.png").outputStream().use { crop.compress(Bitmap.CompressFormat.PNG,100,it) }
                            val pixels=IntArray(crop.width*crop.height)
                            crop.getPixels(pixels,0,crop.width,0,0,crop.width,crop.height)
                            val colored=pixels.count { (it and 0xffffff)!=0 }
                            assertTrue("$label must show the selected Ocean Blue background while sample fitting waits ($colored/${pixels.size})",
                                colored>pixels.size*9/10)
                        } finally { crop.recycle() }
                    } finally { bitmap.recycle() }
                }
            }
            compose.mainClock.advanceTimeBy(64)
            capture("blank-main-cold")
            repeat(2) { index ->
                compose.runOnIdle { inPicker=true }
                compose.waitUntil(5_000) { compose.mainClock.advanceTimeByFrame(); compose.waitForIdle(); started.count==0L }
                repeat(3) { frame -> compose.mainClock.advanceTimeByFrame(); capture("blank-picker-$index-frame-$frame") }
                compose.onAllNodesWithContentDescription("OLD PRIVATE MESSAGE").assertCountEquals(0)
                compose.runOnIdle { inPicker=false }
                compose.mainClock.advanceTimeBy(32)
                capture("blank-return-$index")
                compose.onAllNodesWithContentDescription("Toast").assertCountEquals(0)
                // Exercise clear -> reopen without preserving an earlier message in the holder.
                compose.runOnIdle { message="OLD PRIVATE MESSAGE" }
                compose.mainClock.advanceTimeBy(32)
                compose.runOnIdle { message="" }
                compose.mainClock.advanceTimeBy(32)
            }
        } finally { release.countDown() }
    }

    @Test fun retained_frame_keeps_its_own_theme_and_rejects_other_text_or_context() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val admission=SignAdmission(ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),
            Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(context)))
        val sign=SignSnapshot("CURRENT",ThemeCatalog.classic)
        val viewport=ing.ovenl.toast.display.SafeViewport(androidx.compose.ui.geometry.Rect(0f,0f,640f,360f),
            androidx.compose.ui.geometry.Rect(0f,0f,640f,360f),0)
        val result=admission.evaluate(FitRequest(sign,viewport,1,1f,1f,"en-US"))
        assertTrue(result.canShow)
        val frames=PreviewFrames()
        frames.retain(result,true,Density(1f),"en-US")
        val changed=sign.copy(theme=ThemeCatalog.presets.first { it.id=="ocean-blue" }.snapshot)
        assertSame("A warming replacement holds the complete old sign, without rebinding its theme",result,
            frames.read(changed,true,Density(1f),"en-US"))
        assertEquals(sign,frames.read(changed,true,Density(1f),"en-US")!!.sign)
        assertNull(frames.read(sign.copy(message="RESTORED"),true,Density(1f),"en-US"))
        assertNull(frames.read(sign,false,Density(1f),"en-US"))
        assertNull(frames.read(sign,true,Density(2f),"en-US"))
        assertNull(frames.read(sign,true,Density(1f,2f),"en-US"))
        assertNull(frames.read(sign,true,Density(1f),"ar"))
        frames.retainOnlyMessage("NEW CURRENT")
        assertNull("An accepted new message immediately drops the former message",frames.read(sign,true,Density(1f),"en-US"))
        frames.retain(result,true,Density(1f),"en-US")
        frames.forget()
        assertNull(frames.read(sign,true,Density(1f),"en-US"))
    }

    @Test fun remount_never_reuses_proof_for_new_message_font_scale_or_density() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val admission=SignAdmission(ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),
            Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(context)))
        var sign by mutableStateOf(SignSnapshot("FIRST",ThemeCatalog.classic))
        var density by mutableStateOf(Density(1f))
        var route by mutableIntStateOf(0)
        var proof:AdmissionResult?=null
        val first=mutableListOf<AdmissionResult?>()
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides density) {
                key(route) {
                    val result=rememberPreviewAdmission(sign,true,{ _,value -> proof=value },admission)
                    SideEffect { first+=result }
                }
            }
        }
        compose.waitUntil(20_000) { compose.waitForIdle(); proof?.canShow==true }
        compose.runOnIdle { first.clear(); sign=sign.copy(message="SECOND"); route++ }
        compose.waitForIdle()
        assertNull("Another message must never be exposed as this message's proof",first.first())
        compose.waitUntil(20_000) { compose.waitForIdle(); proof?.sign==sign && proof?.canShow==true }
        compose.runOnIdle { first.clear(); density=Density(1f,1.5f); route++ }
        compose.waitForIdle()
        assertNull("Font-scale changes require a newly verified frame",first.first())
        compose.waitUntil(20_000) { compose.waitForIdle(); proof?.layout?.density?.fontScale==1.5f }
        compose.runOnIdle { first.clear(); density=Density(2f,1.5f); route++ }
        compose.waitForIdle()
        assertNull("Density changes cannot reuse an unsafe proof",first.first())
    }
}
