package ing.ovenl.toast

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Checks the merged Android application identity, not a test-owned name constant. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppIdentityTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test fun application_label_is_toast() {
        assertEquals("Toast", context.applicationInfo.loadLabel(context.packageManager).toString())
        assertEquals("Toast", context.getString(R.string.app_name))
    }

    @Test fun installed_application_package_is_toast() {
        assertEquals("ing.ovenl.toast", context.packageName)
    }

    @Test fun merged_application_and_launcher_use_toast_classes() {
        assertEquals("ing.ovenl.toast.ToastApplication", context.applicationInfo.className)
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
        assertNotNull("The app must retain its launcher activity", launch)
        assertEquals("ing.ovenl.toast.MainActivity", launch!!.component!!.className)
    }
}
