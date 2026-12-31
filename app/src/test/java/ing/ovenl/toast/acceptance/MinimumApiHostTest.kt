package ing.ovenl.toast.acceptance

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.model.Destination
import ing.ovenl.toast.text.FitResult
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** A normal-size real Activity/root on Android's native HOST runtime. Not installation/device proof. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[30,36],qualifiers="w400dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MinimumApiHostTest {
    @get:Rule val compose=createEmptyComposeRule()
    @Test fun cold_activity_and_complete_default_sign_work_on_minimum_and_current_host() {
        val previous=System.setProperty("robolectric.createActivityContexts","true")
        val application=androidx.test.core.app.ApplicationProvider.getApplicationContext<ing.ovenl.toast.ToastApplication>()
        // Robolectric API30 does not grant an app its own install-time signature permission.
        // Verify that the merged manifest requests it before modelling that platform grant.
        val permission="ing.ovenl.toast.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        val info=application.packageManager.getPackageInfo(application.packageName,android.content.pm.PackageManager.GET_PERMISSIONS)
        assertTrue(info.requestedPermissions.orEmpty().contains(permission))
        assertEquals(android.content.pm.PermissionInfo.PROTECTION_SIGNATURE,application.packageManager.getPermissionInfo(permission,0).protection)
        org.robolectric.Shadows.shadowOf(application).grantPermissions(permission)
        val activity=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            compose.waitUntil(20_000) { compose.waitForIdle(); activity.get().editor.state.value.hydrated }
            File("build/reports/native-host/task-10/runtime-api${android.os.Build.VERSION.SDK_INT}.txt").apply { parentFile!!.mkdirs() }.writeText(
                "Platform: native Robolectric HOST, not a device\nSDK=${android.os.Build.VERSION.SDK_INT}\nRelease=${android.os.Build.VERSION.RELEASE}\nID=${android.os.Build.ID}\nFingerprint=${android.os.Build.FINGERPRINT}\nQualifiers=w400dp-h800dp-mdpi\nRobolectric=4.16.1\n")
            val editor=activity.get().editor
            assertEquals(Destination.Editor,activity.get().navigation.destination)
            assertEquals(0xFFFFFFFFL,editor.state.value.draft.theme.textColor)
            assertEquals(0xFF000000L,editor.state.value.draft.theme.palette.first())
            compose.onNodeWithTag("message-input").performTextInput(" 00427 ")
            compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.fitResult is FitResult.Fits }
            val layout=(editor.state.value.fitResult as FitResult.Fits).layout
            assertEquals(" 00427 ",layout.originalText)
            assertEquals(layout.textLayout.layoutInput.text.length,layout.textLayout.getLineEnd(layout.textLayout.lineCount-1,false))
            // The preview is now the native field: editing and verified read-only foreground
            // are distinct phases of the same box, with one visible message at a time.
            compose.onNodeWithTag("message-input").assertIsFocused().assertTextContains(" 00427 ")
            compose.waitUntil(30_000) { compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty() }
            compose.runOnIdle {
                // Retrieve the actual Compose owner through the retained Activity View for the
                // explicit read-only phase. Android View.clearFocus does not clear Compose focus.
                fun findOwner(view:android.view.View):android.view.View? {
                    if(view.javaClass.methods.any { it.name=="getFocusOwner" }) return view
                    if(view is android.view.ViewGroup) for(i in 0 until view.childCount) findOwner(view.getChildAt(i))?.let { return it }
                    return null
                }
                val owner=requireNotNull(findOwner(activity.get().window.decorView))
                val manager=owner.javaClass.getMethod("getFocusOwner").invoke(owner) as androidx.compose.ui.focus.FocusManager
                manager.clearFocus(force=true)
            }
            compose.onNodeWithTag("message-input").assertIsNotFocused()
            compose.waitUntil(5_000) { compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("editor-preview").performScrollTo(); compose.onNodeWithTag("editor-preview-sign").assertIsDisplayed().assertContentDescriptionEquals(" 00427 ")
            val root=activity.get().window.decorView
            compose.runOnIdle {
                val bitmap=android.graphics.Bitmap.createBitmap(root.width,root.height,android.graphics.Bitmap.Config.ARGB_8888)
                try {
                    root.draw(android.graphics.Canvas(bitmap))
                    val file=File("build/reports/native-host/task-10/root-api${android.os.Build.VERSION.SDK_INT}.png")
                    file.parentFile!!.mkdirs(); file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
                } finally { bitmap.recycle() }
            }
            val savedValue=editor.state.value.value
            activity.recreate()
            compose.waitForIdle()
            assertSame(editor,activity.get().editor)
            assertEquals(savedValue,editor.state.value.value)
            assertEquals(Destination.Editor,activity.get().navigation.destination)
        } finally {
            activity.pause().stop().destroy()
            previous?.let { System.setProperty("robolectric.createActivityContexts",it) } ?: System.clearProperty("robolectric.createActivityContexts")
        }
    }
}
