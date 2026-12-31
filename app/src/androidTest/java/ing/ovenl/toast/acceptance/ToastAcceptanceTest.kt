package ing.ovenl.toast.acceptance

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import ing.ovenl.toast.*
import ing.ovenl.toast.data.*
import ing.ovenl.toast.display.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.*
import ing.ovenl.toast.themes.*
import ing.ovenl.toast.themes.layercake.LayercakeCatalog
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.Assert.*

/** Instrumented acceptance. Physical sensor/lock/TalkBack/thermal gates require separate observation. */
class ToastAcceptanceTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    @Before fun hydrated() { compose.waitUntil(15_000) { compose.activity.editor.state.value.hydrated } }
    @Test fun complete_sign_survives_every_supported_geometry() {
        val sign=SignSnapshot(" 00427\nAda ",ThemeCatalog.classic.copy(typography=Typography(maxSizeSp=96f)))
        val fitter=ComposeSignFitter(TextMeasurer(createFontFamilyResolver(compose.activity),Density(1f),LayoutDirection.Ltr,cacheSize=0),FontResolver(compose.activity))
        for((index,degrees) in listOf(0,90,180,270).withIndex()) {
            val window=if(index%2==0) Rect(0f,0f,480f,800f) else Rect(0f,0f,800f,480f)
            val transform=rotationTransform(degrees,0,window)
            val hinge=if(index==3) Rect(380f,0f,420f,480f) else null
            val rail=controlRail(transform,EdgeInsets(12f,24f,12f,24f),hinge,56f,1,48f)!!
            val viewport=SafeAreaPolicy.resolveTransformed(transform,EdgeInsets(12f,24f,12f,24f),hinge,transform.logicalToWindow(rail),16f,0f,degrees)!!
            val result=fitter.fit(FitRequest(sign,viewport,index.toLong(),if(index==2) 2f else 1f,1f,"en-US"))
            assertTrue(result.toString(),result is FitResult.Fits)
            val layout=(result as FitResult.Fits).layout
            assertEquals(sign.message,layout.originalText); assertTrue(viewport.inkLimitRectPx.encloses(layout.inkBoundsPx))
            assertFalse(layout.textLayout.didOverflowWidth); assertFalse(layout.textLayout.didOverflowHeight)
            assertEquals(layout.textLayout.layoutInput.text.length,layout.textLayout.getLineEnd(layout.textLayout.lineCount-1,false))
        }
    }
    @Test fun clear_never_bypasses_confirmation() {
        val repositories=(compose.activity.application as ToastApplication).repositories
        val history=repositories.history
        val sign=SignSnapshot("Synthetic clear 00427",ThemeCatalog.classic)
        val entry=runBlocking { (history.show(sign,history.generation(),100) as HistoryWrite.Saved).entry }
        compose.runOnIdle { compose.activity.navigation.openHistory() }
        compose.waitUntil(15_000) { compose.activity.history.state.value.entries.any { it.id==entry.id } }
        compose.onNodeWithTag("clear-history-button").performClick()
        assertTrue(runBlocking { history.observe("").first().any { it.id==entry.id } })
        compose.onNodeWithText("Cancel").performClick()
        assertTrue(runBlocking { history.observe("").first().any { it.id==entry.id } })
        compose.onNodeWithTag("clear-history-button").performClick()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("clear-history-confirm").assertExists().performClick()
        compose.waitUntil(15_000) { compose.activity.history.state.value.notice==ing.ovenl.toast.history.HistoryNotice.Cleared }
        assertTrue(runBlocking { history.observe("").first().isEmpty() })
    }
    @Test fun all_theme_families_are_editable_offline() {
        val owner=compose.activity.themes
        assertEquals(82,ThemeCatalog.presets.size)
        for(preset in ThemeCatalog.presets) compose.runOnIdle {
            owner.begin(preset.snapshot)
            owner.set("textColor",ControlValue.Color(0xFFABCDEF))
            owner.set("layout.paddingDp",ControlValue.Number(24f))
            owner.set("typography.fontId",ControlValue.Choice("serif"))
            if (LayercakeCatalog.id(preset.snapshot) == null) {
                owner.set("layers[0].color",ControlValue.Color(0xFF123456))
                assertEquals(0xFF123456,(owner.state.value.working.layers.first() as LayerSpec.Solid).color)
            } else {
                owner.set("motion.speed",ControlValue.Number(.75f))
                assertEquals(.75f,owner.state.value.working.motion.speed,0f)
            }
            assertNull(owner.state.value.error)
            assertEquals(0xFFABCDEF,owner.state.value.working.textColor)
            assertEquals(24,owner.state.value.working.layout.paddingDp)
            assertEquals("serif",owner.state.value.working.typography.fontId)
            assertEquals(preset.snapshot,owner.state.value.original)
        }
        val permissions=compose.activity.packageManager.getPackageInfo(compose.activity.packageName,android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        assertFalse(permissions.contains("android.permission.INTERNET"))
    }
    @Test fun recreation_never_broadcasts_last_sign() {
        compose.onNodeWithTag("message-input").performTextReplacement(" 00427 ")
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("message-input").assertTextContains(" 00427 ")
        compose.onNodeWithTag("display-sign").assertDoesNotExist()
        compose.activityRule.scenario.onActivity {
            assertEquals(Destination.Editor,it.navigation.destination)
            assertEquals(0,it.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}
