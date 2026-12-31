package ing.ovenl.toast.editor

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.ToastApplication
import ing.ovenl.toast.model.Destination
import org.junit.Assert.*
import org.junit.Test
import org.junit.Before
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Host Activity/configuration lifecycle only; abrupt process death remains a device gate. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
class EditorActivityRetentionTest {
    private var previousContextMode:String?=null
    @Before fun realActivityContext() {
        // Robolectric otherwise attaches an application context, which has no API-36 display.
        previousContextMode=System.setProperty("robolectric.createActivityContexts","true")
    }
    @After fun restoreContextMode() {
        previousContextMode?.let { System.setProperty("robolectric.createActivityContexts",it) }
            ?: System.clearProperty("robolectric.createActivityContexts")
    }
    @Test fun application_owns_one_repository_set_and_configuration_keeps_live_value() {
        val application=ApplicationProvider.getApplicationContext<ToastApplication>()
        val repositories=application.repositories
        assertSame(repositories,application.repositories)
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val before=controller.get()
            val editor=before.editor
            val navigation=before.navigation
            val value=TextFieldValue("Café",TextRange(5),TextRange(3,5))
            editor.onAction(EditorAction.Edit(value))
            controller.recreate()
            val after=controller.get()
            assertNotSame(before,after)
            assertSame(editor,after.editor); assertSame(navigation,after.navigation)
            assertSame(editor.previewPlayback,after.editor.previewPlayback)
            assertSame(editor.previewPlayback.clock,after.editor.previewPlayback.clock)
            assertEquals(value,after.editor.state.value.value)
            assertEquals(Destination.Editor,after.navigation.destination)
            assertSame(repositories,(after.application as ToastApplication).repositories)
        } finally { controller.pause().stop().destroy() }
    }
}
